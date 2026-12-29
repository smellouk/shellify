package io.shellify.app.core.navigation

import android.content.Context
import android.content.Intent

interface WebViewIntentFactory {
    /** Opens [url] in the saved app [appId], with that app's own settings and lock. */
    fun openLinkIntent(context: Context, appId: Long, url: String): Intent
}
