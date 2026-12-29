package com.khonsaloh.files

import android.content.Context
import androidx.documentfile.provider.DocumentFile
import java.io.File

data class ClipboardState(
    val items: List<FileEntry>,
    val isMove: Boolean
)

fun executePaste(context: Context, clip: ClipboardState, destNode: NavNode?): Boolean {
    if (destNode == null || clip.items.isEmpty()) return false
    return clip.items.all { item ->
        val copied = when (destNode) {
            is NavNode.LocalDir -> copyToLocal(context, item, destNode.file)
            is NavNode.SafDir -> {
                val destDoc = DocumentFile.fromTreeUri(context, destNode.uri) ?: return@all false
                copyToSaf(context, item, destDoc)
            }
            else -> false
        }
        if (copied && clip.isMove) {
            item.localFile?.deleteRecursively() ?: item.safUri?.let {
                (if (item.isDirectory) DocumentFile.fromTreeUri(context, it) else DocumentFile.fromSingleUri(context, it))?.delete()
            } ?: false
        } else copied
    }
}

private fun uniqueLocalTarget(dir: File, name: String): File {
    var target = File(dir, name)
    var n = 1
    while (target.exists()) {
        val base = name.substringBeforeLast(".", name)
        val ext = if ("." in name) "." + name.substringAfterLast(".") else ""
        target = File(dir, "${base}_$n$ext")
        n++
    }
    return target
}

private fun copyToLocal(context: Context, item: FileEntry, destDir: File): Boolean {
    val target = uniqueLocalTarget(destDir, item.name)
    if (item.localFile != null) {
        if (destDir.canonicalPath == item.localFile.canonicalPath || destDir.canonicalPath.startsWith(item.localFile.canonicalPath + File.separator)) return false
        return item.localFile.copyRecursively(target, overwrite = false)
    }
    if (item.safUri != null) {
        val srcDoc = if (item.isDirectory) DocumentFile.fromTreeUri(context, item.safUri) else DocumentFile.fromSingleUri(context, item.safUri)
        return srcDoc != null && copyDocToLocal(context, srcDoc, target)
    }
    return false
}

private fun copyDocToLocal(context: Context, doc: DocumentFile, target: File): Boolean {
    if (doc.isDirectory) {
        target.mkdirs()
        return doc.listFiles().all { child -> copyDocToLocal(context, child, File(target, child.name ?: "item")) }
    }
    context.contentResolver.openInputStream(doc.uri)?.use { inp ->
        target.outputStream().use { out -> inp.copyTo(out) }
        return true
    }
    return false
}

private fun copyToSaf(context: Context, item: FileEntry, destDoc: DocumentFile): Boolean {
    if (item.localFile != null) return copyFileToSaf(context, item.localFile, destDoc)
    if (item.safUri != null) {
        val srcDoc = if (item.isDirectory) DocumentFile.fromTreeUri(context, item.safUri) else DocumentFile.fromSingleUri(context, item.safUri)
        return srcDoc != null && copyDocToSaf(context, srcDoc, destDoc)
    }
    return false
}

private fun copyFileToSaf(context: Context, file: File, destDoc: DocumentFile): Boolean {
    if (file.isDirectory) {
        val sub = destDoc.createDirectory(file.name) ?: return false
        return (file.listFiles() ?: emptyArray()).all { copyFileToSaf(context, it, sub) }
    }
    val created = destDoc.createFile("application/octet-stream", file.name) ?: return false
    context.contentResolver.openOutputStream(created.uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } ?: return false
    return true
}

private fun copyDocToSaf(context: Context, doc: DocumentFile, destDoc: DocumentFile): Boolean {
    val name = doc.name ?: "item"
    if (doc.isDirectory) {
        val sub = destDoc.createDirectory(name) ?: return false
        return doc.listFiles().all { copyDocToSaf(context, it, sub) }
    }
    val created = destDoc.createFile(doc.type ?: "application/octet-stream", name) ?: return false
    context.contentResolver.openInputStream(doc.uri)?.use { out ->
        context.contentResolver.openOutputStream(created.uri)?.use { inp -> out.copyTo(inp) }
    } ?: return false
    return true
}
