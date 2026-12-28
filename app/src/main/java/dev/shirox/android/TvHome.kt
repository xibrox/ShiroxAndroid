package dev.shirox.android

import android.util.Log
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shirox.core.Media
import dev.shirox.core.anilistPlainDescription
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The show a TV's remote is on, which the top of the screen is about. [media] when AniList's facts are known already. */
data class Spot(val id: Long?, val title: String, val cover: String?, val note: String?, val media: Media? = null)

val LocalSpot = compositionLocalOf<(Spot) -> Unit> { {} }

/** Home on a TV: rows of posters, with the show the remote is on told about above them, over its artwork. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvHome(open: (Screen) -> Unit) {
    val state by load("home", keepTrying = true) { Core.anilist.homeFeed() }
    val home = (state as? Load.Ready)?.value
    var focused by remember { mutableStateOf<Spot?>(null) }
    // Read again each time Home comes back, so the first row is known before anything is drawn.
    val watching = remember { Core.library.continueWatching().any { it.moduleId != null && it.detailHref != null } }
    val reading = remember { Core.library.continueReading().isNotEmpty() }
    val pinned = with(LocalDensity.current) { Pinned(tvHeading.toPx()) }

    Box(Modifier.fillMaxSize()) {
        Spotlight { focused }
        Column {
            Spacer(Modifier.height(212.dp))
            CompositionLocalProvider(LocalSpot provides { focused = it }, LocalBringIntoViewSpec provides pinned) {
                // Room below the last row for it to come up to where the others are.
                LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(), contentPadding = PaddingValues(bottom = 60.dp)) {
                    if (watching) item(key = "watching") { ContinueRow(open, first = true) }
                    if (reading) item(key = "reading") { ReadingRow(open, first = !watching) }
                    val row = @Composable { key: String, heading: Int, media: List<Media>, first: Boolean -> MediaRow(key, stringResource(heading), media, open, first) }
                    if (home != null) {
                        item(key = "trending") { row("trending", R.string.home_trending, home.trending, !watching && !reading) }
                        item(key = "season") { row("season", R.string.home_this_season, home.seasonal, false) }
                        item(key = "last") { row("last", R.string.home_last_season, home.lastSeason, false) }
                        item(key = "popular") { row("popular", R.string.home_popular, home.popular, false) }
                        item(key = "top rated") { row("rated", R.string.home_top_rated, home.topRated, false) }
                    } else {
                        (state as? Load.Failed)?.let { item(key = "failed") { Box(Modifier.height(260.dp)) { ErrorView(it.error, it.retry) } } }
                        if (state is Load.Loading) items(2) { RowBones() }
                    }
                }
            }
        }
    }
}

/** Follows the remote once it rests somewhere, not every poster it passes. */
@Composable
private fun Spotlight(focused: () -> Spot?) {
    var spot by remember { mutableStateOf<Spot?>(null) }
    val now = focused()
    LaunchedEffect(now) {
        if (now == null) return@LaunchedEffect
        if (spot != null) delay(220)
        spot = now
        // Continue Watching knows little more than a name.
        val id = now.id ?: return@LaunchedEffect
        if (now.media != null) return@LaunchedEffect
        try {
            val media = Core.cached("detail:$id") { Core.anilist.detail(id) }
            spot = now.copy(media = media)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Shirox", "No artwork for Home", e)
        }
    }
    Backdrop(spot?.let { it.media?.bannerImage ?: it.cover })
    AnimatedContent(spot, transitionSpec = { fadeIn(tween(260, 60)) togetherWith fadeOut(tween(120)) }, contentKey = { it?.title }, label = "spot") { shown ->
        Column(Modifier.edges().padding(top = 24.dp).padding(top = 26.dp).height(156.dp), Arrangement.spacedBy(8.dp)) {
            if (shown == null) return@Column
            // One line each at the top, so nothing moves up or down from one show to the next.
            Text(shown.title, Modifier.widthIn(max = 760.dp), style = MaterialTheme.typography.headlineLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val media = shown.media
            val facts = listOfNotNull(shown.note, media?.averageScore?.let { stringResource(R.string.detail_score, it) }) + media?.genres.orEmpty().take(3)
            if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            media?.description?.let {
                val text = remember(it) { anilistPlainDescription(it).replace(Regex("\\s+"), " ") }
                Text(text, Modifier.widthIn(max = 560.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * A show on a TV: its name and buttons over the artwork, and what's related below. It has two places to
 * be, all the way up and all the way down, so nothing is ever cut off.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvDetail(screen: Screen.Detail, state: Load<Media>, open: (Screen) -> Unit) {
    val media = (state as? Load.Ready)?.value
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var below by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        // A cover is too small for the whole width; which of the two there is shows once the page has loaded.
        Backdrop(media?.bannerImage ?: screen.cover.takeIf { state !is Load.Loading }, if (below) 0.35f else 1f, wide = media?.bannerImage != null)
        CompositionLocalProvider(LocalBringIntoViewSpec provides Still) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Column(
                    Modifier.edges().heightIn(min = 452.dp).widthIn(max = 620.dp).padding(top = 48.dp, bottom = 12.dp).onFocusChanged {
                        if (it.hasFocus) {
                            below = false
                            scope.launch { scroll.animateScrollTo(0, tween(380)) }
                        }
                    },
                    Arrangement.spacedBy(12.dp, Alignment.Bottom),
                ) {
                    Text(screen.title, style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold), maxLines = 3, overflow = TextOverflow.Ellipsis)
                    when (state) {
                        Load.Loading -> DetailBones()
                        is Load.Failed -> Box(Modifier.height(200.dp)) { ErrorView(state.error, state.retry) }
                        is Load.Ready -> {
                            Facts(state.value)
                            state.value.description?.let { TvSynopsis(screen.title, anilistPlainDescription(it)) }
                            Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { DetailButtons(state.value, screen.title, open) }
                        }
                    }
                }
                val related = media?.relations.orEmpty().filter { it.mediaType == "ANIME" }
                if (related.isNotEmpty()) {
                    Box(Modifier.padding(bottom = 24.dp).onFocusChanged {
                        if (it.hasFocus) {
                            below = true
                            scope.launch { scroll.animateScrollTo(scroll.maxValue, tween(380)) }
                        }
                    }) { RelatedRow(screen.id, related, open) }
                }
            }
        }
    }
}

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
