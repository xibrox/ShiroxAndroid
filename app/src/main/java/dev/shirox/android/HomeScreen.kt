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
import dev.shirox.core.WatchProgress
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable
fun HomeScreen(open: (Screen) -> Unit) {
    val feed by load("home") { Core.anilist.homeFeed() }
    LoadView(feed) { home ->
        LazyColumn(Modifier.systemBarsPadding()) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.weight(1f))
                    // Icons, so all three fit on a narrow phone.
                    if (Account.current != null) {
                        FilledTonalIconButton(onClick = {
                            // Fetched again on each visit, since the list also changes elsewhere.
                            Core.forget(Account.LIST)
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
            item { MediaRow(stringResource(R.string.home_trending), home.trending, open) }
            item { MediaRow(stringResource(R.string.home_this_season), home.seasonal, open) }
            item { MediaRow(stringResource(R.string.home_last_season), home.lastSeason, open) }
            item { MediaRow(stringResource(R.string.home_popular), home.popular, open) }
            item { MediaRow(stringResource(R.string.home_top_rated), home.topRated, open) }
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
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.home_remove_from_continue, item.mediaTitle)) },
            text = { Text(stringResource(R.string.home_remove_from_continue_note)) },
            confirmButton = {
                TextButton(onClick = {
                    try {
                        Core.library.remove(item.showKey)
                    } catch (e: LibraryException) {
                        Log.w("Shirox", "Removing from Continue Watching failed", e)
                    }
                    all = Core.library.continueWatching()
                    removing = null
                }, modifier = Modifier.focusRing()) { Text(stringResource(R.string.modules_remove)) }
            },
            dismissButton = { TextButton(onClick = { removing = null }, modifier = Modifier.focusRing()) { Text(stringResource(R.string.common_cancel)) } },
        )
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
