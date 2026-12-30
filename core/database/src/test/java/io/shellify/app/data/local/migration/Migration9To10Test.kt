package io.shellify.app.data.local.migration

import org.junit.Assert.assertEquals
import org.junit.Test

/** The SQL of MIGRATION_9_10. The instrumented test of the same name runs it on a real database. */
class Migration9To10Test {

    private val statements = mutableListOf<String>().also { MIGRATION_9_10.migrate(StubSupportSQLiteDatabase(it)) }

    @Test
    fun `migration goes from version 9 to 10`() {
        assertEquals(9, MIGRATION_9_10.startVersion)
        assertEquals(10, MIGRATION_9_10.endVersion)
    }

    @Test
    fun `migration only adds the proxy, none for every stored app`() {
        val expected = listOf("type TEXT NOT NULL DEFAULT 'NONE'", "host TEXT", "port INTEGER", "username TEXT", "password TEXT")
            .map { "ALTER TABLE web_apps ADD COLUMN custom_proxy_$it" }
        assertEquals(expected, statements)
    }
}
