package io.shellify.app.core.clientcert

import io.shellify.app.domain.model.WebApp

/** What an app may do with a client certificate, which tells a site exactly who the user is. */
enum class ClientCertificatePolicy {
    /** The choice is stored for the app and the site. */
    REMEMBER,

    /** Asked again in every session, nothing is stored. */
    SESSION_ONLY,

    /** Never sent and never asked for. */
    NEVER,
}

/**
 * One opened app, seen by the code that answers certificate requests. Answers given in one session are
 * never used in another one, which is told apart by its [key].
 */
data class ClientCertificateSession(
    val key: String,
    val appId: Long,
    val policy: ClientCertificatePolicy,
    /** False when nobody is looking, so that only a remembered choice can be used. */
    val canAsk: Boolean = true,
) {
    companion object {
        /** [app] carries the partition it runs in as its isolation id. */
        fun of(app: WebApp): ClientCertificateSession = when {
            app.useTor -> ClientCertificateSession("tor:${app.isolationId}", app.id, ClientCertificatePolicy.NEVER)
            // A preview is not saved, so there is no app a choice could belong to.
            app.alwaysIncognito || app.id <= 0L ->
                ClientCertificateSession("session:${app.isolationId}", app.id, ClientCertificatePolicy.SESSION_ONLY)
            else -> ClientCertificateSession("app:${app.id}", app.id, ClientCertificatePolicy.REMEMBER)
        }

        fun inBackground(app: WebApp): ClientCertificateSession = of(app).let { it.copy(key = "${it.key}/background", canAsk = false) }
    }
}

/** A server as certificates see it. The same host on another port is another server. */
data class ClientCertificateSite private constructor(val host: String, val port: Int?) {
    companion object {
        operator fun invoke(host: String, port: Int?) =
            ClientCertificateSite(host.lowercase().removeSurrounding("[", "]"), port?.takeIf { it > 0 })
    }
}
