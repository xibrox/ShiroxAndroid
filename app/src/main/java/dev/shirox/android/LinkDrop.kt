package dev.shirox.android

import android.net.Uri
import android.util.Log
import androidx.compose.foundation.layout.size
import java.io.Closeable
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread

/**
 * A one-page web server on the local network, for links that are hard to type with a remote: a phone
 * on the same Wi-Fi opens [address] and pastes one. AniList's sign-in needs it because the link it
 * emails only works in the browser that logged in, the TV's; Modules takes a module's link.
 * Anyone on the network can send, so [accepts] decides what gets through, and nothing is installed
 * without a press on the TV.
 */
class LinkDrop(private val page: (message: String?) -> String, private val accepts: (String) -> Boolean, private val onLink: (String) -> Unit) : Closeable {
    private val server = ServerSocket(0)
    val address: String? = localAddress()?.let { "http://$it:${server.localPort}" }

    init {
        thread(isDaemon = true, name = "LinkDrop") {
            while (!server.isClosed) {
                try {
                    server.accept().use(::serve)
                } catch (e: Exception) {
                    // Anything a stranger sends, such as a broken "%zz", must not end the app.
                    if (!server.isClosed) Log.w("LinkDrop", "Request failed", e)
                }
            }
        }
    }

    private fun serve(socket: Socket) {
        socket.soTimeout = 10_000
        val input = socket.getInputStream().bufferedReader(Charsets.UTF_8)
        val request = input.readLine() ?: return
        var length = 0
        while (true) {
            val header = input.readLine() ?: return
            if (header.isEmpty()) break
            if (header.startsWith("Content-Length:", ignoreCase = true)) length = header.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        var message: String? = null
        if (request.startsWith("POST ") && length in 1..MAX_BODY) {
            // A form body is ASCII (URL-encoded), so its length in bytes is its length in chars.
            val body = CharArray(length)
            var read = 0
            while (read < length) {
                val n = input.read(body, read, length - read)
                if (n < 0) break
                read += n
            }
            val link = String(body, 0, read).split('&').firstOrNull { it.startsWith("link=") }
                ?.let { URLDecoder.decode(it.removePrefix("link="), "UTF-8").trim() }
            message = if (link != null && accepts(link)) {
                onLink(link)
                SENT
            } else {
                REFUSED
            }
        }
        val html = page(message).toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${html.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
        socket.getOutputStream().apply {
            write(head.toByteArray())
            write(html)
            flush()
        }
    }

    override fun close() = server.close()

    companion object {
        const val SENT = "sent"
        const val REFUSED = "refused"
        private const val MAX_BODY = 16 * 1024

        /** Only AniList's own https pages reach the sign-in page. */
        fun isAniListLink(link: String): Boolean {
            val uri = Uri.parse(link)
            val host = uri.host ?: return false
            return uri.scheme == "https" && (host == "anilist.co" || host.endsWith(".anilist.co"))
        }

        private fun localAddress(): String? = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
            ?.hostAddress
    }
}
