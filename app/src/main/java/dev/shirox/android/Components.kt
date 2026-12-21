package dev.shirox.android

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.net.Uri
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.shirox.core.AniListClient
import dev.shirox.core.WatchLibrary
import dev.shirox.core.AniListException
import dev.shirox.core.Media
import dev.shirox.core.MediaTitle
import dev.shirox.core.ModuleException
import dev.shirox.core.anilistDisplayTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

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

    fun forget(key: String) {
        cache.remove(key)
    }
}

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Failed(val error: Throwable, val retry: () -> Unit) : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
}

/** Runs [fetch] off the main thread through [Core.cached], again whenever [key] changes or on retry. */
// Lint misses the assignments below, which happen on every path.
@SuppressLint("ProduceStateDoesNotAssignValue")
@Composable
fun <T : Any> load(key: String, fetch: () -> T): State<Load<T>> {
    var attempt by remember(key) { mutableIntStateOf(0) }
    return produceState<Load<T>>(Load.Loading, key, attempt) {
        value = Load.Loading
        try {
            value = Load.Ready(Core.cached(key, fetch))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            value = Load.Failed(e) { attempt++ }
        }
    }
}

@Composable
fun <T> LoadView(state: Load<T>, content: @Composable (T) -> Unit) {
    when (state) {
        Load.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        is Load.Failed -> ErrorView(state.error, state.retry)
        is Load.Ready -> content(state.value)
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
    val message = errorMessage(error)
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(16.dp))
        if (error is SiteCheck) {
            // The page behind loads again on coming back.
            val open = LocalOpen.current
            Button(onClick = { open(Screen.SiteCheckPage(error.url)) }, modifier = Modifier.focusRing()) { Text(stringResource(R.string.check_open)) }
        } else {
            Button(onClick = retry, modifier = Modifier.focusRing()) { Text(stringResource(R.string.common_retry)) }
        }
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
    is SiteCheck -> stringResource(R.string.error_site_check, Uri.parse(error.url).host.orEmpty())
    is NoPages -> stringResource(R.string.manga_no_pages)
    is NoStreams -> stringResource(R.string.error_no_streams)
    else -> stringResource(R.string.error_generic)
}

/**
 * A ring while focused. Material buttons and chips barely change when a TV remote lands on them,
 * so without this nobody can tell where they are.
 */
fun Modifier.focusRing(shape: Shape = CircleShape): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val color = if (focused) MaterialTheme.colorScheme.primary else Color.Transparent
    onFocusChanged { focused = it.hasFocus }.border(3.dp, color, shape)
}

@Composable
fun MediaTitle.display(): String = anilistDisplayTitle(this, Settings.titlePriority) ?: stringResource(R.string.common_unknown)

/**
 * A poster. Cards are focusable, so the same grid works with touch and a TV remote; the focused
 * one grows and gets a border so it's visible from the sofa.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaCard(title: String, cover: String?, onClick: () -> Unit, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "focus")
    var heldKey by remember { mutableStateOf(false) }
    Column(modifier.scale(scale)) {
        Card(
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                .clip(CardDefaults.shape)
                .onFocusChanged { focused = it.isFocused }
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
                .combinedClickable(onLongClick = onLongClick, onClick = onClick),
            border = if (focused) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else null,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
            AsyncImage(cover, contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Text(
            title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
fun MediaRow(heading: String, media: List<Media>, open: (Screen) -> Unit) {
    if (media.isEmpty()) return
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(heading, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(media, key = { it.id }) { m ->
                MediaCard(
                    title = m.title.display(),
                    cover = m.coverExtraLarge ?: m.coverLarge,
                    onClick = { open(Screen.Detail(m.id)) },
                    modifier = Modifier.width(120.dp),
                )
            }
        }
    }
}
