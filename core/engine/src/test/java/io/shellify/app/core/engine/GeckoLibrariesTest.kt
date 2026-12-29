package io.shellify.app.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GeckoLibrariesTest {

    private val abis64 = arrayOf("arm64-v8a")
    private val abis32 = arrayOf("armeabi-v7a", "armeabi")

    // What each library of the GeckoView 140 AAR links to, from its ELF header.
    private val needs = mapOf(
        "libcrashhelper.so" to listOf("libmozglue.so"),
        "libfreebl3.so" to listOf("libnss3.so"),
        "libgkcodecs.so" to listOf("libmozglue.so"),
        "liblgpllibs.so" to listOf("libmozglue.so"),
        "libminidump_analyzer.so" to emptyList(),
        "libmozavcodec.so" to listOf("libgkcodecs.so", "libmozavutil.so"),
        "libmozavutil.so" to listOf("libgkcodecs.so"),
        "libmozglue.so" to emptyList(),
        "libnss3.so" to listOf("libmozglue.so"),
        "libplugin-container.so" to emptyList(),
        "libsoftokn3.so" to listOf("libnss3.so"),
        "libxul.so" to listOf("libnss3.so", "libgkcodecs.so", "liblgpllibs.so", "libmozglue.so"),
    )

    @Test
    fun `every library is loaded after the ones it needs`() {
        listOf(needs.keys.toList(), needs.keys.reversed()).forEach { names ->
            val order = GeckoLibraries.inLoadOrder(names.map(::File)).map { it.name }
            assertEquals(needs.keys, order.toSet())
            needs.forEach { (lib, deps) ->
                deps.forEach { assertTrue("$it before $lib in $order", order.indexOf(it) < order.indexOf(lib)) }
            }
        }
    }

    @Test
    fun `64-bit process uses the 64-bit engine`() {
        assertEquals("arm64-v8a", GeckoLibraries.processAbi(is64Bit = true, abis64, abis32))
    }

    @Test
    fun `32-bit app on a 64-bit phone uses the 32-bit engine`() {
        assertEquals("armeabi-v7a", GeckoLibraries.processAbi(is64Bit = false, abis64, abis32))
    }

    @Test
    fun `falls back to arm64 when the device names no ABI`() {
        assertEquals("arm64-v8a", GeckoLibraries.processAbi(is64Bit = true, emptyArray(), emptyArray()))
    }
}
