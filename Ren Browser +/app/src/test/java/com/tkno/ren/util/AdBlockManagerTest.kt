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
    fun testModifierAndScopedRulesDoNotBlockSearchEngines() {
        val trackingAndScopedRules = """
            ||google.com/search${'$'}removeparam=ved
            ||google.com^${'$'}removeparam=ei
            ||bing.com^${'$'}removeparam=cvid
            ||duckduckgo.com^${'$'}badfilter
            ||search.brave.com^${'$'}csp=script-src 'none'
            ||yandex.com^${'$'}domain=unrelated.example
            /^https?:\/\/www\.google\.com\/search/
        """.trimIndent()

        assertFalse(AdBlockManager.matchesAnyRule("https://www.google.com/search?q=ren+browser", trackingAndScopedRules))
        assertFalse(AdBlockManager.matchesAnyRule("https://www.bing.com/search?q=ren+browser", trackingAndScopedRules))
        assertFalse(AdBlockManager.matchesAnyRule("https://duckduckgo.com/?q=ren+browser", trackingAndScopedRules))
        assertFalse(AdBlockManager.matchesAnyRule("https://search.brave.com/search?q=ren+browser", trackingAndScopedRules))
        assertFalse(AdBlockManager.matchesAnyRule("https://yandex.com/search/?text=ren+browser", trackingAndScopedRules))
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

    @Test
    fun testThirdPartyAndExceptionOverride() {
        val rules = """
            ||tracker.example.com^${'$'}third-party
            @@||safe.doubleclick.net^
        """.trimIndent()

        // Third-party rule blocks cross-site requests but allows first-party
        assertTrue(
            AdBlockManager.matchesAnyRule(
                url = "https://tracker.example.com/collect.js",
                customFiltersText = rules,
                pageUrl = "https://news.site/article"
            )
        )
        assertFalse(
            AdBlockManager.matchesAnyRule(
                url = "https://tracker.example.com/app.js",
                customFiltersText = rules,
                pageUrl = "https://www.example.com/home"
            )
        )

        // Exception rule overrides built-in doubleclick.net block
        assertFalse(
            AdBlockManager.matchesAnyRule(
                url = "https://safe.doubleclick.net/allowed.js",
                customFiltersText = rules
            )
        )
    }

    @Test
    fun testSortAndDedupeAndSortedSubdomainLookup() {
        val raw = arrayListOf("z.example", "a.example", "m.example", "a.example", "z.example", "b.example")
        val deduped = AdBlockManager.sortAndDedupe(raw)
        assertEquals(listOf("a.example", "b.example", "m.example", "z.example"), deduped.toList())
        assertTrue(raw.isEmpty())

        val rules = """
            ||ads-alpha.test^
            ||ads-alpha.test^
            ||beta-tracker.test^
        """.trimIndent()
        assertTrue(AdBlockManager.matchesAnyRule("https://sub.ads-alpha.test/banner.js", rules))
        assertTrue(AdBlockManager.matchesAnyRule("https://beta-tracker.test/pixel", rules))
        assertFalse(AdBlockManager.matchesAnyRule("https://clean.test/app.js", rules))
    }

    @Test
    fun testBinaryRuleCacheRoundTripAndValidation() {
        val tempDir = kotlin.io.path.createTempDirectory("ren-adblock-cache-test").toFile()
        try {
            val cacheFile = java.io.File(tempDir, "parsed_rules_v1.bin")
            val original = AdBlockManager.ParsedRuleSet(
                domains = arrayOf("a.ads.test", "b.ads.test"),
                exacts = arrayOf("https://exact.test/ad.js"),
                keywords = arrayOf("/banner/"),
                thirdPartyDomains = arrayOf("tp.tracker.test"),
                thirdPartyKeywords = arrayOf("/collect?"),
                exceptionDomains = arrayOf("allow.test"),
                exceptionKeywords = arrayOf("/safe/")
            )
            val fp = "easylist:100:200|easyprivacy:300:400"
            assertTrue(AdBlockManager.writeRuleCache(cacheFile, fp, original))

            val loaded = AdBlockManager.readRuleCache(cacheFile, fp)
            assertTrue(loaded != null)
            assertEquals(original.domains.toList(), loaded!!.domains.toList())
            assertEquals(original.exacts.toList(), loaded.exacts.toList())
            assertEquals(original.keywords.toList(), loaded.keywords.toList())
            assertEquals(original.thirdPartyDomains.toList(), loaded.thirdPartyDomains.toList())
            assertEquals(original.thirdPartyKeywords.toList(), loaded.thirdPartyKeywords.toList())
            assertEquals(original.exceptionDomains.toList(), loaded.exceptionDomains.toList())
            assertEquals(original.exceptionKeywords.toList(), loaded.exceptionKeywords.toList())

            // Mismatched fingerprint invalidates cache cleanly
            assertTrue(AdBlockManager.readRuleCache(cacheFile, "easylist:101:200") == null)

            // Corrupted file returns null instead of crashing
            cacheFile.writeBytes(byteArrayOf(0x01, 0x02, 0x03, 0x04))
            assertTrue(AdBlockManager.readRuleCache(cacheFile, fp) == null)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
