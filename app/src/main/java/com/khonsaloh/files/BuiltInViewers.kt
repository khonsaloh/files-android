package com.khonsaloh.files

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun decodeSafeBitmap(context: android.content.Context, item: FileEntry, maxDim: Int): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    if (item.localFile != null) BitmapFactory.decodeFile(item.localFile.absolutePath, bounds)
    else item.safUri?.let { u -> context.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, bounds) } }
    var sample = 1
    while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    val raw = if (item.localFile != null) BitmapFactory.decodeFile(item.localFile.absolutePath, opts)
              else item.safUri?.let { u -> context.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, opts) } } ?: return@runCatching null
    val exif = if (item.localFile != null) android.media.ExifInterface(item.localFile.absolutePath)
               else item.safUri?.let { u -> context.contentResolver.openInputStream(u)?.use { android.media.ExifInterface(it) } }
    val deg = when (exif?.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)) {
        android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
    if (deg == 0f) raw else {
        val m = android.graphics.Matrix().apply { postRotate(deg) }
        Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also { if (it != raw) raw.recycle() }
    }
}.getOrNull()

fun isImageFile(name: String): Boolean =
    name.substringAfterLast(".", "").lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

fun isTextFile(name: String): Boolean =
    name.substringAfterLast(".", "").lowercase() in setOf(
        "txt", "md", "log", "json", "xml", "csv", "yml", "yaml",
        "py", "kt", "java", "sh", "js", "ts", "html", "css", "ini", "conf", "cfg", "toml"
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuiltInImageViewer(
    images: List<FileEntry>,
    initialIndex: Int,
    onClose: () -> Unit,
    onOpenExternal: (FileEntry) -> Unit
) {
    val context = LocalContext.current
    val pagerState = rememberPagerState(initialPage = initialIndex.coerceIn(0, (images.size - 1).coerceAtLeast(0))) { images.size }
    BackHandler { onClose() }

    val currentItem = images.getOrNull(pagerState.currentPage)
    Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
        Box(Modifier.fillMaxSize()) {
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                val item = images[page]
                var bmp by remember(item.id) { mutableStateOf<Bitmap?>(null) }
                var scale by remember(item.id) { mutableFloatStateOf(1f) }
                var offsetX by remember(item.id) { mutableFloatStateOf(0f) }
                var offsetY by remember(item.id) { mutableFloatStateOf(0f) }

                LaunchedEffect(item.id) {
                    bmp = withContext(Dispatchers.IO) { decodeSafeBitmap(context, item, 2048) }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(item.id) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val event = awaitPointerEvent()
                                    val zoom = event.calculateZoom()
                                    val pan = event.calculatePan()
                                    if (zoom != 1f || scale > 1f) {
                                        val newScale = (scale * zoom).coerceIn(1f, 5f)
                                        scale = newScale
                                        if (newScale > 1f) {
                                            offsetX += pan.x
                                            offsetY += pan.y
                                        } else {
                                            offsetX = 0f; offsetY = 0f
                                        }
                                        event.changes.forEach { it.consume() }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val b = bmp
                    if (b != null) {
                        Image(
                            bitmap = b.asImageBitmap(),
                            contentDescription = item.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offsetX, translationY = offsetY)
                        )
                    } else {
                        CircularProgressIndicator(color = Color.White)
                    }
                }
            }

            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black.copy(alpha = 0.6f),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                navigationIcon = {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Cerrar") }
                },
                title = {
                    Column {
                        Text(currentItem?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text("${pagerState.currentPage + 1} / ${images.size}", style = MaterialTheme.typography.labelSmall, color = Color.LightGray)
                    }
                },
                actions = {
                    if (currentItem != null) {
                        IconButton(onClick = { onOpenExternal(currentItem) }) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, "Abrir con otra app")
                        }
                    }
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuiltInTextViewer(
    item: FileEntry,
    onClose: () -> Unit,
    onSaved: () -> Unit,
    onOpenExternal: (FileEntry) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var content by remember(item.id) { mutableStateOf("") }
    var loaded by remember(item.id) { mutableStateOf(false) }
    var modified by remember(item.id) { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }

    val tryClose = {
        if (modified) showDiscardDialog = true else onClose()
    }

    BackHandler { tryClose() }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("Cambios sin guardar") },
            text = { Text("¿Quieres salir sin guardar los cambios en \"${item.name}\"?") },
            confirmButton = {
                TextButton(onClick = { showDiscardDialog = false; onClose() }) {
                    Text("Descartar", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) { Text("Cancelar") }
            }
        )
    }

    LaunchedEffect(item.id) {
        content = withContext(Dispatchers.IO) {
            runCatching {
                if (item.localFile != null) item.localFile.readText(Charsets.UTF_8)
                else item.safUri?.let { u -> context.contentResolver.openInputStream(u)?.bufferedReader()?.use { it.readText() } } ?: ""
            }.getOrDefault("")
        }
        loaded = true
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = tryClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Cerrar") } },
                title = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium) },
                actions = {
                    if (modified) {
                        IconButton(onClick = {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    runCatching {
                                        if (item.localFile != null) { item.localFile.writeText(content, Charsets.UTF_8); true }
                                        else item.safUri?.let { u -> context.contentResolver.openOutputStream(u, "wt")?.bufferedWriter()?.use { it.write(content) }; true } ?: false
                                    }.getOrDefault(false)
                                }
                                if (ok) { modified = false; onSaved(); Toast.makeText(context, "Guardado", Toast.LENGTH_SHORT).show() }
                                else Toast.makeText(context, "Error al guardar", Toast.LENGTH_SHORT).show()
                            }
                        }) { Icon(Icons.Default.Save, "Guardar") }
                    }
                    IconButton(onClick = { onOpenExternal(item) }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, "Abrir externo") }
                }
            )
        }
    ) { pad ->
        if (!loaded) {
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            OutlinedTextField(
                value = content,
                onValueChange = { content = it; modified = true },
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxSize().padding(pad).padding(8.dp).verticalScroll(rememberScrollState())
            )
        }
    }
}
