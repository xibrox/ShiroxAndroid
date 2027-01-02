package dev.shirox.android

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.DefaultTrackNameProvider
import dev.shirox.core.SkipKind
import dev.shirox.core.SkipSegment
import kotlin.math.abs
import kotlinx.coroutines.delay

/** An opening's length, for shows whose own times aren't known. */
private const val OPENING = 85
/** How long the skip button stays on a bare picture, where OK works it instead of pausing. */
private const val OFFER = 10_000L
private const val HELD_SPEED = 2f
private const val DELAY_STEP = 250L
private val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

/** What the controls show of [player], and where scrubbing is heading. */
@OptIn(UnstableApi::class)
class PlayerState(context: Context, val player: ExoPlayer, private val subtitles: Subtitles, private val show: String) {
    var playing by mutableStateOf(player.playWhenReady)
    var waiting by mutableStateOf(true)
    var ended by mutableStateOf(false)
    var error by mutableStateOf<PlaybackException?>(null)
    var tracks by mutableStateOf(Tracks.EMPTY)
    /** There is a picture, but none this device can decode: ExoPlayer runs on without one, and without an error. */
    val pictureless get() = tracks.containsType(C.TRACK_TYPE_VIDEO) && !tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
    var speed by mutableFloatStateOf(1f)
    var position by mutableLongStateOf(player.currentPosition)
    var buffered by mutableLongStateOf(0)
    var duration by mutableLongStateOf(0)
    /** Set while scrubbing: the picture follows once it stops, not for every press on the way. */
    var target by mutableStateOf<Long?>(null)
    var segments by mutableStateOf(emptyList<SkipSegment>())
    /** Skipped by itself already: going back into one means wanting to see it. */
    val skipped = mutableSetOf<SkipKind>()
    var screen by mutableStateOf(IntSize.Zero)
    var picture by mutableFloatStateOf(0f)
    /** The picture covers the screen, its edges cut off. */
    var fill by mutableStateOf(false)
    /** The controls are over the picture's lower edge. */
    var covered by mutableStateOf(false)
    /** How far up they reach, in pixels. */
    var reach by mutableIntStateOf(0)
    /** Playing faster for as long as a key or finger is held. */
    var boosted by mutableStateOf(false)
        private set
    private var before = 1f
    private var remembered = false
    private val names = DefaultTrackNameProvider(context.resources)
    private var shift by mutableLongStateOf(0)

    val listener = object : Player.Listener {
        override fun onVideoSizeChanged(size: VideoSize) {
            picture = if (size.height > 0) size.width * size.pixelWidthHeightRatio / size.height else 0f
        }

        override fun onTracksChanged(tracks: Tracks) {
            if (remembered || tracks.isEmpty) return
            remembered = true
            val choice = TrackMemory.of(show)
            named(tracks, C.TRACK_TYPE_AUDIO).firstOrNull { it.name == choice.audio }?.let { select(it) }
            if (choice.subtitle == TrackChoice.OFF) hideSubtitles()
            else named(tracks, C.TRACK_TYPE_TEXT).firstOrNull { it.name == choice.subtitle }?.let { select(it) }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
            waiting = player.playbackState == Player.STATE_BUFFERING
            ended = player.playbackState == Player.STATE_ENDED
            error = player.playerError
            tracks = player.currentTracks
            speed = player.playbackParameters.speed
            tick()
        }
    }

    fun tick() {
        position = player.currentPosition
        buffered = player.bufferedPosition
        duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0
    }

    /** A track as it is listed. */
    class Named(val group: Tracks.Group, val index: Int, val name: String) {
        val chosen get() = group.isTrackSelected(index)
    }

    fun named(tracks: Tracks, type: Int): List<Named> = tracks.groups.filter { it.type == type }.flatMap { group ->
        (0 until group.length).filter { group.isTrackSupported(it) }.map { Triple(group, it, group.getTrackFormat(it)) }
    }
        // ExoPlayer always offers closed captions in HLS, whether there are any or not.
        .filterNot { (_, _, format) -> format.sampleMimeType == MimeTypes.APPLICATION_CEA608 && format.language == null && format.label == null }
        // The same sound at several bitrates is one choice, the one playing first.
        .sortedByDescending { (group, i) -> group.isTrackSelected(i) }.distinctBy { (_, _, format) -> Triple(format.language, format.label, format.channelCount) }
        .map { (group, i, format) ->
            // Their own titles tell tracks of one language apart ("Signs", "Commentary").
            val name = names.getTrackName(format)
            Named(group, i, listOfNotNull(format.label, name).distinct().joinToString(" · "))
        }

    private fun select(track: Named) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(track.group.type, false).setOverrideForType(TrackSelectionOverride(track.group.mediaTrackGroup, track.index)).build()
    }

    private fun hideSubtitles() {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
    }

    /** Picked by hand, so the show's next episode starts with it too. */
    fun pick(track: Named) {
        select(track)
        TrackMemory.change(show) { if (track.group.type == C.TRACK_TYPE_AUDIO) it.copy(audio = track.name) else it.copy(subtitle = track.name) }
    }

    fun pickNoSubtitles() {
        hideSubtitles()
        TrackMemory.change(show) { it.copy(subtitle = TrackChoice.OFF) }
    }

    /** Subtitles come this much later, or earlier when below zero. */
    var delay: Long
        get() = shift
        set(value) {
            shift = value
            subtitles.delayMs = value
            TrackMemory.change(show) { it.copy(delayMs = value) }
        }

    init {
        shift = TrackMemory.of(show).delayMs
        subtitles.delayMs = shift
    }

    fun boost(on: Boolean) {
        if (on == boosted) return
        if (on) before = player.playbackParameters.speed
        boosted = on
        player.setPlaybackSpeed(if (on) HELD_SPEED else before)
    }

    fun skipPast(segment: SkipSegment) = land(segment.endMs?.coerceAtMost(duration) ?: duration)

    fun toggle() {
        when {
            ended -> player.seekTo(0)
            player.playWhenReady -> player.pause()
            else -> player.play()
        }
    }

    fun skip(by: Long) {
        if (duration > 0) target = ((target ?: position) + by).coerceIn(0, duration)
    }

    fun land(at: Long) {
        player.seekTo(at)
        position = at
        target = null
    }
}

/** The part of the episode that can be skipped at [position]; none for the last second of one, or when its times can't be this video's. */
internal fun segmentAt(segments: List<SkipSegment>, position: Long, duration: Long): SkipSegment? = segments.firstOrNull {
    val end = it.endMs ?: duration
    position in it.startMs until end - 1000 && it.startMs < duration && end - it.startMs < duration / 2
}

private fun SkipKind.offer() = when (this) {
    SkipKind.INTRO -> R.string.player_skip_intro
    SkipKind.RECAP -> R.string.player_skip_recap
    SkipKind.CREDITS -> R.string.player_skip_credits
    SkipKind.PREVIEW -> R.string.player_skip_preview
}

private fun SkipKind.done() = when (this) {
    SkipKind.INTRO -> R.string.player_skipped_intro
    SkipKind.RECAP -> R.string.player_skipped_recap
    SkipKind.CREDITS -> R.string.player_skipped_credits
    SkipKind.PREVIEW -> R.string.player_skipped_preview
}

private enum class Panel(val label: Int) {
    SUBTITLES(R.string.player_subtitles), STYLE(R.string.player_style), AUDIO(R.string.player_audio), QUALITY(R.string.player_quality), SPEED(R.string.player_speed), PICTURE(R.string.player_picture)
}

private class Choice(val label: String, val chosen: Boolean, val choose: () -> Unit)

/** Everything over the picture. A remote works it with its arrows, OK and Back; a finger by tapping and dragging. */
@Composable
fun PlayerControls(state: PlayerState, title: String, episode: String, poster: String?, next: (() -> Unit)?) {
    val tv = isTv()
    val tint = artworkTint(poster)
    val upright = LocalConfiguration.current.run { screenHeightDp > screenWidthDp }
    val context = LocalContext.current
    var shown by remember { mutableStateOf(true) }
    // The time bar alone, for skipping without opening the rest.
    var peek by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var dragging by remember { mutableStateOf(false) }
    // Goes up with every press, which starts the wait before hiding again.
    var touched by remember { mutableIntStateOf(0) }
    val screen = remember { FocusRequester() }
    val main = remember { FocusRequester() }
    val time = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        while (true) {
            state.tick()
            delay(500)
        }
    }
    LaunchedEffect(shown, touched, state.playing, state.waiting, panel, dragging) {
        if (!shown || !state.playing || state.waiting || panel != null || dragging || screenReader(context)) return@LaunchedEffect
        delay(5000)
        shown = false
    }
    LaunchedEffect(state.target, dragging) {
        val target = state.target ?: return@LaunchedEffect
        peek = true
        if (dragging) return@LaunchedEffect
        delay(450)
        state.land(target)
    }
    LaunchedEffect(peek, state.target) {
        if (!peek || state.target != null) return@LaunchedEffect
        delay(1500)
        peek = false
    }
    // What can be skipped here, and what was just skipped by itself.
    val segment = if (state.target == null) segmentAt(state.segments, state.position, state.duration) else null
    var skipped by remember { mutableStateOf<SkipKind?>(null) }
    var offered by remember { mutableStateOf(false) }
    LaunchedEffect(segment) {
        offered = segment != null
        if (segment == null) return@LaunchedEffect
        if (Settings.autoSkip && state.skipped.add(segment.kind)) {
            state.skipPast(segment)
            skipped = segment.kind
            return@LaunchedEffect
        }
        delay(OFFER)
        offered = false
    }
    LaunchedEffect(skipped) {
        delay(3000)
        skipped = null
    }
    LaunchedEffect(state.ended, state.error) { if (state.ended || state.error != null) shown = true }
    LaunchedEffect(shown, state.error != null) {
        state.covered = shown
        if (!tv) return@LaunchedEffect
        withFrameNanos {}
        // The error's own button takes it.
        if (state.error == null) runCatching { (if (shown) main else screen).requestFocus() }
    }
    // Paused too, to look at the picture. At the end there is nothing behind them.
    BackHandler(enabled = tv && shown && !state.ended && state.error == null) { shown = false }

    fun press() {
        state.toggle()
        touched++
    }

    /** [held] is how many times a held key has repeated: the longer, the bigger the steps. */
    fun skip(forward: Boolean, held: Int = 0) {
        val step = Settings.skipLength * 1000L * when {
            held < 8 -> 1
            held < 24 -> 3
            else -> 6
        }
        state.skip(if (forward) step else -step)
        touched++
    }

    fun key(event: KeyEvent): Boolean {
        val native = event.nativeKeyEvent
        val down = event.type == KeyEventType.KeyDown
        if (down) touched++
        when (event.key) {
            Key.MediaPlayPause, Key.Spacebar -> if (down && native.repeatCount == 0) state.toggle()
            Key.MediaPlay -> if (down) state.player.play()
            Key.MediaPause, Key.MediaStop -> if (down) state.player.pause()
            Key.MediaFastForward, Key.MediaSkipForward -> if (down) skip(true, native.repeatCount)
            Key.MediaRewind, Key.MediaSkipBackward -> if (down) skip(false, native.repeatCount)
            Key.MediaNext -> if (down) next?.invoke()
            else -> {
                if (shown || state.error != null) return false
                when (event.key) {
                    Key.DirectionRight -> if (down) skip(true, native.repeatCount)
                    Key.DirectionLeft -> if (down) skip(false, native.repeatCount)
                    // Not for a key still held from hiding them.
                    Key.DirectionUp, Key.DirectionDown -> if (down && native.repeatCount == 0) shown = true
                    // Acts as the key comes up, or the button that appears would be pressed by it too.
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> when {
                        down -> if (native.repeatCount > 0 && state.playing) state.boost(true)
                        state.boosted -> state.boost(false)
                        segment != null && offered -> state.skipPast(segment)
                        else -> {
                            state.toggle()
                            shown = true
                        }
                    }
                    else -> return false
                }
            }
        }
        return true
    }

    // Back leaves a control for what is around it first, so that can't have the focus as well.
    // Not ::key, which counts as unchanged and would go on with what it first saw.
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { key(it) }.focusRequester(screen).focusable(!shown)) {
        // How a double tap skipped, for a moment.
        var flash by remember { mutableStateOf<Boolean?>(null) }
        LaunchedEffect(flash, state.target) {
            delay(700)
            flash = null
        }
        if (!tv) {
            Box(Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        when {
                            it.x < size.width / 3f -> { flash = false; skip(false) }
                            it.x > size.width * 2 / 3f -> { flash = true; skip(true) }
                            else -> state.toggle()
                        }
                    },
                    onLongPress = { if (state.playing) state.boost(true) },
                    onPress = {
                        tryAwaitRelease()
                        state.boost(false)
                    },
                    onTap = { shown = !shown },
                )
            })
            // Its own, so it doesn't wait for a second tap as the rest of the picture does.
            Box(Modifier.align(Alignment.Center).size(88.dp).pointerInput(Unit) {
                detectTapGestures(
                    onLongPress = { if (state.playing) state.boost(true) },
                    onPress = {
                        tryAwaitRelease()
                        state.boost(false)
                    },
                    onTap = {
                        press()
                        shown = true
                    },
                )
            })
        }
        AnimatedVisibility(shown, enter = fadeIn(tween(180)), exit = fadeOut(tween(260))) {
            // Everything is at the bottom, and the picture is left alone above it.
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = if (tv) 0f else 0.5f), 0.2f to Color.Transparent, 0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.9f))))
        }
        val margins = if (tv) Modifier.padding(horizontal = 48.dp, vertical = 32.dp) else Modifier.safeDrawingPadding().padding(horizontal = 20.dp, vertical = 12.dp)
        if (!tv) AnimatedVisibility(shown, margins, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) { BackButton() }
        val failed = state.error != null
        if (failed) {
            Column(Modifier.align(Alignment.Center).padding(32.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                Text(stringResource(R.string.player_failed), color = Color.White, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Button({
                    state.player.prepare()
                    state.player.play()
                }, Modifier.startsFocused(tv)) { Text(stringResource(R.string.common_retry)) }
            }
        } else if (state.waiting) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(56.dp), Color.White, strokeWidth = 3.dp)
        } else if (state.pictureless) {
            Text(stringResource(R.string.player_no_picture), Modifier.align(Alignment.Center).padding(32.dp), Color.White, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        }
        if (!tv && !failed) {
            flash?.let { forward ->
                Icon(
                    painterResource(if (forward) R.drawable.ic_forward else R.drawable.ic_rewind), null,
                    Modifier.align(if (forward) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 72.dp).size(44.dp), Color.White,
                )
            }
        }
        val news = skipped?.let { stringResource(it.done()) } ?: if (state.boosted) stringResource(R.string.player_times, HELD_SPEED.toString().removeSuffix(".0")) else null
        AnimatedContent(news, Modifier.align(Alignment.TopCenter).then(margins), { fadeIn(tween(160)) togetherWith fadeOut(tween(260)) }, label = "news") { text ->
            if (text != null) Text(text, Modifier.background(Color.Black.copy(alpha = 0.85f), CircleShape).padding(horizontal = 18.dp, vertical = 8.dp), Color.White, style = MaterialTheme.typography.titleMedium)
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(margins), Arrangement.spacedBy(if (tv) 14.dp else 6.dp)) {
            var held by remember { mutableStateOf(false) }
            AnimatedVisibility(segment != null && !failed && (shown || offered), Modifier.align(Alignment.End), enter = fadeIn(tween(200)) + scaleIn(initialScale = 0.9f), exit = fadeOut(tween(200))) {
                // Goes on showing what it was for while it fades.
                val last = remember { mutableStateOf(segment) }
                if (segment != null) last.value = segment
                last.value?.let { skip ->
                    DisposableEffect(Unit) {
                        // Gone under the remote's focus, it hands it on.
                        onDispose { if (held && shown) runCatching { main.requestFocus() } }
                    }
                    TvSurface({ state.skipPast(skip); touched++ }, Modifier.onFocusChanged { held = it.hasFocus }, tint.accent, CircleShape, ink = tint.ink) {
                        Row(Modifier.padding(horizontal = 20.dp, vertical = 11.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                            Icon(painterResource(R.drawable.ic_next), null, Modifier.size(18.dp))
                            Text(stringResource(skip.kind.offer()), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            val density = LocalDensity.current
            val bar = with(density) { if (tv) 32.dp.roundToPx() else WindowInsets.safeDrawing.getBottom(density) + 12.dp.roundToPx() }
            Column(Modifier.onSizeChanged { state.reach = it.height + bar }, Arrangement.spacedBy(if (upright) 14.dp else 2.dp)) {
                AnimatedVisibility(shown && !failed, enter = fadeIn(tween(200)) + slideInVertically(tween(240)) { it / 3 }, exit = fadeOut(tween(200)) + slideOutVertically(tween(240)) { it / 3 }) {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.Bottom) {
                        PlayerTitle(title, episode, tint, Modifier.weight(1f).padding(bottom = 6.dp), if (upright) 2 else 1)
                        if (!upright) Transport(state, tint, main, time, 60.dp, ::press, ::skip, hide = { shown = false }.takeIf { tv && segment == null && !state.ended })
                    }
                }
                AnimatedVisibility((shown || peek) && !failed, enter = fadeIn(tween(160)), exit = fadeOut(tween(260))) {
                    SeekBar(state, enabled = shown, upright, tint.accent, if (tv) Modifier.focusRequester(time).focusProperties { up = main } else Modifier, onKey = ::skip) {
                        dragging = it
                        touched++
                    }
                }
                AnimatedVisibility(shown && !failed, enter = fadeIn(tween(200)) + slideInVertically(tween(240)) { it / 2 }, exit = fadeOut(tween(200)) + slideOutVertically(tween(240)) { it / 2 }) {
                    // A movie, the one without an episode, has no opening.
                    val opening = state.segments.isEmpty() && episode.isNotEmpty()
                    if (!upright) return@AnimatedVisibility PlayerWords(state, opening, time, next) { panel = it }
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        // The play button is in the middle whatever is beside it.
                        Box(Modifier.fillMaxWidth(), Alignment.Center) {
                            if (opening) Box(Modifier.align(Alignment.CenterStart).offset(x = -wordInset)) { PlayerWord({ state.skip(OPENING * 1000L) }) { Text(stringResource(R.string.player_skip_opening, OPENING)) } }
                            Transport(state, tint, main, time, 74.dp, ::press, ::skip)
                            if (next != null) Box(Modifier.align(Alignment.CenterEnd).offset(x = wordInset)) { PlayerWord(next) { Icon(painterResource(R.drawable.ic_next), stringResource(R.string.player_next), Modifier.size(26.dp)) } }
                        }
                        PlayerWords(state, false, time, null) { panel = it }
                    }
                }
            }
        }
    }

    panel?.let { open ->
        SidePanel(stringResource(open.label), { panel = null }) {
            if (open == Panel.STYLE) return@SidePanel Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = if (tv) 16.dp else 0.dp), Arrangement.spacedBy(12.dp)) {
                SubtitleTiming(state)
                SubtitleLook()
            }
            val all = choices(open, state)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(all) { i, choice ->
                    Tile(choice.label, {
                        choice.choose()
                        panel = null
                    }, Modifier.startsFocused(if (all.any { it.chosen }) choice.chosen else i == 0), trailing = { if (choice.chosen) Icon(Icons.Filled.Check, stringResource(R.string.player_chosen), Modifier.size(20.dp)) })
                }
            }
        }
    }
}

/** What is playing, as in the Apple app's full-screen player. */
@Composable
private fun PlayerTitle(title: String, episode: String, tint: ArtworkTint, modifier: Modifier, lines: Int) = Column(modifier) {
    if (episode.isNotEmpty()) Text(episode, color = tint.accent, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(title, color = Color.White, fontSize = 36.sp, lineHeight = 42.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp, maxLines = lines, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Transport(state: PlayerState, tint: ArtworkTint, main: FocusRequester, time: FocusRequester, size: Dp, toggle: () -> Unit, skip: (Boolean) -> Unit, hide: (() -> Unit)? = null) =
    // Without being told, the remote passes the time line: its middle is too far off to the side.
    // Above these there is only the picture: up puts the controls away.
    Row(
        Modifier.focusProperties { down = time }.onPreviewKeyEvent {
            (hide != null && it.key == Key.DirectionUp).also { up -> if (up && it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0) hide?.invoke() }
        },
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        SkipKey(false) { skip(false) }
        TintButton(toggle, Modifier.focusRequester(main).press(), tint, size) { PlayIcon(state.playing, Modifier.size(size * 0.53f)) }
        SkipKey(true) { skip(true) }
    }

/** A round arrow with the seconds in it. */
@Composable
private fun SkipKey(forward: Boolean, click: () -> Unit) {
    val seconds = Settings.skipLength
    val label = pluralStringResource(if (forward) R.plurals.player_forward else R.plurals.player_back, seconds, seconds)
    TvSurface(click, Modifier.semantics(mergeDescendants = true) { contentDescription = label }, Color.Transparent, CircleShape) {
        Box(Modifier.size(54.dp), Alignment.Center) {
            Icon(painterResource(R.drawable.ic_replay), null, Modifier.size(42.dp).graphicsLayer { scaleX = if (forward) -1f else 1f })
            Text("$seconds", Modifier.padding(top = 3.dp).clearAndSetSemantics {}, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** The settings as words, and on the right what comes next. */
@Composable
private fun PlayerWords(state: PlayerState, opening: Boolean, time: FocusRequester, next: (() -> Unit)?, open: (Panel) -> Unit) = Row(Modifier.fillMaxWidth().focusProperties { up = time }, verticalAlignment = Alignment.CenterVertically) {
    // The words at either end line up with the rest, not their buttons' edges.
    Row(Modifier.weight(1f).offset(x = -wordInset - 4.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
        for (each in Panel.entries) {
            if (!offers(each, state)) continue
            val choices = choices(each, state)
            when (each) {
                // Two choices: the word is the other one.
                Panel.PICTURE -> choices.first { !it.chosen }.let { PlayerWord(it.choose) { Text(it.label) } }
                Panel.QUALITY -> PlayerWord({ open(each) }) { Text(choices.drop(1).firstOrNull { it.chosen }?.label ?: stringResource(each.label)) }
                Panel.SPEED -> PlayerWord({ open(each) }) { Text(stringResource(R.string.player_times, state.speed.toString().removeSuffix(".0"))) }
                else -> PlayerWord({ open(each) }) { Text(stringResource(each.label)) }
            }
        }
    }
    Row(Modifier.offset(x = wordInset)) {
        if (opening) PlayerWord({ state.skip(OPENING * 1000L) }) { Text(stringResource(R.string.player_skip_opening, OPENING)) }
        if (next != null) {
            PlayerWord(next) {
                Text(stringResource(R.string.player_next))
                Icon(painterResource(R.drawable.ic_next), null, Modifier.size(20.dp))
            }
        }
    }
}

private val wordInset = 14.dp

@Composable
private fun PlayerWord(click: () -> Unit, content: @Composable RowScope.() -> Unit) = TvSurface(click, Modifier.semantics { role = Role.Button }, Color.Transparent, CircleShape) {
    ProvideTextStyle(MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)) {
        Row(Modifier.height(42.dp).padding(horizontal = wordInset), Arrangement.spacedBy(7.dp), Alignment.CenterVertically, content)
    }
}

@Composable
private fun PlayIcon(playing: Boolean, modifier: Modifier) = Crossfade(playing, animationSpec = tween(150), label = "play") {
    if (it) Icon(painterResource(R.drawable.ic_pause), stringResource(R.string.player_pause), modifier)
    else Icon(Icons.Filled.PlayArrow, stringResource(R.string.player_play), modifier)
}

/** Moves subtitles that come too early or too late. */
@Composable
private fun SubtitleTiming(state: PlayerState) {
    Label(R.string.subtitles_timing)
    val seconds = "%.2f".format(java.util.Locale.getDefault(), abs(state.delay) / 1000f)
    Text(
        when {
            state.delay > 0 -> stringResource(R.string.subtitles_later, seconds)
            state.delay < 0 -> stringResource(R.string.subtitles_earlier, seconds)
            else -> stringResource(R.string.subtitles_in_time)
        },
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ state.delay -= DELAY_STEP }, Modifier.startsFocused(isTv())) { Text(stringResource(R.string.subtitles_make_earlier)) }
        OutlinedButton({ state.delay += DELAY_STEP }) { Text(stringResource(R.string.subtitles_make_later)) }
    }
}

/** Whether [panel] has anything to choose. */
@Composable
private fun offers(panel: Panel, state: PlayerState) = if (panel == Panel.STYLE) choices(Panel.SUBTITLES, state).isNotEmpty() else choices(panel, state).size > 1

@OptIn(UnstableApi::class)
@Composable
private fun choices(panel: Panel, state: PlayerState): List<Choice> {
    val player = state.player
    fun of(type: Int) = state.named(state.tracks, type).map { Choice(it.name, it.chosen) { state.pick(it) } }
    return when (panel) {
        Panel.SPEED -> speeds.map { speed -> Choice(if (speed == 1f) stringResource(R.string.player_normal) else stringResource(R.string.player_times, speed.toString().removeSuffix(".0")), speed == state.speed) { player.setPlaybackSpeed(speed) } }
        Panel.AUDIO -> of(C.TRACK_TYPE_AUDIO)
        Panel.SUBTITLES -> of(C.TRACK_TYPE_TEXT).let { found ->
            if (found.isEmpty()) found else listOf(Choice(stringResource(R.string.player_off), found.none { it.chosen }, state::pickNoSubtitles)) + found
        }
        // Only where it makes a difference.
        Panel.PICTURE -> {
            val screen = if (state.screen.height > 0) state.screen.width.toFloat() / state.screen.height else 0f
            if (state.picture == 0f || screen == 0f || abs(state.picture / screen - 1) < 0.03f) emptyList()
            else listOf(false, true).map { fill -> Choice(stringResource(if (fill) R.string.player_fill else R.string.player_fit), state.fill == fill) { state.fill = fill } }
        }
        Panel.STYLE -> emptyList()
        Panel.QUALITY -> {
            val fixed = player.trackSelectionParameters.overrides.keys.any { it.type == C.TRACK_TYPE_VIDEO }
            // Of several with the same height, the best one.
            val heights = state.tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.flatMap { group ->
                (0 until group.length).filter { group.isTrackSupported(it) }.map { Triple(group, it, group.getTrackFormat(it)) }
            }.filter { it.third.height > 0 }.sortedWith(compareByDescending<Triple<Tracks.Group, Int, androidx.media3.common.Format>> { it.third.height }.thenByDescending { it.third.bitrate }).distinctBy { it.third.height }
            if (heights.size < 2) return emptyList()
            listOf(Choice(stringResource(R.string.player_automatic), !fixed) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
            }) + heights.map { (group, i, format) ->
                Choice(stringResource(R.string.player_height, format.height), fixed && group.isTrackSelected(i)) {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i)).build()
                }
            }
        }
    }
}

/** Where the episode is. Left and right move it on a TV, a finger drags it, and the picture follows once it stops. */
@Composable
private fun SeekBar(state: PlayerState, enabled: Boolean, upright: Boolean, accent: Color, focus: Modifier, onKey: (forward: Boolean, held: Int) -> Unit, drag: (Boolean) -> Unit) {
    val tv = isTv()
    var focused by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf(false) }
    val active = focused || held || state.target != null
    val thickness by animateDpAsState(if (tv) (if (active) 9.dp else 6.dp) else if (active) 7.dp else 4.dp, tween(140), label = "bar")
    val knob by animateDpAsState(if (active || !tv) 8.dp else 0.dp, tween(140), label = "knob")
    val label = stringResource(R.string.player_position)
    val at = state.target ?: state.position
    val style = (if (tv) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelLarge).copy(fontFeatureSettings = "tnum")
    // The line in pieces, parted where an opening or the credits begin and end.
    val pieces = remember(state.segments, state.duration) { pieces(state.segments, state.duration) }
    val line = @Composable { modifier: Modifier ->
        Canvas(
            modifier.then(focus).height(28.dp)
                .semantics {
                    contentDescription = label
                    progressBarRangeInfo = ProgressBarRangeInfo(at.toFloat(), 0f..state.duration.toFloat().coerceAtLeast(1f))
                    setProgress { state.land(it.toLong()); true }
                }
                .onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent {
                    val down = it.type == KeyEventType.KeyDown
                    when (it.key) {
                        Key.DirectionRight -> if (down) onKey(true, it.nativeKeyEvent.repeatCount)
                        Key.DirectionLeft -> if (down) onKey(false, it.nativeKeyEvent.repeatCount)
                        Key.DirectionCenter, Key.Enter -> if (down && it.nativeKeyEvent.repeatCount == 0) {
                            state.target?.let(state::land) ?: state.toggle()
                        }
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                }
                .focusable(enabled && tv)
                .pointerInput(Unit) { detectTapGestures { if (state.duration > 0) state.land((it.x / size.width * state.duration).toLong()) } }
                .pointerInput(Unit) {
                    fun move(x: Float) {
                        if (state.duration > 0) state.target = (x / size.width * state.duration).toLong().coerceIn(0, state.duration)
                    }
                    fun done() {
                        held = false
                        drag(false)
                    }
                    detectDragGestures({ held = true; drag(true); move(it.x) }, ::done, ::done) { change, _ -> move(change.position.x) }
                },
        ) {
            val height = thickness.toPx()
            val top = (size.height - height) / 2
            // Nothing is filled until the length is known.
            val total = if (state.duration > 0) state.duration.toFloat() else Float.POSITIVE_INFINITY
            val gap = 2.dp.toPx()
            val room = size.width - gap * (pieces.size - 2)
            fun line(until: Float, color: Color) = pieces.zipWithNext().forEachIndexed { i, (from, to) ->
                val end = until.coerceIn(from, to)
                if (end > from) drawRoundRect(color, Offset(from * room + i * gap, top), Size((end - from) * room, height), CornerRadius(height / 2))
            }
            line(1f, Color.White.copy(alpha = 0.25f))
            line(state.buffered / total, Color.White.copy(alpha = 0.3f))
            line(at / total, accent)
            if (knob > 0.dp) drawCircle(Color.White, knob.toPx(), Offset(size.width * (at / total).coerceIn(0f, 1f), size.height / 2))
        }
    }
    if (upright) {
        Column {
            line(Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text(clock(at), color = Color.White, style = style)
                Text(clock(state.duration), color = Color.White.copy(alpha = 0.7f), style = style)
            }
        }
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(clock(at), color = Color.White, style = style)
        line(Modifier.weight(1f))
        Text(clock(state.duration), color = Color.White.copy(alpha = 0.7f), style = style)
    }
}

/** Where the time line is parted, from 0 to 1, both included. */
internal fun pieces(segments: List<SkipSegment>, duration: Long): List<Float> =
    if (duration <= 0) listOf(0f, 1f)
    else (listOf(0f, 1f) + segments.flatMap { listOfNotNull(it.startMs, it.endMs) }.filter { it in 1 until duration }.map { it.toFloat() / duration }).distinct().sorted()

/** 1:02:03, or 2:03 under an hour. */
internal fun clock(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    val rest = "%02d".format(java.util.Locale.ROOT, s % 60)
    return if (s >= 3600) "${s / 3600}:${"%02d".format(java.util.Locale.ROOT, s / 60 % 60)}:$rest" else "${s / 60}:$rest"
}
