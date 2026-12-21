package dev.shirox.android

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dev.shirox.core.WebFetcher
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Signs web pages out everywhere: one cookie jar serves every web view in the app. */
fun clearWebSession(done: () -> Unit = {}) {
    WebStorage.getInstance().deleteAllData()
    CookieManager.getInstance().removeAllCookies { done() }
}

/**
 * networkFetch for modules: loads a page out of sight and collects the addresses it requests,
 * the way NetworkFetch.swift does.
 */
class HiddenWebFetcher(private val context: Application) : WebFetcher {
    private val main = Handler(Looper.getMainLooper())
    private var cleared = false

    override fun fetch(url: String, options: String): String = try {
        val o = JSONObject(options)
        // Modules' limits (often 7 s) suit a phone, and a TV can need 11 s to get there. With a
        // cutoff the load ends as soon as it's seen, so more time only costs when it never comes.
        val patience = if (o.optText("cutoff") != null) 2 else 1
        // Under the 120 s a module call may take in the core.
        val seconds = (o.optDouble("timeoutSeconds", 10.0) * patience).coerceIn(1.0, 110.0)
        val answer = CompletableFuture<JSONObject>()
        var page: HiddenPage? = null
        main.post {
            val start = {
                try {
                    page = HiddenPage(context, url, o, (seconds * 1000).toLong(), answer)
                } catch (e: Exception) {
                    answer.completeExceptionally(e)
                }
            }
            // A module mustn't find the user signed in to AniList from the app's own login page.
            if (cleared) start() else clearWebSession { start() }
            cleared = true
        }
        try {
            answer.get((seconds * 1000).toLong() + 5_000, TimeUnit.MILLISECONDS)
        } finally {
            main.post { page?.close() }
        }
    } catch (e: Exception) {
        JSONObject().put("success", false).put("error", e.message ?: e.toString())
    }.toString()
}

private const val BRIDGE = "ShiroxWeb"

/** Runs in every frame before the page's own scripts: finds stream addresses it only mentions, and presses play. */
private const val PAGE_SCRIPT = """(function () {
  try { Object.defineProperty(navigator, "webdriver", { get: function () { return undefined; } }); } catch (e) {}
  try { Object.defineProperty(document, "visibilityState", { get: function () { return "visible"; } }); } catch (e) {}
  try { Object.defineProperty(document, "hidden", { get: function () { return false; } }); } catch (e) {}
  if (!window.chrome) window.chrome = { runtime: {} };
  function scan(text) {
    var found = String(text || "").replace(/\\\//g, "/").match(/https?:\/\/[^\s"'<>\\]+\.(m3u8|ts|mp4|webm|mkv)[^\s"'<>\\]*/gi);
    if (found) found.forEach(function (u) { $BRIDGE.found(u); });
  }
  var open = XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open = function () {
    this.addEventListener("load", function () { try { scan(this.responseText); } catch (e) {} });
    return open.apply(this, arguments);
  };
  function look() {
    Object.keys(window).forEach(function (k) { try { if (typeof window[k] === "string") scan(window[k]); } catch (e) {} });
    document.querySelectorAll("script").forEach(function (s) { scan(s.textContent); });
    try { scan(JSON.stringify(window.jwplayer().getPlaylist())); } catch (e) {}
    document.querySelectorAll('button, [data-play], .jwplayer, .player, [id*="player"], [class*="play"], [aria-label*="play" i], div[onclick], span[onclick], a[onclick]')
      .forEach(function (e) { try { e.click(); } catch (x) {} });
    document.querySelectorAll("video").forEach(function (v) { try { v.muted = true; v.play().catch(function () {}); } catch (e) {} });
  }
  [500, 1500, 3000].forEach(function (ms) { setTimeout(look, ms); });
})();"""

/** Waits for selectors to show, then clicks others, and reports both. */
private const val WAIT_AND_CLICK = """(function (waits, clicks, seconds) {
  var seen = {}, start = Date.now();
  waits.forEach(function (s) { seen[s] = false; });
  function shown(e) { return e && e.offsetParent !== null; }
  (function check() {
    waits.forEach(function (s) { if (Array.prototype.some.call(document.querySelectorAll(s), shown)) seen[s] = true; });
    if (!waits.every(function (s) { return seen[s]; }) && Date.now() - start < seconds * 1000) { setTimeout(check, 100); return; }
    var clicked = clicks.filter(function (s) {
      var targets = Array.prototype.filter.call(document.querySelectorAll(s), shown);
      targets.forEach(function (e) { e.click(); });
      return targets.length > 0;
    });
    $BRIDGE.clicked(JSON.stringify({ waitResults: seen, elementsClicked: clicked }));
  })();
})"""

/** One page load. Made and closed on the main thread; [answer] completes at the cutoff or the timeout. */
@SuppressLint("SetJavaScriptEnabled")
private class HiddenPage(
    context: Context,
    private val url: String,
    private val options: JSONObject,
    timeoutMs: Long,
    private val answer: CompletableFuture<JSONObject>,
) {
    private val main = Handler(Looper.getMainLooper())
    private val requests = LinkedHashSet<String>()
    private val cutoff = options.optText("cutoff")
    private val html = options.optText("htmlContent")
    @Volatile private var clicks = JSONObject()
    private var web: WebView? = null

    init {
        // Only the web: a module has no business with file:// or content:// pages.
        require(html != null || Uri.parse(url).scheme in setOf("http", "https")) { "Not a web address: $url" }
        val headers = options.optJSONObject("headers")?.let { h -> h.keys().asSequence().associateWith { h.getString(it) } }.orEmpty()
        fun header(name: String) = headers.entries.firstOrNull { it.key.equals(name, true) }?.value
        val view = WebView(context)
        web = view
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            userAgentString = header("User-Agent") ?: USER_AGENT
            // Pop-ups come to onCreateWindow, which refuses them; without this they'd replace the page.
            setSupportMultipleWindows(true)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) WebViewCompat.setAudioMuted(view, true)
        view.addJavascriptInterface(Bridge(), BRIDGE)
        var everyFrame = false
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(view, PAGE_SCRIPT, setOf("*"))
            everyFrame = true
        }
        view.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                // shortcut: a web view too old for document-start scripts runs it in the main frame only.
                if (!everyFrame) view.evaluateJavascript(PAGE_SCRIPT, null)
            }

            /** Every request, embedded players' included. On a background thread. */
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                add(request.url.toString())
                return null
            }

            // Leaves intent:// and store links alone rather than opening other apps.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                request.url.scheme !in setOf("http", "https", "about", "data", "blob")

            // Unhandled, a crashed page would take the app down with it.
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                answer.completeExceptionally(IllegalStateException("The page crashed"))
                return true
            }
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult) = refuse(result)
            override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult) = refuse(result)
            override fun onJsBeforeUnload(view: WebView, url: String, message: String, result: JsResult) = refuse(result)
            override fun onJsPrompt(view: WebView, url: String, message: String, value: String?, result: JsPromptResult) = refuse(result)

            private fun refuse(result: JsResult): Boolean {
                result.cancel()
                return true
            }
        }
        // Never on screen, but pages need a size for their players to appear.
        view.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, 1920, 1080)

        if (html != null) {
            view.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
        } else {
            CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
            header("Cookie")?.split(";")?.map(String::trim)?.filter(String::isNotEmpty)?.forEach {
                CookieManager.getInstance().setCookie(url, "$it; path=/")
            }
            val sent = headers.filterKeys { !it.equals("Cookie", true) && !it.equals("User-Agent", true) }
            view.loadUrl(url, if (header("Referer") == null) sent + ("Referer" to "https://www.google.com/") else sent)
        }
        val waits = options.optJSONArray("waitForSelectors") ?: JSONArray()
        val targets = options.optJSONArray("clickSelectors") ?: JSONArray()
        if (waits.length() + targets.length() > 0) {
            main.postDelayed({ web?.evaluateJavascript("$WAIT_AND_CLICK($waits, $targets, ${options.optDouble("maxWaitTime", 5.0)})", null) }, 2_000)
        }
        main.postDelayed(::timedOut, timeoutMs)
    }

    private inner class Bridge {
        @JavascriptInterface
        fun found(address: String) = add(address)

        @JavascriptInterface
        fun clicked(json: String) {
            runCatching { clicks = JSONObject(json) }
        }
    }

    private fun add(address: String) {
        val isNew = synchronized(requests) { requests.add(address) }
        if (isNew && cutoff != null && address.contains(cutoff, ignoreCase = true)) main.post { finish(null, address) }
    }

    private fun timedOut() {
        val view = web ?: return
        if (!options.optBoolean("returnHTML")) return finish(null, null)
        view.evaluateJavascript("document.documentElement.outerHTML") { finish(JSONTokener(it).nextValue() as? String, null) }
    }

    private fun finish(pageHtml: String?, cutoffUrl: String?) {
        val view = web ?: return
        val address = view.url ?: url
        val cookies = if (!options.optBoolean("returnCookies")) null else {
            CookieManager.getInstance().getCookie(address)?.split(";")
                ?.associate { it.substringBefore("=").trim() to it.substringAfter("=", "") }
        }
        answer.complete(
            JSONObject()
                .put("success", true)
                .put("url", if (html != null) "data:text/html;charset=utf-8,<html_content>" else address)
                .put("requests", JSONArray(synchronized(requests) { requests.toList() }))
                .putOpt("html", pageHtml)
                .putOpt("cookies", cookies?.let(::JSONObject))
                .putOpt("cutoffUrl", cutoffUrl)
                .putOpt("waitResults", clicks.opt("waitResults"))
                .putOpt("elementsClicked", clicks.opt("elementsClicked")),
        )
        close()
    }

    fun close() {
        web?.destroy()
        web = null
        main.removeCallbacksAndMessages(null)
    }
}

/** A non-empty string; org.json turns a JSON null into the text "null". */
private fun JSONObject.optText(key: String): String? = if (isNull(key)) null else optString(key).ifEmpty { null }
