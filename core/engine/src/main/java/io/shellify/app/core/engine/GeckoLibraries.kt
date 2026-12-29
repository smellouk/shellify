package io.shellify.app.core.engine

import android.os.Build
import android.os.Process
import java.io.File

/** Which GeckoView libraries this process needs, and the order they must be loaded in. */
internal object GeckoLibraries {

    private const val DEFAULT_ABI = "arm64-v8a"

    // Dependencies first. The linker does not search the download folder, so it only finds a library
    // that another one needs when that library is already loaded.
    private val LOAD_ORDER = listOf(
        "libmozglue.so",
        "libgkcodecs.so",
        "libnss3.so",
        "liblgpllibs.so",
        "libxul.so",
        "libmozavutil.so",
        "libmozavcodec.so",
    )

    /**
     * The ABI this process runs as. That is not always the first one the device supports: the 32-bit
     * APK also installs on a 64-bit phone, and cannot load 64-bit libraries there.
     */
    fun processAbi(): String = processAbi(
        is64Bit = Process.is64Bit(),
        abis64 = Build.SUPPORTED_64_BIT_ABIS.orEmpty(),
        abis32 = Build.SUPPORTED_32_BIT_ABIS.orEmpty(),
    )

    fun processAbi(is64Bit: Boolean, abis64: Array<out String>, abis32: Array<out String>): String =
        (if (is64Bit) abis64 else abis32).firstOrNull() ?: DEFAULT_ABI

    fun inLoadOrder(libs: List<File>): List<File> =
        libs.sortedBy { lib -> LOAD_ORDER.indexOf(lib.name).takeIf { it >= 0 } ?: LOAD_ORDER.size }
}
