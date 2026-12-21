package dev.shirox.android

import android.app.Activity
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import androidx.media3.exoplayer.source.UnrecognizedInputFormatException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import dev.shirox.core.LibraryException
import dev.shirox.core.StreamResult
import dev.shirox.core.WatchProgress
import android.util.Log
import android.view.FocusFinder
import android.view.KeyEvent
import android.view.View
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay

/** What module sites expect to see, the same as the Rust core's module requests. */
const val USER_AGENT =
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

/** How much of an episode counts as watching it, here and on AniList. */
private const val WATCHED_FRACTION = 0.9

private fun subtitleMime(url: String): String = when {
    url.contains(".vtt", ignoreCase = true) -> MimeTypes.TEXT_VTT
    url.contains(".ass", ignoreCase = true) || url.contains(".ssa", ignoreCase = true) -> MimeTypes.TEXT_SSA
    else -> MimeTypes.APPLICATION_SUBRIP
}

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(stream: StreamResult, progress: WatchProgress, download: String?, onFinished: () -> Unit) {
    val context = LocalContext.current
    val finished by rememberUpdatedState(onFinished)
    val focus = remember { FocusRequester() }
    var view by remember { mutableStateOf<PlayerView?>(null) }
    val player = remember {
        val subtitles = stream.subtitleUrls().mapIndexed { i, url ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(url))
                .setMimeType(subtitleMime(url))
                .setLabel(stream.subtitles.firstOrNull { it.url == url }?.title)
                .setSelectionFlags(if (i == 0) C.SELECTION_FLAG_DEFAULT else 0)
                .build()
        }
        val streamed = MediaItem.Builder()
            .setUri(stream.url)
            .apply { if (stream.url.contains("m3u8", ignoreCase = true)) setMimeType(MimeTypes.APPLICATION_M3U8) }
        val item = (download?.let { Downloads.mediaItem(it) } ?: streamed)
            .setSubtitleConfigurations(subtitles)
            .build()
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(if (download != null) Downloads.cached(stream) else httpFor(stream)))
            // Other apps' sound stops for the episode, a call pauses it, and so does unplugging the headphones.
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                // Within the last 30 s counts as finished, so starting over beats resuming at the credits.
                val resumeAt = progress.watchedSeconds.takeIf { it > 5 && (progress.totalSeconds <= 0 || it < progress.totalSeconds - 30) }
                setMediaItem(item, ((resumeAt ?: 0.0) * 1000).toLong())
                // Some hosts serve HLS playlists under another name (".txt"); when the file isn't
                // a format ExoPlayer knows, try it once as HLS.
                addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        view?.keepScreenOn = isPlaying
                    }

                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED && Settings.autoNextEpisode) finished()
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        val unrecognized = generateSequence(error as Throwable) { it.cause }.any { it is UnrecognizedInputFormatException }
                        if (unrecognized && currentMediaItem?.localConfiguration?.mimeType != MimeTypes.APPLICATION_M3U8) {
                            setMediaItem(item.buildUpon().setMimeType(MimeTypes.APPLICATION_M3U8).build(), currentPosition)
                            prepare()
                        }
                    }
                })
                prepare()
                playWhenReady = true
            }
    }

    var tracked by remember { mutableStateOf(false) }
    fun save() {
        val total = player.duration
        if (total == C.TIME_UNSET || total <= 0 || player.currentPosition <= 0) return
        val watched = progress.copy(watchedSeconds = player.currentPosition / 1000.0, totalSeconds = total / 1000.0)
        try {
            Core.library.saveProgress(watched, WATCHED_FRACTION)
        } catch (e: LibraryException) {
            Log.w("Shirox", "Saving progress failed", e)
        }
        if (!tracked && player.currentPosition >= total * WATCHED_FRACTION) {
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
        }
    }

    AndroidView(
        factory = {
            PlayerView(it).apply {
                view = this
                this.player = player
                setShowSubtitleButton(true)
                isFocusable = true
                // Hiding the controls drops the focused button, and focus would fall back to the
                // Compose root where remote keys reach nothing; keep it on the player.
                setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visibility ->
                    if (visibility != android.view.View.VISIBLE) requestFocus()
                })
            }
        },
        modifier = Modifier.fillMaxSize().background(Color.Black).focusRequester(focus)
            // Compose moves focus on arrow keys before the view sees them, so the time bar never
            // scrubbed and Pause never reached +15 s. Hand every key to the player, and only when
            // it leaves an arrow unused, move focus among its own controls.
            .onPreviewKeyEvent { key ->
                val player = view ?: return@onPreviewKeyEvent false
                val event = key.nativeKeyEvent
                if (event.keyCode == KeyEvent.KEYCODE_BACK) return@onPreviewKeyEvent false
                if (player.dispatchKeyEvent(event)) return@onPreviewKeyEvent true
                val direction = when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
                    KeyEvent.KEYCODE_DPAD_RIGHT -> View.FOCUS_RIGHT
                    KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
                    KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN
                    else -> return@onPreviewKeyEvent false
                }
                if (event.action == KeyEvent.ACTION_DOWN) {
                    FocusFinder.getInstance().findNextFocus(player, player.findFocus(), direction)?.requestFocus(direction)
                }
                true
            },
    )
    // A TV remote's keys reach the player only once Compose moves focus into its view.
    LaunchedEffect(Unit) { focus.requestFocus() }
}
