package com.khonsaloh.files

import androidx.compose.material.icons.Icons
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
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onToggleHide: () -> Unit,
    onRename: () -> Unit,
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
            IconButton(onClick = onClearSelection) {
                Icon(Icons.Default.Close, contentDescription = "Cancelar selección")
            }
        },
        title = { Text("${selectedItems.size}") },
        actions = {
            if (hasFiles) {
                IconButton(onClick = onShare) {
                    Icon(Icons.Default.Share, contentDescription = "Compartir")
                }
            }
            IconButton(onClick = onToggleHide) {
                Icon(Icons.Default.VisibilityOff, contentDescription = "Ocultar o mostrar")
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Eliminar")
            }
            IconButton(onClick = { showOverflow = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = "Más opciones")
            }
            DropdownMenu(expanded = showOverflow, onDismissRequest = { showOverflow = false }) {
                DropdownMenuItem(
                    text = { Text("Seleccionar todo") },
                    onClick = { showOverflow = false; onSelectAll() }
                )
                if (single != null) {
                    DropdownMenuItem(
                        text = { Text("Renombrar") },
                        onClick = { showOverflow = false; onRename() }
                    )
                }
                if (singleLocalDir != null) {
                    DropdownMenuItem(
                        text = { Text(if (isSingleFav) "Quitar de favoritos" else "Añadir a favoritos") },
                        onClick = { showOverflow = false; onToggleFav() }
                    )
                }
                if (singleArchive != null) {
                    DropdownMenuItem(
                        text = { Text("Extraer aquí") },
                        onClick = { showOverflow = false; onExtract() }
                    )
                }
            }
        }
    )
}
