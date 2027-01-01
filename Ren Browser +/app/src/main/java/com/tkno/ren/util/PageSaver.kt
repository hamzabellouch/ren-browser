package com.tkno.ren.util

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import com.tkno.ren.BuildConfig
import com.tkno.ren.rentor.RenTorEngine
import com.tkno.ren.rentor.RenTorHttpClient
import com.tkno.ren.rentor.RenTorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Saves the active WebView page as a self-contained HTML file that preserves
 * layout, colors, CSS rules, SVGs, canvases, form values, and images offline.
 * Routes external resource fetches through Tor when traffic is locked to Tor.
 */
object PageSaver {

    private const val CHUNK_SIZE = 200_000
    private const val MAX_HTML_CHARS = 18_000_000
    private const val MAX_STYLESHEETS = 15
    private const val MAX_SINGLE_CSS_BYTES = 1_000_000
    private const val MAX_TOTAL_CSS_BYTES = 4_000_000
    private const val MAX_IMAGES = 30
    private const val MAX_SINGLE_IMAGE_BYTES = 512_000
    private const val MAX_TOTAL_IMAGE_BYTES = 5_000_000
    private const val MAX_REDIRECTS = 4
    private const val MAX_OPEN_HTML_BYTES = 20 * 1024 * 1024

    private val CSS_URL_REGEX = Regex("""url\(\s*(['"]?)([^'")]+)\1\s*\)""", RegexOption.IGNORE_CASE)
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    fun saveWebViewAsCompleteHtml(
        context: Context,
        webView: WebView,
        pageUrl: String,
        sanitizedTitle: String,
        fileName: String,
        isIncognito: Boolean,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val appContext = context.applicationContext
        val userAgent = runCatching { webView.settings.userAgentString }.getOrNull()
            ?: runCatching { WebSettings.getDefaultUserAgent(appContext) }.getOrNull()
            ?: "Mozilla/5.0 (Android; Mobile)"

        val serializerScript = buildSerializerScript()
        webView.evaluateJavascript(serializerScript) { metaJsonRaw ->
            val metaObj = decodeJsonObject(metaJsonRaw)
            if (metaObj == null || metaObj.optInt("length", 0) <= 0) {
                onComplete(false, null)
                return@evaluateJavascript
            }

            val totalLength = metaObj.optInt("length", 0).coerceAtMost(MAX_HTML_CHARS)
            val extCssJson = metaObj.optJSONArray("externalCss") ?: JSONArray()
            val extImgsJson = metaObj.optJSONArray("externalImgs") ?: JSONArray()
            val extCssUrls = jsonArrayToList(extCssJson)
            val extImgUrls = jsonArrayToList(extImgsJson)

            readHtmlChunks(webView, totalLength) { rawHtml ->
                webView.evaluateJavascript("try { delete window.__renSavedHtmlBuf; } catch(e) {}", null)

                if (rawHtml.isBlank()) {
                    onComplete(false, null)
                    return@readHtmlChunks
                }

                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        var finalHtml = rawHtml
                        if (extCssUrls.isNotEmpty()) {
                            finalHtml = inlineExternalStylesheets(
                                appContext = appContext,
                                html = finalHtml,
                                cssUrls = extCssUrls.take(MAX_STYLESHEETS),
                                pageUrl = pageUrl,
                                userAgent = userAgent,
                                isIncognito = isIncognito
                            )
                        }
                        if (extImgUrls.isNotEmpty()) {
                            finalHtml = inlineExternalImages(
                                appContext = appContext,
                                html = finalHtml,
                                imgUrls = extImgUrls.take(MAX_IMAGES),
                                pageUrl = pageUrl,
                                userAgent = userAgent,
                                isIncognito = isIncognito
                            )
                        }
                        finalHtml = finalHtml.replace(Regex("""data-ren-ext-css="[^"]*""""), "")
                        finalHtml = finalHtml.replace(Regex("""data-ren-ext-img="[^"]*""""), "")

                        val htmlWithDoctype = if (finalHtml.trimStart().startsWith("<!doctype", ignoreCase = true)) {
                            finalHtml
                        } else {
                            "<!DOCTYPE html>\n$finalHtml"
                        }

                        val htmlBytes = htmlWithDoctype.toByteArray(Charsets.UTF_8)
                        val savedPath = writeHtmlFile(appContext, fileName, htmlBytes)
                        if (savedPath != null && !isIncognito) {
                            DownloadsManager.addSavedPageDownload(
                                context = appContext,
                                title = sanitizedTitle,
                                originalUrl = pageUrl,
                                filePath = savedPath,
                                fileSize = htmlBytes.size.toLong(),
                                fileName = fileName,
                                mimeType = "text/html"
                            )
                        }
                        mainHandler.post { onComplete(savedPath != null, savedPath) }
                    } catch (e: Exception) {
                        e.printStackTrace()
                        mainHandler.post { onComplete(false, null) }
                    }
                }
            }
        }
    }

    fun openSavedHtmlInWebView(
        context: Context,
        webView: WebView,
        pathOrUri: String,
        fallbackBaseUrl: String?,
        onResult: (Boolean) -> Unit
    ) {
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            val html = try {
                val inputStream: InputStream? = when {
                    pathOrUri.startsWith("content://") -> {
                        appContext.contentResolver.openInputStream(Uri.parse(pathOrUri))
                    }
                    pathOrUri.startsWith("file://") -> {
                        val path = Uri.parse(pathOrUri).path
                        if (!path.isNullOrBlank()) File(path).inputStream() else null
                    }
                    else -> {
                        val f = File(pathOrUri)
                        if (f.exists()) f.inputStream() else null
                    }
                }
                inputStream?.use { stream ->
                    readBytesCapped(stream, MAX_OPEN_HTML_BYTES)?.toString(Charsets.UTF_8)
                }
            } catch (_: Exception) {
                null
            }

            withContext(Dispatchers.Main) {
                if (!html.isNullOrBlank()) {
                    val base = fallbackBaseUrl?.takeIf {
                        it.startsWith("https://", ignoreCase = true) ||
                            it.startsWith("http://", ignoreCase = true)
                    }
                    webView.loadDataWithBaseURL(base, html, "text/html", "UTF-8", null)
                    onResult(true)
                } else {
                    onResult(false)
                }
            }
        }
    }

    internal fun resolveCssUrls(css: String, baseUrl: String): String {
        if (css.isBlank() || baseUrl.isBlank()) return css
        val base = runCatching { URL(baseUrl) }.getOrNull() ?: return css
        return CSS_URL_REGEX.replace(css) { match ->
            val quote = match.groupValues[1]
            val rawRef = match.groupValues[2].trim()
            if (rawRef.isEmpty() ||
                rawRef.startsWith("data:", ignoreCase = true) ||
                rawRef.startsWith("blob:", ignoreCase = true) ||
                rawRef.startsWith("#") ||
                rawRef.startsWith("http://", ignoreCase = true) ||
                rawRef.startsWith("https://", ignoreCase = true)
            ) {
                match.value
            } else {
                val resolved = runCatching { URL(base, rawRef).toString() }.getOrNull() ?: rawRef
                val q = quote.ifEmpty { "\"" }
                "url($q$resolved$q)"
            }
        }
    }

    private fun readHtmlChunks(
        webView: WebView,
        totalLength: Int,
        onDone: (String) -> Unit
    ) {
        val sb = StringBuilder(totalLength.coerceAtLeast(1024))
        fun fetchChunk(offset: Int) {
            if (offset >= totalLength) {
                onDone(sb.toString())
                return
            }
            val end = (offset + CHUNK_SIZE).coerceAtMost(totalLength)
            webView.evaluateJavascript(
                "(function(){ return window.__renSavedHtmlBuf ? window.__renSavedHtmlBuf.slice($offset, $end) : ''; })();"
            ) { chunkRaw ->
                val chunk = decodeJsonString(chunkRaw)
                if (chunk == null) {
                    onDone(sb.toString())
                    return@evaluateJavascript
                }
                sb.append(chunk)
                if (end >= totalLength) {
                    onDone(sb.toString())
                } else {
                    fetchChunk(end)
                }
            }
        }
        fetchChunk(0)
    }

    private fun inlineExternalStylesheets(
        appContext: Context,
        html: String,
        cssUrls: List<String>,
        pageUrl: String,
        userAgent: String,
        isIncognito: Boolean
    ): String {
        var result = html
        var totalBytes = 0
        for (cssUrl in cssUrls) {
            if (totalBytes >= MAX_TOTAL_CSS_BYTES) break
            val fetched = fetchUrlBytes(
                appContext = appContext,
                urlStr = cssUrl,
                referer = pageUrl,
                userAgent = userAgent,
                isIncognito = isIncognito,
                maxBytes = (MAX_SINGLE_CSS_BYTES).coerceAtMost(MAX_TOTAL_CSS_BYTES - totalBytes)
            ) ?: continue
            val cssText = fetched.first.toString(Charsets.UTF_8)
            if (cssText.isBlank()) continue
            totalBytes += fetched.first.size
            val resolvedCss = resolveCssUrls(cssText, cssUrl)
                .replace("</style", "<\\/style", ignoreCase = true)
            val markerRegex = Regex("""<link\b[^>]*data-ren-ext-css="${Regex.escape(cssUrl)}"[^>]*/?>""", RegexOption.IGNORE_CASE)
            val replacement = "<style data-ren-inlined-from=\"${escapeAttr(cssUrl)}\">\n$resolvedCss\n</style>"
            result = markerRegex.replace(result) { replacement }
        }
        return result
    }

    private fun inlineExternalImages(
        appContext: Context,
        html: String,
        imgUrls: List<String>,
        pageUrl: String,
        userAgent: String,
        isIncognito: Boolean
    ): String {
        var result = html
        var totalBytes = 0
        for (imgUrl in imgUrls) {
            if (totalBytes >= MAX_TOTAL_IMAGE_BYTES) break
            val fetched = fetchUrlBytes(
                appContext = appContext,
                urlStr = imgUrl,
                referer = pageUrl,
                userAgent = userAgent,
                isIncognito = isIncognito,
                maxBytes = MAX_SINGLE_IMAGE_BYTES.coerceAtMost(MAX_TOTAL_IMAGE_BYTES - totalBytes)
            ) ?: continue
            val bytes = fetched.first
            val rawMime = fetched.second?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT) ?: ""
            if (bytes.isEmpty() || (!rawMime.startsWith("image/") && !looksLikeImage(bytes))) continue
            val mime = if (rawMime.startsWith("image/")) rawMime else guessImageMime(bytes)
            totalBytes += bytes.size
            val dataUri = "data:$mime;base64,${Base64.encodeToString(bytes, Base64.NO_WRAP)}"
            val markerRegex = Regex("""src="${Regex.escape(imgUrl)}"([^>]*data-ren-ext-img="${Regex.escape(imgUrl)}")""", RegexOption.IGNORE_CASE)
            result = markerRegex.replace(result) { m ->
                "src=\"$dataUri\"${m.groupValues[1]}"
            }
        }
        return result
    }

    private fun fetchUrlBytes(
        appContext: Context,
        urlStr: String,
        referer: String,
        userAgent: String,
        isIncognito: Boolean,
        maxBytes: Int
    ): Pair<ByteArray, String?>? {
        if (maxBytes <= 0) return null
        val useTor = BuildConfig.HAS_TOR && RenTorManager.isTrafficLockedToTor(appContext)
        if (useTor && (RenTorManager.isWaitingForTor(appContext) || !RenTorEngine.isConnected)) {
            // Fail closed to avoid any clearnet leak while Tor is locked/disconnected
            return null
        }
        val torHost = if (useTor) RenTorManager.getProxyHost(appContext) else ""
        val torPort = if (useTor) RenTorManager.getProxyPort(appContext) else 0

        var currentUrl = urlStr
        var redirects = 0
        val initialHost = runCatching { URL(urlStr).host }.getOrNull() ?: return null

        while (redirects <= MAX_REDIRECTS) {
            val parsed = runCatching { URL(currentUrl) }.getOrNull() ?: return null
            val proto = parsed.protocol.lowercase(Locale.ROOT)
            if (proto != "http" && proto != "https") return null
            if (!useTor && RenTorManager.isOnionUrl(currentUrl)) return null
            if (proto == "http" && !RenTorManager.isOnionUrl(currentUrl) && SiteConfigManager.isHttpsOnlyMode(appContext)) return null
            if (!SiteConfigManager.isLocalNetworkAccessAllowed(appContext) &&
                SiteConfigManager.isLocalNetworkTarget(currentUrl)
            ) {
                return null
            }

            val reqHeaders = mutableMapOf("User-Agent" to userAgent)
            if (!isIncognito && parsed.host.equals(initialHost, ignoreCase = true)) {
                runCatching { CookieManager.getInstance().getCookie(currentUrl) }
                    .getOrNull()?.takeIf { it.isNotBlank() }?.let {
                        reqHeaders["Cookie"] = it
                    }
            }
            if (referer.startsWith("http", ignoreCase = true)) {
                reqHeaders["Referer"] = referer
            }

            if (useTor) {
                var torResp: RenTorHttpClient.TorHttpResponse? = null
                try {
                    if (!RenTorEngine.isConnected) return null
                    torResp = RenTorHttpClient.openGet(
                        url = currentUrl,
                        proxyHost = torHost,
                        proxyPort = torPort,
                        headers = reqHeaders,
                        connectTimeoutMs = 8000,
                        readTimeoutMs = 10000
                    )
                    val code = torResp.statusCode
                    if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                        code == HttpURLConnection.HTTP_MOVED_TEMP ||
                        code == HttpURLConnection.HTTP_SEE_OTHER ||
                        code == 307 || code == 308
                    ) {
                        val loc = torResp.header("location") ?: return null
                        val nextUrl = runCatching { URL(parsed, loc).toString() }.getOrNull() ?: return null
                        if (proto == "https" && nextUrl.startsWith("http://", ignoreCase = true)) return null
                        currentUrl = nextUrl
                        redirects++
                        continue
                    }
                    if (code !in 200..299) return null
                    val len = torResp.header("content-length")?.toLongOrNull() ?: -1L
                    if (len > maxBytes) return null
                    val contentType = torResp.header("content-type")
                    val bytes = readBytesCapped(torResp.bodyStream, maxBytes) ?: return null
                    return bytes to contentType
                } catch (_: Exception) {
                    return null
                } finally {
                    try { torResp?.close() } catch (_: Exception) {}
                }
            } else {
                var conn: HttpURLConnection? = null
                var input: InputStream? = null
                try {
                    conn = (parsed.openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = false
                        connectTimeout = 5000
                        readTimeout = 7000
                        for ((k, v) in reqHeaders) {
                            setRequestProperty(k, v)
                        }
                    }
                    conn.connect()
                    val code = conn.responseCode
                    if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                        code == HttpURLConnection.HTTP_MOVED_TEMP ||
                        code == HttpURLConnection.HTTP_SEE_OTHER ||
                        code == 307 || code == 308
                    ) {
                        val loc = conn.getHeaderField("Location") ?: return null
                        val nextUrl = runCatching { URL(parsed, loc).toString() }.getOrNull() ?: return null
                        if (proto == "https" && nextUrl.startsWith("http://", ignoreCase = true)) return null
                        currentUrl = nextUrl
                        redirects++
                        continue
                    }
                    if (code !in 200..299) return null
                    val len = conn.contentLengthLong
                    if (len > maxBytes) return null
                    val contentType = conn.getHeaderField("Content-Type")
                    input = conn.inputStream
                    val bytes = readBytesCapped(input, maxBytes) ?: return null
                    return bytes to contentType
                } catch (_: Exception) {
                    return null
                } finally {
                    try { input?.close() } catch (_: Exception) {}
                    try { conn?.disconnect() } catch (_: Exception) {}
                }
            }
        }
        return null
    }

    private fun readBytesCapped(stream: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16384)
        var total = 0
        while (true) {
            val read = stream.read(buf)
            if (read == -1) break
            total += read
            if (total > maxBytes) return null
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    private fun looksLikeImage(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        return (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) ||
            (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) ||
            (b0 == 0x47 && b1 == 0x49 && b2 == 0x46) ||
            (b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46)
    }

    private fun guessImageMime(bytes: ByteArray): String {
        if (bytes.size < 4) return "image/png"
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        return when {
            b0 == 0xFF && b1 == 0xD8 -> "image/jpeg"
            b0 == 0x47 && b1 == 0x49 -> "image/gif"
            b0 == 0x52 && b1 == 0x49 -> "image/webp"
            else -> "image/png"
        }
    }

    private fun writeHtmlFile(appContext: Context, fileName: String, bytes: ByteArray): String? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "text/html")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = appContext.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return null
            try {
                appContext.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(bytes)
                    out.flush()
                } ?: run {
                    appContext.contentResolver.delete(uri, null, null)
                    return null
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                appContext.contentResolver.update(uri, values, null, null)
                uri.toString()
            } catch (e: Exception) {
                runCatching { appContext.contentResolver.delete(uri, null, null) }
                null
            }
        } else {
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!downloadsDir.exists()) downloadsDir.mkdirs()
            val targetFile = File(downloadsDir, fileName)
            targetFile.writeBytes(bytes)
            MediaScannerConnection.scanFile(
                appContext,
                arrayOf(targetFile.absolutePath),
                arrayOf("text/html"),
                null
            )
            targetFile.absolutePath
        }
    }

    private fun decodeJsonObject(raw: String?): JSONObject? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return runCatching {
            val parsed = JSONTokener(raw).nextValue()
            when (parsed) {
                is JSONObject -> parsed
                is String -> JSONObject(parsed)
                else -> null
            }
        }.getOrNull()
    }

    private fun decodeJsonString(raw: String?): String? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull()
    }

    private fun jsonArrayToList(arr: JSONArray): List<String> {
        val list = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optString(i)
            if (item.isNotBlank()) list.add(item)
        }
        return list
    }

    private fun escapeAttr(value: String): String {
        return value
            .replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
    }

    private fun buildSerializerScript(): String {
        return """
            (function() {
                try {
                    var docEl = document.documentElement;
                    if (!docEl) return JSON.stringify({ length: 0 });
                    var baseHref = document.baseURI || window.location.href || '';

                    function absUrl(raw, base) {
                        if (!raw) return '';
                        raw = String(raw).trim();
                        if (!raw || raw.indexOf('data:') === 0 || raw.indexOf('blob:') === 0 ||
                            raw.indexOf('#') === 0 || raw.indexOf('javascript:') === 0 ||
                            raw.indexOf('mailto:') === 0 || raw.indexOf('tel:') === 0) return raw;
                        try { return new URL(raw, base || baseHref).href; } catch (e) { return raw; }
                    }

                    function rewriteCssUrls(css, base) {
                        if (!css) return '';
                        return css.replace(/url\(\s*(['"]?)([^'")]+)\1\s*\)/gi, function(m, q, u) {
                            var resolved = absUrl(u, base);
                            if (resolved === u) return m;
                            var quote = q || '"';
                            return 'url(' + quote + resolved + quote + ')';
                        });
                    }

                    var liveCanvases = document.querySelectorAll('canvas');
                    var liveInputs = document.querySelectorAll('input, textarea, select');
                    var liveImgs = document.querySelectorAll('img');
                    var liveSvgs = document.querySelectorAll('svg');
                    var htmlCs = window.getComputedStyle(docEl);
                    var bodyCs = document.body ? window.getComputedStyle(document.body) : null;

                    var clone = docEl.cloneNode(true);
                    var cloneHead = clone.querySelector('head');
                    if (!cloneHead) {
                        cloneHead = document.createElement('head');
                        clone.insertBefore(cloneHead, clone.firstChild);
                    }

                    var removeNodes = clone.querySelectorAll('script, meta[http-equiv="Content-Security-Policy"], meta[http-equiv="content-security-policy"]');
                    for (var r = 0; r < removeNodes.length; r++) {
                        removeNodes[r].parentNode.removeChild(removeNodes[r]);
                    }

                    try {
                        if (htmlCs) {
                            if (htmlCs.backgroundColor && htmlCs.backgroundColor !== 'rgba(0, 0, 0, 0)' && !clone.style.backgroundColor) {
                                clone.style.backgroundColor = htmlCs.backgroundColor;
                            }
                            if (htmlCs.direction && !clone.getAttribute('dir')) {
                                clone.setAttribute('dir', htmlCs.direction);
                            }
                        }
                        var cloneBody = clone.querySelector('body');
                        if (cloneBody && bodyCs) {
                            if (bodyCs.backgroundColor && bodyCs.backgroundColor !== 'rgba(0, 0, 0, 0)' && !cloneBody.style.backgroundColor) {
                                cloneBody.style.backgroundColor = bodyCs.backgroundColor;
                            }
                            if (bodyCs.color && !cloneBody.style.color) {
                                cloneBody.style.color = bodyCs.color;
                            }
                            if (bodyCs.fontFamily && !cloneBody.style.fontFamily) {
                                cloneBody.style.fontFamily = bodyCs.fontFamily;
                            }
                            if (bodyCs.backgroundImage && bodyCs.backgroundImage !== 'none' && !cloneBody.style.backgroundImage) {
                                cloneBody.style.backgroundImage = rewriteCssUrls(bodyCs.backgroundImage, baseHref);
                            }
                        }
                    } catch (e) {}

                    var cloneInputs = clone.querySelectorAll('input, textarea, select');
                    for (var i = 0; i < Math.min(liveInputs.length, cloneInputs.length); i++) {
                        var li = liveInputs[i], ci = cloneInputs[i];
                        var tag = li.tagName.toLowerCase();
                        if (tag === 'input') {
                            var type = (li.type || '').toLowerCase();
                            if (type === 'checkbox' || type === 'radio') {
                                if (li.checked) ci.setAttribute('checked', 'checked'); else ci.removeAttribute('checked');
                            } else if (type !== 'password') {
                                ci.setAttribute('value', li.value || '');
                            }
                        } else if (tag === 'textarea') {
                            ci.textContent = li.value || '';
                        } else if (tag === 'select') {
                            var lopts = li.options, copts = ci.options;
                            for (var o = 0; o < Math.min(lopts.length, copts.length); o++) {
                                if (lopts[o].selected) copts[o].setAttribute('selected', 'selected');
                                else copts[o].removeAttribute('selected');
                            }
                        }
                    }

                    var cloneCanvases = clone.querySelectorAll('canvas');
                    for (var c = 0; c < Math.min(liveCanvases.length, cloneCanvases.length); c++) {
                        try {
                            var lc = liveCanvases[c], cc = cloneCanvases[c];
                            if (lc.width > 0 && lc.height > 0) {
                                var dataUrl = lc.toDataURL('image/png');
                                var imgRepl = document.createElement('img');
                                imgRepl.src = dataUrl;
                                if (cc.className) imgRepl.className = cc.className;
                                if (cc.getAttribute('style')) imgRepl.setAttribute('style', cc.getAttribute('style'));
                                imgRepl.style.width = (lc.clientWidth || lc.width) + 'px';
                                imgRepl.style.height = (lc.clientHeight || lc.height) + 'px';
                                cc.parentNode.replaceChild(imgRepl, cc);
                            }
                        } catch (e) {}
                    }

                    var cloneSvgs = clone.querySelectorAll('svg');
                    for (var s = 0; s < Math.min(liveSvgs.length, cloneSvgs.length); s++) {
                        try {
                            var lcs = window.getComputedStyle(liveSvgs[s]);
                            if (!cloneSvgs[s].getAttribute('xmlns')) {
                                cloneSvgs[s].setAttribute('xmlns', 'http://www.w3.org/2000/svg');
                            }
                            if (lcs && lcs.color && !cloneSvgs[s].style.color) {
                                cloneSvgs[s].style.color = lcs.color;
                            }
                            if (lcs && lcs.fill && lcs.fill !== 'none' && !cloneSvgs[s].getAttribute('fill') && !cloneSvgs[s].style.fill) {
                                cloneSvgs[s].style.fill = lcs.fill;
                            }
                        } catch (e) {}
                    }

                    var extImgs = [];
                    var extImgSeen = {};
                    var cloneImgs = clone.querySelectorAll('img');
                    for (var im = 0; im < cloneImgs.length; im++) {
                        var cim = cloneImgs[im];
                        var lim = liveImgs[im];
                        var srcCandidate = (lim && (lim.currentSrc || lim.src)) || cim.getAttribute('src') || cim.getAttribute('data-src') || cim.getAttribute('data-lazy-src') || '';
                        if (!srcCandidate) continue;
                        var fullSrc = absUrl(srcCandidate, baseHref);
                        if (fullSrc.indexOf('data:') === 0) {
                            cim.setAttribute('src', fullSrc);
                            cim.removeAttribute('srcset');
                            continue;
                        }
                        var inlined = false;
                        if (lim && lim.complete && lim.naturalWidth > 0 && lim.naturalWidth <= 900 && lim.naturalHeight <= 900 && im < 25) {
                            try {
                                var cv = document.createElement('canvas');
                                cv.width = lim.naturalWidth;
                                cv.height = lim.naturalHeight;
                                var ctx = cv.getContext('2d');
                                ctx.drawImage(lim, 0, 0);
                                var imgData = (lim.naturalWidth * lim.naturalHeight > 160000)
                                    ? cv.toDataURL('image/jpeg', 0.85)
                                    : cv.toDataURL('image/png');
                                if (imgData.length < 320000) {
                                    cim.setAttribute('src', imgData);
                                    cim.removeAttribute('srcset');
                                    inlined = true;
                                }
                            } catch (e) {}
                        }
                        if (!inlined) {
                            cim.setAttribute('src', fullSrc);
                            cim.removeAttribute('srcset');
                            if ((fullSrc.indexOf('https://') === 0 || fullSrc.indexOf('http://') === 0) && extImgs.length < $MAX_IMAGES && !extImgSeen[fullSrc]) {
                                var rect = lim ? lim.getBoundingClientRect() : null;
                                if (!rect || (rect.width >= 20 && rect.height >= 20)) {
                                    extImgSeen[fullSrc] = true;
                                    extImgs.push(fullSrc);
                                    cim.setAttribute('data-ren-ext-img', fullSrc);
                                }
                            }
                        }
                    }

                    var linkEls = clone.querySelectorAll('a[href], area[href], video[poster], source[src], use[href]');
                    for (var le = 0; le < linkEls.length; le++) {
                        var el = linkEls[le];
                        if (el.hasAttribute('href')) el.setAttribute('href', absUrl(el.getAttribute('href'), baseHref));
                        if (el.hasAttribute('src')) el.setAttribute('src', absUrl(el.getAttribute('src'), baseHref));
                        if (el.hasAttribute('poster')) el.setAttribute('poster', absUrl(el.getAttribute('poster'), baseHref));
                    }

                    var styledEls = clone.querySelectorAll('[style]');
                    for (var st = 0; st < styledEls.length; st++) {
                        var sAttr = styledEls[st].getAttribute('style');
                        if (sAttr && sAttr.indexOf('url(') !== -1) {
                            styledEls[st].setAttribute('style', rewriteCssUrls(sAttr, baseHref));
                        }
                    }

                    var extCss = [];
                    var extCssSeen = {};
                    var cloneLinks = clone.querySelectorAll('link[rel~="stylesheet"]');
                    var cloneStyles = clone.querySelectorAll('style');
                    var sheets = document.styleSheets;
                    var inlinedStyleTexts = [];

                    for (var sh = 0; sh < sheets.length; sh++) {
                        var sheet = sheets[sh];
                        if (sheet.disabled) continue;
                        var owner = sheet.ownerNode;
                        var sheetBase = sheet.href || baseHref;
                        var cssText = '';
                        var readable = false;
                        try {
                            var rules = sheet.cssRules;
                            if (rules) {
                                readable = true;
                                var buf = [];
                                for (var rr = 0; rr < rules.length; rr++) {
                                    buf.push(rules[rr].cssText);
                                }
                                cssText = rewriteCssUrls(buf.join('\n'), sheetBase);
                            }
                        } catch (e) {
                            readable = false;
                        }
                        if (readable && cssText) {
                            if (owner && owner.tagName && owner.tagName.toLowerCase() === 'style') {
                                var cssIdx = -1;
                                var liveStyles = document.querySelectorAll('style');
                                for (var ls = 0; ls < liveStyles.length; ls++) {
                                    if (liveStyles[ls] === owner) { cssIdx = ls; break; }
                                }
                                if (cssIdx >= 0 && cssIdx < cloneStyles.length) {
                                    cloneStyles[cssIdx].textContent = cssText;
                                } else {
                                    inlinedStyleTexts.push(cssText);
                                }
                            } else if (owner && owner.tagName && owner.tagName.toLowerCase() === 'link' && sheet.href) {
                                var fullCssHref = absUrl(sheet.href, baseHref);
                                var matched = false;
                                for (var cl = 0; cl < cloneLinks.length; cl++) {
                                    var clHref = absUrl(cloneLinks[cl].getAttribute('href'), baseHref);
                                    if (clHref === fullCssHref) {
                                        var newSt = document.createElement('style');
                                        if (cloneLinks[cl].getAttribute('media')) {
                                            newSt.setAttribute('media', cloneLinks[cl].getAttribute('media'));
                                        }
                                        newSt.textContent = cssText;
                                        cloneLinks[cl].parentNode.replaceChild(newSt, cloneLinks[cl]);
                                        matched = true;
                                        break;
                                    }
                                }
                                if (!matched) inlinedStyleTexts.push(cssText);
                            } else {
                                inlinedStyleTexts.push(cssText);
                            }
                        } else if (sheet.href) {
                            var extUrl = absUrl(sheet.href, baseHref);
                            if ((extUrl.indexOf('https://') === 0 || extUrl.indexOf('http://') === 0) && extCss.length < $MAX_STYLESHEETS && !extCssSeen[extUrl]) {
                                extCssSeen[extUrl] = true;
                                extCss.push(extUrl);
                                for (var cl2 = 0; cl2 < cloneLinks.length; cl2++) {
                                    var clHref2 = absUrl(cloneLinks[cl2].getAttribute('href'), baseHref);
                                    if (clHref2 === extUrl) {
                                        cloneLinks[cl2].setAttribute('href', extUrl);
                                        cloneLinks[cl2].setAttribute('data-ren-ext-css', extUrl);
                                    }
                                }
                            }
                        }
                    }

                    cloneLinks = clone.querySelectorAll('link[rel~="stylesheet"]');
                    for (var cl3 = 0; cl3 < cloneLinks.length; cl3++) {
                        var rawHref = cloneLinks[cl3].getAttribute('href');
                        if (!rawHref) continue;
                        var absCss = absUrl(rawHref, baseHref);
                        cloneLinks[cl3].setAttribute('href', absCss);
                        if (!cloneLinks[cl3].hasAttribute('data-ren-ext-css') &&
                            (absCss.indexOf('https://') === 0 || absCss.indexOf('http://') === 0) &&
                            extCss.length < $MAX_STYLESHEETS && !extCssSeen[absCss]) {
                            extCssSeen[absCss] = true;
                            extCss.push(absCss);
                            cloneLinks[cl3].setAttribute('data-ren-ext-css', absCss);
                        }
                    }

                    if (inlinedStyleTexts.length > 0) {
                        var extraStyle = document.createElement('style');
                        extraStyle.setAttribute('data-ren-extra-styles', 'true');
                        extraStyle.textContent = inlinedStyleTexts.join('\n');
                        cloneHead.appendChild(extraStyle);
                    }

                    if (!cloneHead.querySelector('meta[charset]')) {
                        var metaCh = document.createElement('meta');
                        metaCh.setAttribute('charset', 'UTF-8');
                        cloneHead.insertBefore(metaCh, cloneHead.firstChild);
                    }
                    var existingBase = cloneHead.querySelector('base');
                    if (existingBase) existingBase.parentNode.removeChild(existingBase);
                    if (baseHref && (baseHref.indexOf('http://') === 0 || baseHref.indexOf('https://') === 0)) {
                        var baseEl = document.createElement('base');
                        baseEl.setAttribute('href', baseHref);
                        cloneHead.insertBefore(baseEl, cloneHead.firstChild);
                    }

                    var allEls = clone.querySelectorAll('*');
                    for (var k = 0; k < allEls.length; k++) {
                        var attrs = allEls[k].attributes;
                        for (var a = attrs.length - 1; a >= 0; a--) {
                            var nm = attrs[a].name.toLowerCase();
                            if (nm.indexOf('on') === 0 && nm.length > 2) {
                                allEls[k].removeAttribute(attrs[a].name);
                            }
                        }
                    }

                    var finalHtml = '<!DOCTYPE html>\n' + clone.outerHTML;
                    if (finalHtml.length > $MAX_HTML_CHARS) {
                        finalHtml = finalHtml.slice(0, $MAX_HTML_CHARS);
                    }
                    window.__renSavedHtmlBuf = finalHtml;
                    return JSON.stringify({
                        length: finalHtml.length,
                        externalCss: extCss,
                        externalImgs: extImgs
                    });
                } catch (err) {
                    var fallback = document.documentElement ? ('<!DOCTYPE html>\n' + document.documentElement.outerHTML) : '';
                    window.__renSavedHtmlBuf = fallback;
                    return JSON.stringify({ length: fallback.length, externalCss: [], externalImgs: [] });
                }
            })();
        """.trimIndent()
    }
}
