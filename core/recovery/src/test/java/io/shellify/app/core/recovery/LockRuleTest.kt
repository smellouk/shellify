package io.shellify.app.core.recovery

import org.junit.Assert.assertEquals
import org.junit.Test

class LockRuleTest {

    @Test
    fun `the app password is asked for when there is one`() =
        assertEquals(Unlock.APP_PASSWORD, rule(hasPassword = true, hasLockedApps = true))

    @Test
    fun `without a lock nothing is asked`() = assertEquals(Unlock.NOTHING, rule())

    @Test
    fun `apps behind the lock of the device need that lock`() {
        assertEquals(Unlock.DEVICE_LOCK, rule(hasLockedApps = true))
        assertEquals(Unlock.NOTHING, rule(hasLockedApps = true, isDeviceSecure = false))
    }

    @Test
    fun `an unreadable password never opens the way`() {
        assertEquals(Unlock.DEVICE_LOCK, rule(isPasswordReadable = false))
        assertEquals(Unlock.IMPOSSIBLE, rule(isPasswordReadable = false, isDeviceSecure = false))
    }

    private fun rule(
        isPasswordReadable: Boolean = true,
        hasPassword: Boolean = false,
        hasLockedApps: Boolean = false,
        isDeviceSecure: Boolean = true,
    ) = LockRule.of(isPasswordReadable, hasPassword, hasLockedApps, isDeviceSecure)
}
