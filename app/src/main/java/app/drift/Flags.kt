package app.drift

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONArray
import java.io.File

/**
 * Songs flagged to deal with later (#54), e.g. to trim. A flag changes nothing about how a song
 * plays or scores. Shared by every listener (a song that needs trimming needs it for everyone).
 */
object Flags {
    private var keys: MutableList<String>? = null
    /** Bumps on every change, so screens can recompose. */
    val version = mutableIntStateOf(0)

    private fun file(context: Context) = File(context.filesDir, "flags.json")

    private fun all(context: Context): MutableList<String> = keys ?: runCatching {
        val a = JSONArray(file(context).readText())
        MutableList(a.length()) { a.getString(it) }
    }.getOrElse { mutableListOf() }.also { keys = it }

    fun isFlagged(context: Context, key: String) = key in all(context)

    /** Newest flag first. */
    fun list(context: Context): List<String> = all(context).toList()

    /** Flags or unflags; returns true when the song is now flagged. */
    fun toggle(context: Context, key: String): Boolean {
        val l = all(context)
        val now = if (key in l) { l.remove(key); false } else { l.add(0, key); true }
        runCatching {
            val f = file(context)
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(JSONArray(l).toString())
            tmp.renameTo(f)
        }
        version.intValue++
        return now
    }

    /** A song's fingerprint changed (rename, trim): keep its flag. */
    fun renameKey(context: Context, old: String, new: String) {
        val l = all(context)
        val i = l.indexOf(old)
        if (i >= 0) {
            l[i] = new
            runCatching { file(context).writeText(JSONArray(l).toString()) }
            version.intValue++
        }
    }
}
