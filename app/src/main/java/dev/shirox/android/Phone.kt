package dev.shirox.android

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * The artwork behind a phone's page, filling the screen and ending in a dark colour of its own, which is
 * all that [strength] leaves when the page scrolls over it. It comes in once it's there; what is known
 * already is there from the first frame.
 */
@Composable
fun Artwork(spot: Spot?, screen: IntSize, strength: () -> Float = { 1f }): Backing? {
    val context = LocalContext.current
    var shown by remember { mutableStateOf(spot?.let { tallBacking(it, screen) }) }
    val fade = remember { Animatable(if (shown == null) 0f else 1f) }
    LaunchedEffect(spot?.tall, spot?.picture, spot?.poster, screen) {
        shown = backing(context, spot ?: return@LaunchedEffect, stage = false, screen) ?: return@LaunchedEffect
        fade.animateTo(1f, tween(if (isWeak(context)) 180 else 350))
    }
    Box(Modifier.fillMaxSize().drawBehind {
        val back = shown ?: return@drawBehind
        drawRect(back.tint.ink, alpha = fade.value)
        drawImage(back.picture, dstSize = IntSize(size.width.toInt(), size.height.toInt()), alpha = fade.value * strength())
    })
    return shown
}

/** Buttons and links in the colours of the artwork they are on. */
@Composable
fun Tinted(tint: ArtworkTint?, content: @Composable () -> Unit) {
    val theme = MaterialTheme.colorScheme
    MaterialTheme(if (tint == null) theme else theme.copy(primary = tint.accent, onPrimary = tint.ink), content = content)
}

/** How far down the screen a page's title is, leaving the artwork its room. */
private const val TITLE_AT = 0.44f

/** What a page is called and about, over its artwork. */
@Composable
fun ArtTitle(screen: Dp, title: String, spot: Spot?, facts: @Composable () -> Unit) = Column(Modifier.padding(top = screen * TITLE_AT), Arrangement.spacedBy(10.dp)) {
    Box(Modifier.heightIn(min = 96.dp), Alignment.BottomStart) { TitleMark(title, spot?.logo, heroStyle(title), height = 110.dp, width = 290.dp, lines = 4) }
    facts()
}

/** The way back, and the title once it has scrolled away. */
@Composable
fun ArtBar(title: String, gone: Boolean, ground: Color, actions: @Composable () -> Unit = {}) {
    val alpha by animateFloatAsState(if (gone) 1f else 0f, label = "bar")
    Row(
        Modifier.fillMaxWidth().drawBehind { drawRect(ground, alpha = alpha * 0.96f) }.statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        BackButton()
        Text(title, Modifier.weight(1f).graphicsLayer { this.alpha = alpha }.clearAndSetSemantics {}, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

/** A show's or movie's page on a phone. */
@Composable
fun ArtPage(spot: Spot?, title: String, facts: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val scroll = rememberScrollState()
    val height = constraints.maxHeight
    val tall = maxHeight
    val back = Artwork(spot, IntSize(constraints.maxWidth, height)) { 1 - 0.8f * (scroll.value / (height * 0.5f)).coerceIn(0f, 1f) }
    Tinted(back?.tint) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = LocalEdges.current.bottom + 24.dp)) {
            Box(Modifier.edges()) { ArtTitle(tall, title, spot, facts) }
            Column(Modifier.widthIn(max = 720.dp), content = content)
        }
        val gone by remember { derivedStateOf { scroll.value > height * (TITLE_AT + 0.06f) } }
        ArtBar(title, gone, back?.tint?.ink ?: Color.Black)
    }
}

/** Something to watch with its picture on the left and what it is beside it. */
@Composable
fun StillRow(picture: String?, title: String, modifier: Modifier = Modifier, above: String? = null, note: String? = null, progress: Float? = null, faded: Boolean = false, missing: () -> Unit = {}, over: @Composable BoxScope.() -> Unit = {}) =
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Box(Modifier.width(150.dp).aspectRatio(16f / 9f).clip(posterShape)) {
            Cover(picture, null, Modifier.fillMaxSize().alpha(if (faded) 0.45f else 1f), missing)
            over()
            if (progress != null) ProgressLine(progress, Modifier.align(Alignment.BottomCenter).padding(8.dp))
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            if (above != null) Text(above, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
