package io.shellify.app.core.engine

import android.app.Application
import android.os.Looper
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import io.shellify.app.core.clientcert.ClientCertificate
import io.shellify.app.core.clientcert.ClientCertificateRequest
import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.ProxyType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoPreferenceController
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AuthPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AuthPrompt.AuthOptions
import org.mozilla.geckoview.GeckoSession.PromptDelegate.CertificateRequest
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class GeckoCertificatePromptDelegateTest {

    private var proxy: CustomProxy? = CustomProxy(ProxyType.HTTP, "proxy.home", 3128, "me", "secret")
    private val errors = mutableListOf<Int>()
    private val requests = mutableListOf<ClientCertificateRequest>()
    private val callback = object : BrowserEngineCallback by mockk(relaxed = true) {
        override fun onClientCertificateRequested(request: ClientCertificateRequest) {
            requests += request
        }

        override fun onError(errorCode: Int, description: String) {
            errors += errorCode
        }
    }
    private val delegate = GeckoCertificatePromptDelegate(callback) { proxy }
    private val prompt = prompt(isComplete = false)

    @Test
    fun `Gecko opens no connection early, because it could not ask for a certificate there`() {
        mockkStatic(GeckoPreferenceController::class)
        try {
            every { GeckoPreferenceController.setGeckoPref(any(), any<Int>(), any()) } returns mockk()

            GeckoCertificatePromptDelegate.configureGecko()

            verify(exactly = 1) {
                GeckoPreferenceController.setGeckoPref(
                    GeckoCertificatePromptDelegate.EARLY_CONNECTIONS_PREF,
                    0,
                    GeckoPreferenceController.PREF_BRANCH_DEFAULT,
                )
            }
        } finally {
            unmockkStatic(GeckoPreferenceController::class)
        }
    }

    @Test
    fun `asks the host without a port, which Gecko does not say`() {
        delegate.onRequestCertificate(mockk(), prompt)

        assertEquals("cloud.home", requests.single().host)
        assertNull(requests.single().port)
    }

    @Test
    fun `confirms the alias that was chosen`() {
        delegate.onRequestCertificate(mockk(), prompt)
        requests.single().answer(certificate("me"))

        verify(exactly = 1) { prompt.confirm("me") }
    }

    @Test
    fun `a certificate Gecko never heard of has to wait until Gecko looks for certificates again`() {
        delegate.onRequestCertificate(mockk(), prompt)
        val request = requests.single()
        val new = certificate("new")
        assertEquals(RESCAN_MS, request.waitBeforeUse(new))

        idleFor(RESCAN_MS)
        assertEquals(0, request.waitBeforeUse(new))
    }

    @Test
    fun `a certificate Gecko already used does not wait`() {
        delegate.onRequestCertificate(mockk(), prompt)
        requests.single().answer(certificate("used"))
        GeckoCertificatePromptDelegate(callback) { null }.onRequestCertificate(mockk(), prompt(isComplete = false))

        assertEquals(0, requests.last().waitBeforeUse(certificate("used")))
    }

    @Test
    fun `after none the same site can still get a certificate`() {
        delegate.onRequestCertificate(mockk(), prompt)
        requests.single().answer(null)
        val next = prompt(isComplete = false)
        delegate.onRequestCertificate(mockk(), next)
        requests.last().answer(certificate("me"))

        verify(exactly = 1) { next.confirm("me") }
    }

    @Test
    fun `none is an answer too, because the page hangs when the prompt is dismissed`() {
        delegate.onRequestCertificate(mockk(), prompt)
        requests.single().answer(null)

        verify(exactly = 1) { prompt.confirm("") }
        verify(exactly = 0) { prompt.dismiss() }
    }

    @Test
    fun `an answer after Gecko closed the prompt is dropped`() {
        val closed = prompt(isComplete = true)
        delegate.onRequestCertificate(mockk(), closed)
        requests.single().answer(certificate("me"))

        verify(exactly = 0) { closed.confirm(any<String>()) }
        verify(exactly = 0) { closed.dismiss() }
    }

    @Test
    fun `a question still open when the page is closed is not answered with none`() {
        delegate.onRequestCertificate(mockk(), prompt)
        delegate.abandonCertificatePrompts()
        requests.single().answer(null)

        verify(exactly = 0) { prompt.confirm(any<String>()) }
        verify(exactly = 0) { prompt.dismiss() }
    }

    @Test
    fun `the proxy of the app gets its login`() {
        val question = question(AuthOptions.Flags.PROXY)

        delegate.onAuthPrompt(mockk(), question)

        verify(exactly = 1) { question.confirm("me", "secret") }
        assertEquals(emptyList<Int>(), errors)
    }

    @Test
    fun `a website never gets the login of the proxy`() {
        val question = question(AuthOptions.Flags.HOST)

        assertNull(delegate.onAuthPrompt(mockk(), question))

        verify(exactly = 0) { question.confirm(any<String>(), any<String>()) }
    }

    @Test
    fun `a login that the proxy refused is not tried again`() {
        val question = question(AuthOptions.Flags.PROXY or AuthOptions.Flags.PREVIOUS_FAILED)

        delegate.onAuthPrompt(mockk(), question)

        verify(exactly = 1) { question.dismiss() }
        assertEquals(listOf(GeckoViewEngine.ERROR_PROXY_LOGIN), errors)
    }

    @Test
    fun `a proxy that wants a login the app does not have is reported`() {
        proxy = proxy?.copy(username = null, password = null)
        val question = question(AuthOptions.Flags.PROXY)

        delegate.onAuthPrompt(mockk(), question)

        verify(exactly = 1) { question.dismiss() }
        assertEquals(listOf(GeckoViewEngine.ERROR_PROXY_LOGIN), errors)
    }

    @Test
    fun `a proxy of the device that wants a login is left to Gecko`() {
        proxy = null
        val question = question(AuthOptions.Flags.PROXY)

        assertNull(delegate.onAuthPrompt(mockk(), question))

        verify(exactly = 0) { question.dismiss() }
        assertEquals(emptyList<Int>(), errors)
    }

    private fun question(flags: Int): AuthPrompt {
        val options = mockk<AuthOptions>()
        AuthOptions::class.java.getField("flags").apply { isAccessible = true }.set(options, flags)
        val question = mockk<AuthPrompt>(relaxed = true)
        AuthPrompt::class.java.getField("authOptions").apply { isAccessible = true }.set(question, options)
        return question
    }

    private fun certificate(alias: String) = ClientCertificate(alias, mockk(), listOf(mockk()))

    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun prompt(isComplete: Boolean): CertificateRequest {
        // Gecko only creates its prompts itself, and host is a final field.
        val prompt = mockk<CertificateRequest>(relaxed = true)
        CertificateRequest::class.java.getField("host").apply { isAccessible = true }.set(prompt, "cloud.home")
        every { prompt.isComplete } returns isComplete
        return prompt
    }

    private companion object {
        const val RESCAN_MS = 3_300L
    }
}
