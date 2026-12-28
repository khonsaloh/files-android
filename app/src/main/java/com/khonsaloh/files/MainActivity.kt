package com.khonsaloh.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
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
}

data class FileEntry(
    val name: String, val isDirectory: Boolean, val lastModified: Long,
    val size: Long, val mimeType: String?, val localFile: File? = null, val safUri: Uri? = null
)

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
    var showHidden by remember { mutableStateOf(false) }
    var searchMode by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    val navStack = remember { mutableStateListOf<NavNode>() }
    var entries by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var selectedItem by remember { mutableStateOf<FileEntry?>(null) }
    var renameTarget by remember { mutableStateOf<FileEntry?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<FileEntry?>(null) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        hasLocalPerm = hasAllFilesPermission()
        if (hasLocalPerm && navStack.isEmpty()) navStack.add(NavNode.LocalDir(Environment.getExternalStorageDirectory()))
    }
    val openTreeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            val updated = savedSafUris + uri.toString()
            savedSafUris = updated
            prefs.edit().putStringSet("saf_uris", updated).apply()
            val doc = DocumentFile.fromTreeUri(context, uri)
            navStack.clear(); navStack.add(NavNode.SafDir(doc?.name ?: "SAF", uri))
        }
    }

    LaunchedEffect(Unit) {
        hasLocalPerm = hasAllFilesPermission()
        if (hasLocalPerm) navStack.add(NavNode.LocalDir(Environment.getExternalStorageDirectory()))
        else savedSafUris.firstOrNull()?.let { s ->
            val u = Uri.parse(s)
            DocumentFile.fromTreeUri(context, u)?.takeIf { it.canRead() }?.let { navStack.add(NavNode.SafDir(it.name ?: "SAF", u)) }
        }
    }

    val currentNode = navStack.lastOrNull()
    LaunchedEffect(currentNode, sortOrder, hiddenNames, showHidden, searchQuery, refreshTrigger) {
        val node = currentNode ?: return@LaunchedEffect
        isLoading = true
        entries = withContext(Dispatchers.IO) {
            val q = searchQuery.trim().lowercase()
            val raw = when (node) {
                is NavNode.LocalDir -> (node.file.listFiles() ?: emptyArray()).map { FileEntry(it.name, it.isDirectory, it.lastModified(), it.length(), null, localFile = it) }
                is NavNode.SafDir -> (DocumentFile.fromTreeUri(context, node.uri)?.listFiles() ?: emptyArray()).mapNotNull { f ->
                    f.name?.let { FileEntry(it, f.isDirectory, f.lastModified(), f.length(), f.type, safUri = f.uri) }
                }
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
        isLoading = false
    }

    BackHandler(enabled = drawerState.isOpen || searchMode || navStack.size > 1) {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            searchMode -> { searchMode = false; searchQuery = "" }
            navStack.size > 1 -> navStack.removeAt(navStack.lastIndex)
        }
    }

    selectedItem?.let { item ->
        val isHidden = item.name in hiddenNames || item.name.startsWith(".")
        val localPath = item.localFile?.absolutePath
        val isFav = localPath != null && localPath in favoritePaths
        ModalBottomSheet(onDismissRequest = { selectedItem = null }) {
            Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Text(item.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                HorizontalDivider()
                if (item.isDirectory && localPath != null) {
                    ListItem(
                        headlineContent = { Text(if (isFav) "Quitar de favoritos" else "Añadir a favoritos") },
                        leadingContent = { Icon(if (isFav) Icons.Default.FolderOff else Icons.Default.Folder, null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable {
                            val u = if (isFav) favoritePaths - localPath else favoritePaths + localPath
                            favoritePaths = u; prefs.edit().putStringSet("favorite_paths", u).apply(); selectedItem = null
                        }
                    )
                }
                ListItem(
                    headlineContent = { Text(if (isHidden) "Dejar de ocultar" else "Ocultar de la lista") },
                    leadingContent = { Icon(if (isHidden) Icons.Default.Visibility else Icons.Default.VisibilityOff, null) },
                    modifier = Modifier.clickable {
                        val u = if (item.name in hiddenNames) hiddenNames - item.name else hiddenNames + item.name
                        hiddenNames = u; prefs.edit().putStringSet("hidden_names", u).apply(); selectedItem = null
                    }
                )
                ListItem(
                    headlineContent = { Text("Renombrar") }, leadingContent = { Icon(Icons.Default.Edit, null) },
                    modifier = Modifier.clickable { renameText = item.name; renameTarget = item; selectedItem = null }
                )
                if (!item.isDirectory && isSupportedArchive(item.name)) {
                    ListItem(
                        headlineContent = { Text("Extraer aquí") }, leadingContent = { Icon(Icons.Default.FolderZip, null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable {
                            val targetItem = item; selectedItem = null
                            scope.launch {
                                Toast.makeText(context, "Extrayendo ${targetItem.name}...", Toast.LENGTH_SHORT).show()
                                val ok = withContext(Dispatchers.IO) { extractArchive(context, targetItem, currentNode) }
                                if (ok) { refreshTrigger++; Toast.makeText(context, "Extraído correctamente", Toast.LENGTH_SHORT).show() }
                                else Toast.makeText(context, "Error al extraer", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                }
                if (!item.isDirectory) {
                    ListItem(
                        headlineContent = { Text("Compartir") }, leadingContent = { Icon(Icons.Default.Share, null) },
                        modifier = Modifier.clickable { shareItem(context, item); selectedItem = null }
                    )
                }
                ListItem(
                    headlineContent = { Text("Eliminar", color = MaterialTheme.colorScheme.error) },
                    leadingContent = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) },
                    modifier = Modifier.clickable { deleteTarget = item; selectedItem = null }
                )
            }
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

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null }, title = { Text("Eliminar elemento") },
            text = { Text("¿Seguro que quieres borrar \"${target.name}\"?") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            target.localFile?.deleteRecursively() ?: target.safUri?.let {
                                (if (target.isDirectory) DocumentFile.fromTreeUri(context, it) else DocumentFile.fromSingleUri(context, it))?.delete()
                            } ?: false
                        }
                        if (ok) refreshTrigger++ else Toast.makeText(context, "No se pudo eliminar", Toast.LENGTH_SHORT).show()
                    }
                    deleteTarget = null
                }) { Text("Eliminar", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancelar") } }
        )
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            AppDrawerSheet(
                hasLocalPerm = hasLocalPerm, currentNode = currentNode, favoritePaths = favoritePaths,
                savedSafUris = savedSafUris, currentTheme = currentTheme, currentAccent = currentAccent,
                onSelectNode = { navStack.clear(); navStack.add(it); scope.launch { drawerState.close() } },
                onRequestPerm = {
                    scope.launch { drawerState.close() }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) permLauncher.launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")))
                },
                onRemoveFav = { p -> val u = favoritePaths - p; favoritePaths = u; prefs.edit().putStringSet("favorite_paths", u).apply() },
                onRemoveSaf = { s -> val u = savedSafUris - s; savedSafUris = u; prefs.edit().putStringSet("saf_uris", u).apply() },
                onAddSaf = { scope.launch { drawerState.close() }; openTreeLauncher.launch(null) },
                onThemeChange = onThemeChange, onAccentChange = onAccentChange
            )
        }
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        if (searchMode) OutlinedTextField(value = searchQuery, onValueChange = { searchQuery = it }, placeholder = { Text("Filtrar archivos...") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        else Column {
                            Text(currentNode?.title ?: "Files", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            if (currentNode != null) Text("${entries.size} elementos · ${sortOrder.label}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        if (!searchMode && currentNode != null) IconButton(onClick = { searchMode = true }) { Icon(Icons.Default.Search, null) }
                        IconButton(onClick = { showHidden = !showHidden }) {
                            Icon(if (showHidden) Icons.Default.Visibility else Icons.Default.VisibilityOff, null, tint = if (showHidden) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Box {
                            IconButton(onClick = { showSortMenu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, null) }
                            DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                                SortOrder.entries.forEach { order ->
                                    DropdownMenuItem(
                                        text = { Text(order.label) },
                                        onClick = { sortOrder = order; prefs.edit().putString("sort_order", order.name).apply(); showSortMenu = false },
                                        trailingIcon = { if (sortOrder == order) Icon(Icons.Default.Check, null) }
                                    )
                                }
                            }
                        }
                    }
                )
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
            } else {
                LazyColumn(Modifier.fillMaxSize().padding(innerPadding), contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(entries, key = { it.localFile?.absolutePath ?: it.safUri.toString() }) { item ->
                        val isHiddenItem = item.name in hiddenNames || item.name.startsWith(".")
                        val isFavItem = item.localFile?.absolutePath in favoritePaths
                        Row(
                            modifier = Modifier.fillMaxWidth().combinedClickable(
                                onClick = {
                                    if (item.isDirectory) {
                                        searchMode = false; searchQuery = ""
                                        item.localFile?.let { navStack.add(NavNode.LocalDir(it)) } ?: item.safUri?.let { navStack.add(NavNode.SafDir(item.name, it)) }
                                    } else if (isSupportedArchive(item.name)) {
                                        selectedItem = item
                                    } else openItem(context, item)
                                },
                                onLongClick = { selectedItem = item }
                            ).padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(if (item.isDirectory) Icons.Default.Folder else Icons.AutoMirrored.Filled.InsertDriveFile, null, modifier = Modifier.size(30.dp), tint = if (item.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = if (item.isDirectory) FontWeight.Medium else FontWeight.Normal, color = if (isHiddenItem) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f, fill = false))
                                    }
                                val dateStr = DateFormat.format("dd/MM/yy HH:mm", Date(item.lastModified)).toString()
                                Text(if (item.isDirectory) dateStr else "${Formatter.formatShortFileSize(context, item.size)} · $dateStr", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    val mime = item.mimeType ?: android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(item.name.substringAfterLast(".", "").lowercase()) ?: "*/*"
    runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), item.name)) }
        .onFailure { Toast.makeText(context, "No hay aplicación para abrir ${item.name}", Toast.LENGTH_SHORT).show() }
}

private fun shareItem(context: Context, item: FileEntry) {
    val uri = getUriForItem(context, item) ?: return
    runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(item.mimeType ?: "*/*").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Compartir ${item.name}")) }
}
