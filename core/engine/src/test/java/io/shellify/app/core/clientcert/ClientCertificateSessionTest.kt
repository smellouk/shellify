package io.shellify.app.core.clientcert

import io.shellify.app.domain.model.WebApp
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClientCertificateSessionTest {

    private val app = WebApp(id = 7, name = "A", url = "https://a.example", isolationId = "one")

    @Test
    fun `a saved app is the same session in every partition`() {
        assertEquals(ClientCertificateSession.of(app), ClientCertificateSession.of(app.copy(isolationId = "two")))
        assertEquals(ClientCertificatePolicy.REMEMBER, ClientCertificateSession.of(app).policy)
    }

    @Test
    fun `incognito and preview sessions are told apart by their partition`() {
        listOf(app.copy(alwaysIncognito = true), app.copy(id = 0)).forEach {
            assertEquals(ClientCertificatePolicy.SESSION_ONLY, ClientCertificateSession.of(it).policy)
            assertNotEquals(ClientCertificateSession.of(it).key, ClientCertificateSession.of(it.copy(isolationId = "two")).key)
        }
    }

    @Test
    fun `Tor wins over incognito`() {
        assertEquals(ClientCertificatePolicy.NEVER, ClientCertificateSession.of(app.copy(useTor = true, alwaysIncognito = true)).policy)
    }

    @Test
    fun `the background is a session of its own that cannot ask`() {
        val background = ClientCertificateSession.inBackground(app)
        assertNotEquals(ClientCertificateSession.of(app).key, background.key)
        assertFalse(background.canAsk)
    }

    @Test
    fun `a site is compared without case, brackets or an unknown port`() {
        assertEquals(ClientCertificateSite("cloud.home", null), ClientCertificateSite("Cloud.Home", -1))
        assertEquals(ClientCertificateSite("::1", 443), ClientCertificateSite("[::1]", 443))
        assertNotEquals(ClientCertificateSite("cloud.home", 443), ClientCertificateSite("cloud.home", 8443))
    }

    @Test
    fun `key types are named the way Android's chooser knows them`() {
        assertArrayEquals(arrayOf("RSA", "EC"), keyChainKeyTypes(listOf("RSA", "ECDSA", "EC", "DSA")))
        assertNull(keyChainKeyTypes(emptyList()))
        assertNull(keyChainKeyTypes(listOf("Ed25519")))
    }
}
