package app.drift

import java.text.DateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale

/** "Today", "Yesterday", "Monday", "3 Dec", or "Earlier" when no time is known. */
fun historyGroup(at: Long?): String {
    if (at == null) return "Earlier"
    val d = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
    val diff = ChronoUnit.DAYS.between(d, LocalDate.now())
    return when {
        diff <= 0L -> "Today"
        diff == 1L -> "Yesterday"
        diff < 7L -> d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
        else -> d.format(DateTimeFormatter.ofPattern("d MMM"))
    }
}

/** "7:47 am" in the phone's own time format. */
fun clockTime(at: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at))
