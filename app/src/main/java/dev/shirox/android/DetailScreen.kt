package dev.shirox.android

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shirox.core.Media
import dev.shirox.core.MediaRelation
import dev.shirox.core.anilistPlainDescription

/** What the poster knew is there from the first frame, so it can fly in; the rest follows. */
@Composable
fun DetailScreen(screen: Screen.Detail, open: (Screen) -> Unit) {
    val state by load("detail:${screen.id}") { Core.anilist.detail(screen.id) }
    val media = (state as? Load.Ready)?.value
    if (isTv()) return TvDetail(screen, state, open)
    ArtPage(detailSpot(screen, media).takeIf { it.poster != null }, screen.title, { if (media != null) FactsLine(media.averageScore?.let { "$it%" }, media.facts() + media.genres.take(3), screen.cover) }) {
        when (val it = state) {
            Load.Loading -> DetailBones()
            is Load.Failed -> Box(Modifier.height(320.dp)) { ErrorView(it.error, it.retry) }
            is Load.Ready -> Detail(it.value, screen.title, open)
        }
    }
}

@Composable
fun Media.facts() = listOfNotNull(statusLabel(status), episodes?.let { pluralStringResource(R.plurals.detail_episodes, it, it) }, seasonYear?.toString())

@Composable
fun DetailBones() = Column(Modifier.padding(if (isTv()) 0.dp else 16.dp), Arrangement.spacedBy(12.dp)) {
    Bone(Modifier.fillMaxWidth().height(48.dp), CircleShape)
    Spacer(Modifier.height(4.dp))
    for (width in listOf(1f, 0.95f, 1f, 0.6f)) Bone(Modifier.fillMaxWidth(width).height(14.dp))
}

@Composable
private fun Detail(media: Media, title: String, open: (Screen) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 16.dp).appear(1), Arrangement.spacedBy(4.dp)) { DetailButtons(media, title, open, Modifier.fillMaxWidth()) }
    media.description?.let { Synopsis(anilistPlainDescription(it), Modifier.padding(8.dp)) }
    val related = media.relations.filter { it.mediaType == "ANIME" }
    if (related.isNotEmpty()) RelatedRow(media.id, related, open)
}

@Composable
fun RelatedRow(id: Long, related: List<MediaRelation>, open: (Screen) -> Unit) = PosterRow(stringResource(R.string.detail_related)) {
    itemsIndexed(related) { i, r ->
        val name = r.title.display()
        val hero = "related$id:$i"
        MediaCard(name, r.cover, { open(Screen.Detail(r.id, name, r.cover, hero)) }, Modifier.width(posterWidth), hero)
    }
}

fun Media.show(title: String) = ShowInfo(id, title, coverExtraLarge ?: coverLarge, episodes, status == "RELEASING")

/** Going on with the show where it was left, its episodes, and its place in the user's list. */
@Composable
fun DetailButtons(media: Media, title: String, open: (Screen) -> Unit, modifier: Modifier = Modifier) {
    WatchButtons(media.show(title), open, modifier)
    if (Account.current != null) ListEntryButton(listEntry(media.id), media.id, title, media.episodes, manga = false, modifier)
    media.nextAiringEpisode?.let {
        Text(stringResource(R.string.detail_next_episode, it), Modifier.padding(top = if (isTv()) 0.dp else 6.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

/** A few lines of it, and all of it when chosen. */
@Composable
fun Synopsis(text: String, modifier: Modifier = Modifier) {
    var whole by rememberSaveable { mutableStateOf(false) }
    var longer by remember { mutableStateOf(false) }
    Column(
        modifier.appear(2).focusRing(tileShape).clip(tileShape)
            .clickable(enabled = longer || whole) { whole = !whole }.padding(8.dp).animateContentSize(),
    ) {
        Text(
            text, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp), color = MaterialTheme.colorScheme.secondary,
            maxLines = if (whole) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis, onTextLayout = { if (!whole) longer = it.hasVisualOverflow },
        )
        if (longer || whole) Text(stringResource(if (whole) R.string.common_less else R.string.common_more), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge)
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
