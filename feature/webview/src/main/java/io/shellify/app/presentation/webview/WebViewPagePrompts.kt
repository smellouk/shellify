package io.shellify.app.presentation.webview

import android.graphics.Color
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.platform.ComposeView
import io.shellify.app.core.engine.PagePrompt
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.core.theme.ThemeMode
import io.shellify.app.presentation.theme.ShellifyTheme
import kotlinx.coroutines.flow.MutableStateFlow

/** Shows what the page asks the user, above the page. It waits while the app is locked or floats in a small window. */
internal class WebViewPagePrompts(
    private val activity: ComponentActivity,
    private val viewModel: WebViewViewModel,
    private val themeManager: ThemeManager,
) {

    private val queue = PagePromptQueue()
    private val isFloating = MutableStateFlow(false)

    fun ask(prompt: PagePrompt<*>) = queue.add(prompt)

    fun withdraw(prompt: PagePrompt<*>) = queue.remove(prompt)

    fun onFloatingChanged(isFloating: Boolean) {
        this.isFloating.value = isFloating
    }

    fun attach(container: FrameLayout) {
        val view = ComposeView(activity).apply {
            setContent {
                val themeMode by themeManager.themeMode.collectAsState(ThemeMode.SYSTEM)
                val dynamicColor by themeManager.dynamicColor.collectAsState(true)
                val state by viewModel.uiState.collectAsState()
                val isFloating by isFloating.collectAsState()
                val prompt = queue.current.collectAsState().value ?: return@setContent
                if (state.authState != AuthState.Authenticated || isFloating) return@setContent
                ShellifyTheme(
                    themeMode = themeMode,
                    dynamicColor = dynamicColor,
                    accentColor = state.app?.themeColor?.let { runCatching { Color.parseColor(it) }.getOrNull() },
                    controlStatusBar = false,
                ) {
                    key(prompt) { PagePromptDialog(prompt, onDone = { queue.remove(prompt) }) }
                }
            }
        }
        // The dialogs are windows of their own. Without a size the view cannot take touches from the page.
        container.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
    }
}
