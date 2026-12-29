package io.shellify.app.core.clientcert

import android.app.Activity
import android.util.Log
import io.shellify.app.domain.model.ClientCertificateChoice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference

/** The engines keep the last answer for every site themselves, for the whole process. */
fun interface EngineCertificateMemory {
    fun forget()
}

/**
 * Answers the sites that ask for a client certificate: with the certificate chosen in this session, else
 * with the one remembered for the app and the site, else by asking the user.
 *
 * Only call it on the main thread, which [scope] must use too, except [reset] and [clear]. Every request is answered in the end,
 * because a page waits for it.
 */
class ClientCertificateManager(
    private val keys: ClientCertificateKeys,
    private val choices: ClientCertificateChoices,
    private val engines: EngineCertificateMemory,
    private val scope: CoroutineScope,
) {
    // Weak: a question outlives the activity it was shown in.
    private class Host(activity: Activity) {
        private val activity = WeakReference(activity)
        fun get(): Activity? = activity.get()
    }

    private inner class State {
        val host = MutableStateFlow<Host?>(null)

        /** What was used per site in this session. A null alias means the user wants no certificate there. */
        val answers = mutableMapOf<ClientCertificateSite, String?>()

        /** Sites that refused the remembered certificate, so the user has to choose again. */
        val refused = mutableSetOf<ClientCertificateSite>()
        val asking = Mutex()
        val job = SupervisorJob(scope.coroutineContext[Job])
        private val locks = mutableMapOf<ClientCertificateSite, Mutex>()

        // A page asks several times at once, once per connection. The later requests wait for the first answer.
        fun lock(site: ClientCertificateSite) = locks.getOrPut(site) { Mutex() }
    }

    private val states = mutableMapOf<String, State>()

    // The session whose answers alone the engines may still know.
    private var inFront: String? = null

    private fun state(session: ClientCertificateSession) = states.getOrPut(session.key) { State() }

    fun remembered(appId: Long): Flow<List<ClientCertificateChoice>> = choices.get(appId)

    fun request(session: ClientCertificateSession, request: ClientCertificateRequest) {
        if (session.policy == ClientCertificatePolicy.NEVER) {
            request.answer(null)
            return
        }
        if (inFront != session.key) inFront = null
        val state = state(session)
        val site = ClientCertificateSite(request.host, request.port)
        val work = scope.launch(state.job) {
            val certificate = state.lock(site).withLock { resolveUsable(session, state, site, request) }
            request.answer(certificate)
            if (certificate == null && !session.canAsk) forgetBackgroundAnswer()
        }
        // Also when the work fails or the session ends before it got to run.
        work.invokeOnCompletion { request.answer(null) }
    }

    // Otherwise the engine would keep "none" and the app itself would never be asked.
    private suspend fun forgetBackgroundAnswer() {
        delay(ENGINE_STORES_ANSWER_MS)
        engines.forget()
    }

    private suspend fun resolveUsable(
        session: ClientCertificateSession,
        state: State,
        site: ClientCertificateSite,
        request: ClientCertificateRequest,
    ): ClientCertificate? {
        while (true) {
            val certificate = resolve(session, state, site, request) ?: return null
            val wait = request.waitBeforeUse(certificate)
            if (wait <= 0) return certificate
            delay(wait)
            // The choice can have been reset during the wait.
            if (state.answers[site] == certificate.alias) return certificate
        }
    }

    private suspend fun resolve(
        session: ClientCertificateSession,
        state: State,
        site: ClientCertificateSite,
        request: ClientCertificateRequest,
    ): ClientCertificate? {
        if (site in state.answers) {
            val alias = state.answers[site] ?: return null
            keys.load(alias)?.let { return it }
            state.answers -= site
        }
        remembered(session, state, site)?.let { return it }
        if (!session.canAsk) return null
        val alias = ask(state, ClientCertificateQuestion(site, request.issuers, request.keyTypes))
        state.answers[site] = alias
        if (alias == null) return null
        state.refused -= site
        if (session.policy == ClientCertificatePolicy.REMEMBER) save(site.choice(session.appId, alias))
        return keys.load(alias)
    }

    private suspend fun remembered(session: ClientCertificateSession, state: State, site: ClientCertificateSite): ClientCertificate? {
        if (session.policy != ClientCertificatePolicy.REMEMBER || site in state.refused) return null
        val choice = choices.find(session.appId, site.host, site.port ?: ClientCertificateChoice.UNKNOWN_PORT) ?: return null
        val certificate = keys.load(choice.alias)
        if (certificate != null) state.answers[site] = choice.alias
        return certificate
    }

    // The certificate works without being remembered, so a failure must not cost the user this connection.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun save(choice: ClientCertificateChoice) {
        try {
            choices.save(choice)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not remember a client certificate", e)
        }
    }

    // One question at a time: a second chooser would cover the first one.
    private suspend fun ask(state: State, question: ClientCertificateQuestion): String? = state.asking.withLock {
        var answer: Answer? = null
        while (answer == null) {
            val host = state.host.first { it?.get() != null } ?: continue
            answer = show(state, host, question)
        }
        answer.alias
    }

    private class Answer(val alias: String?)

    /** Null when the chooser was lost together with the activity it belonged to, so it has to be shown again. */
    private suspend fun show(state: State, host: Host, question: ClientCertificateQuestion): Answer? {
        val activity = host.get() ?: return null
        val shownIn = WeakReference(activity)
        val result = CompletableDeferred<Answer?>()
        keys.choose(activity, question) { alias -> result.complete(Answer(alias)) }
        val watcher = scope.launch(state.job) {
            // The chooser covers the app. Back without an answer means that Android dropped the chooser,
            // but its answer can also arrive a moment after the app is visible again.
            val current = state.host.first { it != null && it !== host }
            delay(CHOOSER_ANSWER_MS)
            result.complete(if (current?.get() === shownIn.get()) Answer(null) else null)
        }
        try {
            return result.await()
        } finally {
            watcher.cancel()
        }
    }

    /** The app is unlocked and in front of the user, so questions can be shown over [activity]. */
    fun attach(session: ClientCertificateSession, activity: Activity) {
        val host = state(session).host
        if (host.value?.get() !== activity) host.value = Host(activity)
    }

    fun detach(session: ClientCertificateSession, activity: Activity) {
        val host = states[session.key]?.host ?: return
        if (host.value?.get() === activity) host.value = null
    }

    /**
     * [session] is about to load pages. Apps that share a space also share what the engine remembers, so
     * what the others answered is forgotten there. They are not asked again, their answers stay here.
     */
    fun enter(session: ClientCertificateSession) {
        if (inFront == session.key) return
        inFront = session.key
        if (states.any { (key, state) -> key != session.key && state.answers.isNotEmpty() }) engines.forget()
    }

    /** The app was closed. The next session only knows what is remembered. */
    fun endSession(session: ClientCertificateSession) {
        val state = states.remove(session.key) ?: return
        state.job.cancel()
        if (state.answers.isNotEmpty()) engines.forget()
    }

    /**
     * A page could not be loaded. If its site was answered in this session that answer may be the reason,
     * so the next attempt asks the user again instead of failing the same way forever.
     */
    fun onConnectionFailed(session: ClientCertificateSession, host: String, port: Int?) {
        val state = states[session.key] ?: return
        val failed = ClientCertificateSite(host, port)
        val sites = state.answers.keys.filter { it.host == failed.host && (it.port == null || it.port == failed.port) }
        sites.forEach { site ->
            if (state.answers.remove(site) != null) state.refused += site
        }
        if (sites.isNotEmpty()) engines.forget()
    }

    /** Forgets one remembered choice. An open app is asked again at its next connection to the site. */
    suspend fun reset(choice: ClientCertificateChoice) = onMain {
        choices.delete(choice)
        dropAnswers(choice.appId) { it.host == choice.host }
        engines.forget()
    }

    /** Forgets everything about the app, for "clear data" and when it is deleted. */
    suspend fun clear(appId: Long) = onMain {
        val hasChoices = choices.get(appId).first().isNotEmpty()
        choices.clear(appId)
        dropAnswers(appId) { true }
        if (hasChoices) engines.forget()
    }

    /** The same for a running session, which may be one that remembers nothing. */
    suspend fun clear(session: ClientCertificateSession) = when (session.policy) {
        ClientCertificatePolicy.REMEMBER -> clear(session.appId)
        else -> onMain { dropAnswers(listOfNotNull(states[session.key])) { true } }
    }

    private suspend fun onMain(block: suspend CoroutineScope.() -> Unit) =
        withContext(scope.coroutineContext.minusKey(Job), block)

    private fun dropAnswers(appId: Long, isDropped: (ClientCertificateSite) -> Boolean) =
        dropAnswers(sessionsOf(appId), isDropped)

    private fun dropAnswers(sessions: List<State>, isDropped: (ClientCertificateSite) -> Boolean) {
        sessions.forEach { state ->
            val sites = state.answers.keys.filter(isDropped)
            state.answers -= sites.toSet()
            state.refused.removeAll(isDropped)
            if (sites.isNotEmpty()) engines.forget()
        }
    }

    private fun sessionsOf(appId: Long): List<State> {
        val key = "app:$appId"
        return states.filterKeys { it == key || it == "$key/background" }.values.toList()
    }

    private companion object {
        const val TAG = "ClientCertificates"
        const val CHOOSER_ANSWER_MS = 1_500L
        const val ENGINE_STORES_ANSWER_MS = 1_000L
    }
}
