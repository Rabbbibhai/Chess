package com.saucyfy.app

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

object CallPrefs {
    fun bg(ctx: Context): Boolean =
        ctx.getSharedPreferences("elog_calls", Context.MODE_PRIVATE).getBoolean("bg", false)

    fun set(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences("elog_calls", Context.MODE_PRIVATE).edit().putBoolean("bg", on).apply()
    }
}

object CallNotifications {
    const val CH_CALLS = "calls"
    const val CH_LISTEN = "listen"
    const val ID_INCOMING = 4201
    const val ID_LISTEN = 4202
    const val ACTION_DECLINE = "com.saucyfy.app.DECLINE"
    const val ACTION_STOP = "com.saucyfy.app.STOP_LISTENING"

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val calls = NotificationChannel(CH_CALLS, "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Rings when a friend calls you"
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIC)
                    .build()
            )
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 700, 500, 700)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val listen = NotificationChannel(CH_LISTEN, "Listening for calls", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Small notification that lets Elog receive calls while closed"
        }
        nm.createNotificationChannel(calls)
        nm.createNotificationChannel(listen)
    }

    private fun flags() = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    @SuppressLint("MissingPermission")
    fun showIncoming(ctx: Context, info: CallCenter.Info) {
        ensureChannels(ctx)
        fun open(key: String, code: Int): PendingIntent = PendingIntent.getActivity(
            ctx, code,
            Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(key, info.callId),
            flags()
        )
        val decline = PendingIntent.getBroadcast(
            ctx, 3,
            Intent(ctx, CallActionReceiver::class.java).setAction(ACTION_DECLINE).putExtra("call_id", info.callId),
            flags()
        )
        val ring = open("call_ring", 1)
        val n = NotificationCompat.Builder(ctx, CH_CALLS)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(info.name)
            .setContentText(if (info.video) "Incoming video call" else "Incoming voice call")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(ring, true)
            .setContentIntent(ring)
            .addAction(0, "Decline", decline)
            .addAction(0, "Accept", open("call_accept", 2))
            .setTimeoutAfter(45_000)
            .build()
        n.flags = n.flags or Notification.FLAG_INSISTENT
        val nmc = NotificationManagerCompat.from(ctx)
        if (nmc.areNotificationsEnabled()) nmc.notify(ID_INCOMING, n)
    }

    fun cancelIncoming(ctx: Context) {
        NotificationManagerCompat.from(ctx).cancel(ID_INCOMING)
    }

    fun listening(ctx: Context): Notification {
        ensureChannels(ctx)
        val open = PendingIntent.getActivity(
            ctx, 5, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), flags()
        )
        val stop = PendingIntent.getBroadcast(
            ctx, 6, Intent(ctx, CallActionReceiver::class.java).setAction(ACTION_STOP), flags()
        )
        return NotificationCompat.Builder(ctx, CH_LISTEN)
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle("Elog can receive calls")
            .setContentText("Tap to open. Turn off in Profile or here.")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "Turn off", stop)
            .build()
    }
}

/** Optional always-on listener: a small foreground notification keeps Elog checking for calls. */
class CallService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ServiceCompat.startForeground(
            this,
            CallNotifications.ID_LISTEN,
            CallNotifications.listening(this),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        CallCenter.init(applicationContext)
        CallCenter.serviceRunning = true
        CallCenter.startListening()
        return START_STICKY
    }

    override fun onDestroy() {
        CallCenter.serviceRunning = false
        if (!CallCenter.appVisible) CallCenter.stopListening()
        super.onDestroy()
    }

    companion object {
        fun start(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, CallService::class.java))
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, CallService::class.java))
        }
    }
}

class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        CallCenter.init(context.applicationContext)
        when (intent.action) {
            CallNotifications.ACTION_DECLINE -> {
                val id = intent.getStringExtra("call_id") ?: return
                CallCenter.declineById(id)
            }
            CallNotifications.ACTION_STOP -> {
                CallPrefs.set(context, false)
                CallService.stop(context)
            }
        }
    }
}
