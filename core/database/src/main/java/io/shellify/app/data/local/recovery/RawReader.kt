package io.shellify.app.data.local.recovery

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Reads a database that may be damaged. SQLCipher refuses all further work on a connection that met a bad page,
 * so every failure closes it and the next read opens a new one.
 */
internal class RawReader(private val access: DatabaseAccess) : AutoCloseable {

    private var db: SupportSQLiteDatabase? = null
    private var failures = 0

    /** False once so much has failed that going on would only take time: opening a connection derives the key again. */
    val canContinue: Boolean get() = failures < MAX_FAILURES

    fun <T> read(sql: String, vararg args: Any, block: (Cursor) -> T): Result<T> = runCatching {
        check(canContinue) { "Too many unreadable parts" }
        val open = db ?: access.openRaw().also { db = it }
        open.query(sql, args).use(block)
    }.onFailure {
        failures++
        close()
    }

    fun columnsOf(table: String): List<String> = read("PRAGMA table_info(`$table`)") { cursor ->
        generateSequence { if (cursor.moveToNext()) cursor.getString(1) else null }.toList()
    }.getOrDefault(emptyList())

    override fun close() {
        runCatching { db?.close() }
        db = null
    }

    private companion object {
        const val MAX_FAILURES = 40
    }
}
