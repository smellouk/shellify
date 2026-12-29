package io.shellify.app.core.recovery

import io.shellify.app.domain.recovery.DatabaseHealth
import io.shellify.app.domain.recovery.UnreadableRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Finds out why the app does not start: first by checking everything it needs, then from the crash reports. */
internal class Diagnoser(
    private val checks: HealthChecks,
    private val crashes: () -> List<CrashRecord>,
    private val wasRestoredBefore: () -> Boolean,
    private val environment: String,
    private val hasCrashed: () -> Boolean = { true },
) {

    suspend fun diagnose(): Diagnosis {
        val database = checks.database()
        val confirmed = confirmedCauses(database)
        val reports = crashes()
        val wasRestored = wasRestoredBefore()
        val hints = listOfNotNull(
            // The report of the last crash. Older ones may be from a problem that is solved.
            reports.maxByOrNull { it.time }?.let(CrashReader::cause),
            Cause.RESTORED_BACKUP.takeIf { wasRestored },
        )
        return Diagnosis(
            causes = (confirmed + hints).ifEmpty { listOf(Cause.UNKNOWN) },
            unreadable = unreadable(database),
            wasRestoredBefore = wasRestored,
            hasCrashed = hasCrashed(),
            details = details(confirmed + hints, database, reports),
        )
    }

    /** What is broken right now, without the guesses. */
    suspend fun confirmedCauses(): List<Cause> = confirmedCauses(checks.database())

    private suspend fun confirmedCauses(database: DatabaseHealth): List<Cause> = buildList {
        if (!checks.hasFreeSpace()) add(Cause.STORAGE_FULL)
        cause(database)?.let(::add)
        SettingsFile.entries.filterNot { checks.isReadable(it) }.forEach { add(cause(it)) }
        if (!checks.isGeckoIntact()) add(Cause.GECKO_INCOMPLETE)
        if (!checks.hasWebView()) add(Cause.WEBVIEW_MISSING)
    }

    private fun cause(database: DatabaseHealth): Cause? = when (database) {
        DatabaseHealth.Missing, DatabaseHealth.Healthy -> null
        DatabaseHealth.KeyLost -> Cause.KEY_LOST
        is DatabaseHealth.Damaged -> Cause.DATABASE_DAMAGED
        is DatabaseHealth.NewerVersion -> Cause.DATABASE_NEWER
        is DatabaseHealth.UpdateFailed -> Cause.DATABASE_UPDATE_FAILED
        is DatabaseHealth.UnreadableRows -> Cause.UNREADABLE_APPS
    }

    private fun cause(file: SettingsFile): Cause = when (file) {
        SettingsFile.APPEARANCE -> Cause.APPEARANCE_SETTINGS
        SettingsFile.SECURITY -> Cause.SECURITY_SETTINGS
        SettingsFile.BACKUP -> Cause.BACKUP_SETTINGS
        SettingsFile.LOGINS -> Cause.SAVED_LOGINS
    }

    private fun unreadable(database: DatabaseHealth): List<UnreadableRow> =
        (database as? DatabaseHealth.UnreadableRows)?.rows.orEmpty()

    private fun details(causes: List<Cause>, database: DatabaseHealth, reports: List<CrashRecord>): String = buildString {
        appendLine(environment)
        appendLine("Causes: ${causes.joinToString().ifEmpty { "none found" }}")
        appendLine("Database: ${describe(database)}")
        reports.sortedByDescending { it.time }.forEach { report ->
            val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(report.time))
            appendLine().appendLine("Crash $time ${report.appVersion}${if (report.isNative) " (native)" else ""}")
            appendLine(report.trace)
        }
    }.trim()

    private fun describe(database: DatabaseHealth): String = when (database) {
        is DatabaseHealth.Damaged -> "damaged, ${database.detail}"
        is DatabaseHealth.UpdateFailed -> "update failed, ${database.detail}"
        is DatabaseHealth.NewerVersion -> "version ${database.found}, supported ${database.supported}"
        is DatabaseHealth.UnreadableRows -> "unreadable rows ${database.rows.map { (if (it.isWebApp) "app " else "category ") + it.id }}"
        DatabaseHealth.Healthy -> "healthy"
        DatabaseHealth.KeyLost -> "key lost"
        DatabaseHealth.Missing -> "none"
    }
}

/** Reads the part of the app that a crash happened in out of its report. */
internal object CrashReader {

    private val SIGNS = listOf(
        Cause.GECKO_CRASH to listOf("org.mozilla.", "libxul.so", "libmozglue.so", "libnss3.so", "libmozav"),
        Cause.WEBVIEW_CRASH to listOf("android.webkit.", "org.chromium.", "WebViewFactory", "libwebviewchromium.so", "libmonochrome"),
        Cause.DATABASE_CRASH to listOf("net.zetetic.", "android.database.", "androidx.room.", "androidx.sqlite.", "libsqlcipher.so"),
        Cause.SETTINGS_CRASH to listOf("androidx.datastore."),
    )

    fun cause(report: CrashRecord): Cause? =
        SIGNS.firstOrNull { (_, signs) -> signs.any { it in report.trace } }?.first
}
