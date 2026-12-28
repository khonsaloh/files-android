package com.khonsaloh.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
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
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date

enum class SortOrder(val label: String) {
    RECENT("Más recientes"),
    NAME("Nombre (A-Z)"),
    SIZE("Mayor tamaño")
}

data class FileEntry(
    val name: String,
    val uri: Uri,
    val isDirectory: Boolean,
    val lastModified: Long,
    val size: Long,
    val mimeType: String?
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FilesScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("files_prefs", Context.MODE_PRIVATE) }

    var rootUriStr by remember { mutableStateOf(prefs.getString("root_uri", null)) }
    var sortOrder by remember {
        val saved = prefs.getString("sort_order", SortOrder.RECENT.name) ?: SortOrder.RECENT.name
        mutableStateOf(runCatching { SortOrder.valueOf(saved) }.getOrDefault(SortOrder.RECENT))
    }
    var hiddenNames by remember {
        mutableStateOf(prefs.getStringSet("hidden_names", emptySet())?.toSet() ?: emptySet())
    }
    var showHidden by remember { mutableStateOf(false) }
    var searchMode by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    val navStack = remember { mutableStateListOf<Pair<String, Uri>>() }
    var entries by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }

    // Estados para menu contextual (pulsacion larga), renombrar y borrar
    var selectedItem by remember { mutableStateOf<FileEntry?>(null) }
    var renameTarget by remember { mutableStateOf<FileEntry?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<FileEntry?>(null) }

    val openTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
            prefs.edit().putString("root_uri", uri.toString()).apply()
            rootUriStr = uri.toString()
            navStack.clear()
        }
    }

    LaunchedEffect(rootUriStr) {
        val uStr = rootUriStr ?: return@LaunchedEffect
        val rootDoc = DocumentFile.fromTreeUri(context, Uri.parse(uStr))
        if (rootDoc != null && rootDoc.canRead()) {
            navStack.clear()
            navStack.add((rootDoc.name ?: "Files") to rootDoc.uri)
        } else {
            rootUriStr = null
        }
    }

    val currentDir = navStack.lastOrNull()

    LaunchedEffect(currentDir, sortOrder, hiddenNames, showHidden, searchQuery, refreshTrigger) {
        val (_, dirUri) = currentDir ?: return@LaunchedEffect
        isLoading = true
        entries = withContext(Dispatchers.IO) {
            val doc = DocumentFile.fromTreeUri(context, dirUri) ?: return@withContext emptyList()
            val q = searchQuery.trim().lowercase()
            doc.listFiles()
                .mapNotNull { f ->
                    val name = f.name ?: return@mapNotNull null
                    if (!showHidden && (name in hiddenNames || name.startsWith("."))) return@mapNotNull null
                    if (q.isNotEmpty() && !name.lowercase().contains(q)) return@mapNotNull null
                    FileEntry(
                        name = name,
                        uri = f.uri,
                        isDirectory = f.isDirectory,
                        lastModified = f.lastModified(),
                        size = f.length(),
                        mimeType = f.type
                    )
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

    BackHandler(enabled = searchMode || navStack.size > 1) {
        if (searchMode) {
            searchMode = false
            searchQuery = ""
        } else if (navStack.size > 1) {
            navStack.removeAt(navStack.lastIndex)
        }
    }

    // Hoja inferior de acciones al mantener pulsado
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
                            shareFileWithSystem(context, item)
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

    // Dialogo de renombrar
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
                                DocumentFile.fromSingleUri(context, target.uri)?.renameTo(newName) == true
                            }
                            if (ok) {
                                refreshTrigger++
                            } else {
                                Toast.makeText(context, "No se pudo renombrar", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    renameTarget = null
                }) { Text("Guardar") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancelar") }
            }
        )
    }

    // Dialogo de confirmar borrado
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Eliminar elemento") },
            text = { Text("¿Seguro que quieres borrar \"${target.name}\"? Esta acción no se puede deshacer.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            val doc = if (target.isDirectory) {
                                DocumentFile.fromTreeUri(context, target.uri)
                            } else {
                                DocumentFile.fromSingleUri(context, target.uri)
                            }
                            doc?.delete() == true
                        }
                        if (ok) {
                            refreshTrigger++
                        } else {
                            Toast.makeText(context, "No se pudo eliminar", Toast.LENGTH_SHORT).show()
                        }
                    }
                    deleteTarget = null
                }) { Text("Eliminar", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancelar") }
            }
        )
    }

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
                                text = currentDir?.first ?: "Files",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (currentDir != null) {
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
                    }
                },
                actions = {
                    if (!searchMode && currentDir != null) {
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
                    IconButton(onClick = { openTreeLauncher.launch(null) }) {
                        Icon(Icons.Default.FolderOpen, contentDescription = "Elegir carpeta SAF")
                    }
                }
            )
        }
    ) { innerPadding ->
        if (rootUriStr == null) {
            Box(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(56.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("Selecciona una carpeta raíz SAF", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Elige almacenamiento interno, SD o la carpeta home de Termux.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { openTreeLauncher.launch(null) }) {
                        Text("Elegir carpeta")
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
                items(entries, key = { it.uri.toString() }) { item ->
                    val isHiddenItem = item.name in hiddenNames || item.name.startsWith(".")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = {
                                    if (item.isDirectory) {
                                        searchMode = false
                                        searchQuery = ""
                                        navStack.add(item.name to item.uri)
                                    } else {
                                        openFileWithSystem(context, item)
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

private fun openFileWithSystem(context: Context, item: FileEntry) {
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(item.uri, item.mimeType ?: "*/*")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, item.name))
    }.onFailure {
        Toast.makeText(context, "No hay aplicación para abrir ${item.name}", Toast.LENGTH_SHORT).show()
    }
}

private fun shareFileWithSystem(context: Context, item: FileEntry) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = item.mimeType ?: "*/*"
        putExtra(Intent.EXTRA_STREAM, item.uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, "Compartir ${item.name}"))
    }.onFailure {
        Toast.makeText(context, "No se pudo compartir ${item.name}", Toast.LENGTH_SHORT).show()
    }
}
