package io.shellify.app.core.engine

import android.webkit.WebView
import io.shellify.app.core.clientcert.ClientCertificateSession
import io.shellify.app.core.clientcert.ClientCertificateSite

/**
 * WebView keeps one list of client certificates per host and port for the whole process, whatever the
 * profile, and uses it without asking. So the list belongs to one session at a time, the last one that came
 * to the front, and is cleared before another one may use the network.
 *
 * Main thread only, except [isForeignAnswer].
 */
class WebViewCertificateGuard internal constructor(private val clear: (onCleared: () -> Unit) -> Unit) {

    private class Answers(val owner: String?, val sites: Set<ClientCertificateSite>)

    // Read by the network threads.
    @Volatile
    private var answers = Answers(owner = null, sites = emptySet())
    private var clearsRunning = 0
    private val waiting = mutableListOf<Pair<String, () -> Unit>>()

    /** [session] comes to the front. */
    internal fun enter(session: ClientCertificateSession) {
        if (answers.owner == session.key) return
        val hasAnswers = answers.sites.isNotEmpty()
        answers = Answers(session.key, emptySet())
        if (hasAnswers) clearList() else runWaiting()
    }

    /** Runs [action] as soon as the list belongs to [session] and holds nothing of another one. */
    internal fun whenOwn(session: ClientCertificateSession, action: () -> Unit) {
        if (clearsRunning == 0 && answers.owner == session.key) action() else waiting += session.key to action
    }

    /** WebView is about to be given an answer for [site], and will keep it. */
    internal fun onAnswer(site: ClientCertificateSite) {
        answers = Answers(answers.owner, answers.sites + site)
    }

    /** Whether WebView would answer [site] for [session] with what another session chose. Any thread. */
    internal fun isForeignAnswer(session: ClientCertificateSession, site: ClientCertificateSite): Boolean {
        val current = answers
        return current.owner != session.key && site in current.sites
    }

    /** Makes WebView ask again. It only knows how to forget everything; the host still has the other answers. */
    fun forget() {
        if (answers.sites.isEmpty()) return
        answers = Answers(answers.owner, emptySet())
        clearList()
    }

    private fun clearList() {
        clearsRunning++
        clear {
            clearsRunning--
            runWaiting()
        }
    }

    private fun runWaiting() {
        if (clearsRunning > 0) return
        val ready = waiting.filter { (key, _) -> key == answers.owner }
        waiting -= ready.toSet()
        ready.forEach { (_, action) -> action() }
    }

    companion object {
        /** The list exists once per process, and so does its guard. */
        val shared = WebViewCertificateGuard { onCleared -> WebView.clearClientCertPreferences(onCleared) }
    }
}
