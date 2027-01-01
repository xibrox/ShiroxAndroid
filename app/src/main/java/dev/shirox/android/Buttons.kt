package dev.shirox.android

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

// Material's buttons under their own names, which the app uses instead of Material's: on a phone they
// give under a finger, and on a TV the one the remote is on turns white, which shows from the sofa.

/** Anything a remote can press: [rest] until it's focused, then white with black on it, or [lit] with white. */
@Composable
fun TvSurface(onClick: () -> Unit, modifier: Modifier, rest: Color, shape: Shape, enabled: Boolean = true, ink: Color = Color.White, grow: Float = 1.05f, lit: Color = Color.White, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val pressed by source.collectIsPressedAsState()
    // Read only while drawing, so what is inside isn't built anew for every frame.
    val color = animateColorAsState(if (focused) lit else rest, tween(140), label = "surface")
    val on = if (!focused) ink else if (lit == Color.White) Color.Black else Color.White
    val scale = animateFloatAsState(if (pressed) 0.97f else if (focused) grow else 1f, tween(140), label = "grow")
    // Only what is inside grows, so a list has no moving edges to follow.
    Box(
        modifier.clickable(source, indication = null, enabled = enabled, onClick = onClick).graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
            alpha = if (enabled) 1f else 0.5f
        }.drawBehind { if (color.value.alpha > 0f) drawOutline(shape.createOutline(size, layoutDirection, this), color.value) },
        propagateMinConstraints = true,
    ) { CompositionLocalProvider(LocalContentColor provides on, content = content) }
}

@Composable
private fun TvButton(onClick: () -> Unit, modifier: Modifier, enabled: Boolean, rest: Color, padding: PaddingValues, content: @Composable RowScope.() -> Unit) =
    TvSurface(onClick, modifier.semantics { role = Role.Button }, rest, CircleShape, enabled) {
        ProvideTextStyle(MaterialTheme.typography.labelLarge) {
            Row(Modifier.heightIn(min = 42.dp).padding(padding), Arrangement.Center, Alignment.CenterVertically, content)
        }
    }

private val tvPadding = PaddingValues(horizontal = 22.dp)

@Composable
fun Button(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, contentPadding: PaddingValues = ButtonDefaults.ContentPadding, content: @Composable RowScope.() -> Unit) =
    if (isTv()) TvButton(onClick, modifier, enabled, Color.White.copy(alpha = 0.22f), tvPadding, content)
    else androidx.compose.material3.Button(onClick, modifier.press(), enabled, contentPadding = contentPadding, content = content)

@Composable
fun OutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    if (isTv()) TvButton(onClick, modifier, enabled, Color.White.copy(alpha = 0.1f), tvPadding, content)
    else androidx.compose.material3.OutlinedButton(onClick, modifier.press(), enabled, content = content)

@Composable
fun FilledTonalButton(onClick: () -> Unit, modifier: Modifier = Modifier, contentPadding: PaddingValues = ButtonDefaults.ContentPadding, content: @Composable RowScope.() -> Unit) =
    if (isTv()) TvButton(onClick, modifier, true, Color.White.copy(alpha = 0.12f), contentPadding, content)
    else androidx.compose.material3.FilledTonalButton(
        onClick, modifier.press(), contentPadding = contentPadding,
        colors = ButtonDefaults.filledTonalButtonColors(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurface), content = content,
    )

@Composable
fun TextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    if (isTv()) TvButton(onClick, modifier, enabled, Color.White.copy(alpha = 0.1f), tvPadding, content)
    else androidx.compose.material3.TextButton(onClick, modifier.press(), enabled, content = content)

@Composable
fun IconButton(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    if (isTv()) TvSurface(onClick, modifier, Color.Transparent, CircleShape) { Box(Modifier.size(44.dp), Alignment.Center) { content() } }
    else androidx.compose.material3.IconButton(onClick, modifier.press(), content = content)

/** On a phone it has [ground] under it until it's chosen, for where there is a picture behind. */
@Composable
fun FilterChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier, ground: Color = Color.Transparent, leadingIcon: (@Composable () -> Unit)? = null) {
    if (!isTv()) return androidx.compose.material3.FilterChip(selected, onClick, label, modifier.press(), leadingIcon = leadingIcon, colors = FilterChipDefaults.filterChipColors(containerColor = ground))
    val chosen = selected
    TvSurface(
        onClick, modifier.semantics { this.selected = chosen }, Color.White.copy(alpha = if (chosen) 0.16f else 0f), CircleShape,
        ink = Color.White.copy(alpha = if (chosen) 1f else 0.6f),
    ) {
        ProvideTextStyle(MaterialTheme.typography.labelLarge) {
            Row(Modifier.heightIn(min = 36.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                leadingIcon?.invoke()
                label()
            }
        }
    }
}

/** Choices beside each other. A remote comes to the one chosen, not to whichever is nearest. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun <T> ChipRow(all: List<T>, chosen: T, name: @Composable (T) -> String, modifier: Modifier = Modifier, choose: (T) -> Unit) {
    val current = remember { FocusRequester() }
    val enter = if (chosen in all) Modifier.focusProperties { enter = { current } } else Modifier
    Row(enter.focusGroup().horizontalScroll(rememberScrollState()).then(modifier), Arrangement.spacedBy(8.dp)) {
        all.forEach { each -> FilterChip(each == chosen, { choose(each) }, { Text(name(each)) }, if (each == chosen) Modifier.focusRequester(current) else Modifier) }
    }
}
