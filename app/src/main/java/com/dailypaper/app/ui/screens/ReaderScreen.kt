package com.dailypaper.app.ui.screens

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dailypaper.app.ui.ReaderTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

private val DARK_INVERT_MATRIX = ColorMatrix(
    floatArrayOf(
        -0.92f, 0f, 0f, 0f, 240f,
        0f, -0.92f, 0f, 0f, 240f,
        0f, 0f, -0.92f, 0f, 240f,
        0f, 0f, 0f, 1f, 0f
    )
)

private class PdfRenderSession(file: File) : AutoCloseable {
    private val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(pfd)
    private val mutex = Mutex()

    val pageCount: Int get() = renderer.pageCount

    suspend fun renderPage(index: Int, targetWidthPx: Int = 1440): ImageBitmap? =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (index < 0 || index >= renderer.pageCount) return@withLock null
                renderer.openPage(index).use { page ->
                    val scale = targetWidthPx.toFloat() / page.width.coerceAtLeast(1)
                    val width = (page.width * scale).toInt().coerceAtLeast(1)
                    val height = (page.height * scale).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap.asImageBitmap()
                }
            }
        }

    override fun close() {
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
    var showTakeawayDialog by remember { mutableStateOf(false) }
    var takeawayText by remember { mutableStateOf("") }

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

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = target.paper.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleDarkMode(!darkMode)
                    }) {
                        Icon(
                            imageVector = if (darkMode) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = "Toggle Dark Reading Mode"
                        )
                    }
                    IconButton(onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        takeawayText = ""
                        showTakeawayDialog = true
                    }) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = "Mark Read")
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(if (darkMode) Color(0xFF121212) else Color(0xFFEAEAEA))
        ) {
            when {
                target.isLoading -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text("Loading PDF...", color = if (darkMode) Color.White else Color.Black)
                    }
                }
                target.error != null || target.pdfFile == null -> {
                    Text(
                        text = target.error ?: "Unable to open PDF",
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp)
                    )
                }
                else -> {
                    val session = remember(target.pdfFile.absolutePath) {
                        PdfRenderSession(target.pdfFile)
                    }
                    DisposableEffect(session) {
                        onDispose { session.close() }
                    }

                    val listState = rememberLazyListState(
                        initialFirstVisibleItemIndex = target.paper.lastPageIndex,
                        initialFirstVisibleItemScrollOffset = target.paper.lastScrollOffset
                    )
                    var currentPage by remember { mutableIntStateOf(target.paper.lastPageIndex + 1) }

                    LaunchedEffect(listState) {
                        snapshotFlow {
                            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
                        }
                            .debounce(300)
                            .collect { (idx, offset) ->
                                currentPage = idx + 1
                                onSavePosition(target.paper.arxivId, idx, offset)
                            }
                    }

                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(vertical = 12.dp, horizontal = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(session.pageCount, key = { it }) { pageIndex ->
                            val bitmap by produceState<ImageBitmap?>(initialValue = null, pageIndex, session) {
                                value = session.renderPage(pageIndex)
                            }
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                shadowElevation = 2.dp,
                                color = if (darkMode) Color(0xFF181818) else Color.White,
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

                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 16.dp)
                    ) {
                        Text(
                            text = "Page $currentPage / ${session.pageCount}",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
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
