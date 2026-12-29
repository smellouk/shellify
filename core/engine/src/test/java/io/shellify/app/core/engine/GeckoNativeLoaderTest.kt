package io.shellify.app.core.engine

import android.content.Context
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GeckoNativeLoaderTest {

    private val context: Context = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() = ShadowLog.clear()

    @Test
    fun `loads the libraries of the version the app uses`() {
        install(GeckoEngineManager.GECKO_VERSION)
        GeckoNativeLoader.injectAndLoad(context)
        assertTrue(hasTouchedLibraries())
    }

    // They would stay in memory, and the right version installed later would crash on first use.
    @Test
    fun `leaves the libraries of another version alone`() {
        install("162.0.20261201000000")
        GeckoNativeLoader.injectAndLoad(context)
        assertFalse(hasTouchedLibraries())
    }

    @Test
    fun `leaves libraries alone when no install was completed`() {
        install(GeckoEngineManager.GECKO_VERSION, isComplete = false)
        GeckoNativeLoader.injectAndLoad(context)
        assertFalse(hasTouchedLibraries())
    }

    // Every attempt is logged, also the failed ones: the test file is not a real library.
    private fun hasTouchedLibraries() = ShadowLog.getLogsForTag("GeckoNativeLoader").orEmpty().isNotEmpty()

    private fun install(version: String, isComplete: Boolean = true) {
        GeckoEngineManager.libsDir(context).apply { mkdirs() }.resolve("libxul.so").writeBytes(ByteArray(64))
        context.getSharedPreferences("gecko_engine", Context.MODE_PRIVATE).edit()
            .putBoolean("installed", isComplete).putString("version", version).commit()
    }
}
