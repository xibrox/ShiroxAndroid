package dev.shirox.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntSize
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A whole screen of artwork with its shades, and its colours, in the dark one of which it ends. */
class Backing(val picture: ImageBitmap, val tint: ArtworkTint)

// Smaller than the screen, which doesn't show from a sofa and is half the work and memory.
private const val WIDTH = 1280
private const val HEIGHT = 720
/** How wide it is for a phone; posters aren't any sharper. */
private const val PHONE = 720

/** A page, the one behind it and the ones next to it. */
private val kept = LruCache<String, Backing>(6)

/** What is there for [spot] on a phone's screen without waiting. */
fun tallBacking(spot: Spot, screen: IntSize): Backing? = kept[key(spot, false, screen)]

private fun key(spot: Spot, stage: Boolean, tall: IntSize?) = "${spot.tall}|${spot.picture}|${spot.poster}|$stage|$tall"

/** The one for [spot], made once; null when its pictures don't load. For a phone it's as [tall] as the screen. */
suspend fun backing(context: Context, spot: Spot, stage: Boolean, tall: IntSize? = null): Backing? {
    val key = key(spot, stage, tall)
    val upright = tall != null && tall.height > tall.width
    val (w, h) = if (tall == null) WIDTH to HEIGHT else if (upright) PHONE to PHONE * tall.height / tall.width else WIDTH to WIDTH * tall.height / tall.width
    kept[key]?.let { return it }
    val poster = small(context, spot.poster)
    // Held upright a poster fills the screen better.
    val art = (if (upright) listOf(spot.tall, spot.poster, spot.picture) else listOf(spot.picture, spot.tall.takeIf { tall != null })).filterNotNull().firstNotNullOfOrNull {
        context.imageLoader.execute(ImageRequest.Builder(context).data(it).size(w, h).allowHardware(false).memoryCacheKey("$it#backdrop$w").build()).image?.toBitmap()
    }
    if (art == null && poster == null) return null
    return withContext(Dispatchers.Default) {
        val tint = poster?.let(ArtworkTint::of) ?: ArtworkTint(Color.White, Color.Black)
        val made = if (tall != null && art != null) paintTall(art, tint.ink, w, h) else paint(art, poster, tint.ink, stage)
        // Handed to the graphics chip here, not in the middle of an animation.
        val ready = if (Build.VERSION.SDK_INT >= 26) made.copy(Bitmap.Config.HARDWARE, false) ?: made else made
        Backing(ready.asImageBitmap(), tint).also { kept.put(key, it) }
    }
}

private fun paint(art: Bitmap?, poster: Bitmap?, ground: Color, staged: Boolean): Bitmap {
    // Mere colours have no edge to stand free with.
    val stage = staged && art != null
    val out = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    canvas.drawColor(ground.toArgb())
    val (w, h) = WIDTH.toFloat() to HEIGHT.toFloat()
    val place = if (stage) RectF(w * 0.22f, 0f, w, h * 0.78f) else RectF(0f, 0f, w, h)
    if (art != null) canvas.drawBitmap(art, middle(art, place.width() / place.height()), place, paint)
    // A poster stretched over a TV is all pixels, so only its colours.
    else if (poster != null) blurred(poster).let { canvas.drawBitmap(it, middle(it, place.width() / place.height()), place, paint) }

    fun shade(x0: Float, y0: Float, x1: Float, y1: Float, color: Color, vararg stops: Pair<Float, Float>) {
        paint.shader = LinearGradient(x0, y0, x1, y1, stops.map { color.copy(alpha = it.second).toArgb() }.toIntArray(), stops.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
    }
    if (art == null) canvas.drawColor(ground.copy(alpha = 0.45f).toArgb())
    if (stage) {
        shade(place.left, 0f, w * 0.68f, 0f, ground, 0f to 1f, 0.3f to 0.8f, 0.65f to 0.3f, 1f to 0f)
        shade(0f, h * 0.3f, 0f, place.bottom, ground, 0f to 0f, 0.5f to 0.4f, 0.85f to 0.92f, 1f to 1f)
    } else {
        shade(0f, 0f, w * 0.8f, 0f, ground, 0f to 0.92f, 0.5f to 0.64f, 1f to 0f)
        shade(0f, h * 0.3f, 0f, h * 0.95f, ground, 0f to 0f, 1f to 1f)
    }
    shade(0f, 0f, 0f, h * 0.2f, Color.Black, 0f to 0.35f, 1f to 0f)
    return out
}

/** The picture from edge to edge at the top, melting into the dark colour where the words are. */
private fun paintTall(art: Bitmap, ground: Color, width: Int, height: Int): Bitmap {
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    canvas.drawColor(ground.toArgb())
    val (w, h) = width.toFloat() to height.toFloat()
    val place = RectF(0f, 0f, w, h * 0.8f)
    canvas.drawBitmap(art, middle(art, place.width() / place.height()), place, paint)
    fun shade(from: Float, to: Float, color: Color, vararg stops: Pair<Float, Float>) {
        paint.shader = LinearGradient(0f, from, 0f, to, stops.map { color.copy(alpha = it.second).toArgb() }.toIntArray(), stops.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, from, w, to, paint)
    }
    shade(h * 0.36f, place.bottom + 1, ground, 0f to 0f, 0.25f to 0.42f, 0.42f to 0.82f, 0.6f to 0.96f, 1f to 1f)
    shade(0f, h * 0.18f, Color.Black, 0f to 0.6f, 0.5f to 0.35f, 1f to 0f)
    return out
}

/** The part of a picture that fills a place of another shape, a little above the middle, where faces are. */
private fun middle(of: Bitmap, ratio: Float): Rect {
    val width = minOf(of.width, (of.height * ratio).toInt())
    val height = minOf(of.height, (of.width / ratio).toInt())
    val left = (of.width - width) / 2
    val top = (of.height - height) / 3
    return Rect(left, top, left + width, top + height)
}

/** Android before 12 has no blur: down to a few pixels and up again looks the same. */
fun blurred(poster: Bitmap): Bitmap = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(poster, 6, 9, true), 48, 72, true)
