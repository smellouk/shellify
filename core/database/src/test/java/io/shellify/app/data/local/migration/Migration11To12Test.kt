package io.shellify.app.data.local.migration

import org.junit.Assert.assertEquals
import org.junit.Test

/** The SQL of MIGRATION_11_12. The instrumented test of the same name runs it on a real database. */
class Migration11To12Test {

    private val statements = mutableListOf<String>().also { MIGRATION_11_12.migrate(StubSupportSQLiteDatabase(it)) }

    @Test
    fun `migration goes from version 11 to 12`() {
        assertEquals(11, MIGRATION_11_12.startVersion)
        assertEquals(12, MIGRATION_11_12.endVersion)
    }

    @Test
    fun `migration only adds columns that change nothing for a stored app`() {
        assertEquals(
            listOf(
                "ALTER TABLE web_apps ADD COLUMN text_size_percent INTEGER NOT NULL DEFAULT 100",
                "ALTER TABLE web_apps ADD COLUMN page_theme TEXT NOT NULL DEFAULT 'AUTO'",
                "ALTER TABLE web_apps ADD COLUMN picture_in_picture_enabled INTEGER NOT NULL DEFAULT 0",
            ),
            statements,
        )
    }
}
