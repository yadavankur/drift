package app.drift

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class JellyfinTest {
    @Test fun header() {
        val h = Jellyfin.authHeader("dev\"1", "tok")
        assertTrue(h.startsWith("MediaBrowser Client=\"Drift\""))
        assertTrue(h.contains("DeviceId=\"dev1\""))      // quotes can't break out
        assertTrue(h.endsWith("Token=\"tok\""))
        assertFalse(Jellyfin.authHeader("d").contains("Token"))
    }

    @Test fun login() {
        val (user, token) = Jellyfin.login("""{"User":{"Id":"u42","Name":"ankur"},"AccessToken":"abc123","ServerId":"s"}""")
        assertEquals("u42", user)
        assertEquals("abc123", token)
        try { Jellyfin.login("""{"User":{}}"""); fail() } catch (e: IllegalStateException) { }
    }

    @Test fun songs() {
        val json = """{"Items":[
          {"Id":"a1","Name":"Om Jai","Type":"Audio","Artists":["Anuradha","Hariharan"],"Album":"Aarti",
           "RunTimeTicks":3000000000,"DateCreated":"2024-03-01T10:20:30.0000000Z","Container":"mp3",
           "ImageTags":{"Primary":"x"}},
          {"Id":"b2","Name":"Bell","Type":"Audio","AlbumArtist":"Temple","AlbumId":"alb9","AlbumPrimaryImageTag":"y",
           "RunTimeTicks":-5,"Container":"flac"},
          {"Id":"v","Name":"Clip","Type":"Video"},
          {"Id":"../etc","Name":"Sneaky","Type":"Audio"}
        ],"TotalRecordCount":4}"""
        val (songs, total) = Jellyfin.songs(json)
        assertEquals(4, total)
        assertEquals(listOf("a1", "b2", "etc"), songs.map { it.id }) // ids can't carry path tricks
        assertEquals("Anuradha; Hariharan", songs[0].artist)
        assertEquals(300L, songs[0].durationSec)
        assertEquals("a1", songs[0].coverArt)
        assertEquals("Temple", songs[1].artist)
        assertEquals("alb9", songs[1].coverArt)   // album picture when the song has none
        assertEquals("audio/flac", songs[1].contentType)
        assertEquals(0L, songs[1].durationSec)
    }
}
