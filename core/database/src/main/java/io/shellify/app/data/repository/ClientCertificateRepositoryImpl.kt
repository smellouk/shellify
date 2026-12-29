package io.shellify.app.data.repository

import android.database.sqlite.SQLiteConstraintException
import io.shellify.app.data.local.dao.ClientCertificateDao
import io.shellify.app.data.mapper.toDomain
import io.shellify.app.data.mapper.toEntity
import io.shellify.app.domain.model.ClientCertificateChoice
import io.shellify.app.domain.repository.ClientCertificateRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ClientCertificateRepositoryImpl(private val dao: ClientCertificateDao) : ClientCertificateRepository {

    override fun getByApp(appId: Long): Flow<List<ClientCertificateChoice>> =
        dao.getByApp(appId).map { list -> list.map { it.toDomain() } }

    override suspend fun find(appId: Long, host: String, port: Int): ClientCertificateChoice? =
        dao.find(appId, host, port)?.toDomain()

    override suspend fun save(choice: ClientCertificateChoice) {
        try {
            dao.insert(choice.toEntity())
        } catch (_: SQLiteConstraintException) {
            // The app was deleted while its page was still open: there is nothing to keep the choice for.
        }
    }

    override suspend fun delete(appId: Long, host: String, port: Int) = dao.delete(appId, host, port)

    override suspend fun deleteByApp(appId: Long) = dao.deleteByApp(appId)
}
