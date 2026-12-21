package dev.shirox.android

import dev.shirox.core.MediaTitle
import dev.shirox.core.anilistDisplayTitle
import dev.shirox.core.anilistPlainDescription
import dev.shirox.core.hlsDefaultAudio
import dev.shirox.core.hlsSelectVariant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Calls the Rust core through the generated Kotlin bindings, loading the Mac build of the library
 * (Gradle points jna.library.path at ../shirox-core/target/debug). This checks the bindings and
 * the FFI boundary; the parsing itself is tested in Rust.
 */
class CoreBindingsTest {
    @Test
    fun selectsVariantAndAudioAcrossTheBoundary() {
        val master = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",NAME="日本語",LANGUAGE="ja",DEFAULT=YES,URI="ja.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=854x480,AUDIO="a"
            480.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2800000,RESOLUTION=1280x720,AUDIO="a"
            720.m3u8
        """.trimIndent()
        val choice = hlsSelectVariant(master, "https://cdn.example/v/master.m3u8", "720")!!
        assertEquals("https://cdn.example/v/720.m3u8", choice.video)
        assertEquals(2800000uL, choice.bandwidth)
        assertEquals("日本語", choice.audioRenditions.single().name)
        assertEquals("https://cdn.example/v/ja.m3u8", hlsDefaultAudio(choice))
        assertNull(hlsSelectVariant("#EXTM3U\n#EXTINF:4,\na.ts", "https://x/", "highest"))
    }

    @Test
    fun anilistHelpers() {
        val title = MediaTitle(romaji = "Sousou no Frieren", english = null, native = "葬送のフリーレン")
        assertEquals("葬送のフリーレン", anilistDisplayTitle(title, listOf("native")))
        assertEquals("Sousou no Frieren", anilistDisplayTitle(title, listOf("english")))
        assertEquals("A\n\nB", anilistPlainDescription("A<br><br><i>B</i>"))
    }
}
