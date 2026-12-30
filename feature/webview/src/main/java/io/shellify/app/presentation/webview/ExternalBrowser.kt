package io.shellify.app.presentation.webview

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

/** Finds the browser that opens a page outside Shellify. */
internal class ExternalBrowser(private val context: Context) {

    /**
     * An intent that opens [url] in the default browser, or lets the user choose when none is set.
     * Null when the device has no browser.
     *
     * It always names the browser. An open question to Android could be answered by the site's own app,
     * or by Shellify itself, which handles some web links too.
     */
    fun intentFor(url: String): Intent? {
        val browsers = installedBrowsers()
        val default = defaultPackage()?.takeIf { it in browsers }
        val targets = (default?.let(::listOf) ?: browsers).map { viewIntent(url).setPackage(it) }
        if (targets.size < 2) return targets.firstOrNull()
        return Intent.createChooser(targets.first(), null)
            .putExtra(Intent.EXTRA_INITIAL_INTENTS, targets.drop(1).toTypedArray())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun installedBrowsers(): List<String> =
        context.packageManager.queryIntentActivities(ANY_WEB_PAGE, PackageManager.MATCH_ALL)
            .map { it.activityInfo.packageName }
            .distinct()
            .filter { it != context.packageName }

    // Android answers with its own chooser when no default is set, which is not among the browsers.
    private fun defaultPackage(): String? =
        context.packageManager.resolveActivity(ANY_WEB_PAGE, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName

    private fun viewIntent(url: String) = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private companion object {
        // Without a host only real browsers match, not apps that open the links of one site.
        val ANY_WEB_PAGE: Intent = Intent(Intent.ACTION_VIEW, Uri.fromParts("https", "", null))
            .addCategory(Intent.CATEGORY_BROWSABLE)
    }
}
