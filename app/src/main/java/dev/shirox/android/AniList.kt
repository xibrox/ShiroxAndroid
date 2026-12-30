package dev.shirox.android

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.shirox.core.AniListException
import dev.shirox.core.LibraryException
import dev.shirox.core.ListEntry
import dev.shirox.core.ListState
import dev.shirox.core.ListStatus
import dev.shirox.core.MangaLink
import dev.shirox.core.Media
import dev.shirox.core.SearchItem
import dev.shirox.core.TrackResult
import dev.shirox.core.WatchProgress
import dev.shirox.core.anilistDisplayTitle
import dev.shirox.core.anilistLoginUrl
import dev.shirox.core.anilistSameTitle
import dev.shirox.core.anilistTokenFromCallback
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** The AniList sign-in, kept in a file Android leaves out of its cloud backups. */
object Account {
    data class SignedIn(val token: String, val name: String, val refused: Boolean = false)

    /** Where [Core.cached] keeps the user's lists. */
    fun listKey(manga: Boolean) = if (manga) "mangaList" else "animeList"

    fun forgetLists() {
        Core.forget(listKey(manga = false))
        Core.forget(listKey(manga = true))
    }

    private lateinit var app: Application
    private lateinit var file: File
    private val state = mutableStateOf<SignedIn?>(null)
    val current: SignedIn? get() = state.value

    fun init(context: Context) {
        app = context.applicationContext as Application
        file = File(context.noBackupFilesDir, "anilist.json")
        state.value = runCatching { JSONObject(file.readText()).run { SignedIn(getString("token"), getString("name")) } }.getOrNull()
    }

    fun signIn(token: String, name: String) {
        file.writeText(JSONObject().put("token", token).put("name", name).toString())
        state.value = SignedIn(token, name)
        // The token is all the app needs, and modules' hidden pages share these cookies.
        clearWebSession()
    }

    fun signOut() {
        file.delete()
        state.value = null
        // So the next sign-in can be someone else.
        clearWebSession()
    }

    /** Starts a page's visit to an entry, forgetting the last one: where [Core.cached] keeps what is asked for it. */
    fun visitEntry(mediaId: Long): String {
        sent.remove(mediaId)
        return "entry:$mediaId".also { Core.forget(it) }
    }

    // These block: call them off the main thread, and only when signed in.

    fun list(manga: Boolean): List<ListEntry> = signedIn { if (manga) Core.anilist.mangaList(it) else Core.anilist.animeList(it) }

    fun listState(mediaId: Long): ListState = signedIn { Core.anilist.listState(it, mediaId) }

    fun saveEntry(mediaId: Long, status: ListStatus, progress: Int) {
        signedIn { Core.anilist.saveEntry(it, mediaId, status, progress, null) }
        changed(mediaId, status, progress)
    }

    /** What was sent since a page last asked, so it shows a change made while it was open. */
    val sent = mutableStateMapOf<Long, Pair<ListStatus, Int>>()

    private fun changed(mediaId: Long, status: ListStatus, progress: Int) {
        sent[mediaId] = status to progress
        // So the library reads it again.
        forgetLists()
    }

    private fun <T> signedIn(call: (String) -> T): T {
        val account = checkNotNull(current) { "Not signed in to AniList" }
        try {
            return call(account.token)
        } catch (e: AniListException.TokenRejected) {
            // Settings then offers to sign in again.
            state.value = account.copy(refused = true)
            throw e
        }
    }

    /** Moves the AniList entry to a finished episode, in the background. */
    fun track(progress: WatchProgress) {
        val account = current ?: run {
            Log.d("Shirox", "AniList: not signed in, episode not sent")
            return
        }
        val id = progress.anilistId ?: run {
            Log.d("Shirox", "AniList: ${progress.mediaTitle} has no AniList id, episode not sent")
            return
        }
        val what = "${progress.mediaTitle} episode ${progress.episodeNumber}"
        if (progress.isExtra) {
            Log.d("Shirox", "AniList: an extra after $what, not sent")
            return
        }
        Log.d("Shirox", "AniList: sending $what")
        Core.background.launch {
            send(what, id, R.string.anilist_saved) {
                Core.anilist.trackEpisode(account.token, id, progress.episodeNumber, progress.totalEpisodes, progress.isAiring == true, true)
            }
        }
    }

    /** Moves the AniList entry a manga is linked to on to a finished chapter, in the background. */
    fun track(moduleId: String, manga: SearchItem, chapter: Double) {
        val account = current ?: return
        val what = "${manga.title} chapter $chapter"
        // 12.5 is an extra after 12; a prologue numbered 0 is nothing to count yet.
        val number = chapter.toInt()
        if (number < 1) return
        Core.background.launch {
            val id = try {
                mangaLink(moduleId, manga)?.anilistId
            } catch (e: Exception) {
                Log.w("Shirox", "Looking up ${manga.title} on AniList failed", e)
                toast(app.getString(R.string.anilist_update_failed))
                return@launch
            }
            if (id == null) Log.d("Shirox", "AniList: $what not sent, the manga isn't linked")
            else send(what, id, R.string.anilist_saved_chapter) { Core.anilist.trackChapter(account.token, id, number) }
        }
    }

    /**
     * The AniList entry a module's manga is: the one saved, else the one with the very same title,
     * which is then saved. None when there isn't one, for the user to choose. Blocking.
     */
    fun mangaLink(moduleId: String, manga: SearchItem): MangaLink? =
        Core.library.mangaLink(moduleId, manga.href)
            ?: anilistSameTitle(manga.title, Core.anilist.searchManga(manga.title))?.let { linkManga(moduleId, manga, it) }

    /** Where [Core.cached] keeps [mangaLink]'s answer. */
    fun linkKey(moduleId: String, manga: SearchItem) = "mangaLink:$moduleId:${manga.href}"

    /** Links a manga to an AniList entry, or with none, to nothing: it's then never tracked. */
    fun linkManga(moduleId: String, manga: SearchItem, media: Media?): MangaLink {
        val title = media?.let { anilistDisplayTitle(it.title, Settings.titlePriority) } ?: manga.title
        val link = MangaLink(moduleId, manga.href, media?.id, title)
        try {
            Core.library.setMangaLink(link)
        } catch (e: LibraryException) {
            Log.w("Shirox", "Saving a manga's AniList link failed", e)
        }
        Core.forget(linkKey(moduleId, manga))
        return link
    }

    /** One update at a time, so a quickly finished next chapter can't be overtaken by the one before. */
    private val sending = Mutex()

    private suspend fun send(what: String, id: Long, saved: Int, call: () -> TrackResult) {
        try {
            val result = sending.withLock { call() }
            Log.i("Shirox", "AniList $what: $result")
            if (result is TrackResult.Saved) {
                changed(id, result.status, result.progress)
                toast(app.getString(saved, result.progress))
            }
        } catch (e: AniListException.TokenRejected) {
            withContext(Dispatchers.Main) { state.value = state.value?.copy(refused = true) }
            toast(app.getString(R.string.anilist_refused))
        } catch (e: Exception) {
            Log.w("Shirox", "Updating AniList failed", e)
            toast(app.getString(R.string.anilist_update_failed))
        }
    }

    private suspend fun toast(text: String) = withContext(Dispatchers.Main) { Toast.makeText(app, text, Toast.LENGTH_SHORT).show() }
}

private const val FOCUS_OUTLINE = """(function () {
  var style = document.createElement("style");
  style.textContent = ":focus:focus:focus { outline: 3px solid #fff !important; outline-offset: 3px !important; }";
  document.head.appendChild(style);
})()"""

/** Focuses the next (1) or previous (-1) visible control in reading order. */
private const val MOVE_FOCUS = """(function (step) {
  var all = Array.prototype.filter.call(
    // AniList's Login button is a div, and the Cloudflare check lives in a closed shadow root
    // inside #login-turnstile, so both are named here.
    document.querySelectorAll("a[href], button, input:not([type=hidden]), select, textarea, iframe, [role=button], form .submit, [id*=turnstile], [tabindex]:not([tabindex='-1'])"),
    function (e) {
      var r = e.getBoundingClientRect();
      return r.width > 0 && r.height > 0 && !e.disabled && getComputedStyle(e).visibility !== "hidden";
    });
  all.sort(function (a, b) {
    var ra = a.getBoundingClientRect(), rb = b.getBoundingClientRect();
    return Math.abs(ra.top - rb.top) > 8 ? ra.top - rb.top : ra.left - rb.left;
  });
  // Focus can sit inside a control (the Cloudflare check moves it into its frame).
  var active = document.activeElement;
  var at = -1;
  all.forEach(function (e, i) { if (e === active || e.contains(active)) at = i; });
  var next = all[at + step] || all[step > 0 ? 0 : all.length - 1];
  if (next) {
    if (next.tabIndex < 0) next.tabIndex = 0;
    next.focus();
    next.scrollIntoView({ block: "center" });
  }
})"""

/**
 * Where to tap the focused control, in CSS pixels. The Cloudflare check is tapped on its checkbox,
 * 30 px in from the widget's left edge; anything else in its middle.
 */
private const val FOCUSED_POINT = """(function (e) {
  if (!e || e === document.body) return null;
  var host = document.getElementById("login-turnstile");
  if (host && host.contains(e)) e = host;
  var check = e.tagName === "IFRAME" || /turnstile/.test(e.id);
  var r = (check && e.firstElementChild ? e.firstElementChild : e).getBoundingClientRect();
  var x = check ? r.left + Math.min(30, r.width / 2) : r.left + r.width / 2;
  return { x: x, y: r.top + r.height / 2, vw: window.innerWidth };
})(document.activeElement)"""

/**
 * A second AniList client, whose sign-in ends on AniList's own page with a code to copy, so a phone can do
 * all of it and send the TV the code. The usual one ends at a shirox: address, which only the app itself
 * can open. Until there is one, the TV's sign-in page is the only way.
 */
private const val PHONE_CLIENT_ID = ""

/** The code AniList shows is the token itself: three parts in Base64. */
private val tokenShape = Regex("[\\w-]+\\.[\\w-]+\\.[\\w-]+")

/** The page a phone sees at the TV's link drop address. [lead] goes before the form, as HTML. */
fun linkDropPage(context: Context, message: String?, note: Int, refused: Int, lead: String = ""): String {
    fun text(id: Int) = android.text.Html.escapeHtml(context.getString(id))
    val result = when (message) {
        LinkDrop.SENT -> text(R.string.link_drop_sent)
        LinkDrop.REFUSED -> text(refused)
        else -> ""
    }
    return """<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Shirox</title></head><body style="font-family:sans-serif;max-width:32em;margin:2em auto;padding:0 1em;background:#111;color:#eee">
<h2>${text(R.string.link_drop_title)}</h2>$lead<p>${text(note)}</p>
<form method="post"><textarea name="link" rows="5" style="width:100%;font-size:16px"></textarea>
<p><button style="font-size:18px;padding:.5em 1.5em">${text(R.string.link_drop_send)}</button></p></form>
<p><b>$result</b></p></body></html>"""
}

/** AniList's sign-in page. It ends at shirox://auth#access_token=…, which never loads. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun AniListLoginScreen(done: () -> Unit) {
    val finish by rememberUpdatedState(done)
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<Throwable?>(null) }
    val focus = remember { FocusRequester() }
    var web by remember { mutableStateOf<WebView?>(null) }
    // Anyone on the Wi-Fi can send one, so whose it is gets asked before it's used.
    var received by remember { mutableStateOf<String?>(null) }
    var sender by remember { mutableStateOf<Pair<String, String>?>(null) }
    val context = LocalContext.current
    val drop = remember {
        val byPhone = PHONE_CLIENT_ID.isNotEmpty()
        val lead = if (!byPhone) "" else {
            val label = android.text.Html.escapeHtml(context.getString(R.string.link_drop_open_anilist))
            """<p><a style="font-size:18px;color:#6cf" target="_blank" href="https://anilist.co/api/v2/oauth/authorize?client_id=$PHONE_CLIENT_ID&amp;response_type=token">$label</a></p>"""
        }
        LinkDrop({ linkDropPage(context, it, if (byPhone) R.string.link_drop_note_code else R.string.link_drop_note, R.string.link_drop_not_anilist, lead) }, { LinkDrop.isAniListLink(it) || tokenShape.matches(it) }) { link ->
            Handler(Looper.getMainLooper()).post { if (tokenShape.matches(link)) received = link else web?.loadUrl(link) }
        }
    }
    DisposableEffect(drop) { onDispose { drop.close() } }

    fun signIn(token: String) {
        checking = true
        scope.launch {
            try {
                val viewer = withContext(Dispatchers.IO) { Core.anilist.viewer(token) }
                Account.signIn(token, viewer.name)
                finish()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e
            } finally {
                checking = false
            }
        }
    }

    LaunchedEffect(received) {
        val token = received ?: return@LaunchedEffect
        received = null
        checking = true
        try {
            sender = token to withContext(Dispatchers.IO) { Core.anilist.viewer(token) }.name
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e
        } finally {
            checking = false
        }
    }
    sender?.let { (token, name) ->
        AlertDialog(
            onDismissRequest = { sender = null },
            title = { Text(stringResource(R.string.anilist_sign_in_as, name)) },
            confirmButton = {
                TextButton({
                    Account.signIn(token, name)
                    finish()
                }, Modifier) { Text(stringResource(R.string.settings_anilist_sign_in)) }
            },
            dismissButton = { TextButton({ sender = null }, Modifier) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    AndroidView(
        factory = { context ->
            object : WebView(context) {
                /**
                 * WebView has no remote navigation between a page's fields, only scrolling. Up and
                 * Down move focus to the previous or next visible control in reading order; OK taps
                 * the focused one, which is what opens the keyboard on a field and what ticks the
                 * Cloudflare check (a frame the page can't reach into).
                 */
                // Before the keyboard app: with a field focused it takes the arrows even while hidden.
                // While it's on screen the arrows are its own.
                override fun dispatchKeyEventPreIme(event: KeyEvent): Boolean = when {
                    ViewCompat.getRootWindowInsets(this)?.isVisible(WindowInsetsCompat.Type.ime()) == true -> super.dispatchKeyEventPreIme(event)
                    else -> remoteKey(event) ?: super.dispatchKeyEventPreIme(event)
                }

                /** Handles a remote key, or returns null to leave it to the page. */
                private fun remoteKey(event: KeyEvent): Boolean? = when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP -> {
                        if (event.action == KeyEvent.ACTION_DOWN) {
                            evaluateJavascript("$MOVE_FOCUS(${if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1})", null)
                        }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (event.action == KeyEvent.ACTION_UP) {
                            evaluateJavascript(FOCUSED_POINT) { json -> tap(json) }
                        }
                        true
                    }
                    else -> null
                }

                /** Taps where the page said its focused control is, in CSS pixels of a viewport [vw] wide. */
                private fun tap(json: String?) {
                    val point = runCatching { JSONObject(json ?: return) }.getOrNull() ?: return
                    val scale = width / point.getDouble("vw")
                    touch((point.getDouble("x") * scale).toFloat(), (point.getDouble("y") * scale).toFloat())
                }
            }.apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient = object : WebViewClient() {
                    // AniList barely marks the focused field; from a sofa it needs an outline. The selector
                    // repeats :focus to outrank the page's own field styles.
                    override fun onPageFinished(view: WebView, url: String) {
                        view.evaluateJavascript(FOCUS_OUTLINE, null)
                    }

                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val url = request.url.toString()
                        if (!url.startsWith("shirox:")) return false
                        // No token: the user said no on AniList's page.
                        anilistTokenFromCallback(url)?.let(::signIn) ?: finish()
                        return true
                    }
                }
                loadUrl(anilistLoginUrl())
                web = this
            }
        },
        modifier = Modifier.fillMaxSize().systemBarsPadding().imePadding().focusRequester(focus),
    )
    drop.address?.let { address ->
        val tv = isTv()
        // Beside AniList's form on a TV, where there is room; over it on a phone, which needs no code.
        Box(Modifier.fillMaxSize().systemBarsPadding().padding(if (tv) 32.dp else 0.dp), if (tv) Alignment.CenterEnd else Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = if (tv) 200.dp else Dp.Unspecified).background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 16.dp, vertical = if (tv) 16.dp else 8.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally,
            ) {
                if (tv) QrCode(address, 148.dp)
                Text(
                    stringResource(if (tv) (if (PHONE_CLIENT_ID.isEmpty()) R.string.anilist_link_drop_hint_tv else R.string.anilist_link_drop_hint_phone) else R.string.anilist_link_drop_hint, address),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                )
            }
        }
    }
    // A TV remote reaches the page only once Compose moves focus into it.
    LaunchedEffect(Unit) { focus.requestFocus() }

    if (checking) Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
    failure?.let { FailureDialog(it, {}) { failure = null } }
}
