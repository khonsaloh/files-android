package com.khonsaloh.files

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

fun isSupportedArchive(name: String): Boolean {
    val low = name.lowercase()
    return low.endsWith(".zip") || low.endsWith(".tar") || low.endsWith(".tar.gz") || low.endsWith(".tgz")
}

private fun baseFolderName(name: String): String {
    val low = name.lowercase()
    return when {
        low.endsWith(".tar.gz") -> name.dropLast(7)
        low.endsWith(".tgz") -> name.dropLast(4)
        low.endsWith(".zip") -> name.dropLast(4)
        low.endsWith(".tar") -> name.dropLast(4)
        else -> "${name}_extracted"
    }.ifBlank { "extracted" }
}

fun extractArchive(context: Context, item: FileEntry, currentNode: NavNode?): Boolean {
    val inputStream: InputStream = when {
        item.localFile != null -> item.localFile.inputStream()
        item.safUri != null -> context.contentResolver.openInputStream(item.safUri) ?: return false
        else -> return false
    }
    val folderName = baseFolderName(item.name)
    return inputStream.use { rawIn ->
        val buffered = BufferedInputStream(rawIn)
        val low = item.name.lowercase()
        when (currentNode) {
            is NavNode.LocalDir -> {
                var targetDir = File(currentNode.file, folderName)
                var n = 1
                while (targetDir.exists()) { targetDir = File(currentNode.file, "${folderName}_$n"); n++ }
                targetDir.mkdirs()
                if (low.endsWith(".zip")) extractZipLocal(buffered, targetDir)
                else extractTarLocal(if (low.endsWith(".gz") || low.endsWith(".tgz")) GZIPInputStream(buffered) else buffered, targetDir)
            }
            is NavNode.SafDir -> {
                val parentDoc = DocumentFile.fromTreeUri(context, currentNode.uri) ?: return false
                var targetName = folderName
                var n = 1
                while (parentDoc.findFile(targetName) != null) { targetName = "${folderName}_$n"; n++ }
                val targetDoc = parentDoc.createDirectory(targetName) ?: return false
                if (low.endsWith(".zip")) extractZipSaf(context, buffered, targetDoc)
                else extractTarSaf(context, if (low.endsWith(".gz") || low.endsWith(".tgz")) GZIPInputStream(buffered) else buffered, targetDoc)
            }
            else -> false
        }
    }
}

private fun extractZipLocal(stream: InputStream, targetDir: File): Boolean {
    val canonicalRoot = targetDir.canonicalPath + File.separator
    ZipInputStream(stream).use { zis ->
        var entry = zis.nextEntry
        while (entry != null) {
            val outFile = File(targetDir, entry.name)
            if (!outFile.canonicalPath.startsWith(canonicalRoot)) return false
            if (entry.isDirectory) outFile.mkdirs()
            else {
                outFile.parentFile?.mkdirs()
                outFile.outputStream().use { zis.copyTo(it) }
            }
            zis.closeEntry()
            entry = zis.nextEntry
        }
    }
    return true
}

private fun extractTarLocal(stream: InputStream, targetDir: File): Boolean {
    val canonicalRoot = targetDir.canonicalPath + File.separator
    val header = ByteArray(512)
    while (true) {
        if (readFull(stream, header) < 512 || header.all { it == 0.toByte() }) break
        val name = String(header, 0, 100).trim('\u0000', ' ')
        val sizeStr = String(header, 124, 12).trim('\u0000', ' ')
        val size = sizeStr.toLongOrNull(8) ?: 0L
        val typeFlag = header[156].toInt().toChar()
        if (name.isNotEmpty()) {
            val outFile = File(targetDir, name)
            if (!outFile.canonicalPath.startsWith(canonicalRoot)) return false
            if (typeFlag == '5' || name.endsWith("/")) outFile.mkdirs()
            else if (typeFlag == '0' || typeFlag == '\u0000') {
                outFile.parentFile?.mkdirs()
                outFile.outputStream().use { copyExact(stream, it, size) }
            } else skipExact(stream, size)
        } else skipExact(stream, size)
        val pad = ((512 - (size % 512)) % 512).toInt()
        if (pad > 0) skipExact(stream, pad.toLong())
    }
    return true
}

private fun extractZipSaf(context: Context, stream: InputStream, rootDoc: DocumentFile): Boolean {
    ZipInputStream(stream).use { zis ->
        var entry = zis.nextEntry
        while (entry != null) {
            val parts = entry.name.split("/").filter { it.isNotEmpty() && it != "." && it != ".." }
            if (parts.isNotEmpty()) {
                var cur = rootDoc
                val dirParts = if (entry.isDirectory) parts else parts.dropLast(1)
                for (d in dirParts) cur = cur.findFile(d) ?: cur.createDirectory(d) ?: return false
                if (!entry.isDirectory) {
                    val fileDoc = cur.createFile("application/octet-stream", parts.last()) ?: return false
                    context.contentResolver.openOutputStream(fileDoc.uri)?.use { zis.copyTo(it) }
                }
            }
            zis.closeEntry()
            entry = zis.nextEntry
        }
    }
    return true
}

private fun extractTarSaf(context: Context, stream: InputStream, rootDoc: DocumentFile): Boolean {
    val header = ByteArray(512)
    while (true) {
        if (readFull(stream, header) < 512 || header.all { it == 0.toByte() }) break
        val name = String(header, 0, 100).trim('\u0000', ' ')
        val size = String(header, 124, 12).trim('\u0000', ' ').toLongOrNull(8) ?: 0L
        val typeFlag = header[156].toInt().toChar()
        val parts = name.split("/").filter { it.isNotEmpty() && it != "." && it != ".." }
        if (parts.isNotEmpty() && (typeFlag == '5' || typeFlag == '0' || typeFlag == '\u0000')) {
            val isDir = typeFlag == '5' || name.endsWith("/")
            var cur = rootDoc
            val dirParts = if (isDir) parts else parts.dropLast(1)
            for (d in dirParts) cur = cur.findFile(d) ?: cur.createDirectory(d) ?: return false
            if (!isDir) {
                val fileDoc = cur.createFile("application/octet-stream", parts.last()) ?: return false
                context.contentResolver.openOutputStream(fileDoc.uri)?.use { copyExact(stream, it, size) }
            }
        } else skipExact(stream, size)
        val pad = ((512 - (size % 512)) % 512).toInt()
        if (pad > 0) skipExact(stream, pad.toLong())
    }
    return true
}

private fun readFull(s: InputStream, buf: ByteArray): Int {
    var off = 0
    while (off < buf.size) {
        val r = s.read(buf, off, buf.size - off)
        if (r <= 0) break
        off += r
    }
    return off
}

private fun copyExact(s: InputStream, out: java.io.OutputStream, total: Long) {
    val buf = ByteArray(8192)
    var rem = total
    while (rem > 0) {
        val r = s.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
        if (r <= 0) break
        out.write(buf, 0, r)
        rem -= r
    }
}

private fun skipExact(s: InputStream, total: Long) {
    var rem = total
    while (rem > 0) {
        val skipped = s.skip(rem)
        if (skipped <= 0) { if (s.read() == -1) break; rem-- } else rem -= skipped
    }
}

fun createZipArchive(context: Context, items: List<FileEntry>, destNode: NavNode?, zipBaseName: String): Boolean {
    if (items.isEmpty() || destNode == null) return false
    val cleanName = if (zipBaseName.lowercase().endsWith(".zip")) zipBaseName else "$zipBaseName.zip"
    val outStream = when (destNode) {
        is NavNode.LocalDir -> {
            var target = File(destNode.file, cleanName)
            var n = 1
            while (target.exists()) { target = File(destNode.file, "${cleanName.dropLast(4)}_$n.zip"); n++ }
            target.outputStream()
        }
        is NavNode.SafDir -> {
            val parent = DocumentFile.fromTreeUri(context, destNode.uri) ?: return false
            val created = parent.createFile("application/zip", cleanName) ?: return false
            context.contentResolver.openOutputStream(created.uri) ?: return false
        }
        else -> return false
    }
    java.util.zip.ZipOutputStream(java.io.BufferedOutputStream(outStream)).use { zos ->
        for (item in items) {
            if (item.localFile != null) addLocalToZip(item.localFile, item.name, zos)
            else if (item.safUri != null) {
                val doc = if (item.isDirectory) DocumentFile.fromTreeUri(context, item.safUri) else DocumentFile.fromSingleUri(context, item.safUri)
                if (doc != null) addSafToZip(context, doc, item.name, zos)
            }
        }
    }
    return true
}

private fun addLocalToZip(file: File, entryPath: String, zos: java.util.zip.ZipOutputStream) {
    if (file.isDirectory) {
        val children = file.listFiles() ?: emptyArray()
        if (children.isEmpty()) {
            zos.putNextEntry(java.util.zip.ZipEntry("$entryPath/"))
            zos.closeEntry()
        } else {
            for (c in children) addLocalToZip(c, "$entryPath/${c.name}", zos)
        }
    } else {
        zos.putNextEntry(java.util.zip.ZipEntry(entryPath))
        file.inputStream().use { it.copyTo(zos) }
        zos.closeEntry()
    }
}

private fun addSafToZip(context: Context, doc: DocumentFile, entryPath: String, zos: java.util.zip.ZipOutputStream) {
    if (doc.isDirectory) {
        val children = doc.listFiles()
        if (children.isEmpty()) {
            zos.putNextEntry(java.util.zip.ZipEntry("$entryPath/"))
            zos.closeEntry()
        } else {
            for (c in children) addSafToZip(context, c, "$entryPath/${c.name ?: "item"}", zos)
        }
    } else {
        zos.putNextEntry(java.util.zip.ZipEntry(entryPath))
        context.contentResolver.openInputStream(doc.uri)?.use { it.copyTo(zos) }
        zos.closeEntry()
    }
}
