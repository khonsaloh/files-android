package com.khonsaloh.files

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ThumbnailUtils
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val thumbCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
}

fun isMediaPreviewable(name: String): Boolean {
    val ext = name.substringAfterLast(".", "").lowercase()
    return ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "mp4", "mkv", "webm", "avi", "mov")
}

private fun iconForFile(item: FileEntry): ImageVector {
    if (item.isDirectory) return Icons.Default.Folder
    return when (item.name.substringAfterLast(".", "").lowercase()) {
        "jpg", "jpeg", "png", "webp", "gif", "bmp" -> Icons.Default.Image
        "mp4", "mkv", "webm", "avi", "mov" -> Icons.Default.VideoFile
        "mp3", "flac", "ogg", "wav", "m4a", "opus", "aac" -> Icons.Default.AudioFile
        "zip", "tar", "gz", "tgz", "7z", "rar", "xz" -> Icons.Default.FolderZip
        "apk", "apks", "xapk" -> Icons.Default.Android
        "pdf", "txt", "md", "doc", "docx", "csv", "xlsx", "epub" -> Icons.Default.Description
        "py", "kt", "java", "sh", "json", "xml", "yaml", "yml", "js", "ts", "html", "css", "c", "cpp", "rs", "go" -> Icons.Default.Code
        else -> Icons.AutoMirrored.Filled.InsertDriveFile
    }
}

@Composable
fun FileThumbnail(item: FileEntry, modifier: Modifier = Modifier, iconSize: Int = 30, highRes: Boolean = false) {
    val context = LocalContext.current
    val cacheKey = "${item.id}_$highRes"
    var bmp by remember(cacheKey) { mutableStateOf(thumbCache.get(cacheKey)) }

    LaunchedEffect(cacheKey) {
        if (bmp == null && !item.isDirectory && isMediaPreviewable(item.name)) {
            bmp = withContext(Dispatchers.IO) {
                loadThumb(context, item, highRes)?.also { thumbCache.put(cacheKey, it) }
            }
        }
    }

    val currentBmp = bmp
    if (currentBmp != null) {
        Image(
            bitmap = currentBmp.asImageBitmap(),
            contentDescription = item.name,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = iconForFile(item),
                contentDescription = null,
                modifier = Modifier.size(iconSize.dp),
                tint = if (item.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
            )
        }
    }
}

private fun loadThumb(context: Context, item: FileEntry, highRes: Boolean): Bitmap? = runCatching {
    val dim = if (highRes) 512 else 160
    val ext = item.name.substringAfterLast(".", "").lowercase()
    val isVideo = ext in setOf("mp4", "mkv", "webm", "avi", "mov")
    if (item.localFile != null) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (isVideo) ThumbnailUtils.createVideoThumbnail(item.localFile, Size(256, 256), null)
            else ThumbnailUtils.createImageThumbnail(item.localFile, Size(256, 256), null)
        } else {
            @Suppress("DEPRECATION")
            if (isVideo) ThumbnailUtils.createVideoThumbnail(item.localFile.absolutePath, MediaStore.Images.Thumbnails.MINI_KIND)
            else decodeSampled(item.localFile.absolutePath, dim)
        }
    } else if (item.safUri != null && !isVideo) {
        context.contentResolver.openInputStream(item.safUri)?.use { inp ->
            val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
            BitmapFactory.decodeStream(inp, null, opts)
        }
    } else null
}.getOrNull()

private fun decodeSampled(path: String, dim: Int): Bitmap? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, opts)
    opts.inSampleSize = maxOf(1, minOf(opts.outWidth / 256, opts.outHeight / 256))
    opts.inJustDecodeBounds = false
    return BitmapFactory.decodeFile(path, opts)
}
