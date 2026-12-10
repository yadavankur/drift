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

/**
 * Keeps sharing running with the screen off, and shows that it's on: a notification with the
 * address, the code and a Stop button. Stops by itself at the chosen time or when Wi-Fi goes.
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
            handler.postDelayed(this, 30_000L)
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
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Sharing on Wi-Fi", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1, Intent(this, ShareService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_tab_lists)
            .setContentTitle("Sharing your music · code ${st.code}")
            .setContentText(st.url)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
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
