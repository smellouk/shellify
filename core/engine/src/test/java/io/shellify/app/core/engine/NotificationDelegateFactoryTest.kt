package io.shellify.app.core.engine

import android.app.Application
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotificationDelegateFactoryTest {

    private var isGranted = true
    private val callback = object : BrowserEngineCallback by mockk(relaxed = true) {
        override fun onNotificationPermissionRequested(onResult: (Boolean) -> Unit) = onResult(isGranted)
    }
    private val delegate: PermissionDelegate = slot<PermissionDelegate>().let { attached ->
        val session = mockk<GeckoSession>(relaxed = true)
        every { session.permissionDelegate = capture(attached) } returns Unit
        NotificationDelegateFactory.attach(session, callback)
        attached.captured
    }

    @Test
    fun `DRM is never allowed, because it goes around Tor and proxies`() {
        assertEquals(ContentPermission.VALUE_PROMPT, answerTo(PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS))
    }

    @Test
    fun `notifications follow the answer of the app`() {
        assertEquals(ContentPermission.VALUE_ALLOW, answerTo(PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION))
        isGranted = false
        assertEquals(ContentPermission.VALUE_PROMPT, answerTo(PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION))
    }

    private fun answerTo(permission: Int): Int? {
        val request = mockk<ContentPermission>()
        ContentPermission::class.java.getField("permission").apply { isAccessible = true }.set(request, permission)
        return delegate.onContentPermissionRequest(mockk(), request)?.poll(0)
    }
}
