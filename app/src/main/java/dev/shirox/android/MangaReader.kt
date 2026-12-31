package dev.shirox.android

import android.app.Activity
import android.content.Context
import android.util.Log
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.maxBitmapSize
import coil3.size.Dimension
import coil3.size.Size
import dev.shirox.core.LibraryException
import dev.shirox.core.MangaChapter
import dev.shirox.core.MangaPage
import dev.shirox.core.ReadingProgress
import dev.shirox.core.SearchItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The module listed no pages for the chapter. */
class NoPages : Exception()

/** One chapter, in a strip or page by page, and the next one after the last page. */
@Composable
fun ReaderScreen(screen: Screen.Reader, next: (MangaChapter) -> Unit) {
    val (moduleId, manga, chapterHref) = screen
    val module = remember { Modules.list().firstOrNull { it.id == moduleId } }
    val key = "pages:$moduleId:$chapterHref"
    val loaded by load(key) {
        val kept = Downloads.pages(moduleId, chapterHref)
        val chapters = try {
            Core.cachedNow("chapters:$moduleId:${manga.href}") { chaptersOf(module ?: throw NoPages(), manga) }
        } catch (e: Exception) {
            if (kept == null) throw e
            emptyList()
        }.ifEmpty { Downloads.chapters(moduleId, manga.href) } // Without the site, the downloaded ones.
        val pages = kept ?: Modules.ask(module ?: throw NoPages()) { it.pages(chapterHref, manga.href) }.ifEmpty { throw NoPages() }
        chapters to pages
    }
    val context = LocalContext.current
    val view = LocalView.current
    DisposableEffect(Unit) {
        val window = (context as Activity).window
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        view.keepScreenOn = true
        onDispose {
            bars.show(WindowInsetsCompat.Type.systemBars())
            view.keepScreenOn = false
            // Page addresses can expire, so the chapter asks for them again next time.
            Core.forget(key)
        }
    }
    LoadView(loaded) { (chapters, pages) ->
        val at = chapters.indexOfFirst { it.href == chapterHref }
        Pages(moduleId, manga, chapterHref, chapters.getOrNull(at)?.name().orEmpty(), chapters.getOrNull(at)?.number, pages, chapters, chapters.getOrNull(at - 1), chapters.getOrNull(at + 1).takeIf { at >= 0 }, next)
    }
}

/** Manga whose pages turned out to be long strips, so their next chapter starts out as one. */
private val strips = mutableSetOf<String>()

/** How a chapter is read; the names are the ones the Apple app stores. */
@Suppress("EnumEntryName")
enum class ReadingMode(val label: Int) {
    vertical(R.string.reader_vertical),
    pagedLTR(R.string.reader_left_to_right),
    pagedRTL(R.string.reader_right_to_left),
}

/** How wide a scrolling chapter is at most: filling a TV, a page is several screens tall. */
@Suppress("EnumEntryName")
enum class PageWidth(val label: Int, val max: Dp) {
    normal(R.string.reader_width_normal, 640.dp),
    wide(R.string.reader_width_wide, 800.dp),
    full(R.string.reader_width_full, Dp.Infinity),
}

/** How far the reader is zoomed in. A point p of the content is drawn at offset + p * scale. */
class Zoom {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    var width = 0f
    var height = 0f

    /** Zooms by [factor], keeping what is under [at] there. */
    fun by(factor: Float, at: Offset) {
        val new = (scale * factor).coerceIn(1f, 3f)
        val under = (at - offset) / scale
        scale = new
        offset = inside(at - under * new)
    }

    fun move(by: Offset) {
        offset = inside(offset + by)
    }

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    /** No further than the content's edges. */
    private fun inside(o: Offset) = Offset(o.x.coerceIn(width * (1 - scale), 0f), o.y.coerceIn(height * (1 - scale), 0f))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Pages(moduleId: String, manga: SearchItem, chapterHref: String, chapterName: String, number: Double?, pages: List<MangaPage>, chapters: List<MangaChapter>, previous: MangaChapter?, following: MangaChapter?, next: (MangaChapter) -> Unit) {
    val context = LocalContext.current
    val place = remember {
        placeIn(moduleId, manga)?.takeIf { it.chapterHref == chapterHref && !it.done(Core.library.readChapters(moduleId, manga.href).toSet()) }
    }
    val startPage = (place?.page ?: 0).coerceIn(0, pages.lastIndex)
    // A webtoon's page is many screens tall: fitted on one, it would be a sliver nobody can read.
    var long by remember { mutableStateOf(manga.href in strips) }
    fun paged() = Settings.readingMode != ReadingMode.vertical && !long
    val list = rememberLazyListState(initialFirstVisibleItemIndex = startPage)
    // The page after the last one offers the next chapter.
    val pager = rememberPagerState(startPage) { pages.size + 1 }
    fun current() = if (paged()) pager.currentPage else list.firstVisibleItemIndex
    val zoom = remember { Zoom() }
    // How far into the first page to go once its height is known; until then it's also what is saved.
    var pending by remember { mutableStateOf(place?.pageFraction?.takeIf { it > 0 }) }
    // Width over height of the pages seen, so one scrolled back to has its size right away.
    val ratios = remember { mutableStateMapOf<Int, Float>() }
    // Pages that have been on screen, to tell which are first reached from the one below.
    val met = remember { mutableSetOf<Int>() }
    val failed = remember { mutableStateMapOf<Int, Boolean>() }
    var attempt by remember { mutableIntStateOf(0) }
    var info by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf(false) }

    fun save() {
        val page = current().coerceAtMost(pages.lastIndex)
        val height = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == page }?.size ?: 0
        val fraction = pending ?: if (!paged() && height > 0) (list.firstVisibleItemScrollOffset.toDouble() / height).coerceIn(0.0, 1.0) else 0.0
        try {
            Core.library.saveReading(
                ReadingProgress(moduleId, manga.href, manga.title, manga.image.ifEmpty { null }, chapterHref, chapterName, if (ended) pages.lastIndex else page, fraction, pages.size, 0),
                ended,
            )
        } catch (e: LibraryException) {
            Log.w("Shirox", "Saving the place in a manga failed", e)
        }
    }
    LaunchedEffect(Unit) {
        // The end counts once what follows the last page is on screen.
        snapshotFlow { current() to (if (paged()) pager.settledPage == pages.size else list.layoutInfo.visibleItemsInfo.lastOrNull()?.index == pages.size) }.collect { (page, end) ->
            if (paged() && page != startPage) pending = null
            if (end && !ended) {
                ended = true
                if (number != null) Account.track(moduleId, manga, number)
            }
            save()
        }
    }
    LaunchedEffect(Unit) {
        // Saved whenever scrolling stops, since the app can be closed without leaving the reader.
        snapshotFlow { list.isScrollInProgress }.collect { if (it) pending = null else save() }
    }
    DisposableEffect(Unit) { onDispose { save() } }

    val scope = rememberCoroutineScope()
    val back = LocalOnBackPressedDispatcherOwner.current
    val strip = remember { FocusRequester() }
    val button = remember { FocusRequester() }
    val mode = remember { FocusRequester() }
    val atEnd by remember { derivedStateOf { if (paged()) pager.settledPage == pages.size else !list.canScrollForward && list.layoutInfo.totalItemsCount > 0 } }
    val tv = isTv()
    LaunchedEffect(atEnd, info, Settings.readingMode, long) {
        // What gets the focus may only be laid out with this frame.
        withFrameNanos {}
        (if (info && tv) mode else if (atEnd && following != null) button else strip).requestFocus()
    }
    BackHandler(info) { info = false }
    LaunchedEffect(Unit) { snapshotFlow { current() to Settings.readingMode }.collect { if (paged()) zoom.reset() } }

    // Scrolls by itself, until the end or another press on its button.
    var rolling by remember { mutableStateOf(false) }
    val density = LocalDensity.current.density
    LaunchedEffect(rolling) {
        if (!rolling) return@LaunchedEffect
        pending = null
        var last = withFrameNanos { it }
        while (list.canScrollForward) {
            val now = withFrameNanos { it }
            list.dispatchRawDelta(Settings.autoScrollSpeed * density * (now - last) / 1_000_000_000f)
            last = now
        }
        rolling = false
        save()
    }

    fun jump(page: Int) {
        pending = null
        if (paged()) pager.requestScrollToPage(page) else list.requestScrollToItem(page)
    }
    fun turn(by: Int) {
        scope.launch { pager.animateScrollToPage((pager.targetPage + by).coerceIn(0, pages.size)) }
    }
    fun read(new: ReadingMode) {
        // On the same page as before.
        val page = current()
        zoom.reset()
        rolling = false
        Settings.readingMode = new
        jump(page)
    }
    // Where the last touch went down, and whether it moved: a drag over a zoomed page isn't a tap.
    var touched by remember { mutableStateOf<Offset?>(null) }
    var dragged by remember { mutableStateOf(false) }
    fun tap() {
        val at = touched
        touched = null
        if (at != null && dragged) return
        val broken = if (paged()) failed[pager.currentPage] == true else list.layoutInfo.visibleItemsInfo.any { failed[it.index] == true }
        val forward = if (Settings.readingMode == ReadingMode.pagedRTL) -1 else 1
        when {
            broken -> attempt++
            // The outer thirds turn the page.
            at != null && paged() && zoom.scale == 1f && at.x < zoom.width / 3 -> turn(-forward)
            at != null && paged() && zoom.scale == 1f && at.x > zoom.width * 2 / 3 -> turn(forward)
            else -> info = !info
        }
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black)
            .onPreviewKeyEvent { key ->
                val event = key.nativeKeyEvent
                val sideways = if (Settings.readingMode == ReadingMode.pagedRTL) -1 else 1
                val direction = when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN -> 1
                    KeyEvent.KEYCODE_DPAD_UP -> -1
                    KeyEvent.KEYCODE_DPAD_RIGHT -> if (paged()) sideways else 0
                    KeyEvent.KEYCODE_DPAD_LEFT -> if (paged()) -sideways else 0
                    KeyEvent.KEYCODE_BACK -> {
                        // Compose would first spend a Back on moving focus from the button to the strip.
                        if (event.action == KeyEvent.ACTION_UP) back?.onBackPressedDispatcher?.onBackPressed()
                        return@onPreviewKeyEvent true
                    }
                    else -> return@onPreviewKeyEvent false
                }
                // With the bar open, the arrows choose in it.
                if (info || direction == 0) return@onPreviewKeyEvent false
                if (event.action == KeyEvent.ACTION_DOWN && paged()) {
                    if (event.repeatCount == 0 || !pager.isScrollInProgress) turn(direction)
                } else if (event.action == KeyEvent.ACTION_DOWN) {
                    val height = list.layoutInfo.viewportSize.height
                    // One press glides half a screen; held, it keeps rolling.
                    if (event.repeatCount == 0) scope.launch { list.animateScrollBy(direction * height * 0.5f) } else list.dispatchRawDelta(direction * height * 0.08f)
                    pending = null
                }
                true
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    // Seen before the pages do, so two fingers never scroll or turn them.
                    touched = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position
                    dragged = false
                    var moved = Offset.Zero
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.count { it.pressed } > 1) {
                            dragged = true
                            zoom.move(event.calculatePan())
                            zoom.by(event.calculateZoom(), event.calculateCentroid())
                            event.changes.forEach { it.consume() }
                        } else if (zoom.scale > 1f) {
                            val by = event.changes.first().positionChangeIgnoreConsumed()
                            moved += by
                            if (moved.getDistance() > viewConfiguration.touchSlop) dragged = true
                            // The strip still scrolls itself up and down.
                            zoom.move(if (paged()) by else Offset(by.x, 0f))
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .focusRequester(strip)
            .combinedClickable(
                remember { MutableInteractionSource() }, indication = null,
                onDoubleClick = { touched?.let { if (zoom.scale > 1f) zoom.reset() else zoom.by(2.5f, it) } },
            ) { tap() },
        Alignment.TopCenter,
    ) {
        zoom.width = constraints.maxWidth.toFloat()
        zoom.height = constraints.maxHeight.toFloat()
        // The size changed under the zoom: rotated, or a split screen dragged.
        LaunchedEffect(constraints) { zoom.reset() }
        val room = maxWidth
        val shown = minOf(room, Settings.pageWidth.max)
        val width = with(LocalDensity.current) { shown.roundToPx() }

        LaunchedEffect(ratios[startPage]) {
            val ratio = ratios[startPage]?.takeIf { !paged() } ?: return@LaunchedEffect
            pending?.let { list.scrollToItem(startPage, (it * width / ratio).toInt()) }
            pending = null
        }
        // The next pages are downloaded ahead; decoded tiny, since only the file is wanted.
        LaunchedEffect(Unit) {
            snapshotFlow { if (paged()) pager.currentPage else list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
                for (page in pages.drop(last + 1).take(3)) {
                    context.imageLoader.enqueue(request(context, page).size(1).memoryCachePolicy(CachePolicy.DISABLED).build())
                }
            }
        }

        val end = @Composable {
            Column(Modifier.fillMaxWidth().padding(32.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                if (following == null) {
                    Text(stringResource(R.string.manga_caught_up), color = Color.White)
                } else {
                    Button(onClick = { next(following) }, modifier = Modifier.focusRequester(button)) {
                        Text(stringResource(R.string.manga_next, following.name()), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        val zoomed = Modifier.graphicsLayer {
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = zoom.scale
            scaleY = zoom.scale
            translationX = zoom.offset.x
            translationY = zoom.offset.y
        }
        if (paged()) {
            // Left to right even where the system reads right to left: the mode says which way.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                HorizontalPager(
                    pager, zoomed.fillMaxSize(),
                    beyondViewportPageCount = 1,
                    userScrollEnabled = zoom.scale == 1f,
                    reverseLayout = Settings.readingMode == ReadingMode.pagedRTL,
                ) { i ->
                    Box(Modifier.fillMaxSize(), Alignment.Center) {
                        if (i == pages.size) {
                            end()
                        } else {
                            // As large as the file is, for zooming in.
                            PageImage(context, pages[i], i, pages.size, Size.ORIGINAL, attempt, failed, Modifier.fillMaxSize()) { ratio ->
                                if (ratio < 0.4f && !long) {
                                    list.requestScrollToItem(pager.currentPage)
                                    strips += manga.href
                                    long = true
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Zoomed in at either end of the strip, what it can't scroll moves the view instead.
            val rest = remember {
                object : NestedScrollConnection {
                    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                        zoom.move(Offset(0f, available.y * zoom.scale))
                        return Offset.Zero
                    }
                }
            }
            Box(zoomed.fillMaxSize().nestedScroll(rest), Alignment.TopCenter) {
                LazyColumn(Modifier.width(shown).fillMaxHeight(), list) {
                    items(pages.size) { i ->
                        val fromBelow = remember { (i + 1 in met).also { met += i } }
                        PageImage(
                            context, pages[i], i, pages.size, Size(Dimension(width), Dimension.Undefined), attempt, failed,
                            Modifier.fillMaxWidth().aspectRatio(ratios[i] ?: (2f / 3f)),
                        ) { ratio ->
                            if (ratio < 0.4f) {
                                strips += manga.href
                                long = true
                            }
                            // Scrolled up into: it grows upwards, so what is being read stays put.
                            if (fromBelow && i !in ratios && i == list.firstVisibleItemIndex) {
                                list.requestScrollToItem(i, (list.firstVisibleItemScrollOffset + width / ratio - width * 1.5f).toInt().coerceAtLeast(0))
                            }
                            ratios[i] = ratio
                        }
                    }
                    item { end() }
                }
            }
        }
        fun widen(to: PageWidth) {
            // What is being read stays at the top.
            val grown = minOf(room, to.max) / shown
            zoom.reset()
            list.requestScrollToItem(list.firstVisibleItemIndex, (list.firstVisibleItemScrollOffset * grown).toInt())
            Settings.pageWidth = to
        }
        AnimatedVisibility(info && tv, enter = fadeIn(), exit = fadeOut()) {
            val page by remember { derivedStateOf { current().coerceAtMost(pages.lastIndex) } }
            TvReaderBars(
                TvReaderControls(
                    manga.title, chapterName, manga.image, chapters, chapterHref, previous, following, pages, page, rolling, long, paged(), next, ::jump,
                    {
                        rolling = it
                        // Out of the way of what is read.
                        if (it) info = false
                    },
                    ::read, ::widen,
                ),
                mode,
            )
        }
        AnimatedVisibility(info && !tv, enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut()) {
            val page by remember { derivedStateOf { (current() + 1).coerceAtMost(pages.size) } }
            Column(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.92f)).systemBarsPadding().padding(vertical = 16.dp), Arrangement.spacedBy(12.dp)) {
                Row(Modifier.edges(), Arrangement.spacedBy(16.dp)) {
                    Text("${manga.title} · $chapterName", Modifier.weight(1f), Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.library_progress, page, pages.size), color = Color.White)
                }
                if (previous != null || following != null) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).edges(), Arrangement.spacedBy(8.dp)) {
                        previous?.let { OutlinedButton({ next(it) }) { Text(stringResource(R.string.manga_previous, it.name()), maxLines = 1) } }
                        following?.let { OutlinedButton({ next(it) }) { Text(stringResource(R.string.manga_next, it.name()), maxLines = 1) } }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).edges(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    if (long) Text(stringResource(R.string.reader_long), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodyMedium)
                    else for (each in ReadingMode.entries) {
                        val chosen = Settings.readingMode == each
                        FilterChip(chosen, { read(each) }, { Text(stringResource(each.label)) })
                    }
                    if (!paged() && room > PageWidth.normal.max) {
                        Spacer(Modifier.width(16.dp))
                        for (each in PageWidth.entries) {
                            val chosen = Settings.pageWidth == each
                            FilterChip(chosen, { widen(each) }, { Text(stringResource(each.label)) })
                        }
                    }
                }
            }
        }
    }
}

/** A page's picture, tried again by itself a few times when it doesn't load, and on each new [attempt]. */
@Composable
private fun PageImage(context: Context, page: MangaPage, i: Int, count: Int, size: Size, attempt: Int, failed: MutableMap<Int, Boolean>, modifier: Modifier, loaded: (ratio: Float) -> Unit) {
    var tries by remember(attempt) { mutableIntStateOf(0) }
    var showing by remember { mutableStateOf(false) }
    val image = remember(tries, attempt, size) {
        request(context, page).size(size)
            // Webtoon strips are far taller than the 4096 pixels pictures are normally shrunk to,
            // and than a graphics chip takes in one piece.
            .maxBitmapSize(Size(4096, 16384)).allowHardware(false)
            // Makes each try a new request.
            .memoryCacheKeyExtra("try", "$attempt.$tries").build()
    }
    LaunchedEffect(failed[i], tries) {
        if (failed[i] == true && tries < 3) {
            delay(1000L * (tries + 1))
            tries++
        }
    }
    Box(modifier, Alignment.Center) {
        AsyncImage(
            image,
            contentDescription = stringResource(R.string.manga_page, i + 1, count),
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
            onSuccess = {
                loaded(it.painter.intrinsicSize.let { size -> size.width / size.height })
                failed.remove(i)
                showing = true
            },
            onError = { failed[i] = true },
        )
        when {
            showing -> {}
            failed[i] == true && tries >= 3 -> Text(stringResource(if (isTv()) R.string.manga_page_failed_tv else R.string.manga_page_failed), color = Color.White)
            else -> CircularProgressIndicator()
        }
    }
}

internal fun request(context: Context, page: MangaPage) = ImageRequest.Builder(context).data(page.url)
    .httpHeaders(NetworkHeaders.Builder().apply { page.headers.forEach { (name, value) -> set(name, value) } }.build())
