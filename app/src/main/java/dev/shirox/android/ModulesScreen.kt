package dev.shirox.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ModulesScreen() {
    var modules by remember { mutableStateOf(Modules.list()) }
    var url by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<Throwable?>(null) }
    val scope = rememberCoroutineScope()
    var updating by remember { mutableStateOf(false) }
    var updateResult by remember { mutableStateOf<Modules.UpdateResult?>(null) }

    Column(Modifier.systemBarsPadding().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.modules_title), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            OutlinedButton(
                enabled = modules.isNotEmpty() && !updating,
                modifier = Modifier.focusRing(),
                onClick = {
                    updating = true
                    updateResult = null
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { Modules.update() }
                        modules = Modules.list()
                        updateResult = result
                        updating = false
                    }
                },
            ) {
                if (updating) CircularProgressIndicator(Modifier.size(18.dp)) else Text(stringResource(R.string.modules_check_for_updates))
            }
        }
        updateResult?.let { (updated, failed) ->
            val lines = listOfNotNull(
                if (updated > 0) pluralStringResource(R.plurals.modules_updated, updated, updated) else null,
                if (failed > 0) pluralStringResource(R.plurals.modules_update_failed, failed, failed) else null,
            ).ifEmpty { listOf(stringResource(R.string.modules_up_to_date)) }
            Text(lines.joinToString("\n"), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        }
        Row(Modifier.padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                placeholder = { Text(stringResource(R.string.modules_url_placeholder)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.weight(1f),
            )
            Button(
                enabled = url.isNotBlank() && !adding,
                modifier = Modifier.padding(start = 12.dp).focusRing(),
                onClick = {
                    adding = true
                    failure = null
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { Modules.install(url.trim()) }
                            modules = Modules.list()
                            url = ""
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            failure = e
                        } finally {
                            adding = false
                        }
                    }
                },
            ) {
                if (adding) CircularProgressIndicator(Modifier.size(18.dp)) else Text(stringResource(R.string.modules_add))
            }
        }
        failure?.let { Text(errorMessage(it), color = MaterialTheme.colorScheme.error) }
        if (modules.isEmpty()) {
            Text(stringResource(R.string.modules_empty), modifier = Modifier.padding(top = 16.dp))
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(modules, key = { it.id }) { m ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(m.manifest.iconUrl, contentDescription = null, modifier = Modifier.size(40.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(m.manifest.sourceName, style = MaterialTheme.typography.titleMedium)
                        val facts = listOfNotNull(m.manifest.version, m.manifest.language, m.manifest.quality)
                        Text(facts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(onClick = { Modules.remove(m.id); modules = Modules.list() }, modifier = Modifier.focusRing()) {
                        Text(stringResource(R.string.modules_remove))
                    }
                }
            }
        }
    }
}
