package dev.shirox.android

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.shirox.core.Media
import dev.shirox.core.anilistPlainDescription

@Composable
fun DetailScreen(id: Long, open: (Screen) -> Unit) {
    val media by load("detail:$id") { Core.anilist.detail(id) }
    LoadView(media) { Detail(it, open) }
}

@Composable
private fun Detail(media: Media, open: (Screen) -> Unit) {
    val title = media.title.display()
    Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(220.dp)) {
            AsyncImage(
                media.bannerImage ?: media.coverExtraLarge,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black))))
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AsyncImage(
                media.coverExtraLarge ?: media.coverLarge,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(110.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)),
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                val facts = listOfNotNull(
                    media.averageScore?.let { stringResource(R.string.detail_score, it) },
                    statusLabel(media.status),
                    media.episodes?.let { pluralStringResource(R.plurals.detail_episodes, it, it) },
                    media.seasonYear?.toString(),
                )
                Text(facts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                media.nextAiringEpisode?.let {
                    Text(stringResource(R.string.detail_next_episode, it), style = MaterialTheme.typography.bodyMedium)
                }
                Button(onClick = { open(Screen.Watch(ShowInfo(media.id, title, media.coverExtraLarge ?: media.coverLarge, media.episodes, media.status == "RELEASING"))) }, modifier = Modifier.padding(top = 8.dp).focusRing()) {
                    Text(stringResource(R.string.detail_watch))
                }
                if (Account.current != null) ListEntryButton(listEntry(media.id), media.id, title, media.episodes, manga = false)
            }
        }
        if (media.genres.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                media.genres.take(4).forEach { SuggestionChip(onClick = {}, label = { Text(it) }, enabled = false) }
            }
        }
        media.description?.let {
            // Focusable so a TV remote can move onto it and scroll a long synopsis into view.
            Text(
                anilistPlainDescription(it),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(16.dp).focusable(),
            )
        }
        val related = media.relations.filter { it.mediaType == "ANIME" }
        if (related.isNotEmpty()) {
            Text(stringResource(R.string.detail_related), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                related.take(8).forEach { r ->
                    MediaCard(r.title.display(), r.cover, { open(Screen.Detail(r.id)) }, Modifier.width(110.dp))
                }
            }
        }
        Box(Modifier.height(24.dp))
    }
}

@Composable
private fun statusLabel(status: String?): String? = when (status) {
    "RELEASING" -> stringResource(R.string.status_releasing)
    "FINISHED" -> stringResource(R.string.status_finished)
    "NOT_YET_RELEASED" -> stringResource(R.string.status_not_yet_released)
    "CANCELLED" -> stringResource(R.string.status_cancelled)
    "HIATUS" -> stringResource(R.string.status_hiatus)
    else -> null
}
