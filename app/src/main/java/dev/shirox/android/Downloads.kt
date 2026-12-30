package dev.shirox.android

import android.annotation.SuppressLint
import android.app.Application
import android.app.Notification
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.input.key.type
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.DefaultDatabaseProvider
import androidx.media3.datasource.DataSchemeDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.DefaultDownloaderFactory
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadHelper
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.offline.Downloader
import androidx.media3.exoplayer.scheduler.Scheduler
import dev.shirox.core.MangaChapter
import dev.shirox.core.MangaPage
import dev.shirox.core.SearchItem
import dev.shirox.core.StreamResult
import dev.shirox.core.SubtitleTrack
import dev.shirox.core.WatchProgress
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** What a download is of; kept with it, so it opens with no network and without asking the module. */
sealed interface Saved {
    val title: String
    val number: Double?

    /** [progress] says which episode; how far it was watched is in the library. */
    data class Episode(val stream: StreamResult, val progress: WatchProgress) : Saved {
        override val title get() = progress.mediaTitle
        override val number get() = progress.episodeNumber.toDouble()
    }

    data class Chapter(val moduleId: String, val manga: SearchItem, val chapter: MangaChapter) : Saved {
        override val title get() = manga.title
        override val number get() = chapter.number
    }

    fun toJson(): String = when (this) {
        is Episode -> JSONObject()
            .put("url", stream.url).put("headers", JSONObject(stream.headers as Map<*, *>)).put("subtitleHeaders", JSONObject(stream.subtitleHeaders as Map<*, *>))
            .put("subtitle", stream.subtitle).put("subtitles", JSONArray(stream.subtitles.map { JSONObject().put("url", it.url).put("title", it.title) }))
            .put("showKey", progress.showKey).put("title", progress.mediaTitle).put("image", progress.imageUrl).put("anilistId", progress.anilistId)
            .put("moduleId", progress.moduleId).put("detailHref", progress.detailHref).put("number", progress.episodeNumber).put("extra", progress.isExtra).put("href", progress.episodeHref)
            .put("streamTitle", progress.streamTitle).put("totalEpisodes", progress.totalEpisodes).put("airing", progress.isAiring)
            .put("titleId", progress.titleId).put("movie", progress.isMovie).put("season", progress.season)
        is Chapter -> JSONObject().put("chapter", true)
            .put("moduleId", moduleId).put("title", manga.title).put("image", manga.image).put("manga", manga.href)
            .put("href", chapter.href).put("number", chapter.number).put("label", chapter.label).put("name", chapter.title)
    }.toString()

    companion object {
        fun parse(json: String): Saved = JSONObject(json).run {
            fun text(key: String) = if (isNull(key)) null else getString(key)
            fun texts(key: String) = getJSONObject(key).let { o -> o.keys().asSequence().associateWith { o.getString(it) } }
            if (optBoolean("chapter")) {
                return Chapter(
                    getString("moduleId"), SearchItem(getString("title"), getString("image"), getString("manga")),
                    MangaChapter(getString("href"), if (isNull("number")) null else getDouble("number"), getString("label"), text("name")),
                )
            }
            val subtitles = getJSONArray("subtitles").let { a -> List(a.length()) { a.getJSONObject(it) } }
            Episode(
                StreamResult(
                    title = text("streamTitle"), url = getString("url"), headers = texts("headers"),
                    subtitle = text("subtitle"), subtitleHeaders = texts("subtitleHeaders"),
                    subtitles = subtitles.map { SubtitleTrack(if (it.isNull("title")) null else it.getString("title"), it.getString("url"), emptyMap()) }, details = null,
                ),
                WatchProgress(
                    showKey = getString("showKey"), mediaTitle = getString("title"), imageUrl = text("image"), anilistId = if (isNull("anilistId")) null else getLong("anilistId"),
                    moduleId = text("moduleId"), detailHref = text("detailHref"), episodeNumber = getInt("number"), isExtra = optBoolean("extra"), episodeHref = text("href"),
                    streamTitle = text("streamTitle"), watchedSeconds = 0.0, totalSeconds = 0.0,
                    totalEpisodes = if (isNull("totalEpisodes")) null else getInt("totalEpisodes"), isAiring = if (isNull("airing")) null else getBoolean("airing"), updatedAt = 0,
                    titleId = text("titleId"), isMovie = optBoolean("movie"), season = if (isNull("season")) null else getInt("season"),
                ),
            )
        }
    }
}

/** The subtitles that come with a stream, the first one shown at the start. */
fun StreamResult.subtitleUrls() = (listOfNotNull(subtitle) + subtitles.map { it.url }).distinct()

/** Requests as the module wants them for [stream]. */
// shortcut: one set of headers for every request, so subtitles with their own headers get the stream's; split per URL if a module needs it.
@OptIn(UnstableApi::class)
fun httpFor(stream: StreamResult) = httpFor(stream.headers + stream.subtitleHeaders)

@OptIn(UnstableApi::class)
private fun httpFor(headers: Map<String, String>): DataSource.Factory {
    val http = DefaultHttpDataSource.Factory()
        .setUserAgent(headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: USER_AGENT)
        .setDefaultRequestProperties(headers)
        .setAllowCrossProtocolRedirects(true)
    // Some modules write the playlist themselves and give it as a data: link.
    return DataSource.Factory { DataOrHttp(http.createDataSource()) }
}

/** Opens data: links itself and leaves the rest to [http]. Not Media3's own, which would let a module open the app's files too. */
@OptIn(UnstableApi::class)
private class DataOrHttp(private val http: DataSource) : DataSource by http {
    private val inline = DataSchemeDataSource()
    private var current = http

    override fun open(spec: DataSpec): Long {
        current = if (spec.uri.scheme.equals("data", ignoreCase = true)) inline else http
        return current.open(spec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int) = current.read(buffer, offset, length)
    override fun getUri(): Uri? = current.uri
    override fun getResponseHeaders(): Map<String, List<String>> = current.responseHeaders
    override fun close() = current.close()
}

/** The device is nearly full: a download stops before it takes the last of the space. */
class NoRoom : RuntimeException()

/**
 * Episodes and chapters kept on the device. Media3 runs the queue, keeps its list and picks up where
 * it stopped; chapters are a [Downloader] of their own in it. Call from the main thread.
 */
@OptIn(UnstableApi::class)
object Downloads {
    /** Something is still coming in. */
    fun busy() = entries.values.any { it.state == Download.STATE_DOWNLOADING || it.state == Download.STATE_QUEUED }

    data class Entry(val id: String, val item: Saved, val state: Int, val percent: Float, val bytes: Long) {
        val done get() = state == Download.STATE_COMPLETED
    }

    /** Left free for the rest of the device. */
    private const val SPARE = 500_000_000L

    private lateinit var app: Application
    // Left out of Android's cloud backups, as is the list of what is in it: one is no use without the other.
    private lateinit var folder: File
    private lateinit var cache: SimpleCache
    lateinit var manager: DownloadManager
        private set
    private val entries = mutableStateMapOf<String, Entry>()
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watching: Job? = null

    fun init(context: Context) {
        app = context.applicationContext as Application
        folder = File(app.noBackupFilesDir, "downloads").apply { mkdirs() }
        val database = DefaultDatabaseProvider(object : SQLiteOpenHelper(app, File(folder, "index.db").path, null, 1) {
            override fun onCreate(db: SQLiteDatabase) = Unit
            override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit
        })
        cache = SimpleCache(File(folder, "video"), NoOpCacheEvictor(), database)
        val segments = Executors.newFixedThreadPool(6)
        val index = DefaultDownloadIndex(database)
        manager = DownloadManager(app, index) { request ->
            when (val item = Saved.parse(String(request.data))) {
                is Saved.Episode -> EpisodeDownloader(item, DefaultDownloaderFactory(cached(item.stream), segments).createDownloader(request))
                is Saved.Chapter -> ChapterDownloader(item, pagesOf(request.id))
            }
        }
        manager.addListener(object : DownloadManager.Listener {
            override fun onInitialized(manager: DownloadManager) = resume()

            override fun onDownloadChanged(manager: DownloadManager, download: Download, finalException: Exception?) {
                if (finalException != null) Log.w("Shirox", "Download failed: ${download.request.id}", finalException)
                put(download)
                watch()
            }

            override fun onDownloadRemoved(manager: DownloadManager, download: Download) {
                entries.remove(download.request.id)
            }
        })
        main.launch {
            val stored = withContext(Dispatchers.IO) {
                index.getDownloads().use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.download) } }
            }
            stored.forEach { if (it.request.id !in entries) put(it) }
        }
    }

    /** Goes on with what was left, as whenever the app is opened. */
    fun resume() {
        manager.resumeDownloads()
        // Until it has read its list, onInitialized comes back here.
        if (manager.isInitialized && manager.currentDownloads.isNotEmpty()) startService()
    }

    private fun startService() {
        try {
            DownloadService.start(app, DownloadsService::class.java)
        } catch (e: IllegalStateException) {
            // Android doesn't let a service start once the app is out of sight; it goes on while the app lives.
            Log.w("Shirox", "Downloads run without their service", e)
        }
    }

    private fun put(download: Download) {
        val item = try {
            Saved.parse(String(download.request.data))
        } catch (e: org.json.JSONException) {
            Log.w("Shirox", "Unreadable download ${download.request.id}", e)
            return
        }
        entries[download.request.id] = Entry(download.request.id, item, download.state, download.percentDownloaded.coerceAtLeast(0f), download.bytesDownloaded)
    }

    /** Media3 tells of a new state but not of progress. */
    private fun watch() {
        if (watching?.isActive == true) return
        watching = main.launch {
            while (manager.currentDownloads.isNotEmpty()) {
                manager.currentDownloads.forEach(::put)
                delay(1000)
            }
        }
    }

    // Reading

    /** By title, then in order. */
    fun all(): List<Entry> = entries.values.sortedWith(compareBy({ it.item.title.lowercase() }, { it.item is Saved.Chapter }, { it.item.number }, { it.id }))

    fun isEmpty() = entries.isEmpty()

    /** Waiting because there is no connection. */
    fun offline() = manager.notMetRequirements != 0

    // What other apps' caches could give up isn't counted: an episode shouldn't push them out.
    @SuppressLint("UsableSpace")
    fun full() = folder.usableSpace < SPARE

    fun episode(moduleId: String, href: String): Entry? = entries["episode:$moduleId:$href"]

    fun chapter(moduleId: String, href: String): Entry? = entries["chapter:$moduleId:$href"]

    /** An episode that can be played now, whichever module it is from. */
    fun ready(showKey: String, number: Int, season: Int? = null): Entry? =
        entries.values.firstOrNull { e -> e.done && (e.item as? Saved.Episode)?.progress?.let { it.showKey == showKey && it.episodeNumber == number && it.season == season && !it.isExtra } == true }

    /** A manga's chapters that can be read now, for when its module can't be reached. */
    fun chapters(moduleId: String, mangaHref: String): List<MangaChapter> =
        all().filter { it.done }.mapNotNull { it.item as? Saved.Chapter }.filter { it.moduleId == moduleId && it.manga.href == mangaHref }.map { it.chapter }
            .sortedBy { it.number ?: Double.MAX_VALUE }

    /** The pages of a downloaded chapter, if it is all there. */
    fun pages(moduleId: String, chapterHref: String): List<MangaPage>? {
        val entry = chapter(moduleId, chapterHref)?.takeIf { it.done } ?: return null
        return pagesOf(entry.id).listFiles().orEmpty().sortedBy { it.name }.map { MangaPage(Uri.fromFile(it).toString(), emptyMap()) }.ifEmpty { null }
    }

    /** Where a finished download is played or read. */
    fun screen(entry: Entry): Screen = when (val item = entry.item) {
        is Saved.Chapter -> Screen.Reader(item.moduleId, item.manga, item.chapter.href)
        is Saved.Episode -> {
            val saved = Core.library.progress(item.progress.showKey, item.progress.episodeNumber)?.takeIf { it.episodeHref == item.progress.episodeHref }
            Screen.Player(item.stream, item.progress.copy(watchedSeconds = saved?.watchedSeconds ?: 0.0, totalSeconds = saved?.totalSeconds ?: 0.0), entry.id)
        }
    }

    /** A downloaded episode for the player: only the quality and languages that were kept. */
    fun mediaItem(id: String): MediaItem.Builder? = manager.downloadIndex.getDownload(id)?.request?.toMediaItem()?.buildUpon()

    /** What was downloaded of [stream], and the network for the rest. */
    fun cached(stream: StreamResult): CacheDataSource.Factory = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(httpFor(stream))

    // Changing

    /** Queues an episode, in the best quality the device plays and every language it has. */
    suspend fun add(stream: StreamResult, progress: WatchProgress) {
        val item = Saved.Episode(stream, progress)
        val http = httpFor(stream)
        // Some hosts serve HLS playlists under another name, so the start of the file says which it is.
        val hls = withContext(Dispatchers.IO) {
            val start = ByteArray(16)
            DataSourceInputStream(http.createDataSource(), DataSpec(Uri.parse(stream.url))).use { it.read(start) }
            "#EXTM3U" in String(start)
        }
        val media = MediaItem.Builder().setUri(stream.url).apply { if (hls) setMimeType(MimeTypes.APPLICATION_M3U8) }.build()
        val helper = DownloadHelper.Factory().setDataSourceFactory(http).setRenderersFactory(DefaultRenderersFactory(app)).create(media)
        try {
            helper.awaitPrepared()
            if (hls) {
                fun languages(type: Int) = (0 until helper.periodCount).flatMap { helper.getTracks(it).groups }
                    .filter { it.type == type }.mapNotNull { it.getTrackFormat(0).language }.distinct().toTypedArray()
                languages(C.TRACK_TYPE_AUDIO).let { if (it.size > 1) helper.addAudioLanguagesToSelection(*it) }
                languages(C.TRACK_TYPE_TEXT).let { if (it.isNotEmpty()) helper.addTextLanguagesToSelection(true, *it) }
            }
            queue(helper.getDownloadRequest("episode:${progress.moduleId}:${progress.episodeHref}", item.toJson().toByteArray()))
        } finally {
            helper.release()
        }
    }

    fun add(moduleId: String, manga: SearchItem, chapter: MangaChapter) =
        queue(DownloadRequest.Builder("chapter:$moduleId:${chapter.href}", Uri.parse(chapter.href)).setData(Saved.Chapter(moduleId, manga, chapter).toJson().toByteArray()).build())

    private fun queue(request: DownloadRequest) {
        manager.resumeDownloads()
        manager.addDownload(request)
        // Not through resume: the manager lists the download only a moment later.
        startService()
    }

    fun remove(id: String) = manager.removeDownload(id)

    /** Tries a failed download again. An episode's address has often expired by then, so its module is asked anew. */
    suspend fun retry(entry: Entry) {
        when (val item = entry.item) {
            is Saved.Chapter -> add(item.moduleId, item.manga, item.chapter)
            is Saved.Episode -> {
                val module = Modules.list().firstOrNull { it.id == item.progress.moduleId } ?: throw NoStreams()
                val streams = withContext(Dispatchers.IO) { Modules.ask(module) { it.streams(item.progress.episodeHref.orEmpty()) } }
                val stream = streams.firstOrNull { it.title == item.progress.streamTitle } ?: streams.firstOrNull() ?: throw NoStreams()
                // What there is of it belongs to the old address.
                if (stream.url != item.stream.url) remove(entry.id)
                add(stream, item.progress.copy(streamTitle = stream.title))
            }
        }
    }

    // Downloading

    private fun pagesOf(id: String) =
        File(folder, "chapters/" + MessageDigest.getInstance("SHA-1").digest(id.toByteArray()).joinToString("") { "%02x".format(it) })

    /** The video as Media3 downloads it, after its subtitles, which it doesn't know of. */
    private class EpisodeDownloader(val item: Saved.Episode, val video: Downloader) : Downloader {
        override fun download(listener: Downloader.ProgressListener?) {
            for (url in item.stream.subtitleUrls()) {
                try {
                    CacheWriter(cached(item.stream).createDataSourceForDownloading(), DataSpec(Uri.parse(url)), null, null).cache()
                } catch (e: IOException) {
                    // A dead subtitle link shouldn't cost the episode.
                    Log.w("Shirox", "Subtitles not downloaded for ${item.title} ${item.progress.episodeNumber}", e)
                }
            }
            video.download { length, bytes, percent ->
                if (full()) throw NoRoom()
                listener?.onProgress(length, bytes, percent)
            }
        }

        override fun cancel() = video.cancel()

        override fun remove() {
            item.stream.subtitleUrls().forEach { cache.removeResource(it) }
            video.remove()
        }
    }

    /** One file per page, named in order. Asks the module for the pages itself, since their addresses expire. */
    private class ChapterDownloader(val item: Saved.Chapter, val into: File) : Downloader {
        @Volatile private var cancelled = false

        override fun download(listener: Downloader.ProgressListener?) {
            val module = Modules.list().firstOrNull { it.id == item.moduleId } ?: throw NoPages()
            val pages = Modules.ask(module) { it.pages(item.chapter.href, item.manga.href) }.ifEmpty { throw NoPages() }
            into.mkdirs()
            var bytes = 0L
            pages.forEachIndexed { i, page ->
                if (cancelled) throw InterruptedException()
                if (full()) throw NoRoom()
                val file = File(into, "%04d".format(i))
                // Kept from before it was interrupted.
                if (!file.exists()) fetch(httpFor(page.headers).createDataSource(), page.url, file)
                bytes += file.length()
                listener?.onProgress(C.LENGTH_UNSET.toLong(), bytes, 100f * (i + 1) / pages.size)
            }
        }

        private fun fetch(source: DataSource, url: String, file: File) {
            // Beside the folder, so what is in it is always a whole page.
            val part = File(into.parentFile, "${into.name}.part")
            DataSourceInputStream(source, DataSpec(Uri.parse(url))).use { from ->
                from.open()
                val type = source.responseHeaders.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value?.firstOrNull().orEmpty()
                if (type.startsWith("text/")) throw IOException("A page came as $type")
                part.outputStream().use { from.copyTo(it) }
            }
            if (!part.renameTo(file)) throw IOException("Couldn't keep ${file.name}")
        }

        override fun cancel() {
            cancelled = true
        }

        override fun remove() {
            File(into.parentFile, "${into.name}.part").delete()
            into.deleteRecursively()
        }
    }
}

@OptIn(UnstableApi::class)
private suspend fun DownloadHelper.awaitPrepared() = suspendCancellableCoroutine { waiting ->
    prepare(object : DownloadHelper.Callback {
        override fun onPrepared(helper: DownloadHelper, tracksInfoAvailable: Boolean) = waiting.resume(Unit)
        override fun onPrepareError(helper: DownloadHelper, e: IOException) = waiting.resumeWithException(e)
    })
}

/** Keeps the app alive while it downloads, with a notification that shows how far it is. */
@OptIn(UnstableApi::class)
class DownloadsService : DownloadService(1, DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL, "downloads", R.string.downloads_title, 0) {
    override fun getDownloadManager() = Downloads.manager

    // Without one, downloads wait for the app to be opened again after the system closes it.
    override fun getScheduler(): Scheduler? = null

    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification {
        val open = android.app.PendingIntent.getActivity(this, 0, android.content.Intent(this, MainActivity::class.java), android.app.PendingIntent.FLAG_IMMUTABLE)
        return DownloadNotificationHelper(this, "downloads").buildProgressNotification(this, R.drawable.ic_download, open, null, downloads, notMetRequirements)
    }

    // Android 15 gives such a service six hours a day; the rest waits for the app to be opened.
    override fun onTimeout(startId: Int, fgsType: Int) {
        Downloads.manager.pauseDownloads()
        stopSelf()
    }
}
