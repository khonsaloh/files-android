package com.khonsaloh.files

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.FileObserver
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Date

enum class SortOrder(val label: String) {
    RECENT("Más recientes"), NAME("Nombre (A-Z)"), SIZE("Mayor tamaño")
}

sealed class NavNode(val title: String) {
    class LocalDir(val file: File) : NavNode(if (file == Environment.getExternalStorageDirectory()) "Almacenamiento" else file.name)
    class SafDir(val name: String, val uri: Uri) : NavNode(name)
    class CategoryDir(val category: MediaCategory) : NavNode(category.title)
}

data class FileEntry(
    val name: String, val isDirectory: Boolean, val lastModified: Long,
    val size: Long, val mimeType: String?, val localFile: File? = null, val safUri: Uri? = null
) {
    val id: String get() = localFile?.absolutePath ?: safUri.toString()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs = remember { getSharedPreferences("files_prefs", Context.MODE_PRIVATE) }
            var themeMode by remember {
                val s = prefs.getString("theme_mode", ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name
                mutableStateOf(runCatching { ThemeMode.valueOf(s) }.getOrDefault(ThemeMode.SYSTEM))
            }
            var accent by remember {
                val s = prefs.getString("app_accent", AppAccent.DYNAMIC.name) ?: AppAccent.DYNAMIC.name
                mutableStateOf(runCatching { AppAccent.valueOf(s) }.getOrDefault(AppAccent.DYNAMIC))
            }
            FilesTheme(themeMode = themeMode, accent = accent) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    FilesScreen(
                        currentTheme = themeMode,
                        onThemeChange = { themeMode = it; prefs.edit().putString("theme_mode", it.name).apply() },
                        currentAccent = accent,
                        onAccentChange = { accent = it; prefs.edit().putString("app_accent", it.name).apply() }
                    )
                }
            }
        }
    }
}

fun hasAllFilesPermission(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager() else true

private fun buildBasePath(node: NavNode, stack: List<NavNode>): String {
    return when (node) {
        is NavNode.LocalDir -> {
            val rootPath = Environment.getExternalStorageDirectory().absolutePath
            val curPath = node.file.absolutePath
            if (curPath == rootPath) "/Almacenamiento"
            else if (curPath.startsWith(rootPath)) "/Almacenamiento" + curPath.removePrefix(rootPath)
            else curPath
        }
        is NavNode.SafDir -> "/" + stack.filterIsInstance<NavNode.SafDir>().joinToString("/") { it.title }
        is NavNode.CategoryDir -> "Categorías / ${node.title}"
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FilesScreen(
    currentTheme: ThemeMode, onThemeChange: (ThemeMode) -> Unit,
    currentAccent: AppAccent, onAccentChange: (AppAccent) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val prefs = remember { context.getSharedPreferences("files_prefs", Context.MODE_PRIVATE) }

    var hasLocalPerm by remember { mutableStateOf(hasAllFilesPermission()) }
    var sortOrder by remember {
        val s = prefs.getString("sort_order", SortOrder.RECENT.name) ?: SortOrder.RECENT.name
        mutableStateOf(runCatching { SortOrder.valueOf(s) }.getOrDefault(SortOrder.RECENT))
    }
    var hiddenNames by remember { mutableStateOf(prefs.getStringSet("hidden_names", emptySet())?.toSet() ?: emptySet()) }
    var favoritePaths by remember { mutableStateOf(prefs.getStringSet("favorite_paths", emptySet())?.toSet() ?: emptySet()) }
    var savedSafUris by remember { mutableStateOf(prefs.getStringSet("saf_uris", emptySet())?.toSet() ?: emptySet()) }
    var aliases by remember {
        val raw = prefs.getStringSet("shortcut_aliases", emptySet()) ?: emptySet()
        mutableStateOf(raw.mapNotNull { e -> e.indexOf("||").takeIf { it > 0 }?.let { e.substring(0, it) to e.substring(it + 2) } }.toMap())
    }
    var showHidden by remember { mutableStateOf(false) }
    var isGridView by remember { mutableStateOf(prefs.getBoolean("is_grid_view", false)) }
    var showListMeta by remember { mutableStateOf(prefs.getBoolean("show_list_meta", true)) }
    var searchMode by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refreshTrigger++ }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val navStack = remember { mutableStateListOf<NavNode>() }
    val listStates = remember { mutableMapOf<String, LazyListState>() }
    val gridStates = remember { mutableMapOf<String, LazyGridState>() }
    val entriesCache = remember { mutableMapOf<String, List<FileEntry>>() }
    var entries by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }

    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var renameTarget by remember { mutableStateOf<FileEntry?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTargets by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var clipboard by remember { mutableStateOf<ClipboardState?>(null) }
    var showNewFolder by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var compressTargets by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var compressName by remember { mutableStateOf("") }
    var propertiesTargets by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var viewingImageIndex by remember { mutableStateOf<Int?>(null) }
    var viewingTextItem by remember { mutableStateOf<FileEntry?>(null) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        hasLocalPerm = hasAllFilesPermission()
        if (hasLocalPerm && navStack.isEmpty()) navStack.add(NavNode.LocalDir(Environment.getExternalStorageDirectory()))
    }
    val openTreeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            val updated = savedSafUris + uri.toString()
            savedSafUris = updated; prefs.edit().putStringSet("saf_uris", updated).apply()
            val doc = DocumentFile.fromTreeUri(context, uri)
            navStack.clear(); navStack.add(NavNode.SafDir(doc?.name ?: "Unidad", uri))
        }
    }

    LaunchedEffect(Unit) {
        hasLocalPerm = hasAllFilesPermission()
        if (hasLocalPerm) navStack.add(NavNode.LocalDir(Environment.getExternalStorageDirectory()))
        else savedSafUris.firstOrNull()?.let { s ->
            val u = Uri.parse(s)
            DocumentFile.fromTreeUri(context, u)?.takeIf { it.canRead() }?.let { navStack.add(NavNode.SafDir(it.name ?: "Unidad", u)) }
        }
    }

    val currentNode = navStack.lastOrNull()
    DisposableEffect(currentNode) {
        val dir = (currentNode as? NavNode.LocalDir)?.file
        val observer = if (dir != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            object : FileObserver(dir, CREATE or DELETE or MOVED_TO or MOVED_FROM or CLOSE_WRITE) {
                override fun onEvent(event: Int, path: String?) { refreshTrigger++ }
            }.apply { startWatching() }
        } else null
        onDispose { observer?.stopWatching() }
    }

    var lastLoadedNode by remember { mutableStateOf<NavNode?>(null) }
    LaunchedEffect(currentNode, sortOrder, hiddenNames, showHidden, searchQuery, refreshTrigger) {
        selectedIds = emptySet()
        val node = currentNode ?: return@LaunchedEffect
        val cacheKey = node.title + "_" + navStack.size
        val cached = entriesCache[cacheKey]
        if (cached != null) { entries = cached; isLoading = false } else { isLoading = true }
        kotlinx.coroutines.yield()
        val loaded = withContext(Dispatchers.IO) {
            val q = searchQuery.trim().lowercase()
            val raw = when (node) {
                is NavNode.LocalDir -> (node.file.listFiles() ?: emptyArray()).map { FileEntry(it.name, it.isDirectory, it.lastModified(), it.length(), null, localFile = it) }
                is NavNode.SafDir -> (DocumentFile.fromTreeUri(context, node.uri)?.listFiles() ?: emptyArray()).mapNotNull { f ->
                    f.name?.let { FileEntry(it, f.isDirectory, f.lastModified(), f.length(), f.type, safUri = f.uri) }
                }
                is NavNode.CategoryDir -> queryMediaCategory(context, node.category)
            }
            raw.filter { (showHidden || (it.name !in hiddenNames && !it.name.startsWith("."))) && (q.isEmpty() || it.name.lowercase().contains(q)) }
                .sortedWith(compareByDescending<FileEntry> { it.isDirectory }.thenComparator { a, b ->
                    when (sortOrder) {
                        SortOrder.RECENT -> b.lastModified.compareTo(a.lastModified)
                        SortOrder.NAME -> a.name.compareTo(b.name, ignoreCase = true)
                        SortOrder.SIZE -> b.size.compareTo(a.size)
                    }
                })
        }
        entriesCache[cacheKey] = loaded
        entries = loaded
        lastLoadedNode = node
        isLoading = false
    }

    val selectedItems = remember(entries, selectedIds) { entries.filter { it.id in selectedIds } }

    BackHandler(enabled = selectedIds.isNotEmpty() || drawerState.isOpen || searchMode || navStack.size > 1) {
        when {
            selectedIds.isNotEmpty() -> selectedIds = emptySet()
            drawerState.isOpen -> scope.launch { drawerState.close() }
            searchMode -> { searchMode = false; searchQuery = "" }
            navStack.size > 1 -> navStack.removeAt(navStack.lastIndex)
        }
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null }, title = { Text("Renombrar") },
            text = { OutlinedTextField(value = renameText, onValueChange = { renameText = it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(onClick = {
                    val n = renameText.trim()
                    if (n.isNotEmpty() && n != target.name) scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            target.localFile?.renameTo(File(target.localFile.parentFile, n))
                                ?: target.safUri?.let { DocumentFile.fromSingleUri(context, it)?.renameTo(n) } ?: false
                        }
                        if (ok) refreshTrigger++ else Toast.makeText(context, "No se pudo renombrar", Toast.LENGTH_SHORT).show()
                    }
                    renameTarget = null
                }) { Text("Guardar") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancelar") } }
        )
    }

    if (propertiesTargets.isNotEmpty()) PropertiesDialog(items = propertiesTargets, onDismiss = { propertiesTargets = emptyList() })

    if (compressTargets.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { compressTargets = emptyList() }, title = { Text("Comprimir a ZIP") },
            text = { OutlinedTextField(value = compressName, onValueChange = { compressName = it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(onClick = {
                    val list = compressTargets; val zName = compressName.trim(); compressTargets = emptyList()
                    if (zName.isNotEmpty()) scope.launch {
                        Toast.makeText(context, "Comprimiendo...", Toast.LENGTH_SHORT).show()
                        val ok = withContext(Dispatchers.IO) { createZipArchive(context, list, currentNode, zName) }
                        if (ok) { refreshTrigger++; Toast.makeText(context, "ZIP creado", Toast.LENGTH_SHORT).show() }
                        else Toast.makeText(context, "Error al comprimir", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Comprimir") }
            },
            dismissButton = { TextButton(onClick = { compressTargets = emptyList() }) { Text("Cancelar") } }
        )
    }

    if (showNewFolder) {
        val focusReq = remember { FocusRequester() }
        LaunchedEffect(Unit) { focusReq.requestFocus() }
        AlertDialog(
            onDismissRequest = { showNewFolder = false }, title = { Text("Nueva carpeta") },
            text = { OutlinedTextField(value = newFolderName, onValueChange = { newFolderName = it }, singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(focusReq)) },
            confirmButton = {
                TextButton(onClick = {
                    val name = newFolderName.trim()
                    if (name.isNotEmpty()) scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            when (val n = currentNode) {
                                is NavNode.LocalDir -> File(n.file, name).mkdirs()
                                is NavNode.SafDir -> DocumentFile.fromTreeUri(context, n.uri)?.createDirectory(name) != null
                                else -> false
                            }
                        }
                        if (ok) refreshTrigger++ else Toast.makeText(context, "No se pudo crear", Toast.LENGTH_SHORT).show()
                    }
                    showNewFolder = false
                }) { Text("Crear") }
            },
            dismissButton = { TextButton(onClick = { showNewFolder = false }) { Text("Cancelar") } }
        )
    }

    if (deleteTargets.isNotEmpty()) {
        val msg = if (deleteTargets.size == 1) "¿Seguro que quieres borrar \"${deleteTargets.first().name}\"?"
                  else "¿Seguro que quieres borrar ${deleteTargets.size} elementos?"
        AlertDialog(
            onDismissRequest = { deleteTargets = emptyList() }, title = { Text("Eliminar") },
            text = { Text(msg) },
            confirmButton = {
                TextButton(onClick = {
                    val list = deleteTargets; deleteTargets = emptyList()
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            list.all { t ->
                                t.localFile?.deleteRecursively() ?: t.safUri?.let {
                                    (if (t.isDirectory) DocumentFile.fromTreeUri(context, it) else DocumentFile.fromSingleUri(context, it))?.delete()
                                } ?: false
                            }
                        }
                        if (ok) refreshTrigger++ else Toast.makeText(context, "Error al eliminar", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Eliminar", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteTargets = emptyList() }) { Text("Cancelar") } }
        )
    }

    val imgIdx = viewingImageIndex
    if (imgIdx != null) {
        val imgs = remember(entries) { entries.filter { !it.isDirectory && isImageFile(it.name) } }
        BuiltInImageViewer(images = imgs, initialIndex = imgIdx, onClose = { viewingImageIndex = null }, onOpenExternal = { openItem(context, it) })
        return
    }
    viewingTextItem?.let { txtItem ->
        BuiltInTextViewer(item = txtItem, onClose = { viewingTextItem = null }, onSaved = { refreshTrigger++ }, onOpenExternal = { openItem(context, it) })
        return
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = selectedIds.isEmpty(),
        drawerContent = {
            AppDrawerSheet(
                hasLocalPerm = hasLocalPerm, currentNode = currentNode, favoritePaths = favoritePaths,
                savedSafUris = savedSafUris, aliases = aliases, currentTheme = currentTheme, currentAccent = currentAccent, showListMeta = showListMeta,
                onSelectNode = { navStack.clear(); navStack.add(it); scope.launch { drawerState.close() } },
                onRequestPerm = {
                    scope.launch { drawerState.close() }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) permLauncher.launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")))
                },
                onRenameShortcut = { keyId, newName ->
                    val u = aliases + (keyId to newName); aliases = u
                    prefs.edit().putStringSet("shortcut_aliases", u.map { "${it.key}||${it.value}" }.toSet()).apply()
                },
                onRemoveFav = { p ->
                    val u = favoritePaths - p; favoritePaths = u; val ua = aliases - p; aliases = ua
                    prefs.edit().putStringSet("favorite_paths", u).putStringSet("shortcut_aliases", ua.map { "${it.key}||${it.value}" }.toSet()).apply()
                },
                onRemoveSaf = { s ->
                    val u = savedSafUris - s; savedSafUris = u; val ua = aliases - s; aliases = ua
                    prefs.edit().putStringSet("saf_uris", u).putStringSet("shortcut_aliases", ua.map { "${it.key}||${it.value}" }.toSet()).apply()
                },
                onAddSaf = { scope.launch { drawerState.close() }; openTreeLauncher.launch(null) },
                onThemeChange = onThemeChange, onAccentChange = onAccentChange,
                onShowListMetaChange = { showListMeta = it; prefs.edit().putBoolean("show_list_meta", it).apply() }
            )
        }
    ) {
        Scaffold(
            topBar = {
                if (selectedItems.isNotEmpty()) {
                    SelectionTopBar(
                        selectedItems = selectedItems, favoritePaths = favoritePaths,
                        onClearSelection = { selectedIds = emptySet() },
                        onSelectAll = { selectedIds = entries.map { it.id }.toSet() },
                        onCopy = { clipboard = ClipboardState(selectedItems, isMove = false); selectedIds = emptySet() },
                        onMove = { clipboard = ClipboardState(selectedItems, isMove = true); selectedIds = emptySet() },
                        onDelete = { deleteTargets = selectedItems },
                        onShare = { shareItems(context, selectedItems.filter { !it.isDirectory }); selectedIds = emptySet() },
                        onToggleHide = {
                            val updated = hiddenNames.toMutableSet()
                            selectedItems.forEach { if (it.name in updated) updated.remove(it.name) else updated.add(it.name) }
                            hiddenNames = updated; prefs.edit().putStringSet("hidden_names", updated).apply(); selectedIds = emptySet()
                        },
                        onRename = { selectedItems.singleOrNull()?.let { renameText = it.name; renameTarget = it; selectedIds = emptySet() } },
                        onCompress = {
                            val list = selectedItems
                            compressName = if (list.size == 1) list.first().name.substringBeforeLast(".") else "archivo"
                            compressTargets = list; selectedIds = emptySet()
                        },
                        onCopyPath = {
                            val paths = selectedItems.joinToString("\n") { it.localFile?.absolutePath ?: it.safUri.toString() }
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Ruta", paths))
                            Toast.makeText(context, "Ruta copiada", Toast.LENGTH_SHORT).show(); selectedIds = emptySet()
                        },
                        onProperties = { propertiesTargets = selectedItems; selectedIds = emptySet() },
                        onToggleFav = {
                            selectedItems.singleOrNull()?.localFile?.absolutePath?.let { p ->
                                val u = if (p in favoritePaths) favoritePaths - p else favoritePaths + p
                                favoritePaths = u; prefs.edit().putStringSet("favorite_paths", u).apply(); selectedIds = emptySet()
                            }
                        },
                        onExtract = {
                            selectedItems.singleOrNull()?.let { arch ->
                                selectedIds = emptySet()
                                scope.launch {
                                    Toast.makeText(context, "Extrayendo ${arch.name}...", Toast.LENGTH_SHORT).show()
                                    val ok = withContext(Dispatchers.IO) { extractArchive(context, arch, currentNode) }
                                    if (ok) { refreshTrigger++; Toast.makeText(context, "Extraído correctamente", Toast.LENGTH_SHORT).show() }
                                    else Toast.makeText(context, "Error al extraer", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    )
                } else {
                    TopAppBar(
                        title = {
                            if (searchMode) {
                                val searchFocus = remember { FocusRequester() }
                                LaunchedEffect(Unit) { searchFocus.requestFocus() }
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    placeholder = { Text("Filtrar archivos...") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().focusRequester(searchFocus)
                                )
                            }
                            else Column {
                                Text(currentNode?.title ?: "Files", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                if (currentNode != null) {
                                    val pathStr = buildBasePath(currentNode, navStack)
                                    Text("$pathStr · ${entries.size}", maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        },
                        navigationIcon = {
                            when {
                                searchMode -> IconButton(onClick = { searchMode = false; searchQuery = "" }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
                                navStack.size > 1 -> IconButton(onClick = { navStack.removeAt(navStack.lastIndex) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
                                else -> IconButton(onClick = { scope.launch { drawerState.open() } }) { Icon(Icons.Default.Menu, null) }
                            }
                        },
                        actions = {
                            if (!searchMode && currentNode != null) {
                                IconButton(onClick = { searchMode = true }) { Icon(Icons.Default.Search, "Buscar") }
                                if (currentNode !is NavNode.CategoryDir) {
                                    IconButton(onClick = { newFolderName = ""; showNewFolder = true }) { Icon(Icons.Default.CreateNewFolder, "Nueva carpeta") }
                                }
                            }
                            IconButton(onClick = { showHidden = !showHidden }) {
                                Icon(if (showHidden) Icons.Default.Visibility else Icons.Default.VisibilityOff, "Ocultos", tint = if (showHidden) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Box {
                                IconButton(onClick = { showSortMenu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, "Ordenar y vista") }
                                DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                                    SortOrder.entries.forEach { order ->
                                        DropdownMenuItem(
                                            text = { Text(order.label) },
                                            onClick = { sortOrder = order; prefs.edit().putString("sort_order", order.name).apply(); showSortMenu = false },
                                            trailingIcon = { if (sortOrder == order) Icon(Icons.Default.Check, null) }
                                        )
                                    }
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text(if (isGridView) "Vista en lista" else "Vista en cuadrícula") },
                                        onClick = { isGridView = !isGridView; prefs.edit().putBoolean("is_grid_view", isGridView).apply(); showSortMenu = false },
                                        trailingIcon = { Icon(if (isGridView) Icons.Default.ViewList else Icons.Default.GridView, null) }
                                    )
                                }
                            }
                        }
                    )
                }
            },
            floatingActionButton = {
                clipboard?.let { clip ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallFloatingActionButton(onClick = { clipboard = null }) { Icon(Icons.Default.Close, "Cancelar") }
                        ExtendedFloatingActionButton(
                            onClick = {
                                scope.launch {
                                    Toast.makeText(context, if (clip.isMove) "Moviendo..." else "Copiando...", Toast.LENGTH_SHORT).show()
                                    val ok = withContext(Dispatchers.IO) { executePaste(context, clip, currentNode) }
                                    clipboard = null
                                    if (ok) { refreshTrigger++; Toast.makeText(context, "Listo", Toast.LENGTH_SHORT).show() }
                                    else Toast.makeText(context, "Error al pegar", Toast.LENGTH_SHORT).show()
                                }
                            },
                            icon = { Icon(Icons.Default.ContentPaste, null) },
                            text = { Text("${if (clip.isMove) "Mover" else "Pegar"} (${clip.items.size})") }
                        )
                    }
                }
            }
        ) { innerPadding ->
            if (currentNode == null) {
                Box(Modifier.fillMaxSize().padding(innerPadding).padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.FolderOpen, null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(12.dp))
                        Text("Permiso de archivos", style = MaterialTheme.typography.titleMedium)
                        Text("Concede acceso al almacenamiento para explorar y organizar tus carpetas.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) permLauncher.launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")))
                        }) { Text("Conceder permiso") }
                    }
                }
            } else if (isLoading) {
                Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if (isGridView) {
                val gKey = currentNode.title + "_" + navStack.size
                val gState = gridStates.getOrPut(gKey) { LazyGridState() }
                val activeGridEntries = if (currentNode == lastLoadedNode) entries else (entriesCache[gKey] ?: entries)
                LazyVerticalGrid(
                    state = gState,
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize().padding(innerPadding),
                    contentPadding = PaddingValues(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(activeGridEntries, key = { it.id }) { item ->
                        val isSelected = item.id in selectedIds
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f))
                                .combinedClickable(
                                    onClick = {
                                        if (selectedIds.isNotEmpty()) selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                                        else if (item.isDirectory) {
                                            searchMode = false; searchQuery = ""
                                            item.localFile?.let { navStack.add(NavNode.LocalDir(it)) } ?: item.safUri?.let { navStack.add(NavNode.SafDir(item.name, it)) }
                                        } else if (isImageFile(item.name)) {
                                            val imgs = entries.filter { !it.isDirectory && isImageFile(it.name) }
                                            viewingImageIndex = imgs.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                                        } else if (isTextFile(item.name) && item.size < 512 * 1024) {
                                            viewingTextItem = item
                                        } else openItem(context, item)
                                    },
                                    onLongClick = { selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id }
                                )
                                .padding(4.dp)
                        ) {
                            Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp))) {
                                FileThumbnail(item = item, modifier = Modifier.fillMaxSize(), iconSize = 40, highRes = true)
                                if (isSelected) Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(22.dp))
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 2.dp))
                        }
                    }
                }
            } else {
                val lKey = currentNode.title + "_" + navStack.size
                val lState = listStates.getOrPut(lKey) { LazyListState() }
                val activeListEntries = if (currentNode == lastLoadedNode) entries else (entriesCache[lKey] ?: entries)
                LazyColumn(state = lState, modifier = Modifier.fillMaxSize().padding(innerPadding), contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(activeListEntries, key = { it.id }) { item ->
                        val isHiddenItem = item.name in hiddenNames || item.name.startsWith(".")
                        val isSelected = item.id in selectedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (isSelected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f) else Color.Transparent)
                                .combinedClickable(
                                    onClick = {
                                        if (selectedIds.isNotEmpty()) selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                                        else if (item.isDirectory) {
                                            searchMode = false; searchQuery = ""
                                            item.localFile?.let { navStack.add(NavNode.LocalDir(it)) } ?: item.safUri?.let { navStack.add(NavNode.SafDir(item.name, it)) }
                                        } else if (isImageFile(item.name)) {
                                            val imgs = entries.filter { !it.isDirectory && isImageFile(it.name) }
                                            viewingImageIndex = imgs.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                                        } else if (isTextFile(item.name) && item.size < 512 * 1024) {
                                            viewingTextItem = item
                                        } else openItem(context, item)
                                    },
                                    onLongClick = { selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id }
                                )
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isSelected) {
                                Icon(Icons.Default.CheckCircle, null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                            } else {
                                FileThumbnail(item = item, modifier = Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)), iconSize = 26)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, fontWeight = if (item.isDirectory) FontWeight.Medium else FontWeight.Normal, color = if (isHiddenItem) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                                if (showListMeta) {
                                    val dateStr = DateFormat.format("dd/MM/yy HH:mm", Date(item.lastModified)).toString()
                                    val folderTag = if (currentNode is NavNode.CategoryDir) " · ${item.localFile?.parentFile?.name ?: ""}" else ""
                                    Text(if (item.isDirectory) dateStr else "${Formatter.formatShortFileSize(context, item.size)} · $dateStr$folderTag", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun getUriForItem(context: Context, item: FileEntry): Uri? =
    item.safUri ?: item.localFile?.let { runCatching { FileProvider.getUriForFile(context, "${context.packageName}.provider", it) }.getOrNull() }

private fun openItem(context: Context, item: FileEntry) {
    val uri = getUriForItem(context, item) ?: return
    val mime = item.mimeType ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(item.name.substringAfterLast(".", "").lowercase()) ?: "*/*"
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(intent) }
        .onFailure { Toast.makeText(context, "No hay aplicación para abrir ${item.name}", Toast.LENGTH_SHORT).show() }
}

private fun shareItems(context: Context, items: List<FileEntry>) {
    val uris = ArrayList(items.mapNotNull { getUriForItem(context, it) })
    if (uris.isEmpty()) return
    val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).setType(items.first().mimeType ?: "*/*").putExtra(Intent.EXTRA_STREAM, uris.first())
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(Intent.createChooser(intent, "Compartir")) }
}
