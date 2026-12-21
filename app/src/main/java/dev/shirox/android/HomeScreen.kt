package dev.shirox.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import android.util.Log
import dev.shirox.core.LibraryException
import dev.shirox.core.ReadingProgress
import dev.shirox.core.SearchItem
import dev.shirox.core.WatchProgress
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun HomeScreen(open: (Screen) -> Unit) {
    val feed by load("home") { Core.anilist.homeFeed() }
    val state = feed
    if (state is Load.Loading) {
        LoadView(state) {}
    } else {
        // What was downloaded or started stays in reach when AniList isn't.
        LazyColumn(Modifier.systemBarsPadding()) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.weight(1f))
                    // Icons, so they all fit on a narrow phone.
                    if (!Downloads.isEmpty()) {
                        FilledTonalIconButton(onClick = { open(Screen.Downloads) }, modifier = Modifier.focusRing()) { Icon(painterResource(R.drawable.ic_download), stringResource(R.string.downloads_title)) }
                        Spacer(Modifier.width(12.dp))
                    }
                    if (Account.current != null) {
                        FilledTonalIconButton(onClick = {
                            // Fetched again on each visit, since the lists also change elsewhere.
                            Account.forgetLists()
                            open(Screen.Library)
                        }, modifier = Modifier.focusRing()) { Icon(Icons.AutoMirrored.Filled.List, stringResource(R.string.library_title)) }
                        Spacer(Modifier.width(12.dp))
                    }
                    FilledTonalIconButton(onClick = { open(Screen.Settings) }, modifier = Modifier.focusRing()) { Icon(Icons.Filled.Settings, stringResource(R.string.settings_title)) }
                    Spacer(Modifier.width(12.dp))
                    FilledTonalIconButton(onClick = { open(Screen.Search) }, modifier = Modifier.focusRing()) { Icon(Icons.Filled.Search, stringResource(R.string.search_title)) }
                }
            }
            item { ContinueRow(open) }
            item { ReadingRow(open) }
            if (state is Load.Failed) item { ErrorView(state.error, state.retry) }
            (state as? Load.Ready)?.value?.let { home ->
                item { MediaRow(stringResource(R.string.home_trending), home.trending, open) }
                item { MediaRow(stringResource(R.string.home_this_season), home.seasonal, open) }
                item { MediaRow(stringResource(R.string.home_last_season), home.lastSeason, open) }
                item { MediaRow(stringResource(R.string.home_popular), home.popular, open) }
                item { MediaRow(stringResource(R.string.home_top_rated), home.topRated, open) }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

/** Shows started on a module, most recent first. Choosing one plays where it stopped, or the next episode. */
@Composable
private fun ContinueRow(open: (Screen) -> Unit) {
    // Read again each time Home comes back, so it reflects what was just watched.
    var all by remember { mutableStateOf(Core.library.continueWatching()) }
    var removing by remember { mutableStateOf<WatchProgress?>(null) }
    val items = all.filter { it.moduleId != null && it.detailHref != null }
    removing?.let { item ->
        RemoveDialog(stringResource(R.string.home_remove_from_continue, item.mediaTitle), stringResource(R.string.home_remove_from_continue_note), { removing = null }) {
            Core.library.remove(item.showKey)
            all = Core.library.continueWatching()
        }
    }
    if (items.isEmpty()) return
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(stringResource(R.string.home_continue_watching), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items, key = { it.showKey }) { item ->
                val show = ShowInfo(item.anilistId, item.mediaTitle, item.imageUrl, item.totalEpisodes, item.isAiring)
                Column(Modifier.width(120.dp)) {
                    MediaCard(item.mediaTitle, item.imageUrl, { open(Screen.Episodes(item.moduleId!!, item.detailHref!!, show, item)) }, onLongClick = { removing = item })
                    Text(
                        stringResource(R.string.episodes_number, item.episodeNumber.toString()),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        // Room for the card's title when focus makes it grow.
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    if (item.totalSeconds > 0) {
                        LinearProgressIndicator(progress = { (item.watchedSeconds / item.totalSeconds).toFloat() }, Modifier.fillMaxWidth().padding(top = 4.dp))
                    }
                }
            }
        }
    }
}

/** Manga started on a module, most recent first. Choosing one opens the page it was left on. */
@Composable
private fun ReadingRow(open: (Screen) -> Unit) {
    var items by remember { mutableStateOf(Core.library.continueReading()) }
    var removing by remember { mutableStateOf<ReadingProgress?>(null) }
    removing?.let { item ->
        RemoveDialog(stringResource(R.string.home_remove_from_reading, item.title), stringResource(R.string.home_remove_from_reading_note), { removing = null }) {
            Core.library.removeReading(item.moduleId, item.mangaHref)
            items = Core.library.continueReading()
        }
    }
    if (items.isEmpty()) return
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(stringResource(R.string.home_continue_reading), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items, key = { it.moduleId + it.mangaHref }) { item ->
                Column(Modifier.width(120.dp)) {
                    MediaCard(item.title, item.imageUrl, { open(Screen.Manga(item.moduleId, SearchItem(item.title, item.imageUrl.orEmpty(), item.mangaHref), resume = true)) }, onLongClick = { removing = item })
                    Text(item.chapterName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    LinearProgressIndicator(progress = { (item.page + 1f) / item.totalPages }, Modifier.fillMaxWidth().padding(top = 4.dp))
                }
            }
        }
    }
}

@Composable
fun RemoveDialog(title: String, note: String, dismiss: () -> Unit, remove: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = { Text(note) },
        confirmButton = {
            TextButton(onClick = {
                try {
                    remove()
                } catch (e: LibraryException) {
                    Log.w("Shirox", "Removing from Home failed", e)
                }
                dismiss()
            }, modifier = Modifier.focusRing()) { Text(stringResource(R.string.modules_remove)) }
        },
        dismissButton = { TextButton(onClick = dismiss, modifier = Modifier.focusRing()) { Text(stringResource(R.string.common_cancel)) } },
    )
}
