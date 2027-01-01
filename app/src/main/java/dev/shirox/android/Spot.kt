package dev.shirox.android

import android.util.Log
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.shirox.core.AnimeArtwork
import dev.shirox.core.Media
import dev.shirox.core.SearchItem
import dev.shirox.core.Title
import dev.shirox.core.WatchProgress
import dev.shirox.core.anilistPlainDescription
import dev.shirox.core.anilistSameTitle
import dev.shirox.core.animeArtwork
import dev.shirox.core.titleDetails
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * A show, movie or manga as a page tells about it: what a TV's remote is on, or what Home features.
 * [more] asks for what isn't known yet, blocking.
 */
data class Spot(
    val key: String,
    val title: String,
    val note: String? = null,
    val score: String? = null,
    val facts: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val text: String? = null,
    /** Wide artwork. */
    val picture: String? = null,
    /** Stands in for it. */
    val poster: String? = null,
    val logo: String? = null,
    /** A poster large enough to fill a phone. */
    val tall: String? = null,
    val open: Screen? = null,
    /** Straight to where it can be watched. */
    val watch: ShowInfo? = null,
    val more: (() -> Spot)? = null,
)

val LocalSpot = compositionLocalOf<(Spot) -> Unit> { {} }

/** AniList has neither a logo nor pictures as wide as a TV. Without an answer its own banner has to do. */
fun artworkOf(anilistId: Long): AnimeArtwork? = try {
    Core.cachedNow("art:$anilistId") { animeArtwork(anilistId) }
} catch (e: Exception) {
    Log.w("Shirox", "No artwork for $anilistId", e)
    null
}

fun Media.spot(title: String, note: String? = null, hero: String? = null): Spot {
    val cover = coverExtraLarge ?: coverLarge
    val bare = Spot(
        "anilist:$id", title, note, averageScore?.let { "$it%" }, listOfNotNull(seasonYear?.toString()), genres,
        description?.let { oneLine(anilistPlainDescription(it)) }, poster = cover, open = Screen.Detail(id, title, cover, hero), watch = show(title),
    )
    return bare.copy(more = {
        val art = artworkOf(id)
        bare.copy(picture = art?.background ?: bannerImage, logo = art?.logo, tall = art?.poster)
    })
}

fun Title.spot(note: String? = null, hero: String? = null): Spot {
    val bare = Spot(
        "imdb:$id", name, note, rating, listOfNotNull(year, runtime), genres, description?.let(::oneLine), background, poster, logo,
        // The same picture is kept in three sizes.
        poster?.replace("/poster/small/", "/poster/big/"), Screen.TitlePage(kind, id, name, poster, hero), show(),
    )
    // Search answers with a name and a poster.
    return if (description != null) bare else bare.copy(more = { Core.cachedNow("title:$id") { titleDetails(kind, id) }.spot(note, hero) })
}

/** What Continue Watching knows, until the rest is there. */
fun WatchProgress.spot(note: String?): Spot {
    val anilist = anilistId
    val title = titleId
    return Spot(showKey, mediaTitle, note, poster = imageUrl, more = when {
        anilist != null -> { { Core.cachedNow("detail:$anilist") { Core.anilist.detail(anilist) }.spot(mediaTitle, note).run { more?.invoke() ?: this } } }
        title != null -> { { Core.cachedNow("title:$title") { titleDetails(titleKind(), title) }.spot(note) } }
        else -> null
    })
}

/** A picture of the episode under way, else the show's wide artwork, blocking. */
fun WatchProgress.still(): String? {
    val episode = if (isMovie || isExtra) null else episodesOf(titleId, anilistId).firstOrNull { it.season == (season ?: 1) && it.number == episodeNumber }
    return episode?.image ?: titleId?.let { id -> Core.cachedNow("title:$id") { titleDetails(titleKind(), id) }.background } ?: anilistId?.let { artworkOf(it)?.background }
}

/**
 * A module's manga as AniList tells about it, in the artwork of its anime where there is one, blocking. It's
 * only looked up by its very title and not saved as a link, which would start to track it.
 */
fun mangaSpot(moduleId: String, manga: SearchItem, note: String? = null): Spot {
    val bare = Spot(moduleId + manga.href, manga.title, note, poster = manga.image.ifEmpty { null })
    val id = Core.library.mangaLink(moduleId, manga.href).let { link ->
        if (link != null) link.anilistId else Core.cachedNow("mangaNamed:${manga.title}") { listOfNotNull(anilistSameTitle(manga.title, Core.anilist.searchManga(manga.title))?.id) }.firstOrNull()
    } ?: return bare
    val media = Core.cachedNow("detail:$id") { Core.anilist.detail(id) }
    val art = media.relations.firstOrNull { it.relationType == "ADAPTATION" && it.mediaType == "ANIME" }?.let { artworkOf(it.id) }
    return media.spot(manga.title, note).copy(key = bare.key, poster = bare.poster ?: media.coverLarge, picture = art?.background ?: media.bannerImage, logo = art?.logo, tall = media.coverExtraLarge ?: media.coverLarge, more = null)
}

private fun oneLine(text: String) = text.replace(Regex("\\s+"), " ")

/** [wanted] with all there is to know, once the remote rests on it: not every poster it passes. */
@Composable
fun settled(wanted: Spot?): Spot? {
    var spot by remember { mutableStateOf<Spot?>(null) }
    LaunchedEffect(wanted) {
        if (wanted == null) return@LaunchedEffect
        if (spot != null && spot?.key != wanted.key) delay(220)
        val more = wanted.more
        if (more == null) {
            spot = wanted
            return@LaunchedEffect
        }
        // The words are there at once, the artwork follows.
        if (spot?.key != wanted.key) spot = wanted.copy(poster = null)
        spot = try {
            withContext(Dispatchers.IO) { more() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Shirox", "Little to tell about ${wanted.title}", e)
            wanted
        }
    }
    return spot
}

/** A show's name as its own logo, or written while there is none. */
@Composable
fun TitleMark(title: String, logo: String?, style: TextStyle, modifier: Modifier = Modifier, height: Dp = 104.dp, width: Dp = 400.dp, lines: Int = 2) {
    // Null until it has loaded. Some "logos" are a square cut out of the artwork; names are wide.
    var fits by remember(logo) { mutableStateOf<Boolean?>(null) }
    Box(modifier, Alignment.BottomStart) {
        if (fits != true) Text(title, style = style, maxLines = lines, overflow = TextOverflow.Ellipsis)
        if (logo != null && fits != false) {
            AsyncImage(
                logo, title, Modifier.heightIn(max = height).widthIn(max = width).graphicsLayer { alpha = if (fits == true) 1f else 0f },
                onSuccess = { fits = it.result.image.width > it.result.image.height * 1.2f }, alignment = Alignment.BottomStart, contentScale = ContentScale.Fit,
            )
        }
    }
}

/** The score with its star and the other facts, in the artwork's own colour. */
@Composable
fun SpotLine(spot: Spot, genres: Boolean) = FactsLine(spot.score, listOfNotNull(spot.note) + spot.facts + if (genres) spot.genres.take(3) else emptyList(), spot.poster)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FactsLine(score: String?, facts: List<String>, poster: String?) {
    if (score == null && facts.isEmpty()) return
    val color by animateColorAsState(artworkTint(poster).accent, label = "facts")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (score != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Star, null, Modifier.size(16.dp), color)
                Text(score, color = color, style = MaterialTheme.typography.titleSmall)
            }
        }
        for (fact in facts) Text(fact, color = color, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Fades from one show's words to the next one's in place. */
@Composable
fun SpotFade(spot: Spot?, modifier: Modifier, align: Alignment, content: @Composable (Spot) -> Unit) = AnimatedContent(
    spot, modifier, transitionSpec = { fadeIn(tween(260, 60)) togetherWith fadeOut(tween(120)) }, contentAlignment = align, contentKey = { it?.key }, label = "spot",
) { if (it != null) content(it) }
