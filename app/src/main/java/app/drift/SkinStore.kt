package app.drift

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.graphicsLayer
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

    enum class Request { Load, Save, Gallery }

    /** Drift's built-in skins (#24), in the order the gallery shows them (files in assets/gallery). */
    val GALLERY = listOf(
        "winter-solstice.json", "winter-frost.driftskin", "diwali.json",
        "tape-deck.json", "glass.json", "orbit.json", "brutal.json",
        "daylight.json", "paper.json",
    )

    /** The gallery's skins, read (not yet decoded) for their names, colours and emblems. */
    fun gallery(context: Context): List<Pair<String, Skin>> = GALLERY.mapNotNull { file ->
        runCatching {
            val bytes = context.assets.open("gallery/$file").use { SafeZip.readCapped(it, SkinFile.LIMITS.maxInput) }
            (SkinFile.read(bytes) as? SkinFile.Result.Ok)?.let { file to it.skin }
        }.getOrNull()
    }

    /** A gallery skin, checked and decoded like any file, ready to try. */
    fun prepareGallery(context: Context, file: String): Pair<PreparedSkin?, String?> = try {
        prepare(context.assets.open("gallery/$file").use { SafeZip.readCapped(it, SkinFile.LIMITS.maxInput) })
    } catch (e: Throwable) {
        null to "That skin couldn't be opened"
    }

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
    private val festivalState = mutableStateOf<Festival?>(null)
    /** Today's festival (picked when Drift starts, or when the test date changes). */
    val festival: Festival? get() = festivalState.value
    /** Talk Like a Pirate Day: song titles on screen roll their r's. */
    private val pirateDay = mutableStateOf(false)
    /** A short splash for a fun day, once on the day. */
    val splash = mutableStateOf<Splash?>(null)

    class Splash(val emoji: String, val title: String, val line: String = "", val warp: Boolean = false, val welcome: Boolean = false)

    /**
     * The welcome splash (#70) when Drift starts: "Welcome back, Ankur" in the listener's colour,
     * with the day's emoji (a festival or fun day), else the skin's emblem, the listener's own
     * emoji, or 👋. It takes over a fun day's own splash. Not when Animations is off.
     */
    fun welcome(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean("animations", true)) { splash.value = null; return }
        val cur = Profiles.current.intValue
        val day = splash.value
        val f = liveFestival()
        val emoji = day?.emoji ?: f?.emoji ?: shown().emblem.ifEmpty { null } ?: emojiAvatar(cur) ?: "👋"
        val line = day?.title ?: f?.title ?: ""
        val name = if (cur == Profiles.GUEST) "Guest" else Profiles.name(cur).let { n -> leadingEmoji(n)?.let { n.removePrefix(it).trim() } ?: n }
        splash.value = Splash(emoji, "Welcome back, $name", line, warp = day?.warp == true, welcome = true)
    }

    /**
     * Test date (hidden menu, #59): Drift's seasonal looks, moments and splashes act as if it were
     * this day, until it's cleared. Looks only: nothing else reads it. Kept in its own file, so it's
     * never in a backup.
     */
    val testDate = mutableStateOf<java.time.LocalDate?>(null)
    private const val TEST = "drift_test"

    fun today(): java.time.LocalDate = testDate.value ?: java.time.LocalDate.now()

    /** The festival whose look is on screen now (not when the listener's own skin is showing). */
    fun liveFestival(): Festival? = festivalState.value?.takeIf { seasonal.value != null && shown() == seasonal.value }

    /** Whether titles should talk like a pirate right now. */
    fun pirate(): Boolean = pirateDay.value && seasonalOn.value

    fun setTestDate(context: Context, date: java.time.LocalDate?) {
        val p = context.getSharedPreferences(TEST, Context.MODE_PRIVATE).edit()
        if (date == null) p.remove("date") else p.putString("date", date.toString())
        p.apply()
        testDate.value = date
        refreshSeason(context, testing = true)
    }

    /** Picks today's look (and pirate titles, and the splash) for [today]. */
    private fun refreshSeason(context: Context, testing: Boolean = false) {
        val app = context.applicationContext
        val day = today()
        val f = runCatching { Seasonal.pick(day) }.getOrNull()
        festivalState.value = f
        seasonal.value = f?.let { seasonalSkin(app, it) }
        pirateDay.value = Seasonal.isPirateDay(day)
        // A fun day's splash, once on the day (every time a test date is set, so it can be seen).
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val s = when {
            pirateDay.value -> Splash("🏴‍☠️", "Talk Like a Pirate Day", "Yer song titles be rrrollin' today")
            f != null && f.oneDay -> Splash(f.emoji, f.title, warp = f == Festival.MayFourth)
            else -> null
        }
        splash.value = null
        if (s != null && seasonalOn.value && prefs.getBoolean("animations", true) && (pirateDay.value || liveFestival() != null)) {
            val key = "splash-$day"
            if (testing || prefs.getString("splash_seen", null) != key) {
                prefs.edit().putString("splash_seen", key).apply()
                splash.value = s
            }
        }
    }

    /** The shown skin: what's being tried, the listener's own, a seasonal look, or Drift's. */
    fun shown(): Skin = preview.value
        ?: current.value.takeIf { it != Skin.Base }
        ?: seasonal.value?.takeIf { seasonalOn.value }
        ?: Skin.Base

    private val webCache = java.util.concurrent.ConcurrentHashMap<Int, Pair<Long, Skin>>()

    /**
     * A listener's look for the Wi-Fi web player (#71), read from their saved file without
     * touching what's on screen: their own skin, else today's seasonal look if they keep those
     * on, else Drift's. Only colours, emblem and fonts are used there, so pictures aren't decoded.
     */
    fun webSkin(context: Context, profile: Int): Skin {
        val s = slot(profile.coerceIn(0, Profiles.COUNT - 1))
        val f = file(context, s)
        val stamp = if (f.isFile) f.lastModified() else 0L
        val own = webCache[s]?.takeIf { it.first == stamp }?.second ?: run {
            val skin = if (stamp == 0L) Skin.Base else runCatching {
                (SkinFile.read(f.inputStream().use { SafeZip.readCapped(it, SkinFile.LIMITS.maxInput) }) as? SkinFile.Result.Ok)?.skin
            }.getOrNull() ?: Skin.Base
            webCache[s] = stamp to skin
            skin
        }
        if (own != Skin.Base) return own
        val fest = festival ?: return Skin.Base
        val on = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("seasonal_p$s", true)
        return if (on) Skin.Base.copy(name = "${fest.emoji} ${fest.title}", emblem = fest.emoji) else Skin.Base
    }

    /** Whether titles talk like a pirate today for this listener (the web player, #71). */
    fun pirateFor(context: Context, profile: Int): Boolean =
        pirateDay.value && context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean("seasonal_p${slot(profile.coerceIn(0, Profiles.COUNT - 1))}", true)

    /** A built-in seasonal look: Drift's colours with the festival's shapes. */
    fun seasonalSkin(context: Context, f: Festival): Skin? = try {
        val bytes = context.assets.open("seasonal/${f.id}.json").use { SafeZip.readCapped(it, 64 * 1024) }
        (SkinFile.read(bytes) as? SkinFile.Result.Ok)?.let { Skin.Base.copy(name = "${f.emoji} ${f.title}", decor = it.skin.decor, emblem = f.emoji) }
    } catch (e: Throwable) {
        null
    }

    /** Also put the emblem on real album covers in the car (off by default; Drift's own tiles always get it). */
    val emblemCovers = mutableStateOf(false)

    fun setEmblemCovers(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("emblem_covers", on).apply()
        emblemCovers.value = on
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
        emblemCovers.value = prefs.getBoolean("emblem_covers", false)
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
        testDate.value = runCatching {
            app.getSharedPreferences(TEST, Context.MODE_PRIVATE).getString("date", null)?.let { java.time.LocalDate.parse(it) }
        }.getOrNull()
        reload(app)
        refreshSeason(app)
        Profiles.addListener { reload(app) }
        // Say so once per festival a year, if it's what's showing (fun days get a splash instead).
        val f = festival
        if (f != null && !f.oneDay && notice.value == null && shown() == seasonal.value) {
            val key = "${f.id}-${today().year}"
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
        if (s == Skin.Base) { reset(context); return }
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
    var gallery by remember { mutableStateOf(false) }
    /** Try a checked skin: straight away, or after showing what was fixed. */
    fun offer(p: PreparedSkin?, why: String?) {
        when {
            p == null -> problem = why ?: "That can't be used as a skin"
            p.notes.isEmpty() -> SkinStore.startPreview(p)
            else -> noted = p
        }
    }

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
            SkinStore.Request.Gallery -> gallery = true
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
        if (gallery) {
            SkinGallery(
                onDismiss = { gallery = false },
                onPick = { file ->
                    gallery = false
                    if (file == null) SkinStore.startPreview(PreparedSkin(Skin.Base, emptyList(), emptyMap(), emptyMap()))
                    else SkinStore.prepareGallery(context, file).let { (p, why) -> offer(p, why) }
                },
                onPasted = { text ->
                    gallery = false
                    when (val r = SkinAi.read(text)) {
                        is SkinFile.Result.Bad -> problem = r.message
                        is SkinFile.Result.Ok -> offer(runCatching { SkinArt.prepare(r) }.getOrNull(), "That skin couldn't be used")
                    }
                },
            )
        }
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
        SkinStore.splash.value?.let { s -> FunDaySplash(s) { SkinStore.splash.value = null } }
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

/**
 * The skin gallery (#24): Drift's own look and the built-in skins to try with one tap, and
 * "Make your own with AI": copy a prompt into any AI chat, then paste its answer back.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SkinGallery(onDismiss: () -> Unit, onPick: (String?) -> Unit, onPasted: (String) -> Unit) {
    val context = LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    val items = remember { SkinStore.gallery(context) }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Deep) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            Text("Skins", color = TextHi, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Tap one to try it. Nothing changes until you tap Keep.", color = Mist, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(12.dp))
            GalleryCard(Skin.Base, "Drift's own look") { onPick(null) }
            for ((file, skin) in items) {
                Spacer(Modifier.height(8.dp))
                GalleryCard(skin, describe(skin)) { onPick(file) }
            }
            Spacer(Modifier.height(20.dp))
            Text("Make your own with AI", color = Amber, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                "1. Copy the prompt into any AI chat (ChatGPT, Gemini, Claude…).\n2. Tell it the look you want.\n3. Copy its whole answer, then tap Paste.",
                color = Mist, style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.Button(
                    onClick = {
                        clipboard.setText(androidx.compose.ui.text.AnnotatedString(SkinAi.prompt()))
                        android.widget.Toast.makeText(context, "Prompt copied: paste it into your AI", android.widget.Toast.LENGTH_SHORT).show()
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Coral, contentColor = Ink),
                ) { Text("Copy prompt", fontWeight = FontWeight.Bold) }
                androidx.compose.material3.OutlinedButton(onClick = { onPasted(clipboard.getText()?.text.orEmpty()) }) {
                    Text("Paste", color = TextHi)
                }
                TextButton(onClick = { runCatching { uri.openUri(SkinAi.GUIDE_URL) } }) { Text("Guide", color = Mist) }
            }
        }
    }
}

private fun describe(s: Skin): String {
    val layout = when (s.layout) {
        PlayerLayout.Drift -> if (s.decor.hasBackLayer || s.decor.halo != null || s.decor.frame != null || !s.pictures.isEmpty) "Decorated" else "Colours"
        PlayerLayout.Tape -> "Tape deck layout"
        PlayerLayout.Glass -> "Glass layout"
        PlayerLayout.Orbit -> "Orbit layout"
        PlayerLayout.Brutal -> "Brutal layout"
    }
    val pics = if (s.pictures.isEmpty) "" else " · pictures"
    return layout + pics
}

/** A skin's little sample: its background, colours and emblem, then its name. */
@Composable
private fun GalleryCard(skin: Skin, subtitle: String, onClick: () -> Unit) {
    val c = skin.colors
    val bg = skin.decor.backdrop.gradient.takeIf { it.size >= 2 } ?: listOf(c.background, c.surface)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Ink)
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 44.dp, height = 72.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(bg))
                .border(1.dp, c.textHi.copy(alpha = 0.15f), RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (skin.emblem.isNotEmpty()) Text(skin.emblem, modifier = Modifier.align(Alignment.TopCenter).padding(top = 6.dp))
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp)
                    .size(16.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(c.accent, c.accent2))),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(skin.name, color = TextHi, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = Mist, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(6.dp))
            Row {
                for (dot in listOf(c.accent, c.accent2, c.accent3)) {
                    Box(Modifier.padding(end = 4.dp).size(10.dp).clip(androidx.compose.foundation.shape.CircleShape).background(dot))
                }
            }
        }
    }
}

/**
 * A fun day's splash (#59): the day's emoji and name for about 1.5 s over Drift's own background,
 * then gone. Tap to skip. May the Fourth gets warp streaks.
 */
@Composable
private fun FunDaySplash(s: SkinStore.Splash, onDone: () -> Unit) {
    val p = remember(s) { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(s) {
        p.animateTo(1f, androidx.compose.animation.core.tween(if (s.welcome) 1400 else 1700, easing = androidx.compose.animation.core.LinearEasing))
        // Then the band with the listener's name, as after a switch.
        if (s.welcome) ListenerChipState.replay.intValue++
        onDone()
    }
    val v = p.value
    val alpha = when {
        v < 0.15f -> v / 0.15f
        v > 0.8f -> (1f - v) / 0.2f
        else -> 1f
    }
    // The welcome splash wears the listener's colour; a fun day's own splash, Drift's background.
    val cur = Profiles.current.intValue
    val back = if (s.welcome) bg(cur) else Ink
    val ink = if (s.welcome) fg(cur) else TextHi
    val soft = if (s.welcome) fg(cur).copy(alpha = 0.75f) else Mist
    val streak = if (s.welcome) fg(cur) else Foam
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha }
            .background(back.copy(alpha = if (s.welcome) 1f else 0.96f))
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onDone,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (s.warp) {
            // Streaks rushing out from the middle, getting longer.
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val c = center
                val far = size.maxDimension * 0.75f
                for (i in 0 until 90) {
                    val a = (i * 137.5f) * (Math.PI / 180).toFloat()
                    val start = far * ((i * 0.618f) % 1f) * 0.35f + far * 0.25f * v
                    val len = far * (0.06f + 0.5f * v) * (0.4f + (i % 7) / 10f)
                    val dx = kotlin.math.cos(a); val dy = kotlin.math.sin(a)
                    drawLine(
                        if (i % 3 == 0) androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f) else streak.copy(alpha = 0.6f),
                        androidx.compose.ui.geometry.Offset(c.x + dx * start, c.y + dy * start),
                        androidx.compose.ui.geometry.Offset(c.x + dx * (start + len), c.y + dy * (start + len)),
                        strokeWidth = 1.5f * density,
                    )
                }
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.graphicsLayer {
                // At the end, the welcome drifts up into the listener circle in the top corner.
                if (s.welcome && v > 0.7f) {
                    val k = (v - 0.7f) / 0.3f
                    val sc = 1f - 0.85f * k
                    scaleX = sc
                    scaleY = sc
                    translationX = size.width * 0.9f * k
                    translationY = -size.height * 2.6f * k
                }
            },
        ) {
            Text(s.emoji, fontSize = androidx.compose.ui.unit.TextUnit(if (s.welcome) 96f else 64f, androidx.compose.ui.unit.TextUnitType.Sp))
            Spacer(Modifier.height(12.dp))
            Text(s.title, color = ink, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            if (s.line.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(s.line, color = soft, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
