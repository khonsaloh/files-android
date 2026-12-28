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
    currentTheme: ThemeMode,
    currentAccent: AppAccent,
    onSelectNode: (NavNode) -> Unit,
    onRequestPerm: () -> Unit,
    onRemoveFav: (String) -> Unit,
    onRemoveSaf: (String) -> Unit,
    onAddSaf: () -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onAccentChange: (AppAccent) -> Unit
) {
    val context = LocalContext.current
    ModalDrawerSheet(modifier = Modifier.width(295.dp)) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Spacer(Modifier.height(16.dp))
            Text("Files", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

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

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Text("Favoritos", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
            val favs = favoritePaths.map { File(it) }.filter { it.exists() && it.isDirectory }.sortedBy { it.name.lowercase() }
            if (favs.isEmpty()) {
                Text("Mantén pulsada una carpeta para fijarla", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
            } else {
                favs.forEach { f ->
                    Surface(
                        color = if ((currentNode as? NavNode.LocalDir)?.file == f) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                        shape = CircleShape,
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).fillMaxWidth().height(56.dp)
                            .combinedClickable(onClick = { onSelectNode(NavNode.LocalDir(f)) }, onLongClick = { onRemoveFav(f.absolutePath) })
                    ) {
                        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Folder, null)
                            Spacer(Modifier.width(12.dp))
                            Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Text("Carpetas SAF", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
            savedSafUris.forEach { uriStr ->
                val uri = Uri.parse(uriStr)
                val label = remember(uriStr) { DocumentFile.fromTreeUri(context, uri)?.name ?: uri.lastPathSegment ?: "SAF" }
                Surface(
                    color = if ((currentNode as? NavNode.SafDir)?.uri == uri) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                    shape = CircleShape,
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding).fillMaxWidth().height(56.dp)
                        .combinedClickable(onClick = { onSelectNode(NavNode.SafDir(label, uri)) }, onLongClick = { onRemoveSaf(uriStr) })
                ) {
                    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.FolderSpecial, null)
                        Spacer(Modifier.width(12.dp))
                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            NavigationDrawerItem(
                icon = { Icon(Icons.Default.Add, null) },
                label = { Text("Añadir carpeta SAF...") },
                selected = false,
                onClick = onAddSaf,
                modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            var showSettings by remember { mutableStateOf(false) }
            NavigationDrawerItem(
                icon = { Icon(Icons.Default.Settings, null) },
                label = { Text("Configuración") },
                selected = false,
                onClick = { showSettings = true },
                modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
            )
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
                        }
                    },
                    confirmButton = { TextButton(onClick = { showSettings = false }) { Text("Cerrar") } }
                )
            }
        }
    }
}
