package dev.shirox.android

import androidx.compose.ui.graphics.Color
import dev.shirox.core.SkipKind
import dev.shirox.core.SkipSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkTintTest {
    @Test
    fun takesTheStrongestColourPaleAndADarkOneBelow() {
        val grey = 0xFF808080.toInt()
        val tint = ArtworkTint.of(IntArray(96) { if (it == 5) 0xFFFF0000.toInt() else if (it >= 64) 0xFF0000FF.toInt() else grey })
        assertEquals(Color.hsv(0f, 0.5f, 1f), tint.accent)
        assertEquals(Color.hsv(240f, 0.75f, 0.2f), tint.ink)
    }

    @Test
    fun staysWhiteWithoutColour() = assertEquals(Color.White, ArtworkTint.of(IntArray(96) { 0xFF404040.toInt() }).accent)

    @Test
    fun partsTheTimeLine() {
        val all = listOf(SkipSegment(SkipKind.CREDITS, 900, null), SkipSegment(SkipKind.INTRO, 0, 250))
        assertEquals(listOf(0f, 0.25f, 0.9f, 1f), pieces(all, 1000))
        assertTrue(pieces(all, 0) == listOf(0f, 1f))
    }
}
