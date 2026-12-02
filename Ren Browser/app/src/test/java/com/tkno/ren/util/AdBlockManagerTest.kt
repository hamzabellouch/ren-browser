package com.tkno.ren.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockManagerTest {

    @Test
    fun testBuiltinDomainsAndSubdomainsBlocked() {
        assertTrue(AdBlockManager.matchesAnyRule("https://doubleclick.net/pixel"))
        assertTrue(AdBlockManager.matchesAnyRule("https://ad.doubleclick.net/ddm/ad"))
        assertTrue(AdBlockManager.matchesAnyRule("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js"))
        assertTrue(AdBlockManager.matchesAnyRule("https://www.google-analytics.com/analytics.js"))
        assertTrue(AdBlockManager.matchesAnyRule("https://cdn.taboola.com/libtrc/impl.js"))
    }

    @Test
    fun testBuiltinKeywordsBlocked() {
        assertTrue(AdBlockManager.matchesAnyRule("https://example.com/pagead/view.js"))
        assertTrue(AdBlockManager.matchesAnyRule("https://example.com/assets/prebid.js"))
        assertTrue(AdBlockManager.matchesAnyRule("https://example.com/adserver/banner.png"))
    }

    @Test
    fun testLegitimateAndInternalUrlsNotBlocked() {
        assertFalse(AdBlockManager.matchesAnyRule("https://en.wikipedia.org/wiki/Main_Page"))
        assertFalse(AdBlockManager.matchesAnyRule("https://github.com/google/guava"))
        assertFalse(AdBlockManager.matchesAnyRule("about:blank"))
        assertFalse(AdBlockManager.matchesAnyRule("data:text/html,<h1>Hello</h1>"))
        assertFalse(AdBlockManager.matchesAnyRule("javascript:void(0)"))
    }

    @Test
    fun testCustomFilterParsingWithOptionsAndExceptions() {
        val customFilters = """
            ! Comment line
            [Adblock Plus 2.0]
            @@||allowed.example.com^
            example.com##.ad-banner
            ||tracker.example.com^${'$'}third-party,script
            ||cdn.example.org/ads/^
            |https://exact.test/ad.js|
            /sponsored-slot/*
        """.trimIndent()

        // Domain rule with $third-party option should match host & subdomain
        assertTrue(AdBlockManager.matchesAnyRule("https://tracker.example.com/sdk.js", customFilters))
        assertTrue(AdBlockManager.matchesAnyRule("https://sub.tracker.example.com/p", customFilters))

        // Domain + path rule should match URL substring
        assertTrue(AdBlockManager.matchesAnyRule("https://cdn.example.org/ads/hero.png", customFilters))
        assertFalse(AdBlockManager.matchesAnyRule("https://cdn.example.org/content/logo.png", customFilters))

        // Exact rule
        assertTrue(AdBlockManager.matchesAnyRule("https://exact.test/ad.js", customFilters))
        assertFalse(AdBlockManager.matchesAnyRule("https://exact.test/ad.js?v=2", customFilters))

        // Keyword rule with trailing wildcard
        assertTrue(AdBlockManager.matchesAnyRule("https://news.site/sponsored-slot/top", customFilters))

        // Exception & cosmetic rules must NOT block URLs
        assertFalse(AdBlockManager.matchesAnyRule("https://allowed.example.com/page", customFilters))
        assertFalse(AdBlockManager.matchesAnyRule("https://example.com/.ad-banner", customFilters))
    }

    @Test
    fun testBaitScriptDetection() {
        assertTrue(AdBlockManager.isBaitScriptRequest("https://site.com/js/fuckadblock.js"))
        assertTrue(AdBlockManager.isBaitScriptRequest("https://site.com/blockadblock.js?v=1"))
        assertTrue(AdBlockManager.isBaitScriptRequest("https://site.com/assets/adblock-detector.js"))
        assertFalse(AdBlockManager.isBaitScriptRequest("https://site.com/js/app.js"))
    }

    @Test
    fun testDataSizeFormattingAndEstimation() {
        assertEquals("0 KB", AdBlockManager.formatDataSize(0L))
        assertEquals("32 KB", AdBlockManager.formatDataSize(32768L))
        assertEquals("1.5 MB", AdBlockManager.formatDataSize(1572864L))
        assertEquals("1.25 GB", AdBlockManager.formatDataSize((1.25 * 1024 * 1024 * 1024).toLong()))

        val videoBytes = AdBlockManager.estimateBlockedBytes("https://ads.example.com/preroll.mp4")
        val scriptBytes = AdBlockManager.estimateBlockedBytes("https://ads.example.com/tag.js")
        val pixelBytes = AdBlockManager.estimateBlockedBytes("https://ads.example.com/pixel?id=1")
        assertTrue(videoBytes > scriptBytes)
        assertTrue(scriptBytes > pixelBytes)
    }
}
