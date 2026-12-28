package top.mccampfire.app.friends

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import top.mccampfire.app.CampfireApp
import top.mccampfire.app.MainActivity
import top.mccampfire.app.R
import top.mccampfire.app.data.LocaleHelper

/** Foreground service that keeps the connection for messages while the app is in the background. */
class MessageService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watcher: Job? = null

    private val friends: FriendCenter get() = (application as CampfireApp).container.friends

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            ServiceCompat.startForeground(
                this,
                NotificationId,
                build(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
            )
        } catch (_: IllegalStateException) {
            stopSelf()
            return START_NOT_STICKY
        }
        friends.setBackground(true)
        if (watcher == null) {
            watcher = scope.launch {
                friends.backgroundWanted.first { it == false }
                ServiceCompat.stopForeground(this@MessageService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        friends.setBackground(false)
        super.onDestroy()
    }

    private fun build(): Notification {
        val text = LocaleHelper.wrap(this, (application as CampfireApp).container.settings.settings.value.language)
        val open = PendingIntent.getActivity(
            this,
            3,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, ChannelId)
            .setSmallIcon(R.drawable.ic_stat_campfire)
            .setContentTitle(text.getString(R.string.friends_service_title))
            .setContentText(text.getString(R.string.friends_service_sub))
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val NotificationId = 1002
        const val ChannelId = "messages.service"

        /** Creates the notification channel of the service. */
        fun createChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val channel = NotificationChannel(ChannelId, context.getString(R.string.friends_background), NotificationManager.IMPORTANCE_MIN)
            channel.description = context.getString(R.string.friends_service_channel_sub)
            channel.setShowBadge(false)
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }

        /** Starts the service where the system allows it. */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, MessageService::class.java))
            } catch (_: IllegalStateException) {
            }
        }
    }
}

/** Checks for messages, or the connection of [MessageService], at intervals in the background. */
class MessageAlarm : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val friends = (context.applicationContext as CampfireApp).container.friends
        val result = goAsync()
        friends.onAlarm { result.finish() }
    }

    companion object {
        private fun alarm(context: Context) = PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, MessageAlarm::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        fun cancel(context: Context) {
            context.getSystemService(AlarmManager::class.java)?.cancel(alarm(context))
        }

        /** Schedules the next check. */
        fun schedule(context: Context, delayMillis: Long) {
            context.getSystemService(AlarmManager::class.java)
                ?.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + delayMillis, alarm(context))
        }
    }
}
