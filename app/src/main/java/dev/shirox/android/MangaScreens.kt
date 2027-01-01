package dev.shirox.android

import android.text.Html
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.shirox.core.ListStatus
import dev.shirox.core.MangaChapter
import dev.shirox.core.MangaLink
import dev.shirox.core.Media
import dev.shirox.core.ReadingProgress
import dev.shirox.core.SearchItem

internal fun chaptersOf(module: InstalledModule, manga: SearchItem) =
    Modules.ask(module) { it.chapters(manga.href) }.distinctBy { it.href }

internal fun placeIn(moduleId: String, manga: SearchItem) =
    Core.library.continueReading().firstOrNull { it.moduleId == moduleId && it.mangaHref == manga.href }

/** Whether a chapter was left at its very end, so there's nothing in it to go back to. */
fun ReadingProgress.done(read: Set<String>) = page >= totalPages - 1 && chapterHref in read

/** The chapter to go on with: the one in progress, the next when that's done, none when caught up. */
fun nextToRead(chapters: List<MangaChapter>, place: ReadingProgress?, read: Set<String>): MangaChapter? {
    val at = chapters.indexOfFirst { it.href == place?.chapterHref }
    if (place == null || at < 0) return chapters.firstOrNull()
    return if (place.done(read)) chapters.getOrNull(at + 1) else chapters[at]
}

/**
 * [nextToRead], or the chapter after the [tracked] ones when that is further on, as when the rest was
 * read elsewhere. Chapters without numbers can't be compared, and leave it at what was read here.
 */
fun nextToRead(chapters: List<MangaChapter>, place: ReadingProgress?, read: Set<String>, tracked: Int): MangaChapter? {
    val here = nextToRead(chapters, place, read)
    if (tracked < 1 || place != null && here == null) return here
    val after = chapters.indexOfFirst { (it.number ?: 0.0) > tracked }
    return if (after > chapters.indexOf(here)) chapters[after] else here
}

@Composable
internal fun MangaChapter.name(): String = title ?: stringResource(R.string.manga_chapter, label)

/** A manga on its module: what it's about and its chapters. [resume] opens the one to go on with. */
@Composable
fun MangaScreen(moduleId: String, manga: SearchItem, resume: Boolean, open: (Screen) -> Unit) {
    val module = remember { Modules.list().firstOrNull { it.id == moduleId } }
    if (module == null) {
        EmptyView(Icons.Filled.Warning, stringResource(R.string.manga_module_gone))
        return
    }
    val listed by load("chapters:$moduleId:${manga.href}") { chaptersOf(module, manga) }
    // With the site out of reach, what was downloaded can still be read.
    val none = listed is Load.Failed || (listed as? Load.Ready)?.value?.isEmpty() == true
    val chapters = if (none) Downloads.chapters(moduleId, manga.href).let { if (it.isEmpty()) listed else Load.Ready(it) } else listed
    var downloading by rememberSaveable { mutableStateOf(false) }
    val place = remember { placeIn(moduleId, manga) }
    val read = remember { Core.library.readChapters(moduleId, manga.href).toSet() }
    fun read(chapter: MangaChapter) = open(Screen.Reader(moduleId, manga, chapter.href))

    // From Continue Reading: straight to the page, once. Coming back from the reader shows the list.
    var resumed by rememberSaveable { mutableStateOf(!resume) }
    LaunchedEffect(chapters) {
        val list = (chapters as? Load.Ready)?.value ?: return@LaunchedEffect
        if (resumed) return@LaunchedEffect
        resumed = true
        nextToRead(list, place, read)?.let { read(it) }
    }

    val tv = isTv()
    val told by load("mangaSpot:$moduleId${manga.href}") { mangaSpot(moduleId, manga) }
    val spot = (told as? Load.Ready)?.value ?: Spot(manga.href, manga.title, poster = manga.image.ifEmpty { null }).takeIf { told is Load.Failed }
    val scroll = rememberLazyGridState()
    val screen = LocalConfiguration.current.screenHeightDp.dp
    val body = @Composable {
        LoadView(chapters, { TileBones() }) { list ->
            if (list.isEmpty()) {
                EmptyView(Icons.Filled.Warning, stringResource(R.string.manga_no_chapters))
                return@LoadView
            }
            // After the chapters, which are what the page is for; without it the page just says less.
            val about by load("manga:$moduleId:${manga.href}") {
                Modules.ask(module) { listOf(it.mangaDetails(manga.href)) }.first()
            }
            val signedIn = Account.current != null
            val link = if (signedIn) load(Account.linkKey(moduleId, manga)) { listOfNotNull(Account.mangaLink(moduleId, manga)) }.value else null
            val anilistId = (link as? Load.Ready)?.value?.firstOrNull()?.anilistId
            val entry = anilistId?.let { listEntry(it) }
            // Until it's known, or without it, the button goes by what was read here. Reading starts
            // over once it's completed.
            val tracked = (entry as? Load.Ready)?.value?.takeIf { it.status != ListStatus.COMPLETED }?.progress ?: 0
            val next = nextToRead(list, place, read, tracked)
            val buttons = @Composable {
                if (next != null) {
                    Button({ read(next) }, (if (tv) Modifier else Modifier.fillMaxWidth()).remembersFocus("read", first = true)) {
                        Text(if (place == null && next == list.first()) stringResource(R.string.manga_read) else stringResource(R.string.manga_continue, next.name()), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (link != null) TrackingButton(link) { open(Screen.LinkManga(moduleId, manga)) }
                if (entry != null) ListEntryButton(entry, anilistId, manga.title, (entry as? Load.Ready)?.value?.chapters, manga = true)
            }
            val details = (about as? Load.Ready)?.value
            // Taken from the site's page, often with its HTML entities.
            val text = remember(details) { details?.let { Html.fromHtml(it.description.replace("\n", "<br>"), Html.FROM_HTML_MODE_COMPACT).toString().trim() }.orEmpty() }
            val tags = @Composable {
                if (!details?.tags.isNullOrEmpty()) {
                    Text(details!!.tags.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            // A TV shows the manga on the left while the chapters scroll, from the one to go on with.
            val at = remember(list) { nextToRead(list, place, read)?.let(list::indexOf) ?: list.lastIndex }
            val grid = @Composable { modifier: Modifier ->
                val edges = LocalEdges.current
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(if (tv) 180.dp else 240.dp),
                    modifier = modifier,
                    state = if (tv) rememberLazyGridState(at) else scroll,
                    contentPadding = if (tv) PaddingValues(12.dp, 40.dp, edges.end, 40.dp) else PaddingValues(edges.start, 0.dp, edges.end, edges.bottom + 40.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!tv) item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.appear(), Arrangement.spacedBy(12.dp)) {
                            ArtTitle(screen, manga.title, spot) { FactsLine(spot?.score, listOf(module.manifest.sourceName, pluralStringResource(R.plurals.manga_chapters, list.size, list.size)), manga.image) }
                            Column { buttons() }
                            if (text.isNotEmpty()) Synopsis(text, Modifier.offset(x = (-8).dp))
                            tags()
                        }
                    }
                    itemsIndexed(list, key = { _, chapter -> chapter.href }) { i, chapter ->
                        val kept = Downloads.chapter(moduleId, chapter.href)
                        val done = chapter.href in read
                        Tile(
                            chapter.name(), { if (!downloading) read(chapter) else if (kept == null) Downloads.add(moduleId, manga, chapter) },
                            Modifier.appear(i).remembersFocus(chapter.href, first = next == null && i == at), dim = done,
                            trailing = {
                                DownloadMark(kept)
                                if (done) Icon(Icons.Filled.Check, stringResource(R.string.manga_read_mark), Modifier.size(18.dp))
                                else if (downloading && kept == null) Icon(Icons.Filled.Add, null, Modifier.size(18.dp), faint())
                            },
                        )
                    }
                }
            }
            if (!tv) {
                grid(Modifier)
                return@LoadView
            }
            Row {
                Column(
                    Modifier.width(380.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = LocalEdges.current.start, end = 28.dp, top = 40.dp, bottom = 40.dp),
                    Arrangement.spacedBy(12.dp),
                ) {
                    Cover(manga.image.ifEmpty { null }, null, Modifier.width(116.dp).aspectRatio(2f / 3f).clip(posterShape))
                    TitleMark(manga.title, spot?.logo, MaterialTheme.typography.headlineMedium, height = 72.dp, width = 260.dp, lines = 3)
                    FactsLine(null, listOf(module.manifest.sourceName, pluralStringResource(R.plurals.manga_chapters, list.size, list.size)), manga.image)
                    buttons()
                    if (text.isNotEmpty()) TvSynopsis(manga.title, text)
                    tags()
                    // The word lines up with the rest, not its button's edge.
                    Box(Modifier.offset(x = (-16).dp)) { DownloadChip(downloading) { downloading = it } }
                }
                grid(Modifier.weight(1f))
            }
        }
    }
    if (tv) {
        if (told !is Load.Loading) Backdrop(spot, if (spot?.picture != null) 0.3f else 0.6f)
        // Its own title comes with the chapters; until then the page still says what it is.
        if ((chapters as? Load.Ready)?.value.isNullOrEmpty()) Column { TopBar(manga.title); body() } else body()
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = constraints.maxHeight
        fun gone() = if (scroll.firstVisibleItemIndex > 0) 1f else (scroll.firstVisibleItemScrollOffset / (height * 0.5f)).coerceIn(0f, 1f)
        val back = Artwork(spot, IntSize(constraints.maxWidth, height)) { 1 - 0.8f * gone() }
        Tinted(back?.tint) {
            if ((chapters as? Load.Ready)?.value.isNullOrEmpty()) {
                Column {
                    Box(Modifier.edges()) { ArtTitle(screen, manga.title, spot) { FactsLine(spot?.score, listOf(module.manifest.sourceName), manga.image) } }
                    body()
                }
            } else {
                body()
            }
            val passed by remember { derivedStateOf { gone() == 1f } }
            ArtBar(manga.title, passed, back?.tint?.ink ?: Color.Black) { DownloadChip(downloading) { downloading = it } }
        }
    }
}

/** Which AniList entry finished chapters go to, and the way to change it. */
@Composable
private fun TrackingButton(found: Load<List<MangaLink>>, change: () -> Unit) {
    val link = (found as? Load.Ready)?.value?.firstOrNull()
    OutlinedButton(onClick = change, modifier = Modifier.remembersFocus("tracking")) {
        val text = when {
            found is Load.Loading -> stringResource(R.string.manga_link_loading)
            link == null -> stringResource(R.string.manga_link)
            link.anilistId == null -> stringResource(R.string.manga_link_off)
            else -> stringResource(R.string.manga_linked, link.title)
        }
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Chooses the AniList entry a module's manga is, or that it isn't tracked. */
@Composable
fun LinkMangaScreen(moduleId: String, manga: SearchItem, done: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(manga.title) }
    var query by rememberSaveable { mutableStateOf(manga.title) }
    fun choose(media: Media?) {
        Account.linkManga(moduleId, manga, media)
        done()
    }
    Column(Modifier.statusBarsPadding()) {
        TopBar(stringResource(R.string.manga_link_choose, manga.title))
        OutlinedButton(onClick = { choose(null) }, modifier = Modifier.edges()) { Text(stringResource(R.string.manga_link_none)) }
        SearchField(text, { text = it }, R.string.search_placeholder_manga) { query = text.trim() }
        val results by load("linkSearch:$query") { Core.anilist.searchManga(query) }
        LoadView(results, { PosterBones() }) { media ->
            if (media.isEmpty()) {
                EmptyView(Icons.Filled.Search, stringResource(R.string.search_no_results, query))
            } else {
                PosterGrid { itemsIndexed(media, key = { _, m -> m.id }) { i, m -> MediaCard(m.title.display(), m.coverExtraLarge ?: m.coverLarge, { choose(m) }, Modifier.appear(i)) } }
            }
        }
    }
}

/** Finds a manga from the Library on a module, and links what is chosen, so it opens directly next time. */
@Composable
fun FindMangaScreen(media: Media, open: (Screen) -> Unit, found: (Screen.Manga) -> Unit) {
    Column(Modifier.statusBarsPadding()) {
        TopBar(media.title.display())
        ModuleSearch(ModuleKind.MANGA, media.title.display(), open) { module, item ->
            Account.linkManga(module.id, item, media)
            found(Screen.Manga(module.id, item))
        }
    }
}

/** Where a manga from the Library is read, if it's linked on a module that is still installed. */
fun mangaOf(media: Media): Screen.Manga? {
    val links = Core.library.linksToManga(media.id).ifEmpty { return null }
    val installed = Modules.list().map { it.id }.toSet()
    val link = links.firstOrNull { it.moduleId in installed } ?: return null
    return Screen.Manga(link.moduleId, SearchItem(link.title, (media.coverExtraLarge ?: media.coverLarge).orEmpty(), link.mangaHref))
}
