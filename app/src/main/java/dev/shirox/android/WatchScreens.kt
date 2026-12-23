package dev.shirox.android

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.shirox.core.EpisodeLink
import dev.shirox.core.Media
import dev.shirox.core.SearchItem
import dev.shirox.core.StreamResult
import dev.shirox.core.WatchProgress
import dev.shirox.core.libraryShowKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Picks a module and finds the show on it, starting from the AniList title. */
@Composable
fun WatchScreen(show: ShowInfo, open: (Screen) -> Unit) {
    Column(Modifier.systemBarsPadding()) {
        TopBar(show.title)
        ModuleSearch(manga = false, show.title, open) { module, item -> open(Screen.Episodes(module.id, item.href, show)) }
    }
}

/** A choice of the installed video or manga modules, and a search on the one chosen. */
@Composable
fun ModuleSearch(manga: Boolean, start: String, open: (Screen) -> Unit, choose: (InstalledModule, SearchItem) -> Unit) {
    val modules = remember { Modules.list().filter { it.isManga == manga } }
    if (modules.isEmpty()) {
        EmptyView(Icons.Filled.Add, stringResource(if (manga) R.string.manga_no_modules else R.string.watch_no_modules), stringResource(R.string.modules_title)) { open(Screen.ModuleList()) }
        return
    }
    var moduleId by rememberSaveable { mutableStateOf(modules.first().id) }
    val module = modules.firstOrNull { it.id == moduleId } ?: modules.first()
    var text by rememberSaveable { mutableStateOf(start) }
    var query by rememberSaveable { mutableStateOf(start) }

    Column {
        Row(Modifier.horizontalScroll(rememberScrollState()).edges(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            modules.forEach { m ->
                FilterChip(
                    selected = m.id == module.id,
                    onClick = { moduleId = m.id },
                    label = { Text(m.manifest.sourceName) },
                    modifier = Modifier,
                )
            }
        }
        // Searched already: a remote starts on what was found.
        SearchField(text, { text = it }, if (manga) R.string.search_placeholder_manga else R.string.search_placeholder, first = start.isEmpty()) { query = text.trim() }
        if (query.isEmpty()) return@Column
        val results by load("msearch:${module.id}:$query") {
            Modules.ask(module) { m -> (if (manga) m.mangaSearch(query) else m.search(query)).filter { it.href.isNotEmpty() }.distinctBy { it.href } }
        }
        LoadView(results, { PosterBones() }) { items ->
            if (items.isEmpty()) {
                EmptyView(Icons.Filled.Search, stringResource(R.string.search_no_results, query))
            } else {
                PosterGrid {
                    itemsIndexed(items, key = { _, item -> item.href }) { i, item ->
                        MediaCard(item.title, item.image.ifEmpty { null }, { choose(module, item) }, Modifier.appear(i), hero = "found:${module.id}${item.href}", first = i == 0)
                    }
                }
            }
        }
    }
}

/** 12.5 is an extra after 12, not episode 12. */
fun EpisodeLink.isExtra() = number % 1.0 != 0.0

/** Where [progress] is in the list: that very episode, else the one with its number. */
fun List<EpisodeLink>.indexOf(progress: WatchProgress): Int =
    indexOfFirst { it.href == progress.episodeHref }.takeIf { it >= 0 } ?: indexOfFirst { it.number == progress.episodeNumber.toDouble() }

/**
 * The hrefs of the episodes watched: in this list, or by number in another module's. A number says
 * nothing when the list has it twice, as one with several seasons does.
 */
fun watchedEpisodes(list: List<EpisodeLink>, links: Set<String>, byNumber: (Int) -> Boolean): Set<String> {
    val times = list.groupingBy { it.number }.eachCount()
    return list.filter { it.href in links || !it.isExtra() && times[it.number] == 1 && byNumber(it.number.toInt()) }.map { it.href }.toSet()
}

/** A show's episodes on one module; choosing one finds its streams and plays. */
@Composable
fun EpisodesScreen(moduleId: String, href: String, show: ShowInfo, resume: WatchProgress?, open: (Screen) -> Unit) {
    val title = show.title
    val module = remember { Modules.list().firstOrNull { it.id == moduleId } } ?: return
    val showKey = remember { libraryShowKey(show.anilistId, moduleId, href) }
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
        val progress = WatchProgress(
            showKey = showKey, mediaTitle = title, imageUrl = show.image, anilistId = show.anilistId,
            moduleId = moduleId, detailHref = href, episodeNumber = number, isExtra = episode.isExtra(), episodeHref = episode.href,
            streamTitle = null, watchedSeconds = saved?.watchedSeconds ?: 0.0, totalSeconds = saved?.totalSeconds ?: 0.0,
            totalEpisodes = show.totalEpisodes, isAiring = show.airing, updatedAt = 0,
        )
        find(episode.href) {
            // Not cached: stream URLs expire.
            val streams = withContext(Dispatchers.IO) { Modules.ask(module) { it.streams(episode.href) } }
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
    var resumed by rememberSaveable { mutableStateOf(resume == null) }
    // Until it plays, all there is to see is which episode is on its way.
    var starting by remember { mutableStateOf(!resumed) }
    LaunchedEffect(episodes) {
        // One that was downloaded needs neither the list nor a network.
        val kept = resume?.takeIf { !resumed }?.let { r ->
            r.episodeHref?.let { Downloads.episode(moduleId, it) }?.takeIf { it.done } ?: if (r.isExtra) null else Downloads.ready(showKey, r.episodeNumber)
        }
        if (kept != null) {
            resumed = true
            open(Downloads.screen(kept))
        }
        if (episodes is Load.Failed) starting = false
        val list = (episodes as? Load.Ready)?.value ?: return@LaunchedEffect
        if (resumed) return@LaunchedEffect
        resumed = true
        resume?.let { list.getOrNull(list.indexOf(it)) }?.let { play(it, resume?.streamTitle) }
        // Over with the search, whether it found the stream, several, or none.
        search?.join()
        starting = false
    }
    if (starting && resume != null) {
        BackHandler {
            resumed = true
            search?.cancel()
            starting = false
        }
        Starting(show, resume.episodeNumber)
        return
    }

    // Where to go on: the episode under way, or the first of them.
    fun current(list: List<EpisodeLink>): Int {
        val at = resume ?: Core.library.continueWatching().firstOrNull { it.showKey == showKey } ?: return 0
        return list.indexOf(at).coerceAtLeast(0)
    }

    val tv = isTv()
    val grid = @Composable { list: List<EpisodeLink> ->
        val at = remember(list) { current(list) }
        val seen = remember(list) { watchedEpisodes(list, Core.library.watchedLinks(showKey).toSet()) { Core.library.isWatched(showKey, it) } }
        val edges = LocalEdges.current
        LazyVerticalGrid(
            // Names need more room than numbers.
            columns = GridCells.Adaptive(if (tv && list.any { it.name() != null }) 260.dp else 150.dp),
            state = rememberLazyGridState(at),
            contentPadding = if (tv) PaddingValues(start = 12.dp, end = edges.end, top = 40.dp, bottom = 40.dp) else PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(list, key = { _, episode -> episode.href }) { i, episode ->
                val number = episode.number.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() }
                val watched = episode.href in seen
                val saved = Core.library.progress(showKey, episode.number.toInt())?.takeIf { it.episodeHref == episode.href && it.totalSeconds > 0 }
                val name = stringResource(R.string.episodes_number, number)
                val title = episode.name()
                Tile(
                    title ?: name,
                    { play(episode, downloadStream.takeIf { downloading }) },
                    Modifier.appear(i).remembersFocus(episode.href, first = i == at),
                    // Not disabled while looking: a remote would lose its place.
                    dim = watched,
                    note = name.takeIf { title != null },
                    progress = saved?.let { (it.watchedSeconds / it.totalSeconds).toFloat() },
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
        }
    }
    val body = @Composable {
        LoadView(episodes, { TileBones() }) { list ->
            if (list.isEmpty()) EmptyView(Icons.Filled.Warning, stringResource(R.string.episodes_none)) else grid(list)
        }
    }
    if (tv) {
        Backdrop(show.artwork(), 0.3f)
        // The show stays in sight on the left while its episodes scroll.
        Row {
            Column(Modifier.width(300.dp).fillMaxHeight().padding(start = LocalEdges.current.start, end = 20.dp, top = 40.dp), Arrangement.spacedBy(14.dp)) {
                Cover(show.image, null, Modifier.width(150.dp).aspectRatio(2f / 3f).clip(posterShape))
                Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                val count = (episodes as? Load.Ready)?.value?.size
                Text(
                    listOfNotNull(module.manifest.sourceName, count?.let { pluralStringResource(R.plurals.detail_episodes, it, it) }).joinToString("  ·  "),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                )
                DownloadChip(downloading) { downloading = it }
            }
            Box(Modifier.weight(1f)) { body() }
        }
    } else {
        Column(Modifier.systemBarsPadding()) {
            TopBar(title) { DownloadChip(downloading) { downloading = it } }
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

/** The banner when the show's page was open before, else its cover. */
private fun ShowInfo.artwork() = anilistId?.let { Core.known<Media>("detail:$it") }?.bannerImage ?: image

/** Its title, unless that only says which one it is. */
private fun EpisodeLink.name() = title?.takeIf { !it.trim().matches(Regex("(?i)(episode|ep\\.?)?\\s*[0-9.]+")) }

/** An episode on its way: the show and which one, until the player takes over. */
@Composable
private fun Starting(show: ShowInfo, episode: Int) = Box(Modifier.fillMaxSize(), Alignment.Center) {
    if (isTv()) Backdrop(show.artwork(), 0.35f)
    Column(Modifier.padding(32.dp), Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally) {
        Cover(show.image, null, Modifier.width(150.dp).aspectRatio(2f / 3f).clip(posterShape))
        Text(show.title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(stringResource(R.string.episodes_number, episode.toString()), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
