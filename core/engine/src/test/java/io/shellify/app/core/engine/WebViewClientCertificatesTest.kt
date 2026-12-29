package io.shellify.app.core.engine

import android.net.Uri
import android.webkit.ClientCertRequest
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.shellify.app.core.clientcert.ClientCertificate
import io.shellify.app.core.clientcert.ClientCertificateRequest
import io.shellify.app.core.clientcert.ClientCertificateSession
import io.shellify.app.domain.model.WebApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** WebView has one list of client certificates for all apps, so an answer must never reach another app through it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebViewClientCertificatesTest {

    private val clears = mutableListOf<() -> Unit>()
    private val guard = WebViewCertificateGuard { clears += it }
    private val certificate = ClientCertificate("me", mockk(), listOf(mockk()))

    private inner class App(id: Long) {
        val requests = mutableListOf<ClientCertificateRequest>()
        val callback = mockk<BrowserEngineCallback>(relaxed = true) {
            every { onClientCertificateRequested(any()) } answers { requests += firstArg<ClientCertificateRequest>() }
        }
        val certificates = WebViewClientCertificates(
            ClientCertificateSession.of(WebApp(id = id, name = "App $id", url = URL)),
            guard,
            callback,
        )
    }

    private val first = App(1)
    private val second = App(2)

    private fun certRequest() = mockk<ClientCertRequest>(relaxed = true) {
        every { host } returns "cloud.home"
        every { port } returns 443
        every { keyTypes } returns arrayOf("RSA")
        every { principals } returns null
    }

    private fun App.use(certificate: ClientCertificate?): ClientCertRequest = certRequest().also {
        certificates.onRequest(it)
        requests.removeAt(0).answer(certificate)
    }

    @Test
    fun `gives WebView the certificate, or goes on without one`() {
        first.certificates.enter()

        val accepted = first.use(certificate)
        val declined = first.use(null)

        verify { accepted.proceed(certificate.privateKey, any()) }
        verify { declined.ignore() }
        verify(exactly = 0) { declined.cancel() }
    }

    @Test
    fun `another app loads only after WebView has forgotten the certificate`() {
        first.certificates.enter()
        first.use(certificate)
        var hasLoaded = false

        second.certificates.enter()
        second.certificates.whenOwn { hasLoaded = true }

        assertEquals(1, clears.size)
        assertEquals(false, hasLoaded)
        clears.single()()
        assertTrue(hasLoaded)
    }

    @Test
    fun `nothing is cleared when no certificate was asked for`() {
        first.certificates.enter()
        var hasLoaded = false

        second.certificates.enter()
        second.certificates.whenOwn { hasLoaded = true }

        assertTrue(clears.isEmpty())
        assertTrue(hasLoaded)
    }

    @Test
    fun `a request of an app in the background waits until the app is in front again`() {
        first.certificates.enter()
        second.certificates.enter()
        val request = certRequest()

        first.certificates.onRequest(request)
        assertTrue(first.requests.isEmpty())

        first.certificates.enter()
        first.requests.single().answer(certificate)
        verify { request.proceed(any(), any()) }
    }

    @Test
    fun `an answer that comes too late waits until the app is in front again`() {
        first.certificates.enter()
        val request = certRequest()
        first.certificates.onRequest(request)

        second.certificates.enter()
        first.requests.single().answer(certificate)
        verify(exactly = 0) { request.proceed(any(), any()) }

        first.certificates.enter()
        verify(exactly = 1) { request.proceed(any(), any()) }
    }

    @Test
    fun `an app in the background cannot use the certificate of the one in front`() {
        first.certificates.enter()
        first.use(certificate)

        assertNull(first.certificates.blockForeignAnswer(Uri.parse("https://cloud.home/a")))
        assertNotNull(second.certificates.blockForeignAnswer(Uri.parse("https://CLOUD.home/a")))
        assertNull(second.certificates.blockForeignAnswer(Uri.parse("https://cloud.home:8443/a")))
        assertNull(second.certificates.blockForeignAnswer(Uri.parse("http://cloud.home/a")))
        assertNull(second.certificates.blockForeignAnswer(Uri.parse("https://other.home/a")))
    }

    @Test
    fun `destroying the engine does not leave a no behind`() {
        first.certificates.enter()
        val request = certRequest()
        first.certificates.onRequest(request)

        first.certificates.release()

        verify(exactly = 1) { request.ignore() }
        assertEquals(1, clears.size)
        first.requests.single().answer(certificate)
        verify(exactly = 0) { request.proceed(any(), any()) }
    }

    @Test
    fun `forgetting makes the next load wait`() {
        first.certificates.enter()
        first.use(certificate)
        var hasLoaded = false

        guard.forget()
        first.certificates.whenOwn { hasLoaded = true }

        assertEquals(false, hasLoaded)
        clears.single()()
        assertTrue(hasLoaded)
        guard.forget()
        assertEquals(1, clears.size)
    }

    private companion object {
        const val URL = "https://cloud.home"
    }
}
