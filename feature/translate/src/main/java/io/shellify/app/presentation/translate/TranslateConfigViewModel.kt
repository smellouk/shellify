package io.shellify.app.presentation.translate

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.shellify.app.domain.model.TranslateLanguage
import io.shellify.app.domain.model.WebApp
import io.shellify.app.domain.usecase.GetWebAppByIdUseCase
import io.shellify.app.domain.usecase.UpdateWebAppUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TranslateConfigUiState(
    val app: WebApp? = null,
    val isLoading: Boolean = true,
)

class TranslateConfigViewModel(
    private val appId: Long,
    private val getWebAppById: GetWebAppByIdUseCase,
    private val updateWebApp: UpdateWebAppUseCase,
) : ViewModel() {

    private val _state = MutableStateFlow(TranslateConfigUiState())
    val uiState: StateFlow<TranslateConfigUiState> = _state

    init {
        viewModelScope.launch {
            _state.update { it.copy(app = getWebAppById(appId), isLoading = false) }
        }
    }

    private fun update(transform: (WebApp) -> WebApp) {
        val app = _state.value.app ?: return
        _state.update { it.copy(app = transform(app)) }
        viewModelScope.launch { updateWebApp(appId, transform) }
    }

    fun setLanguage(lang: TranslateLanguage) = update { it.copy(translateTarget = lang) }
    fun setAutoTranslate(v: Boolean) = update { it.copy(autoTranslateOnLoad = v) }
}
