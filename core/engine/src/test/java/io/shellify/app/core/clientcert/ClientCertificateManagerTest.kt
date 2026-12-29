package io.shellify.app.core.clientcert

import android.app.Activity
import io.mockk.mockk
import io.shellify.app.domain.model.ClientCertificateChoice
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.repository.ClientCertificateRepository
import io.shellify.app.domain.usecase.ClearClientCertificatesUseCase
import io.shellify.app.domain.usecase.DeleteClientCertificateUseCase
import io.shellify.app.domain.usecase.FindClientCertificateUseCase
import io.shellify.app.domain.usecase.GetClientCertificatesUseCase
import io.shellify.app.domain.usecase.SaveClientCertificateUseCase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ClientCertificateManagerTest {

    private class FakeKeys : ClientCertificateKeys {
        val installed = mutableSetOf("me", "work")
        val questions = mutableListOf<ClientCertificateQuestion>()
        val choosers = mutableListOf<(String?) -> Unit>()

        override fun choose(activity: Activity, question: ClientCertificateQuestion, onChosen: (String?) -> Unit) {
            questions += question
            choosers += onChosen
        }

        override suspend fun load(alias: String): ClientCertificate? =
            if (alias in installed) ClientCertificate(alias, mockk(), listOf(mockk())) else null
    }

    private class FakeRepository : ClientCertificateRepository {
        val stored = MutableStateFlow<List<ClientCertificateChoice>>(emptyList())

        private fun ClientCertificateChoice.isFor(appId: Long, host: String, port: Int) =
            this.appId == appId && this.host == host && this.port == port

        override fun getByApp(appId: Long): Flow<List<ClientCertificateChoice>> = stored.map { all -> all.filter { it.appId == appId } }
        override suspend fun find(appId: Long, host: String, port: Int) = stored.value.find { it.isFor(appId, host, port) }
        override suspend fun save(choice: ClientCertificateChoice) {
            stored.value = stored.value.filterNot { it.isFor(choice.appId, choice.host, choice.port) } + choice
        }
        override suspend fun delete(appId: Long, host: String, port: Int) {
            stored.value = stored.value.filterNot { it.isFor(appId, host, port) }
        }
        override suspend fun deleteByApp(appId: Long) {
            stored.value = stored.value.filterNot { it.appId == appId }
        }
    }

    private val keys = FakeKeys()
    private val repository = FakeRepository()
    private var timesForgotten = 0
    private val activity = mockk<Activity>()

    private val app = ClientCertificateSession.of(WebApp(id = 1, name = "A", url = URL, isolationId = "a"))
    private val otherApp = ClientCertificateSession.of(WebApp(id = 2, name = "B", url = URL, isolationId = "b"))
    private val incognito = ClientCertificateSession.of(WebApp(id = 3, name = "I", url = URL, isolationId = "i", alwaysIncognito = true))
    private val tor = ClientCertificateSession.of(WebApp(id = 4, name = "T", url = URL, isolationId = "t", useTor = true))

    private fun TestScope.manager() = ClientCertificateManager(
        keys = keys,
        choices = ClientCertificateChoices(
            GetClientCertificatesUseCase(repository),
            FindClientCertificateUseCase(repository),
            SaveClientCertificateUseCase(repository),
            DeleteClientCertificateUseCase(repository),
            ClearClientCertificatesUseCase(repository),
        ),
        engines = { timesForgotten++ },
        scope = TestScope(UnconfinedTestDispatcher(testScheduler)),
    )

    private class Reply {
        var isAnswered = false
        var alias: String? = null
    }

    private fun ClientCertificateManager.ask(
        session: ClientCertificateSession,
        port: Int? = PORT,
        wait: () -> Long = { 0 },
    ): Reply = Reply().also { reply ->
        request(
            session,
            ClientCertificateRequest(HOST, port, emptyList(), listOf("RSA"), { wait() }) {
                reply.isAnswered = true
                reply.alias = it?.alias
            },
        )
    }

    private fun Reply.assertAnswered(alias: String?) {
        assertTrue(isAnswered)
        assertEquals(alias, this.alias)
    }

    private val storedAliases get() = repository.stored.value.map { it.appId to it.alias }

    @Test
    fun `asks once and remembers the choice for the app and the site`() = runTest {
        val manager = manager()
        manager.attach(app, activity)

        val reply = manager.ask(app)
        assertEquals(ClientCertificateSite(HOST, PORT), keys.questions.single().site)
        keys.choosers.single()("me")

        reply.assertAnswered("me")
        assertEquals(listOf(ClientCertificateChoice(1, HOST, PORT, "me")), repository.stored.value)
        manager.endSession(app)
        manager.ask(app).assertAnswered("me")
        assertEquals(1, keys.questions.size)
    }

    @Test
    fun `a certificate the engine cannot use yet is answered after the wait`() = runTest {
        val manager = manager()
        repository.save(ClientCertificateChoice(1, HOST, PORT, "me"))

        val reply = manager.ask(app, wait = { WAIT_MS - testScheduler.currentTime })
        advanceTimeBy(WAIT_MS - 1)
        assertFalse(reply.isAnswered)

        advanceTimeBy(2)
        reply.assertAnswered("me")
    }

    @Test
    fun `a reset during the wait asks again`() = runTest {
        val manager = manager()
        manager.attach(app, activity)
        val choice = ClientCertificateChoice(1, HOST, PORT, "me")
        repository.save(choice)

        val reply = manager.ask(app, wait = { WAIT_MS - testScheduler.currentTime })
        advanceTimeBy(WAIT_MS / 2)
        manager.reset(choice)
        advanceTimeBy(WAIT_MS)
        assertFalse(reply.isAnswered)

        keys.choosers.single()("work")
        reply.assertAnswered("work")
    }

    @Test
    fun `closing the app during the wait ends it without a certificate`() = runTest {
        val manager = manager()
        repository.save(ClientCertificateChoice(1, HOST, PORT, "me"))

        val reply = manager.ask(app, wait = { WAIT_MS - testScheduler.currentTime })
        manager.endSession(app)

        reply.assertAnswered(null)
    }

    @Test
    fun `none does not wait`() = runTest {
        val manager = manager()
        manager.attach(app, activity)

        val reply = manager.ask(app, wait = { WAIT_MS })
        keys.choosers.single()(null)

        reply.assertAnswered(null)
    }

    @Test
    fun `parallel requests share one question`() = runTest {
        val manager = manager()
        manager.attach(app, activity)

        val replies = List(3) { manager.ask(app) }
        keys.choosers.single()("me")

        replies.forEach { it.assertAnswered("me") }
        assertEquals(1, keys.questions.size)
    }

    @Test
    fun `another port and another app are asked themselves`() = runTest {
        val manager = manager()
        manager.attach(app, activity)
        manager.attach(otherApp, mockk())
        manager.ask(app)
        keys.choosers[0]("me")

        manager.ask(app, port = 8443)
        keys.choosers[1]("work")
        manager.ask(otherApp)
        keys.choosers[2]("work")

        assertEquals(listOf(1L to "me", 1L to "work", 2L to "work"), storedAliases)
    }

    @Test
    fun `none goes on without a certificate and is asked again in the next session only`() = runTest {
        val manager = manager()
        manager.attach(app, activity)

        val reply = manager.ask(app)
        keys.choosers.single()(null)

        reply.assertAnswered(null)
        manager.ask(app).assertAnswered(null)
        assertEquals(1, keys.questions.size)
        assertTrue(repository.stored.value.isEmpty())

        manager.endSession(app)
        assertEquals(1, timesForgotten)
        manager.attach(app, activity)
        manager.ask(app)
        assertEquals(2, keys.questions.size)
    }

    @Test
    fun `waits until the app is unlocked and visible`() = runTest {
        val manager = manager()

        val reply = manager.ask(app)
        advanceTimeBy(60_000)
        assertTrue(keys.questions.isEmpty())
        assertFalse(reply.isAnswered)

        manager.attach(app, activity)
        keys.choosers.single()("me")
        reply.assertAnswered("me")
    }

    @Test
    fun `a chooser that vanished without an answer counts as none`() = runTest {
        val manager = manager()
        manager.attach(app, activity)
        val reply = manager.ask(app)

        manager.detach(app, activity)
        manager.attach(app, activity)
        advanceTimeBy(5_000)

        reply.assertAnswered(null)
    }

    @Test
    fun `the answer of the chooser may arrive after the app is visible again`() = runTest {
        val manager = manager()
        manager.attach(app, activity)
        val reply = manager.ask(app)

        manager.detach(app, activity)
        manager.attach(app, activity)
        advanceTimeBy(500)
        keys.choosers.single()("me")
        advanceTimeBy(5_000)

        reply.assertAnswered("me")
    }

    @Test
    fun `asks again in the activity that replaced the one the chooser belonged to`() = runTest {
        val manager = manager()
        manager.attach(app, activity)
        val reply = manager.ask(app)

        manager.detach(app, activity)
        manager.attach(app, mockk())
        advanceTimeBy(5_000)

        assertEquals(2, keys.questions.size)
        assertFalse(reply.isAnswered)
        keys.choosers[1]("me")
        reply.assertAnswered("me")
    }

    @Test
    fun `asks again when the remembered certificate is gone`() = runTest {
        repository.save(ClientCertificateChoice(1, HOST, PORT, "removed"))
        val manager = manager()
        manager.attach(app, activity)

        val reply = manager.ask(app)
        keys.choosers.single()("work")

        reply.assertAnswered("work")
        assertEquals(listOf(1L to "work"), storedAliases)
    }

    @Test
    fun `asks again when the certificate is removed while the app is open`() = runTest {
        val manager = manager()
        manager.attach(app, activity)
        manager.ask(app)
        keys.choosers.single()("me")

        keys.installed -= "me"
        manager.ask(app)

        assertEquals(2, keys.questions.size)
    }

    @Test
    fun `asks again after the site refused the remembered certificate`() = runTest {
        repository.save(ClientCertificateChoice(1, HOST, PORT, "me"))
        val manager = manager()
        manager.attach(app, activity)
        manager.ask(app).assertAnswered("me")

        manager.onConnectionFailed(app, HOST, PORT)

        assertEquals(1, timesForgotten)
        val reply = manager.ask(app)
        keys.choosers.single()("work")
        reply.assertAnswered("work")
    }

    @Test
    fun `a failure of a site that never asked changes nothing`() = runTest {
        val manager = manager()
        manager.attach(app, activity)
        manager.ask(app)
        keys.choosers.single()("me")

        manager.onConnectionFailed(app, "other.example", PORT)
        manager.onConnectionFailed(app, HOST, 8443)

        assertEquals(0, timesForgotten)
        manager.ask(app).assertAnswered("me")
    }

    @Test
    fun `a failure is matched by host when the engine does not say the port`() = runTest {
        val manager = manager()
        manager.attach(app, activity)
        manager.ask(app, port = null)
        keys.choosers.single()("me")

        manager.onConnectionFailed(app, HOST, 8443)
        manager.ask(app, port = null)

        assertEquals(2, keys.questions.size)
    }

    @Test
    fun `incognito asks in every session and stores nothing`() = runTest {
        val manager = manager()
        manager.attach(incognito, activity)
        manager.ask(incognito)
        keys.choosers.single()("me")
        manager.ask(incognito).assertAnswered("me")

        assertTrue(repository.stored.value.isEmpty())
        manager.endSession(incognito)
        manager.attach(incognito, activity)
        manager.ask(incognito)
        assertEquals(2, keys.questions.size)
    }

    @Test
    fun `incognito does not use what the app remembered before`() = runTest {
        repository.save(ClientCertificateChoice(3, HOST, PORT, "me"))
        val manager = manager()
        manager.attach(incognito, activity)

        assertFalse(manager.ask(incognito).isAnswered)
        assertEquals(1, keys.questions.size)
    }

    @Test
    fun `a Tor app never sends a certificate and never asks`() = runTest {
        repository.save(ClientCertificateChoice(4, HOST, PORT, "me"))
        val manager = manager()
        manager.attach(tor, activity)

        manager.ask(tor).assertAnswered(null)
        assertTrue(keys.questions.isEmpty())
    }

    @Test
    fun `the background uses a remembered choice but never asks`() = runTest {
        val background = ClientCertificateSession.inBackground(WebApp(id = 1, name = "A", url = URL, isolationId = "a"))
        val manager = manager()

        manager.ask(background).assertAnswered(null)
        assertEquals(0, timesForgotten)
        advanceTimeBy(2_000)
        assertEquals(1, timesForgotten)

        repository.save(ClientCertificateChoice(1, HOST, PORT, "me"))
        manager.ask(background).assertAnswered("me")
        assertTrue(keys.questions.isEmpty())
    }

    @Test
    fun `closing the app answers what is still open`() = runTest {
        val manager = manager()
        manager.attach(app, activity)
        val reply = manager.ask(app)

        manager.endSession(app)

        reply.assertAnswered(null)
        keys.choosers.single()("me")
        assertTrue(repository.stored.value.isEmpty())
    }

    @Test
    fun `a reset makes the open app ask again`() = runTest {
        val manager = manager()
        manager.attach(app, activity)
        manager.ask(app)
        keys.choosers.single()("me")

        manager.reset(repository.stored.value.single())

        assertTrue(repository.stored.value.isEmpty())
        assertTrue(timesForgotten > 0)
        manager.ask(app)
        assertEquals(2, keys.questions.size)
    }

    @Test
    fun `clearing an app keeps the choices of the others`() = runTest {
        repository.save(ClientCertificateChoice(1, HOST, PORT, "me"))
        repository.save(ClientCertificateChoice(2, HOST, PORT, "work"))
        val manager = manager()

        manager.clear(1)

        assertEquals(listOf(2L to "work"), storedAliases)
    }

    @Test
    fun `entering an app makes the engine forget what the others answered`() = runTest {
        val manager = manager()
        manager.attach(app, activity)
        manager.ask(app)
        keys.choosers.single()("me")

        manager.enter(app)
        assertEquals(0, timesForgotten)
        manager.enter(otherApp)

        assertEquals(1, timesForgotten)
        manager.ask(app).assertAnswered("me")
    }

    @Test
    fun `coming back to the front without another app in between keeps what the engine knows`() = runTest {
        val manager = manager()
        manager.enter(otherApp)
        manager.attach(otherApp, activity)
        manager.ask(otherApp)
        keys.choosers.single()("me")
        manager.enter(app)
        timesForgotten = 0

        manager.enter(app)

        assertEquals(0, timesForgotten)
    }

    @Test
    fun `an answer to another app behind the front is forgotten when the front app comes back`() = runTest {
        repository.save(ClientCertificateChoice(2, HOST, PORT, "work"))
        val manager = manager()
        manager.enter(app)
        manager.ask(otherApp).assertAnswered("work")
        assertEquals(0, timesForgotten)

        manager.enter(app)

        assertEquals(1, timesForgotten)
    }

    @Test
    fun `clearing an incognito session drops its answers and leaves the stored choices alone`() = runTest {
        repository.save(ClientCertificateChoice(3, HOST, PORT, "work"))
        val manager = manager()
        manager.attach(incognito, activity)
        manager.ask(incognito)
        keys.choosers.single()("me")

        manager.clear(incognito)

        assertEquals(1, timesForgotten)
        assertEquals(listOf(3L to "work"), storedAliases)
        manager.ask(incognito)
        assertEquals(2, keys.questions.size)
    }

    @Test
    fun `clearing the running app forgets what was remembered`() = runTest {
        repository.save(ClientCertificateChoice(1, HOST, PORT, "me"))
        val manager = manager()
        manager.attach(app, activity)
        manager.ask(app).assertAnswered("me")

        manager.clear(app)

        assertTrue(repository.stored.value.isEmpty())
        manager.ask(app)
        assertEquals(1, keys.questions.size)
    }

    private companion object {
        const val WAIT_MS = 3_000L
        const val HOST = "cloud.home"
        const val PORT = 443
        const val URL = "https://cloud.home"
    }
}
