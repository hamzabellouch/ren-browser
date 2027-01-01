package com.tkno.ren.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteConfigManagerTest {

    @Test
    fun isLocalNetworkTarget_blocksLocalAndObfuscatedHosts() {
        assertTrue(SiteConfigManager.isLocalNetworkTarget("http://localhost:8080/api"))
        assertTrue(SiteConfigManager.isLocalNetworkTarget("https://sub.localhost/test"))
        assertTrue(SiteConfigManager.isLocalNetworkTarget("http://router.local/"))
        assertTrue(SiteConfigManager.isLocalNetworkTarget("http://intranet.internal/"))
        assertTrue(SiteConfigManager.isLocalNetworkTarget("http://127.0.0.1/"))
        assertTrue(SiteConfigManager.isLocalNetworkTarget("http://127.1/"))
        assertTrue(SiteConfigManager.isLocalNetworkTarget("http://2130706433/")) // decimal 127.0.0.1
        assertTrue(SiteConfigManager.isLocalNetworkTarget("http://0x7f000001/")) // hex 127.0.0.1
        assertTrue(SiteConfigManager.isLocalNetworkTarget("http://0177.0.0.1/")) // octal 127.0.0.1
        assertTrue(SiteConfigManager.isLocalNetworkTarget("http://10.0.0.5/"))
        assertTrue(SiteConfigManager.isLocalNetworkTarget("http://100.64.0.1/")) // CGNAT
        assertTrue(SiteConfigManager.isLocalNetworkTarget("http://192.168.1.1/"))
        assertTrue(SiteConfigManager.isLocalNetworkTarget("http://[::1]/"))
        assertTrue(SiteConfigManager.isLocalNetworkTarget("http://[::ffff:127.0.0.1]/"))
        assertTrue(SiteConfigManager.isLocalNetworkTarget("http://[::ffff:7f00:1]/"))
        assertTrue(SiteConfigManager.isLocalNetworkTarget("http://[fc00::1]/"))
        assertTrue(SiteConfigManager.isLocalNetworkTarget("http://[fe80::1]/"))
        assertTrue(SiteConfigManager.isLocalNetworkTarget("http://0.0.0.0/"))
    }

    @Test
    fun isLocalNetworkTarget_allowsPublicDomainsAndIps() {
        assertFalse(SiteConfigManager.isLocalNetworkTarget("https://github.com/hamzabellouch/ren-browser"))
        assertFalse(SiteConfigManager.isLocalNetworkTarget("https://en.wikipedia.org/wiki/Main_Page"))
        assertFalse(SiteConfigManager.isLocalNetworkTarget("https://8.8.8.8/"))
        assertFalse(SiteConfigManager.isLocalNetworkTarget("https://1.1.1.1/"))
        assertFalse(SiteConfigManager.isLocalNetworkTarget("https://100.63.255.255/"))
        assertFalse(SiteConfigManager.isLocalNetworkTarget("https://100.128.0.1/"))
    }
}
