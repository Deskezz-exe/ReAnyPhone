package io.github.deskezz_exe.reanyphone.install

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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps the installation going while the app is in the background and shows it as a notification. */
class InstallService : Service() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ReAnyPhone:install")
    }
    private var installation: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("InlinedApi") // ServiceCompat ignores the type where Android does not know it.
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            finish()
            return START_NOT_STICKY
        }
        createChannel()
        ServiceCompat.startForeground(
            this,
            PROGRESS_ID,
            progressNotification(null),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        if (installation == null) installation = scope.launch { install() }
        return START_NOT_STICKY
    }

    @SuppressLint("WakelockTimeout") // Held only while installing; released in onDestroy at the latest.
    private suspend fun install() {
        val app = application as ReAnyPhoneApp
        val selection = app.selections.load()
        if (selection == null) {
            finish()
            return
        }
        val installer = app.installer
        wakeLock.acquire()
        notifications.cancel(RESULT_ID)
        val progress = scope.launch {
            installer.state.collect { state ->
                if (state is InstallState.Running) {
                    notifications.notify(PROGRESS_ID, progressNotification(state.progress))
                    // Android drops notifications that are updated more often.
                    delay(NOTIFICATION_INTERVAL_MS)
                }
            }
        }
        installer.install(selection)
        progress.cancel()
        showResult(installer.state.value)
        finish()
    }

    private fun finish() {
        scope.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Android 15+ limits how long such a service may run per day. The work done so far is kept. */
    override fun onTimeout(startId: Int, fgsType: Int) = finish()

    override fun onDestroy() {
        scope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    private fun createChannel() = notifications.createNotificationChannel(
        NotificationChannel(CHANNEL, getString(R.string.install_channel), NotificationManager.IMPORTANCE_LOW),
    )

    private fun progressNotification(progress: InstallProgress?) = notification()
        .setContentTitle(getString(R.string.install_notification_title))
        .setContentText(
            when {
                progress == null -> null
                progress.waitingForNetwork -> getString(R.string.install_waiting_for_network)
                else -> progress.steps.firstOrNull { it.status == StepStatus.Running }?.let { step ->
                    getString(step.label.text, step.label.argument)
                }
            },
        )
        .setProgress(100, ((progress?.fraction ?: 0f) * 100).toInt(), progress == null)
        .setOngoing(true)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .build()

    private fun showResult(state: InstallState) {
        val title = when (state) {
            InstallState.Installed -> R.string.install_done_title
            is InstallState.Failed -> R.string.install_failed_title
            else -> return
        }
        notifications.notify(RESULT_ID, notification().setContentTitle(getString(title)).setAutoCancel(true).build())
    }

    private fun notification() = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_notify)
        .setOnlyAlertOnce(true)
        .setContentIntent(
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            ),
        )

    companion object {
        private const val CHANNEL = "install"
        private const val PROGRESS_ID = 1
        private const val RESULT_ID = 2
        private const val NOTIFICATION_INTERVAL_MS = 1_000L
        private const val ACTION_STOP = "stop"

        /** Starts the installation or goes on with an interrupted one. Call while the app is visible. */
        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, InstallService::class.java))

        fun stop(context: Context) {
            context.startService(Intent(context, InstallService::class.java).setAction(ACTION_STOP))
        }
    }
}
