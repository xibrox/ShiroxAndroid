package dev.shirox.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.shirox.core.Title
import dev.shirox.core.TitleKind
import dev.shirox.core.TitleRow
import dev.shirox.core.TitleRowKind
import dev.shirox.core.WatchProgress
import dev.shirox.core.titleDetails
import dev.shirox.core.titlesHome

fun Title.show() = ShowInfo(null, name, poster, null, airing, id, tmdbId, kind == TitleKind.MOVIE)

fun WatchProgress.titleKind() = if (isMovie) TitleKind.MOVIE else TitleKind.SHOW

/** The movies or shows people watch now, by genre. A TV has a page for each; a phone shows them before a search. */
@Composable
fun TitlesList(kind: TitleKind, open: (Screen) -> Unit) {
    val state by load("titles:$kind") { titlesHome(kind) }
    LoadView(state, { Column { repeat(3) { RowBones() } } }) { rows ->
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) { items(rows, key = { it.kind.name }) { TitleRowView(it, open) } }
    }
}

@Composable
fun TitleRowView(row: TitleRow, open: (Screen) -> Unit) = PosterRow(
    stringResource(
        when (row.kind) {
            TitleRowKind.POPULAR -> R.string.titles_popular
            TitleRowKind.NEW -> R.string.titles_new
            TitleRowKind.ACTION -> R.string.titles_action
            TitleRowKind.COMEDY -> R.string.titles_comedy
            TitleRowKind.DRAMA -> R.string.titles_drama
            TitleRowKind.SCI_FI -> R.string.titles_scifi
            TitleRowKind.ANIMATION -> R.string.titles_animation
            TitleRowKind.HORROR -> R.string.titles_horror
            TitleRowKind.CRIME -> R.string.titles_crime
        },
    ),
) {
    itemsIndexed(row.titles, key = { _, t -> t.id }) { _, title -> TitleCard(title, row.kind.name, open, Modifier.width(posterWidth)) }
}

@Composable
fun TitleCard(title: Title, from: String, open: (Screen) -> Unit, modifier: Modifier = Modifier, first: Boolean = false) {
    val hero = "$from:${title.id}"
    val spot = LocalSpot.current
    MediaCard(title.name, title.poster, { open(Screen.TitlePage(title.kind, title.id, title.name, title.poster, hero)) }, modifier, hero, first = first, onFocus = { spot(title.spot(hero = hero)) })
}

/** A movie's or show's page. */
@Composable
fun TitleScreen(screen: Screen.TitlePage, open: (Screen) -> Unit) {
    val state by load("title:${screen.id}") { titleDetails(screen.kind, screen.id) }
    val title = (state as? Load.Ready)?.value
    if (isTv()) {
        TvPage(title?.spot() ?: Spot("imdb:${screen.id}", screen.name), {
            when (val it = state) {
                Load.Loading -> DetailBones()
                is Load.Failed -> Box(Modifier.height(200.dp)) { ErrorView(it.error, it.retry) }
                is Load.Ready -> {
                    SpotLine(it.value.spot(seasonsNote(it.value)), genres = false)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { WatchButtons(it.value.show(), open) }
                    GenreChips(it.value.genres)
                    it.value.description?.let { text -> TvSynopsis(it.value.name, text) }
                }
            }
        })
        return
    }
    Box {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().height(260.dp)) {
                Cover(title?.background ?: screen.poster, null, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.4f), 0.4f to Color.Transparent, 1f to Color.Black)))
            }
            Column(Modifier.offset(y = (-72).dp).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Bottom) {
                    Cover(screen.poster, screen.name, Modifier.width(124.dp).aspectRatio(2f / 3f).shared(screen.hero, posterShape).clip(posterShape))
                    Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
                        Text(screen.name, style = MaterialTheme.typography.headlineMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        if (title != null) SpotLine(title.spot(), genres = false)
                    }
                }
                when (val it = state) {
                    Load.Loading -> DetailBones()
                    is Load.Failed -> Box(Modifier.height(320.dp)) { ErrorView(it.error, it.retry) }
                    is Load.Ready -> {
                        WatchButtons(it.value.show(), open, Modifier.fillMaxWidth())
                        GenreChips(it.value.genres)
                        it.value.description?.let { text -> Synopsis(text) }
                    }
                }
            }
        }
        BackButton(Modifier.statusBarsPadding().padding(12.dp))
    }
}

@Composable
private fun seasonsNote(title: Title): String? = title.episodes.maxOfOrNull { it.season }?.let { pluralStringResource(R.plurals.title_seasons, it, it) }

/** Going on where it was left, or finding it on a module. */
@Composable
fun WatchButtons(show: ShowInfo, open: (Screen) -> Unit, modifier: Modifier = Modifier) {
    val key = show.key()
    val started = remember { Core.library.continueWatching().firstOrNull { it.showKey == key && it.moduleId != null && it.detailHref != null } }
    if (started == null) {
        Button({ open(Screen.Watch(show)) }, modifier.remembersFocus("watch", first = true), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)) {
            Icon(Icons.Filled.PlayArrow, null)
            Text(stringResource(R.string.detail_watch), Modifier.padding(start = 6.dp))
        }
        return
    }
    Button({ open(Screen.Episodes(started.moduleId!!, started.detailHref!!, show, started)) }, modifier.remembersFocus("continue", first = true), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)) {
        Icon(Icons.Filled.PlayArrow, null)
        val label = if (started.isMovie) stringResource(R.string.title_continue) else if (started.season == null) stringResource(R.string.detail_continue, started.episodeNumber) else stringResource(R.string.title_continue_episode, started.label().orEmpty())
        Text(label, Modifier.padding(start = 6.dp))
    }
    if (!started.isMovie) OutlinedButton({ open(Screen.Episodes(started.moduleId!!, started.detailHref!!, show)) }, modifier.remembersFocus("episodes")) { Text(stringResource(R.string.detail_all_episodes)) }
    // A module that stopped working isn't the end of it.
    else OutlinedButton({ open(Screen.Watch(show, started.moduleId)) }, modifier.remembersFocus("elsewhere")) { Text(stringResource(R.string.title_other_module)) }
}

/** "Episode 3", "S2 · Episode 3", or nothing for a movie. */
@Composable
fun WatchProgress.label(): String? {
    if (isMovie) return null
    val episode = stringResource(R.string.episodes_number, episodeNumber.toString())
    return season?.let { stringResource(R.string.episodes_in_season, it, episode) } ?: episode
}
