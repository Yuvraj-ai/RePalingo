package com.dailypaper.app.ui.screens

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.dailypaper.app.ui.ReaderTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

private val DARK_INVERT_MATRIX = ColorMatrix(
    floatArrayOf(
        -0.88f, 0f, 0f, 0f, 232f,
        0f, -0.88f, 0f, 0f, 232f,
        0f, 0f, -0.88f, 0f, 232f,
        0f, 0f, 0f, 1f, 0f
    )
)

private class PdfRenderSession(file: File) : AutoCloseable {
    private val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(pfd)
    private val mutex = Mutex()
    private val cache = object : LruCache<String, ImageBitmap>(12) {}

    val pageCount: Int get() = renderer.pageCount

    suspend fun renderPage(index: Int, targetWidthPx: Int): ImageBitmap? =
        withContext(Dispatchers.IO) {
            val key = "$index@$targetWidthPx"
            synchronized(cache) { cache.get(key) }?.let { return@withContext it }

            mutex.withLock {
                synchronized(cache) { cache.get(key) }?.let { return@withLock it }
                if (index < 0 || index >= renderer.pageCount) return@withLock null
                renderer.openPage(index).use { page ->
                    val scale = targetWidthPx.toFloat() / page.width.coerceAtLeast(1)
                    val width = (page.width * scale).toInt().coerceAtLeast(1)
                    val height = (page.height * scale).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val image = bitmap.asImageBitmap()
                    synchronized(cache) { cache.put(key, image) }
                    image
                }
            }
        }

    override fun close() {
        synchronized(cache) { cache.evictAll() }
        renderer.close()
        pfd.close()
    }
}

@OptIn(ExperimentalMaterial3Api::class, FlowPreview::class)
@Composable
fun ReaderScreen(
    target: ReaderTarget,
    darkMode: Boolean,
    showDarkModePrompt: Boolean,
    onDismissDarkModePrompt: (Boolean) -> Unit,
    onToggleDarkMode: (Boolean) -> Unit,
    onSavePosition: (String, Int, Int) -> Unit,
    onMarkRead: (LocalDate, String?) -> Unit,
    onBack: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var showTakeawayDialog by remember { mutableStateOf(false) }
    var takeawayText by remember { mutableStateOf("") }
    var showChrome by remember { mutableStateOf(true) }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var currentPage by remember { mutableIntStateOf(target.paper.lastPageIndex + 1) }
    var totalPages by remember { mutableIntStateOf(1) }

    // Switch to higher-DPI render bucket when zoomed in so math/text stays crisp
    val renderWidthPx = if (zoomScale > 1.45f) 2400 else 1440

    fun clampOffsetX(raw: Float, scale: Float): Float {
        if (scale <= 1.01f || viewportSize.width == 0) return 0f
        val maxPan = (viewportSize.width * (scale - 1f)) / 2f
        return raw.coerceIn(-maxPan, maxPan)
    }

    fun applyZoom(newScale: Float, focusX: Float? = null) {
        val clamped = newScale.coerceIn(1f, 4f)
        val newOffsetX = if (clamped <= 1.01f) {
            0f
        } else if (focusX != null && viewportSize.width > 0) {
            val center = viewportSize.width / 2f
            val deltaFromCenter = center - focusX
            clampOffsetX(deltaFromCenter * (clamped - 1f), clamped)
        } else {
            clampOffsetX(offsetX * (clamped / zoomScale), clamped)
        }
        zoomScale = clamped
        offsetX = newOffsetX
    }

    if (showDarkModePrompt) {
        AlertDialog(
            onDismissRequest = { onDismissDarkModePrompt(false) },
            title = { Text("Enable Dark Reading Mode?") },
            text = {
                Text(
                    "Dark Reading Mode inverts PDF pages for comfortable low-light reading. You can change this anytime in Settings or the reader toolbar."
                )
            },
            confirmButton = {
                Button(onClick = { onDismissDarkModePrompt(true) }) {
                    Text("Enable")
                }
            },
            dismissButton = {
                TextButton(onClick = { onDismissDarkModePrompt(false) }) {
                    Text("Keep Light")
                }
            }
        )
    }

    val canvasBg = if (darkMode) Color(0xFF141619) else Color(0xFFE4E6EA)
    val hudBg = if (darkMode) Color(0xE61F2329) else MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
    val hudContent = if (darkMode) Color(0xFFF0F2F5) else MaterialTheme.colorScheme.onSurface

    val session = remember(target.pdfFile?.absolutePath) {
        target.pdfFile?.let { PdfRenderSession(it) }
    }
    DisposableEffect(session) {
        if (session != null) {
            totalPages = session.pageCount.coerceAtLeast(1)
        }
        onDispose { session?.close() }
    }

    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = target.paper.lastPageIndex,
        initialFirstVisibleItemScrollOffset = target.paper.lastScrollOffset
    )

    LaunchedEffect(listState) {
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }
            .debounce(200)
            .collect { (idx, offset) ->
                currentPage = idx + 1
                onSavePosition(target.paper.arxivId, idx, offset)
            }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBg)
            .onSizeChanged { viewportSize = it }
    ) {
        when {
            target.isLoading -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("Loading PDF...", color = hudContent)
                }
            }

            target.error != null || session == null -> {
                Text(
                    text = target.error ?: "Unable to open PDF",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                )
            }

            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { showChrome = !showChrome },
                                onDoubleTap = { tapOffset ->
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    if (zoomScale > 1.2f) {
                                        applyZoom(1f)
                                    } else {
                                        applyZoom(2.2f, focusX = tapOffset.x)
                                    }
                                }
                            )
                        }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val event = awaitPointerEvent()
                                    val pressedCount = event.changes.count { it.pressed }
                                    if (pressedCount >= 2) {
                                        val zoomChange = event.calculateZoom()
                                        val panChange = event.calculatePan()
                                        val newScale = (zoomScale * zoomChange).coerceIn(1f, 4f)
                                        val updatedX = clampOffsetX(offsetX + panChange.x, newScale)
                                        zoomScale = newScale
                                        offsetX = updatedX
                                        event.changes.forEach {
                                            if (it.positionChanged()) it.consume()
                                        }
                                    } else if (pressedCount == 1 && zoomScale > 1.03f) {
                                        val pan = event.calculatePan()
                                        // Pan horizontally while letting vertical drags scroll LazyColumn naturally
                                        if (abs(pan.x) > abs(pan.y) * 0.65f) {
                                            val updatedX = clampOffsetX(offsetX + pan.x, zoomScale)
                                            if (updatedX != offsetX) {
                                                offsetX = updatedX
                                                event.changes.forEach {
                                                    if (it.positionChanged()) it.consume()
                                                }
                                            }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        }
                ) {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(
                            top = if (showChrome) 88.dp else 16.dp,
                            bottom = if (showChrome) 132.dp else 24.dp,
                            start = 8.dp,
                            end = 8.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = zoomScale
                                scaleY = zoomScale
                                translationX = offsetX
                            }
                    ) {
                        items(session.pageCount, key = { it }) { pageIndex ->
                            val bitmap by produceState<ImageBitmap?>(
                                initialValue = null,
                                pageIndex,
                                session,
                                renderWidthPx
                            ) {
                                value = session.renderPage(pageIndex, renderWidthPx)
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                shadowElevation = 2.dp,
                                color = if (darkMode) Color(0xFF1E2024) else Color.White,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                val img = bitmap
                                if (img != null) {
                                    Image(
                                        bitmap = img,
                                        contentDescription = "Page ${pageIndex + 1}",
                                        contentScale = ContentScale.FillWidth,
                                        colorFilter = if (darkMode) ColorFilter.colorMatrix(DARK_INVERT_MATRIX) else null,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(0.77f),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Thin top reading progress indicator (always visible for subtle orientation)
        if (session != null && totalPages > 0) {
            LinearProgressIndicator(
                progress = { (currentPage.toFloat() / totalPages.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .align(Alignment.TopCenter),
                trackColor = Color.Transparent
            )
        }

        // Floating auto-hiding Top Bar
        AnimatedVisibility(
            visible = showChrome,
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Surface(
                color = hudBg,
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .statusBarsPadding()
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = hudContent
                        )
                    }
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        Text(
                            text = target.paper.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = hudContent
                        )
                        Text(
                            text = "arXiv:${target.paper.arxivId} • Page $currentPage of $totalPages",
                            style = MaterialTheme.typography.labelSmall,
                            color = hudContent.copy(alpha = 0.7f)
                        )
                    }
                    IconButton(onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleDarkMode(!darkMode)
                    }) {
                        Icon(
                            imageVector = if (darkMode) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = "Toggle Dark Reading Mode",
                            tint = hudContent
                        )
                    }
                    IconButton(onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        takeawayText = ""
                        showTakeawayDialog = true
                    }) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = "Mark Read",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // Quick reset pill when chrome is hidden and zoomed in
        AnimatedVisibility(
            visible = !showChrome && zoomScale > 1.08f,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(16.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = hudBg,
                shadowElevation = 6.dp,
                modifier = Modifier.clickable {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    applyZoom(1f)
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.FitScreen,
                        contentDescription = "Reset zoom",
                        tint = hudContent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "${(zoomScale * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = hudContent
                    )
                }
            }
        }

        // Floating Bottom HUD with Page Scrubber & One-Handed Zoom Controls
        if (session != null) {
            AnimatedVisibility(
                visible = showChrome,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = hudBg,
                    shadowElevation = 8.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (totalPages > 1) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "$currentPage",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = hudContent
                                )
                                Slider(
                                    value = currentPage.toFloat(),
                                    onValueChange = { value ->
                                        val page = value.roundToInt().coerceIn(1, totalPages)
                                        if (page != currentPage) {
                                            currentPage = page
                                            scope.launch {
                                                listState.scrollToItem(page - 1)
                                            }
                                        }
                                    },
                                    valueRange = 1f..totalPages.toFloat(),
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 8.dp)
                                        .height(28.dp)
                                )
                                Text(
                                    text = "$totalPages",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = hudContent.copy(alpha = 0.7f)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Pinch or double-tap to zoom",
                                style = MaterialTheme.typography.labelSmall,
                                color = hudContent.copy(alpha = 0.65f)
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        applyZoom(zoomScale - 0.5f)
                                    },
                                    enabled = zoomScale > 1.01f,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Remove,
                                        contentDescription = "Zoom out",
                                        tint = hudContent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (zoomScale > 1.05f) MaterialTheme.colorScheme.primaryContainer
                                    else Color.Transparent,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            if (zoomScale > 1.05f) applyZoom(1f) else applyZoom(2f)
                                        }
                                ) {
                                    Text(
                                        text = "${(zoomScale * 100).roundToInt()}%",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = if (zoomScale > 1.05f) MaterialTheme.colorScheme.onPrimaryContainer else hudContent,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        applyZoom(zoomScale + 0.5f)
                                    },
                                    enabled = zoomScale < 3.99f,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Add,
                                        contentDescription = "Zoom in",
                                        tint = hudContent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTakeawayDialog) {
        AlertDialog(
            onDismissRequest = { showTakeawayDialog = false },
            title = { Text("Mark as Read") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Save an optional one-line takeaway. The PDF will be deleted immediately.")
                    OutlinedTextField(
                        value = takeawayText,
                        onValueChange = { if (it.length <= 200) takeawayText = it },
                        label = { Text("One-line takeaway (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onMarkRead(target.dayKey, takeawayText)
                        showTakeawayDialog = false
                        onBack()
                    }
                ) {
                    Text("Complete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTakeawayDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
