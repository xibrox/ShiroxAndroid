package dev.shirox.android

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shirox.core.Media
import dev.shirox.core.SearchItem
import dev.shirox.core.StreamResult
import dev.shirox.core.TitleKind
import dev.shirox.core.WatchProgress
import dev.shirox.core.libraryShowKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** The show or movie being watched, carried along so progress can name it on Home. [titleId] is IMDb's. */
data class ShowInfo(
    val anilistId: Long?, val title: String, val image: String?, val totalEpisodes: Int?, val airing: Boolean?,
    val titleId: String? = null, val tmdbId: String? = null, val isMovie: Boolean = false,
) {
    /** What its progress is kept under; the module's page stands in for what has no id. */
    fun key(moduleId: String? = null, href: String? = null) = titleId?.let { "imdb:$it" } ?: libraryShowKey(anilistId, moduleId, href)
}

fun WatchProgress.show() = ShowInfo(anilistId, mediaTitle, imageUrl, totalEpisodes.takeIf { titleId == null }, isAiring, titleId, null, isMovie)

/** Where the app is. A plain stack: Home at the bottom, Back pops. */
sealed interface Screen {
    data object Home : Screen
    data object Search : Screen
    data object Library : Screen
    /** One of Home's lists, all of it. */
    data class All(val list: HomeList) : Screen
    /** The rest is what the poster chosen already knew, on screen while the page loads. */
    data class Detail(val id: Long, val title: String, val cover: String?, val hero: String? = null) : Screen
    /** Movies or shows. */
    data class Titles(val kind: TitleKind) : Screen
    data class TitlePage(val kind: TitleKind, val id: String, val name: String, val poster: String?, val hero: String? = null) : Screen
    /** [tried] is a module that let the user down, so it isn't chosen by itself again. */
    data class Watch(val show: ShowInfo, val tried: String? = null) : Screen
    /** [resume] plays that episode as soon as the list loads (from Continue Watching). */
    data class Episodes(val moduleId: String, val href: String, val show: ShowInfo, val resume: WatchProgress? = null) : Screen
    /** [download] plays what was downloaded under that id. */
    data class Player(val stream: StreamResult, val progress: WatchProgress, val download: String? = null) : Screen
    data object Downloads : Screen
    data class Manga(val moduleId: String, val manga: SearchItem, val resume: Boolean = false) : Screen
    data class Reader(val moduleId: String, val manga: SearchItem, val chapterHref: String) : Screen
    data class LinkManga(val moduleId: String, val manga: SearchItem) : Screen
    data class FindManga(val media: Media) : Screen
    /** With [paste], a copied link is put in at once. */
    data class ModuleList(val paste: Boolean = false) : Screen
    data object Settings : Screen
    data object AniListLogin : Screen
    data class SiteCheckPage(val url: String) : Screen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        // Not again when Android brings the app back.
        if (savedInstanceState == null) goOn = intent.getStringExtra(TvLauncher.SHOW)
        setContent { ShiroxApp(goOn) { goOn = null } }
    }

    /** The show chosen in the TV's own home screen. */
    private var goOn by mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        goOn = intent.getStringExtra(TvLauncher.SHOW) ?: goOn
    }

    override fun onStop() {
        super.onStop()
        val app = applicationContext
        Core.background.launch(Dispatchers.IO) { TvLauncher.update(app) }
    }

    override fun onStart() {
        super.onStart()
        Downloads.resume()
    }
}

/** Black, white and greys, so the artwork is the only colour. */
private val colors = darkColorScheme(
    primary = Color(0xFFF2F2F2),
    onPrimary = Color.Black,
    secondary = Color(0xFFC9C9CC),
    onSecondary = Color.Black,
    // Chosen chips and the bar's current tab.
    secondaryContainer = Color(0xFFE8E8E8),
    onSecondaryContainer = Color.Black,
    background = Color.Black,
    onBackground = Color(0xFFF2F2F2),
    surface = Color.Black,
    onSurface = Color(0xFFF2F2F2),
    surfaceVariant = Color(0xFF1E1E20),
    onSurfaceVariant = Color(0xFFA0A0A6),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF161618),
    surfaceContainer = Color(0xFF1A1A1C),
    surfaceContainerHigh = Color(0xFF242427),
    surfaceContainerHighest = Color(0xFF2E2E32),
    outline = Color(0xFF55555B),
    outlineVariant = Color(0xFF333338),
)

private val type = Typography().run {
    copy(
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

/** What the bar at the bottom of a phone and the menu of a TV lead to. */
private enum class Tab(val screen: Screen, val label: Int) {
    HOME(Screen.Home, R.string.home_title),
    MOVIES(Screen.Titles(TitleKind.MOVIE), R.string.titles_movies),
    SHOWS(Screen.Titles(TitleKind.SHOW), R.string.titles_shows),
    SEARCH(Screen.Search, R.string.search_title),
    LIBRARY(Screen.Library, R.string.library_title),
    DOWNLOADS(Screen.Downloads, R.string.downloads_title),
    SETTINGS(Screen.Settings, R.string.settings_title),
}

@Composable
private fun Tab.icon(): Painter = when (this) {
    Tab.HOME -> rememberVectorPainter(Icons.Filled.Home)
    Tab.MOVIES -> painterResource(R.drawable.ic_movie)
    Tab.SHOWS -> painterResource(R.drawable.ic_tv)
    Tab.SEARCH -> rememberVectorPainter(Icons.Filled.Search)
    Tab.LIBRARY -> rememberVectorPainter(Icons.AutoMirrored.Filled.List)
    Tab.DOWNLOADS -> painterResource(R.drawable.ic_download)
    Tab.SETTINGS -> rememberVectorPainter(Icons.Filled.Settings)
}

/** Nobody to show a library of without an account, and a phone has movies and shows among Home's lists. */
private fun tabs(tv: Boolean) = Tab.entries.filter { (it != Tab.LIBRARY || Account.current != null) && (tv || it != Tab.MOVIES && it != Tab.SHOWS) }

/** A phone's bar and the gap under it, over which pages go on. */
private val barHeight = 72.dp

/** A place in the stack; the same screen can be in it twice. */
private data class Entry(val index: Int, val screen: Screen) {
    val key get() = "$index:$screen"
    /** On a phone movies and shows are opened from Home. */
    fun isTab(tv: Boolean) = index < 2 && Tab.entries.any { it.screen == screen } && (tv || screen !is Screen.Titles)
    val full get() = screen is Screen.Player || screen is Screen.Reader
}

@Composable
fun ShiroxApp(goOn: String? = null, went: () -> Unit = {}) {
    val stack = remember { mutableStateListOf<Screen>(Screen.Home) }
    // Keeps each screen's scroll position while another is on top of it.
    val saved = rememberSaveableStateHolder()
    fun top() = Entry(stack.lastIndex, stack.last())
    fun back() {
        saved.removeState(top().key)
        stack.removeAt(stack.lastIndex)
    }
    fun replace(screen: Screen) {
        saved.removeState(top().key)
        stack[stack.lastIndex] = screen
    }
    fun choose(tab: Tab) {
        if (tab.screen == stack.last()) return
        // Fetched again on each visit, since the lists also change elsewhere.
        if (tab == Tab.LIBRARY) Account.forgetLists()
        while (stack.size > 1) back()
        if (tab != Tab.HOME) stack.add(tab.screen)
    }
    BackHandler(enabled = stack.size > 1) { back() }
    LaunchedEffect(goOn) {
        val item = Core.library.continueWatching().firstOrNull { it.showKey == goOn } ?: return@LaunchedEffect
        went()
        while (stack.size > 1) back()
        stack.add(Screen.Episodes(item.moduleId ?: return@LaunchedEffect, item.detailHref ?: return@LaunchedEffect, item.show(), item))
    }

    val last = remember { mutableStateOf<FocusRequester?>(null) }
    // As on the iPhone, only the player and the reader turn with the phone. Tablets and TVs do as they like.
    val tv = isTv()
    val activity = LocalContext.current as Activity
    val weak = isWeak(activity)
    val upright = !tv && LocalConfiguration.current.smallestScreenWidthDp < 600 && !top().full
    LaunchedEffect(upright) {
        activity.requestedOrientation = if (upright) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    @Composable
    fun Show(entry: Entry) {
        // A screen on its way out can't open anything: a second tap would open it twice.
        val open: (Screen) -> Unit = { if (entry == top()) stack.add(it) }
        val leave = { if (entry == top()) back() }
        saved.SaveableStateProvider(entry.key) {
            val edges = if (tv) if (entry.isTab(true)) tvTabEdges else tvEdges else phoneEdges.copy(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (entry.isTab(false)) barHeight else 0.dp)
            CompositionLocalProvider(LocalEdges provides edges, LocalLastFocus provides last, LocalOpen provides open, LocalFocusMemory provides rememberSaveable { mutableStateOf<String?>(null) }) {
                when (val screen = entry.screen) {
                    Screen.Home -> HomeScreen(open)
                    Screen.Search -> SearchScreen(open)
                    Screen.Library -> LibraryScreen(open)
                    is Screen.All -> AllScreen(screen.list, open)
                    is Screen.Detail -> DetailScreen(screen, open)
                    is Screen.Titles -> if (tv) TvTitles(screen.kind, open) else TitlesScreen(screen.kind, open)
                    is Screen.TitlePage -> TitleScreen(screen, open)
                    is Screen.Watch -> WatchScreen(screen.show, screen.tried, open)
                    is Screen.Episodes -> EpisodesScreen(screen.moduleId, screen.href, screen.show, screen.resume, open)
                    is Screen.Player -> PlayerScreen(screen.stream, screen.progress, screen.download) {
                        // The episode ended (the player's own save marks it watched on leaving):
                        // back to the list, which plays the next one on the same stream, or straight
                        // on to the next one downloaded.
                        stack.removeAt(stack.lastIndex)
                        val i = stack.lastIndex
                        // After a movie there is nothing to play, so its page stays as it was left.
                        (stack[i] as? Screen.Episodes)?.takeIf { !screen.progress.isMovie }?.let {
                            saved.removeState(top().key)
                            stack[i] = it.copy(resume = screen.progress.copy(episodeNumber = screen.progress.episodeNumber + 1, isExtra = false, episodeHref = null, afterHref = screen.progress.episodeHref))
                        }
                        if (stack[i] == Screen.Downloads) Downloads.ready(screen.progress.showKey, screen.progress.episodeNumber + 1, screen.progress.season)?.let { stack.add(Downloads.screen(it)) }
                    }
                    is Screen.Manga -> MangaScreen(screen.moduleId, screen.manga, screen.resume, open)
                    is Screen.LinkManga -> LinkMangaScreen(screen.moduleId, screen.manga) { leave() }
                    is Screen.FindManga -> FindMangaScreen(screen.media, open) { if (entry == top()) replace(it) }
                    is Screen.Reader -> ReaderScreen(screen) { chapter -> replace(screen.copy(chapterHref = chapter.href)) }
                    Screen.Downloads -> DownloadsScreen(open)
                    is Screen.ModuleList -> ModulesScreen(screen.paste)
                    Screen.Settings -> SettingsScreen(open)
                    Screen.AniListLogin -> AniListLoginScreen { leave() }
                    is Screen.SiteCheckPage -> SiteCheckScreen(screen.url) { leave() }
                }
            }
        }
    }

    MaterialTheme(colorScheme = colors, typography = type) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val entry = top()
            // The player and the reader save where they were as they leave, which has to happen
            // before the screen behind reads it. So they aren't kept around for an animation.
            if (entry.full) {
                Show(entry)
                return@Surface
            }
            Box(Modifier.enter()) {
                AnimatedContent(entry, transitionSpec = { change(tv, weak) }, contentKey = { it.key }, label = "screen") { shown -> Box(Modifier.fillMaxSize()) { Show(shown) } }
                if (tv && entry.isTab(true)) {
                    SideMenu(
                        tabs(tv = true).map { tab -> MenuItem(stringResource(tab.label), tab.icon(), tab.screen == entry.screen, tab == Tab.DOWNLOADS && Downloads.busy()) { choose(tab) } },
                        last, home = { choose(Tab.HOME) }.takeIf { entry.screen != Screen.Home },
                    )
                }
                if (!tv) {
                    AnimatedVisibility(
                        entry.isTab(false), Modifier.align(Alignment.BottomCenter),
                        enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(),
                    ) { TabBar(entry.screen, ::choose) }
                }
            }
        }
    }
}

/** Fades in what the player or the reader was over. */
private fun Modifier.enter(): Modifier = composed {
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) { alpha.animateTo(1f, tween(250)) }
    graphicsLayer { this.alpha = alpha.value }
}

/** Tabs fade, and going further in slides one way and coming back the other. */
private fun AnimatedContentTransitionScope<Entry>.change(tv: Boolean, weak: Boolean): ContentTransform {
    // A TV's artwork goes over from one page to the next by itself. Two whole screens fading into each other
    // is the heaviest thing there is to draw.
    if (tv || weak) return EnterTransition.None togetherWith ExitTransition.None
    val from = initialState
    val to = targetState
    val fade = fadeIn(tween(220, 60)) togetherWith fadeOut(tween(120))
    return when {
        from.isTab(false) && to.isTab(false) -> fade
        to.index > from.index -> fadeIn(tween(260)) + slideInHorizontally(tween(320)) { it / 6 } togetherWith fadeOut(tween(200)) + slideOutHorizontally(tween(320)) { -it / 12 }
        to.index < from.index -> fadeIn(tween(260)) + slideInHorizontally(tween(320)) { -it / 12 } togetherWith fadeOut(tween(200)) + slideOutHorizontally(tween(320)) { it / 6 }
        else -> fade
    }
}

/** A phone's tabs, floating over the end of the page. */
@Composable
private fun TabBar(current: Screen, choose: (Tab) -> Unit) {
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier.navigationBarsPadding().padding(bottom = 8.dp).widthIn(max = 420.dp).padding(horizontal = 16.dp).fillMaxWidth().height(barHeight - 8.dp)
            .background(Color(0xFF1C1C1F), CircleShape).border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape).padding(6.dp).selectableGroup(),
    ) {
        for (tab in tabs(tv = false)) {
            val chosen = tab.screen == current
            val lit by animateFloatAsState(if (chosen) 1f else 0f, tween(200), label = "tab")
            Column(
                Modifier.weight(1f).fillMaxHeight().clip(CircleShape).drawBehind { drawRect(Color.White, alpha = lit * 0.14f) }.selectable(chosen, role = Role.Tab) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    choose(tab)
                }.graphicsLayer { alpha = 0.6f + lit * 0.4f },
                Arrangement.spacedBy(2.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
            ) {
                // Its name is right below it.
                BadgedBox({ if (tab == Tab.DOWNLOADS && Downloads.busy()) Badge() }) { Icon(tab.icon(), null, Modifier.size(23.dp)) }
                // Five of them only just fit a narrow phone.
                Text(stringResource(tab.label), softWrap = false, overflow = TextOverflow.Visible, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 0.sp))
            }
        }
    }
}
