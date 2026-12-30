package io.shellify.app.presentation.shortcut

import io.shellify.app.core.security.PasswordManager
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.domain.usecase.GetWebAppsUseCase
import io.shellify.app.domain.usecase.UpdateWebAppUseCase

/** Dependencies of [CreateShortcutActivity], implemented by the application class. */
interface CreateShortcutServiceProvider {
    val getWebApps: GetWebAppsUseCase
    val updateWebApp: UpdateWebAppUseCase
    val themeManager: ThemeManager
    val passwordManager: PasswordManager
}
