package com.tkno.ren.util

import android.Manifest
import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import android.webkit.WebSettings
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.tkno.ren.BuildConfig
import com.tkno.ren.R
import com.tkno.ren.rentor.RenTorEngine
import com.tkno.ren.rentor.RenTorHttpClient
import com.tkno.ren.rentor.RenTorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class DownloadCategory(val label: String) {
    ALL("All"),
    DOCUMENTS("Documents"),
    ARCHIVES("Archives"),
    APK("APK"),
    IMAGES("Images"),
    VIDEOS("Videos")
}

enum class DownloadStatus {
    PENDING,
    DOWNLOADING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class DownloadItem(
    val id: String = UUID.randomUUID().toString(),
    val fileName: String,
    val url: String,
    val fileSize: Long = 0L,
    val formattedSize: String = "0 B",
    val mimeType: String = "",
    val category: DownloadCategory = DownloadCategory.ALL,
    val timestamp: Long = System.currentTimeMillis(),
    val filePath: String = "",
    val downloadId: Long = -1L,
    val status: DownloadStatus = DownloadStatus.COMPLETED,
    val progress: Int = 100, // 0 to 100, or -1 for indeterminate
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val statusText: String = ""
)

object DownloadsManager {

    private const val PREFS_NAME = "ren_browser_downloads_prefs"
    private const val KEY_DOWNLOADS_JSON = "browser_downloads_records"
    private const val KEY_DOWNLOAD_LOCATION_TYPE = "download_location_type"
    private const val KEY_DOWNLOAD_LOCATION_NAME = "download_location_name"
    private const val KEY_DOWNLOAD_LOCATION_URI = "download_location_uri"
    private const val KEY_DOWNLOAD_LOCATION_SUBPATH = "download_location_subpath"
    private const val KEY_DOWNLOAD_ENGINE = "download_engine"

    private const val DOWNLOAD_CHANNEL_ID = "ren_downloads_notification_channel"
    private const val MAX_DATA_URL_BYTES = 25 * 1024 * 1024 // 25 MB
    private const val MAX_REDIRECTS = 5

    private val activeBuiltinDownloads = ConcurrentHashMap<String, DownloadItem>()
    private val downloadsLock = Any()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun isDownloadableUrl(url: String): Boolean {
        if (url.isBlank()) return false
        val cleanUrl = url.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        val downloadableExtensions = listOf(
            ".apk", ".xapk", ".apks",
            ".zip", ".rar", ".7z", ".tar", ".gz", ".bz2", ".xz", ".iso", ".dmg", ".exe", ".msi",
            ".pdf", ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx", ".epub",
            ".mp3", ".wav", ".flac", ".aac", ".ogg", ".opus", ".m4a",
            ".mp4", ".mkv", ".webm", ".avi", ".mov", ".wmv", ".3gp",
            ".torrent", ".bin"
        )
        return downloadableExtensions.any { cleanUrl.endsWith(it) }
    }

    fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (manager != null) {
                val existing = manager.getNotificationChannel(DOWNLOAD_CHANNEL_ID)
                if (existing == null) {
                    val channel = NotificationChannel(
                        DOWNLOAD_CHANNEL_ID,
                        "Downloads",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Shows progress and completion of file downloads"
                        enableVibration(false)
                        setShowBadge(false)
                    }
                    manager.createNotificationChannel(channel)
                }
            }
        }
    }

    fun getDownloadEngine(context: Context): String {
        return getPrefs(context).getString(KEY_DOWNLOAD_ENGINE, "builtin") ?: "builtin"
    }

    fun setDownloadEngine(context: Context, engine: String) {
        getPrefs(context).edit().putString(KEY_DOWNLOAD_ENGINE, engine).apply()
    }

    fun getDownloadEngineDisplayName(context: Context): String {
        return when (getDownloadEngine(context)) {
            "builtin" -> "Built-in download manager"
            else -> "System download manager"
        }
    }

    fun getDownloadLocationType(context: Context): String {
        return getPrefs(context).getString(KEY_DOWNLOAD_LOCATION_TYPE, "ren") ?: "ren"
    }

    fun getDownloadLocationDisplayName(context: Context): String {
        val type = getDownloadLocationType(context)
        val customName = getPrefs(context).getString(KEY_DOWNLOAD_LOCATION_NAME, null)
        if (!customName.isNullOrBlank()) return customName
        return when (type) {
            "default" -> "Downloads (Default)"
            "ren" -> "Ren / Downloads"
            else -> "Ren / Downloads"
        }
    }

    fun getDownloadLocationUri(context: Context): String? {
        return getPrefs(context).getString(KEY_DOWNLOAD_LOCATION_URI, null)
    }

    fun getCustomSubPath(context: Context): String {
        return sanitizeSubPath(getPrefs(context).getString(KEY_DOWNLOAD_LOCATION_SUBPATH, "") ?: "")
    }

    fun setDownloadLocation(
        context: Context,
        type: String,
        displayName: String,
        uriString: String? = null,
        subPath: String? = null
    ) {
        val editor = getPrefs(context).edit()
            .putString(KEY_DOWNLOAD_LOCATION_TYPE, type)
            .putString(KEY_DOWNLOAD_LOCATION_NAME, displayName)
        if (uriString != null) {
            editor.putString(KEY_DOWNLOAD_LOCATION_URI, uriString)
        } else {
            editor.remove(KEY_DOWNLOAD_LOCATION_URI)
        }
        val cleanSub = subPath?.let { sanitizeSubPath(it) }
        if (!cleanSub.isNullOrBlank()) {
            editor.putString(KEY_DOWNLOAD_LOCATION_SUBPATH, cleanSub)
        } else {
            editor.remove(KEY_DOWNLOAD_LOCATION_SUBPATH)
        }
        editor.apply()
    }

    fun getDownloads(context: Context): List<DownloadItem> {
        synchronized(downloadsLock) {
            val jsonStr = getPrefs(context).getString(KEY_DOWNLOADS_JSON, null)
                ?: return activeBuiltinDownloads.values.sortedByDescending { it.timestamp }

            val list = mutableListOf<DownloadItem>()
            try {
                val jsonArray = JSONArray(jsonStr)
                val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
                var listModified = false

                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.getJSONObject(i)
                    val id = obj.optString("id", UUID.randomUUID().toString())
                    val fileName = obj.optString("fileName", "Unknown")
                    val url = obj.optString("url", "")
                    var fileSize = obj.optLong("fileSize", 0L)
                    val mimeType = obj.optString("mimeType", "")
                    val categoryStr = obj.optString("category", DownloadCategory.ALL.name)
                    val category = try {
                        DownloadCategory.valueOf(categoryStr)
                    } catch (_: Exception) {
                        determineCategory(fileName, mimeType)
                    }
                    val timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                    var filePath = obj.optString("filePath", "")
                    val downloadId = obj.optLong("downloadId", -1L)

                    val storedStatus = obj.optString("status", "").let { raw ->
                        runCatching { DownloadStatus.valueOf(raw) }.getOrNull()
                    }
                    var status = storedStatus ?: DownloadStatus.COMPLETED
                    var progress = if (obj.has("progress")) obj.optInt("progress", if (status == DownloadStatus.COMPLETED) 100 else 0) else (if (status == DownloadStatus.COMPLETED) 100 else 0)
                    var bytesDownloaded = if (obj.has("bytesDownloaded")) obj.optLong("bytesDownloaded", fileSize) else fileSize
                    var totalBytes = if (obj.has("totalBytes")) obj.optLong("totalBytes", fileSize) else fileSize
                    var statusText = if (obj.has("statusText")) obj.optString("statusText", formatFileSize(fileSize)) else formatFileSize(fileSize)

                    val activeBuiltin = activeBuiltinDownloads[id]
                    if (activeBuiltin != null) {
                        status = activeBuiltin.status
                        progress = activeBuiltin.progress
                        bytesDownloaded = activeBuiltin.bytesDownloaded
                        totalBytes = activeBuiltin.totalBytes
                        statusText = activeBuiltin.statusText
                        filePath = activeBuiltin.filePath
                    } else if (downloadId > 0 && dm != null) {
                        var cursor: android.database.Cursor? = null
                        try {
                            val query = DownloadManager.Query().setFilterById(downloadId)
                            cursor = dm.query(query)
                            if (cursor != null && cursor.moveToFirst()) {
                                val statusCol = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                                val bytesCol = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                                val totalCol = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                                val localUriCol = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)

                                val dmStatus = if (statusCol >= 0) cursor.getInt(statusCol) else -1
                                val bytesSoFar = if (bytesCol >= 0) cursor.getLong(bytesCol) else 0L
                                val total = if (totalCol >= 0) cursor.getLong(totalCol) else 0L
                                val localUriStr = if (localUriCol >= 0) cursor.getString(localUriCol) else null

                                bytesDownloaded = bytesSoFar
                                totalBytes = total

                                when (dmStatus) {
                                    DownloadManager.STATUS_RUNNING -> {
                                        status = DownloadStatus.DOWNLOADING
                                        progress = if (total > 0) ((bytesSoFar * 100) / total).toInt().coerceIn(0, 100) else -1
                                        statusText = if (total > 0) {
                                            "Downloading $progress% (${formatFileSize(bytesSoFar)} / ${formatFileSize(total)})"
                                        } else {
                                            "Downloading... (${formatFileSize(bytesSoFar)})"
                                        }
                                    }
                                    DownloadManager.STATUS_PENDING -> {
                                        status = DownloadStatus.PENDING
                                        progress = 0
                                        statusText = "Waiting in queue..."
                                    }
                                    DownloadManager.STATUS_PAUSED -> {
                                        status = DownloadStatus.PENDING
                                        progress = if (total > 0) ((bytesSoFar * 100) / total).toInt().coerceIn(0, 100) else 0
                                        statusText = "Paused (${formatFileSize(bytesSoFar)})"
                                    }
                                    DownloadManager.STATUS_SUCCESSFUL -> {
                                        status = DownloadStatus.COMPLETED
                                        progress = 100
                                        val realSize = if (total > 0) total else bytesSoFar
                                        if (realSize > 0 && realSize != fileSize) {
                                            fileSize = realSize
                                            listModified = true
                                        }
                                        statusText = formatFileSize(fileSize)
                                        if (filePath.isBlank() && !localUriStr.isNullOrBlank()) {
                                            try {
                                                val uri = Uri.parse(localUriStr)
                                                val p = if (uri.scheme == "content") uri.toString() else uri.path
                                                if (!p.isNullOrBlank()) {
                                                    filePath = p
                                                    listModified = true
                                                }
                                            } catch (_: Exception) {}
                                        }
                                    }
                                    DownloadManager.STATUS_FAILED -> {
                                        status = DownloadStatus.FAILED
                                        progress = 0
                                        statusText = "Download failed"
                                        listModified = true
                                    }
                                }
                            }
                        } catch (_: Exception) {
                        } finally {
                            try { cursor?.close() } catch (_: Exception) {}
                        }
                    } else if (filePath.isNotBlank() && !filePath.startsWith("content://")) {
                        val f = File(filePath)
                        if (f.exists() && f.length() > 0 && fileSize <= 0 && status == DownloadStatus.COMPLETED) {
                            fileSize = f.length()
                            statusText = formatFileSize(fileSize)
                            listModified = true
                        }
                    }

                    list.add(
                        DownloadItem(
                            id = id,
                            fileName = fileName,
                            url = url,
                            fileSize = fileSize,
                            formattedSize = if (fileSize > 0) formatFileSize(fileSize) else statusText,
                            mimeType = mimeType,
                            category = category,
                            timestamp = timestamp,
                            filePath = filePath,
                            downloadId = downloadId,
                            status = status,
                            progress = progress,
                            bytesDownloaded = bytesDownloaded,
                            totalBytes = totalBytes,
                            statusText = statusText
                        )
                    )
                }

                if (listModified) {
                    saveDownloadsLocked(context, list)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
            return list.sortedByDescending { it.timestamp }
        }
    }

    private fun updateRecord(context: Context, item: DownloadItem, insertIfMissing: Boolean = true) {
        synchronized(downloadsLock) {
            val currentList = getDownloads(context).toMutableList()
            val idx = currentList.indexOfFirst { it.id == item.id }
            if (idx >= 0) {
                currentList[idx] = item
            } else if (insertIfMissing) {
                currentList.add(0, item)
            }
            saveDownloadsLocked(context, currentList)
        }
    }

    private fun mutateRecord(context: Context, id: String, transform: (DownloadItem) -> DownloadItem) {
        synchronized(downloadsLock) {
            val currentList = getDownloads(context).toMutableList()
            val idx = currentList.indexOfFirst { it.id == id }
            if (idx >= 0) {
                currentList[idx] = transform(currentList[idx])
                saveDownloadsLocked(context, currentList)
            }
        }
    }

    fun addDownload(
        context: Context,
        url: String,
        customFileName: String? = null,
        userAgent: String? = null,
        contentDisposition: String? = null,
        mimeType: String? = null,
        referer: String? = null,
        isIncognito: Boolean = false,
        onHtmlPageReturned: ((String) -> Unit)? = null
    ): DownloadItem? {
        if (url.isBlank()) return null

        ensureNotificationChannel(context)
        val trimmedUrl = url.trim()
        val lowerUrl = trimmedUrl.lowercase(Locale.ROOT)

        // 1. Handle Base64 Data URLs asynchronously on IO
        if (lowerUrl.startsWith("data:")) {
            return handleDataUrlDownload(context, trimmedUrl, customFileName, isIncognito)
        }

        // 2. Reject non-HTTP(S) schemes cleanly instead of silently prepending https://
        if (lowerUrl.contains("://") && !lowerUrl.startsWith("http://") && !lowerUrl.startsWith("https://")) {
            ToastUtil.show(context, "Unsupported download URL scheme", Toast.LENGTH_SHORT)
            return null
        }
        val forbiddenPrefixes = listOf("blob:", "file:", "javascript:", "content:", "about:", "intent:", "vbscript:")
        if (forbiddenPrefixes.any { lowerUrl.startsWith(it) }) {
            ToastUtil.show(context, "Unsupported download URL scheme", Toast.LENGTH_SHORT)
            return null
        }

        var finalUrl = if (!lowerUrl.startsWith("http://") && !lowerUrl.startsWith("https://")) {
            "https://$trimmedUrl"
        } else {
            trimmedUrl
        }

        val torLocked = BuildConfig.HAS_TOR && RenTorManager.isTrafficLockedToTor(context)
        val isOnion = RenTorManager.isOnionUrl(finalUrl)
        if (isOnion && !torLocked) {
            ToastUtil.show(context, "Enable Ren-Tor to download .onion links", Toast.LENGTH_SHORT)
            return null
        }

        // Enforce HTTPS-Only upgrade check for initial download URL (exempt .onion when Tor is active)
        if (SiteConfigManager.isHttpsOnlyMode(context) && finalUrl.startsWith("http://", ignoreCase = true) && !(torLocked && isOnion)) {
            finalUrl = "https://" + finalUrl.substring(7)
        }

        // Enforce Local Network Access protection
        if (!SiteConfigManager.isLocalNetworkAccessAllowed(context) && SiteConfigManager.isLocalNetworkTarget(finalUrl)) {
            ToastUtil.show(context, "Download blocked: local network access disabled", Toast.LENGTH_SHORT)
            return null
        }

        // 3. Resolve & sanitize filename (avoid premature .bin guesses when headers/sniffing can refine later)
        var inferredName = customFileName?.trim()?.takeIf { it.isNotBlank() }
            ?: inferPreviewFileName(finalUrl, contentDisposition, mimeType)

        inferredName = sanitizeFileName(inferredName)

        // 4. Resolve MIME Type & Category
        val resolvedMimeType = resolveMimeType(inferredName, finalUrl, mimeType)
        val refinedInitialName = resolveBetterFileName(
            currentName = inferredName,
            contentDisposition = contentDisposition,
            contentType = resolvedMimeType,
            url = finalUrl
        )
        inferredName = sanitizeFileName(refinedInitialName)
        val finalInitialMime = resolveMimeType(inferredName, finalUrl, resolvedMimeType)
        val category = determineCategory(inferredName, finalInitialMime)

        // 5. Determine Destination Directory & Subpath
        val locationType = getDownloadLocationType(context)
        val cleanCustomSub = if (locationType == "custom") getCustomSubPath(context) else ""
        val relativeDir = when (locationType) {
            "default" -> ""
            "ren" -> "Ren"
            "custom" -> cleanCustomSub
            else -> "Ren"
        }
        val destinationSubPath = if (relativeDir.isNotBlank()) "$relativeDir/$inferredName" else inferredName

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            try {
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val targetDir = if (relativeDir.isNotBlank()) File(downloadsDir, relativeDir) else downloadsDir
                if (!targetDir.exists()) targetDir.mkdirs()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        val expectedFile = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            destinationSubPath
        )

        // Always force the built-in SOCKS5h-capable engine while Tor is active (system DownloadManager bypasses Tor).
        val selectedEngine = if (torLocked) "builtin" else getDownloadEngine(context)

        // 6A. BUILT-IN DOWNLOAD MANAGER ENGINE
        if (selectedEngine == "builtin") {
            return startBuiltinDownload(
                context = context,
                url = finalUrl,
                fileName = inferredName,
                mimeType = finalInitialMime,
                category = category,
                relativeDir = relativeDir,
                locationType = locationType,
                targetFile = expectedFile,
                userAgent = userAgent,
                referer = referer,
                isIncognito = isIncognito,
                onHtmlPageReturned = onHtmlPageReturned
            )
        }

        // 6B. SYSTEM DOWNLOAD MANAGER ENGINE (with rich progress monitor)
        var downloadId = -1L
        var usingHiddenSystemNotif = false
        try {
            val request = DownloadManager.Request(Uri.parse(finalUrl)).apply {
                setTitle(inferredName)
                setDescription("Downloading $inferredName")
                try {
                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_HIDDEN)
                    usingHiddenSystemNotif = true
                } catch (_: SecurityException) {
                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                }
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, destinationSubPath)
                setAllowedOverMetered(true)
                setAllowedOverRoaming(true)

                if (finalInitialMime.isNotBlank() && finalInitialMime != "*/*") {
                    setMimeType(finalInitialMime)
                }

                // Never attach normal-profile cookies to incognito downloads
                if (!isIncognito) {
                    val cookies = CookieManager.getInstance().getCookie(finalUrl)
                    if (!cookies.isNullOrBlank()) {
                        addRequestHeader("Cookie", cookies)
                    }
                }

                val activeUserAgent = if (!userAgent.isNullOrBlank()) {
                    userAgent
                } else {
                    try {
                        WebSettings.getDefaultUserAgent(context)
                    } catch (_: Exception) {
                        null
                    }
                }
                if (!activeUserAgent.isNullOrBlank()) {
                    addRequestHeader("User-Agent", activeUserAgent)
                }

                if (!referer.isNullOrBlank() && referer.startsWith("http", ignoreCase = true)) {
                    addRequestHeader("Referer", referer)
                }
            }

            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
            if (dm != null) {
                downloadId = dm.enqueue(request)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            ToastUtil.show(context, "Download failed: ${e.localizedMessage}", Toast.LENGTH_LONG)
            return null
        }

        val item = DownloadItem(
            id = UUID.randomUUID().toString(),
            fileName = inferredName,
            url = finalUrl,
            fileSize = 0L,
            formattedSize = "Queued",
            mimeType = finalInitialMime,
            category = category,
            timestamp = System.currentTimeMillis(),
            filePath = expectedFile.absolutePath,
            downloadId = downloadId,
            status = DownloadStatus.PENDING,
            progress = 0,
            statusText = "Queued in System"
        )

        if (!isIncognito) {
            updateRecord(context, item)
        }
        if (downloadId > 0L && usingHiddenSystemNotif) {
            monitorSystemDownload(
                appContext = context.applicationContext,
                itemId = item.id,
                downloadId = downloadId,
                fallbackFileName = inferredName,
                fallbackMime = finalInitialMime,
                isIncognito = isIncognito
            )
        }
        return item
    }

    private data class OutputTarget(
        val stream: OutputStream,
        val displayName: String,
        val storedPath: String,
        val mediaStoreUri: Uri? = null,
        val docFile: DocumentFile? = null,
        val legacyFile: File? = null
    )

    private fun openOutputTarget(
        context: Context,
        locationType: String,
        relativeDir: String,
        fileName: String,
        mimeType: String,
        legacyTargetFile: File
    ): OutputTarget {
        // 1. Custom SAF tree URI if selected
        if (locationType == "custom") {
            val uriStr = getDownloadLocationUri(context)
            if (!uriStr.isNullOrBlank()) {
                val rootDoc = DocumentFile.fromTreeUri(context, Uri.parse(uriStr))
                if (rootDoc != null && rootDoc.canWrite()) {
                    var targetDir: DocumentFile = rootDoc
                    if (relativeDir.isNotBlank()) {
                        for (segment in relativeDir.split('/')) {
                            if (segment.isBlank()) continue
                            targetDir = targetDir.findFile(segment)?.takeIf { it.isDirectory }
                                ?: targetDir.createDirectory(segment)
                                ?: targetDir
                        }
                    }
                    val uniqueName = deduplicateDocumentName(targetDir, fileName)
                    val doc = targetDir.createFile(mimeType.ifBlank { "application/octet-stream" }, uniqueName)
                        ?: throw Exception("Failed to create file in selected folder")
                    val out = context.contentResolver.openOutputStream(doc.uri)
                        ?: throw Exception("Failed to open output stream for selected folder")
                    return OutputTarget(
                        stream = out,
                        displayName = doc.name ?: uniqueName,
                        storedPath = doc.uri.toString(),
                        docFile = doc
                    )
                }
            }
        }

        // 2. Scoped Storage MediaStore.Downloads on API 29+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relativePath = if (relativeDir.isNotBlank()) {
                "${Environment.DIRECTORY_DOWNLOADS}/$relativeDir/"
            } else {
                "${Environment.DIRECTORY_DOWNLOADS}/"
            }
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType.ifBlank { "application/octet-stream" })
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw Exception("Failed to create MediaStore download entry")
            val out = resolver.openOutputStream(uri)
                ?: run {
                    try { resolver.delete(uri, null, null) } catch (_: Exception) {}
                    throw Exception("Failed to open MediaStore output stream")
                }
            return OutputTarget(
                stream = out,
                displayName = fileName,
                storedPath = uri.toString(),
                mediaStoreUri = uri
            )
        }

        // 3. Legacy public Downloads file on API 26-28
        var destinationFile = legacyTargetFile
        val parentDir = destinationFile.parentFile ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!parentDir.exists()) parentDir.mkdirs()

        val baseWithoutExt = fileName.substringBeforeLast(".")
        val fileExt = fileName.substringAfterLast(".", "")
        var counter = 1
        while (destinationFile.exists()) {
            val newName = if (fileExt.isNotBlank()) "$baseWithoutExt($counter).$fileExt" else "$baseWithoutExt($counter)"
            destinationFile = File(parentDir, newName)
            counter++
        }
        return OutputTarget(
            stream = FileOutputStream(destinationFile),
            displayName = destinationFile.name,
            storedPath = destinationFile.absolutePath,
            legacyFile = destinationFile
        )
    }

    private fun deduplicateDocumentName(dir: DocumentFile, fileName: String): String {
        if (dir.findFile(fileName) == null) return fileName
        val base = fileName.substringBeforeLast(".")
        val ext = fileName.substringAfterLast(".", "")
        var counter = 1
        while (counter < 1000) {
            val candidate = if (ext.isNotBlank()) "$base($counter).$ext" else "$base($counter)"
            if (dir.findFile(candidate) == null) return candidate
            counter++
        }
        return "${System.currentTimeMillis()}_$fileName"
    }

    private fun startBuiltinDownload(
        context: Context,
        url: String,
        fileName: String,
        mimeType: String,
        category: DownloadCategory,
        relativeDir: String,
        locationType: String,
        targetFile: File,
        userAgent: String?,
        referer: String?,
        isIncognito: Boolean,
        onHtmlPageReturned: ((String) -> Unit)? = null
    ): DownloadItem {
        val itemId = UUID.randomUUID().toString()
        val notificationId = itemId.hashCode()

        val initialItem = DownloadItem(
            id = itemId,
            fileName = fileName,
            url = url,
            fileSize = 0L,
            formattedSize = "Starting...",
            mimeType = mimeType,
            category = category,
            timestamp = System.currentTimeMillis(),
            filePath = "",
            downloadId = -1L,
            status = DownloadStatus.DOWNLOADING,
            progress = 0,
            statusText = "Starting download..."
        )

        activeBuiltinDownloads[itemId] = initialItem
        if (!isIncognito) {
            updateRecord(context, initialItem)
        }

        updateBuiltinNotification(
            context = context,
            notificationId = notificationId,
            fileName = fileName,
            progress = 0,
            bytesDownloaded = 0L,
            totalBytes = 0L,
            isDone = false,
            isFailed = false
        )

        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            var connection: HttpURLConnection? = null
            var torResponse: RenTorHttpClient.TorHttpResponse? = null
            var inputStream: InputStream? = null
            var target: OutputTarget? = null
            var completed = false
            try {
                val useTor = BuildConfig.HAS_TOR && RenTorManager.isTrafficLockedToTor(appContext)
                if (useTor && RenTorManager.isWaitingForTor(appContext)) {
                    throw SecurityException("Tor is not connected; download blocked to prevent IP leak")
                }
                val torHost = if (useTor) RenTorManager.getProxyHost(appContext) else ""
                val torPort = if (useTor) RenTorManager.getProxyPort(appContext) else 0

                var currentUrlStr = url
                var initialHost = URL(url).host
                var currentReferer = referer
                var redirects = 0

                while (redirects <= MAX_REDIRECTS) {
                    val parsed = URL(currentUrlStr)
                    val protocol = parsed.protocol.lowercase(Locale.ROOT)
                    if (protocol != "http" && protocol != "https") {
                        throw SecurityException("Blocked unsupported redirect scheme: $protocol")
                    }
                    val currentIsOnion = RenTorManager.isOnionUrl(currentUrlStr)
                    if (currentIsOnion && !useTor) {
                        throw SecurityException("Enable Ren-Tor to download .onion links")
                    }
                    if (!SiteConfigManager.isLocalNetworkAccessAllowed(appContext) &&
                        SiteConfigManager.isLocalNetworkTarget(currentUrlStr)
                    ) {
                        throw SecurityException("Blocked local network download target")
                    }
                    if (protocol == "http" && SiteConfigManager.isHttpsOnlyMode(appContext) && !(useTor && currentIsOnion)) {
                        throw SecurityException("Blocked HTTP download while HTTPS-Only mode is enabled")
                    }

                    val reqHeaders = LinkedHashMap<String, String>()
                    val sameHost = parsed.host.equals(initialHost, ignoreCase = true)
                    if (!isIncognito && sameHost) {
                        val cookies = CookieManager.getInstance().getCookie(currentUrlStr)
                        if (!cookies.isNullOrBlank()) {
                            reqHeaders["Cookie"] = cookies
                        }
                    }
                    val activeUserAgent = userAgent ?: try {
                        WebSettings.getDefaultUserAgent(appContext)
                    } catch (_: Exception) {
                        "Mozilla/5.0 (Android; Mobile)"
                    }
                    reqHeaders["User-Agent"] = activeUserAgent
                    if (sameHost && !currentReferer.isNullOrBlank() && currentReferer.startsWith("http", ignoreCase = true)) {
                        reqHeaders["Referer"] = currentReferer
                    }
                    reqHeaders["Accept"] = "*/*"

                    val responseCode: Int
                    val rawLoc: String?
                    if (useTor) {
                        if (!RenTorEngine.isConnected) {
                            throw SecurityException("Tor disconnected; download blocked to prevent IP leak")
                        }
                        val resp = RenTorHttpClient.openGet(
                            url = currentUrlStr,
                            proxyHost = torHost,
                            proxyPort = torPort,
                            headers = reqHeaders,
                            connectTimeoutMs = 20000,
                            readTimeoutMs = 45000
                        )
                        responseCode = resp.statusCode
                        rawLoc = resp.header("location")
                        if (responseCode == HttpURLConnection.HTTP_MOVED_PERM ||
                            responseCode == HttpURLConnection.HTTP_MOVED_TEMP ||
                            responseCode == HttpURLConnection.HTTP_SEE_OTHER ||
                            responseCode == 307 || responseCode == 308
                        ) {
                            resp.close()
                        } else {
                            torResponse = resp
                        }
                    } else {
                        val conn = parsed.openConnection() as HttpURLConnection
                        conn.instanceFollowRedirects = false
                        conn.connectTimeout = 15000
                        conn.readTimeout = 30000
                        for ((k, v) in reqHeaders) {
                            conn.setRequestProperty(k, v)
                        }
                        conn.setRequestProperty("Accept-Encoding", "identity")
                        conn.connect()
                        responseCode = conn.responseCode
                        rawLoc = conn.getHeaderField("Location")
                        if (responseCode == HttpURLConnection.HTTP_MOVED_PERM ||
                            responseCode == HttpURLConnection.HTTP_MOVED_TEMP ||
                            responseCode == HttpURLConnection.HTTP_SEE_OTHER ||
                            responseCode == 307 || responseCode == 308
                        ) {
                            conn.disconnect()
                        } else {
                            connection = conn
                        }
                    }

                    if (responseCode == HttpURLConnection.HTTP_MOVED_PERM ||
                        responseCode == HttpURLConnection.HTTP_MOVED_TEMP ||
                        responseCode == HttpURLConnection.HTTP_SEE_OTHER ||
                        responseCode == 307 || responseCode == 308
                    ) {
                        if (rawLoc.isNullOrBlank()) {
                            throw Exception("Redirect missing Location header")
                        }
                        val nextUrlObj = URL(parsed, rawLoc)
                        val nextProtocol = nextUrlObj.protocol.lowercase(Locale.ROOT)
                        if (nextProtocol != "http" && nextProtocol != "https") {
                            throw SecurityException("Blocked redirect to unsupported scheme: $nextProtocol")
                        }
                        if (protocol == "https" && nextProtocol == "http") {
                            throw SecurityException("Blocked HTTPS-to-HTTP redirect downgrade")
                        }
                        if (!nextUrlObj.host.equals(initialHost, ignoreCase = true)) {
                            currentReferer = null
                            initialHost = nextUrlObj.host
                        }
                        currentUrlStr = nextUrlObj.toString()
                        redirects++
                        continue
                    }
                    break
                }

                val responseCode = torResponse?.statusCode ?: connection?.responseCode ?: throw Exception("Too many redirects")
                if (responseCode !in 200..299) {
                    throw Exception("HTTP error code: $responseCode")
                }

                val contentLength = torResponse?.header("content-length")?.toLongOrNull()
                    ?: connection?.contentLengthLong
                    ?: -1L
                val respContentDisposition = torResponse?.header("content-disposition")
                    ?: connection?.getHeaderField("Content-Disposition")
                val respContentType = (torResponse?.header("content-type")
                    ?: connection?.getHeaderField("Content-Type"))
                    ?.substringBefore(';')?.trim()
                inputStream = torResponse?.bodyStream ?: connection!!.inputStream

                // Sniff the first 32 bytes so generic/missing Content-Type videos don't get saved as .bin
                val sniffBuffer = ByteArray(32)
                var sniffLen = 0
                while (sniffLen < sniffBuffer.size) {
                    val r = inputStream.read(sniffBuffer, sniffLen, sniffBuffer.size - sniffLen)
                    if (r <= 0) break
                    sniffLen += r
                }
                val sniffed = if (sniffLen > 0) sniffMimeAndExtension(sniffBuffer, sniffLen) else null

                if (shouldOpenAsHtmlInsteadOfDownload(
                        url = currentUrlStr,
                        fileName = fileName,
                        contentType = respContentType,
                        contentDisposition = respContentDisposition,
                        sniffedBytes = sniffBuffer,
                        sniffLen = sniffLen
                    )
                ) {
                    activeBuiltinDownloads.remove(itemId)
                    if (!isIncognito) {
                        synchronized(downloadsLock) {
                            val list = getDownloads(appContext).filterNot { it.id == itemId }
                            saveDownloadsLocked(appContext, list)
                        }
                    }
                    runCatching {
                        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
                        nm?.cancel(notificationId)
                    }
                    val openUrl = currentUrlStr
                    completed = true
                    mainHandler.post {
                        ToastUtil.show(appContext, "Server returned a web page — opening in tab", Toast.LENGTH_SHORT)
                        onHtmlPageReturned?.invoke(openUrl)
                    }
                    return@launch
                }

                val effectiveFileName = sanitizeFileName(
                    resolveBetterFileName(
                        currentName = fileName,
                        contentDisposition = respContentDisposition,
                        contentType = respContentType,
                        url = url,
                        sniffedMime = sniffed?.first,
                        sniffedExt = sniffed?.second
                    )
                )
                val effectiveMimeType = when {
                    !respContentType.isNullOrBlank() &&
                        respContentType != "*/*" &&
                        respContentType != "application/octet-stream" -> respContentType
                    sniffed != null -> sniffed.first
                    else -> resolveMimeType(effectiveFileName, url, mimeType)
                }
                val effectiveCategory = determineCategory(effectiveFileName, effectiveMimeType)

                target = openOutputTarget(
                    context = appContext,
                    locationType = locationType,
                    relativeDir = relativeDir,
                    fileName = effectiveFileName,
                    mimeType = effectiveMimeType,
                    legacyTargetFile = if (effectiveFileName == fileName) {
                        targetFile
                    } else {
                        File(targetFile.parentFile ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), effectiveFileName)
                    }
                )

                val outputStream = target.stream
                val startTimeMs = System.currentTimeMillis()
                var lastSampleTimeMs = startTimeMs
                var lastSampleBytes = 0L
                var smoothedSpeedBps = 0.0

                val buffer = ByteArray(16384)
                var bytesRead: Int
                var totalBytesRead = 0L
                var lastNotificationTime = 0L

                if (sniffLen > 0) {
                    outputStream.write(sniffBuffer, 0, sniffLen)
                    totalBytesRead = sniffLen.toLong()
                }

                fun publishProgress(force: Boolean = false) {
                    val now = System.currentTimeMillis()
                    if (!force && now - lastNotificationTime < 500) return
                    val dtSec = ((now - lastSampleTimeMs) / 1000.0).coerceAtLeast(0.05)
                    val deltaBytes = (totalBytesRead - lastSampleBytes).coerceAtLeast(0L)
                    if (now - lastSampleTimeMs >= 400 || force) {
                        val instantSpeed = deltaBytes / dtSec
                        smoothedSpeedBps = if (smoothedSpeedBps <= 0.0) {
                            instantSpeed
                        } else {
                            smoothedSpeedBps * 0.65 + instantSpeed * 0.35
                        }
                        lastSampleTimeMs = now
                        lastSampleBytes = totalBytesRead
                    }
                    lastNotificationTime = now

                    val currentProgress = if (contentLength > 0) {
                        ((totalBytesRead * 100) / contentLength).toInt().coerceIn(0, 100)
                    } else {
                        -1
                    }
                    val etaSeconds = if (contentLength > 0 && smoothedSpeedBps > 1.0) {
                        ((contentLength - totalBytesRead).coerceAtLeast(0L) / smoothedSpeedBps).toLong()
                    } else {
                        -1L
                    }
                    val statusText = buildProgressSummary(
                        progress = currentProgress,
                        bytesDownloaded = totalBytesRead,
                        totalBytes = contentLength,
                        speedBps = smoothedSpeedBps,
                        etaSeconds = etaSeconds
                    )

                    val progressItem = initialItem.copy(
                        fileName = target.displayName,
                        mimeType = effectiveMimeType,
                        category = effectiveCategory,
                        filePath = target.storedPath,
                        status = DownloadStatus.DOWNLOADING,
                        progress = currentProgress,
                        bytesDownloaded = totalBytesRead,
                        totalBytes = contentLength,
                        statusText = statusText
                    )
                    activeBuiltinDownloads[itemId] = progressItem

                    updateBuiltinNotification(
                        context = appContext,
                        notificationId = notificationId,
                        fileName = target.displayName,
                        progress = currentProgress,
                        bytesDownloaded = totalBytesRead,
                        totalBytes = contentLength,
                        isDone = false,
                        isFailed = false,
                        speedBps = smoothedSpeedBps,
                        etaSeconds = etaSeconds
                    )
                }

                publishProgress(force = true)

                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    outputStream.write(buffer, 0, bytesRead)
                    totalBytesRead += bytesRead
                    publishProgress(force = false)
                }
                outputStream.flush()
                outputStream.close()

                if (contentLength > 0 && totalBytesRead < contentLength) {
                    throw Exception("Incomplete download ($totalBytesRead / $contentLength bytes)")
                }

                // Publish MediaStore item on API 29+
                if (target.mediaStoreUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val doneValues = ContentValues().apply {
                        put(MediaStore.Downloads.IS_PENDING, 0)
                    }
                    appContext.contentResolver.update(target.mediaStoreUri, doneValues, null, null)
                } else if (target.legacyFile != null) {
                    MediaScannerConnection.scanFile(
                        appContext,
                        arrayOf(target.legacyFile.absolutePath),
                        arrayOf(effectiveMimeType),
                        null
                    )
                }

                completed = true
                val finalSize = target.legacyFile?.length() ?: totalBytesRead
                val completedItem = DownloadItem(
                    id = itemId,
                    fileName = target.displayName,
                    url = url,
                    fileSize = finalSize,
                    formattedSize = formatFileSize(finalSize),
                    mimeType = effectiveMimeType,
                    category = effectiveCategory,
                    timestamp = System.currentTimeMillis(),
                    filePath = target.storedPath,
                    downloadId = -1L,
                    status = DownloadStatus.COMPLETED,
                    progress = 100,
                    bytesDownloaded = finalSize,
                    totalBytes = finalSize,
                    statusText = formatFileSize(finalSize)
                )

                activeBuiltinDownloads.remove(itemId)
                if (!isIncognito) {
                    updateRecord(appContext, completedItem)
                }

                updateBuiltinNotification(
                    context = appContext,
                    notificationId = notificationId,
                    fileName = target.displayName,
                    progress = 100,
                    bytesDownloaded = finalSize,
                    totalBytes = finalSize,
                    isDone = true,
                    isFailed = false,
                    filePath = target.storedPath,
                    mimeType = effectiveMimeType
                )

                mainHandler.post {
                    ToastUtil.show(appContext, "Download complete: ${target.displayName}", Toast.LENGTH_SHORT)
                }
            } catch (e: Exception) {
                e.printStackTrace()
                activeBuiltinDownloads.remove(itemId)
                if (!completed && target != null) {
                    try { target.stream.close() } catch (_: Exception) {}
                    try {
                        when {
                            target.mediaStoreUri != null -> appContext.contentResolver.delete(target.mediaStoreUri, null, null)
                            target.docFile != null -> target.docFile.delete()
                            target.legacyFile != null && target.legacyFile.exists() -> target.legacyFile.delete()
                        }
                    } catch (_: Exception) {}
                }
                if (!isIncognito) {
                    mutateRecord(appContext, itemId) { existing ->
                        existing.copy(
                            status = DownloadStatus.FAILED,
                            progress = 0,
                            formattedSize = "Failed",
                            statusText = "Failed: ${e.localizedMessage}"
                        )
                    }
                }

                updateBuiltinNotification(
                    context = appContext,
                    notificationId = notificationId,
                    fileName = target?.displayName ?: fileName,
                    progress = 0,
                    bytesDownloaded = 0L,
                    totalBytes = 0L,
                    isDone = false,
                    isFailed = true
                )

                mainHandler.post {
                    ToastUtil.show(appContext, "Built-in download failed: ${e.localizedMessage}", Toast.LENGTH_LONG)
                }
            } finally {
                try { if (!completed) target?.stream?.close() } catch (_: Exception) {}
                try { inputStream?.close() } catch (_: Exception) {}
                try { torResponse?.close() } catch (_: Exception) {}
                try { connection?.disconnect() } catch (_: Exception) {}
            }
        }

        return initialItem
    }

    private fun monitorSystemDownload(
        appContext: Context,
        itemId: String,
        downloadId: Long,
        fallbackFileName: String,
        fallbackMime: String,
        isIncognito: Boolean
    ) {
        val notificationId = itemId.hashCode()
        CoroutineScope(Dispatchers.IO).launch {
            val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: return@launch
            var lastSampleTimeMs = System.currentTimeMillis()
            var lastSampleBytes = 0L
            var smoothedSpeedBps = 0.0
            var finished = false

            while (!finished) {
                var cursor: android.database.Cursor? = null
                try {
                    cursor = dm.query(DownloadManager.Query().setFilterById(downloadId))
                    if (cursor == null || !cursor.moveToFirst()) {
                        break
                    }
                    val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                    val bytesIdx = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                    val totalIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                    val uriIdx = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
                    val titleIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TITLE)
                    val mimeIdx = cursor.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE)

                    val dmStatus = if (statusIdx >= 0) cursor.getInt(statusIdx) else -1
                    val bytesSoFar = if (bytesIdx >= 0) cursor.getLong(bytesIdx).coerceAtLeast(0L) else 0L
                    val total = if (totalIdx >= 0) cursor.getLong(totalIdx) else -1L
                    val localUri = if (uriIdx >= 0) cursor.getString(uriIdx) else null
                    val title = if (titleIdx >= 0) cursor.getString(titleIdx)?.takeIf { it.isNotBlank() } ?: fallbackFileName else fallbackFileName
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx)?.takeIf { it.isNotBlank() } ?: fallbackMime else fallbackMime

                    when (dmStatus) {
                        DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PENDING, DownloadManager.STATUS_PAUSED -> {
                            val now = System.currentTimeMillis()
                            val dtSec = ((now - lastSampleTimeMs) / 1000.0).coerceAtLeast(0.1)
                            val delta = (bytesSoFar - lastSampleBytes).coerceAtLeast(0L)
                            val inst = delta / dtSec
                            smoothedSpeedBps = if (smoothedSpeedBps <= 0.0) inst else smoothedSpeedBps * 0.65 + inst * 0.35
                            lastSampleTimeMs = now
                            lastSampleBytes = bytesSoFar

                            val pct = if (total > 0) ((bytesSoFar * 100) / total).toInt().coerceIn(0, 100) else -1
                            val etaSec = if (total > 0 && smoothedSpeedBps > 1.0) {
                                ((total - bytesSoFar).coerceAtLeast(0L) / smoothedSpeedBps).toLong()
                            } else {
                                -1L
                            }
                            updateBuiltinNotification(
                                context = appContext,
                                notificationId = notificationId,
                                fileName = title,
                                progress = pct,
                                bytesDownloaded = bytesSoFar,
                                totalBytes = total,
                                isDone = false,
                                isFailed = false,
                                speedBps = smoothedSpeedBps,
                                etaSeconds = etaSec
                            )
                        }
                        DownloadManager.STATUS_SUCCESSFUL -> {
                            finished = true
                            val finalSize = if (total > 0) total else bytesSoFar
                            val resolvedPath = localUri?.let {
                                val u = Uri.parse(it)
                                if (u.scheme == "content") u.toString() else u.path
                            }
                            updateBuiltinNotification(
                                context = appContext,
                                notificationId = notificationId,
                                fileName = title,
                                progress = 100,
                                bytesDownloaded = finalSize,
                                totalBytes = finalSize,
                                isDone = true,
                                isFailed = false,
                                filePath = resolvedPath,
                                mimeType = mime
                            )
                            if (!isIncognito) {
                                mutateRecord(appContext, itemId) { existing ->
                                    existing.copy(
                                        status = DownloadStatus.COMPLETED,
                                        progress = 100,
                                        fileSize = finalSize,
                                        bytesDownloaded = finalSize,
                                        totalBytes = finalSize,
                                        formattedSize = formatFileSize(finalSize),
                                        statusText = formatFileSize(finalSize),
                                        filePath = resolvedPath ?: existing.filePath
                                    )
                                }
                            }
                        }
                        DownloadManager.STATUS_FAILED -> {
                            finished = true
                            updateBuiltinNotification(
                                context = appContext,
                                notificationId = notificationId,
                                fileName = title,
                                progress = 0,
                                bytesDownloaded = 0L,
                                totalBytes = 0L,
                                isDone = false,
                                isFailed = true
                            )
                        }
                    }
                } catch (_: Exception) {
                    break
                } finally {
                    try { cursor?.close() } catch (_: Exception) {}
                }
                if (!finished) {
                    kotlinx.coroutines.delay(750)
                }
            }
        }
    }

    private fun updateBuiltinNotification(
        context: Context,
        notificationId: Int,
        fileName: String,
        progress: Int,
        bytesDownloaded: Long,
        totalBytes: Long,
        isDone: Boolean,
        isFailed: Boolean,
        filePath: String? = null,
        mimeType: String = "",
        speedBps: Double = 0.0,
        etaSeconds: Long = -1L
    ) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    return
                }
            }
            ensureNotificationChannel(context)
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

            val builder = NotificationCompat.Builder(context, DOWNLOAD_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_downloads)
                .setContentTitle(fileName)
                .setOnlyAlertOnce(true)
                .setAutoCancel(isDone || isFailed)

            if (isDone) {
                builder.setContentText("Download complete • ${formatFileSize(bytesDownloaded)}")
                    .setSubText("100%")
                    .setProgress(0, 0, false)
                    .setOngoing(false)

                val viewUri: Uri? = if (!filePath.isNullOrBlank()) {
                    if (filePath.startsWith("content://")) {
                        Uri.parse(filePath)
                    } else {
                        val file = File(filePath)
                        if (file.exists()) {
                            runCatching {
                                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            }.getOrNull()
                        } else null
                    }
                } else null

                if (viewUri != null) {
                    val resolvedMime = resolveMimeType(fileName, filePath ?: "", mimeType)
                    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(viewUri, resolvedMime)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val pendingIntent = PendingIntent.getActivity(
                        context,
                        notificationId,
                        viewIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    builder.setContentIntent(pendingIntent)
                }
            } else if (isFailed) {
                builder.setContentText("Download failed")
                    .setProgress(0, 0, false)
                    .setOngoing(false)
            } else {
                val summary = buildProgressSummary(
                    progress = progress,
                    bytesDownloaded = bytesDownloaded,
                    totalBytes = totalBytes,
                    speedBps = speedBps,
                    etaSeconds = etaSeconds
                )
                if (totalBytes > 0 && progress >= 0) {
                    builder.setSubText("$progress%")
                }
                builder.setContentText(summary)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
                    .setProgress(100, if (progress >= 0) progress else 0, totalBytes <= 0)
                    .setOngoing(true)
            }

            manager.notify(notificationId, builder.build())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun handleDataUrlDownload(
        context: Context,
        dataUrl: String,
        customFileName: String?,
        isIncognito: Boolean
    ): DownloadItem? {
        val commaIndex = dataUrl.indexOf(',')
        if (commaIndex == -1) return null

        val header = dataUrl.substring(0, commaIndex)
        val base64Data = dataUrl.substring(commaIndex + 1)
        if (!header.contains(";base64", ignoreCase = true)) {
            ToastUtil.show(context, "Unsupported data URL encoding", Toast.LENGTH_SHORT)
            return null
        }
        // Reject oversized base64 payload before allocating decode buffer (~4/3 overhead)
        if (base64Data.length > (MAX_DATA_URL_BYTES / 3L) * 4L + 1024L) {
            ToastUtil.show(context, "Data URL exceeds 25 MB limit", Toast.LENGTH_SHORT)
            return null
        }

        val mimeType = header.substringAfter("data:").substringBefore(";").ifBlank { "application/octet-stream" }
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType) ?: "bin"
        var fileName = customFileName?.trim()?.takeIf { it.isNotBlank() }
            ?: "file_${System.currentTimeMillis()}.$ext"
        if (!fileName.contains(".")) {
            fileName = "$fileName.$ext"
        }
        fileName = sanitizeFileName(fileName)

        val itemId = UUID.randomUUID().toString()
        val pendingItem = DownloadItem(
            id = itemId,
            fileName = fileName,
            url = "data:$mimeType",
            fileSize = 0L,
            formattedSize = "Saving...",
            mimeType = mimeType,
            category = determineCategory(fileName, mimeType),
            timestamp = System.currentTimeMillis(),
            filePath = "",
            downloadId = -1L,
            status = DownloadStatus.DOWNLOADING,
            progress = -1,
            statusText = "Saving..."
        )
        activeBuiltinDownloads[itemId] = pendingItem
        if (!isIncognito) {
            updateRecord(context, pendingItem)
        }

        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            var target: OutputTarget? = null
            var completed = false
            try {
                val bytes = Base64.decode(base64Data, Base64.DEFAULT)
                if (bytes.size > MAX_DATA_URL_BYTES) {
                    throw Exception("Decoded file exceeds 25 MB limit")
                }

                val legacyFile = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "Ren/$fileName"
                )
                target = openOutputTarget(
                    context = appContext,
                    locationType = "ren",
                    relativeDir = "Ren",
                    fileName = fileName,
                    mimeType = mimeType,
                    legacyTargetFile = legacyFile
                )
                target.stream.use { out ->
                    out.write(bytes)
                    out.flush()
                }

                if (target.mediaStoreUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val doneValues = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                    appContext.contentResolver.update(target.mediaStoreUri, doneValues, null, null)
                } else if (target.legacyFile != null) {
                    MediaScannerConnection.scanFile(
                        appContext,
                        arrayOf(target.legacyFile.absolutePath),
                        arrayOf(mimeType),
                        null
                    )
                }

                completed = true
                val fileSize = bytes.size.toLong()
                val doneItem = pendingItem.copy(
                    fileName = target.displayName,
                    fileSize = fileSize,
                    formattedSize = formatFileSize(fileSize),
                    filePath = target.storedPath,
                    status = DownloadStatus.COMPLETED,
                    progress = 100,
                    bytesDownloaded = fileSize,
                    totalBytes = fileSize,
                    statusText = formatFileSize(fileSize)
                )
                activeBuiltinDownloads.remove(itemId)
                if (!isIncognito) {
                    updateRecord(appContext, doneItem)
                }
                mainHandler.post {
                    ToastUtil.show(appContext, "Saved: ${target.displayName}", Toast.LENGTH_SHORT)
                }
            } catch (e: Exception) {
                e.printStackTrace()
                activeBuiltinDownloads.remove(itemId)
                if (!completed && target != null) {
                    try {
                        when {
                            target.mediaStoreUri != null -> appContext.contentResolver.delete(target.mediaStoreUri, null, null)
                            target.legacyFile != null && target.legacyFile.exists() -> target.legacyFile.delete()
                        }
                    } catch (_: Exception) {}
                }
                if (!isIncognito) {
                    mutateRecord(appContext, itemId) { existing ->
                        existing.copy(
                            status = DownloadStatus.FAILED,
                            progress = 0,
                            formattedSize = "Failed",
                            statusText = "Failed: ${e.localizedMessage}"
                        )
                    }
                }
                mainHandler.post {
                    ToastUtil.show(appContext, "Failed to save: ${e.localizedMessage}", Toast.LENGTH_SHORT)
                }
            }
        }
        return pendingItem
    }

    fun addSavedPageDownload(
        context: Context,
        title: String,
        originalUrl: String,
        filePath: String,
        fileSize: Long,
        fileName: String? = null,
        mimeType: String = "text/html"
    ): DownloadItem {
        val resolvedFileName = fileName?.takeIf { it.isNotBlank() }
            ?: if (filePath.isNotBlank() && !filePath.startsWith("content://")) File(filePath).name else "$title.html"
        val item = DownloadItem(
            id = UUID.randomUUID().toString(),
            fileName = resolvedFileName,
            url = originalUrl,
            fileSize = fileSize,
            formattedSize = formatFileSize(fileSize),
            mimeType = mimeType,
            category = DownloadCategory.DOCUMENTS,
            timestamp = System.currentTimeMillis(),
            filePath = filePath,
            status = DownloadStatus.COMPLETED,
            progress = 100,
            bytesDownloaded = fileSize,
            totalBytes = fileSize,
            statusText = formatFileSize(fileSize)
        )
        updateRecord(context, item)
        return item
    }

    fun deleteDownloads(context: Context, idsToDelete: Set<String>) {
        synchronized(downloadsLock) {
            val currentList = getDownloads(context).toMutableList()
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
            for (id in idsToDelete) {
                activeBuiltinDownloads.remove(id)
                val item = currentList.find { it.id == id }
                if (item != null) {
                    if (item.downloadId > 0 && dm != null) {
                        try {
                            dm.remove(item.downloadId)
                        } catch (_: Exception) {}
                    }
                    if (item.filePath.isNotBlank()) {
                        try {
                            if (item.filePath.startsWith("content://")) {
                                context.contentResolver.delete(Uri.parse(item.filePath), null, null)
                            } else {
                                val file = File(item.filePath)
                                if (file.exists()) {
                                    file.delete()
                                }
                            }
                        } catch (_: Exception) {}
                    }
                }
            }
            currentList.removeAll { idsToDelete.contains(it.id) }
            saveDownloadsLocked(context, currentList)
        }
    }

    fun openDownloadedFile(context: Context, item: DownloadItem) {
        try {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager

            // 1. Try DownloadManager Content URI
            if (item.downloadId > 0 && dm != null) {
                val contentUri = dm.getUriForDownloadedFile(item.downloadId)
                if (contentUri != null) {
                    val mime = dm.getMimeTypeForDownloadedFile(item.downloadId)
                        ?: resolveMimeType(item.fileName, item.url, item.mimeType)
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(contentUri, mime)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(intent)
                    return
                }
            }

            // 2. Try Content URI or Local File using FileProvider (never Uri.fromFile)
            if (item.filePath.isNotBlank()) {
                val resolvedMime = resolveMimeType(item.fileName, item.filePath, item.mimeType)
                if (item.filePath.startsWith("content://")) {
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(Uri.parse(item.filePath), resolvedMime)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(intent)
                    return
                }
                val file = File(item.filePath)
                if (file.exists()) {
                    val uri = runCatching {
                        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    }.getOrNull()
                    if (uri != null) {
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, resolvedMime)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(intent)
                        return
                    }
                }
            }

            // 3. Fallback: Open Android Downloads system screen or http(s) URL
            val lowerUrl = item.url.lowercase(Locale.ROOT)
            if (lowerUrl.startsWith("http://") || lowerUrl.startsWith("https://")) {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(item.url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } else {
                val intent = Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }
        } catch (e: Exception) {
            ToastUtil.show(context, "Cannot open file: ${e.localizedMessage}", Toast.LENGTH_SHORT)
        }
    }

    internal fun inferPreviewFileName(url: String, contentDisposition: String?, mimeType: String?): String {
        val fromDisp = parseContentDispositionFilename(contentDisposition)
        val rawBase = if (!fromDisp.isNullOrBlank()) {
            fromDisp
        } else {
            val fromPath = runCatching {
                java.net.URI(url).path?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            }.getOrNull() ?: runCatching {
                URLUtil.guessFileName(url, contentDisposition, mimeType)
            }.getOrNull()
            fromPath?.takeIf { it.isNotBlank() } ?: "download_${System.currentTimeMillis()}"
        }
        return sanitizeFileName(
            resolveBetterFileName(
                currentName = rawBase,
                contentDisposition = contentDisposition,
                contentType = mimeType,
                url = url
            )
        )
    }

    internal fun parseContentDispositionFilename(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val starMatch = Regex("""filename\*\s*=\s*(?:UTF-8|utf-8)''([^;\r\n]+)""").find(header)
        if (starMatch != null) {
            val raw = starMatch.groupValues[1].trim().trim('"')
            val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
            if (decoded.isNotBlank()) return decoded
        }
        val quotedMatch = Regex("""filename\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE).find(header)
        if (quotedMatch != null) {
            val v = quotedMatch.groupValues[1].trim()
            if (v.isNotBlank()) return v
        }
        val unquotedMatch = Regex("""filename\s*=\s*([^;\r\n]+)""", RegexOption.IGNORE_CASE).find(header)
        if (unquotedMatch != null) {
            val v = unquotedMatch.groupValues[1].trim().trim('"')
            if (v.isNotBlank()) return v
        }
        return null
    }

    internal fun extensionForMime(mimeType: String?): String? {
        val clean = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT) ?: return null
        if (clean.isEmpty() || clean == "*/*" || clean == "application/octet-stream" || clean == "binary/octet-stream") {
            return null
        }
        return when (clean) {
            "video/mp4", "video/x-m4v" -> "mp4"
            "video/webm" -> "webm"
            "video/x-matroska", "video/mkv" -> "mkv"
            "video/quicktime" -> "mov"
            "video/x-msvideo", "video/avi" -> "avi"
            "video/3gpp" -> "3gp"
            "video/3gpp2" -> "3g2"
            "video/mpeg" -> "mpg"
            "video/x-flv" -> "flv"
            "video/mp2t" -> "ts"
            "video/ogg" -> "ogv"
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/mp4", "audio/x-m4a" -> "m4a"
            "audio/aac" -> "aac"
            "audio/ogg" -> "ogg"
            "audio/opus" -> "opus"
            "audio/wav", "audio/x-wav" -> "wav"
            "audio/flac" -> "flac"
            "application/pdf" -> "pdf"
            "application/zip" -> "zip"
            "application/vnd.android.package-archive" -> "apk"
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            else -> runCatching {
                MimeTypeMap.getSingleton().getExtensionFromMimeType(clean)
            }.getOrNull()?.takeIf { it.isNotBlank() && it != "bin" }
        }
    }

    internal fun shouldOpenAsHtmlInsteadOfDownload(
        url: String,
        fileName: String,
        contentType: String?,
        contentDisposition: String?,
        sniffedBytes: ByteArray? = null,
        sniffLen: Int = 0
    ): Boolean {
        val dispLower = contentDisposition?.lowercase(Locale.ROOT) ?: ""
        if (dispLower.contains("attachment")) {
            return false
        }
        val binaryOrMediaExts = setOf(
            "mp4", "mkv", "webm", "avi", "mov", "wmv", "3gp", "flv", "m4v",
            "mp3", "wav", "flac", "aac", "ogg", "opus", "m4a",
            "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso", "dmg",
            "apk", "xapk", "apks", "exe", "msi",
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "epub",
            "torrent", "jpg", "jpeg", "png", "gif", "webp"
        )
        val urlExt = url.substringBefore('?').substringBefore('#')
            .substringAfterLast('/', "")
            .substringAfterLast('.', "")
            .lowercase(Locale.ROOT)
        val fileExt = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (fileExt in setOf("html", "htm", "xhtml", "mht", "mhtml")) {
            return false
        }
        val looksLikeBinaryTarget = urlExt in binaryOrMediaExts || fileExt in binaryOrMediaExts
        if (!looksLikeBinaryTarget) {
            return false
        }
        val cleanMime = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT) ?: ""
        if (cleanMime == "text/html" || cleanMime == "application/xhtml+xml") {
            return true
        }
        if ((cleanMime.isEmpty() || cleanMime == "*/*" || cleanMime == "application/octet-stream") &&
            sniffedBytes != null && sniffLen > 0
        ) {
            val prefix = String(sniffedBytes, 0, sniffLen.coerceAtMost(sniffedBytes.size), Charsets.UTF_8)
                .trimStart('\uFEFF', ' ', '\t', '\r', '\n')
                .lowercase(Locale.ROOT)
            if (prefix.startsWith("<!doctype html") ||
                prefix.startsWith("<html") ||
                prefix.startsWith("<head") ||
                prefix.startsWith("<body")
            ) {
                return true
            }
        }
        return false
    }

    internal fun sniffMimeAndExtension(bytes: ByteArray, length: Int): Pair<String, String>? {
        if (length < 4) return null
        fun u(i: Int) = bytes[i].toInt() and 0xFF
        if (length >= 12 && u(4) == 'f'.code && u(5) == 't'.code && u(6) == 'y'.code && u(7) == 'p'.code) {
            val brand = String(bytes, 8, 4, Charsets.ISO_8859_1).lowercase(Locale.ROOT)
            return when {
                brand.startsWith("qt") -> "video/quicktime" to "mov"
                brand.startsWith("3gp") || brand.startsWith("3g2") -> "video/3gpp" to "3gp"
                brand.startsWith("m4a") -> "audio/mp4" to "m4a"
                else -> "video/mp4" to "mp4"
            }
        }
        if (u(0) == 0x1A && u(1) == 0x45 && u(2) == 0xDF && u(3) == 0xA3) {
            val headerStr = String(bytes, 0, length, Charsets.ISO_8859_1).lowercase(Locale.ROOT)
            return if (headerStr.contains("webm")) "video/webm" to "webm" else "video/x-matroska" to "mkv"
        }
        if (length >= 12 && u(0) == 'R'.code && u(1) == 'I'.code && u(2) == 'F'.code && u(3) == 'F'.code &&
            u(8) == 'A'.code && u(9) == 'V'.code && u(10) == 'I'.code
        ) {
            return "video/x-msvideo" to "avi"
        }
        if (u(0) == 'F'.code && u(1) == 'L'.code && u(2) == 'V'.code) return "video/x-flv" to "flv"
        if (u(0) == 'O'.code && u(1) == 'g'.code && u(2) == 'g'.code && u(3) == 'S'.code) return "audio/ogg" to "ogg"
        if ((u(0) == 'I'.code && u(1) == 'D'.code && u(2) == '3'.code) ||
            (u(0) == 0xFF && (u(1) and 0xE0) == 0xE0)
        ) {
            return "audio/mpeg" to "mp3"
        }
        if (u(0) == '%'.code && u(1) == 'P'.code && u(2) == 'D'.code && u(3) == 'F'.code) return "application/pdf" to "pdf"
        if (u(0) == 0x89 && u(1) == 'P'.code && u(2) == 'N'.code && u(3) == 'G'.code) return "image/png" to "png"
        if (u(0) == 0xFF && u(1) == 0xD8 && u(2) == 0xFF) return "image/jpeg" to "jpg"
        if (u(0) == 'G'.code && u(1) == 'I'.code && u(2) == 'F'.code && u(3) == '8'.code) return "image/gif" to "gif"
        if (u(0) == 'P'.code && u(1) == 'K'.code && u(2) == 0x03 && u(3) == 0x04) return "application/zip" to "zip"
        return null
    }

    internal fun resolveBetterFileName(
        currentName: String,
        contentDisposition: String? = null,
        contentType: String? = null,
        url: String = "",
        sniffedMime: String? = null,
        sniffedExt: String? = null
    ): String {
        val fromDisp = parseContentDispositionFilename(contentDisposition)
        val baseCandidate = if (!fromDisp.isNullOrBlank()) fromDisp else currentName.trim()
        val ext = baseCandidate.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val hasGenericOrMissingExt = ext.isEmpty() || ext == baseCandidate.lowercase(Locale.ROOT) ||
            ext == "bin" || ext == "download" || ext == "tmp" || ext.length > 8

        if (!hasGenericOrMissingExt) {
            return baseCandidate
        }

        val urlExt = url.substringBefore('?').substringBefore('#')
            .substringAfterLast('/', "")
            .substringAfterLast('.', "")
            .lowercase(Locale.ROOT)
            .takeIf { it.isNotEmpty() && it != "bin" && it.length <= 6 && it.all { ch -> ch.isLetterOrDigit() } }

        val bestExt = extensionForMime(contentType)
            ?: sniffedExt
            ?: extensionForMime(sniffedMime)
            ?: urlExt

        if (bestExt.isNullOrBlank()) {
            return baseCandidate
        }

        val stem = if (ext.isNotEmpty() && baseCandidate.contains('.')) {
            baseCandidate.substringBeforeLast('.').ifBlank { "download_${System.currentTimeMillis()}" }
        } else {
            baseCandidate.ifBlank { "download_${System.currentTimeMillis()}" }
        }
        return "$stem.$bestExt"
    }

    internal fun formatSpeed(bytesPerSec: Double): String {
        if (bytesPerSec <= 0.0 || !bytesPerSec.isFinite()) return ""
        return when {
            bytesPerSec >= 1024.0 * 1024.0 -> String.format(Locale.US, "%.1f MB/s", bytesPerSec / (1024.0 * 1024.0))
            bytesPerSec >= 1024.0 -> String.format(Locale.US, "%.0f KB/s", bytesPerSec / 1024.0)
            else -> String.format(Locale.US, "%.0f B/s", bytesPerSec)
        }
    }

    internal fun formatEta(etaSeconds: Long): String {
        if (etaSeconds < 0L) return ""
        return when {
            etaSeconds < 60L -> "${etaSeconds.coerceAtLeast(1L)}s left"
            etaSeconds < 3600L -> {
                val m = etaSeconds / 60L
                val s = etaSeconds % 60L
                if (s > 0) "${m}m ${s}s left" else "${m}m left"
            }
            else -> {
                val h = etaSeconds / 3600L
                val m = (etaSeconds % 3600L) / 60L
                if (m > 0) "${h}h ${m}m left" else "${h}h left"
            }
        }
    }

    internal fun buildProgressSummary(
        progress: Int,
        bytesDownloaded: Long,
        totalBytes: Long,
        speedBps: Double,
        etaSeconds: Long
    ): String {
        val parts = mutableListOf<String>()
        if (totalBytes > 0 && progress >= 0) {
            parts.add("$progress%")
            parts.add("${formatFileSize(bytesDownloaded)} / ${formatFileSize(totalBytes)}")
        } else {
            parts.add(formatFileSize(bytesDownloaded))
        }
        val speedText = formatSpeed(speedBps)
        if (speedText.isNotEmpty()) parts.add(speedText)
        val etaText = if (totalBytes > 0 && progress in 0..99) formatEta(etaSeconds) else ""
        if (etaText.isNotEmpty()) parts.add(etaText)
        return parts.joinToString(" • ")
    }

    private fun resolveMimeType(fileName: String, urlOrPath: String, declaredMime: String?): String {
        val cleanDeclared = declaredMime?.substringBefore(';')?.trim()
        if (!cleanDeclared.isNullOrBlank() && cleanDeclared != "*/*" && cleanDeclared != "application/octet-stream") {
            return cleanDeclared
        }
        val extFromName = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (extFromName.isNotEmpty() && extFromName != "bin") {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(extFromName)?.let { return it }
            when (extFromName) {
                "mp4", "m4v" -> return "video/mp4"
                "webm" -> return "video/webm"
                "mkv" -> return "video/x-matroska"
                "mov" -> return "video/quicktime"
                "avi" -> return "video/x-msvideo"
                "flv" -> return "video/x-flv"
                "ts" -> return "video/mp2t"
            }
        }
        val extFromUrl = MimeTypeMap.getFileExtensionFromUrl(urlOrPath).lowercase(Locale.ROOT)
        if (extFromUrl.isNotEmpty() && extFromUrl != "bin") {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(extFromUrl)?.let { return it }
        }
        return if (!cleanDeclared.isNullOrBlank()) cleanDeclared else "application/octet-stream"
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt().coerceIn(0, units.size - 1)
        return String.format(Locale.US, "%.1f %s", bytes / Math.pow(1024.0, digitGroups.toDouble()), units[digitGroups])
    }

    fun formatDateGroup(timestamp: Long): String {
        val date = Date(timestamp)
        val sdf = SimpleDateFormat("EEE, MMM dd", Locale.ENGLISH)
        return sdf.format(date)
    }

    fun determineCategory(fileName: String, mimeType: String): DownloadCategory {
        val lowerName = fileName.lowercase(Locale.ROOT)
        val lowerMime = mimeType.lowercase(Locale.ROOT)

        return when {
            lowerName.endsWith(".mp4") || lowerName.endsWith(".mkv") || lowerName.endsWith(".webm") ||
                lowerName.endsWith(".avi") || lowerName.endsWith(".mov") || lowerName.endsWith(".3gp") ||
                lowerMime.startsWith("video/") -> DownloadCategory.VIDEOS

            lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg") || lowerName.endsWith(".png") ||
                lowerName.endsWith(".gif") || lowerName.endsWith(".webp") || lowerName.endsWith(".svg") ||
                lowerName.endsWith(".bmp") || lowerMime.startsWith("image/") -> DownloadCategory.IMAGES

            lowerName.endsWith(".apk") || lowerName.endsWith(".xapk") || lowerName.endsWith(".apks") ||
                lowerMime.contains("android.package-archive") -> DownloadCategory.APK

            lowerName.endsWith(".zip") || lowerName.endsWith(".rar") || lowerName.endsWith(".7z") ||
                lowerName.endsWith(".tar") || lowerName.endsWith(".gz") || lowerName.endsWith(".bz2") ||
                lowerMime.contains("zip") || lowerMime.contains("compressed") || lowerMime.contains("tar") -> DownloadCategory.ARCHIVES

            lowerName.endsWith(".pdf") || lowerName.endsWith(".doc") || lowerName.endsWith(".docx") ||
                lowerName.endsWith(".xls") || lowerName.endsWith(".xlsx") || lowerName.endsWith(".ppt") ||
                lowerName.endsWith(".pptx") || lowerName.endsWith(".txt") || lowerName.endsWith(".epub") ||
                lowerMime.startsWith("text/") || lowerMime.contains("pdf") || lowerMime.contains("document") -> DownloadCategory.DOCUMENTS

            else -> DownloadCategory.ALL
        }
    }

    internal fun sanitizeFileName(name: String): String {
        val stripped = name
            .replace(Regex("[\\u0000-\\u001F\\u007F]"), "")
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .trim('.', ' ')
        if (stripped.isEmpty() || stripped == "." || stripped == "..") {
            return "download_${System.currentTimeMillis()}"
        }
        return if (stripped.length > 180) {
            val ext = stripped.substringAfterLast('.', "")
            if (ext.isNotEmpty() && ext.length <= 12) {
                stripped.substring(0, 179 - ext.length) + "." + ext
            } else {
                stripped.substring(0, 180)
            }
        } else {
            stripped
        }
    }

    internal fun sanitizeSubPath(subPath: String): String {
        return subPath
            .replace('\\', '/')
            .split('/')
            .map { it.replace(Regex("[\\u0000-\\u001F\\u007F:*?\"<>|]"), "_").trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .joinToString("/")
    }

    private fun saveDownloadsLocked(context: Context, items: List<DownloadItem>) {
        val jsonArray = JSONArray()
        for (item in items) {
            val obj = JSONObject().apply {
                put("id", item.id)
                put("fileName", item.fileName)
                put("url", item.url)
                put("fileSize", item.fileSize)
                put("formattedSize", item.formattedSize)
                put("mimeType", item.mimeType)
                put("category", item.category.name)
                put("timestamp", item.timestamp)
                put("filePath", item.filePath)
                put("downloadId", item.downloadId)
                put("status", item.status.name)
                put("progress", item.progress)
                put("bytesDownloaded", item.bytesDownloaded)
                put("totalBytes", item.totalBytes)
                put("statusText", item.statusText)
            }
            jsonArray.put(obj)
        }
        getPrefs(context).edit().putString(KEY_DOWNLOADS_JSON, jsonArray.toString()).apply()
    }
}
