package app.drift

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.mutableStateOf
import java.util.Calendar

/**
 * Sleep timer (#14) and wake-up (#30), both set from a list's ⋮ options.
 * Sleep: shuffle the list, fade out and stop after the chosen time (or after one song).
 * Wake: at the set time, shuffle the list, fading in from quiet. One wake-up at a time.
 * Plays under either don't count toward scores or play counts, so white noise doesn't teach the shuffle.
 */
object Timers {
    const val ACTION_WAKE = "app.drift.WAKE"
    const val SLEEP_CMD = "drift.SLEEP"
    const val AFTER_SONG = 0
    const val CANCEL = -1

    /** True while a sleep or wake-up queue is playing: nothing is learned or counted. */
    @Volatile var quiet = false

    /** When the sleep timer stops the music (ms), [AFTER_SONG] for "after this song", or null when off. */
    val sleepEnds = mutableStateOf<Long?>(null)

    // ---- Wake-up ----

    enum class Days(val label: String) { ONCE("Once"), DAILY("Every day"), WEEKDAYS("Weekdays") }

    data class Wake(val listId: String, val listName: String, val hour: Int, val minute: Int, val days: Days)

    /** The wake-up that's set, for the UI. */
    val wake = mutableStateOf<Wake?>(null)

    private fun prefs(context: Context) = context.getSharedPreferences("drift", Context.MODE_PRIVATE)

    fun load(context: Context): Wake? {
        val p = prefs(context)
        val id = p.getString("wake_list", null) ?: return null.also { wake.value = null }
        return Wake(
            id, p.getString("wake_name", "") ?: "",
            p.getInt("wake_h", 7), p.getInt("wake_m", 0),
            runCatching { Days.valueOf(p.getString("wake_days", "ONCE")!!) }.getOrDefault(Days.ONCE),
        ).also { wake.value = it }
    }

    /** Sets the one wake-up (moving it from any other list) and schedules it. */
    fun setWake(context: Context, w: Wake) {
        prefs(context).edit()
            .putString("wake_list", w.listId).putString("wake_name", w.listName)
            .putInt("wake_h", w.hour).putInt("wake_m", w.minute).putString("wake_days", w.days.name)
            .apply()
        wake.value = w
        schedule(context)
    }

    fun clearWake(context: Context) {
        prefs(context).edit().remove("wake_list").remove("wake_name").remove("wake_h").remove("wake_m").remove("wake_days").apply()
        wake.value = null
        alarms(context).cancel(wakeIntent(context))
    }

    /** The next time [w] goes off, after [from]. */
    fun nextTime(w: Wake, from: Long = System.currentTimeMillis()): Long {
        val c = Calendar.getInstance().apply {
            timeInMillis = from
            set(Calendar.HOUR_OF_DAY, w.hour); set(Calendar.MINUTE, w.minute)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        if (c.timeInMillis <= from) c.add(Calendar.DAY_OF_YEAR, 1)
        if (w.days == Days.WEEKDAYS) {
            while (c.get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY || c.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY) {
                c.add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return c.timeInMillis
    }

    private fun alarms(context: Context) = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun wakeIntent(context: Context): PendingIntent =
        PendingIntent.getForegroundService(
            context, 30, Intent(context, PlaybackService::class.java).setAction(ACTION_WAKE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** True when Android lets Drift set exact alarms (always, except on Android 12 when it's been turned off). */
    fun canWake(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms(context).canScheduleExactAlarms()

    /** (Re)schedules the wake-up, if one is set. Uses an alarm-clock alarm, so it fires in Doze too. */
    fun schedule(context: Context) {
        val w = load(context) ?: return
        val at = nextTime(w)
        val am = alarms(context)
        val show = PendingIntent.getActivity(
            context, 31, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), wakeIntent(context))
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, wakeIntent(context))
        }
    }

    /** Called when the wake-up has gone off: a one-off is cleared, a repeating one is set for next time. */
    fun fired(context: Context) {
        val w = load(context) ?: return
        if (w.days == Days.ONCE) {
            prefs(context).edit().remove("wake_list").apply()
            wake.value = null
        } else schedule(context)
    }

    fun clock(h: Int, m: Int): String {
        val c = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m) }
        return java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(c.time)
    }
}

/** Restarting the phone clears alarms: set the wake-up again. */
class WakeBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            Timers.schedule(context)
        }
    }
}
