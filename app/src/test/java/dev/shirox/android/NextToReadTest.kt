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

    @Test
    fun goesOnFromAniListWhenThatIsFurther() {
        val numbered = listOf("0" to 0.0, "1" to 1.0, "1.5" to 1.5, "2" to 2.0, "x" to null).map { (n, number) -> MangaChapter(n, number, n, null) }
        fun next(place: ReadingProgress?, read: Set<String>, tracked: Int) = nextToRead(numbered, place, read, tracked)?.href
        assertEquals("not on the list, or signed out", "0", next(null, emptySet(), 0))
        assertEquals("an extra after the last one read", "1.5", next(null, emptySet(), 1))
        assertEquals("read further elsewhere", "1.5", next(place("0", 4), emptySet(), 1))
        assertEquals("read further here", "2", next(place("2", 4), emptySet(), 1))
        assertEquals("the module has nothing newer", "0", next(null, emptySet(), 9))
        assertNull("caught up here", next(place("x", 9), setOf("x"), 1))
        assertEquals("no numbers to go by", "a", nextToRead(chapters, null, emptySet(), 2)?.href)
    }
}
