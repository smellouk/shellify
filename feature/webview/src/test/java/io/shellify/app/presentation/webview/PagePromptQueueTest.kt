package io.shellify.app.presentation.webview

import io.shellify.app.core.engine.PagePrompt
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PagePromptQueueTest {

    private val queue = PagePromptQueue()
    private val first = PagePrompt.Message(null, "first") {}
    private val second = PagePrompt.Message(null, "second") {}

    @Test
    fun `shows one at a time, in order`() {
        queue.add(first)
        queue.add(second)
        assertSame(first, queue.current.value)

        queue.remove(first)
        assertSame(second, queue.current.value)

        queue.remove(second)
        assertNull(queue.current.value)
    }

    @Test
    fun `one that is taken back before its turn is never shown`() {
        queue.add(first)
        queue.add(second)

        queue.remove(second)
        assertSame(first, queue.current.value)

        queue.remove(first)
        assertNull(queue.current.value)
    }
}
