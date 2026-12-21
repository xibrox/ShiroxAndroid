package dev.shirox.android

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomTest {
    private fun zoom() = Zoom().apply { width = 1000f; height = 2000f }

    @Test
    fun keepsThePointUnderTheFingerAndStaysOnTheContent() {
        val zoom = zoom()
        zoom.by(2f, Offset(500f, 1000f))
        assertEquals(Offset(-500f, -1000f), zoom.offset)
        zoom.move(Offset(9999f, -9999f))
        assertEquals("stops at the edges", Offset(0f, -2000f), zoom.offset)
        val under = (Offset(300f, 400f) - zoom.offset) / zoom.scale
        zoom.by(1.25f, Offset(300f, 400f))
        assertEquals(under, (Offset(300f, 400f) - zoom.offset) / zoom.scale)
        zoom.by(10f, Offset.Zero)
        assertEquals(3f, zoom.scale)
        zoom.by(0.01f, Offset(700f, 700f))
        assertEquals("back to the whole page", 1f to Offset.Zero, zoom.scale to zoom.offset)
    }
}
