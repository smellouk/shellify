package io.shellify.app.core.display

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import io.shellify.app.core.engine.FontScaledWebView
import io.shellify.app.domain.model.DEFAULT_TEXT_SIZE_PERCENT
import io.shellify.app.domain.model.PageTheme
import io.shellify.app.domain.model.WebApp

/** Text size and theme of the pages that one app shows in System WebView. An open page follows without a reload. */
internal class WebViewDisplay {
    private var textSizePercent = DEFAULT_TEXT_SIZE_PERCENT
    private var pageTheme = PageTheme.AUTO

    /** WebView tells a page to be dark or light by the theme of its context. To be used for every view given to this class. */
    fun wrap(context: Context): Context = PageThemeContext(context) { pageTheme }

    fun apply(app: WebApp, views: List<FontScaledWebView>) {
        textSizePercent = app.textSizePercent
        views.forEach { it.textSizePercent = textSizePercent }
        if (app.pageTheme == pageTheme) return
        pageTheme = app.pageTheme
        views.forEach(::applyTheme)
    }

    fun install(view: FontScaledWebView) {
        view.textSizePercent = textSizePercent
        if (pageTheme != PageTheme.AUTO) applyTheme(view)
    }

    private fun applyTheme(view: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) return
        val isDark = pageTheme == PageTheme.DARK
        // WebView looks at the theme again only when this value changes, and between AUTO and LIGHT it does not.
        WebSettingsCompat.setAlgorithmicDarkeningAllowed(view.settings, !isDark)
        WebSettingsCompat.setAlgorithmicDarkeningAllowed(view.settings, isDark)
    }
}

private class PageThemeContext(base: Context, private val pageTheme: () -> PageTheme) : ContextWrapper(base) {
    private val light by lazy { themeOf(android.R.style.Theme_DeviceDefault_Light) }
    private val dark by lazy { themeOf(android.R.style.Theme_DeviceDefault) }

    override fun getTheme(): Resources.Theme = when (pageTheme()) {
        PageTheme.AUTO -> super.getTheme()
        PageTheme.LIGHT -> light
        PageTheme.DARK -> dark
    }

    private fun themeOf(style: Int): Resources.Theme = resources.newTheme().apply { applyStyle(style, true) }
}
