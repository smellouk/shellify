package io.shellify.app.core.recovery

/** What the user has to show before the recovery screen names, saves or changes what the app lock protects. */
enum class Unlock { NOTHING, APP_PASSWORD, DEVICE_LOCK, IMPOSSIBLE }

internal object LockRule {

    /**
     * @param isPasswordReadable false when nobody can tell whether there is an app password
     * @param hasLockedApps true when an app is protected by the lock of the device
     */
    fun of(isPasswordReadable: Boolean, hasPassword: Boolean, hasLockedApps: Boolean, isDeviceSecure: Boolean): Unlock = when {
        !isPasswordReadable -> if (isDeviceSecure) Unlock.DEVICE_LOCK else Unlock.IMPOSSIBLE
        hasPassword -> Unlock.APP_PASSWORD
        hasLockedApps && isDeviceSecure -> Unlock.DEVICE_LOCK
        else -> Unlock.NOTHING
    }
}
