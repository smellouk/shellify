package io.shellify.app.presentation.webview

import android.content.Context
import android.content.Intent
import io.shellify.app.core.navigation.WebViewIntentFactory

class WebViewIntentFactoryImpl : WebViewIntentFactory {
    override fun openLinkIntent(context: Context, appId: Long, url: String): Intent =
        WebViewActivity.openLinkIntent(context, appId, url)
}
