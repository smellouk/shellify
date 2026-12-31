package io.shellify.app.core.video

import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.WebView

/**
 * Follows the full screen video of a System WebView, which itself only says that something fills the screen.
 * So the page is asked again and again, but only while that is so and the page can be seen. Main thread only.
 */
internal class WebViewVideoWatcher(private val onChanged: (FullScreenVideo?) -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private var page: WebView? = null
    private var reported: FullScreenVideo? = null
    private val ask = Runnable(::askPage)

    fun start(page: WebView) {
        this.page = page
        handler.removeCallbacks(ask)
        askPage()
    }

    fun stop() {
        page = null
        handler.removeCallbacks(ask)
        report(null)
    }

    private fun askPage() {
        val asked = page ?: return
        if (asked.windowVisibility == View.VISIBLE) {
            asked.evaluateJavascript(STATE_SCRIPT) { answer ->
                // It arrives later, and full screen can be over by then.
                if (page === asked) report(parse(answer))
            }
        }
        handler.postDelayed(ask, INTERVAL_MS)
    }

    private fun report(video: FullScreenVideo?) {
        if (video == reported) return
        reported = video
        onChanged(video)
    }

    companion object {
        const val INTERVAL_MS = 1_000L

        // The page of another site inside a frame cannot be read. It is nearly always a player.
        private const val UNREADABLE_FRAME = "[16,9,1]"

        /** Answers with width, height and 1 while it plays, or null when what fills the screen is no video. */
        internal val STATE_SCRIPT = """
            (function() {
              try {
                var root = document, element = root.fullscreenElement || root.webkitFullscreenElement, inner;
                while (element) {
                  if (element.tagName === 'IFRAME') {
                    inner = element.contentDocument;
                    if (!inner) return $UNREADABLE_FRAME;
                    root = inner;
                    element = inner.fullscreenElement || inner.documentElement;
                  } else if (element.shadowRoot && element.shadowRoot.fullscreenElement) {
                    element = element.shadowRoot.fullscreenElement;
                  } else {
                    break;
                  }
                }
                if (!element) return null;
                var videos = element.tagName === 'VIDEO' ? [element] : Array.prototype.slice.call(element.querySelectorAll('video'));
                videos = videos.filter(function(v) { return v.videoWidth > 0 && v.videoHeight > 0; });
                var isPlaying = function(v) { return !v.paused && !v.ended; };
                var video = videos.filter(isPlaying)[0] || videos[0];
                return video ? [video.videoWidth, video.videoHeight, isPlaying(video) ? 1 : 0] : null;
              } catch (e) { return null; }
            })()
        """.trimIndent()

        /** Pauses what the page itself plays. The frames of other sites are out of reach. */
        const val PAUSE_SCRIPT = "document.querySelectorAll('video,audio').forEach(function(m) { m.pause(); });"

        /** The page can have replaced what the script uses, so the answer can be anything. */
        internal fun parse(answer: String?): FullScreenVideo? {
            val (width, height, playing) = answer.orEmpty().removeSurrounding("[", "]").split(',')
                .mapNotNull { it.trim().toIntOrNull() }
                .takeIf { it.size == ANSWER_SIZE } ?: return null
            return FullScreenVideo(width, height, isPlaying = playing == 1).takeIf { width > 0 && height > 0 }
        }

        private const val ANSWER_SIZE = 3
    }
}
