package io.shellify.app.data.local.migration

import org.junit.Assert.assertEquals
import org.junit.Test

/** The SQL of MIGRATION_10_11. The instrumented test of the same name runs it on a real database. */
class Migration10To11Test {

    private val statements = mutableListOf<String>().also { MIGRATION_10_11.migrate(StubSupportSQLiteDatabase(it)) }

    @Test
    fun `migration goes from version 10 to 11`() {
        assertEquals(10, MIGRATION_10_11.startVersion)
        assertEquals(11, MIGRATION_10_11.endVersion)
    }

    @Test
    fun `migration only adds background audio, off for every stored app`() {
        assertEquals(
            listOf("ALTER TABLE web_apps ADD COLUMN background_audio_enabled INTEGER NOT NULL DEFAULT 0"),
            statements,
        )
    }
}
