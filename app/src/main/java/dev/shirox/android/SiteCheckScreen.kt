package dev.shirox.android

import android.annotation.SuppressLint
import android.net.Uri
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.shirox.core.moduleSetClearance

/** A module's site wants its visitor checked first, at [url]. */
class SiteCheck(val url: String) : Exception()

/** Files that can't show a check page; the site's front page stands in for them. */
private val media = setOf("m3u8", "m3u", "ts", "m4s", "mp4", "mkv", "webm", "aac", "mp3", "key", "vtt", "srt", "ass", "jpg", "jpeg", "png", "webp", "gif", "avif")

/**
 * The site's own check page, for the user to pass. The module's requests then go on with the pass
 * this page was given. The web view is left as it comes, User-Agent included: the pass is tied to it.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SiteCheckScreen(url: String, done: () -> Unit) {
    val finish by rememberUpdatedState(done)
    val site = Uri.parse(url)
    val page = if (site.lastPathSegment?.substringAfterLast('.', "")?.lowercase() in media) "${site.scheme}://${site.host}/" else url
    var web by remember { mutableStateOf<WebView?>(null) }
    Column(Modifier.systemBarsPadding().imePadding()) {
        Text(
            stringResource(if (isTv()) R.string.check_hint_tv else R.string.check_hint, site.host.orEmpty()),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(16.dp),
        )
        RemotePointer({ web }) {
            AndroidView(
                factory = { context ->
                    WebView(context).apply {
                        web = this
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            private var failed = false
                            private var passed = false

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                if (request.isForMainFrame) failed = true
                            }

                            override fun onPageFinished(view: WebView, address: String) {
                                if (failed) {
                                    failed = false
                                    return
                                }
                                // Cloudflare's check pages carry this; once passed, the site's own page loads.
                                view.evaluateJavascript("typeof window._cf_chl_opt") { type ->
                                    if (type != "\"undefined\"" || passed) return@evaluateJavascript
                                    passed = true
                                    moduleSetClearance(
                                        Uri.parse(address).host.orEmpty(),
                                        CookieManager.getInstance().getCookie(address).orEmpty(),
                                        view.settings.userAgentString,
                                    )
                                    finish()
                                }
                            }
                        }
                        loadUrl(page)
                    }
                },
                onRelease = { it.destroy() },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * On a TV, a pointer over a web page: the arrows move it, OK taps under it, and at the top or
 * bottom edge the page scrolls. A remote has no other way to a control inside a site's frames.
 */
@Composable
private fun RemotePointer(web: () -> WebView?, content: @Composable () -> Unit) {
    if (!isTv()) return content()
    val focus = remember { FocusRequester() }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val step = with(LocalDensity.current) { 16.dp.toPx() }
        var at by remember { mutableStateOf(Offset(width / 2, height / 2)) }
        Box(
            Modifier.fillMaxSize().focusRequester(focus).onPreviewKeyEvent { key ->
                val event = key.nativeKeyEvent
                val move = when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> Offset(-step, 0f)
                    KeyEvent.KEYCODE_DPAD_RIGHT -> Offset(step, 0f)
                    KeyEvent.KEYCODE_DPAD_UP -> Offset(0f, -step)
                    KeyEvent.KEYCODE_DPAD_DOWN -> Offset(0f, step)
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (event.action == KeyEvent.ACTION_UP) web()?.touch(at.x, at.y)
                        return@onPreviewKeyEvent true
                    }
                    else -> return@onPreviewKeyEvent false
                }
                if (event.action == KeyEvent.ACTION_DOWN) {
                    // Held, it speeds up, or crossing the screen takes too long.
                    val next = at + move * (1f + event.repeatCount.coerceAtMost(12) / 4f)
                    at = Offset(next.x.coerceIn(0f, width - 1), next.y.coerceIn(0f, height - 1))
                    if (next.y != at.y) web()?.scrollBy(0, (next.y - at.y).toInt())
                }
                true
            }.focusable(),
        ) {
            content()
            Box(
                Modifier.offset { IntOffset(at.x.toInt() - 10.dp.roundToPx(), at.y.toInt() - 10.dp.roundToPx()) }
                    .size(20.dp).background(Color.White.copy(alpha = 0.6f), CircleShape).border(2.dp, Color.Black, CircleShape),
            )
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}

/** A tap at a point in the view's own pixels. */
fun WebView.touch(x: Float, y: Float) {
    val time = SystemClock.uptimeMillis()
    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
        val touch = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, x, y, 0)
        touch.source = InputDevice.SOURCE_TOUCHSCREEN
        dispatchTouchEvent(touch)
        touch.recycle()
    }
}
