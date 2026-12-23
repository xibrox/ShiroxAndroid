package dev.shirox.android

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.shirox.core.ListState
import dev.shirox.core.ListStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where a show or manga is on the user's AniList list, asked on each visit since it also changes elsewhere. */
@Composable
fun listEntry(mediaId: Long): Load<ListState> {
    val key = remember(mediaId) { Account.visitEntry(mediaId) }
    val loaded = load(key) { Account.listState(mediaId) }.value
    val (status, progress) = Account.sent[mediaId] ?: return loaded
    return if (loaded is Load.Ready) Load.Ready(loaded.value.copy(status = status, progress = progress)) else loaded
}

/** Shows [entry] and opens its editor. [total] is how many episodes or chapters there are, if known. */
@Composable
fun ListEntryButton(entry: Load<ListState>, mediaId: Long, title: String, total: Int?, manga: Boolean, modifier: Modifier = Modifier) {
    var editing by remember { mutableStateOf(false) }
    when (entry) {
        Load.Loading -> OutlinedButton(onClick = {}, enabled = false, modifier = modifier) { Text(stringResource(R.string.list_loading)) }
        // Not shown as "Add to List": saving over an entry that couldn't be read would lose it.
        is Load.Failed -> OutlinedButton(onClick = entry.retry, modifier = modifier) { Text(stringResource(R.string.list_failed)) }
        is Load.Ready -> {
            val state = entry.value
            OutlinedButton(onClick = { editing = true }, modifier = modifier) {
                val status = state.status
                Text(
                    when {
                        status == null -> stringResource(R.string.list_add)
                        else -> stringResource(R.string.list_state, stringResource(statusName(status, manga)), progressLabel(state.progress, total))
                    },
                )
            }
            if (editing) ListEntryEditor(mediaId, title, total, manga, state) { editing = false }
        }
    }
}

/** Never disabled at the ends: a remote would lose its place when the focused button goes. */
@Composable
private fun StepButton(label: String, step: () -> Unit) {
    // Narrower than usual, so four of them fit next to the number.
    FilledTonalButton(onClick = step, modifier = Modifier, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(label, maxLines = 1) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ListEntryEditor(mediaId: Long, title: String, total: Int?, manga: Boolean, state: ListState, close: () -> Unit) {
    var status by remember { mutableStateOf(state.status ?: ListStatus.PLANNING) }
    var progress by remember { mutableIntStateOf(state.progress) }
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<Throwable?>(null) }
    val scope = rememberCoroutineScope()
    val most = total ?: 9999
    // On a TV the field opens the keyboard and traps the arrow keys, so there it only shows the
    // number, and long shows get bigger steps instead of typing.
    val isTv = isTv()
    val steps = if (isTv && most > 26) listOf(1, 10) else listOf(1)

    fun save() {
        val reached = if (status == ListStatus.COMPLETED) total ?: progress else progress
        saving = true
        failure = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { Account.saveEntry(mediaId, status, reached) }
                close()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e
            } finally {
                saving = false
            }
        }
    }

    AlertDialog(
        // Closing halfway through would hide whether it was saved.
        onDismissRequest = { if (!saving) close() },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    statusNames.keys.forEach { s ->
                        FilterChip(
                            selected = s == status,
                            onClick = { status = s },
                            label = { Text(stringResource(statusName(s, manga))) },
                            modifier = Modifier,
                        )
                    }
                }
                AnimatedVisibility(status != ListStatus.COMPLETED) {
                    Row(
                        Modifier.padding(top = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        steps.reversed().forEach { StepButton("\u2212 $it") { progress = (progress - it).coerceAtLeast(0) } }
                        OutlinedTextField(
                            value = progress.toString(),
                            onValueChange = { typed -> progress = (typed.filter { it in '0'..'9' }.take(4).toIntOrNull() ?: 0).coerceAtMost(most) },
                            label = { Text(stringResource(if (manga) R.string.list_progress_chapter else R.string.list_progress)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.width(110.dp).focusProperties { canFocus = !isTv },
                        )
                        steps.forEach { StepButton("+ $it") { progress = (progress + it).coerceAtMost(most) } }
                    }
                }
                failure?.let { Text(errorMessage(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp)) }
            }
        },
        confirmButton = { TextButton(onClick = { save() }, enabled = !saving, modifier = Modifier) { if (saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.common_save)) } },
        dismissButton = { TextButton(onClick = close, enabled = !saving, modifier = Modifier) { Text(stringResource(R.string.common_cancel)) } },
    )
}
