package io.shellify.app.core.isolation

import android.webkit.CookieManager
import androidx.datastore.preferences.core.emptyPreferences
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * Below API 33 (SDK_INT is 0 in JVM tests) all apps share one cookie jar. A session that starts
 * while the previous one is still being saved would otherwise mix the cookies of both.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class IsolationManagerCookieJarOrderTest {

    private val mainDispatcher = StandardTestDispatcher()
    private val events = mutableListOf<String>()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
        mockkStatic(CookieManager::class)
        every { CookieManager.getInstance() } returns mockk(relaxed = true)
        mockkConstructor(CookieJarManager::class)
        coEvery { anyConstructed<CookieJarManager>().saveAndClearFor(any(), any()) } coAnswers { slowly("save ${firstArg<String>()}") }
        coEvery { anyConstructed<CookieJarManager>().deleteFor(any()) } coAnswers {
            slowly("delete ${firstArg<String>()}")
            emptyPreferences()
        }
        coEvery { anyConstructed<CookieJarManager>().restoreFor(any()) } coAnswers { slowly("restore ${firstArg<String>()}") }
    }

    @After
    fun tearDown() {
        unmockkAll()
        Dispatchers.resetMain()
    }

    @Test
    fun `the ending session is saved before the next one is restored`() = runTest(mainDispatcher) {
        val manager = IsolationManager(mockk(relaxed = true), mockk(relaxed = true))

        manager.onSessionEnd("old", setOf("https://example.com"))
        manager.restoreSession("new")

        assertEquals(listOf("save old started", "save old done", "restore new started", "restore new done"), events)
    }

    @Test
    fun `a discarded session is deleted before the next one is restored`() = runTest(mainDispatcher) {
        val manager = IsolationManager(mockk(relaxed = true), mockk(relaxed = true))

        manager.discardSession("old")
        manager.restoreSession("new")

        assertEquals(listOf("delete old started", "delete old done", "restore new started", "restore new done"), events)
    }

    private suspend fun slowly(step: String) {
        events += "$step started"
        delay(STEP_MS)
        events += "$step done"
    }

    private companion object {
        const val STEP_MS = 1_000L
    }
}
