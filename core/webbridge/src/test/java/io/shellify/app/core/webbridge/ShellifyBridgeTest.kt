package io.shellify.app.core.webbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellifyBridgeTest {

    private data class CallRecord(val title: String, val body: String, val icon: String)

    private fun recordingBridge(): Pair<ShellifyBridge, MutableList<CallRecord>> {
        val calls = mutableListOf<CallRecord>()
        val bridge = ShellifyBridge { title, body, icon -> calls.add(CallRecord(title, body, icon)) }
        return bridge to calls
    }

    @Test
    fun `onNotification_withValidInputs_invokesCallback`() {
        val (bridge, calls) = recordingBridge()

        bridge.onNotification("Hi", "Body", "https://x")

        assertEquals(1, calls.size)
        assertEquals(CallRecord("Hi", "Body", "https://x"), calls.first())
    }

    @Test
    fun `onNotification_truncatesOversizedTitle`() {
        val (bridge, calls) = recordingBridge()

        bridge.onNotification("A".repeat(300), "body", "icon")

        assertEquals(1, calls.size)
        assertEquals(256, calls.first().title.length)
    }

    @Test
    fun `onNotification_truncatesOversizedBody`() {
        val (bridge, calls) = recordingBridge()

        bridge.onNotification("ok", "B".repeat(1100), "icon")

        assertEquals(1, calls.size)
        assertEquals(1024, calls.first().body.length)
    }

    @Test
    fun `onNotification_truncatesOversizedIcon`() {
        val (bridge, calls) = recordingBridge()

        bridge.onNotification("ok", "", "I".repeat(3000))

        assertEquals(1, calls.size)
        assertEquals(2048, calls.first().icon.length)
    }

    @Test
    fun `onNotification_withNullTitle_doesNotInvoke`() {
        val (bridge, calls) = recordingBridge()

        bridge.onNotification(null, "body", "icon")

        assertTrue("callback must not be invoked for null title", calls.isEmpty())
    }

    @Test
    fun `onNotification_withBlankTitle_doesNotInvoke`() {
        val (bridge, calls) = recordingBridge()

        bridge.onNotification("   ", "body", "icon")

        assertTrue("callback must not be invoked for blank title", calls.isEmpty())
    }

    @Test
    fun `onNotification_withNullBodyAndIcon_invokesWithEmptyStrings`() {
        val (bridge, calls) = recordingBridge()

        bridge.onNotification("title", null, null)

        assertEquals(1, calls.size)
        assertEquals("", calls.first().body)
        assertEquals("", calls.first().icon)
    }

    @Test
    fun `showNotification truncates the texts but never the tag`() {
        val shown = mutableListOf<ShellifyBridge.TaggedNotification>()
        val bridge = ShellifyBridge(taggedNotificationCallback = { shown += it }) { _, _, _ -> }
        val tag = "t".repeat(5000)

        bridge.showNotification("A".repeat(300), "B".repeat(1100), "I".repeat(3000), tag, true)

        val expected = ShellifyBridge.TaggedNotification("A".repeat(256), "B".repeat(1024), "I".repeat(2048), tag, true)
        assertEquals(listOf(expected), shown)
    }

    @Test
    fun `showNotification without a title or a tag does not invoke`() {
        val shown = mutableListOf<ShellifyBridge.TaggedNotification>()
        val bridge = ShellifyBridge(taggedNotificationCallback = { shown += it }) { _, _, _ -> }

        bridge.showNotification(" ", "", "", "tag", false)
        bridge.showNotification(null, "", "", "tag", false)
        bridge.showNotification("Title", "", "", "", false)
        bridge.showNotification("Title", "", "", null, false)

        assertTrue(shown.isEmpty())
    }

    @Test
    fun `closeNotification passes the tag on and ignores an empty one`() {
        val closed = mutableListOf<String>()
        val bridge = ShellifyBridge(closeCallback = { closed += it }) { _, _, _ -> }

        bridge.closeNotification("tag")
        bridge.closeNotification("")
        bridge.closeNotification(null)

        assertEquals(listOf("tag"), closed)
    }
}
