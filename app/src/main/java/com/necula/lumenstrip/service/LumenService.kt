package com.necula.lumenstrip.service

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
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.necula.lumenstrip.LumenApplication
import com.necula.lumenstrip.MainActivity
import com.necula.lumenstrip.R

/**
 * Keeps the app process (and the Bluetooth link, schedule and effects) alive while the
 * app is closed. Shows a small ongoing notification, which Android requires.
 */
class LumenService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        // Keeps the CPU ticking with the screen off so fades and the schedule stay on time.
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lumen:background").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
    private var lastKey: String? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val c = (application as LumenApplication).controller
        when (intent?.action) {
            ACTION_STOP -> {
                c.setBackground(false)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_POWER -> c.setPowerState(!c.power)
            ACTION_NEXT -> c.surpriseOrAny()
            ACTION_MUSIC -> if (c.music.enabled || c.music.hasAccess()) c.music.setOn(!c.music.enabled)
            ACTION_REPOST, ACTION_REFRESH -> {}
        }
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        try {
            ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(), type)
            lastKey = stateKey()
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action != null) LumenTile.refreshAll(this)
        if (loop == null) {
            // keep the notification text/buttons in step with the lights
            loop = scope.launch {
                while (true) {
                    delay(2_000)
                    val k = stateKey()
                    if (k != lastKey) {
                        lastKey = k
                        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
                    }
                }
            }
        }
        // touching the controller makes sure the schedule & reconnect loop are running
        if (c.ble.hasPermissions() && c.ble.isBluetoothOn) c.ble.connectSaved(background = true)
        return START_STICKY
    }

    private var loop: kotlinx.coroutines.Job? = null

    private fun stateKey(): String {
        val c = (application as LumenApplication).controller
        return "${c.nowPlayingName()}|${c.power}|${c.music.enabled}|${c.music.track?.title}|${c.pinNotification}"
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        super.onDestroy()
    }

    private fun pending(code: Int, action: String) = PendingIntent.getService(
        this, code, Intent(this, LumenService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun buildNotification(): Notification {
        val c = (application as LumenApplication).controller
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Background lights", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Keeps your strip schedule and effects running"
                    setShowBadge(false)
                }
            )
            // pinned controls: ranked higher in the shade, still silent
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_PIN, "Pinned light controls", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Light controls kept at the top of your notifications"
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                }
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val music = c.music
        val text = when {
            music.controlling && music.track != null -> "♪ ${music.track!!.title}"
            else -> c.nowPlayingName()
        }
        val pinned = c.pinNotification
        return NotificationCompat.Builder(this, if (pinned) CHANNEL_PIN else CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_lumen)
            .setContentTitle(if (c.power) "NeoLumen · lights on" else "NeoLumen · lights off")
            .setContentText(text)
            .setContentIntent(open)
            .addAction(R.drawable.ic_tile_power, if (c.power) "Turn off" else "Turn on", pending(2, ACTION_POWER))
            .addAction(R.drawable.ic_tile_shuffle, "Next", pending(3, ACTION_NEXT))
            .addAction(R.drawable.ic_tile_music, if (music.enabled) "Music off" else "Music on", pending(4, ACTION_MUSIC))
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setPriority(if (pinned) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_LOW)
            .apply { if (pinned) setDeleteIntent(pending(5, ACTION_REPOST)) }
            .build()
    }

    companion object {
        private const val CHANNEL = "background"
        private const val CHANNEL_PIN = "pinned_controls"
        private const val NOTIF_ID = 7
        const val ACTION_STOP = "com.necula.lumenstrip.STOP"
        const val ACTION_POWER = "com.necula.lumenstrip.POWER"
        const val ACTION_NEXT = "com.necula.lumenstrip.NEXT"
        const val ACTION_MUSIC = "com.necula.lumenstrip.MUSIC"
        const val ACTION_REPOST = "com.necula.lumenstrip.REPOST"
        const val ACTION_REFRESH = "com.necula.lumenstrip.REFRESH"

        /** redraw the notification now (only if background mode is running) */
        fun refresh(ctx: Context) {
            val prefs = ctx.getSharedPreferences("lumen", Context.MODE_PRIVATE)
            if (!prefs.getBoolean("bg", false)) return
            runCatching {
                androidx.core.content.ContextCompat.startForegroundService(ctx, Intent(ctx, LumenService::class.java).setAction(ACTION_REFRESH))
            }
        }
    }
}

/** Starts background mode again after the phone reboots (if it was on). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = context.getSharedPreferences("lumen", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("bg", false)) return
        // creating the controller starts the service
        (context.applicationContext as LumenApplication).controller
    }
}
