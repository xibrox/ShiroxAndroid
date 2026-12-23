package dev.shirox.android

import dev.shirox.core.EpisodeLink
import org.junit.Assert.assertEquals
import org.junit.Test

class WatchedEpisodesTest {
    private fun episode(number: Double, href: String) = EpisodeLink(number, href, null)

    @Test
    fun aNumberCountsOnlyWhereItMeansOneEpisode() {
        val list = listOf(episode(1.0, "s1e1"), episode(2.0, "s1e2"), episode(2.5, "extra"), episode(1.0, "s2e1"))
        // Season 1's first episode watched here, episodes 1 and 2 in another module.
        assertEquals(setOf("s1e1", "s1e2"), watchedEpisodes(list, setOf("s1e1")) { it <= 2 })
    }
}
