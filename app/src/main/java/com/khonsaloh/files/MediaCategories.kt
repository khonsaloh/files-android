package com.khonsaloh.files

import android.content.Context
import android.provider.MediaStore
import java.io.File

enum class MediaCategory(val title: String) {
    RECENT("Recientes"),
    IMAGES("Imágenes"),
    AUDIO("Audio"),
    VIDEOS("Vídeos")
}

fun queryMediaCategory(context: Context, category: MediaCategory): List<FileEntry> {
    val uri = when (category) {
        MediaCategory.RECENT -> MediaStore.Files.getContentUri("external")
        MediaCategory.IMAGES -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        MediaCategory.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        MediaCategory.VIDEOS -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    }
    val projection = arrayOf(
        MediaStore.MediaColumns.DATA,
        MediaStore.MediaColumns.MIME_TYPE
    )
    val selection = if (category == MediaCategory.RECENT) "${MediaStore.Files.FileColumns.MEDIA_TYPE} != ${MediaStore.Files.FileColumns.MEDIA_TYPE_NONE} OR ${MediaStore.MediaColumns.SIZE} > 0" else null
    val result = mutableListOf<FileEntry>()
    context.contentResolver.query(
        uri, projection, selection, null,
        "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
    )?.use { cursor ->
        val dataCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)
        val mimeCol = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
        val limit = if (category == MediaCategory.RECENT) 200 else Int.MAX_VALUE
        while (cursor.moveToNext() && result.size < limit) {
            val path = cursor.getString(dataCol) ?: continue
            val f = File(path)
            if (f.exists() && f.isFile && !f.name.startsWith(".")) {
                val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else null
                result.add(
                    FileEntry(
                        name = f.name,
                        isDirectory = false,
                        lastModified = f.lastModified(),
                        size = f.length(),
                        mimeType = mime,
                        localFile = f
                    )
                )
            }
        }
    }
    return result
}
