package dev.shirox.android

import android.content.Context
import android.util.Log
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shirox.core.HomeFeed
import dev.shirox.core.LibraryException
import dev.shirox.core.Media
import dev.shirox.core.SearchItem
import dev.shirox.core.TitleKind
import dev.shirox.core.titlesHome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** A word along the top of a phone's Home, and what it leads to. */
private class HomeTab(val id: String, val name: Int, val all: Screen? = null, val content: @Composable () -> Unit)

/**
 * Home on a phone, as in the Apple app: one title fills the screen, a swipe up brings the next, and the
 * words along the top, or a swipe sideways, go from one list to another.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(open: (Screen) -> Unit) {
    if (isTv()) return TvHome(open)
    val state by load("home", keepTrying = true) { Core.anilist.homeFeed() }
    var fresh by remember { mutableStateOf<HomeFeed?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<Throwable?>(null) }
    val scope = rememberCoroutineScope()
    val watching = watchingNow(open)
    val reading = readingNow(open)

    @Composable
    fun Feed(list: HomeFeed.() -> List<Media>) {
        val home = fresh ?: (state as? Load.Ready)?.value
        if (home != null) return HeroPages(home.list().map { it.spot(it.title.display()) }, open)
        (state as? Load.Failed)?.let { ErrorView(it.error, it.retry) } ?: HeroBones()
    }

    @Composable
    fun Titles(kind: TitleKind) {
        val rows by load("titles:$kind", keepTrying = true) { titlesHome(kind) }
        when (val it = rows) {
            Load.Loading -> HeroBones()
            is Load.Failed -> ErrorView(it.error, it.retry)
            is Load.Ready -> HeroPages(it.value.first().titles.map { t -> t.spot() }, open)
        }
    }
    val tabs = listOfNotNull(
        // What was started is there right away, and stays when AniList can't be reached.
        HomeTab("watching", R.string.home_watching) { StartedList(watching) }.takeIf { watching.isNotEmpty() },
        HomeTab("reading", R.string.home_reading) { StartedList(reading) }.takeIf { reading.isNotEmpty() },
        HomeTab("trending", R.string.home_trending, Screen.All(HomeList.TRENDING)) { Feed(HomeList.TRENDING.of) },
        HomeTab("season", R.string.home_this_season, Screen.All(HomeList.SEASON)) { Feed(HomeList.SEASON.of) },
        HomeTab("movies", R.string.titles_movies, Screen.Titles(TitleKind.MOVIE)) { Titles(TitleKind.MOVIE) },
        HomeTab("shows", R.string.titles_shows, Screen.Titles(TitleKind.SHOW)) { Titles(TitleKind.SHOW) },
        HomeTab("last", R.string.home_last_season, Screen.All(HomeList.LAST)) { Feed(HomeList.LAST.of) },
        HomeTab("popular", R.string.home_popular, Screen.All(HomeList.POPULAR)) { Feed(HomeList.POPULAR.of) },
        HomeTab("rated", R.string.home_top_rated, Screen.All(HomeList.RATED)) { Feed(HomeList.RATED.of) },
    )
    var at by rememberSaveable { mutableStateOf("trending") }
    // The first ones come and go with what was started.
    key(tabs.map { it.id }) {
        val pager = rememberPagerState(tabs.indexOfFirst { it.id == at }.coerceAtLeast(0)) { tabs.size }
        LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { at = tabs[it].id } }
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
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { tabs[it].id }) { Box(Modifier.fillMaxSize()) { tabs[it].content() } }
            HomeTabs(tabs, pager.targetPage, open) { scope.launch { pager.animateScrollToPage(it) } }
        }
    }
    failure?.let { FailureDialog(it, open) { failure = null } }
}

@Composable
private fun HomeTabs(tabs: List<HomeTab>, at: Int, open: (Screen) -> Unit, choose: (Int) -> Unit) = Row(Modifier.fillMaxWidth().statusBarsPadding().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
    val scroll = rememberScrollState()
    // Where each word starts, for bringing the chosen one into view.
    val starts = remember { mutableStateMapOf<Int, Int>() }
    LaunchedEffect(at, starts[at]) { starts[at]?.let { scroll.animateScrollTo((it - 120).coerceAtLeast(0)) } }
    Row(Modifier.weight(1f).horizontalScroll(scroll).padding(horizontal = 10.dp).selectableGroup()) {
        tabs.forEachIndexed { i, tab ->
            val alpha by animateFloatAsState(if (i == at) 1f else 0.62f, label = "tab")
            Box(
                Modifier.onGloballyPositioned { starts[i] = it.positionInParent().x.toInt() }.height(48.dp)
                    .selectable(i == at, role = Role.Tab, interactionSource = null, indication = null) { choose(i) }.padding(horizontal = 10.dp),
                Alignment.Center,
            ) { Text(stringResource(tab.name), Modifier.graphicsLayer { this.alpha = alpha }, style = overArt(MaterialTheme.typography.titleMedium).copy(fontWeight = FontWeight.Bold)) }
        }
    }
    tabs[at].all?.let { all -> IconButton({ open(all) }, Modifier.padding(end = 6.dp)) { Icon(painterResource(R.drawable.ic_grid), stringResource(R.string.home_see_all), Modifier.size(26.dp)) } }
}

/** Readable on a picture, whatever is in it. */
@Composable
fun overArt(style: TextStyle) = style.copy(color = Color.White, shadow = Shadow(Color.Black.copy(alpha = 0.5f), Offset(0f, 1f), 10f))

/** The lists AniList's feed has, which also have a page of posters each. */
enum class HomeList(val title: Int, val of: HomeFeed.() -> List<Media>) {
    TRENDING(R.string.home_trending, { trending }),
    SEASON(R.string.home_this_season, { seasonal }),
    LAST(R.string.home_last_season, { lastSeason }),
    POPULAR(R.string.home_popular, { popular }),
    RATED(R.string.home_top_rated, { topRated }),
}

@Composable
fun AllScreen(list: HomeList, open: (Screen) -> Unit) {
    val state by load("home") { Core.anilist.homeFeed() }
    Ground((state as? Load.Ready)?.value?.let { list.of(it).firstOrNull()?.coverLarge })
    Column(Modifier.statusBarsPadding()) {
        TopBar(stringResource(list.title))
        LoadView(state, { PosterBones() }) { home ->
            val media = list.of(home)
            PosterGrid { gridItemsIndexed(media, key = { _, m -> m.id }) { i, m -> MediaCard(m, "all", open, Modifier.appear(i)) } }
        }
    }
}

/** One title a screen, the next one below it. */
@Composable
private fun HeroPages(spots: List<Spot>, open: (Screen) -> Unit) {
    val pager = rememberPagerState { spots.size }
    Box {
        VerticalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { spots[it].key }) { HeroPage(spots[it], open) }
        // How far down the list this is.
        Column(Modifier.align(Alignment.CenterEnd).padding(end = 7.dp).clearAndSetSemantics {}, Arrangement.spacedBy(5.dp)) {
            val first = (pager.currentPage - 3).coerceIn(0, (spots.size - 7).coerceAtLeast(0))
            for (i in first until minOf(first + 7, spots.size)) {
                val height by animateDpAsState(if (i == pager.currentPage) 16.dp else 4.dp, label = "mark")
                Box(Modifier.width(4.dp).height(height).background(Color.White.copy(alpha = if (i == pager.currentPage) 1f else 0.45f), CircleShape))
            }
        }
    }
}

@Composable
private fun HeroPage(bare: Spot, open: (Screen) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) { bare.open?.let(open) }) {
    val spot = told(bare)
    val back = Artwork(spot, IntSize(constraints.maxWidth, constraints.maxHeight))
    Column(
        Modifier.align(Alignment.BottomStart).fillMaxWidth().edges().padding(start = 6.dp, end = 10.dp, bottom = LocalEdges.current.bottom + 12.dp).widthIn(max = 720.dp), Arrangement.spacedBy(12.dp),
    ) {
        val now = spot ?: bare
        TitleMark(now.title, now.logo, heroStyle(now.title), Modifier.padding(end = 24.dp), 110.dp, 280.dp, 3)
        SpotLine(now.copy(genres = now.genres.take(2)), genres = true)
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(now.text.orEmpty(), Modifier.weight(1f), Color.White.copy(alpha = 0.86f), style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp), minLines = 3, maxLines = 3, overflow = TextOverflow.Ellipsis)
            now.watch?.let { TintButton({ open(it.goOn()) }, Modifier.press(), back?.tint ?: ArtworkTint.Neutral, 62.dp) { Icon(Icons.Filled.PlayArrow, stringResource(R.string.detail_watch), Modifier.size(32.dp)) } }
        }
    }
}

/** A title over its artwork, smaller when it's long. */
@Composable
fun heroStyle(title: String) = overArt(MaterialTheme.typography.displaySmall).copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp)
    .let { if (title.length > 28) it.copy(fontSize = 29.sp, lineHeight = 34.sp) else it.copy(fontSize = 40.sp, lineHeight = 44.sp) }

/** [spot] with all there is to know; null until that is known. */
@Composable
fun told(spot: Spot): Spot? = when (val it = load("told:${spot.key}") { spot.more?.invoke() ?: spot }.value) {
    Load.Loading -> null
    is Load.Failed -> spot
    is Load.Ready -> it.value
}

@Composable
private fun HeroBones() = Box(Modifier.fillMaxSize().shimmer()) {
    Column(Modifier.align(Alignment.BottomStart).edges().padding(start = 6.dp, bottom = LocalEdges.current.bottom + 24.dp), Arrangement.spacedBy(14.dp)) {
        Bone(Modifier.width(240.dp).height(44.dp))
        for (width in listOf(300, 260)) Bone(Modifier.width(width.dp).height(14.dp))
    }
}

@Composable
fun RowBones() = Column(Modifier.edges().padding(vertical = 16.dp), Arrangement.spacedBy(14.dp)) {
    Bone(Modifier.width(160.dp).height(20.dp))
    Row(Modifier.horizontalScroll(rememberScrollState(), enabled = false), Arrangement.spacedBy(12.dp)) {
        repeat(8) { Bone(Modifier.width(124.dp).aspectRatio(2f / 3f)) }
    }
}

/** Something to go on with. [still] finds the picture of it, blocking. */
class Started(
    val key: String, val title: String, val note: String?, val progress: Float?, val poster: String?, val still: () -> String?,
    val spot: Spot, val go: () -> Unit, val question: Int, val assurance: Int, val remove: () -> Unit,
)

/** Shows started on a module, most recent first. Choosing one plays where it stopped, or the next episode. */
@Composable
fun watchingNow(open: (Screen) -> Unit): List<Started> {
    // Read again each time Home comes back, so it reflects what was just watched.
    var all by remember { mutableStateOf(Core.library.continueWatching()) }
    return all.filter { it.moduleId != null && it.detailHref != null }.map { item ->
        val episode = item.label()
        Started(
            "watching:${item.showKey}", item.mediaTitle, episode, (item.watchedSeconds / item.totalSeconds).toFloat().takeIf { item.totalSeconds > 0 }, item.imageUrl, item::still,
            item.spot(episode), { open(Screen.Episodes(item.moduleId!!, item.detailHref!!, item.show(), item)) }, R.string.home_remove_from_continue, R.string.home_remove_from_continue_note,
        ) {
            Core.library.remove(item.showKey)
            all = Core.library.continueWatching()
        }
    }
}

/** Manga started on a module, most recent first. Choosing one opens the page it was left on. */
@Composable
fun readingNow(open: (Screen) -> Unit): List<Started> {
    var all by remember { mutableStateOf(Core.library.continueReading()) }
    return all.map { item ->
        val manga = SearchItem(item.title, item.imageUrl.orEmpty(), item.mangaHref)
        Started(
            "reading:${item.moduleId}${item.mangaHref}", item.title, item.chapterName, (item.page + 1f) / item.totalPages, item.imageUrl, { mangaSpot(item.moduleId, manga).picture },
            Spot(item.moduleId + item.mangaHref, item.title, item.chapterName, poster = item.imageUrl, more = { mangaSpot(item.moduleId, manga, item.chapterName) }),
            { open(Screen.Manga(item.moduleId, manga, resume = true)) }, R.string.home_remove_from_reading, R.string.home_remove_from_reading_note,
        ) {
            Core.library.removeReading(item.moduleId, item.mangaHref)
            all = Core.library.continueReading()
        }
    }
}

/** Its wide picture, or the poster when there is none; null while looking. */
@Composable
private fun Started.picture(): String? = when (val it = load("still:$key:$note") { still() ?: throw NoArtwork() }.value) {
    Load.Loading -> null
    is Load.Failed -> poster
    is Load.Ready -> it.value
}

@Composable
private fun Removing(item: Started?, done: () -> Unit) {
    if (item != null) RemoveDialog(stringResource(item.question, item.title), stringResource(item.assurance), done) { item.remove() }
}

/** A TV's row of them. */
@Composable
fun StartedRow(heading: Int, items: List<Started>, first: Boolean) {
    var removing by remember { mutableStateOf<Started?>(null) }
    Removing(removing) { removing = null }
    val spot = LocalSpot.current
    PosterRow(stringResource(heading)) {
        itemsIndexed(items, key = { _, it -> it.key }) { i, item ->
            MediaCard(
                item.title, item.picture(), item.go, Modifier.width(208.dp).animateItem(), item.key, item.note, item.progress,
                first && i == 0, wide = true, onFocus = { spot(item.spot) }, onLongClick = { removing = item },
            )
        }
    }
}

/** A phone's: the last one large, the others under it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StartedList(items: List<Started>) {
    var removing by remember { mutableStateOf<Started?>(null) }
    Removing(removing) { removing = null }
    Ground(items.firstOrNull()?.poster)
    val edges = LocalEdges.current
    LazyColumn(Modifier.statusBarsPadding().padding(top = 48.dp).widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(edges.start, 8.dp, edges.end, edges.bottom + 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        itemsIndexed(items, key = { _, it -> it.key }) { i, item ->
            if (i == 0) {
                MediaCard(item.title, item.picture(), item.go, Modifier.animateItem(), note = item.note, progress = item.progress, wide = true, onLongClick = { removing = item })
            } else {
                StillRow(
                    item.picture(), item.title, Modifier.animateItem().press().clip(posterShape).combinedClickable(onLongClick = { removing = item }, onClick = item.go),
                    note = item.note, progress = item.progress,
                )
            }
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
