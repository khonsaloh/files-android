package com.khonsaloh.files

import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Date

@Composable
fun PropertiesDialog(items: List<FileEntry>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var stats by remember { mutableStateOf<Triple<Long, Int, Int>?>(null) }

    LaunchedEffect(items) {
        stats = withContext(Dispatchers.IO) {
            var totalBytes = 0L
            var fileCount = 0
            var dirCount = 0
            fun scanLocal(f: File) {
                if (f.isDirectory) { dirCount++; (f.listFiles() ?: emptyArray()).forEach { scanLocal(it) } }
                else { fileCount++; totalBytes += f.length() }
            }
            fun scanSaf(d: DocumentFile) {
                if (d.isDirectory) { dirCount++; d.listFiles().forEach { scanSaf(it) } }
                else { fileCount++; totalBytes += d.length() }
            }
            for (item in items) {
                if (item.localFile != null) scanLocal(item.localFile)
                else if (item.safUri != null) {
                    val doc = if (item.isDirectory) DocumentFile.fromTreeUri(context, item.safUri)
                              else DocumentFile.fromSingleUri(context, item.safUri)
                    if (doc != null) scanSaf(doc)
                }
            }
            Triple(totalBytes, fileCount, dirCount)
        }
    }

    val single = items.singleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Propiedades") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (single != null) {
                    PropRow("Nombre", single.name)
                    PropRow("Ruta", single.localFile?.absolutePath ?: single.safUri.toString())
                    PropRow("Tipo", if (single.isDirectory) "Carpeta" else (single.mimeType ?: "Archivo"))
                    PropRow("Modificado", DateFormat.format("dd/MM/yyyy HH:mm:ss", Date(single.lastModified)).toString())
                } else {
                    PropRow("Seleccionados", "${items.size} elementos")
                }
                val s = stats
                if (s == null) {
                    Text("Calculando tamaño...", style = MaterialTheme.typography.bodySmall)
                } else {
                    PropRow("Tamaño total", "${Formatter.formatShortFileSize(context, s.first)} (${s.first} B)")
                    if (s.second > 0 || s.third > 0) {
                        PropRow("Contenido", "${s.second} archivos, ${s.third} carpetas")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } }
    )
}

@Composable
private fun PropRow(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}
