package dev.shirox.android

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.net.Uri
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withStarted
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.shirox.core.AniListClient
import dev.shirox.core.AniListException
import dev.shirox.core.Media
import dev.shirox.core.MediaTitle
import dev.shirox.core.ModuleException
import dev.shirox.core.TitleException
import dev.shirox.core.WatchLibrary
import dev.shirox.core.anilistDisplayTitle
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The shared Rust core, and an in-memory cache so going Back doesn't refetch from AniList. */
object Core {
    val anilist by lazy { AniListClient() }
    /** Continue Watching and watched episodes; opened in MainActivity. */
    lateinit var library: WatchLibrary
    private val cache = ConcurrentHashMap<String, Any>()
    /** Work that outlives the screen that starts it, such as updating AniList after the player closes. */
    val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // shortcut: cache lives for the process and never expires; add a TTL once screens can stay open for hours.
    @Suppress("UNCHECKED_CAST")
    suspend fun <T : Any> cached(key: String, fetch: () -> T): T =
        cache[key] as T? ?: withContext(Dispatchers.IO) { cachedNow(key, fetch) }

    /** [cached] for code already off the main thread. Nothing found is asked again: some modules say so when offline. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> cachedNow(key: String, fetch: () -> T): T =
        cache[key] as T? ?: fetch().also { if ((it as? List<*>)?.isEmpty() != true) cache[key] = it }

    /** What [cached] would answer without asking, so a screen come back to is there at once. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> known(key: String): T? = cache[key] as T?

    /** Asks again, leaving what is known in place if that fails. */
    suspend fun <T : Any> refresh(key: String, fetch: () -> T): T = withContext(Dispatchers.IO) { fetch().also { cache[key] = it } }

    fun forget(key: String) {
        cache.remove(key)
    }
}

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Failed(val error: Throwable, val retry: () -> Unit) : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
}

/**
 * Runs [fetch] off the main thread through [Core.cached], again whenever [key] changes or on retry.
 * With [keepTrying] a failure is tried again by itself while the app is open, waiting up to half a minute between tries.
 */
// Lint misses the assignments below, which happen on every path.
@SuppressLint("ProduceStateDoesNotAssignValue")
@Composable
fun <T : Any> load(key: String, keepTrying: Boolean = false, fetch: () -> T): State<Load<T>> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var attempt by remember(key) { mutableIntStateOf(0) }
    fun known(): Load<T> = Core.known<T>(key)?.let { Load.Ready(it) } ?: Load.Loading
    return produceState(remember(key) { known() }, key, attempt) {
        value = known()
        var wait = 2000L
        do {
            try {
                value = Load.Ready(Core.cached(key, fetch))
                return@produceState
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                value = Load.Failed(e) { attempt++ }
            }
            if (keepTrying) {
                delay(wait)
                lifecycle.withStarted {}
                wait = (wait * 2).coerceAtMost(30_000)
            }
        } while (keepTrying)
    }
}

/** [loading] is the shape of what is coming, which then fades in over it. */
@OptIn(ExperimentalAnimationApi::class)
@Composable
fun <T> LoadView(state: Load<T>, loading: @Composable () -> Unit = { Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() } }, content: @Composable (T) -> Unit) {
    val still = isTv() || isWeak(LocalContext.current)
    updateTransition(state, label = "load").Crossfade(animationSpec = if (still) snap() else tween(), contentKey = { it::class }) {
        when (it) {
            Load.Loading -> loading()
            is Load.Failed -> ErrorView(it.error, it.retry)
            is Load.Ready -> content(it.value)
        }
    }
}

/** Opens a screen, from views too deep to be handed the function. */
val LocalOpen = staticCompositionLocalOf<(Screen) -> Unit> { {} }

/** Searches, and puts the keyboard away so the results can be seen. */
@Composable
fun searchActions(search: () -> Unit): KeyboardActions {
    val keyboard = LocalSoftwareKeyboardController.current
    return KeyboardActions(onSearch = {
        search()
        keyboard?.hide()
    })
}

@Composable
fun isTv(): Boolean = LocalConfiguration.current.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION

@Composable
fun ErrorView(error: Throwable, retry: () -> Unit) {
    if (error is SiteCheck) {
        // The page behind loads again on coming back.
        val open = LocalOpen.current
        EmptyView(Icons.Filled.Lock, errorMessage(error), stringResource(R.string.check_open)) { open(Screen.SiteCheckPage(error.url)) }
    } else {
        EmptyView(Icons.Filled.Warning, errorMessage(error), stringResource(R.string.common_retry), retry)
    }
}

/** A screen with nothing to show: why, and what to do about it. */
@Composable
fun EmptyView(icon: ImageVector, text: String, action: String? = null, act: () -> Unit = {}) {
    Column(Modifier.fillMaxSize().padding(32.dp).appear(), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(40.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        if (action != null) Button(onClick = act, modifier = Modifier) { Text(action) }
    }
}

/** What went wrong, for a person: AniList's and modules' own words where they explain it. */
@Composable
fun errorMessage(error: Throwable): String = when (error) {
    is AniListException.RateLimited -> stringResource(R.string.error_rate_limited)
    is AniListException.Network -> stringResource(R.string.error_network)
    // AniList's own words, such as an announced outage.
    is AniListException.Service -> error.detail
    is AniListException.GraphQl -> error.detail
    is AniListException.TokenRejected -> stringResource(R.string.anilist_refused)
    is ModuleException.Network -> stringResource(R.string.error_module_network, error.detail)
    is ModuleException.BadManifest -> stringResource(R.string.error_module_manifest)
    is ModuleException.MissingFunction -> stringResource(R.string.error_module_function, error.name)
    is ModuleException.TimedOut -> stringResource(R.string.error_module_timeout)
    // A script's own message; its first line is the readable part, the rest a stack trace.
    is ModuleException.Script -> error.detail.lineSequence().first()
    is ModuleException.BadResult -> stringResource(R.string.error_module_result)
    is TitleException.Network -> stringResource(R.string.error_titles)
    is SiteCheck -> stringResource(R.string.error_site_check, Uri.parse(error.url).host.orEmpty())
    is NoPages -> stringResource(R.string.manga_no_pages)
    is NoStreams -> stringResource(R.string.error_no_streams)
    else -> stringResource(R.string.error_generic)
}

@Composable
fun MediaTitle.display(): String = anilistDisplayTitle(this, Settings.titlePriority) ?: stringResource(R.string.common_unknown)

val posterShape = RoundedCornerShape(14.dp)
val tileShape = RoundedCornerShape(16.dp)

/** Cover art. The copy already in memory shows until a sharper one is there, so it never blinks. */
@Composable
fun Cover(url: String?, description: String?, modifier: Modifier = Modifier, missing: () -> Unit = {}) {
    val context = LocalContext.current
    val image = remember(url) { ImageRequest.Builder(context).data(url).memoryCacheKey(url).placeholderMemoryCacheKey(url).crossfade(if (isWeak(context)) 0 else 250).build() }
    AsyncImage(image, description, modifier.background(MaterialTheme.colorScheme.surfaceContainer), onError = { missing() }, contentScale = ContentScale.Crop)
}

/** Rows of posters without a word under them, since the page tells about the one the remote is on. */
val LocalBareRows = compositionLocalOf { false }

/**
 * A poster, or with [wide] a picture of an episode. Cards are focusable, so the same grid works with touch and a TV remote; the focused
 * one grows and gets a border so it's visible from the sofa. [hero] names it for coming back
 * with a remote.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaCard(
    title: String,
    cover: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    hero: String? = null,
    note: String? = null,
    progress: Float? = null,
    first: Boolean = false,
    wide: Boolean = false,
    onFocus: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
) {
    val tv = isTv()
    var focused by remember { mutableStateOf(false) }
    // Read only while drawing: a card built anew for every frame is what makes a slow chip stutter.
    val scale = animateFloatAsState(if (focused) 1.08f else 1f, tween(180), label = "focus")
    var heldKey by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    Column(modifier.press()) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(if (wide) 16f / 9f else 2f / 3f)
                // On a TV only the picture inside grows. Were it what has the focus, the lists would
                // follow its changing edges and shift a little with every step.
                .then(if (tv) Modifier else Modifier.clip(posterShape))
                .then(if (hero != null) Modifier.remembersFocus(hero, first) else Modifier)
                .onFocusChanged {
                    focused = it.isFocused
                    if (focused) onFocus()
                }
                // OK held on a TV remote: combinedClickable only knows long touches, and would
                // click when the key comes up.
                .onPreviewKeyEvent { e ->
                    val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                    when {
                        onLongClick == null || !ok -> false
                        e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount > 0 -> {
                            if (!heldKey) onLongClick()
                            heldKey = true
                            true
                        }
                        e.type == KeyEventType.KeyUp && heldKey -> {
                            heldKey = false
                            true
                        }
                        else -> false
                    }
                }
                .combinedClickable(
                    interactionSource = null, indication = if (tv) null else LocalIndication.current,
                    onLongClick = onLongClick?.let {
                        {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            it()
                        }
                    },
                    onClick = onClick,
                ),
        ) {
            Box(Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }.clip(posterShape).then(if (focused) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, posterShape) else Modifier)) {
                Cover(cover, title, Modifier.fillMaxSize())
                if (progress != null) {
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(48.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)))))
                    ProgressLine(progress, Modifier.align(Alignment.BottomCenter).padding(10.dp))
                }
            }
        }
        if (LocalBareRows.current && !wide) return@Column
        Text(title, Modifier.padding(top = if (tv) 12.dp else 8.dp), if (tv && !focused) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified, style = MaterialTheme.typography.labelLarge, minLines = if (tv && note == null && !wide) 2 else 1, maxLines = if (wide) 1 else 2, overflow = TextOverflow.Ellipsis)
        if (note != null) {
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** How far something is, growing to it. */
@Composable
fun ProgressLine(progress: Float, modifier: Modifier = Modifier, color: Color = Color.White) {
    val shown by animateFloatAsState(progress.coerceIn(0f, 1f), tween(500), label = "progress")
    LinearProgressIndicator({ shown }, modifier.fillMaxWidth().height(3.dp), color = color, trackColor = color.copy(alpha = 0.25f), gapSize = 0.dp, drawStopIndicator = {})
}

/** An episode, a chapter, a download or a setting: one line that does something. */
@Composable
fun Tile(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dim: Boolean = false,
    note: String? = null,
    progress: Float? = null,
    leading: @Composable () -> Unit = {},
    trailing: @Composable () -> Unit = {},
) {
    val color by animateColorAsState(if (dim) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface, label = "tile")
    val content = @Composable {
        Box {
            Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                leading()
                Column(Modifier.weight(1f)) {
                    Text(text, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (note != null) Text(note, color = faint(), style = MaterialTheme.typography.bodySmall)
                }
                trailing()
            }
            if (progress != null) ProgressLine(progress, Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 5.dp), LocalContentColor.current)
        }
    }
    if (isTv()) TvSurface(onClick, modifier, LocalTile.current, tileShape, ink = color, grow = 1.015f, content = content)
    else Surface(onClick, modifier.press(), true, tileShape, LocalTile.current, color, content = content)
}

/** The small print on whatever it's on, which turns white under a remote. */
@Composable
fun faint(): Color = LocalContentColor.current.copy(alpha = 0.65f)

/** A screen's name, with the way back for those without a Back button in the hand. */
@Composable
fun TopBar(title: String, back: Boolean = true, actions: @Composable RowScope.() -> Unit = {}) {
    val tv = isTv()
    // The menu beside it says where this is.
    if (tv && !back) return Spacer(Modifier.height(36.dp))
    Row(Modifier.fillMaxWidth().edges().padding(top = if (tv) 24.dp else 0.dp).heightIn(min = 64.dp).padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        if (back) BackButton()
        Text(title, Modifier.weight(1f), style = if (back && !tv) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

/** A round button that stays behind the artwork; the theme's own would be white. */
@Composable
fun RoundButton(icon: Painter, label: String, modifier: Modifier = Modifier, click: () -> Unit) = FilledTonalIconButton(
    click, modifier.press(),
    colors = IconButtonDefaults.filledTonalIconButtonColors(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f), MaterialTheme.colorScheme.onSurface),
) { Icon(icon, label) }

/** Nothing on a TV, whose remote has the button. */
@Composable
fun BackButton(modifier: Modifier = Modifier) {
    if (isTv()) return
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    RoundButton(rememberVectorPainter(Icons.AutoMirrored.Filled.ArrowBack), stringResource(R.string.common_back), modifier) { dispatcher?.onBackPressed() }
}

@Composable
fun SearchField(text: String, change: (String) -> Unit, placeholder: Int, modifier: Modifier = Modifier, first: Boolean = true, search: () -> Unit) {
    val tv = isTv()
    TvTyping(text, stringResource(placeholder), Icons.Filled.Search, modifier.edges().widthIn(max = if (tv) 520.dp else Dp.Unspecified).fillMaxWidth().padding(top = if (tv) 14.dp else 8.dp, bottom = 8.dp), first) { typing, done -> TextField(
        value = text,
        onValueChange = change,
        placeholder = { Text(stringResource(placeholder)) },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = {
            AnimatedVisibility(text.isNotEmpty() && !tv, enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
                IconButton({ change("") }, Modifier) { Icon(Icons.Filled.Clear, stringResource(R.string.common_clear)) }
            }
        },
        singleLine = true,
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = searchActions {
            search()
            done()
        },
        modifier = typing,
    ) }
}

/** Anime or manga, where a screen has both. */
@Composable
fun KindChips(manga: Boolean, choose: (Boolean) -> Unit) {
    Row(Modifier.edges(), Arrangement.spacedBy(8.dp)) {
        for ((label, isManga) in listOf(R.string.search_anime to false, R.string.search_manga to true)) {
            FilterChip(manga == isManga, { choose(isManga) }, { Text(stringResource(label)) }, Modifier)
        }
    }
}

/** Posters in as many columns as fit. */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
fun PosterGrid(state: LazyGridState = rememberLazyGridState(), scrolls: Boolean = true, content: LazyGridScope.() -> Unit) {
    val tv = isTv()
    val edges = LocalEdges.current
    // The row the remote is on comes to the top, so its titles always show.
    val pinned = with(LocalDensity.current) { Pinned(20.dp.toPx()) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides if (tv) pinned else LocalBringIntoViewSpec.current) {
        // Down from the wide search field would land on whatever is under its middle.
        val start = remember { FocusRequester() }
        val enter = if (tv) Modifier.focusProperties { enter = { if (it == FocusDirection.Down) start else FocusRequester.Default } }.focusGroup().focusRequester(start).focusGroup() else Modifier
        LazyVerticalGrid(
            columns = GridCells.Adaptive(110.dp),
            modifier = enter.fillMaxSize(),
            state = state,
            contentPadding = PaddingValues(edges.start, if (tv) 20.dp else 16.dp, edges.end, if (tv) 48.dp else edges.bottom + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (tv) 24.dp else 18.dp),
            userScrollEnabled = scrolls,
            content = content,
        )
    }
}

/** A placeholder of something loading. */
@Composable
fun Bone(modifier: Modifier, shape: Shape = posterShape) = Box(modifier.clip(shape).shimmer())

@Composable
fun PosterBones() = PosterGrid(scrolls = false) {
    items(12) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Bone(Modifier.fillMaxWidth().aspectRatio(2f / 3f))
            Bone(Modifier.fillMaxWidth(0.8f).height(12.dp))
        }
    }
}

@Composable
fun TileBones() = LazyVerticalGrid(
    GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = if (isTv()) PaddingValues(12.dp, 40.dp, LocalEdges.current.end, 0.dp) else PaddingValues(16.dp), userScrollEnabled = false,
    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
) { items(18) { Bone(Modifier.fillMaxWidth().height(54.dp), tileShape) } }

/** How tall a TV row's heading is; its posters are kept right below it. */
val tvHeading = 36.dp

@Composable
fun RowHeading(text: String) {
    if (isTv()) Box(Modifier.height(tvHeading).edges(), Alignment.CenterStart) { Text(text, style = MaterialTheme.typography.titleMedium) }
    else Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp))
}

/** Room for the poster the remote is on to grow, before a TV's row ends at the menu. */
private val rowInset = 14.dp

/** A heading and posters going sideways. On a TV they move under the remote, which stays at the start. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun PosterRow(heading: String, content: LazyListScope.() -> Unit) {
    val tv = isTv()
    val edges = LocalEdges.current
    val pinned = with(LocalDensity.current) { Pinned(rowInset.toPx()) }
    // Past the last poster there is nothing, rather than whatever is up or down on the right.
    val ends = if (tv) Modifier.focusProperties { exit = { if (it == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default } }.focusGroup() else Modifier
    Column(Modifier.padding(vertical = if (tv) 0.dp else 6.dp).appear().then(ends)) {
        RowHeading(heading)
        CompositionLocalProvider(LocalBringIntoViewSpec provides if (tv) pinned else LocalBringIntoViewSpec.current) {
            // What has gone by ends before the menu, rather than passing under it.
            LazyRow(if (tv) Modifier.padding(start = edges.start - rowInset) else Modifier, contentPadding = PaddingValues(start = if (tv) rowInset else edges.start, end = edges.end, bottom = if (tv) 18.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(if (tv) 18.dp else 12.dp), content = content)
        }
    }
}

val posterWidth @Composable get() = if (LocalBareRows.current) 112.dp else 124.dp

/** [row] tells apart the same show in two rows. On a TV the remote starts on the [first] row. */
@Composable
fun MediaRow(row: String, heading: String, media: List<Media>, open: (Screen) -> Unit, first: Boolean = false) {
    if (media.isEmpty()) return
    PosterRow(heading) {
        itemsIndexed(media, key = { _, m -> m.id }) { i, m -> MediaCard(m, row, open, Modifier.width(posterWidth), first && i == 0) }
    }
}

/** A show from AniList, opening its page. */
@Composable
fun MediaCard(media: Media, from: String, open: (Screen) -> Unit, modifier: Modifier = Modifier, first: Boolean = false) {
    val title = media.title.display()
    val cover = media.coverExtraLarge ?: media.coverLarge
    val hero = "$from:${media.id}"
    val spot = LocalSpot.current
    MediaCard(title, cover, { open(Screen.Detail(media.id, title, cover, hero)) }, modifier, hero, first = first, onFocus = { spot(media.spot(title, hero = hero)) })
}
