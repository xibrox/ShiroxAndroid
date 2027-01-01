package dev.shirox.android

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.shirox.core.AnimeArtwork
import dev.shirox.core.EpisodeInfo
import dev.shirox.core.EpisodeLink
import dev.shirox.core.Media
import dev.shirox.core.SearchItem
import dev.shirox.core.StreamResult
import dev.shirox.core.Title
import dev.shirox.core.TitleKind
import dev.shirox.core.WatchProgress
import dev.shirox.core.titleDetails
import dev.shirox.core.titleResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Picks a module and finds the show on it, starting from the AniList title. */
@Composable
fun WatchScreen(show: ShowInfo, tried: String?, open: (Screen) -> Unit) {
    Ground(show.image)
    Column(Modifier.statusBarsPadding()) {
        TopBar(show.title)
        // Once: coming back means it wasn't the right one, or not on the right module.
        var gone by rememberSaveable { mutableStateOf(listOfNotNull(tried)) }
        val kind = if (show.titleId != null) ModuleKind.TITLES else ModuleKind.ANIME
        ModuleSearch(kind, show.title, open, sure = { module, items ->
            // Most movie modules have the title's IMDb or TMDB id in their links.
            show.titleId?.takeIf { module.id !in gone }?.let { id -> titleResult(id, show.tmdbId, items.map { it.href })?.let { items[it.toInt()] } }?.also { gone = gone + module.id }
        }) { module, item -> open(Screen.Episodes(module.id, item.href, show)) }
    }
}

/** A choice of the installed modules of a kind, and a search on the one chosen. A result it can be [sure] of is chosen by itself. */
@Composable
fun ModuleSearch(kind: ModuleKind, start: String, open: (Screen) -> Unit, sure: (InstalledModule, List<SearchItem>) -> SearchItem? = { _, _ -> null }, choose: (InstalledModule, SearchItem) -> Unit) {
    val manga = kind == ModuleKind.MANGA
    val modules = remember(kind) { Modules.list(kind) }
    if (modules.isEmpty()) {
        EmptyView(Icons.Filled.Add, stringResource(when (kind) { ModuleKind.MANGA -> R.string.manga_no_modules; ModuleKind.TITLES -> R.string.titles_no_modules; else -> R.string.watch_no_modules }), stringResource(R.string.modules_title)) { open(Screen.ModuleList()) }
        return
    }
    var moduleId by rememberSaveable(kind) { mutableStateOf(modules.first().id) }
    val module = modules.firstOrNull { it.id == moduleId } ?: modules.first()
    var text by rememberSaveable { mutableStateOf(start) }
    var query by rememberSaveable { mutableStateOf(start) }

    Column {
        ChipRow(modules.map { it.id }, module.id, { id -> modules.first { it.id == id }.manifest.sourceName }, Modifier.edges()) { moduleId = it }
        // Searched already: a remote starts on what was found.
        SearchField(text, { text = it }, when (kind) { ModuleKind.MANGA -> R.string.search_placeholder_manga; ModuleKind.ANIME -> R.string.search_placeholder; ModuleKind.TITLES -> R.string.search_placeholder_titles; ModuleKind.LIVE -> R.string.search_placeholder_live }, first = start.isEmpty()) { query = text.trim() }
        if (query.isEmpty()) return@Column
        val results by load("msearch:${module.id}:$query") {
            Modules.ask(module) { m -> (if (manga) m.mangaSearch(query) else m.search(query)).filter { it.href.isNotEmpty() }.distinctBy { it.href } }
                // The very name first, which not every site does.
                .sortedByDescending { it.title.equals(query, ignoreCase = true) }
        }
        LaunchedEffect(results) { (results as? Load.Ready)?.value?.let { sure(module, it) }?.let { choose(module, it) } }
        LoadView(results, { PosterBones() }) { items ->
            if (items.isEmpty()) {
                EmptyView(Icons.Filled.Search, stringResource(R.string.search_no_results, query))
            } else {
                PosterGrid {
                    itemsIndexed(items, key = { _, item -> item.href }) { i, item ->
                        MediaCard(item.title, item.image.ifEmpty { null }, {
                            // For the others, once one has found a stream.
                            if (manga) Settings.usedModule(kind, module.id)
                            choose(module, item)
                        }, Modifier.appear(i), hero = "found:${module.id}${item.href}", first = i == 0)
                    }
                }
            }
        }
    }
}

/** 12.5 is an extra after 12, not episode 12. */
fun EpisodeLink.isExtra() = number % 1.0 != 0.0

/** Where [progress] is in the list: that very episode, else the one with its number, or after the one it follows where numbers repeat. */
fun List<EpisodeLink>.indexOf(progress: WatchProgress): Int {
    val itself = indexOfFirst { it.href == progress.episodeHref }
    if (itself >= 0) return itself
    val before = indexOfFirst { it.href == progress.afterHref }
    if (before >= 0 && seasons().size > 1) return if (before < lastIndex) before + 1 else -1
    return indexOfFirst { it.number == progress.episodeNumber.toDouble() }
}

/** Modules list a show's seasons one after another, each counting from the start again. A list in any other order is one season. */
fun List<EpisodeLink>.seasons(): List<List<EpisodeLink>> {
    val seasons = mutableListOf<MutableList<EpisodeLink>>()
    for (episode in this) {
        val last = seasons.lastOrNull()?.last()
        if (last == null || episode.number < last.number) seasons += mutableListOf(episode) else seasons.last() += episode
    }
    return if (seasons.all { it.first().number <= 1 }) seasons else listOf(this)
}

/**
 * The hrefs of the episodes watched: in this list, or by number in another module's. A number says
 * nothing when the list has it twice, as one with several seasons does.
 */
fun watchedEpisodes(list: List<EpisodeLink>, links: Set<String>, byNumber: (Int) -> Boolean): Set<String> {
    val times = list.groupingBy { it.number }.eachCount()
    return list.filter { it.href in links || !it.isExtra() && times[it.number] == 1 && byNumber(it.number.toInt()) }.map { it.href }.toSet()
}

/** A show's episodes on one module; choosing one finds its streams and plays. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EpisodesScreen(moduleId: String, href: String, show: ShowInfo, resume: WatchProgress?, open: (Screen) -> Unit) {
    val title = show.title
    // Its module was removed: the show is looked for in the others.
    val module = remember { Modules.list().firstOrNull { it.id == moduleId } } ?: return WatchScreen(show, null, open)
    val showKey = remember { show.key(moduleId, href) }
    val episodes by load("episodes:$moduleId:$href") {
        // The grid tells episodes apart by href, and crashes on one listed twice.
        Modules.ask(module) { it.episodes(href) }.distinctBy { it.href }
    }
    val scope = rememberCoroutineScope()
    // The episode whose stream is being looked for.
    var finding by remember { mutableStateOf<String?>(null) }
    var choices by remember { mutableStateOf<Pair<List<StreamResult>, WatchProgress>?>(null) }
    var failure by remember { mutableStateOf<Throwable?>(null) }

    var downloading by rememberSaveable { mutableStateOf(false) }
    // The stream chosen for one download serves the ones after it.
    var downloadStream by rememberSaveable { mutableStateOf<String?>(null) }

    var search by remember { mutableStateOf<Job?>(null) }

    /** Runs [work] with the spinner up, and shows what goes wrong. */
    fun find(episode: String, work: suspend () -> Unit) {
        finding = episode
        search = scope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Shirox", "Finding or downloading a stream failed", e)
                failure = e
            } finally {
                finding = null
            }
        }
    }

    suspend fun use(stream: StreamResult, progress: WatchProgress) {
        val chosen = progress.copy(streamTitle = stream.title)
        if (!downloading) return open(Screen.Player(stream, chosen))
        downloadStream = stream.title
        Downloads.add(stream, chosen)
    }

    fun play(episode: EpisodeLink, preferredStream: String? = null) {
        if (finding != null) return
        val kept = Downloads.episode(moduleId, episode.href)
        if (downloading && kept != null) return
        if (kept?.done == true) return open(Downloads.screen(kept))
        val number = episode.number.toInt()
        // An episode left part way resumes where it stopped.
        val saved = Core.library.progress(showKey, number)?.takeIf { it.episodeHref == episode.href }
        val list = (episodes as? Load.Ready)?.value.orEmpty()
        val seasons = list.seasons()
        val total = when {
            show.isMovie -> 1
            show.titleId == null -> show.totalEpisodes
            // Numbers start again with each season, so the last one is told by its place.
            episode.href == list.lastOrNull()?.href && show.airing != true -> number
            else -> null
        }
        val progress = WatchProgress(
            showKey = showKey, mediaTitle = title, imageUrl = show.image, anilistId = show.anilistId,
            moduleId = moduleId, detailHref = href, episodeNumber = number, isExtra = episode.isExtra(), episodeHref = episode.href,
            streamTitle = null, watchedSeconds = saved?.watchedSeconds ?: 0.0, totalSeconds = saved?.totalSeconds ?: 0.0,
            totalEpisodes = total, isAiring = show.airing, updatedAt = 0,
            titleId = show.titleId, isMovie = show.isMovie, afterHref = null,
            season = if (seasons.size > 1) seasons.indexOfFirst { s -> s.any { it.href == episode.href } } + 1 else null,
        )
        find(episode.href) {
            // Not cached: stream URLs expire.
            val streams = withContext(Dispatchers.IO) { Modules.ask(module) { it.streams(episode.href) } }
            if (streams.isNotEmpty()) Settings.usedModule(if (show.titleId != null) ModuleKind.TITLES else if (show.isMovie) ModuleKind.LIVE else ModuleKind.ANIME, moduleId)
            val wanted = preferredStream ?: if (Settings.sameStream) Core.library.continueWatching().firstOrNull { it.showKey == showKey }?.streamTitle else null
            val preferred = streams.firstOrNull { wanted != null && it.title == wanted }
            when {
                streams.isEmpty() -> failure = NoStreams()
                preferred != null -> use(preferred, progress)
                streams.size == 1 -> use(streams.first(), progress)
                else -> choices = streams to progress
            }
        }
    }

    // From Continue Watching: play that episode once, on the stream used last time. Coming back
    // from the player shows the list instead of starting again.
    // A movie has nothing to choose from.
    var resumed by rememberSaveable { mutableStateOf(resume == null && !show.isMovie) }
    // Until it plays, all there is to see is which episode is on its way.
    var starting by remember { mutableStateOf(!resumed) }
    LaunchedEffect(episodes) {
        // One that was downloaded needs neither the list nor a network.
        val kept = resume?.takeIf { !resumed }?.let { r ->
            r.episodeHref?.let { Downloads.episode(moduleId, it) }?.takeIf { it.done } ?: if (r.isExtra) null else Downloads.ready(showKey, r.episodeNumber, r.season)
        }
        if (kept != null) {
            resumed = true
            open(Downloads.screen(kept))
        }
        if (episodes is Load.Failed) starting = false
        val list = (episodes as? Load.Ready)?.value ?: return@LaunchedEffect
        if (resumed) return@LaunchedEffect
        resumed = true
        val next = resume?.let { list.getOrNull(list.indexOf(it)) } ?: list.singleOrNull()?.takeIf { show.isMovie }
        next?.let { play(it, resume?.streamTitle) }
        // Over with the search, whether it found the stream, several, or none.
        search?.join()
        starting = false
    }
    if (starting) {
        BackHandler {
            resumed = true
            search?.cancel()
            starting = false
        }
        Starting(show, resume?.label())
        return
    }

    // Where to go on: the episode under way, or the first of them.
    fun current(list: List<EpisodeLink>): Int {
        val at = resume ?: Core.library.continueWatching().firstOrNull { it.showKey == showKey } ?: return 0
        return list.indexOf(at).coerceAtLeast(0)
    }

    val tv = isTv()
    // Names and pictures, which modules rarely give.
    val infos by load("about:${showKey}") {
        if (show.isMovie) emptyList() else episodesOf(show.titleId, show.anilistId)
    }
    val about = (infos as? Load.Ready)?.value.orEmpty()
    var chosenSeason by rememberSaveable { mutableStateOf<Int?>(null) }
    val all = (episodes as? Load.Ready)?.value.orEmpty()
    val seasons = remember(all) { all.seasons() }
    // The one under way, until another is chosen.
    val season = chosenSeason ?: remember(all) { all.getOrNull(current(all))?.let { at -> seasons.indexOfFirst { at in it } } ?: 0 }
    val seasonChips = @Composable {
        if (seasons.size > 1) ChipRow(seasons.indices.toList(), season, { stringResource(R.string.episodes_season, it + 1) }) { chosenSeason = it }
    }
    val grid = @Composable { whole: List<EpisodeLink> ->
        val list = seasons.getOrNull(season) ?: whole
        val at = remember(list) { whole.getOrNull(current(whole))?.let { list.indexOf(it) }?.coerceAtLeast(0) ?: 0 }
        val seen = remember(list) { watchedEpisodes(whole, Core.library.watchedLinks(showKey).toSet()) { Core.library.isWatched(showKey, it) } }
        val edges = LocalEdges.current
        // Each season's episodes, by number.
        val known = remember(about, season) { about.filter { it.season == season + 1 }.associateBy { it.number.toDouble() } }
        val pictures = list.any { known[it.number]?.image != null }
        // The row the remote is on comes to the top, with nothing cut off above it.
        val pinned = with(LocalDensity.current) { Pinned(rowGap.toPx()) }
        CompositionLocalProvider(LocalBringIntoViewSpec provides if (tv && pictures) pinned else LocalBringIntoViewSpec.current) { key(season) { LazyVerticalGrid(
            // Names need more room than numbers.
            columns = GridCells.Adaptive(if (pictures) if (tv) 230.dp else 320.dp else if (tv && list.any { it.name() != null || known[it.number]?.name != null }) 260.dp else 150.dp),
            state = rememberLazyGridState(at),
            contentPadding = if (tv) PaddingValues(start = 12.dp, end = edges.end, top = if (pictures) rowGap else 40.dp, bottom = 40.dp) else PaddingValues(edges.start, 12.dp, edges.end, edges.bottom + 24.dp),
            horizontalArrangement = Arrangement.spacedBy(if (pictures) 20.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (!pictures) 10.dp else if (tv) rowGap else 16.dp),
        ) {
            itemsIndexed(list, key = { _, episode -> episode.href }) { i, episode ->
                val number = episode.number.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() }
                val watched = episode.href in seen
                val saved = Core.library.progress(showKey, episode.number.toInt())?.takeIf { it.episodeHref == episode.href && it.totalSeconds > 0 }
                val name = stringResource(R.string.episodes_number, number)
                val info = known[episode.number]
                val title = episode.name() ?: info?.name ?: show.title.takeIf { show.isMovie }
                val past = saved?.let { (it.watchedSeconds / it.totalSeconds).toFloat() }
                if (pictures) {
                    EpisodeCard(
                        name, title, info, show.image, watched, past, finding == episode.href, { DownloadMark(Downloads.episode(moduleId, episode.href)) },
                        Modifier.remembersFocus(episode.href, first = i == at),
                    ) { play(episode, downloadStream.takeIf { downloading }) }
                    return@itemsIndexed
                }
                Tile(
                    title ?: name,
                    { play(episode, downloadStream.takeIf { downloading }) },
                    Modifier.appear(i).remembersFocus(episode.href, first = i == at),
                    // Not disabled while looking: a remote would lose its place.
                    dim = watched,
                    note = name.takeIf { title != null && !show.isMovie },
                    progress = past,
                    trailing = {
                        DownloadMark(Downloads.episode(moduleId, episode.href))
                        Crossfade(finding == episode.href, label = "finding") { busy ->
                            when {
                                busy -> CircularProgressIndicator(Modifier.size(18.dp), LocalContentColor.current, strokeWidth = 2.dp)
                                watched -> Icon(Icons.Filled.Check, stringResource(R.string.episodes_watched), Modifier.size(18.dp))
                                else -> Icon(if (downloading) Icons.Filled.Add else Icons.Filled.PlayArrow, null, Modifier.size(18.dp), faint())
                            }
                        }
                    },
                )
            }
        } } }
    }
    val body = @Composable {
        LoadView(episodes, { TileBones() }) { list ->
            if (list.isEmpty()) EmptyView(Icons.Filled.Warning, stringResource(R.string.episodes_none)) else grid(list)
        }
    }
    if (tv) {
        val spot = show.artwork()
        Backdrop(spot, 0.3f)
        // The show stays in sight on the left while its episodes scroll.
        Row {
            Column(Modifier.width(300.dp).fillMaxHeight().padding(start = LocalEdges.current.start, end = 24.dp, top = 40.dp), Arrangement.spacedBy(16.dp)) {
                // The artwork behind says it already, where there is one.
                if (spot.picture == null) Cover(show.image, null, Modifier.width(150.dp).aspectRatio(2f / 3f).clip(posterShape))
                TitleMark(title, spot.logo, MaterialTheme.typography.headlineMedium, height = 110.dp, width = 228.dp, lines = 4)
                val count = (episodes as? Load.Ready)?.value?.size
                FactsLine(null, listOfNotNull(module.manifest.sourceName, count?.takeIf { !show.isMovie }?.let { pluralStringResource(R.plurals.detail_episodes, it, it) }), show.image)
                seasonChips()
                // The words line up with the rest, not their buttons' edges.
                Column(Modifier.offset(x = (-16).dp), Arrangement.spacedBy(4.dp)) {
                    DownloadChip(downloading) { downloading = it }
                    OtherModule(show, moduleId, open)
                }
            }
            Box(Modifier.weight(1f)) { body() }
        }
    } else {
        BoxWithConstraints { Artwork(show.artwork(), IntSize(constraints.maxWidth, constraints.maxHeight)) { 0.35f } }
        Column(Modifier.statusBarsPadding()) {
            TopBar(title) { DownloadChip(downloading) { downloading = it } }
            Box(Modifier.edges()) { seasonChips() }
            body()
        }
    }

    choices?.let { (streams, progress) ->
        StreamChoice(streams, { choices = null }) { stream ->
            choices = null
            find(progress.episodeHref.orEmpty()) { use(stream, progress) }
        }
    }
    failure?.let { FailureDialog(it, open) { failure = null } }
}

/** What its page showed before, else its poster. */
private fun ShowInfo.artwork(): Spot {
    val banner = anilistId?.let { Core.known<AnimeArtwork>("art:$it")?.background ?: Core.known<Media>("detail:$it")?.bannerImage } ?: titleId?.let { Core.known<Title>("title:$it")?.background }
    val logo = anilistId?.let { Core.known<AnimeArtwork>("art:$it")?.logo } ?: titleId?.let { Core.known<Title>("title:$it")?.logo }
    val tall = anilistId?.let { Core.known<AnimeArtwork>("art:$it")?.poster } ?: titleId?.let { Core.known<Title>("title:$it")?.spot()?.tall }
    return Spot(key(), title, picture = banner, poster = image, logo = logo, tall = tall)
}

/** The same show elsewhere, for when a module doesn't have it or doesn't play. */
@Composable
private fun OtherModule(show: ShowInfo, moduleId: String, open: (Screen) -> Unit) {
    if (show.anilistId == null && show.titleId == null) return
    FilterChip(false, { open(Screen.Watch(show, moduleId)) }, { Text(stringResource(R.string.title_other_module)) }, Modifier)
}

/** Above a row of episodes with pictures. */
private val rowGap = 28.dp

/** An episode with its picture and story, as on the iPad. Only the picture lights up, so the words stay readable. */
@Composable
private fun EpisodeCard(
    name: String, title: String?, info: EpisodeInfo?, stand: String?, watched: Boolean, progress: Float?, busy: Boolean,
    mark: @Composable () -> Unit, modifier: Modifier, click: () -> Unit,
) {
    // An episode still to come may have the address of a picture that isn't there yet.
    var gone by remember(info) { mutableStateOf(false) }
    val picture = info?.image?.takeIf { !gone } ?: stand
    val marks = @Composable {
        Row(Modifier.fillMaxSize().padding(10.dp), Arrangement.spacedBy(6.dp, Alignment.End)) {
            mark()
            if (watched) Icon(Icons.Filled.Check, stringResource(R.string.episodes_watched), Modifier.size(20.dp), Color.White)
        }
        if (busy) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)), Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp), Color.White, strokeWidth = 3.dp) }
    }
    if (!isTv()) {
        StillRow(picture, title ?: name, modifier.press().clip(posterShape).clickable(onClick = click), name.takeIf { title != null }, info?.overview, progress, watched, { gone = true }) { marks() }
        return
    }
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val scale = animateFloatAsState(if (focused) 1.05f else 1f, tween(160), label = "episode")
    Column {
        Box(modifier.fillMaxWidth().aspectRatio(16f / 9f).clickable(source, null, onClick = click).graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        }.clip(tileShape).then(if (focused) Modifier.border(3.dp, Color.White, tileShape) else Modifier)) {
            Cover(picture, null, Modifier.fillMaxSize().alpha(if (watched) 0.45f else 1f)) { gone = true }
            marks()
            if (progress != null) ProgressLine(progress, Modifier.align(Alignment.BottomCenter).padding(10.dp))
        }
        Text(name, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
        if (title != null) Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        info?.overview?.let { Text(it, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f), maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
}

/** Its title, unless that only says which one it is. */
private fun EpisodeLink.name() = title?.takeIf { !it.trim().matches(Regex("(?i)(episode|ep\\.?)?\\s*[0-9.]+")) }

/** An episode or a movie on its way, until the player takes over. */
@Composable
private fun Starting(show: ShowInfo, label: String?) = Box(Modifier.fillMaxSize(), Alignment.Center) {
    if (isTv()) Backdrop(show.artwork(), 0.35f) else BoxWithConstraints { Artwork(show.artwork(), IntSize(constraints.maxWidth, constraints.maxHeight)) { 0.35f } }
    Column(Modifier.padding(32.dp), Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally) {
        // A phone has it behind this already.
        if (isTv()) Cover(show.image, null, Modifier.width(150.dp).aspectRatio(2f / 3f).clip(posterShape))
        Text(show.title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(label ?: stringResource(R.string.title_starting), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** From the bottom on a phone, in reach of a thumb. A remote gets a panel, which keeps its focus in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StreamChoice(streams: List<StreamResult>, dismiss: () -> Unit, choose: (StreamResult) -> Unit) {
    val list = @Composable {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(streams) { i, stream ->
                // "NERO - SUB (Fast, High quality)": what is in the brackets is the small print.
                val label = stream.title ?: stringResource(R.string.streams_number, i + 1)
                val name = label.substringBefore(" (")
                val note = label.removePrefix(name).trim().removeSurrounding("(", ")")
                Tile(name, { choose(stream) }, Modifier.startsFocused(i == 0 && isTv()), note = note.ifEmpty { null })
            }
        }
    }
    if (isTv()) {
        SidePanel(stringResource(R.string.streams_choose), dismiss, list)
        return
    }
    ModalBottomSheet(dismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.streams_choose), style = MaterialTheme.typography.titleLarge)
            list()
        }
    }
}

/** What went wrong, and the way to a site's check when that's what is in the way. */
@Composable
fun FailureDialog(error: Throwable, open: (Screen) -> Unit, dismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        text = { Text(errorMessage(error)) },
        confirmButton = {
            if (error is SiteCheck) {
                TextButton(onClick = { open(Screen.SiteCheckPage(error.url)) }, modifier = Modifier) { Text(stringResource(R.string.check_open)) }
            } else {
                TextButton(onClick = dismiss, modifier = Modifier) { Text(stringResource(R.string.common_ok)) }
            }
        },
        dismissButton = if (error is SiteCheck) {
            { TextButton(onClick = dismiss, modifier = Modifier) { Text(stringResource(R.string.common_cancel)) } }
        } else null,
    )
}

/** The module found the episode but no stream for it. */
class NoStreams : Exception()

/** What is known about a show's episodes, blocking. */
fun episodesOf(titleId: String?, anilistId: Long?): List<EpisodeInfo> = when {
    titleId != null -> Core.cachedNow("title:$titleId") { titleDetails(TitleKind.SHOW, titleId) }.episodes
    anilistId != null -> artworkOf(anilistId)?.episodes.orEmpty()
    else -> emptyList()
}
