package dev.shirox.android

import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import dev.shirox.core.Media
import dev.shirox.core.SearchItem
import dev.shirox.core.StreamResult
import dev.shirox.core.WatchProgress

/** The AniList show being watched, carried along so progress can name it on Home. */
data class ShowInfo(val anilistId: Long?, val title: String, val image: String?, val totalEpisodes: Int?, val airing: Boolean?)

/** Where the app is. A plain stack: Home at the bottom, Back pops. */
sealed interface Screen {
    data object Home : Screen
    data object Search : Screen
    data object Library : Screen
    data class Detail(val id: Long) : Screen
    data class Watch(val show: ShowInfo) : Screen
    /** [resume] plays that episode as soon as the list loads (from Continue Watching). */
    data class Episodes(val moduleId: String, val href: String, val show: ShowInfo, val resume: WatchProgress? = null) : Screen
    /** [download] plays what was downloaded under that id. */
    data class Player(val stream: StreamResult, val progress: WatchProgress, val download: String? = null) : Screen
    data object Downloads : Screen
    data class Manga(val moduleId: String, val manga: SearchItem, val resume: Boolean = false) : Screen
    data class Reader(val moduleId: String, val manga: SearchItem, val chapterHref: String) : Screen
    data class LinkManga(val moduleId: String, val manga: SearchItem) : Screen
    data class FindManga(val media: Media) : Screen
    data object ModuleList : Screen
    data object Settings : Screen
    data object AniListLogin : Screen
    data class SiteCheckPage(val url: String) : Screen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ShiroxApp() }
    }

    override fun onStart() {
        super.onStart()
        Downloads.resume()
    }
}

private val colors = darkColorScheme(
    primary = Color(0xFFE8E8E8),
    onPrimary = Color.Black,
    background = Color.Black,
    surface = Color(0xFF121212),
    surfaceVariant = Color(0xFF1E1E1E),
)

@Composable
fun ShiroxApp() {
    val stack = remember { mutableStateListOf<Screen>(Screen.Home) }
    val open: (Screen) -> Unit = { stack.add(it) }
    // Keeps each screen's scroll position while another is on top of it.
    val saved = rememberSaveableStateHolder()
    val key = { index: Int -> "$index:${stack[index]}" }
    val back = {
        saved.removeState(key(stack.lastIndex))
        stack.removeAt(stack.lastIndex)
    }
    val replace: (Screen) -> Unit = {
        saved.removeState(key(stack.lastIndex))
        stack[stack.lastIndex] = it
    }
    BackHandler(enabled = stack.size > 1) { back() }

    // As on the iPhone, only the player and the reader turn with the phone. Tablets and TVs do as they like.
    val activity = LocalContext.current as Activity
    val upright = !isTv() && LocalConfiguration.current.smallestScreenWidthDp < 600 && stack.last() !is Screen.Player && stack.last() !is Screen.Reader
    LaunchedEffect(upright) {
        activity.requestedOrientation = if (upright) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    MaterialTheme(colorScheme = colors) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            CompositionLocalProvider(LocalOpen provides open) { saved.SaveableStateProvider(key(stack.lastIndex)) {
                when (val screen = stack.last()) {
                    Screen.Home -> HomeScreen(open)
                    Screen.Search -> SearchScreen(open)
                    Screen.Library -> LibraryScreen(open)
                    is Screen.Detail -> DetailScreen(screen.id, open)
                    is Screen.Watch -> WatchScreen(screen.show, open)
                    is Screen.Episodes -> EpisodesScreen(screen.moduleId, screen.href, screen.show, screen.resume, open)
                    is Screen.Player -> PlayerScreen(screen.stream, screen.progress, screen.download) {
                        // The episode ended (the player's own save marks it watched on leaving):
                        // back to the list, which plays the next one on the same stream, or straight
                        // on to the next one downloaded.
                        stack.removeAt(stack.lastIndex)
                        val i = stack.lastIndex
                        (stack[i] as? Screen.Episodes)?.let {
                            saved.removeState(key(i))
                            stack[i] = it.copy(resume = screen.progress.copy(episodeNumber = screen.progress.episodeNumber + 1, episodeHref = null))
                        }
                        if (stack[i] == Screen.Downloads) Downloads.ready(screen.progress.showKey, screen.progress.episodeNumber + 1)?.let { open(Downloads.screen(it)) }
                    }
                    is Screen.Manga -> MangaScreen(screen.moduleId, screen.manga, screen.resume, open)
                    is Screen.LinkManga -> LinkMangaScreen(screen.moduleId, screen.manga) { back() }
                    is Screen.FindManga -> FindMangaScreen(screen.media, open) { replace(it) }
                    is Screen.Reader -> ReaderScreen(screen) { chapter -> replace(screen.copy(chapterHref = chapter.href)) }
                    Screen.Downloads -> DownloadsScreen(open)
                    Screen.ModuleList -> ModulesScreen()
                    Screen.Settings -> SettingsScreen(open)
                    Screen.AniListLogin -> AniListLoginScreen { back() }
                    is Screen.SiteCheckPage -> SiteCheckScreen(screen.url) { back() }
                }
            } }
        }
    }
}
