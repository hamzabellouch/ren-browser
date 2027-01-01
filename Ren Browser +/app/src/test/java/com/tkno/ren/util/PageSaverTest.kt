package com.tkno.ren.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageSaverTest {

    @Test
    fun testResolveCssUrlsConvertsRelativeAndPreservesDataAndAbsolute() {
        val css = """
            body { background: url(/images/bg.png); }
            .icon { background-image: url('../fonts/icon.woff2'); }
            .inline { background: url(data:image/png;base64,AAAA); }
            .remote { background: url("https://cdn.example.org/a.jpg"); }
            .grad { filter: url(#blur); }
        """.trimIndent()

        val resolved = PageSaver.resolveCssUrls(css, "https://example.com/app/styles/main.css")
        assertTrue(resolved.contains("""url("https://example.com/images/bg.png")"""))
        assertTrue(resolved.contains("""url('https://example.com/app/fonts/icon.woff2')"""))
        assertTrue(resolved.contains("url(data:image/png;base64,AAAA)"))
        assertTrue(resolved.contains("""url("https://cdn.example.org/a.jpg")"""))
        assertTrue(resolved.contains("url(#blur)"))
    }

    @Test
    fun testResolveCssUrlsHandlesEmptyInputs() {
        assertEquals("", PageSaver.resolveCssUrls("", "https://example.com/"))
        assertEquals("body{color:red}", PageSaver.resolveCssUrls("body{color:red}", ""))
    }
}
