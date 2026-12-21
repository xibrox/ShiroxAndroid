package dev.shirox.android

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.shirox.core.ListState
import dev.shirox.core.ListStatus
import dev.shirox.core.Media
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the show is on the user's AniList list; opens the editor. */
@Composable
fun ListEntryButton(media: Media) {
    val loaded by load(Account.entryKey(media.id)) { Account.listState(media.id) }
    var saved by remember { mutableStateOf<ListState?>(null) }
    var editing by remember { mutableStateOf(false) }
    when (val entry = loaded) {
        Load.Loading -> OutlinedButton(onClick = {}, enabled = false) { Text(stringResource(R.string.list_loading)) }
        // Not shown as "Add to List": saving over an entry that couldn't be read would lose it.
        is Load.Failed -> OutlinedButton(onClick = entry.retry, modifier = Modifier.focusRing()) { Text(stringResource(R.string.list_failed)) }
        is Load.Ready -> {
            val state = saved ?: entry.value
            OutlinedButton(onClick = { editing = true }, modifier = Modifier.focusRing()) {
                val status = state.status
                Text(
                    when {
                        status == null -> stringResource(R.string.list_add)
                        else -> stringResource(R.string.list_state, stringResource(statusNames.getValue(status)), progressLabel(state.progress, media.episodes))
                    },
                )
            }
            if (editing) ListEntryEditor(media, state, { saved = it }) { editing = false }
        }
    }
}

/** Never disabled at the ends: a remote would lose its place when the focused button goes. */
@Composable
private fun StepButton(label: String, step: () -> Unit) {
    FilledTonalButton(onClick = step, modifier = Modifier.focusRing()) { Text(label) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ListEntryEditor(media: Media, state: ListState, saved: (ListState) -> Unit, close: () -> Unit) {
    var status by remember { mutableStateOf(state.status ?: ListStatus.PLANNING) }
    var progress by remember { mutableIntStateOf(state.progress) }
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<Throwable?>(null) }
    val scope = rememberCoroutineScope()
    val most = media.episodes ?: 9999
    // On a TV the field opens the keyboard and traps the arrow keys, so there it only shows the
    // number, and long shows get bigger steps instead of typing.
    val isTv = LocalConfiguration.current.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION
    val steps = if (isTv && most > 26) listOf(1, 10) else listOf(1)

    fun save() {
        val entry = state.copy(status = status, progress = if (status == ListStatus.COMPLETED) media.episodes ?: progress else progress)
        saving = true
        failure = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { Account.saveEntry(media.id, status, entry.progress) }
                saved(entry)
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
        title = { Text(media.title.display()) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    statusNames.forEach { (s, name) ->
                        FilterChip(
                            selected = s == status,
                            onClick = { status = s },
                            label = { Text(stringResource(name)) },
                            modifier = Modifier.focusRing(RoundedCornerShape(8.dp)),
                        )
                    }
                }
                if (status != ListStatus.COMPLETED) {
                    Row(
                        Modifier.padding(top = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        steps.reversed().forEach { StepButton("\u2212 $it") { progress = (progress - it).coerceAtLeast(0) } }
                        OutlinedTextField(
                            value = progress.toString(),
                            onValueChange = { typed -> progress = (typed.filter { it in '0'..'9' }.take(4).toIntOrNull() ?: 0).coerceAtMost(most) },
                            label = { Text(stringResource(R.string.list_progress)) },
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
        confirmButton = { TextButton(onClick = { save() }, enabled = !saving, modifier = Modifier.focusRing()) { Text(stringResource(R.string.common_save)) } },
        dismissButton = { TextButton(onClick = close, enabled = !saving, modifier = Modifier.focusRing()) { Text(stringResource(R.string.common_cancel)) } },
    )
}
