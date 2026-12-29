package io.shellify.app.core.clientcert

import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicBoolean

/** A certificate the user installed in Android. [privateKey] is a handle: the key itself never leaves the key store. */
class ClientCertificate(
    val alias: String,
    val privateKey: PrivateKey,
    val chain: List<X509Certificate>,
)

/**
 * A server wants to know who the user is. [port] is null when the engine does not say, and then neither
 * are [keyTypes] known. [waitBeforeUse] says for how many milliseconds the engine cannot use a certificate yet.
 */
class ClientCertificateRequest(
    val host: String,
    val port: Int?,
    val issuers: List<Principal>,
    val keyTypes: List<String>,
    val waitBeforeUse: (ClientCertificate) -> Long = { 0 },
    private val onAnswer: (ClientCertificate?) -> Unit,
) {
    private val isAnswered = AtomicBoolean(false)

    /** Continues the connection, without a certificate if [certificate] is null. Only the first answer counts. */
    fun answer(certificate: ClientCertificate?) {
        if (isAnswered.compareAndSet(false, true)) onAnswer(certificate)
    }
}
