package io.shellify.app.core.backup

import android.app.Application
import androidx.work.ListenableWorker.Result
import androidx.work.WorkerParameters
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class BackupWorkerTest {

    private val settings = mockk<BackupSettings>()
    private val app = mockk<Application>(moreInterfaces = arrayOf(BackupServiceProvider::class)).also {
        every { it.applicationContext } returns it
        val provider = it as BackupServiceProvider
        every { provider.backupSettings } returns settings
        every { provider.backupManager } returns mockk()
    }
    private val worker = BackupWorker(app, mockk<WorkerParameters>(relaxed = true))

    private fun setCanBackUp(canBackUp: Boolean) = every { (app as BackupServiceProvider).canBackUp } returns canBackUp

    @Test
    fun `an app that waits for a repair is not backed up`() = runTest {
        setCanBackUp(false)
        assertEquals(Result.retry(), worker.doWork())
        coVerify(exactly = 0) { settings.getPassword() }
    }

    @Test
    fun `a backup without a password fails`() = runTest {
        setCanBackUp(true)
        coEvery { settings.getPassword() } returns null
        assertEquals(Result.failure(), worker.doWork())
    }
}
