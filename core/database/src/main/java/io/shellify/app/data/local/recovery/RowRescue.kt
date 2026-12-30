package io.shellify.app.data.local.recovery

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import io.shellify.app.data.local.AppDatabase
import io.shellify.app.data.local.entity.CategoryEntity
import io.shellify.app.data.local.entity.WebAppEntity
import io.shellify.app.data.mapper.toDomain
import io.shellify.app.domain.recovery.UnreadableRow
import java.util.UUID

/** @property values null when the row cannot be saved */
internal class RescuedRow(val row: UnreadableRow, val values: ContentValues?, val isChanged: Boolean)

/**
 * Rebuilds rows in the empty database [target]. A value that cannot be read, or that the app could not work with,
 * is replaced by the default of its column.
 */
internal class RowRescue(private val source: RawReader, private val target: AppDatabase) {

    private val db = target.openHelper.writableDatabase
    private val knownDefaults = mutableMapOf<String, Map<String, Any?>>()

    suspend fun rescueCategory(id: Long): RescuedRow = rescue(Table(CATEGORIES, defaultCategory()), id) { found ->
        found.putIfUsable("name") ?: return@rescue false
        true
    }

    suspend fun rescueApp(id: Long): RescuedRow = rescue(Table(WEB_APPS, defaultApp()), id) { found ->
        val url = found.putIfUsable("url")?.takeIf { it.isNotBlank() } ?: return@rescue false
        if (values.getAsString("name").isNullOrBlank()) replace("name", url)
        // Without the old value the app starts signed out. It must not share the storage of another one.
        if (values.getAsString("isolationId").isNullOrBlank()) replace("isolationId", UUID.randomUUID().toString())
        // The default would be no proxy, and the app would then connect directly without anyone noticing.
        if (found[PROXY_TYPE] === Unreadable) replace(PROXY_TYPE, "UNREADABLE")
        val category = values.getAsLong("categoryId")
        if (category != null && target.categoryDao().getById(category) == null) replace("categoryId", null)
        true
    }

    private suspend fun rescue(
        table: Table,
        id: Long,
        complete: suspend Draft.(Map<String, Any?>) -> Boolean,
    ): RescuedRow {
        val isWebApp = table.name == WEB_APPS
        val found = readRow(table, id)
        val draft = Draft(table, id)
        found.forEach { (column, value) -> draft.take(column, value) }
        val isComplete = draft.complete(found)
        val name = (found["name"] as? String)?.takeIf { it.isNotBlank() } ?: found["url"] as? String
        // Settings the app reads as its own types can still be wrong in a readable row. Then only the essential values stay.
        val isSaved = isComplete && (insert(draft, isWebApp) || insert(draft.essential(), isWebApp))
        return RescuedRow(
            UnreadableRow(isWebApp, id, name, isRepairable = isSaved),
            draft.values.takeIf { isSaved },
            draft.isChanged,
        )
    }

    private suspend fun insert(draft: Draft, isWebApp: Boolean): Boolean {
        val isUsable = runCatching {
            db.insert(draft.table.name, SQLiteDatabase.CONFLICT_REPLACE, draft.values)
            checkNotNull(target.readRow(isWebApp, draft.id))
        }.isSuccess
        if (!isUsable) db.delete(draft.table.name, "id = ?", arrayOf(draft.id))
        return isUsable
    }

    private fun readRow(table: Table, id: Long): Map<String, Any?> {
        val columns = source.columnsOf(table.name).filter { it in table.defaults }
        source.read("SELECT * FROM `${table.name}` WHERE id = ?", id) { cursor ->
            check(cursor.moveToNext())
            columns.associateWith { cursor.valueAt(cursor.getColumnIndexOrThrow(it)) }
        }.onSuccess { return it }
        return columns.associateWith { column ->
            source.read("SELECT `$column` FROM `${table.name}` WHERE id = ?", id) { cursor ->
                if (cursor.moveToNext()) cursor.valueAt(0) else Unreadable
            }.getOrDefault(Unreadable)
        }
    }

    private fun Cursor.valueAt(index: Int): Any? = when (getType(index)) {
        Cursor.FIELD_TYPE_NULL -> null
        Cursor.FIELD_TYPE_INTEGER -> getLong(index)
        Cursor.FIELD_TYPE_FLOAT -> getDouble(index)
        // Longer text would not fit into the one statement a backup has per row.
        Cursor.FIELD_TYPE_STRING -> getString(index).takeIf { it.length <= MAX_TEXT } ?: Unreadable
        else -> Unreadable
    }

    // The defaults come from the entity itself, so a new column needs no change here.
    private suspend fun defaultCategory() = defaultsOf(CATEGORIES) {
        target.categoryDao().insert(CategoryEntity(id = TEMPLATE_ID, name = ""))
    }

    private suspend fun defaultApp() = defaultsOf(WEB_APPS) {
        target.webAppDao().insert(WebAppEntity(id = TEMPLATE_ID, name = "", url = "", isolationId = ""))
    }

    private suspend fun defaultsOf(table: String, insert: suspend () -> Unit): Map<String, Any?> {
        knownDefaults[table]?.let { return it }
        insert()
        val defaults = db.query("SELECT * FROM `$table` WHERE id = $TEMPLATE_ID").use { cursor ->
            cursor.moveToFirst()
            cursor.columnNames.withIndex().associate { (index, column) -> column to cursor.valueAt(index) }
        }
        db.delete(table, "id = $TEMPLATE_ID", null)
        knownDefaults[table] = defaults
        return defaults
    }

    private class Table(val name: String, val defaults: Map<String, Any?>)

    private object Unreadable

    private class Draft(val table: Table, val id: Long) {
        var isChanged = false
            private set
        val values = ContentValues().also { new -> table.defaults.forEach { (column, value) -> new.putAny(column, value) } }
            .also { it.put("id", id) }

        fun take(column: String, value: Any?) {
            val isMissing = value == null && table.defaults[column] != null
            if (value === Unreadable || isMissing) isChanged = true else values.putAny(column, value)
        }

        fun replace(column: String, value: Any?) {
            values.putAny(column, value)
            isChanged = true
        }

        fun Map<String, Any?>.putIfUsable(column: String): String? =
            this[column]?.takeIf { it !== Unreadable }?.toString()?.also { this@Draft.values.put(column, it) }

        fun essential(): Draft = apply {
            table.defaults.filterKeys { it !in ESSENTIAL }.forEach { (column, value) -> values.putAny(column, value) }
            isChanged = true
        }

        private fun ContentValues.putAny(column: String, value: Any?) = when (value) {
            null -> putNull(column)
            is Long -> put(column, value)
            is Double -> put(column, value)
            else -> put(column, value.toString())
        }
    }

    private companion object {
        const val TEMPLATE_ID = Long.MAX_VALUE - 1
        const val MAX_TEXT = 400_000
        const val PROXY_TYPE = "custom_proxy_type"

        // Losing one of them must leave the app with an unusable proxy, never with none.
        val PROXY_COLUMNS =
            setOf(PROXY_TYPE, "custom_proxy_host", "custom_proxy_port", "custom_proxy_username", "custom_proxy_password")
        val ESSENTIAL = setOf("id", "name", "url", "isolationId", "categoryId") + PROXY_COLUMNS
    }
}

internal const val WEB_APPS = "web_apps"
internal const val CATEGORIES = "categories"

/** Reads the row the way the app does, which throws for a row the app would crash on. */
internal suspend fun AppDatabase.readRow(isWebApp: Boolean, id: Long): Any? =
    if (isWebApp) webAppDao().getById(id)?.toDomain() else categoryDao().getById(id)?.toDomain()
