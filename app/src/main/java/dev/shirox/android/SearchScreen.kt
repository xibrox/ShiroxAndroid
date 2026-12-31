package dev.shirox.android

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.shirox.core.TitleKind
import dev.shirox.core.titlesHome
import dev.shirox.core.titlesSearch
import kotlinx.coroutines.delay

private enum class Kind(val label: Int) { ANIME(R.string.search_anime), MOVIES(R.string.titles_movies), SHOWS(R.string.titles_shows), MANGA(R.string.search_manga), LIVE(R.string.modules_live) }

@Composable
fun SearchScreen(open: (Screen) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    // The query actually sent: typing waits for a pause so each key press isn't a request.
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(text) {
        delay(450)
        query = text.trim()
    }
    val field = remember { FocusRequester() }
    var kind by rememberSaveable { mutableStateOf(Kind.ANIME) }
    val live = remember { Modules.list(ModuleKind.LIVE).isNotEmpty() }
    // Coming back to results, the keyboard would cover them.
    val tv = isTv()
    LaunchedEffect(Unit) { if (!tv && kind == Kind.ANIME && text.isEmpty()) field.requestFocus() }

    // The first poster of what is shown, whose colours a TV puts behind it all.
    var ground by rememberSaveable { mutableStateOf<String?>(null) }
    if (tv) Ground(ground)
    Column(Modifier.systemBarsPadding()) {
        // The menu next to it says where this is.
        if (tv) Spacer(Modifier.height(36.dp)) else TopBar(stringResource(R.string.search_title), back = false)
        Row(Modifier.horizontalScroll(rememberScrollState()).edges(), Arrangement.spacedBy(8.dp)) {
            for (each in Kind.entries) if (each != Kind.LIVE || live) FilterChip(each == kind, { kind = each }, { Text(stringResource(each.label)) }, Modifier)
        }
        // Those have a catalogue; manga and channels are searched on the modules they come from.
        if (kind == Kind.MANGA || kind == Kind.LIVE) {
            Spacer(Modifier.height(10.dp))
            if (kind == Kind.MANGA) ModuleSearch(ModuleKind.MANGA, "", open) { module, item -> open(Screen.Manga(module.id, item)) }
            else ModuleSearch(ModuleKind.LIVE, "", open) { module, item -> open(Screen.Episodes(module.id, item.href, ShowInfo(null, item.title, item.image, null, true, isMovie = true))) }
            return@Column
        }
        val titles = when (kind) {
            Kind.MOVIES -> TitleKind.MOVIE
            Kind.SHOWS -> TitleKind.SHOW
            else -> null
        }
        SearchField(text, { text = it }, if (titles == null) R.string.search_placeholder else R.string.search_placeholder_titles, Modifier.focusRequester(field)) { query = text.trim() }
        when {
            // What people watch now, until something is asked for.
            query.isEmpty() -> if (tv) {
                if (titles == null) {
                    val home by load("home", keepTrying = true) { Core.anilist.homeFeed() }
                    Results(home.map { (it.trending + it.popular).distinctBy { m -> m.id } }, query, { ground = it.firstOrNull()?.coverLarge }) { media ->
                        itemsIndexed(media, key = { _, m -> m.id }) { _, m -> MediaCard(m, "search", open) }
                    }
                } else {
                    val rows by load("titles:$titles", keepTrying = true) { titlesHome(titles) }
                    Results(rows.map { it.flatMap { row -> row.titles.take(12) }.distinctBy { t -> t.id } }, query, { ground = it.firstOrNull()?.poster }) { found ->
                        itemsIndexed(found, key = { _, t -> t.id }) { _, t -> TitleCard(t, "search", open) }
                    }
                }
            } else if (titles != null) TitlesList(titles, open)
            titles == null -> {
                val results by load("search:$query") { Core.anilist.search(query) }
                Results(results, query, { ground = it.firstOrNull()?.coverLarge }) { media ->
                    itemsIndexed(media, key = { _, m -> m.id }) { i, m -> MediaCard(m, "search", open, Modifier.appear(i)) }
                }
            }
            else -> {
                val results by load("search:$titles:$query") { titlesSearch(titles, query) }
                Results(results, query, { ground = it.firstOrNull()?.poster }) { found ->
                    itemsIndexed(found, key = { _, t -> t.id }) { i, t -> TitleCard(t, "search", open, Modifier.appear(i)) }
                }
            }
        }
    }
}

private fun <A, B> Load<A>.map(change: (A) -> B): Load<B> = when (this) {
    Load.Loading -> Load.Loading
    is Load.Failed -> this
    is Load.Ready -> Load.Ready(change(value))
}

@Composable
private fun <T> Results(results: Load<List<T>>, query: String, found: (List<T>) -> Unit, cards: androidx.compose.foundation.lazy.grid.LazyGridScope.(List<T>) -> Unit) = LoadView(results, { PosterBones() }) { all ->
    LaunchedEffect(all) { found(all) }
    if (all.isEmpty()) EmptyView(Icons.Filled.Search, stringResource(R.string.search_no_results, query)) else PosterGrid { cards(all) }
}
