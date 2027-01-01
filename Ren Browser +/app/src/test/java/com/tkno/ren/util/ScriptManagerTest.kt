package com.tkno.ren.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptManagerTest {

    @Test
    fun matchesUrl_handlesWildcardsAndIsRedosSafe() {
        assertTrue(ScriptManager.matchesUrl("*", "https://example.com/page"))
        assertTrue(ScriptManager.matchesUrl("https://*.example.com/*", "https://sub.example.com/abc"))
        assertFalse(ScriptManager.matchesUrl("https://*.example.com/*", "https://evil.org/abc"))
        assertTrue(ScriptManager.matchesUrl("https://example.com/a?c", "https://example.com/abc"))
        assertFalse(ScriptManager.matchesUrl("https://example.com/a?c", "https://example.com/ac"))

        // ReDoS-style pathological pattern must finish instantaneously
        val pattern = "*a*a*a*a*a*a*a*a*a*a*b"
        val input = "a".repeat(200)
        assertFalse(ScriptManager.matchesUrl(pattern, input))
    }

    @Test
    fun parseScriptMetadata_prefersDownloadUrlAndParsesExcludeAndBoundary() {
        val code = """
            // ==UserScript==
            // @name         Test Script
            // @namespace    https://example.com
            // @version      2.1
            // @match        https://example.com/*
            // @exclude      https://example.com/admin/*
            // @updateURL    https://example.com/meta.js
            // @downloadURL  https://example.com/full.user.js
            // @run-at       document-start
            // ==/UserScript==
            console.log('hi');
        """.trimIndent()

        val meta = ScriptManager.parseScriptMetadata(code)
        assertEquals("Test Script", meta.name) // must not be overwritten by @namespace
        assertEquals("2.1", meta.version)
        assertEquals("document-start", meta.runAt)
        assertEquals("https://example.com/full.user.js", meta.sourceUrl)
        assertEquals(listOf("https://example.com/*"), meta.matchPatterns)
        assertEquals(listOf("https://example.com/admin/*"), meta.excludePatterns)
    }
}
