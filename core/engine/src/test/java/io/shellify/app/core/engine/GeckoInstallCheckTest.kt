package io.shellify.app.core.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class GeckoInstallCheckTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `complete libraries are intact`() {
        write("libxul.so", size = 1000)
        write("libmozglue.so", size = 1000)
        assertTrue(GeckoInstallCheck.isIntact(folder.root))
    }

    @Test
    fun `a missing library is noticed`() {
        write("libxul.so", size = 1000)
        assertFalse(GeckoInstallCheck.isIntact(folder.root))
    }

    @Test
    fun `a library that was cut off is noticed`() {
        write("libxul.so", size = 999)
        write("libmozglue.so", size = 1000)
        assertFalse(GeckoInstallCheck.isIntact(folder.root))
    }

    @Test
    fun `something that is no library is noticed`() {
        assertFalse(GeckoInstallCheck.isComplete(File(folder.root, "a.so").apply { writeText("<html>") }))
        assertFalse(GeckoInstallCheck.isComplete(File(folder.root, "b.so").apply { writeBytes(ByteArray(500)) }))
    }

    // The table of 10 sections with 64 bytes each starts at 360 and ends at 1000.
    private fun write(name: String, size: Int) {
        val header = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
        header.put(byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2))
        header.putLong(0x28, 360).putShort(0x3A, 64).putShort(0x3C, 10)
        File(folder.root, name).writeBytes(header.array().copyOf(size))
    }
}
