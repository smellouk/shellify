package io.shellify.app.core.recovery

import io.shellify.app.core.backup.BackupContent
import io.shellify.app.core.backup.WebsiteDataRestore
import io.shellify.app.core.recovery.RepairResult.Reason
import io.shellify.app.domain.recovery.DatabaseDoctor
import io.shellify.app.domain.recovery.DatabaseHealth
import io.shellify.app.domain.recovery.SalvagedDatabase
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class RepairTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val checks = FakeChecks()
    private val store = FakeStore()
    private val doctor = FakeDoctor()
    private val target = FakeFile()
    private val steps = mutableListOf<RepairStep>()

    private lateinit var swap: DataSwap
    private lateinit var data: File
    private lateinit var website: File

    @Before
    fun setUp() {
        data = file("databases/shellify.db", "old")
        website = file("app_webview/Cookies", "login")
        swap = DataSwap(folder.root, File(folder.root, "recovery/journal"), File(folder.root, "recovery/aside"))
    }

    @Test
    fun `a repair saves, clears and restores and keeps the websites`() = runTest {
        assertEquals(RepairResult.Done(2), repair())
        assertEquals("backup of 2", data.readText())
        assertEquals("login", website.readText())
        assertEquals(RepairStep.entries, steps)
        assertTrue(store.isMarkedSeen)
        assertNull("the stored password stays", store.typedPassword)
        assertFalse(File(folder.root, "recovery/aside").exists())
    }

    @Test
    fun `websites are cleared when asked`() = runTest {
        repair(isClearingWebsites = true)
        assertFalse(website.exists())
    }

    @Test
    fun `nothing is cleared when the file cannot be written`() = runTest {
        target.isWriteFailing = true
        assertUntouched(Reason.CANNOT_WRITE_BACKUP, repair())
    }

    @Test
    fun `nothing is cleared when the file is cut off`() = runTest {
        target.isCutOff = true
        assertUntouched(Reason.CANNOT_WRITE_BACKUP, repair())
    }

    @Test
    fun `nothing is cleared when the file cannot be decrypted`() = runTest {
        store.isOpenFailing = true
        assertUntouched(Reason.CANNOT_WRITE_BACKUP, repair())
        target.content = byteArrayOf(1)
        assertUntouched(Reason.CANNOT_READ_BACKUP, create().restore("p", target, steps::add))
    }

    @Test
    fun `the old data comes back when the restore fails`() = runTest {
        store.isApplyFailing = true
        assertEquals(RepairResult.Failed(Reason.UNEXPECTED), repair(isClearingWebsites = true))
        assertRestored()
    }

    @Test
    fun `the old data comes back when apps are missing afterwards`() = runTest {
        doctor.appsAfterClearing = 1
        assertEquals(RepairResult.Failed(Reason.STILL_BROKEN), repair())
        assertRestored()
    }

    @Test
    fun `the old data comes back when the app is still broken afterwards`() = runTest {
        checks.database = DatabaseHealth.Damaged("x")
        assertEquals(RepairResult.Failed(Reason.STILL_BROKEN), repair())
        assertRestored()
    }

    @Test
    fun `a broken GeckoView does not stop the repair of the data`() = runTest {
        checks.isGeckoComplete = false
        assertEquals(RepairResult.Done(2), repair())
    }

    @Test
    fun `an existing file replaces everything including the websites`() = runTest {
        target.content = "backup of 9".toByteArray()
        assertEquals(RepairResult.Done(2), create().restore("p", target, steps::add))
        assertEquals("backup of 9", data.readText())
        assertEquals("p", store.typedPassword)
        assertFalse(website.exists())
    }

    @Test
    fun `sign-ins that wait for the next start are taken back when the restore fails`() = runTest {
        target.content = "backup of 9".toByteArray()
        val waiting = File(folder.root, WebsiteDataRestore.PATH)
        store.onApply = { file("${WebsiteDataRestore.PATH}/ready", "") }
        assertEquals(RepairResult.Done(2), create().restore("p", target, steps::add))
        assertTrue(waiting.exists())

        waiting.deleteRecursively()
        doctor.appsAfterClearing = -1
        create().restore("p", target, steps::add)
        assertFalse(waiting.exists())
    }

    @Test
    fun `a fresh start leaves nothing behind`() = runTest {
        doctor.appsAfterClearing = 0
        assertEquals(RepairResult.Done(0), create().startFresh(steps::add))
        assertFalse(data.exists())
        assertFalse(website.exists())
        assertFalse(store.isMarkedSeen)
    }

    @Test
    fun `a repair that was killed is undone`() {
        swap.begin(store.paths(isClearingWebsites = true))
        file("databases/shellify.db", "half")
        file("files/icons/new.png", "half")

        val afterRestart = DataSwap(folder.root, File(folder.root, "recovery/journal"), File(folder.root, "recovery/aside"))
        assertTrue(afterRestart.isUnfinished)
        assertTrue(afterRestart.rollBack())
        assertRestored()
        assertFalse(File(folder.root, "files/icons").exists())
        assertFalse(afterRestart.rollBack())
    }

    @Test
    fun `a rollback that was killed can be repeated`() {
        swap.begin(store.paths(isClearingWebsites = true))
        // The first file is back already, the others are not.
        data.parentFile!!.mkdirs()
        File(folder.root, "recovery/aside/databases/shellify.db").renameTo(data)
        swap.rollBack()
        assertRestored()
    }

    private fun assertUntouched(reason: Reason, result: RepairResult) {
        assertEquals(RepairResult.Failed(reason), result)
        assertFalse(RepairStep.CLEARING in steps)
        assertEquals("old", data.readText())
    }

    private fun assertRestored() {
        assertEquals("old", data.readText())
        assertEquals("login", website.readText())
        assertFalse(swap.isUnfinished)
    }

    private suspend fun repair(isClearingWebsites: Boolean = false) =
        create().saveAndRestore("p", target, isClearingWebsites, steps::add) { sql -> sql.toByteArray() }

    private fun create() = Repair(swap, store, Diagnoser(checks, { emptyList() }, { false }, ""), doctor) { source, _ ->
        if (store.isOpenFailing) throw IOException() else BackupContent(source)
    }

    private fun file(path: String, text: String) = File(folder.root, path).apply {
        parentFile?.mkdirs()
        writeText(text)
    }

    private inner class FakeDoctor : DatabaseDoctor {
        var appsAfterClearing = 2
        override suspend fun check() = checks.database
        override suspend fun salvage() = SalvagedDatabase(
            "backup of 2", appCount = if (RepairStep.CLEARING in steps) appsAfterClearing else 2, categoryCount = 0,
        )
        override suspend fun repairRows() = 0
        override fun close() = Unit
    }

    private inner class FakeStore : ReplaceableStore {
        var isOpenFailing = false
        var isApplyFailing = false
        var onApply: () -> Unit = {}
        var isMarkedSeen = false
        var typedPassword: String? = null
        override fun paths(isClearingWebsites: Boolean) =
            OwnData.paths() + if (isClearingWebsites) OwnData.websiteData(folder.root) else emptyList()

        override suspend fun reset() = assertFalse(data.exists())
        override suspend fun apply(content: BackupContent, typedPassword: String?) {
            this.typedPassword = typedPassword
            file("databases/shellify.db", content.open().reader().readText())
            onApply()
            if (isApplyFailing) throw IOException()
        }

        override suspend fun readIntroductions() = Introductions(true, 3, 4)
        override suspend fun markSeen(introductions: Introductions) {
            isMarkedSeen = true
        }
    }

    private class FakeFile : BackupFile {
        var content = ByteArray(0)
        var isWriteFailing = false
        var isCutOff = false
        override fun write(bytes: ByteArray) {
            if (isWriteFailing) throw IOException()
            content = if (isCutOff) bytes.copyOf(bytes.size - 1) else bytes
        }

        override fun read() = content.inputStream()
    }
}
