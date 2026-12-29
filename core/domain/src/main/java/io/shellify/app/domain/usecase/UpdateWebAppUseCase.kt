package io.shellify.app.domain.usecase

import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.repository.WebAppRepository

/**
 * Changes a stored app without touching its other settings. An open web app holds a copy that may be
 * older than what the settings screens have saved since, so saving that copy would undo their changes.
 *
 * Returns the saved app, or null when it is not stored (deleted meanwhile, or only a preview).
 * Reading and saving are two steps: callers must not run several updates of one app at the same time.
 */
class UpdateWebAppUseCase(private val repo: WebAppRepository) {
    suspend operator fun invoke(id: Long, change: (WebApp) -> WebApp): WebApp? {
        val stored = repo.getById(id) ?: return null
        val updated = change(stored).copy(id = stored.id, updatedAt = System.currentTimeMillis())
        repo.save(updated)
        return updated
    }
}
