package app.drift

import app.drift.HelpLinks.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HelpLinksTest {
    @Test fun ourPagesStay() {
        assertEquals(Action.Stay, HelpLinks.decide(HelpLinks.START))
        assertEquals(Action.Stay, HelpLinks.decide("https://appassets.androidplatform.net/assets/help/shuffle.html#nudge"))
        assertTrue(HelpLinks.isOurs("https://appassets.androidplatform.net/skin/skin.css"))
        assertTrue(HelpLinks.isOurs("https://APPASSETS.androidplatform.net/assets/help/help.css"))
    }

    @Test fun outsideSitesGoToTheBrowser() {
        assertEquals(Action.Browser, HelpLinks.decide("https://www.navidrome.org/"))
        assertEquals(Action.Browser, HelpLinks.decide("http://example.com/a?b=c"))
    }

    @Test fun everythingElseIsIgnored() {
        listOf(
            "file:///data/data/app.drift/shared_prefs/drift.xml",
            "content://media/external/audio/media/1",
            "javascript:alert(1)",
            "intent://x#Intent;scheme=foo;end",
            "mailto:a@b.c",
            "data:text/html,hi",
            "about:blank",
            "help/shuffle.html",
            "",
            "https://",
        ).forEach { assertEquals(it, Action.Ignore, HelpLinks.decide(it)) }
    }

    @Test fun onlyTheHelpFolderOnOurOrigin() {
        // Other bundled assets (skins, seasonal) and other paths stay out of reach.
        assertFalse(HelpLinks.isOurs("https://appassets.androidplatform.net/assets/skins/drift.json"))
        assertFalse(HelpLinks.isOurs("https://appassets.androidplatform.net/assets/help/../skins/drift.json"))
        assertFalse(HelpLinks.isOurs("https://appassets.androidplatform.net/assets/help/"))
        assertFalse(HelpLinks.isOurs("http://appassets.androidplatform.net/assets/help/index.html"))
        assertFalse(HelpLinks.isOurs("https://appassets.androidplatform.net:8443/assets/help/index.html"))
        assertFalse(HelpLinks.isOurs("https://evil@appassets.androidplatform.net/assets/help/index.html"))
        assertFalse(HelpLinks.isOurs("https://appassets.androidplatform.net.evil.com/assets/help/index.html"))
        // A link to our own origin outside help/ is not sent to the browser either.
        assertEquals(Action.Ignore, HelpLinks.decide("https://appassets.androidplatform.net/assets/skins/drift.json"))
    }
}
