package io.shellify.app.presentation.webview

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import io.shellify.app.core.engine.FileChooserRequest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FileChooserLauncherTest {

    private val packageName = "io.shellify.app"

    private fun intentFor(vararg mimeTypes: String, isMultiple: Boolean = false) =
        buildPickerIntent(FileChooserRequest(mimeTypes.toList(), isMultiple) {})

    @Test
    fun `one mime type becomes the intent type`() {
        val intent = intentFor("image/*")
        assertEquals(Intent.ACTION_GET_CONTENT, intent.action)
        assertEquals("image/*", intent.type)
        assertFalse(intent.hasExtra(Intent.EXTRA_MIME_TYPES))
        assertFalse(intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, true))
    }

    @Test
    fun `several mime types are passed as an extra`() {
        val intent = intentFor("image/*", "application/pdf", isMultiple = true)
        assertEquals("*/*", intent.type)
        assertArrayEquals(arrayOf("image/*", "application/pdf"), intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES))
        assertTrue(intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
    }

    @Test
    fun `picked uris come from clip data first and are not duplicated by data`() {
        val a = Uri.parse("content://media/1")
        val b = Uri.parse("content://media/2")
        val clip = ClipData.newRawUri(null, a).apply { addItem(ClipData.Item(b)) }
        assertEquals(listOf(a, b), pickedUris(Intent().setData(a).apply { clipData = clip }))
        assertEquals(listOf(a), pickedUris(Intent().setData(a)))
        assertEquals(emptyList<Uri>(), pickedUris(null))
    }

    @Test
    fun `only foreign content uris may be uploaded`() {
        fun isSafe(uri: String) = isSafeToUpload(Uri.parse(uri), packageName)
        assertTrue(isSafe("content://media/external/downloads/1"))
        assertTrue(isSafe("content://io.shellify.application/1"))
        assertFalse(isSafe("file:///data/data/io.shellify.app/databases/db"))
        assertFalse(isSafe("content://io.shellify.app.fileprovider/cache/x"))
        assertFalse(isSafe("content://0@io.shellify.app.fileprovider/cache/x"))
        assertFalse(isSafe("https://example.com/x"))
    }
}
