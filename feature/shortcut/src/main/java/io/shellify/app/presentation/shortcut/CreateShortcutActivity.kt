package io.shellify.app.presentation.shortcut

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.shellify.app.core.locale.LocaleHelper
import io.shellify.app.core.theme.ThemeMode
import io.shellify.app.presentation.theme.ShellifyTheme
import kotlinx.coroutines.launch

/**
 * Lets a launcher add a web app from its own widget or shortcut menu (`ACTION_CREATE_SHORTCUT`).
 *
 * Any app can start it, so it takes nothing from the caller's intent and returns only the shortcut the
 * user picked. The shortcut opens [ShortcutActivity], as one created inside Shellify does, so the lock
 * and isolation of the web app apply when it is used.
 */
class CreateShortcutActivity : ComponentActivity() {

    private val provider get() = application as CreateShortcutServiceProvider
    private val viewModel: CreateShortcutViewModel by viewModels {
        CreateShortcutViewModel.Factory(applicationContext, provider)
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        if (intent.action != Intent.ACTION_CREATE_SHORTCUT) {
            finish()
            return
        }
        // Secure until the setting is known, so the app list cannot be captured in between.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        collectCommands()
        setContent { Content() }
    }

    private fun collectCommands() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.commands.collect { command ->
                    when (command) {
                        is CreateShortcutCommand.Finish -> {
                            setResult(RESULT_OK, command.result)
                            finish()
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Content() {
        val themeMode by provider.themeManager.themeMode.collectAsState(ThemeMode.SYSTEM)
        val dynamicColor by provider.themeManager.dynamicColor.collectAsState(true)
        val accentColor by provider.themeManager.accentColor.collectAsState(null)
        val isProtected by provider.passwordManager.screenshotProtection.collectAsState(true)
        val state by viewModel.uiState.collectAsState()

        LaunchedEffect(isProtected) {
            if (!isProtected) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            else window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        ShellifyTheme(themeMode = themeMode, dynamicColor = dynamicColor, accentColor = accentColor) {
            CreateShortcutScreen(state = state, onAppPicked = viewModel::onAppPicked, onClose = ::finish)
        }
    }
}
