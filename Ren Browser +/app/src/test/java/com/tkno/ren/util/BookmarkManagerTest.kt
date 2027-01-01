package com.tkno.ren.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookmarkManagerTest {

    @Test
    fun testBookmarkFolderCreation() {
        val folder = BookmarkFolder(
            id = "f-1",
            title = "Development",
            parentId = null,
            timestamp = 1700000000000L
        )
        assertEquals("f-1", folder.id)
        assertEquals("Development", folder.title)
        assertNull(folder.parentId)
        assertEquals(1700000000000L, folder.timestamp)
    }

    @Test
    fun testSafeBookmarkUrlValidation() {
        assertTrue(BookmarkManager.isSafeBookmarkUrl("https://github.com/hamzabellouch/ren-browser"))
        assertTrue(BookmarkManager.isSafeBookmarkUrl("http://example.com/path"))
        assertFalse(BookmarkManager.isSafeBookmarkUrl("javascript:alert(1)"))
        assertFalse(BookmarkManager.isSafeBookmarkUrl("data:text/html,<script>alert(1)</script>"))
        assertFalse(BookmarkManager.isSafeBookmarkUrl("file:///etc/passwd"))
        assertFalse(BookmarkManager.isSafeBookmarkUrl("content://com.tkno.ren.fileprovider/x"))
        assertFalse(BookmarkManager.isSafeBookmarkUrl("about:blank"))
    }

    @Test
    fun testNetscapeHtmlParsingUsesRealParser() {
        val sampleNetscapeHtml = """
            <!DOCTYPE NETSCAPE-Bookmark-file-1>
            <META HTTP-EQUIV="Content-Type" CONTENT="text/html; charset=UTF-8">
            <TITLE>Bookmarks</TITLE>
            <H1>Bookmarks</H1>
            <DL><p>
                <DT><A HREF="https://duckduckgo.com" ADD_DATE="1600000000">DuckDuckGo</A>
                <DT><H3 ADD_DATE="1600000010">Search Engines</H3>
                <DL><p>
                    <DT><A HREF="https://google.com" ADD_DATE="1600000020">Google &amp; Search</A>
                    <DT><A HREF="https://bing.com" ADD_DATE="1600000030">Bing &quot;Engine&quot; &#x21;</A>
                    <DT><A HREF="javascript:alert(1)" ADD_DATE="1600000035">Evil</A>
                </DL><p>
                <DT><A HREF="https://github.com" ADD_DATE="1600000040">GitHub</A>
            </DL><p>
        """.trimIndent()

        val (folders, bookmarks) = BookmarkManager.parseNetscapeHtml(sampleNetscapeHtml)
        assertEquals(1, folders.size)
        assertEquals("Search Engines", folders[0].title)
        assertNull(folders[0].parentId)

        // javascript: bookmark must be rejected
        assertEquals(4, bookmarks.size)
        assertEquals("DuckDuckGo", bookmarks[0].title)
        assertNull(bookmarks[0].folderId)
        assertEquals("Google & Search", bookmarks[1].title)
        assertEquals(folders[0].id, bookmarks[1].folderId)
        assertEquals("Bing \"Engine\" !", bookmarks[2].title)
        assertEquals(folders[0].id, bookmarks[2].folderId)
        assertEquals("GitHub", bookmarks[3].title)
        assertNull(bookmarks[3].folderId)
    }

    @Test
    fun testAttributeExtractionUsesRealHelper() {
        val attrString = "HREF=\"https://github.com/hamzabellouch/ren-browser\" ADD_DATE=\"1690000000\" ICON=\"data:image/png;base64,abc\""
        assertEquals("https://github.com/hamzabellouch/ren-browser", BookmarkManager.extractAttributeValue(attrString, "HREF"))
        assertEquals("1690000000", BookmarkManager.extractAttributeValue(attrString, "ADD_DATE"))
        assertEquals("data:image/png;base64,abc", BookmarkManager.extractAttributeValue(attrString, "ICON"))
        assertNull(BookmarkManager.extractAttributeValue(attrString, "NON_EXISTENT"))
    }

    @Test
    fun testHtmlEntityEscapingUsesRealHelpers() {
        val original = "Ren Browser <Fast & \"Secure\"> 'Beta'"
        val escaped = BookmarkManager.escapeHtml(original)
        assertEquals("Ren Browser &lt;Fast &amp; &quot;Secure&quot;&gt; &#39;Beta&#39;", escaped)
        assertEquals(original, BookmarkManager.unescapeHtml(escaped))
        assertEquals("A&B <C> !", BookmarkManager.unescapeHtml("A&#38;B &lt;C&gt; &#x21;"))
        // Ensure double-unescaping does not happen
        assertEquals("&lt;script&gt;", BookmarkManager.unescapeHtml("&amp;lt;script&amp;gt;"))
    }
}
