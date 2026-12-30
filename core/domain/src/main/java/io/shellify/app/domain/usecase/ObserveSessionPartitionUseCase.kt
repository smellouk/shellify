package io.shellify.app.domain.usecase

import io.shellify.app.domain.model.SessionPartition
import io.shellify.app.domain.repository.CategoryRepository
import io.shellify.app.domain.repository.WebAppRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Emits the partition an app should run in, and again whenever that changes: sharing switched on or
 * off, the app moved to another category, its category deleted, incognito or Tor toggled, or its
 * proxy changed. Emits null once the app no longer exists.
 *
 * A session keeps the partition it was opened with, so whoever holds one open must follow this flow.
 */
class ObserveSessionPartitionUseCase(
    private val webApps: WebAppRepository,
    private val categories: CategoryRepository,
    private val resolveIsolationId: ResolveIsolationIdUseCase,
) {
    operator fun invoke(appId: Long): Flow<SessionPartition?> =
        combine(webApps.getAll(), categories.getAll()) { apps, allCategories ->
            apps.find { it.id == appId }?.let { app ->
                val category = allCategories.find { it.id == app.categoryId }
                SessionPartition(resolveIsolationId(app, category), app.alwaysIncognito, app.useTor, app.customProxy)
            }
        }.distinctUntilChanged()
}
