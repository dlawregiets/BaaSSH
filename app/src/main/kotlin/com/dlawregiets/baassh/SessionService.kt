package com.dlawregiets.baassh

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/** Keeps the process (and its SSH sessions) alive while the app is backgrounded. */
class SessionService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Open sessions", NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISCONNECT_ALL) {
            onDisconnectAll?.invoke()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val count = intent?.getIntExtra(EXTRA_COUNT, 1)?.coerceAtLeast(1) ?: 1
        startForeground(NOTIFICATION_ID, notification(count))
        return START_STICKY
    }

    private fun notification(count: Int): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                // Reuse the live task instead of stacking another activity, which
                // would build a second container and hide the running sessions.
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val disconnect = PendingIntent.getService(
            this,
            1,
            Intent(this, SessionService::class.java).setAction(ACTION_DISCONNECT_ALL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_baassh)
            // Dark badge behind the sheep glyph. Shades that show the app icon
            // instead (Android 16, One UI) use the adaptive mipmap/ic_launcher;
            // a legacy square PNG there renders as a square inside a white circle.
            .setColor(0xFF05070B.toInt())
            .setContentTitle(if (count == 1) "1 SSH session connected" else "$count SSH sessions connected")
            .setContentText("BaaSSH keeps sessions alive in the background.")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Disconnect all",
                disconnect,
            )
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "baassh.sessions"
        private const val NOTIFICATION_ID = 1
        private const val EXTRA_COUNT = "count"
        private const val ACTION_DISCONNECT_ALL = "com.dlawregiets.baassh.action.DISCONNECT_ALL"

        /** Set by AppContainer; invoked from the notification action. */
        var onDisconnectAll: (() -> Unit)? = null

        fun start(context: Context, count: Int) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, SessionService::class.java).putExtra(EXTRA_COUNT, count),
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, SessionService::class.java))
        }
    }
}
