package dev.shirox.android

import dev.shirox.core.EpisodeLink
import dev.shirox.core.WatchProgress
import org.junit.Assert.assertEquals
import org.junit.Test

class SeasonsTest {
    private fun list(vararg numbers: Int) = numbers.mapIndexed { i, n -> EpisodeLink(n.toDouble(), "/$i", null) }

    private fun next(number: Int, after: String?) = WatchProgress("k", "T", null, null, "m", "/d", number, false, null, null, 0.0, 0.0, null, null, 0, afterHref = after)

    @Test
    fun numbersStartingAgainAreSeasons() {
        assertEquals(listOf(3, 2, 1), list(1, 2, 3, 1, 2, 1).seasons().map { it.size })
        assertEquals(listOf(2, 2), list(1, 2, 0, 1).seasons().map { it.size })
        // Newest first, or out of order, is one list.
        assertEquals(1, list(3, 2, 1).seasons().size)
        assertEquals(1, list(1, 2, 5, 4, 6).seasons().size)
        assertEquals(1, list(7, 8, 9).seasons().size)
    }

    @Test
    fun theNextEpisodeGoesOnIntoTheNextSeason() {
        val episodes = list(1, 2, 1, 2)
        assertEquals(1, episodes.indexOf(next(2, "/0")))
        assertEquals(2, episodes.indexOf(next(3, "/1")))
        assertEquals(3, episodes.indexOf(next(2, "/2")))
        assertEquals(-1, episodes.indexOf(next(3, "/3")))
        // One season goes by the number, as an episode can be missing.
        assertEquals(1, list(1, 3).indexOf(next(3, "/0")))
        assertEquals(-1, list(1, 3).indexOf(next(2, "/0")))
    }

    @Test
    fun modulesSayWhatTheyHaveInTheirOwnWords() {
        assertEquals(setOf(ModuleKind.TITLES), kindsOf("Movie/TV"))
        assertEquals(setOf(ModuleKind.TITLES, ModuleKind.ANIME), kindsOf("shows/movies/anime"))
        assertEquals(setOf(ModuleKind.MANGA), kindsOf("mangas"))
        assertEquals(setOf(ModuleKind.LIVE), kindsOf("live"))
        assertEquals(setOf(ModuleKind.ANIME), kindsOf("Anime"))
        assertEquals(setOf(ModuleKind.ANIME), kindsOf(""))
        assertEquals(emptySet<ModuleKind>(), kindsOf("novels"))
    }
}
