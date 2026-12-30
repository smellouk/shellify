package io.shellify.app.core.backup

import android.content.Context
import android.util.Log
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.security.KeyStoreException

class BackupSchedulerTest {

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

        BackupScheduler.follow(mockk<Context>()) { throw error }

        verify { Log.w(any(), any<String>(), error) }
    }
}
