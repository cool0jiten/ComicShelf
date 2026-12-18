package com.comicshelf.ui.reader

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.comicshelf.data.local.ComicBookEntity
import com.comicshelf.data.local.ReaderDao
import com.comicshelf.data.local.ReadingDirection
import com.comicshelf.data.parser.ComicPageSource
import com.comicshelf.data.parser.ComicSourceFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, FlowPreview::class)
@Composable
fun ReaderScreen(
    comicUri: String,
    dao: ReaderDao,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var comic by remember { mutableStateOf<ComicBookEntity?>(null) }
    var source by remember { mutableStateOf<ComicPageSource?>(null) }
    var statusText by remember { mutableStateOf("Loading comic...") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var hudVisible by remember { mutableStateOf(true) }
    var currentPage by remember { mutableIntStateOf(0) }
    var direction by remember { mutableStateOf(ReadingDirection.LTR) }
    var resolvedUri by remember(comicUri) { mutableStateOf(comicUri) }

    // Used so the bottom HUD slider can jump either LazyColumn or HorizontalPager
    val jumpRequests = remember { Channel<Int>(Channel.CONFLATED) }

    LaunchedEffect(comicUri) {
        errorMessage = null
        statusText = "Finding comic in library..."

        val entity = withContext(Dispatchers.IO) {
            dao.getComic(comicUri) ?: dao.getComic(Uri.decode(comicUri))
        }

        Log.d("TAG", "ReaderScreen: ${entity?.title} ${entity?.uri} $comicUri")
        if (entity == null) {
            errorMessage = "Comic record not found in database."
            return@LaunchedEffect
        }

        resolvedUri = entity.uri
        comic = entity
        currentPage = entity.currentPage
        direction = entity.direction
        statusText = "Opening ${entity.format.name}..."

        try {
            val opened = ComicSourceFactory.open(context, entity.uri.toUri(), entity.format)
            if (opened.pageCount <= 0) {
                opened.close()
                errorMessage = "This file has 0 readable pages (it may be password-protected or empty)."
                return@LaunchedEffect
            }
            source = opened
            withContext(Dispatchers.IO) {
                dao.updateTotalPages(entity.uri, opened.pageCount)
            }
        } catch (e: Exception) {
            Log.e("TAG", "Failed to open comic", e)
            errorMessage = "Could not open ${entity.format.name}: ${e.localizedMessage ?: "Unsupported or locked file"}"
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            source?.close()
            jumpRequests.close()
        }
    }

    // Check errors BEFORE the loading spinner so failures never stay stuck
    if (errorMessage != null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(errorMessage.orEmpty(), color = Color.White)
                Spacer(Modifier.height(16.dp))
                Button(onClick = onBack) { Text("Go Back") }
            }
        }
        return
    }

    val loadedSource = source
    if (loadedSource == null || comic == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text(statusText, color = Color.White, style = MaterialTheme.typography.bodyMedium)
            }
        }
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (direction == ReadingDirection.VERTICAL) {
            val listState = rememberLazyListState(
                initialFirstVisibleItemIndex = currentPage.coerceIn(0, (loadedSource.pageCount - 1).coerceAtLeast(0))
            )

            var verticalScale by remember { mutableFloatStateOf(1f) }
            var verticalOffset by remember { mutableStateOf(Offset.Zero) }
            var containerSize by remember { mutableStateOf(IntSize.Zero) }
            val isVerticalZoomed = verticalScale > 1.01f

            fun clampOffset(offset: Offset, scale: Float, size: IntSize): Offset {
                if (scale <= 1.01f || size.width == 0 || size.height == 0) return Offset.Zero
                val maxX = ((size.width * (scale - 1f)) / 2f).coerceAtLeast(0f)
                val maxY = ((size.height * (scale - 1f)) / 2f).coerceAtLeast(0f)
                return Offset(
                    x = offset.x.coerceIn(-maxX, maxX),
                    y = offset.y.coerceIn(-maxY, maxY)
                )
            }

            // Sync vertical scroll position -> currentPage & Room
            LaunchedEffect(listState, loadedSource.pageCount, resolvedUri) {
                snapshotFlow {
                    val layoutInfo = listState.layoutInfo
                    val visibleItems = layoutInfo.visibleItemsInfo
                    if (visibleItems.isEmpty()) {
                        listState.firstVisibleItemIndex
                    } else {
                        visibleItems.maxByOrNull { item ->
                            val top = maxOf(item.offset, layoutInfo.viewportStartOffset)
                            val bottom = minOf(item.offset + item.size, layoutInfo.viewportEndOffset)
                            (bottom - top).coerceAtLeast(0)
                        }?.index ?: listState.firstVisibleItemIndex
                    }
                }
                    .distinctUntilChanged()
                    .filter { it in 0 until loadedSource.pageCount }
                    .debounce(150)
                    .collect { page ->
                        currentPage = page
                        withContext(Dispatchers.IO) {
                            dao.updateProgress(resolvedUri, page)
                        }
                    }
            }

            // Handle slider jumps in VERTICAL mode
            LaunchedEffect(listState, direction) {
                jumpRequests.receiveAsFlow().collect { targetPage ->
                    val clamped = targetPage.coerceIn(0, (loadedSource.pageCount - 1).coerceAtLeast(0))
                    verticalScale = 1f
                    verticalOffset = Offset.Zero
                    listState.scrollToItem(clamped)
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { containerSize = it }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { hudVisible = !hudVisible },
                            onDoubleTap = { tapOffset ->
                                if (verticalScale > 1.01f) {
                                    verticalScale = 1f
                                    verticalOffset = Offset.Zero
                                } else {
                                    val targetScale = 2.2f
                                    val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
                                    val rawOffset = (center - tapOffset) * (targetScale - 1f)
                                    verticalScale = targetScale
                                    verticalOffset = clampOffset(rawOffset, targetScale, containerSize)
                                }
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val pointerCount = event.changes.count { it.pressed }
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()

                                val shouldHandle = pointerCount >= 2 || verticalScale > 1.01f
                                if (shouldHandle && (zoomChange != 1f || panChange != Offset.Zero)) {
                                    val nextScale = (verticalScale * zoomChange).coerceIn(1f, 4f)
                                    val nextOffset = if (nextScale > 1.01f) {
                                        clampOffset(verticalOffset + panChange, nextScale, containerSize)
                                    } else {
                                        Offset.Zero
                                    }
                                    verticalScale = nextScale
                                    verticalOffset = nextOffset
                                    event.changes.forEach {
                                        if (it.positionChanged()) it.consume()
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
            ) {
                LazyColumn(
                    state = listState,
                    userScrollEnabled = !isVerticalZoomed,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = verticalScale
                            scaleY = verticalScale
                            translationX = verticalOffset.x
                            translationY = verticalOffset.y
                        }
                ) {
                    items(loadedSource.pageCount, key = { it }) { index ->
                        ComicPageItem(loadedSource, index)
                    }
                }
            }
        } else {
            val pagerState = rememberPagerState(
                initialPage = currentPage.coerceIn(0, (loadedSource.pageCount - 1).coerceAtLeast(0)),
                pageCount = { loadedSource.pageCount }
            )

            // Sync horizontal page -> currentPage & Room
            LaunchedEffect(pagerState.currentPage, resolvedUri) {
                val page = pagerState.currentPage
                currentPage = page
                withContext(Dispatchers.IO) {
                    dao.updateProgress(resolvedUri, page)
                }
            }

            // Handle slider jumps in LTR / RTL mode
            LaunchedEffect(pagerState, direction) {
                jumpRequests.receiveAsFlow().collect { targetPage ->
                    val clamped = targetPage.coerceIn(0, (loadedSource.pageCount - 1).coerceAtLeast(0))
                    pagerState.scrollToPage(clamped)
                }
            }

            var isZoomed by remember { mutableStateOf(false) }

            HorizontalPager(
                state = pagerState,
                reverseLayout = direction == ReadingDirection.RTL,
                userScrollEnabled = !isZoomed,
                beyondViewportPageCount = 1,
                modifier = Modifier.fillMaxSize()
            ) { pageIndex ->
                ZoomableComicPage(
                    source = loadedSource,
                    index = pageIndex,
                    onToggleHud = { hudVisible = !hudVisible },
                    onZoomChanged = { zoomed -> isZoomed = zoomed }
                )
            }
        }

        // Top HUD Overlay
        AnimatedVisibility(
            visible = hudVisible,
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            TopAppBar(
                title = { Text(comic?.title.orEmpty(), maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
//                    IconButton(onClick = {
//                        scope.launch(Dispatchers.IO) {
//                            dao.insertBookmark(
//                                BookmarkEntity(
//                                    comicUri = resolvedUri,
//                                    pageIndex = currentPage
//                                )
//                            )
//                        }
//                    }) {
//                        Icon(Icons.Default.BookmarkAdd, contentDescription = "Bookmark")
//                    }
                    IconButton(onClick = {
                        val next = when (direction) {
                            ReadingDirection.LTR -> ReadingDirection.RTL
                            ReadingDirection.RTL -> ReadingDirection.VERTICAL
                            ReadingDirection.VERTICAL -> ReadingDirection.LTR
                        }
                        direction = next
                        scope.launch(Dispatchers.IO) {
                            dao.updateDirection(resolvedUri, next)
                        }
                    }) {
                        Icon(Icons.Default.SwapHoriz, contentDescription = "Switch Mode")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black.copy(alpha = 0.78f),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                )
            )
        }

        // Bottom HUD Scrubber
        AnimatedVisibility(
            visible = hudVisible && loadedSource.pageCount > 1,
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            val maxPageIndex = (loadedSource.pageCount - 1).coerceAtLeast(0)
            Surface(
                color = Color.Black.copy(alpha = 0.78f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(
                        "${direction.name}  •  Page ${currentPage + 1} of ${loadedSource.pageCount}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = currentPage.toFloat().coerceIn(0f, maxPageIndex.toFloat()),
                        onValueChange = { currentPage = it.toInt() },
                        valueRange = 0f..maxPageIndex.toFloat(),
                        onValueChangeFinished = {
                            val target = currentPage.coerceIn(0, maxPageIndex)
                            scope.launch(Dispatchers.IO) {
                                dao.updateProgress(resolvedUri, target)
                            }
                            jumpRequests.trySend(target)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoomableComicPage(
    source: ComicPageSource,
    index: Int,
    onToggleHud: () -> Unit,
    onZoomChanged: (Boolean) -> Unit
) {
    var scale by remember(source, index) { mutableFloatStateOf(1f) }
    var offsetX by remember(source, index) { mutableFloatStateOf(0f) }
    var offsetY by remember(source, index) { mutableFloatStateOf(0f) }

    LaunchedEffect(scale) {
        onZoomChanged(scale > 1.01f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(source, index) {
                detectTapGestures(
                    onTap = { onToggleHud() },
                    onDoubleTap = {
                        if (scale > 1.01f) {
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            scale = 2.2f
                        }
                    }
                )
            }
            .pointerInput(source, index) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()

                        val shouldHandle = pointerCount >= 2 || scale > 1.01f
                        if (shouldHandle && (zoomChange != 1f || panChange != Offset.Zero)) {
                            val nextScale = (scale * zoomChange).coerceIn(1f, 4f)
                            scale = nextScale
                            if (nextScale > 1.01f) {
                                offsetX += panChange.x
                                offsetY += panChange.y
                            } else {
                                offsetX = 0f
                                offsetY = 0f
                            }
                            event.changes.forEach {
                                if (it.positionChanged()) it.consume()
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offsetX
                translationY = offsetY
            },
        contentAlignment = Alignment.Center
    ) {
        ComicPageItem(source, index)
    }
}

@Composable
private fun ComicPageItem(source: ComicPageSource, index: Int) {
    var bitmap by remember(source, index) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(source, index) {
        bitmap = source.loadPage(index)
    }

    val bmp = bitmap
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = "Page ${index + 1}",
            contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth()
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(420.dp),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator()
        }
    }
}