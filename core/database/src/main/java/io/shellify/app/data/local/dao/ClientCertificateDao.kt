package io.shellify.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import io.shellify.app.data.local.entity.ClientCertificateEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ClientCertificateDao {
    @Query("SELECT * FROM client_certificates WHERE app_id = :appId ORDER BY host, port")
    fun getByApp(appId: Long): Flow<List<ClientCertificateEntity>>

    @Query("SELECT * FROM client_certificates WHERE app_id = :appId AND host = :host AND port = :port")
    suspend fun find(appId: Long, host: String, port: Int): ClientCertificateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(certificate: ClientCertificateEntity)

    @Query("DELETE FROM client_certificates WHERE app_id = :appId AND host = :host AND port = :port")
    suspend fun delete(appId: Long, host: String, port: Int)

    @Query("DELETE FROM client_certificates WHERE app_id = :appId")
    suspend fun deleteByApp(appId: Long)
}
