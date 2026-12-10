package app.drift

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SubsonicTest {
    private fun rejects(input: String) {
        try { Subsonic.normaliseUrl(input); fail("should reject $input") } catch (e: IllegalArgumentException) { }
    }

    @Test fun urls() {
        assertEquals("https://music.home.lan", Subsonic.normaliseUrl("music.home.lan"))
        assertEquals("https://music.home.lan:4533", Subsonic.normaliseUrl("https://Music.Home.lan:4533/"))
        assertEquals("https://nas.ts.net/navidrome", Subsonic.normaliseUrl("https://nas.ts.net/navidrome/rest"))
        rejects("http://music.home.lan")       // HTTPS only
        rejects("ftp://music")
        rejects("https://me:pw@music.home.lan") // no logins in the address
        rejects("https://music.home.lan/?x=1")
        rejects("")
    }

    @Test fun legacyToken() {
        // The worked example from the Subsonic API docs.
        assertEquals("26719a1196d2a940705a59634eb18eab", Subsonic.token("sesame", "c19b2d"))
    }

    @Test fun authPrefersApiKey() {
        val a = Subsonic.authParams("ankur", "KEY", "pw", "salt").toMap()
        assertEquals("KEY", a["apiKey"])
        assertFalse(a.containsKey("t") || a.containsKey("u") || a.containsKey("p"))
        val b = Subsonic.authParams("ankur", null, "pw", "salt").toMap()
        assertEquals("ankur", b["u"])
        assertEquals(Subsonic.token("pw", "salt"), b["t"])
        assertFalse("never the plain password", b.containsKey("p"))
    }

    @Test fun cleansText() {
        assertEquals("Bhajan", Subsonic.clean("  Bha\u0000jan\n "))
        assertEquals(5, Subsonic.clean("abcdefgh", 5).length)
    }

    @Test fun parsesSongsAndSkipsJunk() {
        val json = """{"subsonic-response":{"status":"ok","searchResult3":{"song":[
            {"id":"a1","title":"Om Jai","artist":"Anuradha","album":"Aarti","duration":300,"size":7200000,
             "suffix":"mp3","contentType":"audio/mpeg","created":"2024-03-01T10:20:30.000Z","path":"Aarti/01 Om Jai.mp3"},
            {"id":"v1","title":"A video","isVideo":true},
            {"title":"no id"},
            {"id":"b2","title":"\u0007Bell","duration":-5,"contentType":"text/html","suffix":"m/p3"}
        ]}}}"""
        val s = Subsonic.songs(json)
        assertEquals(listOf("a1", "b2"), s.map { it.id })
        assertEquals(300L, s[0].durationSec)
        assertTrue(s[0].createdSec > 1_700_000_000L)
        assertEquals("Bell", s[1].title)
        assertEquals(0L, s[1].durationSec)
        assertEquals("audio/mpeg", s[1].contentType) // not trusting a non-audio type
        assertEquals("mp3", s[1].suffix)
    }

    @Test fun friendlyErrors() {
        try {
            Subsonic.body("""{"subsonic-response":{"status":"failed","error":{"code":40,"message":"Wrong username or password"}}}""")
            fail()
        } catch (e: IllegalStateException) {
            assertEquals("Wrong username, password or API key", e.message)
        }
        try { Subsonic.body("""{"hello":1}"""); fail() } catch (e: IllegalStateException) { }
    }
}
