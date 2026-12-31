package dev.shirox.android

import android.annotation.SuppressLint
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.request.ImageRequest
import kotlinx.coroutines.delay

/** How far a screen's content stays from its sides: a TV may cut off the edge, and its menu is on the left. */
data class Edges(val start: Dp, val end: Dp)

val phoneEdges = Edges(16.dp, 16.dp)
val tvEdges = Edges(48.dp, 48.dp)
val tvTabEdges = Edges(96.dp, 48.dp)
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

/**
 * The artwork behind a TV screen, all of it, darker where words and rows are. Without a wide picture the
 * poster stands on the right, melting into the [ground]. It changes only once the next one is there.
 */
@Composable
fun Backdrop(spot: Spot?, dim: Float = 1f, ground: Color = Color.Black) {
    val base by animateColorAsState(ground, tween(500), label = "ground")
    val context = LocalContext.current
    val wide = spot?.picture != null
    val wanted = (spot?.picture ?: spot?.poster)?.let { it to wide }
    var ready by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    // Half the width of a 4K TV's screen, which is what apps draw at: more would only cost memory.
    fun picture(of: Pair<String, Boolean>) = ImageRequest.Builder(context).data(of.first).memoryCacheKey("${of.first}#backdrop").size(if (of.second) 1920 else 1344, if (of.second) 1080 else 760).build()
    LaunchedEffect(wanted) {
        if (wanted == null) return@LaunchedEffect
        context.imageLoader.execute(picture(wanted))
        ready = wanted
    }
    val strength by animateFloatAsState(dim, tween(400), label = "dim")
    Box(Modifier.fillMaxSize().background(base)) {
        Crossfade(ready, Modifier.fillMaxSize().graphicsLayer { alpha = strength }, tween(500), label = "backdrop") { shown ->
            if (shown == null) return@Crossfade
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.align(Alignment.TopEnd).then(if (shown.second) Modifier.fillMaxSize() else Modifier.fillMaxWidth(0.7f).height(380.dp))) {
                    AsyncImage(remember(shown) { picture(shown) }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    if (!shown.second) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to base, 0.55f to base.copy(alpha = 0f))).background(Brush.verticalGradient(0.4f to base.copy(alpha = 0f), 1f to base)))
                }
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to base.copy(alpha = 0.85f), 0.35f to base.copy(alpha = 0.5f), 0.75f to base.copy(alpha = 0f))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.25f), 0.3f to Color.Transparent)).background(Brush.verticalGradient(0.3f to base.copy(alpha = 0f), 0.95f to base)))
    }
}

/** A blur of a poster, behind a page of many. */
// Lint misses the assignment below.
@SuppressLint("ProduceStateDoesNotAssignValue")
@Composable
fun Ground(poster: String?) {
    val context = LocalContext.current
    val blur by produceState<ImageBitmap?>(null, poster) {
        // Android before 12 has no blur: down to a few pixels and up again looks the same.
        value = small(context, poster)?.let { Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(it, 6, 9, true), 48, 72, true).asImageBitmap() }
    }
    Crossfade(blur, Modifier.fillMaxSize(), tween(500), label = "ground") {
        if (it != null) Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = ColorFilter.tint(Color.Black.copy(alpha = 0.68f), BlendMode.SrcAtop))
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
 * The TV's menu: icons on the left, and their names once the remote goes there. Back leads to it, and
 * from it to Home, then out. Rows going sideways fade out before they reach it.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SideMenu(items: List<MenuItem>, last: MutableState<FocusRequester?>, rows: Boolean, home: (() -> Unit)?) {
    var open by remember { mutableStateOf(false) }
    val current = remember { FocusRequester() }
    val shown by animateFloatAsState(if (open) 1f else 0f, tween(220), label = "menu")
    val width by animateDpAsState(if (open) 196.dp else 48.dp, tween(220), label = "menu width")
    BackHandler(enabled = !open) { runCatching { current.requestFocus() } }
    BackHandler(enabled = open && home != null) { home?.invoke() }
    fun close(): Boolean = last.value?.let { runCatching { it.requestFocus() }.isSuccess } == true

    Box(Modifier.fillMaxHeight()) {
        if (rows) Box(Modifier.fillMaxHeight().width(tvTabEdges.start - 8.dp).background(Brush.horizontalGradient(0.72f to Color.Black, 1f to Color.Transparent)))
        Box(Modifier.fillMaxHeight().width(420.dp).graphicsLayer { alpha = shown }.background(Brush.horizontalGradient(0f to Color.Black, 0.5f to Color.Black.copy(alpha = 0.92f), 1f to Color.Transparent)))
        Column(
            Modifier.fillMaxHeight().padding(start = 20.dp)
                .onFocusChanged { open = it.hasFocus }
                .onPreviewKeyEvent { it.key == Key.DirectionRight && it.type == KeyEventType.KeyDown && close() }
                .focusProperties { enter = { current } }
                .focusGroup(),
            Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        ) {
            for (item in items) {
                TvSurface(
                    { if (item.chosen) close() else item.choose() },
                    (if (item.chosen) Modifier.focusRequester(current) else Modifier).width(width),
                    Color.White.copy(alpha = if (item.chosen) 0.16f else 0f), CircleShape,
                    ink = if (item.chosen) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, grow = 1f,
                ) {
                    Row(Modifier.height(48.dp).padding(start = 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                        Box {
                            Icon(item.icon, if (open) null else item.label, Modifier.size(24.dp))
                            if (item.busy) Box(Modifier.align(Alignment.TopEnd).size(8.dp).background(LocalContentColor.current, CircleShape))
                        }
                        if (open) Text(item.label, Modifier.graphicsLayer { alpha = shown }, style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}
