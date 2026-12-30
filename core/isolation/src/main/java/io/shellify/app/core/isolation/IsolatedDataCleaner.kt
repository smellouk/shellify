package io.shellify.app.core.isolation

import io.shellify.app.domain.model.Category
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.usecase.GetCategoriesUseCase
import io.shellify.app.domain.usecase.GetWebAppsUseCase
import io.shellify.app.domain.usecase.ResolveIsolationIdUseCase
import kotlinx.coroutines.flow.first

/**
 * Decides which partitions a "remove data" action has to clear, now that an app's data can live in
 * its own private partition, in its category's shared space, or in both.
 *
 * Shared spaces are cleared whatever the category's current flag is: turning sharing off keeps the
 * data on disk, so skipping those categories would leave logins behind.
 */
class IsolatedDataCleaner(
    private val isolationManager: IsolationManager,
    private val getWebApps: GetWebAppsUseCase,
    private val getCategories: GetCategoriesUseCase,
    private val resolveIsolationId: ResolveIsolationIdUseCase,
    /** Told before a partition is cleared, so that a page that still plays with this data stops. */
    private val onClearing: (isolationId: String) -> Unit = {},
    /** Forgets which client certificates the app with this id chose. They belong to the app, not to a partition. */
    private val clearClientCertificates: suspend (appId: Long) -> Unit = {},
) {

    /** Logs [app] out. In a shared category this also logs out its siblings: it is one session. */
    suspend fun clearApp(app: WebApp) {
        setOf(app.isolationId, spaceInUse(app)).forEach { clearPartition(it) }
        clearClientCertificates(app.id)
    }

    /** Clears a removed [app], keeping the shared space while another app still uses it. */
    suspend fun clearDeletedApp(app: WebApp) {
        clearPartition(app.isolationId)
        clearClientCertificates(app.id)
        val space = spaceInUse(app)
        if (space == app.isolationId) return
        val isStillUsed = getWebApps().first().any { it.id != app.id && spaceInUse(it) == space }
        if (!isStillUsed) clearPartition(space)
    }

    suspend fun clearSharedSpace(category: Category) = clearPartition(category.sharedIsolationId)

    suspend fun clearAllSharedSpaces() = getCategories().first().forEach { clearSharedSpace(it) }

    suspend fun clearAll() {
        getWebApps().first().forEach {
            clearPartition(it.isolationId)
            clearClientCertificates(it.id)
        }
        clearAllSharedSpaces()
    }

    private suspend fun clearPartition(isolationId: String) {
        onClearing(isolationId)
        isolationManager.clearData(isolationId)
    }

    private suspend fun spaceInUse(app: WebApp): String {
        val category = app.categoryId?.let { id -> getCategories().first().find { it.id == id } }
        return resolveIsolationId(app, category)
    }
}
