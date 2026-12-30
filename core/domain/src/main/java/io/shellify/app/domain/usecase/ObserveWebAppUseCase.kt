package io.shellify.app.domain.usecase

import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.repository.WebAppRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Emits an app, and again whenever one of its settings changes. Emits null once the app no longer exists. */
class ObserveWebAppUseCase(private val webApps: WebAppRepository) {
    operator fun invoke(appId: Long): Flow<WebApp?> =
        webApps.getAll().map { apps -> apps.find { it.id == appId } }.distinctUntilChanged()
}
