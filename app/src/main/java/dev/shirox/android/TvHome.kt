package dev.shirox.android

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shirox.core.Media
import dev.shirox.core.TitleKind
import dev.shirox.core.anilistPlainDescription
import dev.shirox.core.titlesHome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the rows start: under the featured show, and once the remote is on them. */
private val rowsUnderHero = 424.dp
private val rowsUp = 208.dp

/** Home on a TV: what's trending over its artwork, and rows of posters below it. */
@Composable
fun TvHome(open: (Screen) -> Unit) {
    val state by load("home", keepTrying = true) { Core.anilist.homeFeed() }
    val home = (state as? Load.Ready)?.value
    // Read again each time Home comes back, so the first row is known before anything is drawn.
    val watching = remember { Core.library.continueWatching().any { it.moduleId != null && it.detailHref != null } }
    val reading = remember { Core.library.continueReading().isNotEmpty() }
    val featured = home?.trending?.take(8).orEmpty().map { it.spot(it.title.display()) }
    if (state is Load.Loading) return TvBones()
    TvShelves(featured, open) {
        // Without AniList what was started is still there to go on with.
        val alone = home == null
        if (watching) item(key = "watching") { ContinueRow(open, first = alone) }
        if (reading) item(key = "reading") { ReadingRow(open, first = alone && !watching) }
        if (home != null) {
            item(key = "trending") { MediaRow("trending", stringResource(R.string.home_trending), home.trending, open) }
            item(key = "season") { MediaRow("season", stringResource(R.string.home_this_season), home.seasonal, open) }
            item(key = "last") { MediaRow("last", stringResource(R.string.home_last_season), home.lastSeason, open) }
            item(key = "popular") { MediaRow("popular", stringResource(R.string.home_popular), home.popular, open) }
            item(key = "top rated") { MediaRow("rated", stringResource(R.string.home_top_rated), home.topRated, open) }
        }
        (state as? Load.Failed)?.let { item(key = "failed") { Box(Modifier.height(260.dp)) { ErrorView(it.error, it.retry) } } }
    }
}

/** Movies or shows on a TV, the same way. */
@Composable
fun TvTitles(kind: TitleKind, open: (Screen) -> Unit) {
    val state by load("titles:$kind", keepTrying = true) { titlesHome(kind) }
    when (val it = state) {
        Load.Loading -> TvBones()
        is Load.Failed -> ErrorView(it.error, it.retry)
        is Load.Ready -> TvShelves(it.value.first().titles.take(8).map { t -> t.spot() }, open) {
            for (row in it.value) item(key = row.kind.name) { TitleRowView(row, open) }
        }
    }
}

@Composable
private fun TvBones() = Column(Modifier.fillMaxSize(), Arrangement.Bottom) {
    Column(Modifier.edges().padding(bottom = 24.dp), Arrangement.spacedBy(14.dp)) {
        Bone(Modifier.width(320.dp).height(72.dp))
        Bone(Modifier.width(120.dp).height(42.dp), CircleShape)
        Bone(Modifier.width(480.dp).height(14.dp))
        Bone(Modifier.width(420.dp).height(14.dp))
    }
    Box(Modifier.height(116.dp).clip(posterShape)) { RowBones() }
}

/**
 * A page of the iPad's kind: one show over the whole screen, its rows looking in from below. Down brings
 * them up, and the page then tells about the poster the remote is on.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TvShelves(featured: List<Spot>, open: (Screen) -> Unit, rows: LazyListScope.() -> Unit) {
    var at by rememberSaveable { mutableIntStateOf(0) }
    var inRows by rememberSaveable { mutableStateOf(featured.isEmpty()) }
    val browsing = inRows || featured.isEmpty()
    var focused by remember { mutableStateOf<Spot?>(null) }
    val spot = settled(if (browsing) focused else featured[at % featured.size])
    // The next one's artwork is there before it's asked for.
    LaunchedEffect(at, featured.size) {
        val next = featured.getOrNull((at + 1) % featured.size.coerceAtLeast(1)) ?: return@LaunchedEffect
        withContext(Dispatchers.IO) { runCatching { next.more?.invoke() } }
    }
    val list = rememberLazyListState()
    val hero = remember { FocusRequester() }
    val pinned = with(LocalDensity.current) { Pinned(tvHeading.toPx()) }
    val lift by animateDpAsState(if (browsing) 0.dp else rowsUnderHero - rowsUp, tween(420, easing = FastOutSlowInEasing), label = "rows")
    val away by animateFloatAsState(if (browsing) 0f else 1f, tween(260), label = "hero")

    Box(Modifier.fillMaxSize()) {
        Backdrop(spot, if (browsing) 0.6f else 1f)
        if (browsing) Told(spot)
        if (featured.isNotEmpty()) {
            Hero(
                spot.takeIf { !browsing }, at % featured.size, featured.size, Modifier.graphicsLayer { alpha = away }.focusRequester(hero).onFocusChanged { if (it.hasFocus) inRows = false },
                turn = { at = Math.floorMod(at + it, featured.size) },
            ) { featured[at % featured.size].open?.let(open) }
        }
        CompositionLocalProvider(LocalSpot provides { focused = it }, LocalBringIntoViewSpec provides pinned) {
            LazyColumn(
                Modifier.padding(top = rowsUp).fillMaxSize().graphicsLayer { translationY = lift.toPx() }
                    .onFocusChanged { if (it.hasFocus) inRows = true }
                    // The featured show is behind the rows by now, where a remote wouldn't find it.
                    .onPreviewKeyEvent {
                        val top = list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0
                        it.key == Key.DirectionUp && it.type == KeyEventType.KeyDown && top && featured.isNotEmpty() && runCatching { hero.requestFocus() }.isSuccess
                    },
                // Room below the last row for it to come up to where the others are.
                list, contentPadding = PaddingValues(bottom = 60.dp), content = rows,
            )
        }
    }
}

/** What the poster under the remote is, above the rows. */
@Composable
private fun Told(spot: Spot?) = SpotFade(spot, Modifier.edges().padding(top = 26.dp).height(172.dp), Alignment.BottomStart) {
    Column(Modifier.fillMaxSize(), Arrangement.spacedBy(8.dp, Alignment.Bottom)) {
        TitleMark(it.title, it.logo, MaterialTheme.typography.headlineLarge, Modifier.widthIn(max = 760.dp), 72.dp, 300.dp, 1)
        SpotLine(it, genres = true)
        it.text?.let { text ->
            Text(text, Modifier.widthIn(max = 560.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Hero(spot: Spot?, at: Int, count: Int, modifier: Modifier, turn: (Int) -> Unit, watch: () -> Unit) {
    Column(Modifier.edges().height(rowsUnderHero - 8.dp), Arrangement.spacedBy(14.dp, Alignment.Bottom)) {
        SpotFade(spot, Modifier, Alignment.BottomStart) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TitleMark(it.title, it.logo, MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold), Modifier.widthIn(max = 640.dp))
                SpotLine(it, genres = false)
            }
        }
        // One button for all of them, so the remote stays where it is. Sideways turns the page.
        Button(
            watch,
            modifier.remembersFocus("hero", first = true).onPreviewKeyEvent {
                val step = when (it.key) {
                    Key.DirectionRight -> 1
                    // At the first one Left goes on to the menu.
                    Key.DirectionLeft -> if (at > 0) -1 else 0
                    else -> 0
                }
                if (step != 0 && it.type == KeyEventType.KeyDown) turn(step)
                step != 0
            },
        ) {
            Icon(Icons.Filled.PlayArrow, null, Modifier.size(20.dp))
            Text(stringResource(R.string.detail_watch), Modifier.padding(start = 6.dp))
        }
        SpotFade(spot, Modifier, Alignment.TopStart) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GenreChips(it.genres)
                Text(
                    it.text.orEmpty(), Modifier.widthIn(max = 560.dp), style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                    color = Color.White.copy(alpha = 0.75f), minLines = 3, maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (count > 1) {
            Row(Modifier.graphicsLayer { alpha = if (spot == null) 0f else 1f }.clearAndSetSemantics {}, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, Modifier.size(18.dp), Color.White.copy(alpha = if (at > 0) 0.8f else 0.25f))
                repeat(count) { i ->
                    val width by animateDpAsState(if (i == at) 18.dp else 5.dp, label = "dot")
                    Box(Modifier.width(width).height(5.dp).background(Color.White.copy(alpha = if (i == at) 1f else 0.4f), CircleShape))
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), Color.White.copy(alpha = 0.8f))
            }
        }
    }
}

/**
 * A show or movie on a TV: its logo, buttons and story over the artwork, and [below] them what's related.
 * It has two places to be, all the way up and all the way down, so nothing is ever cut off.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvPage(spot: Spot, body: @Composable ColumnScope.() -> Unit, below: (@Composable () -> Unit)? = null) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var down by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Backdrop(spot, if (down) 0.35f else 1f)
        CompositionLocalProvider(LocalBringIntoViewSpec provides Still) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Column(
                    Modifier.edges().heightIn(min = if (below == null) 500.dp else 456.dp).widthIn(max = 640.dp).padding(top = 48.dp, bottom = 16.dp).onFocusChanged {
                        if (it.hasFocus) {
                            down = false
                            scope.launch { scroll.animateScrollTo(0, tween(380)) }
                        }
                    },
                    Arrangement.spacedBy(14.dp, Alignment.Bottom),
                ) {
                    TitleMark(spot.title, spot.logo, MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold), height = 120.dp, width = 440.dp, lines = 3)
                    body()
                }
                if (below != null) {
                    Box(Modifier.padding(bottom = 24.dp).onFocusChanged {
                        if (it.hasFocus) {
                            down = true
                            scope.launch { scroll.animateScrollTo(scroll.maxValue, tween(380)) }
                        }
                    }) { below() }
                }
            }
        }
    }
}

@Composable
fun TvDetail(screen: Screen.Detail, state: Load<Media>, open: (Screen) -> Unit) {
    val media = (state as? Load.Ready)?.value
    // Known already when it comes from Home, so the logo is there from the first frame.
    val bare = media?.spot(screen.title) ?: Spot("anilist:${screen.id}", screen.title)
    val art by load("art:${screen.id}") { artworkOf(screen.id) ?: throw NoArtwork() }
    val spot = when (val it = art) {
        Load.Loading -> bare.copy(poster = null)
        is Load.Failed -> bare.copy(picture = media?.bannerImage)
        is Load.Ready -> bare.copy(picture = it.value.background ?: media?.bannerImage, logo = it.value.logo)
    }
    val related = media?.relations.orEmpty().filter { it.mediaType == "ANIME" }
    TvPage(spot, {
        when (state) {
            Load.Loading -> DetailBones()
            is Load.Failed -> Box(Modifier.height(200.dp)) { ErrorView(state.error, state.retry) }
            is Load.Ready -> {
                Facts(state.value)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { DetailButtons(state.value, screen.title, open) }
                GenreChips(state.value.genres)
                state.value.description?.let { TvSynopsis(screen.title, anilistPlainDescription(it)) }
            }
        }
    }, if (related.isEmpty()) null else { { RelatedRow(screen.id, related, open) } })
}

/** Asked for again next time, instead of remembering that there was none. */
private class NoArtwork : Exception()

/** A few lines, and all of it in a panel when chosen. */
@Composable
internal fun TvSynopsis(title: String, text: String) {
    var reading by remember { mutableStateOf(false) }
    var longer by remember { mutableStateOf(false) }
    val short = @Composable {
        Text(
            text.replace(Regex("\\s+"), " "), Modifier.padding(if (longer) PaddingValues(horizontal = 14.dp, vertical = 10.dp) else PaddingValues(0.dp)),
            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp), maxLines = 4, overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (it.hasVisualOverflow) longer = true },
        )
    }
    if (longer) TvSurface({ reading = true }, Modifier.offset(x = (-14).dp).remembersFocus("synopsis"), Color.Transparent, tileShape, ink = MaterialTheme.colorScheme.secondary, grow = 1f, content = short)
    else CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.secondary) { short() }
    if (reading) {
        SidePanel(title, { reading = false }) {
            val scroll = rememberScrollState()
            val scope = rememberCoroutineScope()
            Text(
                text,
                Modifier.fillMaxSize().startsFocused().onPreviewKeyEvent {
                    val by = when (it.key) {
                        Key.DirectionDown -> 400f
                        Key.DirectionUp -> -400f
                        else -> return@onPreviewKeyEvent false
                    }
                    if (it.type == KeyEventType.KeyDown) scope.launch { scroll.animateScrollBy(by) }
                    true
                }.focusable().verticalScroll(scroll),
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
            )
        }
    }
}
