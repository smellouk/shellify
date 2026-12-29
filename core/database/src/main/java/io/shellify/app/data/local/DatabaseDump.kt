package io.shellify.app.data.local

import androidx.sqlite.db.SupportSQLiteDatabase

/** The apps and categories as SQL text: the format of a backup, independent of the key of the database. */
object DatabaseDump {

    private const val INSERT = "INSERT OR REPLACE INTO `"
    private val TABLES = listOf("categories", "web_apps")

    fun export(db: SupportSQLiteDatabase): String = buildString {
        TABLES.forEach { table ->
            db.query("SELECT * FROM `$table`").use { cursor ->
                val columns = cursor.columnNames.joinToString(",") { "`$it`" }
                while (cursor.moveToNext()) {
                    val values = cursor.columnNames.indices.joinToString(",") { literal(cursor.getString(it)) }
                    append(INSERT).append("$table` ($columns) VALUES ($values);\n")
                }
            }
        }
    }

    /** Runs the inserts in [sql] and skips everything else: a backup file must not be able to run other statements. */
    fun restore(db: SupportSQLiteDatabase, sql: String) {
        db.beginTransaction()
        try {
            statements(sql)
                .filter { it.startsWith(INSERT) && it.removePrefix(INSERT).substringBefore("`") in TABLES }
                .forEach { statement -> runCatching { db.execSQL(statement) } }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // One line per statement, also for text with line breaks: releases before this one restore line by line.
    internal fun literal(value: String?): String {
        if (value == null) return "NULL"
        val quoted = "'${value.replace("'", "''")}'"
        if ('\n' !in value && '\r' !in value) return quoted
        var marker = "~br"
        while (marker in value) marker += "~"
        val line = quoted.replace("\n", "$marker.n").replace("\r", "$marker.r")
        return "replace(replace($line,'$marker.n',char(10)),'$marker.r',char(13))"
    }

    /** Splits at the semicolons outside quotes, so that older backups with line breaks inside a value are read too. */
    internal fun statements(sql: String): Sequence<String> = sequence {
        var start = 0
        var isInQuotes = false
        sql.forEachIndexed { index, char ->
            if (char == '\'') isInQuotes = !isInQuotes
            if (char == ';' && !isInQuotes) {
                yield(sql.substring(start, index).trim())
                start = index + 1
            }
        }
        yield(sql.substring(start).trim())
    }.filter { it.isNotEmpty() }
}
