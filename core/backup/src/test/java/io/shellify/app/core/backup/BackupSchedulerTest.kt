package io.shellify.app.core.backup

import android.content.Context
import android.util.Log
import androidx.datastore.core.CorruptionException
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.security.KeyStoreException

class BackupSchedulerTest {

    private var reports = 0

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any(), any<String>(), any()) } returns 0
    }

    @After
    fun tearDown() = unmockkStatic(Log::class)

    @Test
    fun `a phone without a working keystore still starts the app`() = runTest {
        val error = KeyStoreException("AndroidKeyStore not found")

        BackupScheduler.follow(mockk<Context>(), onDamaged = { reports++ }) { throw error }

        verify { Log.w(any(), any<String>(), error) }
        assertEquals(0, reports)
    }

    @Test
    fun `a damaged settings file is reported`() = runTest {
        followSettingsThatFailWith(CorruptionException("damaged"))
        assertEquals(1, reports)
    }

    @Test
    fun `a passing read error is not reported as damage`() = runTest {
        followSettingsThatFailWith(IOException())
        assertEquals(0, reports)
    }

    private suspend fun followSettingsThatFailWith(error: Exception) {
        val settings = mockk<BackupSettings> { every { activeSchedule } returns flow { throw error } }
        BackupScheduler.follow(mockk<Context>(), onDamaged = { reports++ }) { settings }
    }
}
