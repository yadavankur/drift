package app.drift

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GetSongsTest {
    private val here = mapOf(GetSongs.matchKey("Song", "Band") to listOf(200_000L))

    @Test fun sameSongWithinTwoSecondsIsHere() {
        assertTrue(GetSongs.isHere("song", "BAND", 201_500L, here))
    }

    @Test fun differentLengthOrArtistIsMissing() {
        assertFalse(GetSongs.isHere("Song", "Band", 205_000L, here))
        assertFalse(GetSongs.isHere("Song", "Other", 200_000L, here))
    }

    @Test fun fileNamesCantLeaveTheFolder() {
        assertEquals("AC DC - Back in Black.mp3", GetSongs.safeName("AC/DC", "Back in Black", "MP3"))
        assertEquals("etc passwd.flac", GetSongs.safeName("", "../etc/passwd", "flac"))
        assertEquals("Song.x", GetSongs.safeName("", "", "../x"))
    }
}
