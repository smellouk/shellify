package io.shellify.app.presentation.webview

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificationPermissionRequestTest {

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java)
    private var grants = 0
    private val request = NotificationPermissionRequest(activity.get()) { grants++ }
    private val asked get() = shadowOf(activity.get()).lastRequestedPermission

    @Test
    fun `asks once and reports a yes`() {
        activity.setup()
        request.askOnce()
        val first = asked
        assertEquals(listOf(PERMISSION), first.requestedPermissions.toList())

        request.askOnce()
        assertEquals("The dialog is open already", first, asked)

        answer(PackageManager.PERMISSION_GRANTED)
        assertEquals(1, grants)
    }

    @Test
    fun `a no is not reported`() {
        activity.setup()
        request.askOnce()
        answer(PackageManager.PERMISSION_DENIED)
        assertEquals(0, grants)
    }

    @Test
    fun `does not ask when notifications are allowed`() {
        shadowOf(RuntimeEnvironment.getApplication() as Application).grantPermissions(PERMISSION)
        activity.setup()
        request.askOnce()
        assertNull(asked)
    }

    @Test
    fun `does not ask again after a refusal`() {
        shadowOf(RuntimeEnvironment.getApplication().packageManager).setShouldShowRequestPermissionRationale(PERMISSION, true)
        activity.setup()
        request.askOnce()
        assertNull(asked)
    }

    @Test
    @Config(sdk = [32])
    fun `does not ask before Android 13`() {
        activity.setup()
        request.askOnce()
        assertNull(asked)
    }

    @Suppress("DEPRECATION") // The way Android delivers the answer.
    private fun answer(result: Int) =
        activity.get().onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(result))

    private companion object {
        const val PERMISSION = Manifest.permission.POST_NOTIFICATIONS
    }
}
