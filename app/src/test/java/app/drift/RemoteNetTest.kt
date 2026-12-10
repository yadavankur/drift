package app.drift

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class RemoteNetTest {
    private fun ip(s: String) = InetAddress.getByName(s)

    @Test fun tailscaleRanges() {
        assertTrue(RemoteNet.isTailscale(ip("100.64.0.1")))
        assertTrue(RemoteNet.isTailscale(ip("100.101.102.103")))
        assertTrue(RemoteNet.isTailscale(ip("100.127.255.254")))
        assertTrue(RemoteNet.isTailscale(ip("fd7a:115c:a1e0::1")))
        assertFalse(RemoteNet.isTailscale(ip("100.63.255.255")))
        assertFalse(RemoteNet.isTailscale(ip("100.128.0.1")))
        assertFalse(RemoteNet.isTailscale(ip("192.168.1.20")))
        assertFalse(RemoteNet.isTailscale(ip("fd7a:115c:a1e1::1")))
    }

    @Test fun wifiSocketsTakeOnlyHomeAddresses() {
        assertTrue(RemoteNet.allowed(ip("192.168.1.30"), tailscaleLocal = false))
        assertTrue(RemoteNet.allowed(ip("10.0.0.5"), tailscaleLocal = false))
        assertTrue(RemoteNet.allowed(ip("172.20.1.1"), tailscaleLocal = false))
        assertFalse(RemoteNet.allowed(ip("8.8.8.8"), tailscaleLocal = false))
        assertFalse(RemoteNet.allowed(ip("100.101.102.103"), tailscaleLocal = false))
        assertFalse(RemoteNet.allowed(ip("2001:4860:4860::8888"), tailscaleLocal = false))
    }

    @Test fun tailscaleSocketTakesOnlyTailscale() {
        assertTrue(RemoteNet.allowed(ip("100.101.102.103"), tailscaleLocal = true))
        assertFalse(RemoteNet.allowed(ip("192.168.1.30"), tailscaleLocal = true))
        assertFalse(RemoteNet.allowed(ip("8.8.8.8"), tailscaleLocal = true))
    }

    @Test fun typedAddresses() {
        assertEquals("100.101.102.103" to 4546, RemoteNet.parseAddress("100.101.102.103", 4546))
        assertEquals("pixel.tail1234.ts.net" to 4547, RemoteNet.parseAddress(" https://Pixel.tail1234.ts.net:4547/ ", 4546))
        assertEquals("192.168.1.20" to 4546, RemoteNet.parseAddress("192.168.1.20", 4546))
        assertNull(RemoteNet.parseAddress("", 4546))
        assertNull(RemoteNet.parseAddress("evil.com/path", 4546))
        assertNull(RemoteNet.parseAddress("user@host", 4546))
        assertNull(RemoteNet.parseAddress("host:99999", 4546))
        assertNull(RemoteNet.parseAddress("fe80::1", 4546))
        assertNull(RemoteNet.parseAddress("a b", 4546))
    }

    @Test fun looksTailscale() {
        assertTrue(RemoteNet.looksTailscale("100.101.102.103:4546"))
        assertTrue(RemoteNet.looksTailscale("pixel.tail1234.ts.net"))
        assertFalse(RemoteNet.looksTailscale("192.168.1.20:4546"))
        assertFalse(RemoteNet.looksTailscale("100.200.1.1"))
    }
}
