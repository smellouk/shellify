package io.shellify.app.core.backup

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import java.util.concurrent.TimeUnit

object BackupScheduler {

    private const val TAG = "BackupScheduler"
    private const val WORK_NAME = "shellify_scheduled_backup"

    /**
     * Keeps the job in line with the settings, wherever they are changed. Does not return while it can read them.
     * [settings] is a function because creating them needs the Android Keystore, and a phone where that fails
     * must still start the app.
     */
    suspend fun follow(context: Context, settings: () -> BackupSettings) {
        flow { emitAll(settings().activeSchedule) }
            .onEach { schedule(context, it) }
            .catch { Log.w(TAG, "Cannot follow the backup settings", it) }
            .collect()
    }

    private fun schedule(context: Context, schedule: BackupSchedule) {
        val wm = WorkManager.getInstance(context)
        when (schedule) {
            BackupSchedule.NONE -> wm.cancelUniqueWork(WORK_NAME)
            BackupSchedule.WEEKLY -> enqueue(wm, 7, TimeUnit.DAYS)
            BackupSchedule.MONTHLY -> enqueue(wm, 30, TimeUnit.DAYS)
        }
    }

    private fun enqueue(wm: WorkManager, interval: Long, unit: TimeUnit) {
        val request = PeriodicWorkRequestBuilder<BackupWorker>(interval, unit)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .build()
        wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}
