package io.shellify.app

import io.shellify.app.core.engine.TorManager
import io.shellify.app.core.pwa.TorAccess

/** Lets Shellify's own requests use the Tor daemon of the browser engines. */
internal class TorManagerAccess(private val torManager: TorManager) : TorAccess {

    override suspend fun awaitPort(lease: Any, keepIdentity: Boolean): Int? =
        if (torManager.awaitReady(lease, READY_TIMEOUT_MS, keepIdentity)) torManager.socksPort else null

    override fun release(lease: Any) = torManager.release(lease)

    private companion object {
        const val READY_TIMEOUT_MS = 60_000L
    }
}
