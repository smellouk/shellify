package io.shellify.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey

@Entity(
    tableName = "client_certificates",
    primaryKeys = ["app_id", "host", "port"],
    foreignKeys = [
        ForeignKey(
            entity = WebAppEntity::class,
            parentColumns = ["id"],
            childColumns = ["app_id"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
)
data class ClientCertificateEntity(
    @ColumnInfo(name = "app_id") val appId: Long,
    val host: String,
    val port: Int,
    val alias: String,
)
