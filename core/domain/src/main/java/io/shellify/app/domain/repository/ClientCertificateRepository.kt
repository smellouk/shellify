package io.shellify.app.domain.repository

import io.shellify.app.domain.model.ClientCertificateChoice
import kotlinx.coroutines.flow.Flow

interface ClientCertificateRepository {
    fun getByApp(appId: Long): Flow<List<ClientCertificateChoice>>
    suspend fun find(appId: Long, host: String, port: Int): ClientCertificateChoice?

    /** Replaces the earlier choice for the same site. Does nothing if the app is not stored (any more). */
    suspend fun save(choice: ClientCertificateChoice)
    suspend fun delete(appId: Long, host: String, port: Int)
    suspend fun deleteByApp(appId: Long)
}
