package com.noop.ble

import android.content.Context
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.noop.NoopApplication
import com.noop.ui.NoopPrefs
import com.noop.widget.TupWidgets
import java.util.concurrent.TimeUnit

/**
 * A [StrapSync] visit as a background job: up to eight minutes, where the [SyncAlarm] has one. It carries
 * long backlogs and finishes the drain when the app leaves the screen.
 *
 * Nothing is lost when a run is late, skipped or cut short. The strap only frees a chunk once it is stored
 * here and acknowledged, so the next run (or opening the app) carries on from the same place.
 */
class StrapSyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as NoopApplication
        // Heals a lost alarm, e.g. after "force stop".
        SyncAlarm.ensure(app)
        StrapSync.visit(app, VISIT_MS, finishing = inputData.getBoolean(KEY_FINISH, false))
        runCatching { TupWidgets.refresh(app) }
        // Never retry(): the next period is soon enough and its backoff would only add radio time.
        return Result.success()
    }

    companion object {
        private const val PERIODIC = "noop.strapSync"
        private const val FINISH = "noop.strapSyncFinish"
        private const val KEY_FINISH = "finish"
        const val INTERVAL_MINUTES = 30L

        /** WorkManager stops a job at ten minutes; leave room to disconnect. */
        private const val VISIT_MS = 9 * 60_000L

        /** Make the schedule match the chosen mode. KEEP, so launching the app does not restart the period. */
        fun reschedule(context: Context) {
            SyncAlarm.ensure(context)
            runCatching {
                val wm = WorkManager.getInstance(context.applicationContext)
                if (NoopPrefs.syncMode(context) == SyncMode.ON_OPEN) {
                    wm.cancelUniqueWork(PERIODIC)
                    return
                }
                wm.enqueueUniquePeriodicWork(
                    PERIODIC,
                    ExistingPeriodicWorkPolicy.KEEP,
                    PeriodicWorkRequestBuilder<StrapSyncWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES).build(),
                )
            }
        }

        /** The app just left the screen: finish what is in flight, then let the strap go. */
        fun finishNow(context: Context) {
            SyncAlarm.schedule(context, SyncAlarm.AFTER_CLOSE_MS)
            val request = OneTimeWorkRequestBuilder<StrapSyncWorker>()
                .setInputData(workDataOf(KEY_FINISH to true))
                .apply {
                    // Below Android 12 an expedited job needs a notification of its own, which is the
                    // very thing this exists to avoid.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    }
                }
                .build()
            runCatching {
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniqueWork(FINISH, ExistingWorkPolicy.REPLACE, request)
            }
        }
    }
}
