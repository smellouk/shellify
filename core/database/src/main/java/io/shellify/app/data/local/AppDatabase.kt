package io.shellify.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import androidx.room.TypeConverters
import io.shellify.app.core.crypto.CryptoManager
import io.shellify.app.data.local.converter.IconSourceConverter
import io.shellify.app.data.local.dao.CategoryDao
import io.shellify.app.data.local.dao.ClientCertificateDao
import io.shellify.app.data.local.dao.NetworkRequestLogDao
import io.shellify.app.data.local.dao.NotificationDao
import io.shellify.app.data.local.dao.WebAppDao
import io.shellify.app.data.local.entity.CategoryEntity
import io.shellify.app.data.local.entity.ClientCertificateEntity
import io.shellify.app.data.local.entity.NetworkRequestLogEntity
import io.shellify.app.data.local.entity.NotificationEntity
import io.shellify.app.data.local.entity.WebAppEntity
import io.shellify.app.data.local.migration.MIGRATION_10_11
import io.shellify.app.data.local.migration.MIGRATION_11_12
import io.shellify.app.data.local.migration.MIGRATION_1_2
import io.shellify.app.data.local.migration.MIGRATION_2_3
import io.shellify.app.data.local.migration.MIGRATION_3_4
import io.shellify.app.data.local.migration.MIGRATION_4_5
import io.shellify.app.data.local.migration.MIGRATION_5_6
import io.shellify.app.data.local.migration.MIGRATION_6_7
import io.shellify.app.data.local.migration.MIGRATION_7_8
import io.shellify.app.data.local.migration.MIGRATION_8_9
import io.shellify.app.data.local.migration.MIGRATION_9_10
import java.io.File

@Database(
    entities = [
        WebAppEntity::class,
        CategoryEntity::class,
        NotificationEntity::class,
        NetworkRequestLogEntity::class,
        ClientCertificateEntity::class,
    ],
    version = 12,
    exportSchema = true,
)
@TypeConverters(IconSourceConverter::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun webAppDao(): WebAppDao
    abstract fun categoryDao(): CategoryDao
    abstract fun notificationDao(): NotificationDao
    abstract fun networkRequestLogDao(): NetworkRequestLogDao
    abstract fun clientCertificateDao(): ClientCertificateDao

    /** Returns once every write that was requested before is on disk: Room carries transactions out one by one. */
    suspend fun awaitWrites() = withTransaction { }

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        private const val NAME = "shellify.db"

        fun file(context: Context): File = context.getDatabasePath(NAME)

        /** Lets the recovery replace the files. Afterwards [getInstance] opens the database again. */
        fun closeInstance() = synchronized(this) {
            instance?.close()
            instance = null
        }

        fun getInstance(context: Context, crypto: CryptoManager): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: buildDatabase(context, crypto).also { instance = it }
            }
        }

        private fun buildDatabase(context: Context, crypto: CryptoManager): AppDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                NAME,
            )
                .openHelperFactory(EncryptedOpenHelperFactory(context, crypto))
                .addMigrations(
                    MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8,
                    MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12,
                )
                .build()
        }
    }
}
