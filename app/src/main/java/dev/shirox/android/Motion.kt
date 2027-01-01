@file:OptIn(ExperimentalSharedTransitionApi::class)

package dev.shirox.android

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

// Every animation goes through Compose's clock, so Android's "Remove animations" setting turns them all off.

/** What lets a poster fly from one screen to the next; null on TVs, whose chips are too slow for it. */
val LocalShared = compositionLocalOf<SharedTransitionScope?> { null }
val LocalScreenVisibility = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** The last thing a remote was on in this screen, kept while others are on top of it. */
val LocalFocusMemory = compositionLocalOf<MutableState<String?>?> { null }

/** The same picture under the same [key] on two screens moves from one to the other. */
fun Modifier.shared(key: String?, shape: Shape): Modifier = composed {
    val scope = LocalShared.current
    val visibility = LocalScreenVisibility.current
    if (key == null || scope == null || visibility == null) return@composed this
    with(scope) {
        this@composed.sharedElement(rememberSharedContentState(key), visibility, clipInOverlayDuringTransition = OverlayClip(shape))
    }
}

/** Gives under a finger. It only watches the touch, so it works on anything that is clickable itself. */
fun Modifier.press(): Modifier = composed {
    if (isTv()) return@composed this
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), label = "press")
    pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            pressed = true
            try {
                // Ends too when the finger starts to scroll.
                waitForUpOrCancellation()
            } finally {
                pressed = false
            }
        }
    }.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** [press], and a ring while focused, for what isn't a button. */
fun Modifier.focusRing(shape: Shape = CircleShape): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val color by animateColorAsState(if (focused) MaterialTheme.colorScheme.primary else Color.Transparent, tween(120), label = "ring")
    press().onFocusChanged { focused = it.hasFocus }.border(2.dp, color, shape)
}

private var weak: Boolean? = null

/** Little memory goes with a slow chip. What isn't needed to follow what happens doesn't move there. */
fun isWeak(context: Context): Boolean = weak ?: run {
    val manager = context.getSystemService(ActivityManager::class.java)
    val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo).totalMem
    (manager.isLowRamDevice || memory < 3_500_000_000 || Build.SUPPORTED_64_BIT_ABIS.isEmpty()).also { weak = it }
}

/** Fades and rises into place, one after another by [index], the first time it's shown. */
fun Modifier.appear(index: Int = 0): Modifier = composed {
    // A TV's chip drops frames over a dozen of these at once, and the screen itself already fades in.
    if (isTv() || isWeak(LocalContext.current)) return@composed this
    var shown by rememberSaveable { mutableStateOf(false) }
    // What is scrolled to comes without a wait.
    val wait = if (index < 12) index * 30 else 0
    val progress by animateFloatAsState(if (shown) 1f else 0f, tween(300, wait, FastOutSlowInEasing), label = "appear")
    LaunchedEffect(Unit) { shown = true }
    graphicsLayer {
        alpha = progress
        translationY = (1 - progress) * 20.dp.toPx()
    }
}

/** The moving glint of something that is still loading. */
fun Modifier.shimmer(): Modifier = composed {
    if (isWeak(LocalContext.current)) return@composed background(MaterialTheme.colorScheme.surfaceContainer)
    val at = rememberInfiniteTransition(label = "shimmer").animateFloat(-1f, 2f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "shimmer")
    val base = MaterialTheme.colorScheme.surfaceContainer
    drawBehind {
        drawRect(base)
        val x = size.width * at.value
        drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.07f), Color.Transparent), Offset(x, 0f), Offset(x + size.width, size.height)))
    }
}

/** On a TV, coming back puts the remote where it was; [first] is where it starts. */
fun Modifier.remembersFocus(key: String, first: Boolean = false): Modifier = composed {
    val memory = LocalFocusMemory.current
    val last = LocalLastFocus.current
    if (memory == null || !isTv()) return@composed this
    val requester = remember { FocusRequester() }
    val wanted = remember { memory.value == key || first && memory.value == null }
    LaunchedEffect(Unit) {
        if (!wanted) return@LaunchedEffect
        // It can only take the focus once it's laid out.
        withFrameNanos {}
        requester.requestFocus()
    }
    focusRequester(requester).onFocusChanged {
        if (!it.hasFocus) return@onFocusChanged
        memory.value = key
        last?.value = requester
    }
}
