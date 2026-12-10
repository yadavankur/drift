package app.drift

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticesTest {
    @Test fun serverLine() {
        assertEquals("☁ Home · Nina Simone (Pastel Blues)", Notices.serverLine("Nina Simone (Pastel Blues)", "☁ Home/"))
        // SongLine's folder fallback already names the server: not repeated.
        assertEquals("☁ Home · Nina Simone", Notices.serverLine("Nina Simone /☁ Home/", "☁ Home/"))
        assertEquals("☁ Home", Notices.serverLine("/☁ Home/", "☁ Home/"))
        assertEquals("☁ Home", Notices.serverLine("", "☁ Home/"))
        assertEquals("Artist", Notices.serverLine("Artist", ""))
    }

    @Test fun listening() {
        assertEquals("No one listening yet", Notices.listening(0))
        assertEquals("1 device listening", Notices.listening(1))
        assertEquals("3 devices listening", Notices.listening(3))
    }

    @Test fun share() {
        assertEquals("https://192.168.1.5:4545  ·  code 123 456", Notices.shareShort("https://192.168.1.5:4545", "123456"))
        val long = Notices.shareLong("https://192.168.1.5:4545", "123456", 2, 0L).lines()
        assertEquals("https://192.168.1.5:4545", long[0])
        assertEquals("Code 123 456", long[1])
        assertEquals("2 devices listening", long[2])
        assertTrue(long[3].startsWith("Stops at "))
    }
}
