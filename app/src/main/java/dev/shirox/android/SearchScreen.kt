package dev.shirox.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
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
    LaunchedEffect(Unit) { if (!manga && text.isEmpty()) field.requestFocus() }

    Column(Modifier.systemBarsPadding()) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp), Arrangement.spacedBy(8.dp)) {
            for ((label, isManga) in listOf(R.string.search_anime to false, R.string.search_manga to true)) {
                FilterChip(manga == isManga, { manga = isManga }, { Text(stringResource(label)) }, Modifier.focusRing(RoundedCornerShape(8.dp)))
            }
        }
        // AniList finds anime; manga is searched on the modules it's read from.
        if (manga) {
            ModuleSearch(manga = true, "", open) { module, item -> open(Screen.Manga(module.id, item)) }
            return@Column
        }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text(stringResource(R.string.search_placeholder)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = searchActions { query = text.trim() },
            modifier = Modifier.fillMaxWidth().padding(16.dp).focusRequester(field),
        )
        if (query.isNotEmpty()) {
            val results by load("search:$query") { Core.anilist.search(query) }
            LoadView(results) { media ->
                if (media.isEmpty()) {
                    Box(Modifier.fillMaxSize(), Alignment.Center) { Text(stringResource(R.string.search_no_results, query)) }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(120.dp),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        items(media, key = { it.id }) { m ->
                            MediaCard(m.title.display(), m.coverExtraLarge ?: m.coverLarge, { open(Screen.Detail(m.id)) })
                        }
                    }
                }
            }
        }
    }
}
