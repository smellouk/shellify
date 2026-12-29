package io.shellify.app.data.local.recovery

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import io.shellify.app.core.crypto.CryptoManager
import io.shellify.app.core.crypto.DatabaseKeyState
import io.shellify.app.data.local.AppDatabase
import io.shellify.app.data.local.DatabaseDump
import io.shellify.app.domain.model.LockType
import io.shellify.app.domain.recovery.DatabaseDoctor
import io.shellify.app.domain.recovery.DatabaseHealth
import io.shellify.app.domain.recovery.SalvagedDatabase
import io.shellify.app.domain.recovery.UnreadableRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class DatabaseDoctorImpl internal constructor(private val access: DatabaseAccess) : DatabaseDoctor {

    constructor(context: Context, crypto: CryptoManager) : this(EncryptedDatabaseAccess(context, crypto))

    override suspend fun check(): DatabaseHealth = withContext(Dispatchers.IO) {
        when {
            !access.file.exists() || access.file.length() == 0L -> DatabaseHealth.Missing
            access.keyState() != DatabaseKeyState.USABLE -> DatabaseHealth.KeyLost
            else -> checkFile() ?: checkRows()
        }
    }

    private suspend fun checkFile(): DatabaseHealth? = RawReader(access).use { reader ->
        val found = reader.read("PRAGMA user_version") { cursor ->
            cursor.moveToFirst()
            cursor.getInt(0)
        }.getOrElse { return DatabaseHealth.Damaged(it.javaClass.simpleName) }
        val supported = withInMemory { it.openHelper.readableDatabase.version }
        if (found > supported) return DatabaseHealth.NewerVersion(found, supported)
        val result = reader.read("PRAGMA quick_check(1)") { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else ""
        }.getOrElse { it.javaClass.simpleName }
        if (result == "ok") null else DatabaseHealth.Damaged(result.take(MAX_DETAIL))
    }

    private suspend fun checkRows(): DatabaseHealth = try {
        val room = access.openRoom()
        room.openHelper.writableDatabase
        val unreadable = RawReader(access).use { reader ->
            TABLES.flatMap { table ->
                reader.findRowIds(table).ids
                    .filterNot { isReadable(room, table == WEB_APPS, it) }
                    .map { table to it }
            }
        }
        if (unreadable.isEmpty()) DatabaseHealth.Healthy else DatabaseHealth.UnreadableRows(describe(unreadable))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Only Room's own check of the tables has a message that is sure to name no stored value.
        val message = e.message.takeIf { e is IllegalStateException }.orEmpty()
        DatabaseHealth.UpdateFailed("${e.javaClass.simpleName} $message".trim().take(MAX_DETAIL))
    } finally {
        access.closeRoom()
    }

    private suspend fun isReadable(room: AppDatabase, isWebApp: Boolean, id: Long): Boolean = try {
        room.readRow(isWebApp, id)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    private suspend fun describe(rows: List<Pair<String, Long>>): List<UnreadableRow> =
        rescue { rescue -> rows.map { (table, id) -> rescue.rescue(table, id).row } }

    override suspend fun salvage(): SalvagedDatabase = withContext(Dispatchers.IO) {
        if (!access.file.exists() || access.keyState() != DatabaseKeyState.USABLE) return@withContext NOTHING
        access.closeRoom()
        withInMemory { target ->
            RawReader(access).use { reader ->
                val rescue = RowRescue(reader, target)
                val found = TABLES.associateWith { reader.findRowIds(it) }
                val rows = found.flatMap { (table, rows) -> rows.ids.map { rescue.rescue(table, it) } }
                val saved = rows.filter { it.values != null }
                SalvagedDatabase(
                    sql = DatabaseDump.export(target.openHelper.readableDatabase),
                    appCount = saved.count { it.row.isWebApp },
                    categoryCount = saved.count { !it.row.isWebApp },
                    changed = saved.filter { it.isChanged }.map { it.row },
                    lost = rows.filter { it.values == null }.map { it.row },
                    hasLockedApps = saved.any { it.values?.getAsString("lockType") == LockType.SYSTEM.name },
                    isIncomplete = found.values.any { !it.isComplete },
                )
            }
        }
    }

    override fun close() = access.closeRoom()

    override suspend fun repairRows(): Int = withContext(Dispatchers.IO) {
        val rows = (check() as? DatabaseHealth.UnreadableRows)?.rows ?: return@withContext 0
        val rescued = rescue { rescue ->
            // The categories have to be there before the apps that belong to them.
            RawReader(access).use { it.findRowIds(CATEGORIES).ids }.forEach { id -> rescue.rescue(CATEGORIES, id) }
            rows.map { rescue.rescue(if (it.isWebApp) WEB_APPS else CATEGORIES, it.id) }
        }
        write(rescued)
        rows.size
    }

    private fun write(rows: List<RescuedRow>) {
        val db = access.openRaw()
        try {
            // Replacing a row must not take the notifications that belong to it along.
            db.setForeignKeyConstraintsEnabled(false)
            db.beginTransaction()
            try {
                rows.forEach { rescued ->
                    val table = if (rescued.row.isWebApp) WEB_APPS else CATEGORIES
                    val values = rescued.values
                    if (values != null) {
                        db.insert(table, SQLiteDatabase.CONFLICT_REPLACE, values)
                    } else {
                        db.delete(table, "id = ?", arrayOf(rescued.row.id))
                        dropReferences(db, rescued.row)
                    }
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } finally {
            db.close()
        }
    }

    private fun dropReferences(db: SupportSQLiteDatabase, row: UnreadableRow) {
        if (row.isWebApp) {
            db.delete("notifications", "app_id = ?", arrayOf(row.id))
            db.delete("network_request_logs", "app_id = ?", arrayOf(row.id))
            db.delete("client_certificates", "app_id = ?", arrayOf(row.id))
        } else {
            db.execSQL("UPDATE web_apps SET categoryId = NULL WHERE categoryId = ?", arrayOf(row.id))
        }
    }

    private suspend fun RowRescue.rescue(table: String, id: Long): RescuedRow =
        if (table == WEB_APPS) rescueApp(id) else rescueCategory(id)

    private suspend fun <T> rescue(block: suspend (RowRescue) -> T): T = withInMemory { target ->
        RawReader(access).use { reader -> block(RowRescue(reader, target)) }
    }

    private inline fun <T> withInMemory(block: (AppDatabase) -> T): T {
        val db = access.openInMemory()
        return try {
            block(db)
        } finally {
            db.close()
        }
    }

    private companion object {
        // Categories first: apps point to them.
        val TABLES = listOf(CATEGORIES, WEB_APPS)
        val NOTHING = SalvagedDatabase(sql = "", appCount = 0, categoryCount = 0)
        const val MAX_DETAIL = 500
    }
}
