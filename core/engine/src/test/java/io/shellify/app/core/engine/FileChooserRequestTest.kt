package io.shellify.app.core.engine

import android.net.Uri
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test

class FileChooserRequestTest {

    private val first = mockk<Uri>()
    private val second = mockk<Uri>()
    private val answers = mutableListOf<List<Uri>>()

    private fun request(isMultiple: Boolean = false) =
        FileChooserRequest(mimeTypes = listOf("*/*"), isMultiple = isMultiple) { answers += it }

    @Test
    fun `only the first answer reaches the page`() {
        val request = request()
        request.resolve(listOf(first))
        request.resolve(listOf(second))
        request.cancel()
        assertEquals(listOf(listOf(first)), answers)
    }

    @Test
    fun `cancel answers with no files and blocks a later result`() {
        val request = request()
        request.cancel()
        request.resolve(listOf(first))
        assertEquals(listOf(emptyList<Uri>()), answers)
    }

    @Test
    fun `single file input never receives more than one file`() {
        request().resolve(listOf(first, second))
        assertEquals(listOf(listOf(first)), answers)
    }

    @Test
    fun `multiple file input receives every file`() {
        request(isMultiple = true).resolve(listOf(first, second))
        assertEquals(listOf(listOf(first, second)), answers)
    }

    @Test
    fun `accept without tokens allows everything`() {
        assertEquals(listOf("*/*"), accept())
        assertEquals(listOf("*/*"), accept("", " "))
    }

    @Test
    fun `accept maps extensions and splits comma separated tokens`() {
        assertEquals(listOf("application/pdf", "image/*"), accept(".PDF, image/*", "application/pdf"))
    }

    @Test
    fun `accept with an unknown extension or malformed token allows everything`() {
        assertEquals(listOf("*/*"), accept("image/*", ".xyz123"))
        assertEquals(listOf("*/*"), accept("pdf"))
    }

    private fun accept(vararg tokens: String) =
        acceptToMimeTypes(tokens.toList()) { if (it == "pdf") "application/pdf" else null }
}
