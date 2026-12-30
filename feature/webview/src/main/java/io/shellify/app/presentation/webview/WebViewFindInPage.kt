package io.shellify.app.presentation.webview

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.shellify.app.core.engine.BrowserEngine
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.core.theme.ThemeMode
import io.shellify.app.presentation.theme.ShellifyTheme
import kotlinx.coroutines.launch

/** View side of find in page: shows [FindInPageBar] above the page and passes its searches to [engine]. */
internal class WebViewFindInPage(
    private val activity: FragmentActivity,
    private val viewModel: WebViewViewModel,
    private val themeManager: ThemeManager,
    private val engine: BrowserEngine,
) {

    private val controller = viewModel.findInPage

    fun attach(container: FrameLayout) {
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                controller.events.collect(::handle)
            }
        }
        val bar = buildBar()
        // The page moves below the bar. Under it, a match at the very top could never be scrolled into view.
        bar.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            val height = bottom - top
            // Posted, because a layout that is asked for during a layout is lost.
            bar.post { movePageDown(height) }
        }
        container.addView(
            bar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP,
            ),
        )
    }

    private fun buildBar() = ComposeView(activity).apply {
        setContent {
            val themeMode by themeManager.themeMode.collectAsState(ThemeMode.SYSTEM)
            val dynamicColor by themeManager.dynamicColor.collectAsState(true)
            val state by viewModel.uiState.collectAsState()
            val findInPage = state.findInPage ?: return@setContent
            if (state.authState != AuthState.Authenticated) return@setContent
            ShellifyTheme(
                themeMode = themeMode,
                dynamicColor = dynamicColor,
                accentColor = state.app?.themeColor?.let { runCatching { Color.parseColor(it) }.getOrNull() },
                controlStatusBar = false,
            ) {
                FindInPageBar(
                    state = findInPage,
                    onQueryChanged = controller::onQueryChanged,
                    onNext = controller::onNext,
                    onClose = controller::close,
                )
            }
        }
    }

    private fun movePageDown(barHeight: Int) {
        val page: View = engine.getView() ?: return
        val params = page.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        if (params.topMargin != barHeight) page.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = barHeight }
    }

    private fun handle(event: WebViewFindEvent) {
        when (event) {
            is WebViewFindEvent.Search -> engine.findInPage(event.query) { controller.onResult(event.query, it) }
            is WebViewFindEvent.Next -> engine.findNext(event.isForward)
            WebViewFindEvent.Clear -> engine.clearFind()
        }
    }
}
