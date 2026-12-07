package app.drift

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Mp3TrimTest {
    private fun tone(): ByteArray = javaClass.classLoader!!.getResourceAsStream("tone10s.mp3")!!.readBytes()

    @Test fun readsLength() {
        val d = Mp3Trim.durationMs(tone())
        assertTrue("length $d", d in 9_950..10_100)
    }

    @Test fun cutsMiddleKeepingTags() {
        val src = tone()
        val out = Mp3Trim.trim(src, 2_000, 7_000)
        val d = Mp3Trim.durationMs(out)
        assertTrue("trimmed length $d", d in 4_950..5_050)
        assertEquals("ID3", String(out, 0, 3, Charsets.ISO_8859_1))
        assertTrue(String(out, Charsets.ISO_8859_1).contains("Test Tone"))
        val pr = Mp3Trim.parse(out)
        assertTrue("Xing kept", pr.xing != null)
    }

    @Test fun cutEndOnly() {
        val out = Mp3Trim.trim(tone(), 0, 3_000)
        assertTrue(Mp3Trim.durationMs(out) in 2_950..3_050)
    }
}
