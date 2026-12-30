package io.shellify.app.domain.usecase

import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.repository.WebAppRepository

/**
 * Changes a stored app without touching its other settings. A screen or an open web app holds a copy that may
 * be older than what has been saved since, so saving that copy would undo changes: it could even take the app off
 * Tor or its proxy.
 *
 * Returns the saved app, or null when it is not stored (deleted meanwhile, or only a preview).
 * Reading and saving are one step, so several updates at the same time do not undo each other.
 */
class UpdateWebAppUseCase(private val repo: WebAppRepository) {
    suspend operator fun invoke(id: Long, change: (WebApp) -> WebApp): WebApp? =
        repo.update(id) { stored -> change(stored).copy(id = stored.id, updatedAt = System.currentTimeMillis()) }
}
