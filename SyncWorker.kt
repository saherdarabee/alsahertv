package com.alsaher.tv.sync

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.alsaher.tv.data.Config
import com.alsaher.tv.data.LibraryStore
import com.alsaher.tv.data.Repository
import java.util.concurrent.TimeUnit

/** يحدّث القنوات والأفلام والمسلسلات تلقائياً في الخلفية. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        return try {
            val lib = Repository.load(applicationContext, online = true)
            if (!lib.isEmpty()) LibraryStore.set(lib)
            Result.success()
        } catch (e: Exception) {
            Log.w("SyncWorker", "sync failed", e)
            Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "alsaher-content-sync"

        fun schedule(context: Context) {
            try {
                val request = PeriodicWorkRequestBuilder<SyncWorker>(Config.SYNC_HOURS, TimeUnit.HOURS)
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build()
                    )
                    .build()
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
            } catch (e: Exception) {
                Log.w("SyncWorker", "schedule failed", e)
            }
        }
    }
}
