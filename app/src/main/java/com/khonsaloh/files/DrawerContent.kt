package com.khonsaloh.files

import android.net.Uri
import android.os.Environment
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppDrawerSheet(
    hasLocalPerm: Boolean,
    currentNode: NavNode?,
    favoritePaths: Set<String>,
    savedSafUris: Set<String>,
    aliases: Map<String, String>,
    currentTheme: ThemeMode,
    currentAccent: AppAccent,
    showListMeta: Boolean,
    onSelectNode: (NavNode) -> Unit,
    onRequestPerm: () -> Unit,
    onRenameShortcut: (String, String) -> Unit,
    onRemoveFav: (String) -> Unit,
    onRemoveSaf: (String) -> Unit,
    onAddSaf: () -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onAccentChange: (AppAccent) -> Unit,
    onShowListMetaChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    var showSettings by remember { mutableStateOf(false) }
    // Triple: (keyId, currentLabel, isFav)
    var actionTarget by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }
    var renameTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var renameText by remember { mutableStateOf("") }

    actionTarget?.let { (keyId, label, isFav) ->
        AlertDialog(
            onDismissRequest = { actionTarget = null },
            title = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    ListItem(
                        headlineContent = { Text("Renombrar") },
                        leadingContent = { Icon(Icons.Default.Edit, null) },
                        modifier = Modifier.clickable {
                            renameText = label
                            renameTarget = keyId to label
                            actionTarget = null
                        }
                    )
                    ListItem(
                        headlineContent = { Text("Eliminar", color = MaterialTheme.colorScheme.error) },
                        leadingContent = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) },
                        modifier = Modifier.clickable {
                            if (isFav) onRemoveFav(keyId) else onRemoveSaf(keyId)
                            actionTarget = null
                        }
                    )
                }
            },
            confirmButton = { TextButton(onClick = { actionTarget = null }) { Text("Cancelar") } }
        )
    }

    renameTarget?.let { (keyId, _) ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Renombrar acceso") },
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
                    val clean = renameText.trim()
                    if (clean.isNotEmpty()) onRenameShortcut(keyId, clean)
                    renameTarget = null
                }) { Text("Guardar") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancelar") } }
        )
    }

    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("Configuración") },
            text = {
                Column {
                    Text("Tema", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        ThemeMode.entries.forEachIndexed { idx, mode ->
                            SegmentedButton(
                                selected = mode == currentTheme,
                                onClick = { onThemeChange(mode) },
                                shape = SegmentedButtonDefaults.itemShape(idx, ThemeMode.entries.size),
                                icon = {}
                            ) { Text(mode.label, style = MaterialTheme.typography.labelMedium) }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("Color (${currentAccent.label})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AppAccent.entries.forEach { itemAccent ->
                            val sel = itemAccent == currentAccent
                            Box(
                                modifier = Modifier.size(32.dp).clip(CircleShape).background(itemAccent.seedColor)
                                    .border(if (sel) 2.5.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    .clickable { onAccentChange(itemAccent) },
                                contentAlignment = Alignment.Center
                            ) { if (sel) Icon(Icons.Default.Check, itemAccent.label, tint = Color.White, modifier = Modifier.size(16.dp)) }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onShowListMetaChange(!showListMeta) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Mostrar tamaño y fecha", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = showListMeta, onCheckedChange = onShowListMetaChange)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSettings = false }) { Text("Cerrar") } }
        )
    }

    ModalDrawerSheet(modifier = Modifier.width(295.dp)) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Spacer(Modifier.height(16.dp))
            Text("Files", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            Spacer(Modifier.height(6.dp)); HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            if (hasLocalPerm) {
                val root = Environment.getExternalStorageDirectory()
                val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val docs = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Smartphone, null) },
                    label = { Text("Almacenamiento interno") },
                    selected = (currentNode as? NavNode.LocalDir)?.file == root,
                    onClick = { onSelectNode(NavNode.LocalDir(root)) },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                )
                if (dl.exists()) NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Download, null) },
                    label = { Text("Descargas") },
                    selected = (currentNode as? NavNode.LocalDir)?.file == dl,
                    onClick = { onSelectNode(NavNode.LocalDir(dl)) },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                )
                if (docs.exists()) NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Description, null) },
                    label = { Text("Documentos") },
                    selected = (currentNode as? NavNode.LocalDir)?.file == docs,
                    onClick = { onSelectNode(NavNode.LocalDir(docs)) },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                )
            } else {
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.LockOpen, null) },
                    label = { Text("Permitir almacenamiento") },
                    selected = false,
                    onClick = onRequestPerm,
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                )
            }

            if (hasLocalPerm) {
                Spacer(Modifier.height(6.dp)); HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Text("Categorías", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
                val cats = listOf(
                    Triple(MediaCategory.RECENT, "Recientes", Icons.Default.History),
                    Triple(MediaCategory.IMAGES, "Imágenes", Icons.Default.Image),
                    Triple(MediaCategory.AUDIO, "Audio", Icons.Default.AudioFile),
                    Triple(MediaCategory.VIDEOS, "Vídeos", Icons.Default.VideoLibrary)
                )
                cats.forEach { (cat, label, icon) ->
                    NavigationDrawerItem(
                        icon = { Icon(icon, null) },
                        label = { Text(label) },
                        selected = (currentNode as? NavNode.CategoryDir)?.category == cat,
                        onClick = { onSelectNode(NavNode.CategoryDir(cat)) },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )
                }
            }

            Spacer(Modifier.height(6.dp)); HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Text("Marcadores", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
            val favs = favoritePaths.map { File(it) }.filter { it.exists() && it.isDirectory }.sortedBy { (aliases[it.absolutePath] ?: it.name).lowercase() }
            if (favs.isEmpty()) {
                Text("Mantén pulsada una carpeta para fijarla", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
            } else {
                favs.forEach { f ->
                    val displayLabel = aliases[f.absolutePath] ?: f.name
                    Surface(
                        color = if ((currentNode as? NavNode.LocalDir)?.file == f) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                        shape = CircleShape,
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).fillMaxWidth().height(56.dp)
                            .combinedClickable(
                                onClick = { onSelectNode(NavNode.LocalDir(f)) },
                                onLongClick = { actionTarget = Triple(f.absolutePath, displayLabel, true) }
                            )
                    ) {
                        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Folder, null)
                            Spacer(Modifier.width(12.dp))
                            Text(displayLabel, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp)); HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Text("Unidades", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
            savedSafUris.forEach { uriStr ->
                val uri = Uri.parse(uriStr)
                val defaultLabel = remember(uriStr) { uri.lastPathSegment?.substringAfterLast(":")?.substringAfterLast("/")?.ifBlank { "Unidad" } ?: "Unidad" }
                val displayLabel = aliases[uriStr] ?: defaultLabel
                Surface(
                    color = if ((currentNode as? NavNode.SafDir)?.uri == uri) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                    shape = CircleShape,
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).fillMaxWidth().height(56.dp)
                        .combinedClickable(
                            onClick = { onSelectNode(NavNode.SafDir(displayLabel, uri)) },
                            onLongClick = { actionTarget = Triple(uriStr, displayLabel, false) }
                        )
                ) {
                    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.FolderSpecial, null)
                        Spacer(Modifier.width(12.dp))
                        Text(displayLabel, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            NavigationDrawerItem(
                icon = { Icon(Icons.Default.Add, null) },
                label = { Text("Añadir unidad...") },
                selected = false,
                onClick = onAddSaf,
                modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
            )

            Spacer(Modifier.height(6.dp)); HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            NavigationDrawerItem(
                icon = { Icon(Icons.Default.Settings, null) },
                label = { Text("Configuración") },
                selected = false,
                onClick = { showSettings = true },
                modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
            )
        }
    }
}
