package io.shellify.app.data.local.migration

import org.junit.Assert.assertEquals
import org.junit.Test

/** The SQL of MIGRATION_8_9. The instrumented test of the same name runs it on a real database. */
class Migration8To9Test {

    private val statements = mutableListOf<String>().also { MIGRATION_8_9.migrate(StubSupportSQLiteDatabase(it)) }

    @Test
    fun `migration goes from version 8 to 9`() {
        assertEquals(8, MIGRATION_8_9.startVersion)
        assertEquals(9, MIGRATION_8_9.endVersion)
    }

    @Test
    fun `migration only adds the switch, off for every stored app`() {
        assertEquals(listOf("ALTER TABLE web_apps ADD COLUMN allow_http INTEGER NOT NULL DEFAULT 0"), statements)
    }
}
