package dev.shirox.android

import android.app.Activity
import android.text.Html
import android.util.Log
import android.view.KeyEvent
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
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

private fun chaptersOf(module: InstalledModule, manga: SearchItem) =
    Modules.ask(module) { it.chapters(manga.href) }.distinctBy { it.href }

private fun placeIn(moduleId: String, manga: SearchItem) =
    Core.library.continueReading().firstOrNull { it.moduleId == moduleId && it.mangaHref == manga.href }

/** Whether a chapter was left at its very end, so there's nothing in it to go back to. */
fun ReadingProgress.done(read: Set<String>) = page >= totalPages - 1 && chapterHref in read

/** The chapter to go on with: the one in progress, the next when that's done, none when caught up. */
fun nextToRead(chapters: List<MangaChapter>, place: ReadingProgress?, read: Set<String>): MangaChapter? {
    val at = chapters.indexOfFirst { it.href == place?.chapterHref }
    if (place == null || at < 0) return chapters.firstOrNull()
    return if (place.done(read)) chapters.getOrNull(at + 1) else chapters[at]
}

@Composable
private fun MangaChapter.name(): String = title ?: stringResource(R.string.manga_chapter, label)

/** A manga on its module: what it's about and its chapters. [resume] opens the one to go on with. */
@Composable
fun MangaScreen(moduleId: String, manga: SearchItem, resume: Boolean, open: (Screen) -> Unit) {
    val module = remember { Modules.list().firstOrNull { it.id == moduleId } }
    if (module == null) {
        Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) { Text(stringResource(R.string.manga_module_gone)) }
        return
    }
    val chapters by load("chapters:$moduleId:${manga.href}") { chaptersOf(module, manga) }
    val place = remember { placeIn(moduleId, manga) }
    val read = remember { Core.library.readChapters(moduleId, manga.href).toSet() }
    fun read(chapter: MangaChapter) = open(Screen.Reader(moduleId, manga, chapter.href))

    // From Continue Reading: straight to the page, once. Coming back from the reader shows the list.
    var resumed by rememberSaveable { mutableStateOf(!resume) }
    LaunchedEffect(chapters) {
        val list = (chapters as? Load.Ready)?.value ?: return@LaunchedEffect
        if (resumed) return@LaunchedEffect
        resumed = true
        nextToRead(list, place, read)?.let { read(it) }
    }

    Column(Modifier.systemBarsPadding()) {
        LoadView(chapters) { list ->
            if (list.isEmpty()) {
                Box(Modifier.fillMaxSize(), Alignment.Center) { Text(stringResource(R.string.manga_no_chapters)) }
                return@LoadView
            }
            // After the chapters, which are what the page is for; without it the page just says less.
            val about by load("manga:$moduleId:${manga.href}") {
                Modules.ask(module) { listOf(it.mangaDetails(manga.href)) }.first()
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(240.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        AsyncImage(manga.image.ifEmpty { null }, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.width(120.dp).aspectRatio(2f / 3f))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(manga.title, style = MaterialTheme.typography.titleLarge)
                            nextToRead(list, place, read)?.let { next ->
                                Button(onClick = { read(next) }, modifier = Modifier.focusRing()) {
                                    Text(if (place == null) stringResource(R.string.manga_read) else stringResource(R.string.manga_continue, next.name()), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            (about as? Load.Ready)?.value?.let { details ->
                                if (details.tags.isNotEmpty()) {
                                    Text(details.tags.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                // Taken from the site's page, often with its HTML entities.
                                val text = remember(details) { Html.fromHtml(details.description.replace("\n", "<br>"), Html.FROM_HTML_MODE_COMPACT).toString().trim() }
                                Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 8, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                items(list, key = { it.href }) { chapter ->
                    OutlinedButton(onClick = { read(chapter) }, modifier = Modifier.focusRing()) {
                        if (chapter.href in read) Icon(Icons.Filled.Check, stringResource(R.string.manga_read_mark), Modifier.size(16.dp).padding(end = 4.dp))
                        Text(chapter.name(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** The module listed no pages for the chapter. */
class NoPages : Exception()

/** One chapter, its pages in a strip from top to bottom, and the next one after the last page. */
@Composable
fun ReaderScreen(screen: Screen.Reader, next: (MangaChapter) -> Unit) {
    val (moduleId, manga, chapterHref) = screen
    val module = remember { Modules.list().firstOrNull { it.id == moduleId } } ?: return
    val key = "pages:$moduleId:$chapterHref"
    val loaded by load(key) {
        val chapters = Core.cachedNow("chapters:$moduleId:${manga.href}") { chaptersOf(module, manga) }
        val pages = Modules.ask(module) { it.pages(chapterHref, manga.href) }.ifEmpty { throw NoPages() }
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
        PageStrip(moduleId, manga, chapterHref, chapters.getOrNull(at)?.name().orEmpty(), pages, chapters.getOrNull(at + 1).takeIf { at >= 0 }, next)
    }
}

@Composable
private fun PageStrip(moduleId: String, manga: SearchItem, chapterHref: String, chapterName: String, pages: List<MangaPage>, following: MangaChapter?, next: (MangaChapter) -> Unit) {
    val context = LocalContext.current
    val place = remember {
        placeIn(moduleId, manga)?.takeIf { it.chapterHref == chapterHref && !it.done(Core.library.readChapters(moduleId, manga.href).toSet()) }
    }
    val startPage = (place?.page ?: 0).coerceIn(0, pages.lastIndex)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = startPage)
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
        val page = list.firstVisibleItemIndex.coerceAtMost(pages.lastIndex)
        val height = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == page }?.size ?: 0
        val fraction = pending ?: if (height > 0) (list.firstVisibleItemScrollOffset.toDouble() / height).coerceIn(0.0, 1.0) else 0.0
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
        snapshotFlow { list.firstVisibleItemIndex to (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index == pages.size) }.collect { (_, end) ->
            if (end) ended = true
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
    val atEnd by remember { derivedStateOf { !list.canScrollForward && list.layoutInfo.totalItemsCount > 0 } }
    LaunchedEffect(atEnd) { (if (atEnd && following != null) button else strip).requestFocus() }
    fun tap() {
        val broken = list.layoutInfo.visibleItemsInfo.any { failed[it.index] == true }
        if (broken) attempt++ else info = !info
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black)
            .onPreviewKeyEvent { key ->
                val event = key.nativeKeyEvent
                val direction = when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN -> 1
                    KeyEvent.KEYCODE_DPAD_UP -> -1
                    KeyEvent.KEYCODE_BACK -> {
                        // Compose would first spend a Back on moving focus from the button to the strip.
                        if (event.action == KeyEvent.ACTION_UP) back?.onBackPressedDispatcher?.onBackPressed()
                        return@onPreviewKeyEvent true
                    }
                    else -> return@onPreviewKeyEvent false
                }
                if (event.action == KeyEvent.ACTION_DOWN) {
                    val height = list.layoutInfo.viewportSize.height
                    // One press glides half a screen; held, it keeps rolling.
                    if (event.repeatCount == 0) scope.launch { list.animateScrollBy(direction * height * 0.5f) } else list.dispatchRawDelta(direction * height * 0.08f)
                    pending = null
                }
                true
            }
            .focusRequester(strip)
            .clickable(remember { MutableInteractionSource() }, indication = null) { tap() },
        Alignment.TopCenter,
    ) {
        // Filling a TV or a tablet on its side, a page would be several screens tall.
        val shown = minOf(maxWidth, 640.dp)
        val width = with(LocalDensity.current) { shown.roundToPx() }

        LaunchedEffect(ratios[startPage]) {
            val ratio = ratios[startPage] ?: return@LaunchedEffect
            pending?.let { list.scrollToItem(startPage, (it * width / ratio).toInt()) }
            pending = null
        }
        // The next pages are downloaded ahead; decoded tiny, since only the file is wanted.
        LaunchedEffect(Unit) {
            snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
                for (page in pages.drop(last + 1).take(3)) {
                    context.imageLoader.enqueue(request(context, page).size(1).memoryCachePolicy(CachePolicy.DISABLED).build())
                }
            }
        }

        LazyColumn(Modifier.widthIn(max = 640.dp).fillMaxSize(), list) {
            items(pages.size) { i ->
                var tries by remember(attempt) { mutableIntStateOf(0) }
                val fromBelow = remember { (i + 1 in met).also { met += i } }
                var showing by remember { mutableStateOf(false) }
                val image = remember(tries, attempt, width) {
                    request(context, pages[i])
                        .size(Size(Dimension(width), Dimension.Undefined))
                        // Webtoon strips are far taller than the 4096 pixels pictures are normally
                        // shrunk to, and than a graphics chip takes in one piece.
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
                Box(Modifier.fillMaxWidth().aspectRatio(ratios[i] ?: (2f / 3f)), Alignment.Center) {
                    AsyncImage(
                        image,
                        contentDescription = stringResource(R.string.manga_page, i + 1, pages.size),
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxSize(),
                        onSuccess = {
                            val ratio = it.painter.intrinsicSize.let { size -> size.width / size.height }
                            // Scrolled up into: it grows upwards, so what is being read stays put.
                            if (fromBelow && i !in ratios && i == list.firstVisibleItemIndex) {
                                list.requestScrollToItem(i, (list.firstVisibleItemScrollOffset + width / ratio - width * 1.5f).toInt().coerceAtLeast(0))
                            }
                            ratios[i] = ratio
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
            item {
                Column(Modifier.fillMaxWidth().padding(32.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                    if (following == null) {
                        Text(stringResource(R.string.manga_caught_up), color = Color.White)
                    } else {
                        Button(onClick = { next(following) }, modifier = Modifier.focusRequester(button).focusRing()) {
                            Text(stringResource(R.string.manga_next, following.name()), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (info) {
            val current by remember { derivedStateOf { (list.firstVisibleItemIndex + 1).coerceAtMost(pages.size) } }
            Row(
                Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.8f)).systemBarsPadding().padding(16.dp),
                Arrangement.spacedBy(16.dp),
            ) {
                Text("${manga.title} · $chapterName", Modifier.weight(1f), Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.library_progress, current, pages.size), color = Color.White)
            }
        }
    }
}

private fun request(context: android.content.Context, page: MangaPage) = ImageRequest.Builder(context).data(page.url)
    .httpHeaders(NetworkHeaders.Builder().apply { page.headers.forEach { (name, value) -> set(name, value) } }.build())
