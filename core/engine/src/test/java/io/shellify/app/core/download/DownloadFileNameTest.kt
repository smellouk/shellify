package io.shellify.app.core.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadFileNameTest {

    private fun nameOf(
        url: String = "https://example.com/files/from-url.zip",
        disposition: String? = null,
        suggested: String? = null,
        mimeType: String? = null,
    ) = downloadFileName(url, disposition, suggested, mimeType) { mapOf("application/pdf" to "pdf", "text/plain" to "txt")[it] }

    @Test
    fun `quoted content disposition wins over everything else`() =
        assertEquals("report.pdf", nameOf(disposition = "attachment; filename=\"report.pdf\"", suggested = "other.pdf"))

    @Test
    fun `unquoted content disposition is read up to the next parameter`() =
        assertEquals("report.pdf", nameOf(disposition = "attachment; filename=report.pdf; size=12"))

    @Test
    fun `extended name wins over the plain one and keeps unicode`() = assertEquals(
        "résumé.pdf",
        nameOf(disposition = "attachment; filename=\"resume.pdf\"; filename*=UTF-8''r%C3%A9sum%C3%A9.pdf"),
    )

    @Test
    fun `escaped quotes are unescaped then made safe`() =
        assertEquals("a_b_.txt", nameOf(disposition = "attachment; filename=\"a\\\"b\\\".txt\""))

    @Test
    fun `download attribute is used without content disposition`() =
        assertEquals("export.csv", nameOf(url = "blob:https://example.com/1234", disposition = "", suggested = "export.csv"))

    @Test
    fun `url name is decoded and its query ignored`() =
        assertEquals("my file.pdf", nameOf(url = "https://example.com/a/my%20file.pdf?name=x.exe#frag"))

    @Test
    fun `blob without a name gets a generic one with the right extension`() =
        assertEquals("download.pdf", nameOf(url = "blob:https://example.com/1234", mimeType = "application/pdf"))

    @Test
    fun `mime parameters do not prevent the extension`() =
        assertEquals("notes.txt", nameOf(url = "https://example.com/notes", mimeType = "Text/Plain; charset=utf-8"))

    @Test
    fun `existing extension is kept when the type disagrees`() =
        assertEquals("notes.md", nameOf(url = "https://example.com/notes.md", mimeType = "text/plain"))

    @Test
    fun `path traversal cannot leave the folder`() {
        val hostile = listOf(
            "attachment; filename=\"../../data/evil.txt\"",
            "attachment; filename=\"..\\\\..\\\\evil.txt\"",
            "attachment; filename*=UTF-8''..%2F..%2Fevil.txt",
            "attachment; filename=\"/etc/passwd\"",
        )
        hostile.forEach { header ->
            val name = nameOf(disposition = header)
            assertTrue("$header gave $name", '/' !in name && '\\' !in name && !name.startsWith('.'))
        }
        assertEquals("_.._evil.txt", nameOf(url = "https://example.com/..%2F..%2Fevil.txt"))
    }

    @Test
    fun `names made only of dots or spaces fall back`() {
        listOf("..", ".", "   ", "....").forEach { assertEquals("download", sanitizeFileName(it)) }
    }

    @Test
    fun `controls and text direction overrides are neutralised`() =
        assertEquals("invoice_fdp.exe", sanitizeFileName("invoice\u202Efdp.exe").replace("\u0000", ""))

    @Test
    fun `long names are cut by bytes and keep their extension`() {
        val name = sanitizeFileName("é".repeat(400) + ".pdf")
        assertTrue(name.endsWith("é.pdf"))
        assertTrue(name.toByteArray().size <= 180)
    }
}
