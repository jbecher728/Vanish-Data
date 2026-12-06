package com.jbecher.vanish

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** The scheduled run: does the whole broker routine on the phone, then checks for new breaches. */
class RunWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val store = Store(ctx)
        if (!store.setupDone) return Result.success()
        val record = try {
            RunRecord.fromResult(Engine.auto(ctx, store.limit, send = true, read = true), auto = true)
        } catch (e: Exception) {
            RunRecord.failed(e.message ?: e.toString(), auto = true)
        }
        History.add(ctx, record)
        notify(ctx, 1, if (record.needsYou) "Vanish needs you" else "Vanish ran", record.summary())

        if (store.breachWatch && System.currentTimeMillis() - store.lastBreachCheck > TimeUnit.DAYS.toMillis(6)) {
            runCatching {
                val emails = Engine.snapshot(ctx)?.profile?.let { listOf(it.email, it.email2) }?.filter { it.isNotBlank() } ?: emptyList()
                val found = Breach.checkAll(emails)
                val all = found.flatMap { (e, names) -> names.map { "$e|$it" } }.toSet()
                val fresh = all - store.knownBreaches
                if (store.lastBreachCheck > 0 && fresh.isNotEmpty()) {
                    notify(ctx, 2, "New data breach found", fresh.joinToString(", ") { it.substringAfter('|') } + ". Change those passwords.")
                }
                store.knownBreaches = store.knownBreaches + all
                store.lastBreachCheck = System.currentTimeMillis()
            }
        }
        return Result.success()
    }

    companion object {
        private const val WORK = "vanish-run"
        private const val CHANNEL = "vanish"

        fun schedule(context: Context, every: String) {
            val wm = WorkManager.getInstance(context)
            if (every == "off") { wm.cancelUniqueWork(WORK); return }
            val req = PeriodicWorkRequestBuilder<RunWorker>(if (every == "daily") 1L else 7L, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
                .setInitialDelay(1, TimeUnit.HOURS)
                .build()
            wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
        }

        @SuppressLint("MissingPermission") // checked first
        fun notify(context: Context, id: Int, title: String, text: String) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            context.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CHANNEL, "Vanish runs and alerts", NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_vanish)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(id, n)
        }
    }
}
