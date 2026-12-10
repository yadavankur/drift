package app.drift

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.ImageBitmap
import java.io.File

/**
 * Each listener's skin (#24): one per profile in filesDir/skins/p0, p1, p2.driftskin, always
 * Drift's own clean copy. Loading a new one replaces it. Guest shows the first listener's and
 * can't load one. A missing or broken file means Drift's own look, never a crash.
 */
object SkinStore {
    /** The skin of whoever is listening. */
    val current = mutableStateOf(Skin.Base)
    /** A skin being tried out (not saved until Keep). */
    val preview = mutableStateOf<Skin?>(null)
    private val currentArt = mutableStateOf<Map<String, ImageBitmap>>(emptyMap())
    private val previewArt = mutableStateOf<Map<String, ImageBitmap>>(emptyMap())
    private var previewPngs: Map<String, ByteArray> = emptyMap()
    /** A message to show once (a skin couldn't be loaded, or closed Drift). */
    val notice = mutableStateOf<String?>(null)
    /** Set by the listener sheet; [SkinHost] opens the file picker. */
    val request = mutableStateOf<Request?>(null)

    enum class Request { Load, Save }

    private const val PREFS = "drift"
    /** Set while a skin is on screen and cleared once it's been fine for a few seconds or Drift stops. */
    private const val GUARD = "skin_guard"
    private const val GUARD_PREVIEW = 99
    private var loaded = false

    /** The skin file a profile uses (Guest uses the first listener's). */
    fun slot(profile: Int = Profiles.current.intValue): Int = if (profile == Profiles.GUEST) 0 else profile

    private fun dir(context: Context) = File(context.filesDir, "skins")
    fun file(context: Context, slot: Int) = File(dir(context), "p$slot.driftskin")

    /** Every stored skin file, for backups. */
    fun files(context: Context): List<File> =
        (0 until Profiles.LISTENERS).map { file(context, it) }.filter { it.isFile }

    /** Today's seasonal look (#59), if a festival is on; picked once when Drift starts. */
    val seasonal = mutableStateOf<Skin?>(null)
    /** Whether this listener wants seasonal looks (Guest follows the first listener). */
    val seasonalOn = mutableStateOf(true)
    var festival: Festival? = null
        private set

    /** The shown skin: what's being tried, the listener's own, a seasonal look, or Drift's. */
    fun shown(): Skin = preview.value
        ?: current.value.takeIf { it != Skin.Base }
        ?: seasonal.value?.takeIf { seasonalOn.value }
        ?: Skin.Base

    /** A built-in seasonal look: Drift's colours with the festival's shapes. */
    fun seasonalSkin(context: Context, f: Festival): Skin? = try {
        val bytes = context.assets.open("seasonal/${f.id}.json").use { SafeZip.readCapped(it, 64 * 1024) }
        (SkinFile.read(bytes) as? SkinFile.Result.Ok)?.let { Skin.Base.copy(name = "${f.emoji} ${f.title}", decor = it.skin.decor, emblem = f.emoji) }
    } catch (e: Throwable) {
        null
    }

    fun setSeasonal(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("seasonal_p${slot()}", on).apply()
        seasonalOn.value = on
    }

    /** The shown skin's decoded pictures. */
    fun shownArt(): Map<String, ImageBitmap> = if (preview.value != null) previewArt.value else currentArt.value

    /** Checks a skin file's bytes and decodes its pictures ([encode] re-saves them as Drift's own PNGs). */
    fun prepare(bytes: ByteArray, encode: Boolean = true): Pair<PreparedSkin?, String?> =
        when (val r = SkinFile.read(bytes)) {
            is SkinFile.Result.Bad -> null to r.message
            is SkinFile.Result.Ok -> try {
                SkinArt.prepare(r, encode) to null
            } catch (e: Throwable) {
                null to "That skin's images couldn't be read"
            }
        }

    /** Starts trying a skin: it shows everywhere until Keep or Undo. */
    fun startPreview(p: PreparedSkin) {
        previewArt.value = p.art
        previewPngs = p.pngs
        preview.value = p.skin
    }

    fun undo() {
        preview.value = null
        previewArt.value = emptyMap()
        previewPngs = emptyMap()
    }

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        val app = context.applicationContext
        Profiles.init(app)
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val guard = prefs.getInt(GUARD, -1)
        if (guard >= 0) {
            // Drift stopped unexpectedly while a skin was on screen: play safe.
            prefs.edit().remove(GUARD).commit()
            if (guard == GUARD_PREVIEW) {
                notice.value = "Drift closed while trying a skin, so it wasn't kept."
            } else {
                setAside(app, guard)
                notice.value = "Drift closed unexpectedly with your skin on, so it's back to Drift's own look."
            }
        }
        // Seasonal look: decided once per start (overlapping festivals: one at random).
        festival = runCatching { Seasonal.pick(java.time.LocalDate.now()) }.getOrNull()
        seasonal.value = festival?.let { seasonalSkin(app, it) }
        reload(app)
        Profiles.addListener { reload(app) }
        // Say so once per festival a year, if it's what's showing.
        val f = festival
        if (f != null && notice.value == null && shown() == seasonal.value) {
            val key = "${f.id}-${java.time.LocalDate.now().year}"
            if (prefs.getString("seasonal_seen", null) != key) {
                prefs.edit().putString("seasonal_seen", key).apply()
                notice.value = "${f.emoji} ${f.title} look is on for a few days. Turn it off any time: tap your circle, then Seasonal looks."
            }
        }
    }

    fun reload(context: Context) {
        undo()
        seasonalOn.value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("seasonal_p${slot()}", true)
        val p = load(context, slot())
        currentArt.value = p?.art.orEmpty()
        current.value = p?.skin ?: Skin.Base
    }

    /** The stored skin, checked again like any file (it could have been changed or damaged). */
    private fun load(context: Context, slot: Int): PreparedSkin? {
        val f = file(context, slot)
        if (!f.isFile) return null
        val p = try {
            prepare(SafeZip.readCapped(f.inputStream(), SkinFile.LIMITS.maxInput), encode = false).first
        } catch (e: Throwable) {
            null
        }
        if (p == null) {
            setAside(context, slot)
            notice.value = "Your skin couldn't be loaded, so Drift is showing its own look."
        }
        return p
    }

    /** Moves a skin that went wrong out of the way (kept, just in case, but never loaded). */
    private fun setAside(context: Context, slot: Int) {
        val f = file(context, slot)
        if (f.isFile) runCatching { f.renameTo(File(f.parentFile, f.name + ".bad")) }
    }

    /** Reads and checks a picked file. Nothing is kept yet. */
    fun check(context: Context, uri: Uri): Pair<PreparedSkin?, String?> {
        val bytes = context.contentResolver.openInputStream(uri)?.use { SafeZip.readCapped(it, SkinFile.LIMITS.maxInput) }
            ?: return null to "Couldn't open that file"
        return prepare(bytes)
    }

    /** Keeps the skin being tried as this listener's skin, replacing the old one. */
    fun keep(context: Context) {
        val s = preview.value ?: return
        val art = previewArt.value
        val pngs = previewPngs
        undo()
        if (Profiles.isGuest()) return
        val f = file(context, slot())
        runCatching {
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeBytes(SkinFile.canonical(s, pngs))
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            currentArt.value = art
            current.value = s
        }.onFailure { notice.value = "Couldn't save the skin: ${it.message}" }
    }

    /** Back to Drift's own look for this listener. */
    fun reset(context: Context) {
        undo()
        if (Profiles.isGuest()) return
        runCatching { file(context, slot()).delete() }
        currentArt.value = emptyMap()
        current.value = Skin.Base
    }

    /** While a skin other than Drift's is on screen, remember that, in case it takes Drift down. */
    fun guard(context: Context, on: Boolean) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Only skins from files can go wrong; Drift's built-in seasonal looks don't count.
        val custom = preview.value != null || current.value != Skin.Base
        if (on && custom) {
            prefs.edit().putInt(GUARD, if (preview.value != null) GUARD_PREVIEW else slot()).commit()
        } else if (prefs.contains(GUARD)) {
            prefs.edit().remove(GUARD).apply()
        }
    }

    /** The listener's skin as a file to share: Drift's stored clean copy (with pictures), or Drift's own look. */
    fun currentFileBytes(context: Context): ByteArray {
        val f = file(context, slot())
        if (current.value != Skin.Base && f.isFile) return f.readBytes()
        return SkinFile.canonical(current.value)
    }

    /** A file name for saving the current skin: letters, digits, spaces, "." "_" "-" only. */
    fun fileName(): String {
        val n = current.value.name.filter { it.isLetterOrDigit() || it == ' ' || it == '.' || it == '_' || it == '-' }.trim()
        return (n.ifEmpty { "Skin" }) + ".driftskin"
    }
}

/**
 * Skin file picker, save, checks and the "Keep this skin?" bar. Lives at the top of the app
 * (so the pickers survive the sheet closing) and always draws in Drift's own look.
 */
@Composable
fun SkinHost() {
    val context = LocalContext.current
    var problem by remember { mutableStateOf<String?>(null) }
    var noted by remember { mutableStateOf<PreparedSkin?>(null) }

    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val (p, why) = try {
                SkinStore.check(context, uri)
            } catch (e: Throwable) {
                null to (e.message ?: "Couldn't read that file")
            }
            when {
                p == null -> problem = why ?: "That file can't be used as a skin"
                p.notes.isEmpty() -> SkinStore.startPreview(p)
                else -> noted = p
            }
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(SkinStore.currentFileBytes(context)) }
            }.onFailure { problem = "Couldn't save the skin: ${it.message}" }
        }
    }
    val request = SkinStore.request.value
    LaunchedEffect(request) {
        when (request) {
            SkinStore.Request.Load -> runCatching { load.launch(arrayOf("*/*")) }
            SkinStore.Request.Save -> runCatching { save.launch(SkinStore.fileName()) }
            null -> {}
        }
        SkinStore.request.value = null
    }

    // Crash guard: a skin that's been on screen for a few seconds is fine.
    val shown = SkinStore.shown()
    LaunchedEffect(shown) {
        SkinStore.guard(context, on = true)
        kotlinx.coroutines.delay(5_000)
        SkinStore.guard(context, on = false)
    }

    DriftTheme(Skin.Base) {
        problem?.let { msg ->
            AlertDialog(
                onDismissRequest = { problem = null },
                containerColor = Deep,
                title = { Text("Can't use that skin", color = TextHi) },
                text = { Text(msg, color = Mist) },
                confirmButton = { TextButton(onClick = { problem = null }) { Text("OK", color = Coral) } },
            )
        }
        noted?.let { r ->
            AlertDialog(
                onDismissRequest = { noted = null },
                containerColor = Deep,
                title = { Text("Try “${r.skin.name}”?", color = TextHi) },
                text = {
                    Column {
                        Text("A few things were changed to keep Drift readable:", color = Mist)
                        Spacer(Modifier.height(8.dp))
                        r.notes.take(8).forEach { Text("• $it", color = TextHi, style = MaterialTheme.typography.bodySmall) }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { SkinStore.startPreview(r); noted = null }) {
                        Text("Try it", color = Coral, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = { TextButton(onClick = { noted = null }) { Text("Cancel", color = Mist) } },
            )
        }
        SkinStore.notice.value?.let { msg ->
            AlertDialog(
                onDismissRequest = { SkinStore.notice.value = null },
                containerColor = Deep,
                title = { Text("Skin", color = TextHi) },
                text = { Text(msg, color = Mist) },
                confirmButton = { TextButton(onClick = { SkinStore.notice.value = null }) { Text("OK", color = Coral) } },
            )
        }
        SkinStore.preview.value?.let { s ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                Row(
                    Modifier
                        .navigationBarsPadding()
                        .padding(12.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(Deep)
                        .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Trying “${s.name}”",
                        color = TextHi,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { SkinStore.undo() }) { Text("Undo", color = Mist) }
                    TextButton(onClick = { SkinStore.keep(context) }) { Text("Keep", color = Coral, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}
