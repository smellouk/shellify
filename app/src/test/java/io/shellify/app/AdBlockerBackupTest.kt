package io.shellify.app

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.shellify.app.core.engine.AdBlockAddon
import io.shellify.app.core.engine.AdBlockAddonManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AdBlockerBackupTest {

    private val addons = mockk<AdBlockAddonManager>(relaxed = true)
    private val backup = AdBlockerBackup { addons }

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `what a backup keeps is restored`() = runTest {
        (AdBlockAddon.entries + null).forEach { choice ->
            every { addons.savedChoice } returns choice
            backup.restore(backup.name)
            verify(exactly = 1) { addons.restore(choice) }
        }
    }

    @Test
    fun `an unknown name leaves the choice alone`() = runTest {
        backup.restore("SOMETHING_ELSE")
        verify(exactly = 0) { addons.restore(any()) }
    }

    @Test
    fun `the name of the built-in ad blocker stays the same`() {
        every { addons.savedChoice } returns null
        assertEquals("BUILT_IN", backup.name)
    }
}
