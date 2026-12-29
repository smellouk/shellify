package io.shellify.app.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.WebExtension.InstallException.ErrorCodes
import org.mozilla.geckoview.WebExtension.SignedStateFlags
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AdBlockAddonStoreTest {

    private val addon = AdBlockAddon.UBLOCK_ORIGIN
    private val known = (addon.permissions + addon.sites).toList()

    private fun refusal(id: String = addon.id, signedState: Int = SignedStateFlags.SIGNED, requested: List<String> = known) =
        GeckoAdBlockAddonStore.refusalOf(addon, id, signedState, requested)

    @Test
    fun `the reviewed release is accepted`() {
        assertNull(refusal())
        assertNull("an update names only what is new", refusal(requested = emptyList()))
    }

    @Test
    fun `an unsigned or unknown add-on is refused`() {
        assertEquals(AdBlockFailure.REJECTED, refusal(signedState = SignedStateFlags.MISSING))
        assertEquals(AdBlockFailure.REJECTED, refusal(signedState = SignedStateFlags.PRELIMINARY))
        assertEquals(AdBlockFailure.REJECTED, refusal(id = "other@example.com"))
    }

    @Test
    fun `an add-on that wants more than the reviewed release is refused`() {
        assertEquals(AdBlockFailure.NEW_PERMISSIONS, refusal(requested = known + "nativeMessaging"))
        assertEquals(AdBlockFailure.NEW_PERMISSIONS, refusal(requested = known + "https://example.com/*"))
    }

    @Test
    fun `Gecko's reasons become reasons that the settings can explain`() {
        assertEquals(AdBlockFailure.NETWORK, GeckoAdBlockAddonStore.failureFor(ErrorCodes.ERROR_NETWORK_FAILURE))
        assertEquals(AdBlockFailure.REJECTED, GeckoAdBlockAddonStore.failureFor(ErrorCodes.ERROR_SIGNEDSTATE_REQUIRED))
        assertEquals(AdBlockFailure.REJECTED, GeckoAdBlockAddonStore.failureFor(ErrorCodes.ERROR_CORRUPT_FILE))
        assertEquals(AdBlockFailure.INCOMPATIBLE, GeckoAdBlockAddonStore.failureFor(ErrorCodes.ERROR_BLOCKLISTED))
        assertEquals(AdBlockFailure.UNKNOWN, GeckoAdBlockAddonStore.failureFor(ErrorCodes.ERROR_FILE_ACCESS))
    }
}
