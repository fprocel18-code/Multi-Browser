package com.example

import com.example.proxy.FreeProxyManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FreeProxyManagerTest {

    @Test
    fun `normalizeManualProxy parses valid http https socks5 and bare host port`() {
        val bare = FreeProxyManager.normalizeManualProxy("192.0.2.10:8080")
        assertEquals("http://192.0.2.10:8080", bare?.proxyUrl)

        val socks = FreeProxyManager.normalizeManualProxy("socks5://198.51.100.7:1080")
        assertEquals("socks5://198.51.100.7:1080", socks?.proxyUrl)

        val socksAlias = FreeProxyManager.normalizeManualProxy("socks://203.0.113.5:1081/")
        assertEquals("socks5://203.0.113.5:1081", socksAlias?.proxyUrl)

        val https = FreeProxyManager.normalizeManualProxy("https://proxy.example.com:8443")
        assertEquals("https://proxy.example.com:8443", https?.proxyUrl)

        val ipv6 = FreeProxyManager.normalizeManualProxy("socks5://[2001:db8::1]:1080")
        assertEquals("socks5://[2001:db8::1]:1080", ipv6?.proxyUrl)
    }

    @Test
    fun `normalizeManualProxy rejects malformed or unsupported inputs`() {
        assertNull(FreeProxyManager.normalizeManualProxy(""))
        assertNull(FreeProxyManager.normalizeManualProxy("ftp://192.0.2.1:21"))
        assertNull(FreeProxyManager.normalizeManualProxy("192.0.2.1"))
        assertNull(FreeProxyManager.normalizeManualProxy("192.0.2.1:99999"))
        assertNull(FreeProxyManager.normalizeManualProxy("http://bad host:8080"))
    }

    @Test
    fun `countryCodeToFlag converts iso codes and falls back to globe`() {
        assertEquals("🇺🇸", FreeProxyManager.countryCodeToFlag("US"))
        assertEquals("🇩🇪", FreeProxyManager.countryCodeToFlag("de"))
        assertEquals("🌐", FreeProxyManager.countryCodeToFlag(""))
        assertEquals("🌐", FreeProxyManager.countryCodeToFlag("XXX"))
    }
}
