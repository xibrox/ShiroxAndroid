package dev.shirox.android

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The hidden web view on a real device. Gradle's connectedAndroidTest uninstalls the app
 * afterwards, sign-in and progress included; on a device in use, install both APKs with `adb
 * install -r` and run `adb shell am instrument -w dev.shirox.android.test/androidx.test.runner.AndroidJUnitRunner`.
 */
@RunWith(AndroidJUnit4::class)
class WebFetchTest {
    private val fetcher = HiddenWebFetcher(InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application)

    private fun load(html: String, options: JSONObject) = JSONObject(fetcher.fetch("", options.put("htmlContent", html).toString()))

    @Test
    fun stopsAtTheCutoffAndSeesInsideFrames() {
        val started = System.currentTimeMillis()
        val r = load(
            """<iframe srcdoc="<button onclick=&quot;fetch('https://example.com/in-frame.m3u8')&quot;>Go</button>"></iframe>""",
            JSONObject().put("timeoutSeconds", 20).put("cutoff", ".M3U8"),
        )
        assertEquals(r.toString(), "https://example.com/in-frame.m3u8", r.optString("cutoffUrl"))
        assertTrue("stops at once", System.currentTimeMillis() - started < 15_000)
    }

    @Test
    fun waitsClicksAndReturnsHtml() {
        val r = load(
            """<p id="late" style="display:none">x</p><div id="go">Go</div><script>
               var stream = "https://example.com/mentioned.mp4";
               setTimeout(function () { late.style.display = "block"; }, 2500);
               go.addEventListener("click", function () { document.title = "x"; document.body.append("clicked-it"); });
               </script>""",
            JSONObject().put("timeoutSeconds", 6).put("returnHTML", true)
                .put("waitForSelectors", JSONArray(listOf("#late", "#never"))).put("clickSelectors", JSONArray(listOf("#go"))).put("maxWaitTime", 2),
        )
        assertTrue(r.toString(), r.getString("html").contains("clicked-it"))
        assertTrue(r.getJSONObject("waitResults").getBoolean("#late"))
        assertFalse(r.getJSONObject("waitResults").getBoolean("#never"))
        assertEquals("#go", r.getJSONArray("elementsClicked").getString(0))
        assertTrue(r.getJSONArray("requests").toString().contains("mentioned.mp4"))
    }

    @Test
    fun refusesFiles() {
        val r = JSONObject(fetcher.fetch("file:///data/data/dev.shirox.android/files/library.json", "{}"))
        assertFalse(r.getBoolean("success"))
    }
}
