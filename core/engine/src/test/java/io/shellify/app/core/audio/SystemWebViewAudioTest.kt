package io.shellify.app.core.audio

import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SystemWebViewAudioTest {

    private val reported = mutableListOf<PageAudio>()
    private val audio = SystemWebViewAudio { reported += it }
    private val page = mockk<WebView>()
    private val popup = mockk<WebView>()
    private val pageProxy = mockk<JavaScriptReplyProxy>(relaxed = true)
    private val popupProxy = mockk<JavaScriptReplyProxy>(relaxed = true)

    @Test
    fun `reads what a page plays`() {
        val message = """{"status":"playing","title":" A\nsong ","artist":"","next":true,"previous":false}"""
        assertEquals(PageAudio(AudioStatus.PLAYING, title = "A song", canSkipToNext = true), parsePageAudio(message))
        assertEquals(PageAudio.NONE, parsePageAudio("""{"status":"none","title":"A song"}"""))
    }

    @Test
    fun `ignores or shortens what a page should not send`() {
        listOf("", "[]", "play", "{}", """{"status":"loud"}""", """{"status":"playing","title":"${"a".repeat(5000)}"}""")
            .forEach { assertNull(it.take(20), parsePageAudio(it)) }
        assertEquals(200, parsePageAudio("""{"status":"playing","title":"${"a".repeat(1000)}"}""")?.title?.length)
    }

    @Test
    fun `commands go back to the frame that plays`() {
        audio.onMessage(page, pageProxy, PLAYING)
        audio.onMessage(popup, popupProxy, PLAYING)
        audio.control(AudioCommand.NEXT)
        verify(exactly = 1) { popupProxy.postMessage("nexttrack") }
        verify(exactly = 0) { pageProxy.postMessage(any<String>()) }

        audio.control(AudioCommand.PAUSE)
        verify(exactly = 1) { popupProxy.postMessage("pause") }
        verify(exactly = 1) { pageProxy.postMessage("pause") }
    }

    @Test
    fun `sound ends with its page`() {
        audio.onMessage(page, pageProxy, PLAYING)
        audio.onPageStarted(popup)
        assertEquals(AudioStatus.PLAYING, reported.last().status)
        audio.onPageStarted(page)
        assertEquals(PageAudio.NONE, reported.last())

        audio.onMessage(popup, popupProxy, PLAYING)
        audio.forget(popup)
        assertEquals(PageAudio.NONE, reported.last())
    }

    private companion object {
        const val PLAYING = """{"status":"playing","title":"Song"}"""
    }
}
