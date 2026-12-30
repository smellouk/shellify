package io.shellify.app.presentation.shortcut

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.shellify.app.core.shortcut.PwaShortcutManager
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.usecase.GetWebAppsUseCase
import io.shellify.app.domain.usecase.UpdateWebAppUseCase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CreateShortcutViewModel(
    private val getWebApps: GetWebAppsUseCase,
    private val updateWebApp: UpdateWebAppUseCase,
    private val buildResult: (WebApp) -> Intent?,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CreateShortcutUiState())
    val uiState: StateFlow<CreateShortcutUiState> = _uiState.asStateFlow()

    // Replayed so that a rotation while the icon is being drawn does not lose the result.
    private val _commands = MutableSharedFlow<CreateShortcutCommand>(replay = 1)
    val commands: SharedFlow<CreateShortcutCommand> = _commands.asSharedFlow()

    init {
        viewModelScope.launch {
            getWebApps().collect { apps ->
                _uiState.update { it.copy(apps = apps.sortedBy { app -> app.name.lowercase() }, isLoading = false) }
            }
        }
    }

    fun onAppPicked(app: WebApp) {
        if (_uiState.value.isCreating) return
        _uiState.update { it.copy(isCreating = true, hasFailed = false) }
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { buildResult(app) }
            if (result == null) {
                _uiState.update { it.copy(isCreating = false, hasFailed = true) }
                return@launch
            }
            updateWebApp(app.id) { it.copy(hasLauncherShortcut = true) }
            _commands.emit(CreateShortcutCommand.Finish(result))
        }
    }

    class Factory(
        private val context: Context,
        private val provider: CreateShortcutServiceProvider,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = CreateShortcutViewModel(
            getWebApps = provider.getWebApps,
            updateWebApp = provider.updateWebApp,
            buildResult = { PwaShortcutManager.createShortcutResultIntent(context, it) },
        ) as T
    }
}
