package com.tkno.ren.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadsManagerTest {

    @Test
    fun testParseContentDispositionFilename() {
        assertEquals(
            "my video.mp4",
            DownloadsManager.parseContentDispositionFilename("""attachment; filename="my video.mp4"""")
        )
        assertEquals(
            "فيديو تجريبي.mp4",
            DownloadsManager.parseContentDispositionFilename(
                "attachment; filename*=UTF-8''%D9%81%D9%8A%D8%AF%D9%8A%D9%88%20%D8%AA%D8%AC%D8%B1%D9%8A%D8%A8%D9%8A.mp4"
            )
        )
        assertEquals(
            "clip.webm",
            DownloadsManager.parseContentDispositionFilename("inline; filename=clip.webm")
        )
        assertNull(DownloadsManager.parseContentDispositionFilename(null))
    }

    @Test
    fun testSniffVideoAndCommonMagicBytes() {
        // MP4 header: [size][ftyp][isom]
        val mp4 = byteArrayOf(0x00, 0x00, 0x00, 0x18, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(), 'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte())
        assertEquals("video/mp4" to "mp4", DownloadsManager.sniffMimeAndExtension(mp4, mp4.size))

        // WebM EBML header containing "webm"
        val webm = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0x01, 'w'.code.toByte(), 'e'.code.toByte(), 'b'.code.toByte(), 'm'.code.toByte())
        assertEquals("video/webm" to "webm", DownloadsManager.sniffMimeAndExtension(webm, webm.size))

        // MKV EBML header without "webm"
        val mkv = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0x01, 'm'.code.toByte(), 'k'.code.toByte(), 'v'.code.toByte(), 's'.code.toByte())
        assertEquals("video/x-matroska" to "mkv", DownloadsManager.sniffMimeAndExtension(mkv, mkv.size))

        // PDF
        val pdf = "%PDF-1.7".toByteArray(Charsets.ISO_8859_1)
        assertEquals("application/pdf" to "pdf", DownloadsManager.sniffMimeAndExtension(pdf, pdf.size))
    }

    @Test
    fun testResolveBetterFileNameReplacesBinWithRealExtension() {
        assertEquals(
            "video.mp4",
            DownloadsManager.resolveBetterFileName(
                currentName = "video.bin",
                contentType = "video/mp4"
            )
        )
        assertEquals(
            "stream.webm",
            DownloadsManager.resolveBetterFileName(
                currentName = "stream.bin",
                contentType = "application/octet-stream",
                sniffedMime = "video/webm",
                sniffedExt = "webm"
            )
        )
        assertEquals(
            "trailer.mp4",
            DownloadsManager.resolveBetterFileName(
                currentName = "download.bin",
                contentDisposition = """attachment; filename="trailer.mp4""""
            )
        )
        assertEquals(
            "report.pdf",
            DownloadsManager.resolveBetterFileName(
                currentName = "report.pdf",
                contentType = "application/octet-stream"
            )
        )
    }

    @Test
    fun testFormatSpeedEtaAndProgressSummary() {
        assertEquals("2.0 MB/s", DownloadsManager.formatSpeed(2.0 * 1024 * 1024))
        assertEquals("512 KB/s", DownloadsManager.formatSpeed(512.0 * 1024))
        assertEquals("12s left", DownloadsManager.formatEta(12))
        assertEquals("2m 5s left", DownloadsManager.formatEta(125))
        assertEquals("1h 2m left", DownloadsManager.formatEta(3720))

        val summary = DownloadsManager.buildProgressSummary(
            progress = 50,
            bytesDownloaded = 5 * 1024 * 1024L,
            totalBytes = 10 * 1024 * 1024L,
            speedBps = 1024 * 1024.0,
            etaSeconds = 5L
        )
        assertNotNull(summary)
        assertTrue(summary.contains("50%"))
        assertTrue(summary.contains("5.0 MB / 10.0 MB"))
        assertTrue(summary.contains("1.0 MB/s"))
        assertTrue(summary.contains("5s left"))
    }

    @Test
    fun testShouldOpenAsHtmlInsteadOfDownload() {
        // workupload-style HTML challenge served on .mp4 URL without attachment header
        assertTrue(
            DownloadsManager.shouldOpenAsHtmlInsteadOfDownload(
                url = "https://example.com/8138_01_SD.mp4",
                fileName = "8138_01_SD.mp4",
                contentType = "text/html; charset=utf-8",
                contentDisposition = null
            )
        )
        // Missing/generic Content-Type whose sniffed prefix is HTML
        val htmlPrefix = "<!DOCTYPE html><html><head>".toByteArray(Charsets.UTF_8)
        assertTrue(
            DownloadsManager.shouldOpenAsHtmlInsteadOfDownload(
                url = "https://example.com/file.zip",
                fileName = "file.zip",
                contentType = "application/octet-stream",
                contentDisposition = null,
                sniffedBytes = htmlPrefix,
                sniffLen = htmlPrefix.size
            )
        )
        // Real binary video download must stay a download
        val mp4Prefix = byteArrayOf(0, 0, 0, 0x18, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte())
        org.junit.Assert.assertFalse(
            DownloadsManager.shouldOpenAsHtmlInsteadOfDownload(
                url = "https://example.com/video.mp4",
                fileName = "video.mp4",
                contentType = "video/mp4",
                contentDisposition = null,
                sniffedBytes = mp4Prefix,
                sniffLen = mp4Prefix.size
            )
        )
        // Explicit attachment header must still download
        org.junit.Assert.assertFalse(
            DownloadsManager.shouldOpenAsHtmlInsteadOfDownload(
                url = "https://example.com/video.mp4",
                fileName = "video.mp4",
                contentType = "text/html",
                contentDisposition = """attachment; filename="video.mp4""""
            )
        )
        // Intentional HTML file download must still download
        org.junit.Assert.assertFalse(
            DownloadsManager.shouldOpenAsHtmlInsteadOfDownload(
                url = "https://example.com/page.html",
                fileName = "page.html",
                contentType = "text/html",
                contentDisposition = null
            )
        )
    }
}
