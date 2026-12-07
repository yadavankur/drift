package app.drift

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Everything Drift knows, in one zip: playlists, hearts, every listener's scores, plays and history,
 * the brave settings, listener names and the music folder. Music files themselves are never included.
 *
 * Uninstalling an app deletes its data, so Drift also keeps one automatic copy a day in
 * Download/Drift, which survives an uninstall and can be restored after reinstalling.
 */
object Backup {
    private const val MANIFEST = "drift-backup.json"
    private const val PREFS = "drift"
    const val AUTO_NAME = "Drift backup (automatic).zip"
    private const val AUTO_DIR = "Download/Drift/"

    /** True when this launch found no Drift data at all (a fresh install or a reinstall). */
    var freshInstall = false

    fun checkFresh(context: Context) {
        freshInstall = !File(context.filesDir, "playlists.json").exists()
    }

    data class Summary(val date: Long, val version: String, val playlists: Int, val listeners: List<String>, val files: Int)

    class BackupError(message: String) : Exception(message)

    fun suggestedName(): String = "Drift backup " + SimpleDateFormat("yyyy-MM-dd HHmm", Locale.US).format(Date()) + ".zip"

    private fun dataFiles(context: Context): List<File> =
        context.filesDir.listFiles { f -> f.isFile && f.name.endsWith(".json") && !f.name.contains(".broken") }?.toList().orEmpty()

    fun write(context: Context, out: OutputStream) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val p = JSONObject()
        prefs.all.forEach { (k, v) ->
            val o = when (v) {
                is String -> JSONObject().put("t", "s").put("v", v)
                is Int -> JSONObject().put("t", "i").put("v", v)
                is Long -> JSONObject().put("t", "l").put("v", v)
                is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
                is Boolean -> JSONObject().put("t", "b").put("v", v)
                is Set<*> -> JSONObject().put("t", "ss").put("v", org.json.JSONArray(v.map { it.toString() }))
                else -> null
            }
            if (o != null) p.put(k, o)
        }
        val files = dataFiles(context)
        val playlists = runCatching {
            JSONObject("{\"a\":" + File(context.filesDir, "playlists.json").readText() + "}").optJSONArray("a")?.length() ?: 0
        }.getOrDefault(0)
        val manifest = JSONObject()
            .put("format", "drift-backup").put("version", 1)
            .put("date", System.currentTimeMillis())
            .put("app", runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "")
            .put("playlists", playlists)
            .put("listeners", org.json.JSONArray(Profiles.names.toList().take(Profiles.LISTENERS)))
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry(MANIFEST)); z.write(manifest.toString(2).toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("prefs.json")); z.write(p.toString(2).toByteArray()); z.closeEntry()
            for (f in files) {
                z.putNextEntry(ZipEntry("files/" + f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
            }
        }
    }

    private fun readZip(input: InputStream): Map<String, ByteArray> {
        val out = HashMap<String, ByteArray>()
        var total = 0L
        ZipInputStream(input).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.isDirectory) continue
                val b = ByteArrayOutputStream()
                z.copyTo(b)
                total += b.size()
                if (total > 100L * 1024 * 1024) throw BackupError("That file is too big to be a Drift backup")
                out[e.name] = b.toByteArray()
            }
        }
        return out
    }

    fun summary(context: Context, uri: Uri): Summary {
        val entries = context.contentResolver.openInputStream(uri)?.use { readZip(it) }
            ?: throw BackupError("Couldn't open that file")
        val m = entries[MANIFEST]?.let { runCatching { JSONObject(String(it)) }.getOrNull() }
        if (m == null || m.optString("format") != "drift-backup") throw BackupError("That isn't a Drift backup")
        val l = m.optJSONArray("listeners")
        return Summary(
            m.optLong("date"), m.optString("app"), m.optInt("playlists"),
            (0 until (l?.length() ?: 0)).map { l!!.getString(it) },
            entries.keys.count { it.startsWith("files/") },
        )
    }

    /** Replaces Drift's data with the backup's. Drift must restart afterwards ([restart]). */
    fun restore(context: Context, uri: Uri) {
        val entries = context.contentResolver.openInputStream(uri)?.use { readZip(it) }
            ?: throw BackupError("Couldn't open that file")
        if (!entries.containsKey(MANIFEST)) throw BackupError("That isn't a Drift backup")
        // Keep a copy of what's here now, just in case.
        runCatching {
            File(context.cacheDir, "before-restore.zip").outputStream().use { write(context, it) }
        }
        val dir = context.filesDir
        dataFiles(context).forEach { it.delete() }
        for ((name, bytes) in entries) {
            if (!name.startsWith("files/")) continue
            val base = name.removePrefix("files/")
            if (base.contains('/') || base.contains("..") || !base.endsWith(".json")) continue
            File(dir, base).writeBytes(bytes)
        }
        entries["prefs.json"]?.let { raw ->
            val p = JSONObject(String(raw))
            val ed = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear()
            p.keys().forEach { k ->
                val o = p.getJSONObject(k)
                when (o.optString("t")) {
                    "s" -> ed.putString(k, o.getString("v"))
                    "i" -> ed.putInt(k, o.getInt("v"))
                    "l" -> ed.putLong(k, o.getLong("v"))
                    "f" -> ed.putFloat(k, o.getDouble("v").toFloat())
                    "b" -> ed.putBoolean(k, o.getBoolean("v"))
                    "ss" -> o.optJSONArray("v")?.let { a -> ed.putStringSet(k, (0 until a.length()).map { a.getString(it) }.toSet()) }
                }
            }
            ed.commit()
        }
    }

    /** Starts Drift afresh so everything reloads from the restored files. */
    fun restart(context: Context) {
        runCatching { context.stopService(Intent(context, PlaybackService::class.java)) }
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)?.component ?: return
        context.startActivity(Intent.makeRestartActivityTask(launch))
        Runtime.getRuntime().exit(0)
    }

    /** Once a day: refresh Download/Drift/Drift backup (automatic).zip. Android 10+ only. */
    fun autoBackup(context: Context) {
        if (Build.VERSION.SDK_INT < 29) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getLong("auto_backup_at", 0L)
        if (System.currentTimeMillis() - last < 20L * 60 * 60 * 1000) return
        if (dataFiles(context).isEmpty()) return
        runCatching {
            val r = context.contentResolver
            val coll = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            // Our own earlier copy, if this install made one.
            val existing = r.query(
                coll, arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
                arrayOf(AUTO_NAME, AUTO_DIR), null,
            )?.use { c -> if (c.moveToFirst()) android.content.ContentUris.withAppendedId(coll, c.getLong(0)) else null }
            val uri = existing ?: r.insert(coll, ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, AUTO_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                put(MediaStore.Downloads.RELATIVE_PATH, AUTO_DIR)
            }) ?: return
            r.openOutputStream(uri, "wt")?.use { write(context, it) }
            prefs.edit().putLong("auto_backup_at", System.currentTimeMillis()).apply()
        }
    }
}
