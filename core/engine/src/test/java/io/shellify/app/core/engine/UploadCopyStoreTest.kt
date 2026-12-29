package io.shellify.app.core.engine

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileNotFoundException

class UploadCopyStoreTest {

    @get:Rule
    val cache = TemporaryFolder()

    private val resolver = mockk<ContentResolver>()
    private val context = mockk<Context>()
    private val copied = mutableListOf<File>()

    @Before
    fun setUp() {
        every { context.cacheDir } returns cache.root
        every { context.contentResolver } returns resolver
        every { resolver.query(any(), any(), null, null, null) } returns null
        mockkStatic(Uri::class)
        every { Uri.fromFile(any()) } answers { mockk<Uri>().also { copied += firstArg<File>() } }
    }

    @After
    fun tearDown() = unmockkStatic(Uri::class)

    private fun filesOnDisk() = cache.root.walkTopDown().filter { it.isFile }.toList()

    @Test
    fun `copies every file and clear removes them`() {
        val a = mockk<Uri>()
        val b = mockk<Uri>()
        every { resolver.openInputStream(a) } returns "a".byteInputStream()
        every { resolver.openInputStream(b) } returns "b".byteInputStream()
        val store = UploadCopyStore(context)

        assertEquals(2, store.copyAll(listOf(a, b))?.size)
        assertEquals(listOf("a", "b"), copied.map { it.readText() })

        store.clear()
        assertTrue(filesOnDisk().isEmpty())
    }

    @Test
    fun `one unreadable file fails the whole request and leaves nothing behind`() {
        val good = mockk<Uri>()
        val bad = mockk<Uri>()
        every { resolver.openInputStream(good) } returns "a".byteInputStream()
        every { resolver.openInputStream(bad) } throws FileNotFoundException()

        assertNull(UploadCopyStore(context).copyAll(listOf(good, bad)))
        assertTrue(filesOnDisk().isEmpty())
    }

    @Test
    fun `file names cannot leave the upload directory`() {
        assertEquals("evil.txt", UploadCopyStore.safeFileName("../../evil.txt"))
        assertEquals("evil.txt", UploadCopyStore.safeFileName("..\\evil.txt"))
        assertEquals("upload", UploadCopyStore.safeFileName(".."))
        assertEquals("upload", UploadCopyStore.safeFileName("dir/"))
        assertEquals("upload", UploadCopyStore.safeFileName(null))
        assertEquals("ab.txt", UploadCopyStore.safeFileName("a\u0000b.txt"))
    }

    @Test
    fun `long names are shortened but keep their extension`() {
        val name = UploadCopyStore.safeFileName("x".repeat(500) + ".pdf")
        assertEquals(120, name.length)
        assertTrue(name.endsWith(".pdf"))
    }
}
