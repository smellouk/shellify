package io.shellify.app.domain.model

/**
 * The certificate the user chose for [appId] to identify itself to [host]. Only the [alias] of the
 * certificate in Android's credential storage is known here, never the certificate or its key.
 */
data class ClientCertificateChoice(
    val appId: Long,
    val host: String,
    /** [UNKNOWN_PORT] when the engine does not report it: GeckoView names the host only. */
    val port: Int,
    val alias: String,
) {
    companion object {
        const val UNKNOWN_PORT = -1
    }
}
