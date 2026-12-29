package io.shellify.app.core.engine

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoPreferenceController
import org.mozilla.geckoview.GeckoRuntime

@OptIn(ExperimentalCoroutinesApi::class)
class GeckoEngineManagerSafeBrowsingTest {

    private val prefs = mutableMapOf<String, Boolean>()
    private val contentBlocking = mockk<ContentBlocking.Settings>(relaxed = true)
    private val runtime = mockk<GeckoRuntime>(relaxed = true) {
        every { settings.contentBlocking } returns this@GeckoEngineManagerSafeBrowsingTest.contentBlocking
    }
    private lateinit var manager: GeckoEngineManager

    @Before
    fun setUp() {
        mockkStatic(GeckoPreferenceController::class)
        every { GeckoPreferenceController.setGeckoPref(any(), any<Boolean>(), any()) } answers {
            prefs[firstArg()] = secondArg()
            mockk()
        }
        manager = GeckoEngineManager(mockk(relaxed = true))
        manager.torRouting = GeckoTorRouting(FakeGeckoPrefStore(), CoroutineScope(UnconfinedTestDispatcher()))
        manager.runtimeFactory = { runtime }
    }

    @After
    fun tearDown() = unmockkStatic(GeckoPreferenceController::class)

    @Test
    fun `the lists follow the setting without a restart`() {
        manager.getRuntime()

        listOf(true, false).forEach { isEnabled ->
            manager.applySafeBrowsing(isEnabled)

            assertEquals(
                mapOf(
                    "browser.safebrowsing.features.malware.update" to isEnabled,
                    "browser.safebrowsing.features.phishing.update" to isEnabled,
                ),
                prefs,
            )
        }
        verify(exactly = 1) { contentBlocking.setSafeBrowsing(ContentBlocking.SafeBrowsing.DEFAULT) }
        verify(exactly = 1) { contentBlocking.setSafeBrowsing(ContentBlocking.SafeBrowsing.NONE) }
    }

    @Test
    fun `the setting is kept for a runtime that does not exist yet`() {
        manager.applySafeBrowsing(true)

        assertEquals(emptyMap<String, Boolean>(), prefs)
        assertEquals(true, manager.isSafeBrowsingEnabled())
    }
}
