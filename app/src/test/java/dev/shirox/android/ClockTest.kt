package dev.shirox.android

import org.junit.Assert.assertEquals
import org.junit.Test

class ClockTest {
    @Test
    fun hoursOnlyWhenThereAreAny() {
        assertEquals("0:00", clock(-5))
        assertEquals("2:03", clock(123_999))
        assertEquals("59:59", clock(3_599_000))
        assertEquals("1:00:07", clock(3_607_000))
    }
}
