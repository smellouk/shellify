package io.shellify.app.core.recovery

import io.shellify.app.core.backup.BackupContent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SavedPasswordTest {

    private val file = object : BackupFile {
        override fun write(bytes: ByteArray) = error("Only read here")
        override fun read() = byteArrayOf(1).inputStream()
    }

    private fun saved(read: suspend () -> String?) = SavedPassword(read) { source, password ->
        if (password == "right") BackupContent(source) else throw IOException("Wrong password")
    }

    @Test
    fun `the saved password is found and opens its own backup`() = runTest {
        assertEquals("right", saved { "right" }.read())
        assertTrue(saved { "right" }.opens(file))
    }

    @Test
    fun `a backup with another password is not opened`() = runTest {
        assertFalse(saved { "older" }.opens(file))
    }

    @Test
    fun `settings that are empty or broken count as no password`() = runTest {
        assertNull(saved { null }.read())
        assertFalse(saved { null }.opens(file))
        assertNull(saved { throw IOException("Damaged") }.read())
        assertFalse(saved { throw IOException("Damaged") }.opens(file))
    }
}
