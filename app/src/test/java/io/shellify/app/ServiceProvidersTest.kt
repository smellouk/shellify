package io.shellify.app

import io.shellify.app.core.backup.BackupServiceProvider
import io.shellify.app.core.recovery.RecoveryServiceProvider
import io.shellify.app.presentation.linkdispatcher.LinkDispatcherServiceProvider
import io.shellify.app.presentation.shortcut.CreateShortcutServiceProvider
import io.shellify.app.presentation.webview.WebViewServiceProvider
import org.junit.Assert.assertTrue
import org.junit.Test

/** The modules cast the application to these, so a missing one only shows up as a crash at run time. */
class ServiceProvidersTest {

    private fun assertProvided(provider: Class<*>) =
        assertTrue(provider.simpleName, provider.isAssignableFrom(ShellifyApplication::class.java))

    @Test
    fun `the scheduled backup finds its services`() = assertProvided(BackupServiceProvider::class.java)

    @Test
    fun `the screens in other modules find their services`() = listOf(
        WebViewServiceProvider::class.java,
        LinkDispatcherServiceProvider::class.java,
        CreateShortcutServiceProvider::class.java,
        RecoveryServiceProvider::class.java,
    ).forEach(::assertProvided)
}
