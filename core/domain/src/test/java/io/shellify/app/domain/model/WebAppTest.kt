package io.shellify.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebAppTest {

    private fun app(iconSource: IconSource? = null) =
        WebApp(name = "Test", url = "https://example.com", iconSource = iconSource)

    @Test
    fun `locked, incognito and Tor apps are private, one with only a proxy is not`() {
        assertFalse(app().isPrivate)
        assertFalse(app().copy(customProxy = CustomProxy(ProxyType.HTTP, "10.0.0.1", 8080)).isPrivate)
        assertTrue(app().copy(lockType = LockType.PASSWORD).isPrivate)
        assertTrue(app().copy(lockType = LockType.SYSTEM).isPrivate)
        assertTrue(app().copy(alwaysIncognito = true).isPrivate)
        assertTrue(app().copy(useTor = true).isPrivate)
    }

    // ── iconPath computed property ────────────────────────────────────────────

    @Test
    fun `iconPath returns path when iconSource is Path`() {
        val app = app(IconSource.Path("/data/icons/app.png"))
        assertEquals("/data/icons/app.png", app.iconPath)
    }

    @Test
    fun `iconPath returns renderedPath when iconSource is SvgIcon with renderedPath`() {
        val app = app(IconSource.SvgIcon("github", "#24292e", "/cache/github.png"))
        assertEquals("/cache/github.png", app.iconPath)
    }

    @Test
    fun `iconPath returns null when iconSource is SvgIcon without renderedPath`() {
        val app = app(IconSource.SvgIcon("github", "#24292e", null))
        assertNull(app.iconPath)
    }

    @Test
    fun `iconPath returns null when iconSource is null`() {
        val app = app(null)
        assertNull(app.iconPath)
    }

    // ── defaults ──────────────────────────────────────────────────────────────

    @Test
    fun `default lockType is NONE`() {
        assertEquals(LockType.NONE, app().lockType)
    }

    @Test
    fun `default engineType is SYSTEM_WEBVIEW`() {
        assertEquals(EngineType.SYSTEM_WEBVIEW, app().engineType)
    }

    @Test
    fun `uaMode follows the global default unless set`() {
        assertNull(app().uaMode)
        assertEquals(UserAgentMode.SAFARI_MOBILE, app().effectiveUaMode(UserAgentMode.SAFARI_MOBILE))
        assertEquals(
            UserAgentMode.CHROME_DESKTOP,
            app().copy(uaMode = UserAgentMode.CHROME_DESKTOP).effectiveUaMode(UserAgentMode.SAFARI_MOBILE),
        )
    }

    @Test
    fun `default adBlockEnabled is true`() {
        assertEquals(true, app().adBlockEnabled)
    }

    @Test
    fun `default translateTarget is ENGLISH`() {
        assertEquals(TranslateLanguage.ENGLISH, app().translateTarget)
    }

    @Test
    fun `isolationId is a valid UUID format`() {
        val uuid = app().isolationId
        val uuidRegex = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        assert(uuidRegex.matches(uuid)) { "isolationId '$uuid' is not a valid UUID" }
    }

    // ── enum coverage ─────────────────────────────────────────────────────────

    @Test
    fun `LockType has exactly three values`() {
        assertEquals(3, LockType.entries.size)
    }

    @Test
    fun `UserAgentMode DEFAULT has null uaString`() {
        assertNull(UserAgentMode.DEFAULT.uaString(159))
    }

    @Test
    fun `all non-DEFAULT UserAgentModes have non-null uaString`() {
        UserAgentMode.entries.filter { it != UserAgentMode.DEFAULT }.forEach {
            assert(it.uaString(159) != null) { "${it.name} should have a uaString" }
        }
    }

    @Test
    fun `Chrome modes name the given version in the reduced form`() {
        assertEquals(
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/160.0.0.0 Mobile Safari/537.36",
            UserAgentMode.CHROME_MOBILE.uaString(160),
        )
        assertEquals(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/160.0.0.0 Safari/537.36",
            UserAgentMode.CHROME_DESKTOP.uaString(160),
        )
    }

    @Test
    fun `every mode is complete without a version`() {
        UserAgentMode.entries.mapNotNull { it.uaString(null) }.forEach { assertFalse(it, "{" in it) }
        assertTrue(Regex("""Chrome/\d+\.0\.0\.0""").containsMatchIn(UserAgentMode.CHROME_MOBILE.uaString(null)!!))
    }

    @Test
    fun `TranslateLanguage ENGLISH has code en`() {
        assertEquals("en", TranslateLanguage.ENGLISH.code)
    }

    @Test
    fun `all TranslateLanguage entries have non-blank code and displayName`() {
        TranslateLanguage.entries.forEach { lang ->
            assert(lang.code.isNotBlank()) { "${lang.name} code is blank" }
            assert(lang.displayName.isNotBlank()) { "${lang.name} displayName is blank" }
        }
    }
}
