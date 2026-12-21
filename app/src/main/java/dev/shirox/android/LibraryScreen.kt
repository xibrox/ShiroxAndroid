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

/** "7 / 12", or just "7" while the episode count isn't known. */
@Composable
fun progressLabel(progress: Int, episodes: Int?): String =
    episodes?.let { stringResource(R.string.library_progress, progress, it) } ?: progress.toString()

/** The signed-in user's AniList anime list, one status at a time. */
@Composable
fun LibraryScreen(open: (Screen) -> Unit) {
    val list by load(Account.LIST) { Account.animeList() }
    var chosen by rememberSaveable { mutableStateOf(ListStatus.CURRENT) }
    LoadView(list) { entries ->
        val statuses = statusNames.keys.filter { s -> entries.any { it.status == s } }
        if (statuses.isEmpty()) {
            Box(Modifier.fillMaxSize(), Alignment.Center) { Text(stringResource(R.string.library_empty)) }
            return@LoadView
        }
        val status = chosen.takeIf { it in statuses } ?: statuses.first()
        Column(Modifier.systemBarsPadding()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                statuses.forEach { s ->
                    FilterChip(
                        selected = s == status,
                        onClick = { chosen = s },
                        label = { Text(stringResource(statusNames.getValue(s))) },
                        modifier = Modifier.focusRing(RoundedCornerShape(8.dp)),
                    )
                }
            }
            // Each status scrolls on its own, so switching starts at the top.
            val grid = key(status) { rememberLazyGridState() }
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
                        MediaCard(media.title.display(), media.coverExtraLarge ?: media.coverLarge, { open(Screen.Detail(media.id)) })
                        Text(
                            progressLabel(entry.progress, media.episodes),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }
}
