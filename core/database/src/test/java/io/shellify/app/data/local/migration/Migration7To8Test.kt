package io.shellify.app.data.local.migration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The SQL of MIGRATION_7_8. The instrumented test of the same name runs it on a real database. */
class Migration7To8Test {

    private val statements = mutableListOf<String>().also { MIGRATION_7_8.migrate(StubSupportSQLiteDatabase(it)) }

    @Test
    fun `migration goes from version 7 to 8`() {
        assertEquals(7, MIGRATION_7_8.startVersion)
        assertEquals(8, MIGRATION_7_8.endVersion)
    }

    @Test
    fun `migration only creates the client_certificates table`() {
        assertEquals(1, statements.size)
        assertTrue(statements.single().startsWith("CREATE TABLE IF NOT EXISTS client_certificates"))
    }

    @Test
    fun `table has one row per app, host and port`() {
        val sql = statements.single()
        assertTrue(sql.contains("app_id INTEGER NOT NULL"))
        assertTrue(sql.contains("host TEXT NOT NULL"))
        assertTrue(sql.contains("port INTEGER NOT NULL"))
        assertTrue(sql.contains("alias TEXT NOT NULL"))
        assertTrue(sql.contains("PRIMARY KEY (app_id, host, port)"))
    }

    @Test
    fun `choices go with their app`() {
        assertTrue(statements.single().contains("FOREIGN KEY (app_id) REFERENCES web_apps(id) ON DELETE CASCADE"))
    }
}
