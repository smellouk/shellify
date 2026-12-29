package io.shellify.app.core.recovery

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream

class TombstoneTest {

    @Test
    fun `the frames of the crashed thread are read`() {
        val other = thread(1, frame("/system/lib64/libc.so", "read"))
        val crashed = thread(300, frame("/data/data/x/gecko_engine/lib/arm64-v8a/libxul.so", ""), frame("/system/lib64/libc.so", "abort"))
        val report = number(5, 299) + number(6, 300) + bytes(9, "signal".toByteArray()) + other + crashed
        assertEquals(listOf("libxul.so", "libc.so abort"), Tombstone.crashedThread(report))
    }

    @Test
    fun `a report without threads has no frames`() {
        assertEquals(emptyList<String>(), Tombstone.crashedThread(number(6, 1)))
    }

    private fun thread(id: Long, vararg frames: ByteArray) =
        bytes(16, number(1, id) + bytes(2, number(1, id) + frames.fold(ByteArray(0)) { all, it -> all + bytes(4, it) }))

    private fun frame(file: String, function: String) =
        number(1, 1L shl 40) + bytes(4, function.toByteArray()) + bytes(6, file.toByteArray())

    private fun number(field: Int, value: Long) = varint(field.toLong() shl 3) + varint(value)

    private fun bytes(field: Int, value: ByteArray) = varint((field.toLong() shl 3) or 2) + varint(value.size.toLong()) + value

    private fun varint(value: Long): ByteArray {
        val out = ByteArrayOutputStream()
        var rest = value
        while (rest > 0x7F) {
            out.write(((rest and 0x7F) or 0x80).toInt())
            rest = rest ushr 7
        }
        out.write(rest.toInt())
        return out.toByteArray()
    }
}
