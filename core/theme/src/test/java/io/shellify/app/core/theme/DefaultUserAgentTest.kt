package io.shellify.app.core.theme

import io.shellify.app.domain.model.UserAgentMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DefaultUserAgentTest {

    @Test
    fun `it is the engine's own until one is chosen, and the choice stays`() = runBlocking {
        val themeManager = ThemeManager(RuntimeEnvironment.getApplication())
        assertEquals(UserAgentMode.DEFAULT, themeManager.defaultUaMode.first())

        themeManager.setDefaultUaMode(UserAgentMode.CHROME_MOBILE)
        assertEquals(UserAgentMode.CHROME_MOBILE, themeManager.defaultUaMode.first())
    }
}
