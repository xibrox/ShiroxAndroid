package dev.shirox.android

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap

/** Two colours from a poster, the ones the Apple app takes: a bright one, and a dark one to write on it with. */
data class ArtworkTint(val accent: Color, val ink: Color) {
    companion object {
        val Neutral = ArtworkTint(Color.White, Color.hsv(0f, 0f, 0.08f))
        private const val WIDTH = 8
        private const val HEIGHT = 12

        fun of(picture: Bitmap): ArtworkTint {
            val pixels = IntArray(WIDTH * HEIGHT)
            Bitmap.createScaledBitmap(picture, WIDTH, HEIGHT, true).getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
            return of(pixels)
        }

        /** From the poster shrunk to a few pixels: its strongest colour, and the average of its lower third. */
        fun of(pixels: IntArray): ArtworkTint {
            val lower = pixels.takeLast(pixels.size / 3)
            fun mean(shift: Int) = lower.sumOf { it shr shift and 0xFF } / lower.size
            val base = hsv(mean(16) shl 16 or (mean(8) shl 8) or mean(0))
            fun strength(of: FloatArray) = of[1] * of[2]
            val strongest = pixels.map(::hsv).maxBy(::strength)
            return ArtworkTint(
                // Pale enough that the dark symbol on it stays readable whatever the hue.
                if (strength(strongest) < 0.12f) Color.White else Color.hsv(strongest[0], minOf(strongest[1], 0.5f), 1f),
                Color.hsv(base[0], minOf(base[1] * 1.2f, 0.75f), 0.2f),
            )
        }

        private fun hsv(rgb: Int): FloatArray {
            val r = (rgb shr 16 and 0xFF) / 255f
            val g = (rgb shr 8 and 0xFF) / 255f
            val b = (rgb and 0xFF) / 255f
            val high = maxOf(r, g, b)
            val range = high - minOf(r, g, b)
            if (range == 0f) return floatArrayOf(0f, 0f, high)
            val sector = when (high) {
                r -> (g - b) / range
                g -> 2 + (b - r) / range
                else -> 4 + (r - g) / range
            }
            return floatArrayOf((if (sector < 0) sector + 6 else sector) * 60, range / high, high)
        }
    }
}

/** [poster] in a few pixels, for its colours. */
suspend fun small(context: Context, poster: String?): Bitmap? =
    if (poster.isNullOrEmpty()) null else context.imageLoader.execute(ImageRequest.Builder(context).data(poster).size(64, 96).allowHardware(false).memoryCacheKey("$poster#tint").build()).image?.toBitmap()

/** The colours of [poster], white and black until they are known. */
// Lint misses the assignment below.
@SuppressLint("ProduceStateDoesNotAssignValue")
@Composable
fun artworkTint(poster: String?): ArtworkTint {
    val context = LocalContext.current
    val tint by produceState(ArtworkTint.Neutral, poster) {
        value = small(context, poster)?.let(ArtworkTint::of) ?: ArtworkTint.Neutral
    }
    return tint
}

/** The one round button in the artwork's colour. It keeps the colour under the remote, which draws a ring around it. */
@Composable
fun TintButton(onClick: () -> Unit, modifier: Modifier, tint: ArtworkTint, size: Dp, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1f else 0.88f, tween(140), label = "grow")
    Box(
        modifier.clickable(source, indication = null, onClick = onClick).graphicsLayer {
            scaleX = scale
            scaleY = scale
        }.border(3.dp, if (focused) Color.White else Color.Transparent, CircleShape).padding(6.dp).size(size).background(tint.accent, CircleShape),
        Alignment.Center,
    ) { CompositionLocalProvider(LocalContentColor provides tint.ink, content = content) }
}
