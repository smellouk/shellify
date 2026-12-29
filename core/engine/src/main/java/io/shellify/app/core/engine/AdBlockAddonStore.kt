package io.shellify.app.core.engine

import android.util.Log
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtension.InstallException
import org.mozilla.geckoview.WebExtension.InstallException.ErrorCodes
import org.mozilla.geckoview.WebExtension.PermissionPromptResponse
import org.mozilla.geckoview.WebExtensionController

internal data class InstalledAddon(val version: String, val isEnabled: Boolean)

/** Why an add-on could not be installed or updated. */
internal class AdBlockAddonException(val reason: AdBlockFailure, cause: Throwable? = null) :
    Exception("Ad blocker add-on: $reason", cause)

/** The add-ons inside Gecko. An interface so that the rules in [AdBlockAddonManager] can be tested without Gecko. */
internal interface AdBlockAddonStore {
    /** Asked before a download starts, and again before an add-on or an update of it is accepted. */
    var isAccepted: () -> Boolean

    suspend fun list(): Map<AdBlockAddon, InstalledAddon>
    suspend fun install(addon: AdBlockAddon): InstalledAddon
    fun cancelInstall()

    /** Null if no newer version was found. Gecko does not tell whether the check itself failed. */
    suspend fun update(addon: AdBlockAddon): InstalledAddon?
    suspend fun setEnabled(addon: AdBlockAddon, isEnabled: Boolean): InstalledAddon
    suspend fun remove(addon: AdBlockAddon)
}

internal class GeckoAdBlockAddonStore(private val runtime: () -> GeckoRuntime) : AdBlockAddonStore {

    override var isAccepted: () -> Boolean = { true }

    private var installing: GeckoResult<WebExtension>? = null
    private var isPrepared = false
    private var expected: AdBlockAddon? = null

    // Gecko reports a refusal like a cancelled installation, so the reason is kept here.
    private var refusal: AdBlockFailure? = null

    override suspend fun list(): Map<AdBlockAddon, InstalledAddon> =
        extensions().mapNotNull { found -> AdBlockAddon.ofId(found.id)?.let { it to found.toInstalled() } }.toMap()

    override suspend fun install(addon: AdBlockAddon): InstalledAddon = try {
        prepare()
        // Cancelled before there was anything to cancel.
        if (!isAccepted()) throw AdBlockAddonException(AdBlockFailure.REJECTED)
        expected = addon
        awaitGecko { controller().install(addon.downloadUrl).also { installing = it } }.orMissing().toInstalled()
    } catch (e: InstallException) {
        throw e.toAddonException()
    } finally {
        installing = null
    }

    override fun cancelInstall() {
        installing?.cancel()
    }

    override suspend fun update(addon: AdBlockAddon): InstalledAddon? = try {
        prepare()
        expected = addon
        val installed = find(addon).orMissing()
        val updated = awaitGecko { controller().update(installed) }?.toInstalled()
        refusal?.let { throw AdBlockAddonException(it) }
        updated
    } catch (e: InstallException) {
        throw e.toAddonException()
    }

    override suspend fun setEnabled(addon: AdBlockAddon, isEnabled: Boolean): InstalledAddon {
        val extension = find(addon).orMissing()
        awaitGecko {
            // As the app, not as the user: Gecko keeps the two apart, and only the app may undo its own choice.
            val source = WebExtensionController.EnableSource.APP
            if (isEnabled) controller().enable(extension, source) else controller().disable(extension, source)
        }
        return find(addon).orMissing().toInstalled()
    }

    override suspend fun remove(addon: AdBlockAddon) {
        find(addon)?.let { extension -> awaitGecko { controller().uninstall(extension) } }
    }

    private suspend fun extensions(): List<WebExtension> = awaitGecko { controller().list() }.orEmpty()

    private suspend fun find(addon: AdBlockAddon): WebExtension? = extensions().firstOrNull { it.id == addon.id }

    // Gecko refuses an add-on when nobody answers its questions.
    private fun controller(): WebExtensionController =
        runtime().webExtensionController.also { if (it.promptDelegate == null) it.promptDelegate = prompts }

    private suspend fun prepare() {
        refusal = null
        if (isPrepared) return
        runtime()
        // Gecko would also ask Mozilla for the description and rating of the add-on, which nobody sees here.
        GeckoRuntimePrefStore.set(ADDON_DETAILS_PREF, false)
        isPrepared = true
    }

    private val prompts = object : WebExtensionController.PromptDelegate {
        override fun onInstallPromptRequest(
            extension: WebExtension,
            permissions: Array<String>,
            origins: Array<String>,
        ): GeckoResult<PermissionPromptResponse> {
            // Never in private mode: the add-on has one storage for all apps, which an incognito app must not reach.
            return GeckoResult.fromValue(PermissionPromptResponse(isAcceptable(extension, permissions, origins), false))
        }

        override fun onUpdatePrompt(
            currentlyInstalled: WebExtension,
            updatedExtension: WebExtension,
            newPermissions: Array<String>,
            newOrigins: Array<String>,
        ): GeckoResult<AllowOrDeny> = answer(isAcceptable(updatedExtension, newPermissions, newOrigins))

        override fun onOptionalPrompt(
            extension: WebExtension,
            permissions: Array<String>,
            origins: Array<String>,
        ): GeckoResult<AllowOrDeny> = answer(false)
    }

    private fun answer(isAllowed: Boolean): GeckoResult<AllowOrDeny> =
        GeckoResult.fromValue(if (isAllowed) AllowOrDeny.ALLOW else AllowOrDeny.DENY)

    private fun isAcceptable(extension: WebExtension, permissions: Array<String>, origins: Array<String>): Boolean {
        if (!isAccepted()) return false
        refusal = refusalOf(expected, extension.id, extension.metaData.signedState, permissions.toList() + origins)
        return refusal == null
    }

    private fun WebExtension.toInstalled() = InstalledAddon(metaData.version, metaData.enabled)

    private fun WebExtension?.orMissing(): WebExtension = this ?: throw AdBlockAddonException(AdBlockFailure.UNKNOWN)

    private fun InstallException.toAddonException() = AdBlockAddonException(refusal ?: failureFor(code), this)

    internal companion object {
        private const val TAG = "AdBlockAddonStore"
        private const val ADDON_DETAILS_PREF = "extensions.getAddons.cache.enabled"

        /** Why the add-on [id] is not accepted in place of [expected], or null if it is. */
        fun refusalOf(expected: AdBlockAddon?, id: String, signedState: Int, requested: List<String>): AdBlockFailure? {
            val addon = expected?.takeIf { it.id == id }
            val isTrusted = addon != null && signedState >= WebExtension.SignedStateFlags.SIGNED
            val unknown = addon?.unknownIn(requested).orEmpty()
            return when {
                !isTrusted -> AdBlockFailure.REJECTED
                unknown.isNotEmpty() -> AdBlockFailure.NEW_PERMISSIONS
                else -> null
            }?.also { Log.w(TAG, "Refused $id with the signed state $signedState: $it $unknown") }
        }

        fun failureFor(code: Int): AdBlockFailure = when (code) {
            ErrorCodes.ERROR_NETWORK_FAILURE -> AdBlockFailure.NETWORK
            ErrorCodes.ERROR_CORRUPT_FILE,
            ErrorCodes.ERROR_INCORRECT_HASH,
            ErrorCodes.ERROR_INCORRECT_ID,
            ErrorCodes.ERROR_SIGNEDSTATE_REQUIRED,
            ErrorCodes.ERROR_USER_CANCELED,
            -> AdBlockFailure.REJECTED
            ErrorCodes.ERROR_BLOCKLISTED,
            ErrorCodes.ERROR_SOFT_BLOCKED,
            ErrorCodes.ERROR_INCOMPATIBLE,
            -> AdBlockFailure.INCOMPATIBLE
            else -> AdBlockFailure.UNKNOWN
        }
    }
}
