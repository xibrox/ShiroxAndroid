package dev.shirox.android

import android.Manifest
import android.app.Activity
import android.os.Build
import android.text.format.Formatter
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What is kept on the device, by show and manga. */
@Composable
fun DownloadsScreen(open: (Screen) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val all = Downloads.all()
    var removing by remember { mutableStateOf<Downloads.Entry?>(null) }
    var failure by remember { mutableStateOf<Throwable?>(null) }
    removing?.let { entry ->
        RemoveDialog(stringResource(R.string.downloads_remove, "${entry.item.title} · ${entry.item.name()}"), stringResource(R.string.downloads_remove_note), { removing = null }) { Downloads.remove(entry.id) }
    }
    failure?.let { FailureDialog(it, open) { failure = null } }

    fun choose(entry: Downloads.Entry) {
        if (entry.done) return open(Downloads.screen(entry))
        if (!entry.failed()) return
        scope.launch {
            try {
                Downloads.retry(entry)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Shirox", "Trying a download again failed", e)
                failure = e
            }
        }
    }

    Ground(all.firstOrNull()?.item?.image())
    Column(Modifier.statusBarsPadding()) {
        TopBar(stringResource(R.string.downloads_title), back = false)
        if (all.isEmpty()) {
            EmptyView(ImageVector.vectorResource(R.drawable.ic_download), stringResource(R.string.downloads_empty))
            return@Column
        }
        Text(
            stringResource(R.string.downloads_space, Formatter.formatShortFileSize(context, all.sumOf { it.bytes })),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.edges(),
        )
        val edges = LocalEdges.current
        LazyColumn(contentPadding = PaddingValues(edges.start, 16.dp, edges.end, edges.bottom + 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((title, entries) in all.groupBy { it.item.title }) {
                item(key = "title:$title") { Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp).animateItem()) }
                items(entries, key = { it.id }) { entry ->
                    Row(Modifier.animateItem(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        Tile(
                            entry.item.name(), { choose(entry) }, Modifier.weight(1f).remembersFocus(entry.id, first = entry == all.first()),
                            progress = (entry.percent / 100).takeIf { !entry.done && !entry.failed() },
                            trailing = { Text(entry.status(), style = MaterialTheme.typography.labelMedium, color = if (entry.failed()) MaterialTheme.colorScheme.error else faint(), maxLines = 1) },
                        )
                        IconButton(onClick = { removing = entry }, modifier = Modifier) { Icon(Icons.Filled.Delete, stringResource(R.string.modules_remove)) }
                    }
                }
            }
        }
    }
}

private fun Saved.image() = when (this) {
    is Saved.Episode -> progress.imageUrl
    is Saved.Chapter -> manga.image.ifEmpty { null }
}

@Composable
private fun Saved.name(): String = when (this) {
    is Saved.Episode -> progress.label() ?: progress.mediaTitle
    is Saved.Chapter -> chapter.name()
}

@OptIn(UnstableApi::class)
private fun Downloads.Entry.failed() = state == Download.STATE_FAILED

@OptIn(UnstableApi::class)
@Composable
private fun Downloads.Entry.status(): String = when (state) {
    Download.STATE_COMPLETED -> Formatter.formatShortFileSize(LocalContext.current, bytes)
    Download.STATE_DOWNLOADING -> stringResource(R.string.downloads_percent, percent.toInt())
    Download.STATE_FAILED -> stringResource(if (Downloads.full()) R.string.downloads_full else R.string.downloads_failed)
    Download.STATE_REMOVING -> stringResource(R.string.downloads_removing)
    else -> stringResource(if (Downloads.offline()) R.string.downloads_offline else R.string.downloads_waiting)
}

/** While on, choosing an episode or chapter downloads it instead of opening it: one switch works the same by touch and remote. */
@Composable
fun DownloadChip(on: Boolean, modifier: Modifier = Modifier, change: (Boolean) -> Unit) {
    val activity = LocalContext.current as Activity
    fun press() {
        // For the progress notification; downloads work the same without it.
        if (!on && Build.VERSION.SDK_INT >= 33) activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        change(!on)
    }
    FilterChip(
        on, { press() }, { Text(stringResource(R.string.downloads_choose)) }, modifier, ground = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
        leadingIcon = { Icon(painterResource(R.drawable.ic_download), null, Modifier.size(18.dp)) },
    )
}

/** How far an episode's or chapter's download is, on its button; nothing without one. */
@OptIn(UnstableApi::class)
@Composable
fun DownloadMark(entry: Downloads.Entry?) {
    when {
        entry == null -> {}
        entry.done -> Icon(painterResource(R.drawable.ic_download), stringResource(R.string.downloads_done), Modifier.size(16.dp))
        else -> Text(entry.status(), style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}
