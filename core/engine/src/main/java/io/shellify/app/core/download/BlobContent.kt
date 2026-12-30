package io.shellify.app.core.download

import android.net.Uri
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebView
import java.io.IOException
import java.io.OutputStream
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val REPLY_TIMEOUT_MS = 30_000L

/** Reads a `blob:` URL inside the page that owns it. The next chunk is requested once the last is written. */
internal class BlobContent(private val webView: WebView, private val url: String) : DownloadContent {

    override var expectedSize: Long? = null
        private set

    override suspend fun writeTo(out: OutputStream) {
        val replies = Channel<String>(Channel.UNLIMITED)
        val port = withContext(Dispatchers.Main) { openPort(replies) }
        try {
            val ready = nextReply(replies)
            if (!ready.startsWith(DownloadPageScript.READY)) throw IOException("The page no longer has this file")
            expectedSize = ready.removePrefix(DownloadPageScript.READY).toLongOrNull()
            while (true) {
                withContext(Dispatchers.Main) { port.postMessage(WebMessage("next")) }
                val reply = nextReply(replies)
                if (reply == DownloadPageScript.END) return
                if (!reply.startsWith(DownloadPageScript.DATA)) throw IOException("The page could not read its file")
                out.write(Base64.getDecoder().decode(reply.removePrefix(DownloadPageScript.DATA)))
            }
        } finally {
            withContext(NonCancellable + Dispatchers.Main) { port.close() }
        }
    }

    private fun openPort(replies: Channel<String>): WebMessagePort {
        val token = "shellify-download-" + UUID.randomUUID()
        val (appPort, pagePort) = webView.createWebMessageChannel()
        appPort.setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
            override fun onMessage(port: WebMessagePort, message: WebMessage) {
                replies.trySend(message.data.orEmpty())
            }
        })
        webView.evaluateJavascript(DownloadPageScript.blobReader(token, url)) {
            webView.postWebMessage(WebMessage(token, arrayOf(pagePort)), Uri.EMPTY)
        }
        return appPort
    }

    // No answer means the page was closed or replaced.
    private suspend fun nextReply(replies: Channel<String>): String =
        withTimeoutOrNull(REPLY_TIMEOUT_MS) { replies.receive() } ?: throw IOException("The page stopped answering")
}
