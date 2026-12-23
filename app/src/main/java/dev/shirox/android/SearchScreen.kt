package dev.shirox.android

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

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
    var manga by rememberSaveable { mutableStateOf(false) }
    // Coming back to results, the keyboard would cover them.
    val tv = isTv()
    LaunchedEffect(Unit) { if (!tv && !manga && text.isEmpty()) field.requestFocus() }

    Column(Modifier.systemBarsPadding()) {
        TopBar(stringResource(R.string.search_title), back = false)
        KindChips(manga) { manga = it }
        // AniList finds anime; manga is searched on the modules it's read from.
        if (manga) {
            Spacer(Modifier.height(10.dp))
            ModuleSearch(manga = true, "", open) { module, item -> open(Screen.Manga(module.id, item)) }
            return@Column
        }
        SearchField(text, { text = it }, R.string.search_placeholder, Modifier.focusRequester(field)) { query = text.trim() }
        if (query.isNotEmpty()) {
            val results by load("search:$query") { Core.anilist.search(query) }
            LoadView(results, { PosterBones() }) { media ->
                if (media.isEmpty()) {
                    EmptyView(Icons.Filled.Search, stringResource(R.string.search_no_results, query))
                } else {
                    PosterGrid { itemsIndexed(media, key = { _, m -> m.id }) { i, m -> MediaCard(m, "search", open, Modifier.appear(i)) } }
                }
            }
        }
    }
}
