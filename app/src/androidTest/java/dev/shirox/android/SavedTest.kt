package dev.shirox.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.shirox.core.MangaChapter
import dev.shirox.core.SearchItem
import dev.shirox.core.StreamResult
import dev.shirox.core.SubtitleTrack
import dev.shirox.core.WatchProgress
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** On a device for its JSON. How to run it without losing the app's data is in [WebFetchTest]. */
@RunWith(AndroidJUnit4::class)
class SavedTest {
    @Test
    fun aDownloadKnowsWhatItIsOf() {
        val stream = StreamResult("Dub", "https://a/v", mapOf("Referer" to "https://a/"), "https://a/1.vtt", mapOf("X" to "y"), listOf(SubtitleTrack(null, "https://a/2.vtt", emptyMap())), null)
        val progress = WatchProgress("k", "T", null, 7, "m", "/d", 3, false, "/e", "Dub", 0.0, 0.0, null, true, 0)
        val chapter = MangaChapter("/c", 12.5, "12.5", null)
        val all = listOf(
            Saved.Episode(stream, progress),
            Saved.Episode(stream.copy(title = null, subtitle = null), progress.copy(imageUrl = "i", anilistId = null, streamTitle = null, totalEpisodes = 12, isAiring = null)),
            Saved.Chapter("m", SearchItem("T", "", "/m"), chapter),
            Saved.Chapter("m", SearchItem("T", "i", "/m"), chapter.copy(number = null, title = "Extra")),
        )
        assertEquals(all, all.map { Saved.parse(it.toJson()) })
    }
}
