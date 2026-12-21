package dev.shirox.android

import dev.shirox.core.MangaChapter
import dev.shirox.core.ReadingProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextToReadTest {
    private val chapters = listOf("a", "b", "c").map { MangaChapter(it, null, it, null) }
    private fun place(chapter: String, page: Int) = ReadingProgress("m", "/m", "T", null, chapter, "C", page, 0.0, 10, 0)

    @Test
    fun goesOnWhereReadingStopped() {
        assertEquals("a", nextToRead(chapters, null, emptySet())?.href)
        assertEquals("b", nextToRead(chapters, place("b", 4), setOf("a"))?.href)
        assertEquals("reading a read chapter again stays in it", "b", nextToRead(chapters, place("b", 4), setOf("a", "b"))?.href)
        assertEquals("c", nextToRead(chapters, place("b", 9), setOf("b"))?.href)
        assertNull("caught up", nextToRead(chapters, place("c", 9), setOf("c")))
        assertEquals("a chapter the module dropped", "a", nextToRead(chapters, place("gone", 9), emptySet())?.href)
    }
}
