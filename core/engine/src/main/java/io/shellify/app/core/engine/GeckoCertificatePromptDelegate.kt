package io.shellify.app.core.engine

import android.os.SystemClock
import io.shellify.app.core.clientcert.ClientCertificate
import io.shellify.app.core.clientcert.ClientCertificateRequest
import io.shellify.app.domain.model.CustomProxy
import org.mozilla.geckoview.GeckoPreferenceController
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AuthPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AuthPrompt.AuthOptions
import org.mozilla.geckoview.GeckoSession.PromptDelegate.CertificateRequest
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse

/**
 * Hands requests for a client certificate to the host, and logs in to the proxy of the app. Gecko fetches the key itself and only wants the
 * alias. It does not say which port or key types the server has.
 *
 * GeckoView 140 never gets here when the server names the authorities it accepts: its own script fails on that
 * list first (TextDecoder in ClientAuthDialogService.sys.mjs). Check again at the next GeckoView upgrade.
 *
 * @param appProxy the proxy that this process belongs to, if it is one that was set for an app.
 */
open class GeckoCertificatePromptDelegate(
    private val callback: BrowserEngineCallback,
    private val appProxy: () -> CustomProxy?,
) : PromptDelegate {

    private val open = mutableListOf<CertificateRequest>()

    override fun onRequestCertificate(session: GeckoSession, prompt: CertificateRequest): GeckoResult<PromptResponse>? {
        val result = GeckoResult<PromptResponse>()
        val askedAt = SystemClock.uptimeMillis()
        open += prompt
        val request = ClientCertificateRequest(
            host = prompt.host.orEmpty(),
            port = null,
            issuers = prompt.issuers?.toList().orEmpty(),
            keyTypes = emptyList(),
            waitBeforeUse = { if (it.alias in seenByGecko) 0 else askedAt + GECKO_RESCAN_MS - SystemClock.uptimeMillis() },
        ) { certificate -> answer(prompt, certificate, result) }
        callback.onClientCertificateRequested(request)
        return result
    }

    /** Only the proxy of an app gets its login. A website, or a proxy of the device, that asks for one is left to Gecko. */
    override fun onAuthPrompt(session: GeckoSession, prompt: AuthPrompt): GeckoResult<PromptResponse>? {
        val flags = prompt.authOptions.flags
        if (flags and AuthOptions.Flags.PROXY == 0) return null
        val proxy = appProxy() ?: return null
        // Asked again: the login is wrong, and Gecko would go on asking for ever.
        val login = proxy.login.takeIf { flags and AuthOptions.Flags.PREVIOUS_FAILED == 0 }
        if (login == null) {
            callback.onError(GeckoViewEngine.ERROR_PROXY_LOGIN, "The proxy did not accept the login")
            return GeckoResult.fromValue(prompt.dismiss())
        }
        return GeckoResult.fromValue(prompt.confirm(login.username, login.password))
    }

    private fun answer(prompt: CertificateRequest, certificate: ClientCertificate?, result: GeckoResult<PromptResponse>) {
        // Gecko completes a prompt itself when its page goes away, and a second answer would throw.
        if (!open.remove(prompt) || prompt.isComplete) return
        val alias = certificate?.alias ?: NO_CERTIFICATE
        if (certificate != null) seenByGecko += alias
        result.complete(prompt.confirm(alias))
    }

    /** The page is closed. An answer now would make Gecko remember "none", and the next session would not be asked. */
    fun abandonCertificatePrompts() = open.clear()

    companion object {
        /**
         * GeckoView 140 also opens connections ahead of a request. A server that asks for a certificate on one of
         * those gets none and the user is not asked (loadContext is null in ClientAuthDialogService.sys.mjs), and
         * the page then uses that connection. So Gecko must not open any. Call right after the runtime is created.
         */
        fun configureGecko() {
            GeckoPreferenceController.setGeckoPref(EARLY_CONNECTIONS_PREF, 0, GeckoPreferenceController.PREF_BRANCH_DEFAULT)
        }

        internal const val EARLY_CONNECTIONS_PREF = "network.http.speculative-parallel-limit"

        /** Not dismiss(): GeckoView 140 fails on the empty answer that sends, and the page would load forever. */
        private const val NO_CERTIFICATE = ""

        /**
         * Seen in GeckoView 140: Gecko looks for new certificates at most every three seconds, and does so when
         * a site asks. One it is first told of sooner is ignored, and Gecko then remembers "none" for the site.
         */
        private const val GECKO_RESCAN_MS = 3_300L

        /** The aliases Gecko can use at once, until the process ends. Main thread only. */
        private val seenByGecko = mutableSetOf<String>()
    }
}
