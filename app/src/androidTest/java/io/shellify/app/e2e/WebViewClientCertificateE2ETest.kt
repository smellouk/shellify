package io.shellify.app.e2e

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.net.http.SslError
import android.webkit.ClientCertRequest
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.shellify.app.core.adblock.AdBlocker
import io.shellify.app.core.clientcert.ClientCertificate
import io.shellify.app.core.clientcert.ClientCertificateChoices
import io.shellify.app.core.clientcert.ClientCertificateKeys
import io.shellify.app.core.clientcert.ClientCertificateManager
import io.shellify.app.core.clientcert.ClientCertificateQuestion
import io.shellify.app.core.clientcert.ClientCertificateRequest
import io.shellify.app.core.clientcert.ClientCertificateSession
import io.shellify.app.core.engine.BrowserEngineCallback
import io.shellify.app.core.engine.SystemWebViewEngine
import io.shellify.app.core.engine.WebViewCertificateGuard
import io.shellify.app.data.local.AppDatabase
import io.shellify.app.data.repository.ClientCertificateRepositoryImpl
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.usecase.ClearClientCertificatesUseCase
import io.shellify.app.domain.usecase.DeleteClientCertificateUseCase
import io.shellify.app.domain.usecase.FindClientCertificateUseCase
import io.shellify.app.domain.usecase.GetClientCertificatesUseCase
import io.shellify.app.domain.usecase.SaveClientCertificateUseCase
import io.shellify.app.util.FakeData
import io.shellify.app.util.LocalTestServer
import io.shellify.app.util.TestTls
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.reflect.Proxy
import java.security.cert.X509Certificate
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Client certificates (issue #32) on the real System WebView, against an HTTPS server on the device that
 * asks for one. Only Android's chooser and its key store are replaced, because they need a person.
 */
@RunWith(AndroidJUnit4::class)
class WebViewClientCertificateE2ETest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext

    private val identities = listOf("server", "alice", "bob").associateWith(TestTls::createIdentity)
    private val server = LocalTestServer(TestTls.askingServerSockets(identities.getValue("server"))) {
        LocalTestServer.Response("<html><body>ok</body></html>".toByteArray())
    }
    private val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    private val repository = ClientCertificateRepositoryImpl(database.clientCertificateDao())
    private val keys = FakeKeys()
    private val scope = MainScope()
    private val manager = ClientCertificateManager(
        keys = keys,
        choices = ClientCertificateChoices(
            GetClientCertificatesUseCase(repository),
            FindClientCertificateUseCase(repository),
            SaveClientCertificateUseCase(repository),
            DeleteClientCertificateUseCase(repository),
            ClearClientCertificatesUseCase(repository),
        ),
        engines = { WebViewCertificateGuard.shared.forget() },
        scope = scope,
    )
    private val opened = mutableListOf<OpenApp>()
    private var pages = 0

    @Before
    fun setUp() = runBlocking {
        listOf(1L, 2L).forEach { database.webAppDao().insert(FakeData.webAppEntity(id = it, url = server.baseUrl)) }
    }

    @After
    fun tearDown() {
        opened.toList().forEach { it.close() }
        scope.cancel()
        server.close()
        database.close()
        TestTls.deleteIdentities()
    }

    @Test
    fun theChosenCertificateIsSentAndRemembered() {
        keys.answer = "alice"
        val app = open(app(1))
        assertEquals("CN=alice", app.load())
        assertEquals("127.0.0.1", keys.questions.single().site.host)
        assertEquals(listOf("alice"), stored(1))
        app.close()

        assertEquals("CN=alice", open(app(1)).load())
        assertEquals("The second session must not ask", 1, keys.questions.size)
    }

    @Test
    fun noneContinuesWithoutACertificate() {
        keys.answer = null
        val app = open(app(1))

        assertEquals(NO_CERTIFICATE, app.load())
        assertEquals(NO_CERTIFICATE, app.load())
        assertEquals("Asked once per session", 1, keys.questions.size)
        assertTrue(stored(1).isEmpty())
    }

    @Test
    fun anotherAppIsAskedItself() {
        keys.answer = "alice"
        val first = open(app(1))
        assertEquals("CN=alice", first.load())

        keys.answer = "bob"
        val second = open(app(2))
        assertEquals("CN=bob", second.load())

        first.toFront()
        assertEquals("CN=alice", first.load())
        assertEquals(2, keys.questions.size)
    }

    @Test
    fun anIncognitoAppIsAskedInEverySession() {
        keys.answer = "alice"
        val incognito = app(1).copy(alwaysIncognito = true)
        open(incognito).run {
            assertEquals("CN=alice", load())
            close()
        }
        assertTrue(stored(1).isEmpty())

        keys.answer = null
        assertEquals(NO_CERTIFICATE, open(incognito).load())
        assertEquals(2, keys.questions.size)
    }

    @Test
    fun aResetAsksTheOpenAppAgain() {
        keys.answer = "alice"
        val app = open(app(1))
        assertEquals("CN=alice", app.load())

        keys.answer = "bob"
        runBlocking { manager.reset(repository.getByApp(1).first().single()) }

        assertEquals("CN=bob", app.load())
        assertEquals(listOf("bob"), stored(1))
    }

    @Test
    fun aRemovedCertificateIsAskedForAgain() {
        keys.answer = "alice"
        open(app(1)).run {
            assertEquals("CN=alice", load())
            close()
        }

        keys.removed = "alice"
        keys.answer = "bob"

        assertEquals("CN=bob", open(app(1)).load())
        assertEquals(listOf("bob"), stored(1))
    }

    private fun app(id: Long) = FakeData.webApp(id = id, url = server.baseUrl, isolationId = "mtls-$id", adBlockEnabled = false)

    private fun open(app: WebApp) = OpenApp(app).also { opened += it }

    private fun stored(appId: Long) = runBlocking { repository.getByApp(appId).first().map { it.alias } }

    private fun onMain(action: () -> Unit) = instrumentation.runOnMainSync(action)

    /** What WebViewActivity does for one app. */
    private inner class OpenApp(app: WebApp) {
        private val session = ClientCertificateSession.of(app)
        private lateinit var engine: SystemWebViewEngine
        private lateinit var activity: Activity // The manager keeps only a weak reference.

        init {
            onMain {
                activity = Activity()
                engine = SystemWebViewEngine(AdBlocker())
                engine.createView(context, app, callback())
                engine.getWebView()!!.run { webViewClient = TrustingTestServer(webViewClient) }
                manager.attach(session, activity)
            }
            toFront()
        }

        fun toFront() = onMain {
            manager.enter(session)
            engine.onHostStarted()
        }

        /** Loads a page of its own and returns whom the server saw. */
        fun load(): String {
            val path = "/page${pages++}"
            onMain { engine.loadUrl(server.baseUrl + path) }
            val request = server.awaitRequest("GET", path, timeoutSeconds = 30)
            assertNotNull("The page must be requested", request)
            return (request!!.clientCertificate as? X509Certificate)?.subjectX500Principal?.name ?: NO_CERTIFICATE
        }

        fun close() {
            if (!opened.remove(this)) return
            onMain {
                engine.destroy()
                manager.endSession(session)
            }
        }

        private fun callback(): BrowserEngineCallback {
            // Not a mock: MockK's agent aborts the process on Android 17.
            val type = BrowserEngineCallback::class.java
            val rest = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, _, _ -> null } as BrowserEngineCallback
            return object : BrowserEngineCallback by rest {
                override fun onClientCertificateRequested(request: ClientCertificateRequest) = manager.request(session, request)
            }
        }
    }

    /** The server's own certificate is self-signed. Everything else stays with the engine's client. */
    private class TrustingTestServer(private val engine: WebViewClient) : WebViewClient() {
        @SuppressLint("WebViewClientOnReceivedSslError")
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) = handler.proceed()
        override fun onReceivedClientCertRequest(view: WebView, request: ClientCertRequest) =
            engine.onReceivedClientCertRequest(view, request)
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
            engine.shouldInterceptRequest(view, request)
        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) =
            engine.onReceivedError(view, request, error)
    }

    private inner class FakeKeys : ClientCertificateKeys {
        @Volatile var answer: String? = null
        @Volatile var removed: String? = null
        val questions = CopyOnWriteArrayList<ClientCertificateQuestion>()

        override fun choose(activity: Activity, question: ClientCertificateQuestion, onChosen: (String?) -> Unit) {
            questions += question
            onChosen(answer)
        }

        override suspend fun load(alias: String): ClientCertificate? {
            val identity = identities.getValue(alias)
            return if (alias == removed) null else ClientCertificate(alias, identity.privateKey, listOf(identity.certificate))
        }
    }

    private companion object {
        const val NO_CERTIFICATE = "none"
    }
}
