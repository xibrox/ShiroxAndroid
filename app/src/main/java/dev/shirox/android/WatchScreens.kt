package dev.shirox.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.shirox.core.SearchItem
import dev.shirox.core.StreamResult
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import dev.shirox.core.EpisodeLink
import dev.shirox.core.WatchProgress
import dev.shirox.core.libraryShowKey
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Picks a module and finds the show on it, starting from the AniList title. */
@Composable
fun WatchScreen(show: ShowInfo, open: (Screen) -> Unit) {
    Column(Modifier.systemBarsPadding()) {
        ModuleSearch(manga = false, show.title, open) { module, item -> open(Screen.Episodes(module.id, item.href, show)) }
    }
}

/** A choice of the installed video or manga modules, and a search on the one chosen. */
@Composable
fun ModuleSearch(manga: Boolean, start: String, open: (Screen) -> Unit, choose: (InstalledModule, SearchItem) -> Unit) {
    val modules = remember { Modules.list().filter { it.isManga == manga } }
    if (modules.isEmpty()) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(if (manga) R.string.manga_no_modules else R.string.watch_no_modules), style = MaterialTheme.typography.bodyLarge)
            Button(onClick = { open(Screen.ModuleList) }, modifier = Modifier.padding(top = 16.dp).focusRing()) {
                Text(stringResource(R.string.modules_title))
            }
        }
        return
    }
    var moduleId by rememberSaveable { mutableStateOf(modules.first().id) }
    val module = modules.firstOrNull { it.id == moduleId } ?: modules.first()
    var text by rememberSaveable { mutableStateOf(start) }
    var query by rememberSaveable { mutableStateOf(start) }

    Column {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            modules.forEach { m ->
                FilterChip(
                    selected = m.id == module.id,
                    onClick = { moduleId = m.id },
                    label = { Text(m.manifest.sourceName) },
                    modifier = Modifier.focusRing(RoundedCornerShape(8.dp)),
                )
            }
        }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = if (manga) { { Text(stringResource(R.string.search_placeholder_manga)) } } else null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { query = text.trim() }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        if (query.isEmpty()) return@Column
        val results by load("msearch:${module.id}:$query") {
            Modules.ask(module) { m -> (if (manga) m.mangaSearch(query) else m.search(query)).filter { it.href.isNotEmpty() }.distinctBy { it.href } }
        }
        LoadView(results) { items ->
            if (items.isEmpty()) {
                Box(Modifier.fillMaxSize(), Alignment.Center) { Text(stringResource(R.string.search_no_results, query)) }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(120.dp),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(items, key = { it.href }) { item ->
                        MediaCard(item.title, item.image.ifEmpty { null }, { choose(module, item) })
                    }
                }
            }
        }
    }
}

/** A show's episodes on one module; choosing one finds its streams and plays. */
@Composable
fun EpisodesScreen(moduleId: String, href: String, show: ShowInfo, resume: WatchProgress?, open: (Screen) -> Unit) {
    val title = show.title
    val module = remember { Modules.list().firstOrNull { it.id == moduleId } } ?: return
    val showKey = remember { libraryShowKey(show.anilistId, moduleId, href) }
    val episodes by load("episodes:$moduleId:$href") {
        Modules.ask(module) { it.episodes(href) }
    }
    val scope = rememberCoroutineScope()
    var finding by remember { mutableStateOf(false) }
    var choices by remember { mutableStateOf<Pair<List<StreamResult>, WatchProgress>?>(null) }
    var failure by remember { mutableStateOf<Throwable?>(null) }

    var downloading by rememberSaveable { mutableStateOf(false) }
    // The stream chosen for one download serves the ones after it.
    var downloadStream by rememberSaveable { mutableStateOf<String?>(null) }

    /** Runs [work] with the spinner up, and shows what goes wrong. */
    fun find(work: suspend () -> Unit) {
        finding = true
        scope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Shirox", "Finding or downloading a stream failed", e)
                failure = e
            } finally {
                finding = false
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
        if (finding) return
        val kept = Downloads.episode(moduleId, episode.href)
        if (downloading && kept != null) return
        if (kept?.done == true) return open(Downloads.screen(kept))
        val number = episode.number.toInt()
        // An episode left part way resumes where it stopped.
        val saved = Core.library.progress(showKey, number)?.takeIf { it.episodeHref == episode.href }
        val progress = WatchProgress(
            showKey = showKey, mediaTitle = title, imageUrl = show.image, anilistId = show.anilistId,
            moduleId = moduleId, detailHref = href, episodeNumber = number, episodeHref = episode.href,
            streamTitle = null, watchedSeconds = saved?.watchedSeconds ?: 0.0, totalSeconds = saved?.totalSeconds ?: 0.0,
            totalEpisodes = show.totalEpisodes, isAiring = show.airing, updatedAt = 0,
        )
        find {
            // Not cached: stream URLs expire.
            val streams = withContext(Dispatchers.IO) { Modules.ask(module) { it.streams(episode.href) } }
            val preferred = streams.firstOrNull { preferredStream != null && it.title == preferredStream }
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
    LaunchedEffect(episodes) {
        // One that was downloaded needs neither the list nor a network.
        val kept = resume?.takeIf { !resumed }?.let { Downloads.ready(showKey, it.episodeNumber) }
        if (kept != null) {
            resumed = true
            open(Downloads.screen(kept))
        }
        val list = (episodes as? Load.Ready)?.value ?: return@LaunchedEffect
        if (resumed) return@LaunchedEffect
        resumed = true
        list.firstOrNull { it.number.toInt() == resume?.episodeNumber }?.let { play(it, resume?.streamTitle) }
    }

    Column(Modifier.systemBarsPadding()) {
        Row(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleLarge)
            DownloadChip(downloading) { downloading = it }
        }
        LoadView(episodes) { list ->
            if (list.isEmpty()) {
                Box(Modifier.fillMaxSize(), Alignment.Center) { Text(stringResource(R.string.episodes_none)) }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(150.dp),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(list, key = { it.href }) { episode ->
                        val number = episode.number.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() }
                        val watched = Core.library.isWatched(showKey, episode.number.toInt())
                        val saved = Core.library.progress(showKey, episode.number.toInt())?.takeIf { it.episodeHref == episode.href && it.totalSeconds > 0 }
                        OutlinedButton(onClick = { play(episode, downloadStream.takeIf { downloading }) }, enabled = !finding || downloading, modifier = Modifier.focusRing()) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    DownloadMark(Downloads.episode(moduleId, episode.href))
                                    if (watched) Icon(Icons.Filled.Check, stringResource(R.string.episodes_watched), Modifier.size(16.dp).padding(end = 4.dp))
                                    Text(episode.title ?: stringResource(R.string.episodes_number, number), maxLines = 1)
                                }
                                saved?.let { LinearProgressIndicator(progress = { (it.watchedSeconds / it.totalSeconds).toFloat() }, Modifier.fillMaxWidth().padding(top = 4.dp)) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (finding) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
    }
    choices?.let { (streams, progress) ->
        AlertDialog(
            onDismissRequest = { choices = null },
            title = { Text(stringResource(R.string.streams_choose)) },
            text = {
                LazyColumn {
                    items(streams.size) { i ->
                        val stream = streams[i]
                        TextButton(onClick = { choices = null; find { use(stream, progress) } }, modifier = Modifier.fillMaxWidth().focusRing()) {
                            Text(stream.title ?: stringResource(R.string.streams_number, i + 1))
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { choices = null }, modifier = Modifier.focusRing()) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    failure?.let { FailureDialog(it, open) { failure = null } }
}

/** What went wrong, and the way to a site's check when that's what is in the way. */
@Composable
fun FailureDialog(error: Throwable, open: (Screen) -> Unit, dismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        text = { Text(errorMessage(error)) },
        confirmButton = {
            if (error is SiteCheck) {
                TextButton(onClick = { open(Screen.SiteCheckPage(error.url)) }, modifier = Modifier.focusRing()) { Text(stringResource(R.string.check_open)) }
            } else {
                TextButton(onClick = dismiss, modifier = Modifier.focusRing()) { Text(stringResource(R.string.common_ok)) }
            }
        },
        dismissButton = if (error is SiteCheck) {
            { TextButton(onClick = dismiss, modifier = Modifier.focusRing()) { Text(stringResource(R.string.common_cancel)) } }
        } else null,
    )
}

/** The module found the episode but no stream for it. */
class NoStreams : Exception()
