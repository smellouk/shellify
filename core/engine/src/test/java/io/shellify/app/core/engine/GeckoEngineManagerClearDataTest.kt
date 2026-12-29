package io.shellify.app.core.engine

import android.content.Context
import android.os.Build
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.StorageController
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GeckoEngineManagerClearDataTest {

    private val runtime = mockk<GeckoRuntime>(relaxed = true)
    private val context: Context = RuntimeEnvironment.getApplication()
    private val prefs = FakeGeckoPrefStore()
    private var createdRuntimes = 0
    private lateinit var manager: GeckoEngineManager

    @Before
    fun setUp() {
        manager = GeckoEngineManager(context)
        manager.torRouting = GeckoTorRouting(prefs, CoroutineScope(UnconfinedTestDispatcher()))
        manager.runtimeFactory = { createdRuntimes++; runtime }
    }

    @Test
    fun `starts Gecko to clear data stored by an earlier process`() {
        install()
        createGeckoProfile()

        manager.clearDataForContext("cat_1")
        manager.clearDataForContext("iso-1")

        assertEquals(1, createdRuntimes)
        verify { runtime.storageController.clearDataForSessionContext("cat_1") }
        verify { runtime.storageController.clearDataForSessionContext("iso-1") }
    }

    @Test
    fun `does not start Gecko when it never stored anything`() {
        install()

        manager.clearDataForContext("cat_1")

        assertEquals(0, createdRuntimes)
    }

    @Test
    fun `does not start Gecko when its libraries are not installed`() {
        createGeckoProfile()

        manager.clearDataForContext("cat_1")

        assertEquals(0, createdRuntimes)
    }

    @Test
    fun `keeps the Tor route of a running session`() = runTest {
        manager.getRuntime()
        assertTrue(manager.torRouting.enter())
        val writes = prefs.writes.size

        manager.clearDataForContext("cat_1")

        verify { runtime.storageController.clearDataForSessionContext("cat_1") }
        assertEquals(writes, prefs.writes.size)
        assertEquals(1, prefs.values["network.proxy.type"])
    }

    @Test
    fun `forgets client certificates and nothing a user would miss`() {
        manager.forgetClientCertificates()
        assertEquals(0, createdRuntimes)

        manager.getRuntime()
        manager.forgetClientCertificates()

        val flags = slot<Long>()
        verify(exactly = 1) { runtime.storageController.clearData(capture(flags)) }
        assertEquals(0L, flags.captured and StorageController.ClearFlags.PERMISSIONS)
        assertEquals(StorageController.ClearFlags.SITE_SETTINGS, flags.captured or StorageController.ClearFlags.PERMISSIONS)
    }

    private fun install() {
        context.getSharedPreferences("gecko_engine", Context.MODE_PRIVATE).edit()
            .putBoolean("installed", true)
            .putString("version", GeckoEngineManager.GECKO_VERSION)
            .commit()
        val libs = File(context.filesDir, "gecko_engine/lib/${Build.SUPPORTED_ABIS.first()}").apply { mkdirs() }
        File(libs, "libxul.so").createNewFile()
    }

    private fun createGeckoProfile() {
        File(context.filesDir, "mozilla").mkdirs()
    }
}
