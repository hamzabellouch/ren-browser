package com.tkno.ren.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderModeManagerTest {

    @Test
    fun escapeHtml_escapesAllSpecialCharacters() {
        val raw = "<script>alert(\"x\" & 'y')</script>"
        assertEquals(
            "&lt;script&gt;alert(&quot;x&quot; &amp; &#39;y&#39;)&lt;/script&gt;",
            ReaderModeManager.escapeHtml(raw)
        )
    }

    @Test
    fun sanitizeReaderHtml_stripsDangerousTagsAndAttributes() {
        val dirty = """
            <p onclick="alert(1)">Hello <b>World</b></p>
            <script>alert('xss')</script>
            <iframe src="https://evil.com"></iframe>
            <a href="javascript:alert(1)">Bad Link</a>
            <a href="https://example.com/article" onmouseover="x()">Good Link</a>
            <img src="data:text/html;base64,PHNjcmlwdD4=" onerror="alert(1)" alt="bad" />
            <img src="data:image/png;base64,iVBORw0KGgo=" alt="ok" />
        """.trimIndent()

        val clean = ReaderModeManager.sanitizeReaderHtml(dirty)
        assertFalse(clean.contains("<script", ignoreCase = true))
        assertFalse(clean.contains("<iframe", ignoreCase = true))
        assertFalse(clean.contains("onclick", ignoreCase = true))
        assertFalse(clean.contains("onmouseover", ignoreCase = true))
        assertFalse(clean.contains("onerror", ignoreCase = true))
        assertFalse(clean.contains("javascript:", ignoreCase = true))
        assertFalse(clean.contains("data:text/html", ignoreCase = true))
        assertTrue(clean.contains("<b>World</b>"))
        assertTrue(clean.contains("href=\"https://example.com/article\""))
        assertTrue(clean.contains("rel=\"noopener noreferrer\""))
        assertTrue(clean.contains("data:image/png;base64,iVBORw0KGgo="))
    }
}
