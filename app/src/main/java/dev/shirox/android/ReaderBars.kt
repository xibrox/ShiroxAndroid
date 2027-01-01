package dev.shirox.android

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.shirox.core.MangaChapter
import dev.shirox.core.MangaPage
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private enum class ReaderPanel { CHAPTERS, SETTINGS }

/** What the reader's bars show, and what they can do. */
class ReaderControls(
    val title: String,
    val chapterName: String,
    val cover: String?,
    val chapters: List<MangaChapter>,
    val chapterHref: String,
    val previous: MangaChapter?,
    val following: MangaChapter?,
    val pages: List<MangaPage>,
    val page: Int,
    /** Scrolls by itself. */
    val rolling: Boolean,
    /** A strip whose pages can't be turned one by one. */
    val long: Boolean,
    val paged: Boolean,
    val open: (MangaChapter) -> Unit,
    val jump: (Int) -> Unit,
    val roll: (Boolean) -> Unit,
    val read: (ReadingMode) -> Unit,
    val widen: (PageWidth) -> Unit,
)

/** The reader's bars, as in the Apple app's new one. [first] is where a TV's remote starts. */
@Composable
fun ReaderBars(controls: ReaderControls, first: FocusRequester) = with(controls) {
    val tv = isTv()
    val tint = artworkTint(cover)
    val line = remember { FocusRequester() }
    var panel by remember { mutableStateOf<ReaderPanel?>(null) }
    // The page being looked for along the line; the reader goes there once the remote rests, or the finger is off it.
    var sought by remember { mutableStateOf<Int?>(null) }
    var held by remember { mutableStateOf(false) }
    fun land() {
        sought?.let(jump)
        sought = null
    }
    LaunchedEffect(sought, held) {
        if (sought == null || held) return@LaunchedEffect
        delay(900)
        land()
    }
    val backwards = paged && Settings.readingMode == ReadingMode.pagedRTL
    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.92f), 0.6f to Color.Black.copy(alpha = 0.78f), 1f to Color.Transparent))
                .then(if (tv) Modifier.padding(start = 48.dp, end = 48.dp, top = 28.dp, bottom = 40.dp) else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 36.dp)),
            Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
        ) {
            BackButton()
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontSize = if (tv) 24.sp else 20.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(chapterName, color = tint.accent, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.focusProperties { if (rolling) down = first else if (pages.size > 1) down = line }.background(Color(0xCC26262A), CircleShape).padding(if (tv) 4.dp else 0.dp), Arrangement.spacedBy(4.dp)) {
                if (chapters.isNotEmpty()) {
                    IconButton({ panel = ReaderPanel.CHAPTERS }, if (pages.size < 2 && !rolling) Modifier.focusRequester(first) else Modifier) {
                        Icon(Icons.AutoMirrored.Filled.List, stringResource(R.string.reader_chapters), Modifier.size(24.dp))
                    }
                }
                IconButton({ panel = ReaderPanel.SETTINGS }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.reader_settings), Modifier.size(24.dp)) }
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                // Dark by the first row: when scrolling, the pages under it are often white.
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.28f to Color.Black.copy(alpha = 0.6f), 1f to Color.Black.copy(alpha = 0.92f)))
                .then(if (tv) Modifier.padding(start = 48.dp, end = 48.dp, top = 48.dp, bottom = 24.dp) else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(start = 12.dp, end = 12.dp, top = 48.dp, bottom = 16.dp)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedVisibility(sought != null) {
                // Goes on showing the last ones while it closes.
                var at by remember { mutableIntStateOf(sought ?: page) }
                sought?.let { at = it }
                PageStrip(pages, at, backwards, tint.accent, if (tv) 4 else 2)
            }
            if (!paged) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
                    if (rolling) {
                        val speed = Settings.autoScrollSpeed
                        val label = stringResource(R.string.player_speed)
                        Text(label, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.titleSmall)
                        ReaderLine(
                            (speed - SPEEDS.first).toFloat() / (SPEEDS.last - SPEEDS.first), Color.White, false,
                            Modifier.weight(1f).semantics { contentDescription = label; stateDescription = "$speed" }, {}, { Settings.autoScrollSpeed = (SPEEDS.first + it * (SPEEDS.last - SPEEDS.first)).roundToInt() },
                        ) { Settings.autoScrollSpeed = (speed + it * 20).coerceIn(SPEEDS) }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    TintButton({ roll(!rolling) }, (if (rolling) Modifier.focusRequester(first) else Modifier).focusProperties { if (pages.size > 1) down = line }, tint, 50.dp) {
                        if (rolling) Icon(painterResource(R.drawable.ic_pause), stringResource(R.string.reader_stop_scrolling), Modifier.size(26.dp))
                        else Icon(Icons.Filled.PlayArrow, stringResource(R.string.reader_auto_scroll), Modifier.size(28.dp))
                    }
                }
            }
            val shown = sought ?: page
            val where = stringResource(R.string.manga_page, shown + 1, pages.size)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ChapterKey(previous, false, open)
                if (pages.size > 1) {
                    ReaderLine(
                        shown.toFloat() / pages.lastIndex, tint.accent, backwards,
                        Modifier.weight(1f).focusRequester(line).then(if (rolling) Modifier else Modifier.focusRequester(first)).semantics { contentDescription = where }, {
                            held = false
                            land()
                        }, {
                            held = true
                            sought = (it * pages.lastIndex).roundToInt()
                        },
                    ) { sought = (shown + it).coerceIn(pages.indices) }
                } else {
                    Spacer(Modifier.weight(1f))
                }
                ChapterKey(following, true, open)
            }
            Text(where, color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"))
        }
    }
    when (panel) {
        ReaderPanel.CHAPTERS -> SidePanel(stringResource(R.string.reader_chapters), { panel = null }) {
            val now = chapters.indexOfFirst { it.href == chapterHref }
            // A few above it, so it isn't at the very edge.
            LazyColumn(state = rememberLazyListState((now - 2).coerceAtLeast(0)), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(chapters) { i, chapter ->
                    Choice(chapter.name(), i == now, i == now.coerceAtLeast(0)) {
                        panel = null
                        if (i != now) open(chapter)
                    }
                }
            }
        }
        ReaderPanel.SETTINGS -> SidePanel(stringResource(R.string.reader_settings), { panel = null }) {
            // On a phone a page is as wide as the screen anyway.
            val widths = !paged && LocalConfiguration.current.screenWidthDp.dp > PageWidth.normal.max
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (long) item { Text(stringResource(R.string.reader_long), Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
                else items(ReadingMode.entries.size) { i ->
                    val each = ReadingMode.entries[i]
                    val chosen = Settings.readingMode == each
                    Choice(stringResource(each.label), chosen, chosen) { read(each) }
                }
                if (widths) {
                    item { Spacer(Modifier.height(8.dp)) }
                    items(PageWidth.entries.size) { i ->
                        val each = PageWidth.entries[i]
                        val chosen = Settings.pageWidth == each
                        Choice(stringResource(each.label), chosen, long && chosen) { widen(each) }
                    }
                }
            }
        }
        null -> {}
    }
}

/** How fast a chapter can scroll by itself, in dp a second. */
private val SPEEDS = 20..800

@Composable
private fun Choice(name: String, chosen: Boolean, first: Boolean, choose: () -> Unit) =
    Tile(name, choose, Modifier.startsFocused(first), trailing = { if (chosen) Icon(Icons.Filled.Check, stringResource(R.string.player_chosen), Modifier.size(20.dp)) })

@Composable
private fun ChapterKey(chapter: MangaChapter?, forward: Boolean, open: (MangaChapter) -> Unit) =
    TvSurface({ chapter?.let(open) }, Modifier, Color.Transparent, CircleShape, enabled = chapter != null) {
        val label = chapter?.let { stringResource(if (forward) R.string.manga_next else R.string.manga_previous, it.name()) }
        Box(Modifier.size(44.dp), Alignment.Center) { Icon(painterResource(R.drawable.ic_next), label, Modifier.size(24.dp).graphicsLayer { scaleX = if (forward) 1f else -1f }) }
    }

/** A line filled to [fraction]; left and right change it by [step], a finger drags it [to] a place, and OK or letting go settles it. [backwards] starts it on the right. */
@Composable
private fun ReaderLine(fraction: Float, accent: Color, backwards: Boolean, modifier: Modifier, ok: () -> Unit, to: (Float) -> Unit, step: (Int) -> Unit) {
    val tv = isTv()
    val drag by rememberUpdatedState(to)
    val done by rememberUpdatedState(ok)
    var focused by remember { mutableStateOf(false) }
    val thickness by animateDpAsState(if (focused) 9.dp else 5.dp, tween(140), label = "line")
    Canvas(
        modifier.height(44.dp).onFocusChanged { focused = it.isFocused }.onKeyEvent {
            val forward = if (backwards) -1 else 1
            val down = it.type == KeyEventType.KeyDown
            when (it.key) {
                Key.DirectionRight -> if (down) step(forward)
                Key.DirectionLeft -> if (down) step(-forward)
                Key.DirectionCenter, Key.Enter -> if (down) ok()
                else -> return@onKeyEvent false
            }
            true
        }.focusable(tv).semantics {
            progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
            setProgress { to(it.coerceIn(0f, 1f)); ok(); true }
        }.pointerInput(backwards) {
            fun at(x: Float) = (x / size.width).coerceIn(0f, 1f).let { if (backwards) 1 - it else it }
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                drag(at(down.position.x))
                // Wherever the finger goes, until it's off the screen.
                do {
                    val change = awaitPointerEvent().changes.first()
                    change.consume()
                    if (change.pressed) drag(at(change.position.x))
                } while (change.pressed)
                done()
            }
        },
    ) {
        val high = thickness.toPx()
        val top = (size.height - high) / 2
        val filled = size.width * fraction.coerceIn(0f, 1f)
        drawRoundRect(Color.White.copy(alpha = 0.3f), Offset(0f, top), Size(size.width, high), CornerRadius(high / 2))
        drawRoundRect(accent, Offset(if (backwards) size.width - filled else 0f, top), Size(filled, high), CornerRadius(high / 2))
        if (focused || !tv) drawCircle(Color.White, 9.dp.toPx(), Offset(if (backwards) size.width - filled else filled, size.height / 2))
    }
}

/** The pages either side of the one sought, that one larger. */
@Composable
private fun PageStrip(pages: List<MangaPage>, at: Int, backwards: Boolean, accent: Color, beside: Int) {
    val around = (at - beside..at + beside).toList()
    Row(Modifier.padding(bottom = 6.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
        for (i in if (backwards) around.reversed() else around) {
            key(i) {
                val current = i == at
                val shape = RoundedCornerShape(6.dp)
                Box(
                    Modifier.size(if (current) 92.dp else 56.dp, if (current) 134.dp else 82.dp).graphicsLayer { alpha = if (current) 1f else 0.65f }
                        .then(if (i in pages.indices) Modifier.clip(shape).background(Color(0xFF292929)) else Modifier)
                        .then(if (current) Modifier.border(3.dp, accent, shape) else Modifier),
                ) { pages.getOrNull(i)?.let { Thumbnail(it) } }
            }
        }
    }
}

@Composable
private fun Thumbnail(page: MangaPage) {
    val context = LocalContext.current
    // Only the pages it stops at are fetched, not all it passes.
    var rested by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(200)
        rested = true
    }
    if (rested) AsyncImage(remember { request(context, page).size(184, 268).build() }, null, Modifier.fillMaxSize(), alignment = Alignment.TopCenter, contentScale = ContentScale.Crop)
}
