package io.github.deskezz_exe.reanyphone.agent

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
import kotlinx.coroutines.launch

/**
 * Keeps the agent running while the user is in another app or the screen is off: its work must not stop
 * halfway. Shown as a notification with a button that stops the agent.
 */
class AgentService : Service() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ReAnyPhone:agent")
    }
    private var server: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("InlinedApi", "WakelockTimeout") // Held while the agent runs; released in onDestroy.
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            finish()
            return START_NOT_STICKY
        }
        val app = application as ReAnyPhoneApp
        val selection = app.selections.load()
        if (selection == null) {
            finish()
            return START_NOT_STICKY
        }
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.agent_channel), NotificationManager.IMPORTANCE_LOW),
        )
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification(selection.agent.title),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        // A restart picks up changed settings, such as access to the phone's files.
        if (intent?.action == ACTION_RESTART) server?.cancel()
        if (server?.isActive != true) {
            if (!wakeLock.isHeld) wakeLock.acquire()
            server = scope.launch {
                app.agentServer.run(selection)
                finish()
            }
        }
        return START_NOT_STICKY
    }

    private fun finish() {
        scope.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    private fun notification(agent: String) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_notify)
        .setContentTitle(getString(R.string.agent_notification_title, agent))
        .setContentText(getString(R.string.agent_notification_text))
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
        .addAction(
            0,
            getString(R.string.agent_stop),
            PendingIntent.getService(
                this,
                1,
                Intent(this, AgentService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()

    companion object {
        private const val CHANNEL = "agent"
        private const val NOTIFICATION_ID = 10
        private const val ACTION_STOP = "stop"
        private const val ACTION_RESTART = "restart"

        /** Starts the agent if it is not running. Call while the app is visible. */
        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, AgentService::class.java))

        /** Stops the running agent and starts it again with the current settings. Call while the app is visible. */
        fun restart(context: Context) = ContextCompat.startForegroundService(
            context,
            Intent(context, AgentService::class.java).setAction(ACTION_RESTART),
        )

        fun stop(context: Context) {
            context.startService(Intent(context, AgentService::class.java).setAction(ACTION_STOP))
        }
    }
}
