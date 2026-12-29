package io.shellify.app.presentation.shortcut

import android.content.Intent
import io.shellify.app.domain.model.WebApp

data class CreateShortcutUiState(
    val apps: List<WebApp> = emptyList(),
    val isLoading: Boolean = true,
    val isCreating: Boolean = false,
    val hasFailed: Boolean = false,
)

sealed interface CreateShortcutCommand {
    /** Hands [result] to the launcher and closes the picker. */
    data class Finish(val result: Intent) : CreateShortcutCommand
}
