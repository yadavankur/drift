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

    /** The shown skin: what's being tried, or the listener's own. */
    fun shown(): Skin = preview.value ?: current.value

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
        reload(app)
        Profiles.addListener { reload(app) }
    }

    fun reload(context: Context) {
        preview.value = null
        current.value = load(context, slot())
    }

    private fun load(context: Context, slot: Int): Skin {
        val f = file(context, slot)
        if (!f.isFile) return Skin.Base
        val r = try {
            SkinFile.read(SafeZip.readCapped(f.inputStream(), SkinFile.LIMITS.maxInput))
        } catch (e: Throwable) {
            SkinFile.Result.Bad("")
        }
        return when (r) {
            is SkinFile.Result.Ok -> r.skin
            is SkinFile.Result.Bad -> {
                setAside(context, slot)
                notice.value = "Your skin couldn't be loaded, so Drift is showing its own look."
                Skin.Base
            }
        }
    }

    /** Moves a skin that went wrong out of the way (kept, just in case, but never loaded). */
    private fun setAside(context: Context, slot: Int) {
        val f = file(context, slot)
        if (f.isFile) runCatching { f.renameTo(File(f.parentFile, f.name + ".bad")) }
    }

    /** Reads and checks a picked file. Nothing is kept yet. */
    fun check(context: Context, uri: Uri): SkinFile.Result {
        val bytes = context.contentResolver.openInputStream(uri)?.use { SafeZip.readCapped(it, SkinFile.LIMITS.maxInput) }
            ?: return SkinFile.Result.Bad("Couldn't open that file")
        return SkinFile.read(bytes)
    }

    /** Keeps the skin being tried as this listener's skin, replacing the old one. */
    fun keep(context: Context) {
        val s = preview.value ?: return
        preview.value = null
        if (Profiles.isGuest()) return
        val f = file(context, slot())
        runCatching {
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeBytes(SkinFile.canonical(s))
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            current.value = s
        }.onFailure { notice.value = "Couldn't save the skin: ${it.message}" }
    }

    /** Back to Drift's own look for this listener. */
    fun reset(context: Context) {
        preview.value = null
        if (Profiles.isGuest()) return
        runCatching { file(context, slot()).delete() }
        current.value = Skin.Base
    }

    /** While a skin other than Drift's is on screen, remember that, in case it takes Drift down. */
    fun guard(context: Context, on: Boolean) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val custom = shown() != Skin.Base
        if (on && custom) {
            prefs.edit().putInt(GUARD, if (preview.value != null) GUARD_PREVIEW else slot()).commit()
        } else if (prefs.contains(GUARD)) {
            prefs.edit().remove(GUARD).apply()
        }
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
    var noted by remember { mutableStateOf<SkinFile.Result.Ok?>(null) }

    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val r = try {
                SkinStore.check(context, uri)
            } catch (e: Throwable) {
                SkinFile.Result.Bad(e.message ?: "Couldn't read that file")
            }
            when (r) {
                is SkinFile.Result.Bad -> problem = r.message
                is SkinFile.Result.Ok -> if (r.notes.isEmpty()) SkinStore.preview.value = r.skin else noted = r
            }
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(SkinFile.canonical(SkinStore.current.value)) }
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
                    TextButton(onClick = { SkinStore.preview.value = r.skin; noted = null }) {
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
                    TextButton(onClick = { SkinStore.preview.value = null }) { Text("Undo", color = Mist) }
                    TextButton(onClick = { SkinStore.keep(context) }) { Text("Keep", color = Coral, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}
