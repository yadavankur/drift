package app.drift

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.compose.ui.graphics.toArgb

/**
 * Keeps sharing running with the screen off, and shows that it's on (#63): a notification with its
 * own Wi-Fi icon, the address, the code, how many devices are listening, when it stops, and Stop.
 * Stops by itself at the chosen time or when Wi-Fi goes.
 */
class ShareService : Service() {
    private val handler = Handler(Looper.getMainLooper())

    private val watch = object : Runnable {
        override fun run() {
            val st = ShareServer.state.value
            val onWifi = ShareServer.wifiAddress(this@ShareService) != null
            if (st == null || System.currentTimeMillis() > st.until || !onWifi || !Features.shareOn(this@ShareService)) {
                ShareServer.stop()
                stopSelf()
                return
            }
            // Keep "how many are listening" fresh; only re-posted when something changed.
            refresh(st)
            handler.postDelayed(this, 15_000L)
        }
    }

    private var shown = ""

    private fun build(st: ShareServer.State, devices: Int): Notification {
        val stop = PendingIntent.getService(this, 1, Intent(this, ShareService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_share_wifi)
            .setContentTitle("Sharing your music on Wi-Fi")
            .setContentText(Notices.shareShort(st.url, st.code))
            .setSubText(Notices.listening(devices))
            .setStyle(Notification.BigTextStyle().bigText(Notices.shareLong(st.url, st.code, devices, st.until)))
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Stop sharing", stop).build())
        // The skin's main highlight, read outside Compose; Drift's own orange if anything is off.
        runCatching { b.setColor(SkinStore.current.value.colors.accent.toArgb()) }
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        return b.build()
    }

    /** Updates the notification when the listener count changes. Quiet if notifications are off. */
    private fun refresh(st: ShareServer.State) {
        runCatching {
            val devices = ShareServer.listeners()
            val key = "${st.url}|${st.code}|$devices|${st.until}"
            if (key == shown) return
            val nm = getSystemService(NotificationManager::class.java) ?: return
            if (!nm.areNotificationsEnabled()) return
            nm.notify(ID, build(st, devices))
            shown = key
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            ShareServer.stop()
            stopSelf()
            return START_NOT_STICKY
        }
        val st = ShareServer.state.value ?: run { stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Sharing on Wi-Fi", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shows while other devices can listen to this phone's music"
            setShowBadge(false)
        })
        val devices = runCatching { ShareServer.listeners() }.getOrDefault(0)
        val n = build(st, devices)
        shown = "${st.url}|${st.code}|$devices|${st.until}"
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(ID, n)
        handler.removeCallbacks(watch)
        handler.post(watch)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(watch)
        ShareServer.stop()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "share"
        private const val ID = 45
        private const val ACTION_STOP = "app.drift.SHARE_STOP"

        /** Starts sharing for [minutes]; returns a reason when it can't. */
        fun start(context: Context, minutes: Int): String? {
            ShareServer.start(context, minutes)?.let { return it }
            context.startForegroundService(Intent(context, ShareService::class.java))
            return null
        }

        fun stop(context: Context) {
            ShareServer.stop()
            context.stopService(Intent(context, ShareService::class.java))
        }
    }
}
