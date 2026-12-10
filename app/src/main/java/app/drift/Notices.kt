package app.drift

import java.text.DateFormat
import java.util.Date

/**
 * Words for "Drift is serving or streaming" (#63), kept free of Android so they can be unit tested.
 * The launcher icon is deliberately left alone: switching activity-aliases makes launchers flicker,
 * drop the home-screen shortcut or restart, so the notification shade carries this instead.
 */
object Notices {
    /**
     * A server song's line under the title: "☁ Home server · Artist (Album)". [folder] is the
     * server song's folder ("☁ <server>/"); a "/☁ <server>/" fallback already in [line] isn't repeated.
     */
    fun serverLine(line: String, folder: String): String {
        val tag = folder.trim().trimEnd('/').trim()
        if (tag.isEmpty()) return line
        val rest = line.replace("/$tag/", "").trim().replace(Regex("\\s{2,}"), " ")
        return if (rest.isEmpty()) tag else "$tag · $rest"
    }

    /** "No one listening yet", "1 device listening", "3 devices listening". */
    fun listening(devices: Int): String = when {
        devices <= 0 -> "No one listening yet"
        devices == 1 -> "1 device listening"
        else -> "$devices devices listening"
    }

    /** The 6-digit code in two easy halves: "123 456". */
    fun code(code: String): String = code.chunked(3).joinToString(" ")

    fun stopsAt(until: Long): String = "Stops at " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(until))

    /** Collapsed notification line. */
    fun shareShort(url: String, code: String): String = "$url  ·  code ${code(code)}"

    /** Expanded notification: address, code, who's listening, when it stops. */
    fun shareLong(url: String, code: String, devices: Int, until: Long): String =
        listOf(url, "Code ${code(code)}", listening(devices), stopsAt(until)).joinToString("\n")
}
