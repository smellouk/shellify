package io.shellify.app.core.engine

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Looks at the downloaded GeckoView libraries without loading them: a damaged one can take the process down. */
object GeckoInstallCheck {

    private val REQUIRED = listOf("libmozglue.so", "libxul.so")
    private const val HEADER_SIZE = 64
    private const val CLASS_OFFSET = 4
    private const val CLASS_64_BIT: Byte = 2
    private val MAGIC = byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte())

    /** True when no GeckoView is installed too: the app then does not load anything. */
    fun isIntact(context: Context): Boolean =
        !GeckoEngineManager.isInstalled(context) || isIntact(GeckoEngineManager.libsDir(context))

    internal fun isIntact(dir: File): Boolean {
        val libs = dir.listFiles().orEmpty().filter { it.extension == "so" }
        return libs.map { it.name }.containsAll(REQUIRED) && libs.all { isComplete(it) }
    }

    /** The table of sections is the last part of a library, so a download that was cut off lacks it. */
    internal fun isComplete(lib: File): Boolean = runCatching {
        val header = ByteArray(HEADER_SIZE)
        RandomAccessFile(lib, "r").use { it.readFully(header) }
        if (!header.copyOf(MAGIC.size).contentEquals(MAGIC)) return false
        val fields = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val end = if (header[CLASS_OFFSET] == CLASS_64_BIT) {
            fields.getLong(0x28) + fields.getShort(0x3A) * fields.getShort(0x3C)
        } else {
            fields.getInt(0x20).toLong() + fields.getShort(0x2E) * fields.getShort(0x30)
        }
        lib.length() >= end
    }.getOrDefault(false)
}
