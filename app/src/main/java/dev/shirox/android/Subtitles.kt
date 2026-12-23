package dev.shirox.android

import android.content.Context
import android.net.Uri
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.NoSampleRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import dev.shirox.core.StreamResult
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.AssHandlerConfig
import io.github.peerless2012.ass.media.kt.withAssMkvSupport
import io.github.peerless2012.ass.media.kt.withAssSupport
import io.github.peerless2012.ass.media.parser.AssSubtitleParserFactory
import io.github.peerless2012.ass.media.type.AssRenderType
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull

/** What Media3 counts a player's time from on its way to the renderers. */
private const val RENDERER_START_US = 1_000_000_000_000L

/**
 * How one player shows subtitles: plain text by Media3, in the viewer's own style, and styled scripts
 * (.ass, .ssa) by libass, which keeps their fonts, places and effects. Both can be moved in time.
 */
@OptIn(UnstableApi::class)
class Subtitles(private val context: Context) {
    // A 4K panel gets them at 1080p, which a TV's chip can keep up with. The cache is in megabytes.
    private val styled = AssHandler(AssRenderType.OVERLAY_OPEN_GL, AssHandlerConfig(cacheSize = 48, maxRenderPixels = 1920 * 1080))
    private val parsers = AssSubtitleParserFactory(styled)

    /** Later when above zero, earlier below. Read on the playback thread. */
    @Volatile var delayMs = 0L

    val renderers: RenderersFactory = object : DefaultRenderersFactory(context) {
        override fun buildTextRenderers(context: Context, output: TextOutput, outputLooper: Looper, extensionRendererMode: Int, out: ArrayList<Renderer>) {
            val text = ArrayList<Renderer>()
            super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, text)
            text.mapTo(out) {
                object : ForwardingRenderer(it) {
                    override fun render(positionUs: Long, elapsedRealtimeUs: Long) = super.render(positionUs - delayMs * 1000, elapsedRealtimeUs)
                }
            }
            // The library's own does the same without the delay.
            out += object : NoSampleRenderer() {
                override fun getName() = "StyledSubtitles"
                override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
                    styled.videoTime = positionUs - RENDERER_START_US - delayMs * 1000
                }
            }
        }
    }

    fun sources(data: DataSource.Factory) =
        DefaultMediaSourceFactory(data, DefaultExtractorsFactory().withAssMkvSupport(parsers, styled)).setSubtitleParserFactory(parsers)

    fun attach(player: ExoPlayer) = styled.init(player)

    fun attach(view: SubtitleView) = view.withAssSupport(styled)

    /** After the player, which draws with it until then. */
    fun release() = styled.release()
}

/** What kind of subtitles an address says it has, if it does. */
internal fun subtitleMime(url: String): String? = when (url.substringBefore('#').substringBefore('?').substringAfterLast('.').lowercase()) {
    "vtt", "webvtt" -> MimeTypes.TEXT_VTT
    "ass", "ssa" -> MimeTypes.TEXT_SSA
    "srt" -> MimeTypes.APPLICATION_SUBRIP
    else -> null
}

/** The same from how the file starts. */
internal fun subtitleMime(start: ByteArray): String {
    // Two bytes a letter leaves a zero after each; without them it reads like any other.
    val text = String(start, Charsets.UTF_8).replace("\u0000", "")
    return when {
        "[Script Info]" in text || "[V4+ Styles]" in text || "[V4 Styles]" in text -> MimeTypes.TEXT_SSA
        "WEBVTT" in text -> MimeTypes.TEXT_VTT
        else -> MimeTypes.APPLICATION_SUBRIP
    }
}

/** The files that come with [stream], the first one shown at the start. Those whose address doesn't say what they are get looked into. */
@OptIn(UnstableApi::class)
suspend fun subtitleFiles(stream: StreamResult, data: DataSource.Factory): List<MediaItem.SubtitleConfiguration> = coroutineScope {
    stream.subtitleUrls().mapIndexed { i, url ->
        async {
            val mime = subtitleMime(url) ?: withTimeoutOrNull(5000) {
                runInterruptible(Dispatchers.IO) {
                    try {
                        DataSourceInputStream(data.createDataSource(), DataSpec(Uri.parse(url))).use { file ->
                            val start = ByteArray(1024)
                            var read = 0
                            while (read < start.size) read += file.read(start, read, start.size - read).takeIf { it > 0 } ?: break
                            subtitleMime(start.copyOf(read))
                        }
                    } catch (e: IOException) {
                        Log.w("Shirox", "Subtitles didn't open", e)
                        null
                    }
                }
            } ?: MimeTypes.APPLICATION_SUBRIP
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(url))
                .setMimeType(mime)
                .setLabel(stream.subtitles.firstOrNull { it.url == url }?.title)
                .setSelectionFlags(if (i == 0) C.SELECTION_FLAG_DEFAULT else 0)
                // Styled scripts are found again by it, so not one a track in the video could have.
                .setId("${1000 + i}")
                .build()
        }
    }.awaitAll()
}

// How plain subtitles look. Styled scripts keep the look they were made with.

@Suppress("EnumEntryName")
enum class SubtitleSize(val label: Int, val fraction: Float) {
    small(R.string.subtitles_small, 0.042f), normal(R.string.subtitles_medium, 0.0533f), large(R.string.subtitles_large, 0.068f), huge(R.string.subtitles_huge, 0.085f)
}

@Suppress("EnumEntryName")
enum class SubtitleColor(val label: Int, val color: Int) {
    white(R.string.subtitles_white, 0xFFFFFFFF.toInt()), yellow(R.string.subtitles_yellow, 0xFFFFE94D.toInt()), blue(R.string.subtitles_blue, 0xFF7FDBFF.toInt()), green(R.string.subtitles_green, 0xFF8CFF8C.toInt())
}

@OptIn(UnstableApi::class)
@Suppress("EnumEntryName")
enum class SubtitleBack(val label: Int, val color: Int, val edge: Int) {
    outline(R.string.subtitles_outline, 0, CaptionStyleCompat.EDGE_TYPE_OUTLINE),
    shadow(R.string.subtitles_shadow, 0, CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW),
    box(R.string.subtitles_box, 0xB3000000.toInt(), CaptionStyleCompat.EDGE_TYPE_NONE),
}

@Suppress("EnumEntryName")
enum class SubtitlePlace(val label: Int, val fraction: Float) {
    low(R.string.subtitles_low, 0.03f), normal(R.string.subtitles_middle, 0.08f), high(R.string.subtitles_high, 0.18f)
}

/** Dresses plain subtitles as chosen, on a screen [height] high. A picture that fills it can be higher, its edges out of sight. */
@OptIn(UnstableApi::class)
fun SubtitleView.dress(height: Int) {
    val back = Settings.subtitleBack
    setStyle(CaptionStyleCompat(Settings.subtitleColor.color, back.color, 0, back.edge, 0xFF000000.toInt(), null))
    // Italics stay, but not a size of their own.
    setApplyEmbeddedFontSizes(false)
    val own = this.height.takeIf { it > 0 && height > 0 } ?: return
    val seen = minOf(own, height)
    setFixedTextSize(TypedValue.COMPLEX_UNIT_PX, Settings.subtitleSize.fraction * seen)
    setBottomPaddingFraction((Settings.subtitlePlace.fraction * seen + (own - seen) / 2f) / own)
}
