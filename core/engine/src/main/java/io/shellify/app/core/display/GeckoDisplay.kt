package io.shellify.app.core.display

import io.shellify.app.domain.model.DEFAULT_TEXT_SIZE_PERCENT
import io.shellify.app.domain.model.PageTheme
import io.shellify.app.domain.model.WebApp
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession

/**
 * Text size and theme of the pages that one app shows in GeckoView. An open page follows without a reload.
 *
 * Gecko has one text size and one color scheme for all sessions, so they have to be applied again whenever
 * another app comes to the front.
 */
internal class GeckoDisplay {
    private var pageTheme = PageTheme.AUTO

    fun apply(app: WebApp, fontScale: Float, settings: GeckoRuntimeSettings, sessions: List<GeckoSession>) {
        applyTextSize(app.textSizePercent, fontScale, settings)
        settings.setPreferredColorScheme(
            when (app.pageTheme) {
                PageTheme.AUTO -> GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM
                PageTheme.LIGHT -> GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
                PageTheme.DARK -> GeckoRuntimeSettings.COLOR_SCHEME_DARK
            },
        )
        val wasDark = pageTheme == PageTheme.DARK
        pageTheme = app.pageTheme
        val isDark = pageTheme == PageTheme.DARK
        if (isDark != wasDark) sessions.forEach { run(it, isDark) }
    }

    /** To be called as soon as [session] shows something of a page, and once the page is complete. */
    fun onPageShown(session: GeckoSession) {
        if (pageTheme == PageTheme.DARK) run(session, isDark = true)
    }

    private fun applyTextSize(percent: Int, fontScale: Float, settings: GeckoRuntimeSettings) {
        val isDefault = percent == DEFAULT_TEXT_SIZE_PERCENT
        settings.setAutomaticFontSizeAdjustment(isDefault)
        // Gecko refuses a size of our own while it follows the phone.
        if (!isDefault) settings.setFontSizeFactor(fontScale * percent / DEFAULT_TEXT_SIZE_PERCENT)
    }

    private fun run(session: GeckoSession, isDark: Boolean) {
        if (session.isOpen) session.loadUri(DarkPageScript.uri(isDark))
    }
}
