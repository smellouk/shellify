package io.shellify.app.core.recovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RecoveryFilesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var files: RecoveryFiles

    @Before
    fun setUp() {
        files = RecoveryFiles(File(folder.root, "recovery"))
    }

    @Test
    fun `the state of a run is remembered`() {
        assertEquals(RunState(), files.runState)
        files.runState = RunState(2, 77, 1234)
        assertEquals(RunState(2, 77, 1234), files.runState)
    }

    @Test
    fun `damaged files count as empty`() {
        files.runState = RunState(2, 77, 1234)
        File(folder.root, "recovery").listFiles()!!.forEach { it.writeText("\u0000x") }
        assertEquals(RunState(), files.runState)
        assertEquals(emptyList<CrashRecord>(), files.crashRecords)
    }

    @Test
    fun `only the last crashes are kept, and without messages`() {
        repeat(7) { files.addCrash(CrashRecord.of(IllegalStateException("https://private.example"), it.toLong(), "1")) }
        assertEquals(listOf(2L, 3L, 4L, 5L, 6L), files.crashRecords.map { it.time })
        assertFalse(files.crashRecords.first().trace.contains("private"))
        assertTrue(files.crashRecords.first().trace.startsWith("java.lang.IllegalStateException\n    at "))
    }

    @Test
    fun `damaged settings are remembered until they are dealt with`() {
        assertFalse(files.isSettingsDamaged)
        files.isSettingsDamaged = true
        files.runState = RunState()
        assertTrue(RecoveryFiles(File(folder.root, "recovery")).isSettingsDamaged)
        files.isSettingsDamaged = false
        assertFalse(files.isSettingsDamaged)
    }

    @Test
    fun `nothing throws when the folder cannot be written`() {
        File(folder.root, "recovery").writeText("a file")
        files.runState = RunState(1)
        files.isGeckoLoading = true
        assertFalse(files.isGeckoLoading)
    }
}
