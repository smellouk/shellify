package io.shellify.app.core.engine

import android.net.Uri
import android.webkit.ClientCertRequest
import android.webkit.WebResourceResponse
import io.shellify.app.core.clientcert.ClientCertificate
import io.shellify.app.core.clientcert.ClientCertificateRequest
import io.shellify.app.core.clientcert.ClientCertificateSession
import io.shellify.app.core.clientcert.ClientCertificateSite
import java.io.ByteArrayInputStream

/** The certificate requests of one engine: its page and its popups. */
internal class WebViewClientCertificates(
    private val session: ClientCertificateSession,
    private val guard: WebViewCertificateGuard,
    private val callback: BrowserEngineCallback,
) {
    private val open = mutableSetOf<ClientCertRequest>()

    fun enter() = guard.enter(session)

    fun whenOwn(action: () -> Unit) = guard.whenOwn(session, action)

    // Both steps wait until the app is in front: an answer given now would be used for the app that is.
    fun onRequest(request: ClientCertRequest) {
        open += request
        guard.whenOwn(session) {
            if (request in open) callback.onClientCertificateRequested(request.toRequest())
        }
    }

    private fun ClientCertRequest.toRequest() = ClientCertificateRequest(
        host = host,
        port = port,
        issuers = principals?.toList().orEmpty(),
        keyTypes = keyTypes?.toList().orEmpty(),
    ) { certificate -> guard.whenOwn(session) { finish(this, certificate) } }

    private fun finish(request: ClientCertRequest, certificate: ClientCertificate?) {
        if (!open.remove(request)) return
        guard.onAnswer(ClientCertificateSite(request.host, request.port))
        // Never cancel(): WebView would keep that "no" and not even report the next request.
        if (certificate == null) request.ignore() else request.proceed(certificate.privateKey, certificate.chain.toTypedArray())
    }

    /** An empty response instead of a request that would carry the certificate of another app. Any thread. */
    fun blockForeignAnswer(url: Uri): WebResourceResponse? {
        val host = url.host?.takeIf { url.scheme.equals("https", ignoreCase = true) } ?: return null
        val port = if (url.port > 0) url.port else DEFAULT_HTTPS_PORT
        if (!guard.isForeignAnswer(session, ClientCertificateSite(host, port))) return null
        return WebResourceResponse("text/plain", Charsets.UTF_8.name(), ByteArrayInputStream(ByteArray(0)))
    }

    /** The WebViews go away. What is still open must not count as a "no" for the next one, for example after a rotation. */
    fun release() {
        if (open.isEmpty()) return
        open.toList().forEach { request ->
            open -= request
            guard.onAnswer(ClientCertificateSite(request.host, request.port))
            request.ignore()
        }
        guard.forget()
    }

    private companion object {
        const val DEFAULT_HTTPS_PORT = 443
    }
}
