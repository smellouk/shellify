package io.shellify.app.core.recovery

import org.json.JSONArray
import org.json.JSONObject

/** @property trace names of classes, methods and libraries only. Messages can contain addresses and names of apps. */
data class CrashRecord(val time: Long, val appVersion: String, val isNative: Boolean, val trace: String) {

    companion object {
        private const val MAX_CAUSES = 6
        private const val MAX_FRAMES = 40

        fun of(error: Throwable, time: Long, appVersion: String) = CrashRecord(
            time, appVersion, isNative = false,
            trace = generateSequence(error) { it.cause }.take(MAX_CAUSES).joinToString("\n") { cause ->
                cause.javaClass.name + cause.stackTrace.take(MAX_FRAMES).joinToString("") { "\n    at $it" }
            },
        )

        internal fun toJson(records: List<CrashRecord>): String = JSONArray(
            records.map {
                JSONObject().put("time", it.time).put("version", it.appVersion).put("native", it.isNative).put("trace", it.trace)
            },
        ).toString()

        internal fun fromJson(json: String): List<CrashRecord> {
            val array = JSONArray(json)
            return List(array.length()) { index ->
                val item = array.getJSONObject(index)
                CrashRecord(item.getLong("time"), item.getString("version"), item.getBoolean("native"), item.getString("trace"))
            }
        }
    }
}
