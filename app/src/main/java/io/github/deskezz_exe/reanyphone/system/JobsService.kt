package io.github.deskezz_exe.reanyphone.system

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.deskezz_exe.reanyphone.MainActivity
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.ReAnyPhoneApp
import io.github.deskezz_exe.reanyphone.setup.AppLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps the app alive while [BackgroundJobs] work, and shows them in a notification. */
class JobsService : Service() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ReAnyPhone:jobs")
    }
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("InlinedApi", "WakelockTimeout") // Released as soon as the last job ends.
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.jobs_channel), NotificationManager.IMPORTANCE_LOW),
        )
        ServiceCompat.startForeground(this, ID, notification(null), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (!watching) {
            watching = true
            if (!wakeLock.isHeld) wakeLock.acquire()
            scope.launch {
                (application as ReAnyPhoneApp).jobs.jobs.collect { jobs ->
                    if (jobs.isEmpty()) {
                        finish()
                    } else {
                        notifications.notify(ID, notification(jobs.values.first()))
                        // Android drops notifications that are updated more often.
                        delay(1_000)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun finish() {
        scope.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Android 15+ limits how long such a service may run per day; the jobs go on while the app is open. */
    override fun onTimeout(startId: Int, fgsType: Int) = finish()

    override fun onDestroy() {
        scope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    private fun notification(job: JobInfo?) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_notify)
        .setContentTitle(job?.title ?: getString(R.string.jobs_channel))
        .setProgress(100, ((job?.fraction ?: 0f) * 100).toInt(), job?.fraction == null)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .setContentIntent(
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()

    companion object {
        private const val CHANNEL = "jobs"
        private const val ID = 3

        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, JobsService::class.java))
    }
}
