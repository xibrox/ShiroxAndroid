package dev.shirox.android

import android.annotation.SuppressLint
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

/** How far a screen's content stays from its sides: a TV may cut off the edge, and its menu is on the left; a phone's tabs float over the [bottom]. */
data class Edges(val start: Dp, val end: Dp, val bottom: Dp = 0.dp)

val phoneEdges = Edges(16.dp, 16.dp)
val tvEdges = Edges(48.dp, 48.dp)
val tvTabEdges = Edges(100.dp, 48.dp)
val LocalEdges = compositionLocalOf { phoneEdges }

fun Modifier.edges(): Modifier = composed { LocalEdges.current.let { padding(start = it.start, end = it.end) } }

/** What the remote was last on, for coming back to it from the menu. */
val LocalLastFocus = compositionLocalOf<MutableState<FocusRequester?>?> { null }

/** Keeps what the remote is on in one place and moves the list under it, so eyes don't have to travel. */
@OptIn(ExperimentalFoundationApi::class)
class Pinned(private val at: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = offset - at
}

/** For a page that decides itself where to scroll. */
@OptIn(ExperimentalFoundationApi::class)
object Still : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

/** What was last behind a page, for the next one to start from instead of from black. */
private var lastBacking: Backing? = null

/**
 * The artwork behind a TV screen, melting into a dark colour of its poster where words and rows are. On a
 * [stage] it stands free of them at the top right. It changes only once the next one is there.
 *
 * It's one picture with its shades in it: mixing them anew for every frame is more than a TV's chip can do.
 */
@Composable
fun Backdrop(spot: Spot?, dim: Float = 1f, stage: Boolean = false) {
    val context = LocalContext.current
    var under by remember { mutableStateOf<Backing?>(null) }
    var shown by remember { mutableStateOf(lastBacking) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(spot?.picture, spot?.poster, stage) {
        // Only words so far: what is there stays until there is more.
        if (spot == null || spot.picture == null && spot.poster == null) return@LaunchedEffect
        val next = backing(context, spot, stage) ?: return@LaunchedEffect
        if (next === shown) return@LaunchedEffect
        under = shown
        fade.snapTo(0f)
        shown = next
        lastBacking = next
        fade.animateTo(1f, tween(450))
        under = null
    }
    val strength = animateFloatAsState(dim, tween(300), label = "dim")
    Box(Modifier.fillMaxSize().drawBehind {
        val whole = IntSize(size.width.toInt(), size.height.toInt())
        val top = shown ?: return@drawBehind
        if (strength.value < 1f) drawRect(top.tint.ink)
        under?.let { drawImage(it.picture, dstSize = whole, alpha = strength.value) }
        drawImage(top.picture, dstSize = whole, alpha = strength.value * fade.value)
    })
}

/** A blur of a poster, behind a page of many. */
// Lint misses the assignment below.
@SuppressLint("ProduceStateDoesNotAssignValue")
@Composable
fun Ground(poster: String?, shade: Float = 0.68f) {
    val context = LocalContext.current
    val blur by produceState<ImageBitmap?>(null, poster) {
        value = small(context, poster)?.let { blurred(it).asImageBitmap() }
    }
    Crossfade(blur, Modifier.fillMaxSize(), tween(500), label = "ground") {
        if (it != null) Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = ColorFilter.tint(Color.Black.copy(alpha = shade), BlendMode.SrcAtop))
    }
}

/** What a [Tile] lies on until the remote comes to it. */
val LocalTile = compositionLocalOf { Color.White.copy(alpha = 0.09f) }

/** Something to choose or read, sliding in from the right over what it belongs to. */
@Composable
fun SidePanel(title: String, dismiss: () -> Unit, content: @Composable () -> Unit) {
    val tv = isTv()
    Dialog(dismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val away = remember { Animatable(1f) }
        LaunchedEffect(Unit) { away.animateTo(0f, tween(260, easing = FastOutSlowInEasing)) }
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { dismiss() } }) {
            Column(
                Modifier.align(Alignment.CenterEnd).padding(if (tv) 16.dp else 0.dp).widthIn(max = 400.dp).fillMaxWidth(0.8f).fillMaxHeight()
                    .graphicsLayer { translationX = away.value * (size.width + 16.dp.toPx()) }
                    .background(MaterialTheme.colorScheme.surfaceContainerLow, if (tv) RoundedCornerShape(28.dp) else RectangleShape)
                    // Touches between the choices don't close it.
                    .pointerInput(Unit) { detectTapGestures { } }
                    .systemBarsPadding().padding(horizontal = if (tv) 16.dp else 24.dp, vertical = if (tv) 24.dp else 28.dp),
                Arrangement.spacedBy(16.dp),
            ) {
                Text(title, Modifier.padding(horizontal = if (tv) 16.dp else 0.dp), style = MaterialTheme.typography.titleLarge)
                // One surface with plain lines on it.
                CompositionLocalProvider(LocalTile provides if (tv) Color.Transparent else LocalTile.current, content = content)
            }
        }
    }
}

/**
 * A text field, which on a TV is a button until it's chosen: a field opens the keyboard over the screen
 * as soon as the remote passes it. [field] gets its modifier, and what to call when the typing is over.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TvTyping(text: String, placeholder: String, icon: ImageVector, modifier: Modifier, first: Boolean = true, field: @Composable (Modifier, () -> Unit) -> Unit) {
    if (!isTv()) return field(modifier) {}
    var typing by remember { mutableStateOf(false) }
    var entered by remember { mutableStateOf(false) }
    if (typing) {
        // Back closes the keyboard and the typing with it; the field left alone would swallow the next key.
        field(modifier.startsFocused().onPreInterceptKeyBeforeSoftKeyboard {
            if (it.key != Key.Back) return@onPreInterceptKeyBeforeSoftKeyboard false
            if (it.type == KeyEventType.KeyUp) typing = false
            true
        }.onFocusChanged {
            if (it.hasFocus) entered = true else if (entered) typing = false
        }) { typing = false }
        return
    }
    TvSurface(
        {
            entered = false
            typing = true
        },
        modifier.remembersFocus("typing", first), Color.White.copy(alpha = 0.1f), CircleShape, grow = 1.01f,
    ) {
        Row(Modifier.height(52.dp).padding(horizontal = 18.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(22.dp))
            Text(text.ifEmpty { placeholder }, color = if (text.isEmpty()) faint() else LocalContentColor.current, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Puts the remote here once it's on screen. */
fun Modifier.startsFocused(yes: Boolean = true): Modifier = composed {
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (!yes) return@LaunchedEffect
        // A window takes a moment before it can have the focus.
        repeat(10) {
            delay(30)
            if (runCatching { requester.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }
    focusRequester(requester)
}

class MenuItem(val label: String, val icon: Painter, val chosen: Boolean, val busy: Boolean, val choose: () -> Unit)

/**
 * The TV's menu: icons floating on the left, and their names once the remote goes there. Left leads to it
 * from any row, as does Back, and from it Back goes to Home, then out.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SideMenu(items: List<MenuItem>, last: MutableState<FocusRequester?>, home: (() -> Unit)?) {
    var open by remember { mutableStateOf(false) }
    val current = remember { FocusRequester() }
    val width by animateDpAsState(if (open) 176.dp else 44.dp, tween(180), label = "menu")
    BackHandler(enabled = !open) { runCatching { current.requestFocus() } }
    BackHandler(enabled = open && home != null) { home?.invoke() }
    fun close(): Boolean = last.value?.let { runCatching { it.requestFocus() }.isSuccess } == true

    Box(Modifier.fillMaxHeight().padding(start = 20.dp), Alignment.CenterStart) {
        Column(
            Modifier
                .onFocusChanged { open = it.hasFocus }
                .onPreviewKeyEvent { it.key == Key.DirectionRight && it.type == KeyEventType.KeyDown && close() }
                .focusProperties {
                    enter = { current }
                    exit = { if (it == FocusDirection.Up || it == FocusDirection.Down) FocusRequester.Cancel else FocusRequester.Default }
                }
                .focusGroup()
                .background(Color(0xFF1C1C1E).copy(alpha = if (open) 1f else 0.6f), RoundedCornerShape(28.dp)).padding(6.dp),
            Arrangement.spacedBy(6.dp),
        ) {
            for (item in items) {
                TvSurface(
                    { if (item.chosen) close() else item.choose() },
                    (if (item.chosen) Modifier.focusRequester(current) else Modifier).width(width),
                    Color.White.copy(alpha = if (item.chosen) 0.18f else 0f), CircleShape,
                    ink = Color.White.copy(alpha = if (item.chosen) 1f else 0.7f), grow = 1f,
                ) {
                    Row(Modifier.height(44.dp).padding(start = 11.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        Box {
                            Icon(item.icon, if (open) null else item.label, Modifier.size(22.dp))
                            if (item.busy) Box(Modifier.align(Alignment.TopEnd).size(7.dp).background(LocalContentColor.current, CircleShape))
                        }
                        if (open) Text(item.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}
