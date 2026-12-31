package dev.shirox.android

import android.content.ClipboardManager
import android.content.Context
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.shirox.core.ModuleManifest
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ModulesScreen(paste: Boolean = false) {
    var modules by remember { mutableStateOf(Modules.list()) }
    var removing by remember { mutableStateOf<InstalledModule?>(null) }
    var url by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<Throwable?>(null) }
    val scope = rememberCoroutineScope()
    var updating by remember { mutableStateOf(false) }
    var updateResult by remember { mutableStateOf<Modules.UpdateResult?>(null) }

    val context = LocalContext.current
    val tv = isTv()
    val add = remember { FocusRequester() }
    // What came of pasting, said under the field.
    var pasted by remember { mutableStateOf<String?>(null) }
    var drop by remember { mutableStateOf<LinkDrop?>(null) }
    DisposableEffect(Unit) { onDispose { drop?.close() } }

    fun got(link: String) {
        url = link
        failure = null
        pasted = context.getString(R.string.modules_paste_got)
        scope.launch {
            // Add can be pressed only once there is a link.
            withFrameNanos {}
            withFrameNanos {}
            if (tv) runCatching { add.requestFocus() }
        }
    }

    // Little gets copied on a TV itself, so a phone can send a link, or another than what is copied there.
    LaunchedEffect(Unit) {
        if (!tv) return@LaunchedEffect
        try {
            drop = LinkDrop({ linkDropPage(context, it, R.string.modules_drop_note, R.string.modules_drop_refused) }, ::isWebLink) { scope.launch { got(it) } }
        } catch (e: IOException) {
            Log.w("Shirox", "No link drop", e)
        }
    }

    fun paste() {
        val copied = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
            ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
        if (isWebLink(copied)) got(copied)
        else pasted = context.getString(R.string.modules_paste_empty).takeIf { drop?.address == null }
    }
    var asked by rememberSaveable { mutableStateOf(paste) }
    LaunchedEffect(Unit) {
        if (!asked) return@LaunchedEffect
        asked = false
        paste()
    }

    removing?.let { m ->
        RemoveDialog(stringResource(R.string.modules_remove_ask, m.manifest.sourceName), stringResource(R.string.modules_remove_ask_note), { removing = null }) {
            Modules.remove(m.id)
            modules = Modules.list()
        }
    }
    val update = @Composable {
        OutlinedButton(
            enabled = modules.isNotEmpty() && !updating,
            modifier = Modifier,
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
    val field = @Composable { modifier: Modifier ->
        TvTyping(url, stringResource(R.string.modules_url_placeholder), Icons.Filled.Add, modifier) { typing, _ -> OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            placeholder = { Text(stringResource(R.string.modules_url_placeholder)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = typing,
        ) }
    }
    val button = @Composable {
        Button(
            // Not disabled while adding: a remote would lose its place.
            enabled = url.isNotBlank(),
            modifier = Modifier.focusRequester(add),
            onClick = add@{
                if (adding) return@add
                adding = true
                failure = null
                pasted = null
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { Modules.install(url.trim()) }
                        modules = Modules.list()
                        url = ""
                        pasted = context.getString(R.string.modules_paste_added)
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
    val said = @Composable {
        pasted?.let { Text(it, Modifier.padding(bottom = 12.dp), MaterialTheme.colorScheme.onSurfaceVariant) }
        failure?.let { Text(errorMessage(it), Modifier.padding(bottom = 12.dp), MaterialTheme.colorScheme.error) }
    }
    val list = @Composable {
        if (modules.isEmpty()) {
            Text(stringResource(R.string.modules_empty), modifier = Modifier.padding(top = 16.dp))
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(modules, key = { it.id }) { m ->
                Row(
                    Modifier.animateItem().fillMaxWidth().clip(tileShape).background(if (tv) Color.Transparent else MaterialTheme.colorScheme.surfaceContainer).padding(if (tv) 0.dp else 12.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) {
                    ModuleIcon(m.manifest)
                    Column(Modifier.weight(1f)) {
                        Text(m.manifest.sourceName, style = MaterialTheme.typography.titleMedium)
                        Text(m.manifest.facts(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton({ removing = m }, Modifier) { Icon(Icons.Filled.Delete, stringResource(R.string.modules_remove)) }
                }
            }
        }
    }

    val updated = @Composable {
        updateResult?.let { (updated, failed) ->
            val lines = listOfNotNull(
                if (updated > 0) pluralStringResource(R.plurals.modules_updated, updated, updated) else null,
                if (failed > 0) pluralStringResource(R.plurals.modules_update_failed, failed, failed) else null,
            ).ifEmpty { listOf(stringResource(R.string.modules_up_to_date)) }
            Text(lines.joinToString("\n"), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        }
    }
    if (tv) {
        Row(Modifier.edges().padding(top = 40.dp), Arrangement.spacedBy(48.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.modules_title), Modifier.padding(bottom = 20.dp), style = MaterialTheme.typography.headlineMedium)
                list()
            }
            Column(Modifier.width(300.dp)) {
                drop?.address?.let {
                    QrCode(it, 132.dp)
                    Text(stringResource(R.string.modules_paste_phone, it), Modifier.padding(top = 14.dp, bottom = 18.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
                field(Modifier.fillMaxWidth())
                Row(Modifier.padding(vertical = 14.dp), Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(::paste, Modifier) { Text(stringResource(R.string.modules_paste_short)) }
                    button()
                }
                said()
                update()
                updated()
            }
        }
        return
    }
    Column(Modifier.systemBarsPadding().edges()) {
        Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            BackButton()
            Text(stringResource(R.string.modules_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            update()
        }
        updated()
        Row(Modifier.padding(vertical = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            field(Modifier.weight(1f))
            OutlinedButton(::paste, Modifier) { Text(stringResource(R.string.modules_paste_short)) }
            button()
        }
        said()
        list()
    }
}

@Composable
private fun ModuleIcon(manifest: ModuleManifest) = Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest), Alignment.Center) {
    // Stands in for an icon that doesn't load.
    Text(manifest.sourceName.take(1), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
    AsyncImage(manifest.iconUrl, null, Modifier.fillMaxSize())
}

/** "Movies & Shows · English · 1080p · 1.0.2" */
@Composable
private fun ModuleManifest.facts(): String = (kinds().map { stringResource(it.label) } + listOfNotNull(language, quality, version).filter { it.isNotBlank() }).joinToString(" · ")

internal fun isWebLink(text: String) = text.length < 2000 && text.none { it.isWhitespace() } && Regex("https?://[^/]+.*", RegexOption.IGNORE_CASE).matches(text)
