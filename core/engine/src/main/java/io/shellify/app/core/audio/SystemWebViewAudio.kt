package io.shellify.app.core.audio

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONException
import org.json.JSONObject

/**
 * Follows and controls the sound of pages in System WebView through [AudioPageScript]. Main thread only.
 *
 * WebViews without the two features it needs (before version 88 or so) report no sound at all.
 */
@SuppressLint("RequiresFeature") // install() checks both, and without it there is nothing to remove or to answer.
internal class SystemWebViewAudio(onChanged: (PageAudio) -> Unit) {
    // WebView hands out the same proxy for as long as a frame shows the same page.
    private data class Frame(val webView: WebView, val proxy: JavaScriptReplyProxy)

    private val sources = PageAudioSources<Frame>(onChanged)
    private val scripts = HashMap<WebView, ScriptHandler>()

    /** For pages loaded from now on. Call after the WebView's profile is set. */
    fun install(webView: WebView) {
        val isSupported = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
        if (!isSupported || webView in scripts) return
        WebViewCompat.addWebMessageListener(webView, AudioPageScript.CHANNEL, ALL_SITES) { view, message, _, _, proxy ->
            message.data?.let { onMessage(view, proxy, it) }
        }
        scripts[webView] = WebViewCompat.addDocumentStartJavaScript(webView, AudioPageScript.documentStart, ALL_SITES)
    }

    fun uninstall() {
        scripts.forEach { (webView, script) ->
            script.remove()
            WebViewCompat.removeWebMessageListener(webView, AudioPageScript.CHANNEL)
        }
        scripts.clear()
        sources.removeIf { true }
    }

    /** The page of [webView] was replaced. */
    fun onPageStarted(webView: WebView) = sources.removeIf { it.webView === webView }

    /** [webView] is about to be destroyed. */
    fun forget(webView: WebView) {
        scripts.remove(webView)
        sources.removeIf { it.webView === webView }
    }

    fun control(command: AudioCommand) = sources.targetsOf(command).forEach { it.proxy.postMessage(command.action) }

    internal fun onMessage(webView: WebView, proxy: JavaScriptReplyProxy, message: String) {
        parsePageAudio(message)?.let { sources.update(Frame(webView, proxy), it) }
    }

    private companion object {
        val ALL_SITES = setOf("*")
    }
}

private const val MAX_MESSAGE = 4096
private const val MAX_TEXT = 200

// Any page can write such a message itself, so nothing about it is certain.
internal fun parsePageAudio(message: String): PageAudio? {
    if (message.length > MAX_MESSAGE) return null
    val json = try {
        JSONObject(message)
    } catch (_: JSONException) {
        return null
    }
    val status = when (json.optString("status")) {
        "playing" -> AudioStatus.PLAYING
        "paused" -> AudioStatus.PAUSED
        "none" -> return PageAudio.NONE
        else -> return null
    }
    return PageAudio(
        status = status,
        title = json.optString("title").toLabel(),
        artist = json.optString("artist").toLabel(),
        canSkipToNext = json.optBoolean("next"),
        canSkipToPrevious = json.optBoolean("previous"),
    )
}

/** One line of limited length, or null if there is nothing to show. */
internal fun String?.toLabel(): String? = this?.replace(Regex("\\s+"), " ")?.trim()?.take(MAX_TEXT)?.ifEmpty { null }
