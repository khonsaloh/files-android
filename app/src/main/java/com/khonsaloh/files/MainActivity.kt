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
import androidx.compose.foundation.isSystemInDarkTheme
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
    RECENT("Más recientes"),
    NAME("Nombre (A-Z)"),
    SIZE("Mayor tamaño")
}

sealed class NavNode(val title: String) {
    class LocalDir(val file: File) : NavNode(if (file == Environment.getExternalStorageDirectory()) "Almacenamiento" else file.name)
    class SafDir(val name: String, val uri: Uri) : NavNode(name)
}

data class FileEntry(
    val name: String,
    val isDirectory: Boolean,
    val lastModified: Long,
    val size: Long,
    val mimeType: String?,
    val localFile: File? = null,
    val safUri: Uri? = null
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val darkTheme = isSystemInDarkTheme()
            val colorScheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (darkTheme) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
            } else {
                if (darkTheme) darkColorScheme() else lightColorScheme()
            }
            MaterialTheme(colorScheme = colorScheme) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    FilesScreen()
                }
            }
        }
    }
}

fun hasAllFilesPermission(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else true
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FilesScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val prefs = remember { context.getSharedPreferences("files_prefs", Context.MODE_PRIVATE) }

    var hasLocalPerm by remember { mutableStateOf(hasAllFilesPermission()) }
    var sortOrder by remember {
        val saved = prefs.getString("sort_order", SortOrder.RECENT.name) ?: SortOrder.RECENT.name
        mutableStateOf(runCatching { SortOrder.valueOf(saved) }.getOrDefault(SortOrder.RECENT))
    }
    var hiddenNames by remember {
        mutableStateOf(prefs.getStringSet("hidden_names", emptySet())?.toSet() ?: emptySet())
    }
    var savedSafUris by remember {
        val legacy = prefs.getString("saf_uri", null)
        val initial = prefs.getStringSet("saf_uris", emptySet())?.toMutableSet() ?: mutableSetOf()
        if (legacy != null) initial.add(legacy)
        mutableStateOf(initial.toSet())
    }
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

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        hasLocalPerm = hasAllFilesPermission()
        if (hasLocalPerm && navStack.isEmpty()) {
            navStack.add(NavNode.LocalDir(Environment.getExternalStorageDirectory()))
        }
    }

    val openTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
            val updated = savedSafUris.toMutableSet().apply { add(uri.toString()) }
            savedSafUris = updated
            prefs.edit().putStringSet("saf_uris", updated).apply()
            val doc = DocumentFile.fromTreeUri(context, uri)
            navStack.clear()
            navStack.add(NavNode.SafDir(doc?.name ?: "SAF", uri))
        }
    }

    LaunchedEffect(Unit) {
        hasLocalPerm = hasAllFilesPermission()
        if (hasLocalPerm) {
            navStack.add(NavNode.LocalDir(Environment.getExternalStorageDirectory()))
        } else {
            val firstSaf = savedSafUris.firstOrNull()
            if (firstSaf != null) {
                val uri = Uri.parse(firstSaf)
                val doc = DocumentFile.fromTreeUri(context, uri)
                if (doc != null && doc.canRead()) {
                    navStack.add(NavNode.SafDir(doc.name ?: "SAF", uri))
                }
            }
        }
    }

    val currentNode = navStack.lastOrNull()

    LaunchedEffect(currentNode, sortOrder, hiddenNames, showHidden, searchQuery, refreshTrigger) {
        val node = currentNode ?: return@LaunchedEffect
        isLoading = true
        entries = withContext(Dispatchers.IO) {
            val q = searchQuery.trim().lowercase()
            val rawList: List<FileEntry> = when (node) {
                is NavNode.LocalDir -> {
                    (node.file.listFiles() ?: emptyArray()).map { f ->
                        FileEntry(
                            name = f.name,
                            isDirectory = f.isDirectory,
                            lastModified = f.lastModified(),
                            size = f.length(),
                            mimeType = null,
                            localFile = f
                        )
                    }
                }
                is NavNode.SafDir -> {
                    val doc = DocumentFile.fromTreeUri(context, node.uri)
                    (doc?.listFiles() ?: emptyArray()).mapNotNull { f ->
                        val name = f.name ?: return@mapNotNull null
                        FileEntry(
                            name = name,
                            isDirectory = f.isDirectory,
                            lastModified = f.lastModified(),
                            size = f.length(),
                            mimeType = f.type,
                            safUri = f.uri
                        )
                    }
                }
            }
            rawList
                .filter { item ->
                    val passHidden = showHidden || (item.name !in hiddenNames && !item.name.startsWith("."))
                    val passQuery = q.isEmpty() || item.name.lowercase().contains(q)
                    passHidden && passQuery
                }
                .sortedWith(
                    compareByDescending<FileEntry> { it.isDirectory }
                        .thenComparator { a, b ->
                            when (sortOrder) {
                                SortOrder.RECENT -> b.lastModified.compareTo(a.lastModified)
                                SortOrder.NAME -> a.name.compareTo(b.name, ignoreCase = true)
                                SortOrder.SIZE -> b.size.compareTo(a.size)
                            }
                        }
                )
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
        ModalBottomSheet(onDismissRequest = { selectedItem = null }) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text(if (isHidden) "Dejar de ocultar" else "Ocultar de la lista") },
                    leadingContent = {
                        Icon(if (isHidden) Icons.Default.Visibility else Icons.Default.VisibilityOff, contentDescription = null)
                    },
                    modifier = Modifier.clickable {
                        val updated = hiddenNames.toMutableSet()
                        if (item.name in updated) updated.remove(item.name) else updated.add(item.name)
                        hiddenNames = updated
                        prefs.edit().putStringSet("hidden_names", updated).apply()
                        selectedItem = null
                    }
                )
                ListItem(
                    headlineContent = { Text("Renombrar") },
                    leadingContent = { Icon(Icons.Default.Edit, contentDescription = null) },
                    modifier = Modifier.clickable {
                        renameText = item.name
                        renameTarget = item
                        selectedItem = null
                    }
                )
                if (!item.isDirectory) {
                    ListItem(
                        headlineContent = { Text("Compartir") },
                        leadingContent = { Icon(Icons.Default.Share, contentDescription = null) },
                        modifier = Modifier.clickable {
                            shareItem(context, item)
                            selectedItem = null
                        }
                    )
                }
                ListItem(
                    headlineContent = { Text("Eliminar", color = MaterialTheme.colorScheme.error) },
                    leadingContent = {
                        Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    },
                    modifier = Modifier.clickable {
                        deleteTarget = item
                        selectedItem = null
                    }
                )
            }
        }
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Renombrar") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val newName = renameText.trim()
                    if (newName.isNotEmpty() && newName != target.name) {
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                if (target.localFile != null) {
                                    target.localFile.renameTo(File(target.localFile.parentFile, newName))
                                } else if (target.safUri != null) {
                                    DocumentFile.fromSingleUri(context, target.safUri)?.renameTo(newName) == true
                                } else false
                            }
                            if (ok) refreshTrigger++ else Toast.makeText(context, "No se pudo renombrar", Toast.LENGTH_SHORT).show()
                        }
                    }
                    renameTarget = null
                }) { Text("Guardar") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancelar") } }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Eliminar elemento") },
            text = { Text("¿Seguro que quieres borrar \"${target.name}\"?") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            if (target.localFile != null) {
                                target.localFile.deleteRecursively()
                            } else if (target.safUri != null) {
                                val doc = if (target.isDirectory) DocumentFile.fromTreeUri(context, target.safUri)
                                          else DocumentFile.fromSingleUri(context, target.safUri)
                                doc?.delete() == true
                            } else false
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
            ModalDrawerSheet(modifier = Modifier.width(290.dp)) {
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "Files",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                if (hasLocalPerm) {
                    val rootLocal = Environment.getExternalStorageDirectory()
                    val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    val docs = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)

                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.Smartphone, contentDescription = null) },
                        label = { Text("Almacenamiento interno") },
                        selected = (currentNode as? NavNode.LocalDir)?.file == rootLocal,
                        onClick = {
                            navStack.clear()
                            navStack.add(NavNode.LocalDir(rootLocal))
                            scope.launch { drawerState.close() }
                        },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )
                    if (downloads.exists()) {
                        NavigationDrawerItem(
                            icon = { Icon(Icons.Default.Download, contentDescription = null) },
                            label = { Text("Descargas") },
                            selected = (currentNode as? NavNode.LocalDir)?.file == downloads,
                            onClick = {
                                navStack.clear()
                                navStack.add(NavNode.LocalDir(downloads))
                                scope.launch { drawerState.close() }
                            },
                            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                        )
                    }
                    if (docs.exists()) {
                        NavigationDrawerItem(
                            icon = { Icon(Icons.Default.Description, contentDescription = null) },
                            label = { Text("Documentos") },
                            selected = (currentNode as? NavNode.LocalDir)?.file == docs,
                            onClick = {
                                navStack.clear()
                                navStack.add(NavNode.LocalDir(docs))
                                scope.launch { drawerState.close() }
                            },
                            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                        )
                    }
                } else {
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.LockOpen, contentDescription = null) },
                        label = { Text("Permitir almacenamiento") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
                                permLauncher.launch(intent)
                            }
                        },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Text(
                    text = "Carpetas SAF (Termux / SD)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
                )

                savedSafUris.forEach { uriStr ->
                    val uri = Uri.parse(uriStr)
                    val doc = remember(uriStr) { DocumentFile.fromTreeUri(context, uri) }
                    val label = doc?.name ?: uri.lastPathSegment ?: "SAF"
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.Terminal, contentDescription = null) },
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        badge = {
                            IconButton(
                                onClick = {
                                    val updated = savedSafUris.toMutableSet().apply { remove(uriStr) }
                                    savedSafUris = updated
                                    prefs.edit().putStringSet("saf_uris", updated).apply()
                                },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Quitar acceso", modifier = Modifier.size(16.dp))
                            }
                        },
                        selected = (currentNode as? NavNode.SafDir)?.uri == uri,
                        onClick = {
                            navStack.clear()
                            navStack.add(NavNode.SafDir(label, uri))
                            scope.launch { drawerState.close() }
                        },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )
                }

                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    label = { Text("Añadir carpeta SAF...") },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        openTreeLauncher.launch(null)
                    },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                )
            }
        }
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        if (searchMode) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Filtrar archivos...") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Column {
                                Text(
                                    text = currentNode?.title ?: "Files",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (currentNode != null) {
                                    Text(
                                        text = "${entries.size} elementos · ${sortOrder.label}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    },
                    navigationIcon = {
                        if (searchMode) {
                            IconButton(onClick = { searchMode = false; searchQuery = "" }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Cerrar búsqueda")
                            }
                        } else if (navStack.size > 1) {
                            IconButton(onClick = { navStack.removeAt(navStack.lastIndex) }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Atrás")
                            }
                        } else {
                            IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                Icon(Icons.Default.Menu, contentDescription = "Menú lateral")
                            }
                        }
                    },
                    actions = {
                        if (!searchMode && currentNode != null) {
                            IconButton(onClick = { searchMode = true }) {
                                Icon(Icons.Default.Search, contentDescription = "Buscar")
                            }
                        }
                        IconButton(onClick = { showHidden = !showHidden }) {
                            Icon(
                                imageVector = if (showHidden) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                contentDescription = "Mostrar u ocultar ocultos",
                                tint = if (showHidden) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Box {
                            IconButton(onClick = { showSortMenu = true }) {
                                Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Ordenar")
                            }
                            DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                                SortOrder.entries.forEach { order ->
                                    DropdownMenuItem(
                                        text = { Text(order.label) },
                                        onClick = {
                                            sortOrder = order
                                            prefs.edit().putString("sort_order", order.name).apply()
                                            showSortMenu = false
                                        },
                                        trailingIcon = {
                                            if (sortOrder == order) Icon(Icons.Default.Check, contentDescription = null)
                                        }
                                    )
                                }
                            }
                        }
                    }
                )
            }
        ) { innerPadding ->
            if (currentNode == null) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(innerPadding).padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(12.dp))
                        Text("Acceso a archivos", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Concede acceso al almacenamiento interno o abre una carpeta SAF (como Termux).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
                                permLauncher.launch(intent)
                            }
                        }) { Text("Permitir almacenamiento interno") }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { openTreeLauncher.launch(null) }) {
                            Text("Abrir carpeta SAF (Termux)")
                        }
                    }
                }
            } else if (isLoading) {
                Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(innerPadding),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    items(entries, key = { it.localFile?.absolutePath ?: it.safUri.toString() }) { item ->
                        val isHiddenItem = item.name in hiddenNames || item.name.startsWith(".")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = {
                                        if (item.isDirectory) {
                                            searchMode = false
                                            searchQuery = ""
                                            if (item.localFile != null) navStack.add(NavNode.LocalDir(item.localFile))
                                            else if (item.safUri != null) navStack.add(NavNode.SafDir(item.name, item.safUri))
                                        } else {
                                            openItem(context, item)
                                        }
                                    },
                                    onLongClick = { selectedItem = item }
                                )
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (item.isDirectory) Icons.Default.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
                                contentDescription = null,
                                modifier = Modifier.size(30.dp),
                                tint = if (item.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (item.isDirectory) FontWeight.Medium else FontWeight.Normal,
                                    color = if (isHiddenItem) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                                )
                                val dateStr = DateFormat.format("dd/MM/yy HH:mm", Date(item.lastModified)).toString()
                                val meta = if (item.isDirectory) dateStr else "${Formatter.formatShortFileSize(context, item.size)} · $dateStr"
                                Text(
                                    text = meta,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun getUriForItem(context: Context, item: FileEntry): Uri? {
    return item.safUri ?: item.localFile?.let {
        runCatching { FileProvider.getUriForFile(context, "${context.packageName}.provider", it) }.getOrNull()
    }
}

private fun openItem(context: Context, item: FileEntry) {
    val uri = getUriForItem(context, item) ?: return
    val mime = item.mimeType ?: android.webkit.MimeTypeMap.getSingleton()
        .getMimeTypeFromExtension(item.name.substringAfterLast(".", "").lowercase()) ?: "*/*"
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, item.name)) }
        .onFailure { Toast.makeText(context, "No hay aplicación para abrir ${item.name}", Toast.LENGTH_SHORT).show() }
}

private fun shareItem(context: Context, item: FileEntry) {
    val uri = getUriForItem(context, item) ?: return
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = item.mimeType ?: "*/*"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, "Compartir ${item.name}")) }
}
