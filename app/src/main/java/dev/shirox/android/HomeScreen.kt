package dev.shirox.android

import android.content.Context
import android.util.Log
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.shirox.core.HomeFeed
import dev.shirox.core.LibraryException
import dev.shirox.core.Media
import dev.shirox.core.ReadingProgress
import dev.shirox.core.SearchItem
import dev.shirox.core.WatchProgress
import kotlin.coroutines.coroutineContext
import kotlin.math.absoluteValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(open: (Screen) -> Unit) {
    if (isTv()) return TvHome(open)
    val state by load("home", keepTrying = true) { Core.anilist.homeFeed() }
    var fresh by remember { mutableStateOf<HomeFeed?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<Throwable?>(null) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()

    // What was downloaded or started is there right away, and stays when AniList can't be reached.
    val feed = @Composable {
        LazyColumn(Modifier.navigationBarsPadding().fillMaxSize(), list) {
            val home = fresh ?: (state as? Load.Ready)?.value
            val featured = home?.trending?.take(6).orEmpty()
            val bare = home != null && featured.isEmpty() || home == null && state is Load.Failed
            if (bare) item(key = "top") { Box(Modifier.statusBarsPadding()) { TopBar(stringResource(R.string.app_name), back = false) } }
            if (home == null && state is Load.Loading) item(key = "featured") { Bone(Modifier.fillMaxWidth().height(featuredHeight()), RectangleShape) }
            if (featured.isNotEmpty()) item(key = "featured") { Featured(featured, open) }
            item(key = "watching") { ContinueRow(open) }
            item(key = "reading") { ReadingRow(open) }
            if (home != null) {
                item(key = "trending") { MediaRow("trending", stringResource(R.string.home_trending), home.trending, open) }
                item(key = "season") { MediaRow("season", stringResource(R.string.home_this_season), home.seasonal, open) }
                item(key = "last") { MediaRow("last", stringResource(R.string.home_last_season), home.lastSeason, open) }
                item(key = "popular") { MediaRow("popular", stringResource(R.string.home_popular), home.popular, open) }
                item(key = "top rated") { MediaRow("rated", stringResource(R.string.home_top_rated), home.topRated, open) }
            } else {
                (state as? Load.Failed)?.let { item(key = "failed") { ErrorView(it.error, it.retry) } }
                if (state is Load.Loading) items(2) { RowBones() }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
    PullToRefreshBox(refreshing, {
        refreshing = true
        scope.launch {
            try {
                fresh = Core.refresh("home") { Core.anilist.homeFeed() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e
            } finally {
                refreshing = false
            }
        }
    }) {
        feed()
        // Keeps the clock readable over what scrolls under it.
        Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(Color.Black.copy(alpha = 0.6f)))
    }
    failure?.let { FailureDialog(it, open) { failure = null } }
}

@Composable
fun RowBones() = Column(Modifier.edges().padding(vertical = 16.dp), Arrangement.spacedBy(14.dp)) {
    Bone(Modifier.width(160.dp).height(20.dp))
    Row(Modifier.horizontalScroll(rememberScrollState(), enabled = false), Arrangement.spacedBy(12.dp)) {
        repeat(8) { Bone(Modifier.width(124.dp).aspectRatio(2f / 3f)) }
    }
}

/** Wide screens get the banner, narrow ones the poster. */
@Composable
private fun isWide() = LocalConfiguration.current.screenWidthDp >= 600

@Composable
private fun featuredHeight() = if (isWide()) 320.dp else (LocalConfiguration.current.screenWidthDp * 1.2f).dp.coerceAtMost(520.dp)

/** The top of what's trending, a page at a time, going on by itself until it's touched. */
@Composable
private fun Featured(media: List<Media>, open: (Screen) -> Unit) {
    val pager = rememberPagerState { media.size }
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    val context = LocalContext.current
    LaunchedEffect(pager.settledPage, dragged) {
        // Not while someone is on it, with a screen reader, or when the system asks for less motion.
        if (dragged || screenReader(context) || coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
        delay(7000)
        pager.animateScrollToPage((pager.settledPage + 1) % media.size, animationSpec = tween(700))
    }
    val wide = isWide()
    Box(Modifier.fillMaxWidth().height(featuredHeight())) {
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { media[it].id }) { page ->
            val m = media[page]
            val title = m.title.display()
            val cover = m.coverExtraLarge ?: m.coverLarge
            val show = { open(Screen.Detail(m.id, title, cover)) }
            Box(Modifier.fillMaxSize().clipToBounds().clickable(onClick = show)) {
                fun away() = pager.getOffsetDistanceInPages(page)
                // Moves slower than the page, which gives it depth.
                Cover(if (wide) m.bannerImage ?: cover else cover, null, Modifier.fillMaxSize().graphicsLayer { translationX = away() * size.width * 0.35f })
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.45f), 0.25f to Color.Transparent, 0.45f to Color.Transparent, 1f to Color.Black)))
                // The banner is often bright where the title goes.
                if (wide) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.75f), 0.6f to Color.Transparent)))
                Column(
                    Modifier.align(Alignment.BottomStart).widthIn(max = 640.dp).padding(start = 16.dp, end = 16.dp, bottom = 32.dp)
                        .graphicsLayer { alpha = (1 - away().absoluteValue * 1.6f).coerceIn(0f, 1f) },
                    Arrangement.spacedBy(8.dp),
                ) {
                    Text(title, style = MaterialTheme.typography.headlineLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val facts = listOfNotNull(m.averageScore?.let { stringResource(R.string.detail_score, it) }) + m.genres.take(3)
                    Text(facts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Button(show) { Text(stringResource(R.string.home_details)) }
                }
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp), Arrangement.spacedBy(6.dp)) {
            repeat(media.size) { i ->
                val here = pager.currentPage == i
                val width by animateDpAsState(if (here) 22.dp else 6.dp, label = "dot")
                val alpha by animateFloatAsState(if (here) 1f else 0.4f, label = "dot")
                Box(Modifier.width(width).height(6.dp).clip(CircleShape).background(Color.White.copy(alpha = alpha)))
            }
        }
        Text(stringResource(R.string.app_name), Modifier.statusBarsPadding().padding(16.dp), style = MaterialTheme.typography.headlineMedium)
    }
}

/** Shows started on a module, most recent first. Choosing one plays where it stopped, or the next episode. */
@Composable
fun ContinueRow(open: (Screen) -> Unit, first: Boolean = false) {
    // Read again each time Home comes back, so it reflects what was just watched.
    var all by remember { mutableStateOf(Core.library.continueWatching()) }
    var removing by remember { mutableStateOf<WatchProgress?>(null) }
    val items = all.filter { it.moduleId != null && it.detailHref != null }
    removing?.let { item ->
        RemoveDialog(stringResource(R.string.home_remove_from_continue, item.mediaTitle), stringResource(R.string.home_remove_from_continue_note), { removing = null }) {
            Core.library.remove(item.showKey)
            all = Core.library.continueWatching()
        }
    }
    if (items.isEmpty()) return
    val spot = LocalSpot.current
    val tv = isTv()
    PosterRow(stringResource(R.string.home_continue_watching)) {
            itemsIndexed(items, key = { _, it -> it.showKey }) { i, item ->
                val episode = item.label()
                val show = item.show()
                val still = if (tv) load("still:${item.showKey}:${item.season}:${item.episodeNumber}") { item.still() ?: throw NoArtwork() }.value else null
                MediaCard(
                    // Nothing until it's known, rather than the poster blinking past.
                    item.mediaTitle, if (still is Load.Loading) null else (still as? Load.Ready)?.value ?: item.imageUrl, { open(Screen.Episodes(item.moduleId!!, item.detailHref!!, show, item)) }, Modifier.width(if (tv) 208.dp else posterWidth).animateItem(),
                    hero = "watching:${item.showKey}",
                    note = episode,
                    progress = (item.watchedSeconds / item.totalSeconds).toFloat().takeIf { item.totalSeconds > 0 },
                    first = first && i == 0, wide = tv, onFocus = { spot(item.spot(episode)) },
                    onLongClick = { removing = item },
                )
            }
    }
}

/** Manga started on a module, most recent first. Choosing one opens the page it was left on. */
@Composable
fun ReadingRow(open: (Screen) -> Unit, first: Boolean = false) {
    var items by remember { mutableStateOf(Core.library.continueReading()) }
    var removing by remember { mutableStateOf<ReadingProgress?>(null) }
    removing?.let { item ->
        RemoveDialog(stringResource(R.string.home_remove_from_reading, item.title), stringResource(R.string.home_remove_from_reading_note), { removing = null }) {
            Core.library.removeReading(item.moduleId, item.mangaHref)
            items = Core.library.continueReading()
        }
    }
    if (items.isEmpty()) return
    val spot = LocalSpot.current
    val tv = isTv()
    PosterRow(stringResource(R.string.home_continue_reading)) {
            itemsIndexed(items, key = { _, it -> it.moduleId + it.mangaHref }) { i, item ->
                val manga = SearchItem(item.title, item.imageUrl.orEmpty(), item.mangaHref)
                val told = if (tv) load("mangaSpot:${item.moduleId}${item.mangaHref}") { mangaSpot(item.moduleId, manga) }.value else null
                MediaCard(
                    item.title, if (told is Load.Loading) null else (told as? Load.Ready)?.value?.picture ?: item.imageUrl,
                    { open(Screen.Manga(item.moduleId, manga, resume = true)) }, Modifier.width(if (tv) 208.dp else posterWidth).animateItem(),
                    hero = "reading:${item.moduleId}${item.mangaHref}",
                    note = item.chapterName,
                    progress = (item.page + 1f) / item.totalPages,
                    first = first && i == 0, wide = tv,
                    onFocus = { spot(Spot(item.moduleId + item.mangaHref, item.title, item.chapterName, poster = item.imageUrl, more = { mangaSpot(item.moduleId, manga, item.chapterName) })) },
                    onLongClick = { removing = item },
                )
            }
    }
}

/** With a screen reader nothing should move or go away by itself. */
fun screenReader(context: Context) = context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true

@Composable
fun RemoveDialog(title: String, note: String, dismiss: () -> Unit, remove: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = { Text(note) },
        confirmButton = {
            TextButton(onClick = {
                try {
                    remove()
                } catch (e: LibraryException) {
                    Log.w("Shirox", "Removing from Home failed", e)
                }
                dismiss()
            }, modifier = Modifier) { Text(stringResource(R.string.modules_remove)) }
        },
        dismissButton = { TextButton(onClick = dismiss, modifier = Modifier) { Text(stringResource(R.string.common_cancel)) } },
    )
}
