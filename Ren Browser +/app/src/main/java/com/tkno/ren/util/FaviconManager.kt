package com.tkno.ren.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import androidx.core.content.ContextCompat
import com.tkno.ren.BuildConfig
import com.tkno.ren.R
import com.tkno.ren.rentor.RenTorManager
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors

object FaviconManager {

    private const val MAX_FAVICON_BYTES = 2 * 1024 * 1024 // 2 MB
    private const val MAX_FAVICON_DIMENSION = 256
    private const val MAX_REDIRECTS = 3

    private val executor = Executors.newFixedThreadPool(4)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val memoryCache: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(4 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    fun trimMemory() {
        memoryCache.evictAll()
    }

    private fun isFetchableUrl(url: String): Boolean {
        val lower = url.trim().lowercase(Locale.ROOT)
        if (lower.isEmpty() || lower == "about:blank" || lower == "blank page") return false
        return !lower.startsWith("about:") &&
            !lower.startsWith("javascript:") &&
            !lower.startsWith("file:") &&
            !lower.startsWith("content:") &&
            !lower.startsWith("data:") &&
            !lower.startsWith("blob:") &&
            !lower.startsWith("chrome:")
    }

    private fun domainToFileName(domain: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(domain.toByteArray(Charsets.UTF_8))
        val hex = buildString(digest.size * 2) {
            for (b in digest) {
                append(String.format(Locale.ROOT, "%02x", b))
            }
        }
        return "$hex.png"
    }

    fun extractDomain(url: String): String {
        if (!isFetchableUrl(url)) return ""
        return try {
            val uri = URI(if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) "https://$url" else url)
            val host = uri.host ?: ""
            host.removePrefix("www.").removePrefix("m.").lowercase(Locale.ROOT)
        } catch (_: Exception) {
            val clean = url.replace("https://", "", true)
                .replace("http://", "", true)
                .split("/")
                .firstOrNull() ?: url
            clean.removePrefix("www.").removePrefix("m.").lowercase(Locale.ROOT)
        }
    }

    fun getKnownIconRes(url: String): Int? {
        val trimmed = url.trim()
        if (trimmed.isBlank() || trimmed.equals("about:blank", ignoreCase = true) || trimmed.equals("Blank page", ignoreCase = true)) {
            return R.drawable.ic_google_g
        }
        val domain = extractDomain(trimmed)
        if (domain.isBlank()) return R.drawable.ic_google_g

        return when {
            domain.contains("google.") || domain == "google" || trimmed.contains("google.com/search") || trimmed.contains("/search?q=") -> R.drawable.ic_google_g
            domain.contains("youtube.com") || domain == "youtu.be" -> R.drawable.ic_youtube
            domain.contains("github.com") -> R.drawable.ic_github
            domain.contains("facebook.com") || domain == "fb.com" || domain == "messenger.com" -> R.drawable.ic_facebook
            domain.contains("instagram.com") -> R.drawable.ic_instagram
            domain.contains("reddit.com") -> R.drawable.ic_reddit
            domain.contains("linkedin.com") -> R.drawable.ic_linkedin
            domain.contains("bsky.app") || domain.contains("bluesky") -> R.drawable.ic_bluesky
            domain.contains("kooora.com") -> R.drawable.ic_kooora
            else -> null
        }
    }

    fun saveFavicon(context: Context, url: String, bitmap: Bitmap) {
        val domain = extractDomain(url)
        if (domain.isBlank() || domain == "about:blank") return

        memoryCache.put(domain, bitmap)

        executor.execute {
            try {
                val cacheDir = File(context.cacheDir, "favicons").apply { if (!exists()) mkdirs() }
                val file = File(cacheDir, domainToFileName(domain))
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun getFavicon(context: Context, url: String): Bitmap? {
        val domain = extractDomain(url)
        if (domain.isBlank() || domain == "about:blank") return null

        val mem = memoryCache.get(domain)
        if (mem != null) return mem

        try {
            val cacheDir = File(context.cacheDir, "favicons")
            val file = File(cacheDir, domainToFileName(domain))
            if (file.exists()) {
                val bmp = BitmapFactory.decodeFile(file.absolutePath)
                if (bmp != null) {
                    memoryCache.put(domain, bmp)
                    return bmp
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        return null
    }

    fun loadFaviconAsync(
        context: Context,
        url: String,
        allowNetworkFetch: Boolean = true,
        onLoaded: (Bitmap) -> Unit
    ) {
        val domain = extractDomain(url)
        if (domain.isBlank() || domain == "about:blank") return

        val mem = memoryCache.get(domain)
        if (mem != null) {
            mainHandler.post { onLoaded(mem) }
            return
        }

        executor.execute {
            try {
                val cacheDir = File(context.cacheDir, "favicons")
                val file = File(cacheDir, domainToFileName(domain))
                if (file.exists()) {
                    val bmp = BitmapFactory.decodeFile(file.absolutePath)
                    if (bmp != null) {
                        memoryCache.put(domain, bmp)
                        mainHandler.post { onLoaded(bmp) }
                        return@execute
                    }
                }
            } catch (_: Exception) {}

            if (!allowNetworkFetch || (BuildConfig.HAS_TOR && RenTorManager.isTrafficLockedToTor(context))) return@execute

            val downloadedBmp = fetchFaviconFromNetwork(domain)
            if (downloadedBmp != null) {
                saveFavicon(context, url, downloadedBmp)
                mainHandler.post { onLoaded(downloadedBmp) }
            }
        }
    }

    fun loadFavicon(
        context: Context,
        imageView: ImageView,
        url: String,
        fallbackRes: Int = R.drawable.ic_globe,
        allowNetworkFetch: Boolean = true
    ) {
        val domain = extractDomain(url)
        imageView.tag = url

        // 1. Check known built-in vector icons (e.g. Google, YouTube, Facebook, GitHub, etc.)
        val knownRes = getKnownIconRes(url)
        if (knownRes != null) {
            imageView.clearColorFilter()
            imageView.setImageResource(knownRes)
            return
        }

        // 2. Check Memory / Disk Cache
        val cachedBitmap = getFavicon(context, url)
        if (cachedBitmap != null) {
            imageView.clearColorFilter()
            imageView.setImageBitmap(cachedBitmap)
            return
        }

        // 3. Fallback placeholder while fetching
        imageView.setImageResource(fallbackRes)
        imageView.setColorFilter(ContextCompat.getColor(context, R.color.icon_inactive))

        if (domain.isBlank() || domain == "about:blank" || !allowNetworkFetch ||
            (BuildConfig.HAS_TOR && RenTorManager.isTrafficLockedToTor(context))
        ) return

        // 4. Background fetch from Google Favicon Service / DuckDuckGo
        loadFaviconAsync(context, url, allowNetworkFetch = true) { downloadedBmp ->
            if (imageView.tag == url) {
                imageView.clearColorFilter()
                imageView.setImageBitmap(downloadedBmp)
            }
        }
    }

    /**
     * Fetches the highest-resolution icon available for [url] (preferring declared page icons
     * and web app manifest icons) and renders it into a crisp 432x432 adaptive icon bitmap
     * suitable for [android.graphics.drawable.Icon.createWithAdaptiveBitmap].
     */
    fun fetchHighResShortcutIconAsync(
        context: Context,
        url: String,
        fallbackFavicon: Bitmap?,
        title: String,
        candidateIconUrls: List<String> = emptyList(),
        manifestUrl: String? = null,
        onReady: (Bitmap) -> Unit
    ) {
        val appContext = context.applicationContext
        val domain = extractDomain(url)

        executor.execute {
            var bestBmp: Bitmap? = getFavicon(appContext, url)?.takeIf { it.width >= 192 && it.height >= 192 }

            val torLocked = BuildConfig.HAS_TOR && RenTorManager.isTrafficLockedToTor(appContext)
            if (!torLocked && bestBmp == null) {
                val endpoints = LinkedHashSet<String>()
                for (cand in candidateIconUrls) {
                    if (cand.startsWith("https://", ignoreCase = true) || cand.startsWith("http://", ignoreCase = true)) {
                        endpoints.add(cand)
                    }
                }
                if (!manifestUrl.isNullOrBlank() && manifestUrl.startsWith("https://", ignoreCase = true)) {
                    for (mIcon in fetchManifestIconUrls(manifestUrl)) {
                        endpoints.add(mIcon)
                    }
                }
                if (domain.isNotBlank() && domain != "about:blank") {
                    endpoints.add("https://$domain/apple-touch-icon.png")
                    endpoints.add("https://$domain/apple-touch-icon-180x180.png")
                    endpoints.add("https://$domain/apple-touch-icon-precomposed.png")
                    endpoints.add("https://www.google.com/s2/favicons?domain=$domain&sz=256")
                    endpoints.add("https://www.google.com/s2/favicons?domain=$domain&sz=128")
                    endpoints.add("https://icons.duckduckgo.com/ip3/$domain.ico")
                }

                for (endpoint in endpoints) {
                    val fetched = decodeBitmapFromUrl(endpoint, maxDim = 512)
                    if (fetched != null && fetched.width > 1 && fetched.height > 1) {
                        val fetchedArea = fetched.width.toLong() * fetched.height.toLong()
                        val bestArea = (bestBmp?.width?.toLong() ?: 0L) * (bestBmp?.height?.toLong() ?: 0L)
                        if (fetchedArea > bestArea) {
                            bestBmp = fetched
                        }
                        if (bestBmp != null && bestBmp.width >= 256 && bestBmp.height >= 256) break
                    }
                }
                if (bestBmp != null && bestBmp.width <= 192 && bestBmp.height <= 192) {
                    saveFavicon(appContext, url, bestBmp)
                } else if (bestBmp != null) {
                    val cacheThumb = Bitmap.createScaledBitmap(bestBmp, 128, 128, true)
                    saveFavicon(appContext, url, cacheThumb)
                }
            }

            if (bestBmp == null) {
                bestBmp = fallbackFavicon?.takeIf { !it.isRecycled && it.width > 1 && it.height > 1 }
                    ?: getFavicon(appContext, url)
            }

            val adaptiveBitmap = createAdaptiveShortcutBitmap(bestBmp, title.ifBlank { domain })
            mainHandler.post { onReady(adaptiveBitmap) }
        }
    }

    private fun fetchManifestIconUrls(manifestUrl: String): List<String> {
        var conn: HttpURLConnection? = null
        var input: InputStream? = null
        return try {
            val parsed = URL(manifestUrl)
            if (!parsed.protocol.equals("https", ignoreCase = true)) return emptyList()
            conn = (parsed.openConnection() as HttpURLConnection).apply {
                connectTimeout = 3000
                readTimeout = 3000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android; Mobile)")
            }
            conn.connect()
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return emptyList()
            val len = conn.contentLengthLong
            if (len > 128 * 1024) return emptyList()
            input = conn.inputStream
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            var total = 0
            while (true) {
                val r = input.read(buf)
                if (r == -1) break
                total += r
                if (total > 128 * 1024) return emptyList()
                out.write(buf, 0, r)
            }
            val json = org.json.JSONObject(out.toString("UTF-8"))
            val icons = json.optJSONArray("icons") ?: return emptyList()
            val ranked = mutableListOf<Pair<Int, String>>()
            for (i in 0 until icons.length()) {
                val obj = icons.optJSONObject(i) ?: continue
                val src = obj.optString("src").takeIf { it.isNotBlank() } ?: continue
                val resolved = runCatching { URL(parsed, src).toString() }.getOrNull() ?: continue
                if (!resolved.startsWith("https://", ignoreCase = true)) continue
                val sizes = obj.optString("sizes")
                val maxEdge = sizes.split(' ')
                    .mapNotNull { it.substringBefore('x', "").substringBefore('X', "").toIntOrNull() }
                    .maxOrNull() ?: 0
                ranked.add(maxEdge to resolved)
            }
            ranked.sortedByDescending { it.first }.map { it.second }.take(4)
        } catch (_: Exception) {
            emptyList()
        } finally {
            try { input?.close() } catch (_: Exception) {}
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }

    private fun decodeSampledBitmap(bytes: ByteArray, maxDim: Int = MAX_FAVICON_DIMENSION): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxDim * 2 || bounds.outHeight / sampleSize > maxDim * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }

    private fun decodeBitmapFromUrl(endpoint: String, maxDim: Int = MAX_FAVICON_DIMENSION): Bitmap? {
        var currentUrl = endpoint
        var redirects = 0
        while (redirects <= MAX_REDIRECTS) {
            val parsed = try {
                URL(currentUrl)
            } catch (_: Exception) {
                return null
            }
            if (!parsed.protocol.equals("https", ignoreCase = true)) {
                return null
            }

            var connection: HttpURLConnection? = null
            var inputStream: InputStream? = null
            try {
                connection = (parsed.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3500
                    readTimeout = 3500
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Android; Mobile)")
                }
                connection.connect()
                val code = connection.responseCode
                if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                    code == HttpURLConnection.HTTP_MOVED_TEMP ||
                    code == HttpURLConnection.HTTP_SEE_OTHER ||
                    code == 307 || code == 308
                ) {
                    val loc = connection.getHeaderField("Location") ?: return null
                    val nextUrl = try {
                        URL(parsed, loc).toString()
                    } catch (_: Exception) {
                        return null
                    }
                    if (!nextUrl.startsWith("https://", ignoreCase = true)) return null
                    currentUrl = nextUrl
                    redirects++
                    continue
                }
                if (code != HttpURLConnection.HTTP_OK) return null

                val declaredLength = connection.contentLengthLong
                if (declaredLength > MAX_FAVICON_BYTES) return null

                inputStream = connection.inputStream
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = inputStream.read(buf)
                    if (read == -1) break
                    total += read
                    if (total > MAX_FAVICON_BYTES) return null
                    out.write(buf, 0, read)
                }
                return decodeSampledBitmap(out.toByteArray(), maxDim = maxDim)
            } catch (_: Exception) {
                return null
            } finally {
                try { inputStream?.close() } catch (_: Exception) {}
                try { connection?.disconnect() } catch (_: Exception) {}
            }
        }
        return null
    }

    private fun createAdaptiveShortcutBitmap(source: Bitmap?, label: String): Bitmap {
        // xxxhdpi Adaptive Icon standard (108dp * 4 = 432px) for ultra-crisp launcher shortcuts
        val size = 432
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        if (source != null && !source.isRecycled && source.width > 1 && source.height > 1) {
            val bgColor = determineAdaptiveBackgroundColor(source)
            canvas.drawColor(bgColor)

            // Safe zone is 66% (72dp of 108dp -> ~284px inside 432px); preserve aspect ratio cleanly
            val maxTarget = 284f
            val scale = minOf(maxTarget / source.width.toFloat(), maxTarget / source.height.toFloat())
            val drawW = (source.width * scale).coerceAtLeast(1f)
            val drawH = (source.height * scale).coerceAtLeast(1f)
            val left = (size - drawW) / 2f
            val top = (size - drawH) / 2f
            val destRect = RectF(left, top, left + drawW, top + drawH)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
            canvas.drawBitmap(source, null, destRect, paint)
            return output
        }

        // Crisp monogram fallback when no favicon is available
        val palette = intArrayOf(
            0xFF1A73E8.toInt(),
            0xFF0F9D58.toInt(),
            0xFFDB4437.toInt(),
            0xFFF4B400.toInt(),
            0xFF7B1FA2.toInt(),
            0xFF00838F.toInt()
        )
        val bgColor = palette[(label.hashCode() and 0x7FFFFFFF) % palette.size]
        canvas.drawColor(bgColor)

        val letter = label.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "W"
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.WHITE
            textSize = 168f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val textY = (size / 2f) - ((textPaint.descent() + textPaint.ascent()) / 2f)
        canvas.drawText(letter, size / 2f, textY, textPaint)
        return output
    }

    private fun determineAdaptiveBackgroundColor(bmp: Bitmap): Int {
        val w = bmp.width
        val h = bmp.height
        val corners = listOf(
            bmp.getPixel(0, 0),
            bmp.getPixel(w - 1, 0),
            bmp.getPixel(0, h - 1),
            bmp.getPixel(w - 1, h - 1)
        )
        val opaqueCorners = corners.filter { Color.alpha(it) >= 230 }
        if (opaqueCorners.size == 4) {
            return opaqueCorners.first()
        }

        var lumSum = 0.0
        var count = 0
        val stepX = (w / 10).coerceAtLeast(1)
        val stepY = (h / 10).coerceAtLeast(1)
        for (y in 0 until h step stepY) {
            for (x in 0 until w step stepX) {
                val px = bmp.getPixel(x, y)
                if (Color.alpha(px) > 128) {
                    val lum = (0.299 * Color.red(px) + 0.587 * Color.green(px) + 0.114 * Color.blue(px)) / 255.0
                    lumSum += lum
                    count++
                }
            }
        }
        val avgLum = if (count > 0) lumSum / count else 0.0
        return if (avgLum > 0.85) 0xFF1F242D.toInt() else Color.WHITE
    }

    private fun fetchFaviconFromNetwork(domain: String): Bitmap? {
        val endpoints = listOf(
            "https://www.google.com/s2/favicons?domain=$domain&sz=128",
            "https://icons.duckduckgo.com/ip3/$domain.ico",
            "https://$domain/favicon.ico"
        )

        for (endpoint in endpoints) {
            val bmp = decodeBitmapFromUrl(endpoint)
            if (bmp != null && bmp.width > 1 && bmp.height > 1) {
                return bmp
            }
        }
        return null
    }

    fun getCircularBitmap(bitmap: Bitmap): Bitmap {
        val output = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint().apply {
            isAntiAlias = true
            color = -0x1
        }
        val rect = Rect(0, 0, bitmap.width, bitmap.height)
        val rectF = RectF(rect)
        canvas.drawOval(rectF, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(bitmap, rect, rect, paint)
        return output
    }
}
