package com.dailypaper.app.ui.screens

import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.models.selection.SelectionBoundary
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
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

private data class RenderedPdfPage(
    val bitmap: ImageBitmap,
    val pageWidthPt: Int,
    val pageHeightPt: Int
)

private data class PdfTextSelection(
    val pageIndex: Int,
    val pageWidthPt: Int,
    val pageHeightPt: Int,
    val text: String,
    val boundsPt: List<RectF>
)

private class PdfRenderSession(file: File) : AutoCloseable {
    private val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(pfd)
    private val mutex = Mutex()
    private val cache = object : LruCache<String, RenderedPdfPage>(12) {}

    val pageCount: Int get() = renderer.pageCount

    suspend fun renderPage(index: Int, targetWidthPx: Int): RenderedPdfPage? =
        withContext(Dispatchers.IO) {
            val key = "$index@$targetWidthPx"
            synchronized(cache) { cache.get(key) }?.let { return@withContext it }

            mutex.withLock {
                synchronized(cache) { cache.get(key) }?.let { return@withContext it }
                if (index < 0 || index >= renderer.pageCount) return@withLock null
                renderer.openPage(index).use { page ->
                    val pageWidthPt = page.width.coerceAtLeast(1)
                    val pageHeightPt = page.height.coerceAtLeast(1)
                    val scale = targetWidthPx.toFloat() / pageWidthPt
                    val width = (pageWidthPt * scale).toInt().coerceAtLeast(1)
                    val height = (pageHeightPt * scale).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val rendered = RenderedPdfPage(bitmap.asImageBitmap(), pageWidthPt, pageHeightPt)
                    synchronized(cache) { cache.put(key, rendered) }
                    rendered
                }
            }
        }

    suspend fun selectText(
        pageIndex: Int,
        startPt: Point,
        stopPt: Point
    ): PdfTextSelection? = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (pageIndex < 0 || pageIndex >= renderer.pageCount) return@withLock null
            try {
                renderer.openPage(pageIndex).use { page ->
                    val selection = page.selectContent(
                        SelectionBoundary(startPt),
                        SelectionBoundary(stopPt)
                    ) ?: return@withLock null
                    val contents = selection.selectedTextContents
                    val text = contents.joinToString(" ") { it.text }.trim()
                    if (text.isEmpty()) return@withLock null
                    val rects = contents.flatMap { it.bounds }
                    PdfTextSelection(
                        pageIndex = pageIndex,
                        pageWidthPt = page.width.coerceAtLeast(1),
                        pageHeightPt = page.height.coerceAtLeast(1),
                        text = text,
                        boundsPt = rects
                    )
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    suspend fun extractPageText(pageIndex: Int): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (pageIndex < 0 || pageIndex >= renderer.pageCount) return@withLock ""
            try {
                renderer.openPage(pageIndex).use { page ->
                    page.textContents.joinToString("\n") { it.text }.trim()
                }
            } catch (_: Exception) {
                ""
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
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var showTakeawayDialog by remember { mutableStateOf(false) }
    var takeawayText by remember { mutableStateOf("") }
    var showChrome by remember { mutableStateOf(true) }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var currentPage by remember { mutableIntStateOf(target.paper.lastPageIndex + 1) }
    var totalPages by remember { mutableIntStateOf(1) }

    var activeSelection by remember { mutableStateOf<PdfTextSelection?>(null) }
    var showPageTextSheet by remember { mutableStateOf(false) }
    var extractedPageText by remember { mutableStateOf("") }
    var isExtractingText by remember { mutableStateOf(false) }

    // Switch to higher-DPI render bucket when zoomed in so math/text stays crisp
    val renderWidthPx = if (zoomScale > 1.45f) 2400 else 1440

    fun maxPanX(scale: Float): Float =
        if (scale <= 1.01f || viewportSize.width == 0) 0f
        else (viewportSize.width * (scale - 1f)) / 2f

    fun maxPanY(scale: Float): Float =
        if (scale <= 1.01f || viewportSize.height == 0) 0f
        else (viewportSize.height * (scale - 1f)) / 2f

    fun clampOffsetX(raw: Float, scale: Float): Float {
        val max = maxPanX(scale)
        return raw.coerceIn(-max, max)
    }

    fun clampOffsetY(raw: Float, scale: Float): Float {
        val max = maxPanY(scale)
        return raw.coerceIn(-max, max)
    }

    fun applyZoom(newScale: Float, focusX: Float? = null, focusY: Float? = null) {
        val clamped = newScale.coerceIn(1f, 4f)
        if (clamped <= 1.01f) {
            zoomScale = 1f
            offsetX = 0f
            offsetY = 0f
            return
        }
        val ratio = clamped / zoomScale
        val newX = if (focusX != null && viewportSize.width > 0) {
            clampOffsetX((viewportSize.width / 2f - focusX) * (clamped - 1f), clamped)
        } else {
            clampOffsetX(offsetX * ratio, clamped)
        }
        val newY = if (focusY != null && viewportSize.height > 0) {
            clampOffsetY((viewportSize.height / 2f - focusY) * (clamped - 1f), clamped)
        } else {
            clampOffsetY(offsetY * ratio, clamped)
        }
        zoomScale = clamped
        offsetX = newX
        offsetY = newY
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

    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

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
                                onTap = {
                                    if (activeSelection != null) {
                                        activeSelection = null
                                    } else {
                                        showChrome = !showChrome
                                    }
                                },
                                onDoubleTap = { tapOffset ->
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    if (zoomScale > 1.2f) {
                                        applyZoom(1f)
                                    } else {
                                        applyZoom(2.2f, focusX = tapOffset.x, focusY = tapOffset.y)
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
                                        val updatedY = clampOffsetY(offsetY + panChange.y, newScale)
                                        zoomScale = newScale
                                        offsetX = updatedX
                                        offsetY = updatedY
                                        event.changes.forEach {
                                            if (it.positionChanged()) it.consume()
                                        }
                                    } else if (pressedCount == 1 && zoomScale > 1.03f && activeSelection == null) {
                                        val pan = event.calculatePan()
                                        var consumed = false

                                        // Horizontal pan whenever zoomed
                                        if (abs(pan.x) > 0.5f && maxPanX(zoomScale) > 0f) {
                                            val updatedX = clampOffsetX(offsetX + pan.x, zoomScale)
                                            if (updatedX != offsetX) {
                                                offsetX = updatedX
                                                if (abs(pan.x) >= abs(pan.y) * 0.65f) {
                                                    consumed = true
                                                }
                                            }
                                        }

                                        // Vertical overhang pan so the very top & very bottom of zoomed PDF are always reachable
                                        val maxY = maxPanY(zoomScale)
                                        if (maxY > 0f && abs(pan.y) > 0.5f) {
                                            val pullingDownAtTop = pan.y > 0f && (!listState.canScrollBackward || offsetY < 0f)
                                            val pullingUpAtBottom = pan.y < 0f && (!listState.canScrollForward || offsetY > 0f)
                                            if (pullingDownAtTop || pullingUpAtBottom) {
                                                val updatedY = clampOffsetY(offsetY + pan.y, zoomScale)
                                                if (updatedY != offsetY) {
                                                    offsetY = updatedY
                                                    consumed = true
                                                }
                                            }
                                        }

                                        if (consumed) {
                                            event.changes.forEach {
                                                if (it.positionChanged()) it.consume()
                                            }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        }
                ) {
                    // FIXED contentPadding prevents the PDF from ever jumping when toggling the floating HUD!
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(
                            top = statusBarTop + 68.dp,
                            bottom = navBarBottom + 116.dp,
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
                                translationY = offsetY
                            }
                    ) {
                        items(session.pageCount, key = { it }) { pageIndex ->
                            val renderedPage by produceState<RenderedPdfPage?>(
                                initialValue = null,
                                pageIndex,
                                session,
                                renderWidthPx
                            ) {
                                value = session.renderPage(pageIndex, renderWidthPx)
                            }
                            var pageBoxSize by remember { mutableStateOf(IntSize.Zero) }
                            var dragStartPt by remember { mutableStateOf<Point?>(null) }

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                shadowElevation = 2.dp,
                                color = if (darkMode) Color(0xFF1E2024) else Color.White,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onSizeChanged { pageBoxSize = it }
                                    .pointerInput(renderedPage, pageBoxSize, session) {
                                        val page = renderedPage ?: return@pointerInput
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { startOffset ->
                                                if (pageBoxSize.width <= 0 || pageBoxSize.height <= 0) return@detectDragGesturesAfterLongPress
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                val pt = offsetToPdfPoint(
                                                    startOffset,
                                                    pageBoxSize,
                                                    page.pageWidthPt,
                                                    page.pageHeightPt
                                                )
                                                dragStartPt = pt
                                                scope.launch {
                                                    activeSelection = session.selectText(pageIndex, pt, pt)
                                                }
                                            },
                                            onDrag = { change, _ ->
                                                val start = dragStartPt ?: return@detectDragGesturesAfterLongPress
                                                change.consume()
                                                val stopPt = offsetToPdfPoint(
                                                    change.position,
                                                    pageBoxSize,
                                                    page.pageWidthPt,
                                                    page.pageHeightPt
                                                )
                                                scope.launch {
                                                    session.selectText(pageIndex, start, stopPt)?.let {
                                                        activeSelection = it
                                                    }
                                                }
                                            },
                                            onDragEnd = { dragStartPt = null },
                                            onDragCancel = { dragStartPt = null }
                                        )
                                    }
                            ) {
                                val page = renderedPage
                                if (page != null) {
                                    Box(modifier = Modifier.fillMaxWidth()) {
                                        Image(
                                            bitmap = page.bitmap,
                                            contentDescription = "Page ${pageIndex + 1}",
                                            contentScale = ContentScale.FillWidth,
                                            colorFilter = if (darkMode) ColorFilter.colorMatrix(DARK_INVERT_MATRIX) else null,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        val sel = activeSelection
                                        if (sel != null && sel.pageIndex == pageIndex && sel.boundsPt.isNotEmpty()) {
                                            Canvas(modifier = Modifier.matchParentSize()) {
                                                val sx = size.width / sel.pageWidthPt.toFloat()
                                                val sy = size.height / sel.pageHeightPt.toFloat()
                                                val highlight = if (darkMode) {
                                                    Color(0x668AB4F8)
                                                } else {
                                                    Color(0x551A73E8)
                                                }
                                                sel.boundsPt.forEach { r ->
                                                    drawRect(
                                                        color = highlight,
                                                        topLeft = Offset(r.left * sx, r.top * sy),
                                                        size = Size(
                                                            (r.right - r.left).coerceAtLeast(1f) * sx,
                                                            (r.bottom - r.top).coerceAtLeast(1f) * sy
                                                        )
                                                    )
                                                }
                                            }
                                        }
                                    }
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
                    if (session != null) {
                        IconButton(onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showPageTextSheet = true
                            isExtractingText = true
                            scope.launch {
                                extractedPageText = session.extractPageText(currentPage - 1)
                                isExtractingText = false
                            }
                        }) {
                            Icon(
                                imageVector = Icons.Rounded.TextFields,
                                contentDescription = "Select page text",
                                tint = hudContent
                            )
                        }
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
            visible = !showChrome && zoomScale > 1.08f && activeSelection == null,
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

        // Floating Text Selection Copy Bar (appears immediately when long-press selecting on PDF)
        val sel = activeSelection
        AnimatedVisibility(
            visible = sel != null,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            if (sel != null) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shadowElevation = 10.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = sel.text,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                clipboardManager.setText(AnnotatedString(sel.text))
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                                activeSelection = null
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                Icons.Rounded.ContentCopy,
                                contentDescription = "Copy",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Copy")
                        }
                        IconButton(
                            onClick = { activeSelection = null },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Clear selection",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Floating Bottom HUD with Page Scrubber & One-Handed Zoom Controls
        if (session != null && activeSelection == null) {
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
                                            if (page == 1) {
                                                offsetY = maxPanY(zoomScale)
                                            } else if (page == totalPages) {
                                                offsetY = -maxPanY(zoomScale)
                                            }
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
                                text = "Long-press text to select",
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

    // Native Android SelectionContainer sheet for full-page text selection (handles, translate, select all)
    if (showPageTextSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showPageTextSheet = false },
            sheetState = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Page $currentPage Text",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    if (extractedPageText.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                clipboardManager.setText(AnnotatedString(extractedPageText))
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                Toast.makeText(context, "Copied full page", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Copy All")
                        }
                    }
                }

                when {
                    isExtractingText -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                    extractedPageText.isEmpty() -> {
                        Text(
                            text = "No selectable text found on this page.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    }
                    else -> {
                        SelectionContainer {
                            Text(
                                text = extractedPageText,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(420.dp)
                                    .verticalScroll(rememberScrollState())
                            )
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

private fun offsetToPdfPoint(
    offset: Offset,
    containerSize: IntSize,
    pageWidthPt: Int,
    pageHeightPt: Int
): Point {
    val x = ((offset.x / containerSize.width.coerceAtLeast(1)) * pageWidthPt)
        .roundToInt()
        .coerceIn(0, pageWidthPt)
    val y = ((offset.y / containerSize.height.coerceAtLeast(1)) * pageHeightPt)
        .roundToInt()
        .coerceIn(0, pageHeightPt)
    return Point(x, y)
}
