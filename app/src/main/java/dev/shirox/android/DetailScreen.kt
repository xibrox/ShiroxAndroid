package dev.shirox.android

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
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
    val scroll = rememberScrollState()
    Box {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().height(260.dp).clipToBounds()) {
                // Scrolls away slower than the page. Without a banner, the poster enlarged.
                Cover(media?.bannerImage ?: screen.cover, null, Modifier.fillMaxSize().graphicsLayer {
                    translationY = scroll.value * 0.5f
                    alpha = 1 - (scroll.value / size.height).coerceIn(0f, 1f)
                })
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.4f), 0.4f to Color.Transparent, 1f to Color.Black)))
            }
            Column(Modifier.offset(y = (-72).dp)) {
                Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp), Alignment.Bottom) {
                    Cover(screen.cover, screen.title, Modifier.width(124.dp).aspectRatio(2f / 3f).shared(screen.hero, posterShape).clip(posterShape))
                    Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
                        Text(screen.title, style = MaterialTheme.typography.headlineMedium.copy(fontSize = 24.sp, lineHeight = 29.sp), maxLines = 4, overflow = TextOverflow.Ellipsis)
                        if (media != null) Facts(media)
                    }
                }
                when (val it = state) {
                    Load.Loading -> DetailBones()
                    is Load.Failed -> Box(Modifier.height(320.dp)) { ErrorView(it.error, it.retry) }
                    is Load.Ready -> Detail(it.value, screen.title, open)
                }
            }
        }
        // The title takes its place at the top once it has scrolled away.
        val gone by remember { derivedStateOf { scroll.value > 700 } }
        val alpha by animateFloatAsState(if (gone) 1f else 0f, label = "bar")
        Row(
            Modifier.fillMaxWidth().background(Color.Black.copy(alpha = alpha * 0.92f)).statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            BackButton()
            Text(screen.title, Modifier.graphicsLayer { this.alpha = alpha }.clearAndSetSemantics {}, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun Facts(media: Media) = Column(Modifier.appear(), Arrangement.spacedBy(4.dp)) {
    media.averageScore?.let {
        Row(Modifier, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Icon(Icons.Filled.Star, null, Modifier.size(16.dp), Color(0xFFFFC83D))
            Text(stringResource(R.string.detail_score, it), style = MaterialTheme.typography.titleSmall)
        }
    }
    val facts = listOfNotNull(
        statusLabel(media.status),
        media.episodes?.let { pluralStringResource(R.plurals.detail_episodes, it, it) },
        media.seasonYear?.toString(),
    )
    Text(facts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun DetailBones() = Column(Modifier.padding(if (isTv()) 0.dp else 16.dp), Arrangement.spacedBy(12.dp)) {
    Bone(Modifier.fillMaxWidth().height(48.dp), CircleShape)
    Spacer(Modifier.height(4.dp))
    for (width in listOf(1f, 0.95f, 1f, 0.6f)) Bone(Modifier.fillMaxWidth(width).height(14.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Detail(media: Media, title: String, open: (Screen) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 16.dp).appear(1), Arrangement.spacedBy(4.dp)) { DetailButtons(media, title, open, Modifier.fillMaxWidth()) }
    if (media.genres.isNotEmpty()) {
        FlowRow(Modifier.padding(horizontal = 16.dp).appear(2), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            media.genres.forEach {
                Text(
                    it, Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
    media.description?.let { Synopsis(anilistPlainDescription(it), Modifier.padding(8.dp)) }
    val related = media.relations.filter { it.mediaType == "ANIME" }
    if (related.isNotEmpty()) {
        RelatedRow(media.id, related, open)
    }
    Spacer(Modifier.height(24.dp))
}

@Composable
fun RelatedRow(id: Long, related: List<MediaRelation>, open: (Screen) -> Unit) = PosterRow(stringResource(R.string.detail_related)) {
    itemsIndexed(related) { i, r ->
        val name = r.title.display()
        val hero = "related$id:$i"
        MediaCard(name, r.cover, { open(Screen.Detail(r.id, name, r.cover, hero)) }, Modifier.width(posterWidth), hero)
    }
}

/** Going on with the show where it was left, its episodes, and its place in the user's list. */
@Composable
fun DetailButtons(media: Media, title: String, open: (Screen) -> Unit, modifier: Modifier = Modifier) {
    val show = ShowInfo(media.id, title, media.coverExtraLarge ?: media.coverLarge, media.episodes, media.status == "RELEASING")
    val started = remember { Core.library.continueWatching().firstOrNull { it.anilistId == media.id && it.moduleId != null && it.detailHref != null } }
    if (started != null) {
        Button({ open(Screen.Episodes(started.moduleId!!, started.detailHref!!, show, started)) }, modifier.remembersFocus("continue", first = true), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)) {
            Icon(Icons.Filled.PlayArrow, null)
            Text(stringResource(R.string.detail_continue, started.episodeNumber), Modifier.padding(start = 6.dp))
        }
        OutlinedButton({ open(Screen.Episodes(started.moduleId!!, started.detailHref!!, show)) }, modifier.remembersFocus("episodes")) { Text(stringResource(R.string.detail_all_episodes)) }
    } else {
        Button({ open(Screen.Watch(show)) }, modifier.remembersFocus("watch", first = true), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)) {
            Icon(Icons.Filled.PlayArrow, null)
            Text(stringResource(R.string.detail_watch), Modifier.padding(start = 6.dp))
        }
    }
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
        modifier.appear(3).focusRing(tileShape).clip(tileShape)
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
