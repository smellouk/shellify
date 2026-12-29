package io.shellify.app.core.recovery

import java.nio.ByteBuffer

/**
 * Reads which libraries a native crash happened in. Android hands the report out as a protocol buffer
 * (system/core/debuggerd/proto/tombstone.proto); these few fields are not worth a library.
 */
internal object Tombstone {

    private const val TID = 6
    private const val THREADS = 16
    private const val MAP_KEY = 1
    private const val MAP_VALUE = 2
    private const val BACKTRACE = 4
    private const val FUNCTION_NAME = 4
    private const val FILE_NAME = 6
    private const val MAX_FRAMES = 40

    private const val WIRE_VARINT = 0
    private const val WIRE_64_BIT = 1
    private const val WIRE_BYTES = 2
    private const val WIRE_32_BIT = 5
    private const val WIRE_TYPE_BITS = 3
    private const val WIRE_TYPE_MASK = 7
    private const val VARINT_BITS = 7
    private const val VARINT_MASK = 0x7F

    /** The frames of the thread that crashed, each as the name of its library and function. */
    fun crashedThread(report: ByteArray): List<String> {
        val fields = fields(report)
        val crashed = fields.firstOrNull { it.number == TID }?.value
        val thread = fields.filter { it.number == THREADS }.map { fields(it.bytes) }
            .firstOrNull { entry -> entry.firstOrNull { it.number == MAP_KEY }?.value == crashed }
            ?.firstOrNull { it.number == MAP_VALUE } ?: return emptyList()
        return fields(thread.bytes).filter { it.number == BACKTRACE }.take(MAX_FRAMES).map { frame ->
            val parts = fields(frame.bytes)
            val file = parts.text(FILE_NAME).substringAfterLast('/')
            "$file ${parts.text(FUNCTION_NAME)}".trim()
        }
    }

    private class Field(val number: Int, val value: Long, val bytes: ByteArray)

    private fun List<Field>.text(number: Int) = firstOrNull { it.number == number }?.bytes?.decodeToString().orEmpty()

    private fun fields(message: ByteArray): List<Field> {
        val input = ByteBuffer.wrap(message)
        val fields = mutableListOf<Field>()
        while (input.hasRemaining()) {
            val tag = input.varint().toInt()
            val number = tag ushr WIRE_TYPE_BITS
            when (tag and WIRE_TYPE_MASK) {
                WIRE_VARINT -> fields += Field(number, input.varint(), ByteArray(0))
                WIRE_BYTES -> fields += Field(number, 0, ByteArray(input.varint().toInt()).also { input.get(it) })
                WIRE_64_BIT -> input.getLong()
                WIRE_32_BIT -> input.getInt()
                else -> error("Unknown wire type")
            }
        }
        return fields
    }

    private fun ByteBuffer.varint(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            val byte = get().toInt()
            result = result or ((byte and VARINT_MASK).toLong() shl shift)
            if (byte >= 0) return result
            shift += VARINT_BITS
        }
    }
}
