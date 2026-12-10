package app.drift

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.Rule
import org.junit.Test

/**
 * README screenshots, rendered off-device with an invented library
 * (no real files, names or listening data). Run: gradle recordPaparazziDebug
 */
class Screens {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        theme = "android:Theme.Material.NoActionBar",
    )

    /** Screenshots count as previews, so views that need a real phone (the Cast button) stay out. */
    private fun shot(content: @Composable () -> Unit) = paparazzi.snapshot {
        CompositionLocalProvider(LocalInspectionMode provides true, content = content)
    }

    private val now = System.currentTimeMillis() / 1000
    private val day = 86_400L

    private fun t(id: Long, title: String, artist: String, mins: Int, daysAgo: Long) = Track(
        id = id, title = title, subtitle = artist, search = title.lowercase(),
        durationMs = mins * 60_000L + id * 7_000, addedSec = now - daysAgo * day,
        uri = Uri.parse("content://demo/$id"), folder = "Music/", fileName = "$title.mp3",
        sizeBytes = 4_000_000, mime = "audio/mpeg", key = "demo$id",
    )

    private val tracks = listOf(
        t(1, "Lanterns Over the Harbour", "The Quiet Tide", 4, 1),
        t(2, "Paper Comets", "Juniper Hall", 3, 2),
        t(3, "Saltwater Postcards", "Mira Okafor", 5, 3),
        t(4, "Night Bus to Nowhere", "Static Orchard", 3, 9),
        t(5, "Copper Sky", "The Quiet Tide", 4, 10),
        t(6, "Small Hours Waltz", "Ada Lindqvist", 2, 12),
        t(7, "Fieldnotes", "Juniper Hall", 4, 20),
        t(8, "Monsoon Letters", "Ravi Anand Trio", 6, 25),
        t(9, "Glass Lighthouse", "Static Orchard", 3, 40),
        t(10, "Slow Orbit", "Mira Okafor", 5, 60),
    )

    @Composable
    private fun Library() {
        Box(Modifier.fillMaxSize().background(Ink)) {
            Column(Modifier.fillMaxSize()) {
                Header(count = 1284, folderLabel = "Music", onFolders = {}, plainShuffle = false, onTogglePlain = {})
                SearchField("") {}
                Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Playlists", false) {}
                    Pill("Recent", true) {}
                    Pill(null, false, icon = Icons.Rounded.Favorite) {}
                    Pill("Popular", false) {}
                }
                Box(Modifier.weight(1f)) {
                    TrackList(tracks, grouped = true, currentId = "3", isPlaying = true, onPlay = {}, onMenu = {})
                }
                MiniPlayer(tracks[2], isPlaying = true, progress = 0.38f, onOpen = {}, onToggle = {}, onNext = {})
            }
            ShuffleFab(Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 100.dp)) {}
        }
    }

    @Test
    fun library() = shot { DriftTheme { Library() } }

    @Test
    fun nowplaying() = shot {
        DriftTheme {
            NowPlaying(
                track = tracks[2], isPlaying = true, positionMs = 112_000, durationMs = 321_000,
                shuffleOn = true, repeatMode = Player.REPEAT_MODE_ALL, isFavourite = true,
                onClose = {}, onToggle = {}, onPrev = {}, onNext = {}, onSeek = {}, onShuffle = {},
                onRepeat = {}, onFavourite = {}, onAddToPlaylist = {}, upNext = tracks[7], onQueue = {},
            )
        }
    }

    @Test
    fun playlists() = shot {
        val fav = Playlist(PlaylistStore.FAV, "Favourites", List(42) { Entry(it.toLong(), "f$it") })
        val mine = listOf(
            fav,
            Playlist("a", "Long drive home", List(37) { Entry(it.toLong(), "a$it") }),
            Playlist("b", "Sunday slow", List(18) { Entry(it.toLong(), "b$it") }),
            Playlist("c", "Everything \"orchestral\"", emptyList(), query = "orchestral"),
        )
        val autos = listOf(
            AutoList("auto:recent", "Recently added", AutoKind.Recent, tracks.take(15), "newest 15"),
            AutoList("auto:top", "Most played", AutoKind.Top, tracks.take(8), "3+ plays in 30 days"),
            AutoList("auto:history", "History", AutoKind.History, tracks, "last 50"),
            AutoList("auto:rare", "Rarely enjoyed", AutoKind.Rare, tracks.take(3), "delete candidates"),
        )
        DriftTheme {
            Column(Modifier.fillMaxSize().background(Ink)) {
                Header(count = 1284, folderLabel = "Music", onFolders = {}, plainShuffle = false, onTogglePlain = {})
                Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Playlists", true) {}
                    Pill("Recent", false) {}
                    Pill(null, false, icon = Icons.Rounded.Favorite) {}
                    Pill("Popular", false) {}
                }
                Box(Modifier.weight(1f)) {
                    PlaylistList(mine, autos, countOf = { if (it.isSearch) 23 else it.entries.size }, onOpen = {}, onEdit = {}, onNew = {})
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}
