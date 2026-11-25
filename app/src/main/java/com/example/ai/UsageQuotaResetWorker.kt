package com.example.ai

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.util.P2PExceptionHandler
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import java.io.IOException
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Periodic WorkManager task running every 24 hours to reset daily AI usage counters
 * (`chatUsed`, `visionUsed`, `audioUsed`, `studioUsed`, `fallbackCascadeCount`)
 * in Cloud Firestore and the local DataStore mirror for every user.
 */
class UsageQuotaResetWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        const val TAG = "UsageQuotaResetWorker"
        const val UNIQUE_PERIODIC_WORK_NAME = "usage_quota_daily_reset_24h"
        const val UNIQUE_IMMEDIATE_WORK_NAME = "usage_quota_daily_reset_now"
        const val KEY_FORCE_RESET = "force_reset"
        const val REPEAT_INTERVAL_HOURS = 24L
        const val FLEX_INTERVAL_HOURS = 1L
        private const val MAX_RETRY_ATTEMPTS = 3
    }

    override suspend fun doWork(): Result {
        Log.i(TAG, "Starting 24h AI quota counter reset cycle (attempt=$runAttemptCount)")
        return try {
            UsageQuotaManager.initialize(applicationContext)
            val forceReset = inputData.getBoolean(KEY_FORCE_RESET, false)

            val resetResult = UsageQuotaManager.resetDailyUsageCounters(forceReset = forceReset)
            resetResult.fold(
                onSuccess = { didReset ->
                    val snap = UsageQuotaManager.snapshot.value
                    Log.i(
                        TAG,
                        "24h AI quota reset worker completed (didReset=$didReset, signedIn=${snap.isSignedIn}, period=${snap.dateIso})"
                    )
                    Result.success(
                        workDataOf(
                            "reset_applied" to didReset,
                            "period_iso" to snap.dateIso,
                            "cloud_synced" to snap.cloudSynced
                        )
                    )
                },
                onFailure = { error ->
                    handleWorkerFailure(error, phase = "FIRESTORE_QUOTA_RESET")
                }
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleWorkerFailure(e, phase = "WORKER_EXECUTION")
        }
    }

    private fun handleWorkerFailure(error: Throwable, phase: String): Result {
        Log.e(TAG, "24h AI quota reset failed in [$phase]: ${error.message}", error)
        P2PExceptionHandler.recordBackgroundSyncFailure(
            throwable = error,
            workerTag = TAG,
            syncPhase = phase
        )

        val isTransient = when (error) {
            is IOException -> true
            is FirebaseFirestoreException -> error.code in setOf(
                FirebaseFirestoreException.Code.UNAVAILABLE,
                FirebaseFirestoreException.Code.DEADLINE_EXCEEDED,
                FirebaseFirestoreException.Code.ABORTED,
                FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED
            )
            else -> false
        }

        return if (isTransient && runAttemptCount < MAX_RETRY_ATTEMPTS) {
            Result.retry()
        } else {
            Result.failure()
        }
    }
}

/**
 * Configures and schedules the 24-hour periodic AI quota reset WorkManager job for all users.
 */
object UsageQuotaResetScheduler {

    /**
     * Computes milliseconds remaining until the next local 00:05 daily reset boundary
     * (clamped between 60 seconds and 24 hours) so scheduling at startup avoids immediately
     * clearing active session counters while staying synchronized on a 24h cycle.
     */
    fun computeDelayUntilNextDailyBoundaryMs(nowMillis: Long = System.currentTimeMillis()): Long {
        val nextBoundary = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 5)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val maxWindowMs = TimeUnit.HOURS.toMillis(UsageQuotaResetWorker.REPEAT_INTERVAL_HOURS)
        return (nextBoundary.timeInMillis - nowMillis).coerceIn(60_000L, maxWindowMs)
    }

    fun scheduleDailyReset(context: Context) {
        val appCtx = context.applicationContext
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val initialDelayMs = computeDelayUntilNextDailyBoundaryMs()
        val periodicRequest = PeriodicWorkRequestBuilder<UsageQuotaResetWorker>(
            UsageQuotaResetWorker.REPEAT_INTERVAL_HOURS, TimeUnit.HOURS,
            UsageQuotaResetWorker.FLEX_INTERVAL_HOURS, TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .addTag(UsageQuotaResetWorker.TAG)
            .build()

        WorkManager.getInstance(appCtx).enqueueUniquePeriodicWork(
            UsageQuotaResetWorker.UNIQUE_PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            periodicRequest
        )
    }

    fun triggerImmediateReset(context: Context, forceReset: Boolean = true) {
        val appCtx = context.applicationContext
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<UsageQuotaResetWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(UsageQuotaResetWorker.KEY_FORCE_RESET to forceReset))
            .addTag(UsageQuotaResetWorker.TAG)
            .build()

        WorkManager.getInstance(appCtx).enqueueUniqueWork(
            UsageQuotaResetWorker.UNIQUE_IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun cancelDailyReset(context: Context) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(UsageQuotaResetWorker.UNIQUE_PERIODIC_WORK_NAME)
    }

    fun getWorkInfoFlow(context: Context): Flow<List<WorkInfo>> {
        return WorkManager.getInstance(context.applicationContext)
            .getWorkInfosByTagFlow(UsageQuotaResetWorker.TAG)
    }
}
