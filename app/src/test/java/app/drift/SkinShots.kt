package app.drift

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.media3.common.Player
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.Rule
import org.junit.Test
import java.io.File

/**
 * Now Playing in each sample skin from docs/skins, with an invented song (no real files or names).
 * Run: gradle recordPaparazziDebug --tests 'app.drift.SkinShots'
 */
class SkinShots {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5, theme = "android:Theme.Material.NoActionBar")

    private fun t(id: Long, title: String, artist: String) = Track(
        id = id, title = title, subtitle = artist, search = title.lowercase(),
        durationMs = 287_000L, addedSec = 0, uri = Uri.parse("content://demo/$id"), folder = "Music/",
        fileName = "$title.mp3", sizeBytes = 4_000_000, mime = "audio/mpeg", key = "demo$id",
    )

    private fun skin(file: String): Skin =
        (SkinFile.read(File("../docs/skins/$file").readBytes()) as SkinFile.Result.Ok).skin

    private fun shot(skin: Skin, art: Map<String, androidx.compose.ui.graphics.ImageBitmap> = emptyMap()) = paparazzi.snapshot {
        CompositionLocalProvider(LocalInspectionMode provides true) {
            DriftTheme(skin, art) { Now() }
        }
    }

    @Composable
    private fun Now() = NowPlaying(
        track = t(3, "Saltwater Postcards", "Mira Okafor"), isPlaying = true, positionMs = 112_000, durationMs = 287_000,
        shuffleOn = true, repeatMode = Player.REPEAT_MODE_ALL, isFavourite = true,
        onClose = {}, onToggle = {}, onPrev = {}, onNext = {}, onSeek = {}, onShuffle = {},
        onRepeat = {}, onFavourite = {}, onAddToPlaylist = {}, upNext = t(8, "Monsoon Letters", "Ravi Anand Trio"), onQueue = {},
        source = "Long drive home",
    )

    @Test fun winter() = shot(skin("winter-solstice.json"))
    @Test fun diwali() = shot(skin("diwali.json"))
    @Test fun tape() = shot(skin("tape-deck.json"))
    @Test fun glass() = shot(skin("glass.json"))
    @Test fun orbit() = shot(skin("orbit.json"))
    @Test fun brutal() = shot(skin("brutal.json"))
    @Test fun daylight() = shot(skin("daylight.json"))
    @Test fun paper() = shot(skin("paper.json"))

    /** Fun-day moments, caught part-way through (#59). */
    private fun moment(f: Festival, positionMs: Long, frame: Float, name: String) {
        val r = SkinFile.read(File("src/main/assets/seasonal/${f.id}.json").readBytes()) as SkinFile.Result.Ok
        val skin = Skin.Base.copy(name = f.title, decor = r.skin.decor)
        paparazzi.snapshot(name = name) {
            CompositionLocalProvider(
                LocalInspectionMode provides true,
                LocalFestival provides f,
                LocalMomentFrame provides frame,
            ) {
                DriftTheme(skin) {
                    NowPlaying(
                        track = t(3, "Saltwater Postcards", "Mira Okafor"), isPlaying = true, positionMs = positionMs, durationMs = 287_000,
                        shuffleOn = true, repeatMode = Player.REPEAT_MODE_ALL, isFavourite = true,
                        onClose = {}, onToggle = {}, onPrev = {}, onNext = {}, onSeek = {}, onShuffle = {},
                        onRepeat = {}, onFavourite = {}, onAddToPlaylist = {}, upNext = t(8, "Monsoon Letters", "Ravi Anand Trio"), onQueue = {},
                        source = "Long drive home",
                    )
                }
            }
        }
    }

    @Test fun moments() {
        moment(Festival.PiDay, 194_500, 0.3f, "momentpi")
        moment(Festival.Mar10, 190_500, 0.4f, "momentmar10")
        moment(Festival.TowelDay, 42_500, 0.5f, "momenttowel")
        moment(Festival.MayFourth, 120_000, 0f, "momentmay4")
    }

    @Test fun pirate() = paparazzi.snapshot(name = "pirate") {
        CompositionLocalProvider(LocalInspectionMode provides true, LocalPirate provides true) { DriftTheme(Skin.Base) { Now() } }
    }

    /** The built-in seasonal looks (#59): Drift's colours plus each festival's shapes. */
    @Test fun seasonal() {
        for (f in Festival.entries) {
            val r = SkinFile.read(File("src/main/assets/seasonal/${f.id}.json").readBytes()) as SkinFile.Result.Ok
            val skin = Skin.Base.copy(name = f.title, decor = r.skin.decor)
            paparazzi.snapshot(name = f.id) {
                CompositionLocalProvider(LocalInspectionMode provides true) { DriftTheme(skin) { Now() } }
            }
        }
    }
    @Test fun frost() {
        val p = SkinArt.prepare(SkinFile.read(File("../docs/skins/winter-frost.driftskin").readBytes()) as SkinFile.Result.Ok)
        check(p.notes.isEmpty()) { p.notes.toString() }
        // Drift's own clean copy reads back the same.
        val again = SkinArt.prepare(SkinFile.read(SkinFile.canonical(p.skin, p.pngs)) as SkinFile.Result.Ok, encode = false)
        check(again.skin == p.skin && again.notes.isEmpty()) { again.notes.toString() }
        shot(again.skin, again.art)
    }
}
