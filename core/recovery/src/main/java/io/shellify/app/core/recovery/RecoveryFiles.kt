package io.shellify.app.core.recovery

import android.content.Context
import java.io.File
import java.io.FileOutputStream

/**
 * What the crash guard and the repair remember. Plain files outside of the data that a repair replaces, because they
 * have to work when the database, the settings and the Keystore do not. Nothing in here throws.
 */
internal class RecoveryFiles(dir: File) {

    constructor(context: Context) : this(File(context.noBackupFilesDir, "recovery"))

    private val run = File(dir, "run")
    private val crashes = File(dir, "crashes")
    private val openings = File(dir, "openings")
    private val geckoLoading = File(dir, "gecko_loading")
    private val damagedSettings = File(dir, "damaged_settings")
    val journal = File(dir, "journal")
    val aside = File(dir, "aside")

    var runState: RunState
        get() = runCatching {
            val (crashes, pid, activityAt) = run.readText().split(' ')
            RunState(crashes.toInt(), pid.toInt(), activityAt.toLong())
        }.getOrDefault(RunState())
        set(value) = write(run, "${value.crashes} ${value.pid} ${value.activityAt}")

    val crashRecords: List<CrashRecord>
        get() = runCatching { CrashRecord.fromJson(crashes.readText()) }.getOrDefault(emptyList())

    fun addCrash(record: CrashRecord) = write(crashes, CrashRecord.toJson((crashRecords + record).takeLast(MAX_CRASHES)))

    /** How often the recovery screen was opened without ever becoming visible. */
    var failedOpenings: Int
        get() = runCatching { openings.readText().toInt() }.getOrDefault(0)
        set(value) = write(openings, value.toString())

    /** Still set after a start that ended while the GeckoView libraries were loading. */
    var isGeckoLoading: Boolean
        get() = geckoLoading.exists()
        set(value) = mark(geckoLoading, value)

    /** Set when a settings file turned out to be damaged in a run that did not crash. */
    var isSettingsDamaged: Boolean
        get() = damagedSettings.exists()
        set(value) = mark(damagedSettings, value)

    private fun mark(file: File, isSet: Boolean) {
        if (isSet) write(file, "") else runCatching { file.delete() }
    }

    private fun write(file: File, text: String) {
        try {
            file.parentFile?.mkdirs()
            FileOutputStream(file).use { it.write(text.toByteArray()) }
        } catch (_: Throwable) {
            // Also when the memory is used up: this runs while the app is crashing.
        }
    }

    private companion object {
        const val MAX_CRASHES = 5
    }
}
