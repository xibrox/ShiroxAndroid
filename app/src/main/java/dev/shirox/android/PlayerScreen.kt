package dev.shirox.android

import android.app.Activity
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.UnrecognizedInputFormatException
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import dev.shirox.core.LibraryException
import dev.shirox.core.StreamResult
import dev.shirox.core.WatchProgress
import dev.shirox.core.skipSegments
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** What module sites expect to see, the same as the Rust core's module requests. */
const val USER_AGENT =
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(stream: StreamResult, progress: WatchProgress, download: String?, onFinished: () -> Unit) {
    val context = LocalContext.current
    val finished by rememberUpdatedState(onFinished)
    var view by remember { mutableStateOf<PlayerView?>(null) }
    val data = remember { if (download != null) Downloads.cached(stream) else httpFor(stream) }
    val subtitles = remember { Subtitles(context) }
    val player = remember {
        ExoPlayer.Builder(context, subtitles.renderers)
            .setMediaSourceFactory(subtitles.sources(data))
            // Other apps' sound stops for the episode, a call pauses it, and so does unplugging the headphones.
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                subtitles.attach(this)
                trackSelectionParameters = trackSelectionParameters.buildUpon().apply {
                    Settings.quality.toIntOrNull()?.let { setMaxVideoSize(Int.MAX_VALUE, it) }
                    Settings.audioLanguage.ifEmpty { null }?.let { setPreferredAudioLanguage(it) }
                }.build()
                addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        view?.keepScreenOn = isPlaying
                    }

                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED && Settings.autoNextEpisode) finished()
                    }

                    // Some hosts serve HLS playlists under another name (".txt"); when the file isn't
                    // a format ExoPlayer knows, try it once as HLS. Runs before the controls hear of
                    // it, so a second try never flashes an error.
                    override fun onPlayerError(error: PlaybackException) {
                        val unrecognized = generateSequence(error as Throwable) { it.cause }.any { it is UnrecognizedInputFormatException }
                        val item = currentMediaItem ?: return
                        if (unrecognized && item.localConfiguration?.mimeType != MimeTypes.APPLICATION_M3U8) {
                            setMediaItem(item.buildUpon().setMimeType(MimeTypes.APPLICATION_M3U8).build(), currentPosition)
                            prepare()
                        }
                    }
                })
                playWhenReady = true
            }
    }
    LaunchedEffect(Unit) {
        val streamed = MediaItem.Builder()
            .setUri(stream.url)
            .apply { if (stream.url.contains("m3u8", ignoreCase = true) || stream.url.startsWith("data:application/vnd.apple.mpegurl", ignoreCase = true)) setMimeType(MimeTypes.APPLICATION_M3U8) }
        val item = (download?.let { Downloads.mediaItem(it) } ?: streamed).setSubtitleConfigurations(subtitleFiles(stream, data)).build()
        // Within the last 30 s counts as finished, so starting over beats resuming at the credits.
        val resumeAt = progress.watchedSeconds.takeIf { it > 5 && (progress.totalSeconds <= 0 || it < progress.totalSeconds - 30) }
        player.setMediaItem(item, ((resumeAt ?: 0.0) * 1000).toLong())
        player.prepare()
    }

    var tracked by remember { mutableStateOf(false) }
    fun save() {
        val total = player.duration
        if (total == C.TIME_UNSET || total <= 0 || player.currentPosition <= 0) return
        val fraction = Settings.watched / 100.0
        val watched = progress.copy(watchedSeconds = player.currentPosition / 1000.0, totalSeconds = total / 1000.0)
        try {
            Core.library.saveProgress(watched, fraction)
        } catch (e: LibraryException) {
            Log.w("Shirox", "Saving progress failed", e)
        }
        if (!tracked && player.currentPosition >= total * fraction) {
            tracked = true
            Account.track(watched)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(10_000)
            if (player.isPlaying) save()
        }
    }

    // Out of sight there is nothing to stop the sound with, and the app may be closed without a word.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        player.pause()
        save()
    }

    DisposableEffect(Unit) {
        // Full screen while playing; the bars come back when leaving the player.
        val window = (context as Activity).window
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            bars.show(WindowInsetsCompat.Type.systemBars())
            save()
            player.release()
            subtitles.release()
        }
    }

    val state = remember { PlayerState(context, player, subtitles, progress.showKey).also { player.addListener(it.listener) } }
    LaunchedEffect(Unit) {
        val show = progress.anilistId?.takeIf { !progress.isExtra } ?: return@LaunchedEffect
        state.segments = Core.cached("skips:$show:${progress.episodeNumber}") { skipSegments(show, progress.episodeNumber) }
    }
    val tv = isTv()
    var name by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        if (!tv || progress.isMovie || progress.isExtra) return@LaunchedEffect
        name = try {
            withContext(Dispatchers.IO) { episodesOf(progress.titleId, progress.anilistId) }
                .firstOrNull { it.season == (progress.season ?: 1) && it.number == progress.episodeNumber }?.name
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Shirox", "No name for the episode", e)
            null
        }
    }
    // Read here, so the subtitles change with the settings while the panel is open.
    val look = listOf(Settings.subtitleSize, Settings.subtitleColor, Settings.subtitleBack, Settings.subtitlePlace)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = {
                PlayerView(it).apply {
                    view = this
                    this.player = player
                    // Only the picture and the subtitles; the controls are the app's own.
                    useController = false
                    subtitleView?.let { text ->
                        subtitles.attach(text)
                        text.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
                            if (bottom - top != oldBottom - oldTop) text.dress(height)
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxSize().onSizeChanged { state.screen = it },
            update = {
                // shortcut: filling the screen also cuts styled subtitles at its edges; draw those over the whole screen if that is missed.
                it.resizeMode = if (state.fill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
                if (look.isNotEmpty()) it.subtitleView?.dress(it.height)
                // Up out of the way of the controls.
                val up = when {
                    !state.covered -> 0f
                    tv -> (state.reach - Settings.subtitlePlace.fraction * it.height).coerceAtLeast(0f)
                    else -> it.resources.displayMetrics.density * 110
                }
                it.subtitleView?.animate()?.translationY(-up)?.setDuration(200)
            },
        )
        // At the last episode there is nothing to go on to.
        val more = progress.totalEpisodes?.let { progress.episodeNumber < it } != false
        val episode = listOfNotNull(progress.label(), name).joinToString(" · ")
        PlayerControls(state, progress.mediaTitle, episode, progress.imageUrl, finished.takeIf { more })
    }
}
