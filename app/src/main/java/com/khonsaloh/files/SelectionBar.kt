package com.khonsaloh.files

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectionTopBar(
    selectedItems: List<FileEntry>,
    favoritePaths: Set<String>,
    onClearSelection: () -> Unit,
    onSelectAll: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onToggleHide: () -> Unit,
    onRename: () -> Unit,
    onCompress: () -> Unit,
    onProperties: () -> Unit,
    onCopyPath: () -> Unit,
    onToggleFav: () -> Unit,
    onExtract: () -> Unit
) {
    var showOverflow by remember { mutableStateOf(false) }
    val single = selectedItems.singleOrNull()
    val hasFiles = selectedItems.any { !it.isDirectory }
    val singleLocalDir = single?.takeIf { it.isDirectory }?.localFile?.absolutePath
    val isSingleFav = singleLocalDir != null && singleLocalDir in favoritePaths
    val singleArchive = single?.takeIf { !it.isDirectory && isSupportedArchive(it.name) }

    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            titleContentColor = MaterialTheme.colorScheme.onSecondaryContainer
        ),
        navigationIcon = {
            IconButton(onClick = onClearSelection) { Icon(Icons.Default.Close, "Cancelar selección") }
        },
        title = { Text("${selectedItems.size}") },
        actions = {
            IconButton(onClick = onCopy) { Icon(Icons.Default.ContentCopy, "Copiar") }
            IconButton(onClick = onMove) { Icon(Icons.AutoMirrored.Filled.DriveFileMove, "Mover") }
            if (single != null) {
                IconButton(onClick = onRename) { Icon(Icons.Default.Edit, "Renombrar") }
            }
            IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Eliminar") }
            IconButton(onClick = { showOverflow = true }) { Icon(Icons.Default.MoreVert, "Más opciones") }
            DropdownMenu(expanded = showOverflow, onDismissRequest = { showOverflow = false }) {
                DropdownMenuItem(text = { Text("Seleccionar todo") }, onClick = { showOverflow = false; onSelectAll() })
                DropdownMenuItem(text = { Text("Comprimir (.zip)") }, onClick = { showOverflow = false; onCompress() })
                if (hasFiles) {
                    DropdownMenuItem(text = { Text("Compartir") }, onClick = { showOverflow = false; onShare() })
                }
                DropdownMenuItem(text = { Text("Ocultar / Mostrar") }, onClick = { showOverflow = false; onToggleHide() })
                if (singleLocalDir != null) {
                    DropdownMenuItem(
                        text = { Text(if (isSingleFav) "Quitar de marcadores" else "Añadir a marcadores") },
                        onClick = { showOverflow = false; onToggleFav() }
                    )
                }
                if (singleArchive != null) {
                    DropdownMenuItem(text = { Text("Extraer aquí") }, onClick = { showOverflow = false; onExtract() })
                }
                DropdownMenuItem(text = { Text("Copiar ruta") }, onClick = { showOverflow = false; onCopyPath() })
                DropdownMenuItem(text = { Text("Propiedades") }, onClick = { showOverflow = false; onProperties() })
            }
        }
    )
}
