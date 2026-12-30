package io.shellify.app.domain.usecase

import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.repository.WebAppRepository

/** For new apps. To change a stored one, use [UpdateWebAppUseCase]: the copy in memory may be out of date. */
class SaveWebAppUseCase(private val repo: WebAppRepository) {
    suspend operator fun invoke(app: WebApp): Long =
        repo.save(app.copy(updatedAt = System.currentTimeMillis()))
}
