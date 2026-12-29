package io.shellify.app.presentation.webview

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import io.mockk.mockk
import io.mockk.verify
import io.shellify.app.core.clientcert.ClientCertificateManager
import io.shellify.app.core.clientcert.ClientCertificateSession
import io.shellify.app.domain.model.WebApp
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ClientCertificateLauncherTest {

    private val manager = mockk<ClientCertificateManager>(relaxed = true)
    private val session = ClientCertificateSession.of(WebApp(id = 1L, name = "A", url = "https://cloud.home"))
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()
    private val launcher = ClientCertificateLauncher(activity, manager, session)
    private val isUnlocked = MutableStateFlow(false)

    @Test
    fun `the chooser waits for the unlock and goes away with the lock`() {
        launcher.showWhile(isUnlocked)
        idle()
        verify(exactly = 0) { manager.attach(any(), any()) }

        isUnlocked.value = true
        idle()
        verify(exactly = 1) { manager.attach(session, activity) }

        isUnlocked.value = false
        idle()
        verify { manager.detach(session, activity) }
    }

    @Test
    fun `no chooser opens while the app is not in front`() {
        isUnlocked.value = true
        launcher.showWhile(isUnlocked)
        idle()

        controller.pause()
        idle()
        verify(exactly = 1) { manager.detach(session, activity) }

        controller.resume()
        idle()
        verify(exactly = 2) { manager.attach(session, activity) }
    }

    @Test
    fun `a refused page is matched by its host and port`() {
        launcher.onConnectionRefused("https://cloud.home/login")
        launcher.onConnectionRefused("https://cloud.home:8443/")
        launcher.onConnectionRefused("about:blank")

        verify(exactly = 1) { manager.onConnectionFailed(session, "cloud.home", 443) }
        verify(exactly = 1) { manager.onConnectionFailed(session, "cloud.home", 8443) }
        verify(exactly = 2) { manager.onConnectionFailed(any(), any(), any()) }
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idle()
}
