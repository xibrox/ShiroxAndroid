package dev.shirox.android

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.shirox.core.ListEntry
import dev.shirox.core.ListStatus

/** In the order the chips show. */
val statusNames = linkedMapOf(
    ListStatus.CURRENT to R.string.library_watching,
    ListStatus.REPEATING to R.string.library_rewatching,
    ListStatus.PLANNING to R.string.library_planning,
    ListStatus.COMPLETED to R.string.library_completed,
    ListStatus.PAUSED to R.string.library_paused,
    ListStatus.DROPPED to R.string.library_dropped,
)

/** "7 / 12", or just "7" while the total isn't known. */
@Composable
fun progressLabel(progress: Int, total: Int?): String =
    total?.let { stringResource(R.string.library_progress, progress, it) } ?: progress.toString()

/** Manga is read, not watched. */
private fun statusName(status: ListStatus, manga: Boolean) = when {
    manga && status == ListStatus.CURRENT -> R.string.library_reading
    manga && status == ListStatus.REPEATING -> R.string.library_rereading
    else -> statusNames.getValue(status)
}

/** The signed-in user's AniList anime or manga list, one status at a time. */
@Composable
fun LibraryScreen(open: (Screen) -> Unit) {
    var manga by rememberSaveable { mutableStateOf(false) }
    val list by load(Account.listKey(manga)) { Account.list(manga) }
    var chosen by rememberSaveable { mutableStateOf(ListStatus.CURRENT) }
    Column(Modifier.systemBarsPadding()) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp), Arrangement.spacedBy(8.dp)) {
            for ((label, isManga) in listOf(R.string.search_anime to false, R.string.search_manga to true)) {
                FilterChip(manga == isManga, { manga = isManga }, { Text(stringResource(label)) }, Modifier.focusRing(RoundedCornerShape(8.dp)))
            }
        }
        LoadView(list) { entries -> Entries(entries, manga, chosen, { chosen = it }, open) }
    }
}

@Composable
private fun Entries(entries: List<ListEntry>, manga: Boolean, chosen: ListStatus, choose: (ListStatus) -> Unit, open: (Screen) -> Unit) {
    val statuses = statusNames.keys.filter { s -> entries.any { it.status == s } }
    if (statuses.isEmpty()) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { Text(stringResource(if (manga) R.string.library_empty_manga else R.string.library_empty)) }
        return
    }
    val status = chosen.takeIf { it in statuses } ?: statuses.first()
    Column {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            statuses.forEach { s ->
                FilterChip(
                    selected = s == status,
                    onClick = { choose(s) },
                    label = { Text(stringResource(statusName(s, manga))) },
                    modifier = Modifier.focusRing(RoundedCornerShape(8.dp)),
                )
            }
        }
        // Each list and status scrolls on its own, so switching starts at the top.
        val grid = key(manga, status) { rememberLazyGridState() }
        LazyVerticalGrid(
            state = grid,
            columns = GridCells.Adaptive(120.dp),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(entries.filter { it.status == status }, key = { it.media.id }) { entry ->
                val media = entry.media
                Column {
                    MediaCard(media.title.display(), media.coverExtraLarge ?: media.coverLarge, {
                        open(if (manga) mangaOf(media) ?: Screen.FindManga(media) else Screen.Detail(media.id))
                    })
                    Text(
                        progressLabel(entry.progress, if (manga) media.chapters else media.episodes),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}
