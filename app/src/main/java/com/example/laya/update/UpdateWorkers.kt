package com.example.laya.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import com.example.laya.MainActivity
import com.example.laya.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

internal object UpdateScheduler {
    const val CHECK = "laya-update-check"
    const val PERIODIC = "laya-update-periodic"
    const val DOWNLOAD = "laya-update-download"
    const val PROGRESS = "progress"
    const val MANUAL = "manual"
    private const val DAY = 86_400_000L

    suspend fun schedule(context: Context) {
        val state = UpdateStore(context).state.first()
        val manager = WorkManager.getInstance(context)
        if (state.autoCheck) {
            val periodic = PeriodicWorkRequestBuilder<UpdateCheckWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(24, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            manager.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, periodic)
            if (System.currentTimeMillis() - state.checkedAt >= DAY) check(context, false)
        } else {
            manager.cancelUniqueWork(PERIODIC)
        }
    }

    fun check(context: Context, manual: Boolean = true) {
        val request = OneTimeWorkRequestBuilder<UpdateCheckWorker>()
            .setInputData(workDataOf(MANUAL to manual))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(context).enqueueUniqueWork(CHECK, ExistingWorkPolicy.KEEP, request)
    }

    fun download(context: Context, wifiOnly: Boolean) {
        val request = OneTimeWorkRequestBuilder<UpdateDownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(DOWNLOAD, ExistingWorkPolicy.KEEP, request)
    }
}

class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val store = UpdateStore(applicationContext)
        val state = store.state.first()
        if (!inputData.getBoolean(UpdateScheduler.MANUAL, false) && !state.autoCheck) return Result.success()
        return try {
            val release = UpdateRepository(applicationContext).check()
            store.save(release)
            if (release != null) {
                if (state.notifiedVersion != release.versionName && notifyUpdate(release)) store.markNotified(release.versionName)
                if (state.autoDownload && release.sha256 != null) UpdateScheduler.download(applicationContext, state.wifiOnly)
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            store.setError(error.message?.take(160) ?: "Update check failed")
            Result.failure()
        }
    }

    private fun notifyUpdate(update: AvailableUpdate): Boolean {
        val context = applicationContext
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("laya_software_updates", "Software updates", NotificationManager.IMPORTANCE_DEFAULT))
        val intent = PendingIntent.getActivity(context, 901, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.notify(901, NotificationCompat.Builder(context, "laya_software_updates")
            .setSmallIcon(R.drawable.logo).setContentTitle("Laya ${update.versionName} available")
            .setContentText("Open Settings, About Laya, Software Update.")
            .setAutoCancel(true).setContentIntent(intent).build())
        return true
    }
}

class UpdateDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val store = UpdateStore(applicationContext)
        val state = store.state.first()
        val update = state.release ?: return Result.failure()
        if (state.wifiOnly) {
            val manager = applicationContext.getSystemService(ConnectivityManager::class.java)
            if (manager.getNetworkCapabilities(manager.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true)
                return Result.retry()
        }
        return try {
            store.setError(null)
            UpdateRepository(applicationContext).download(update) { setProgress(workDataOf(UpdateScheduler.PROGRESS to it)) }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            store.setError(error.message?.take(160) ?: "APK verification or download failed")
            Result.failure()
        }
    }
}
