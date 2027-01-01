package com.tkno.ren.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.tkno.ren.BuildConfig
import com.tkno.ren.R
import com.tkno.ren.rentor.RenTorEngine
import com.tkno.ren.rentor.RenTorHttpClient
import com.tkno.ren.rentor.RenTorManager
import com.tkno.ren.util.FileUtil.getFileProvider
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.regex.Pattern
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

object UpdateUtil {

    private const val OWNER = "hamzabellouch"
    private const val REPO = "ren-browser"
    private const val APP_PREFIX = "ren-browser-"
    private const val TAG = "UpdateUtil"
    private const val MAX_JSON_CHARS = 5 * 1024 * 1024 // 5 MB
    private const val MAX_REDIRECTS = 5

    private val TRUSTED_API_HOSTS = setOf("api.github.com")
    private val TRUSTED_DOWNLOAD_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "github-releases.githubusercontent.com",
        "release-assets.githubusercontent.com"
    )

    private val updateScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    internal fun isTrustedHttpsUrl(urlStr: String, allowedHosts: Set<String> = TRUSTED_DOWNLOAD_HOSTS): Boolean {
        return try {
            val url = URL(urlStr.trim())
            if (!url.protocol.equals("https", ignoreCase = true)) return false
            val host = url.host.lowercase(Locale.ROOT)
            allowedHosts.any { allowed -> host == allowed || host.endsWith(".$allowed") }
        } catch (_: Exception) {
            false
        }
    }

    internal fun selectAssetForEdition(
        apks: List<AssetsItem>,
        edition: String = BuildConfig.EDITION_NAME,
        supportedAbis: Array<String> = Build.SUPPORTED_ABIS,
    ): AssetsItem? {
        if (apks.isEmpty()) return null
        val torToken = Regex("(^|[^a-zA-Z0-9])tor([^a-zA-Z0-9]|$)", RegexOption.IGNORE_CASE)
        val standardToken = Regex("(^|[^a-zA-Z0-9])(standard|lite|normal)([^a-zA-Z0-9]|$)", RegexOption.IGNORE_CASE)

        val editionCandidates = if (edition.equals("tor", ignoreCase = true)) {
            apks.filter { torToken.containsMatchIn(it.name.orEmpty()) }
        } else {
            val explicitStandard = apks.filter { standardToken.containsMatchIn(it.name.orEmpty()) }
            explicitStandard.ifEmpty {
                apks.filter { !torToken.containsMatchIn(it.name.orEmpty()) }
            }
        }
        if (editionCandidates.isEmpty()) return null

        for (abi in supportedAbis) {
            val abiPattern = Regex("(^|[^a-zA-Z0-9_])${Regex.escape(abi)}([^a-zA-Z0-9_]|$)", RegexOption.IGNORE_CASE)
            val match = editionCandidates.find { abiPattern.containsMatchIn(it.name.orEmpty()) }
            if (match != null) return match
        }
        return editionCandidates.find { it.name?.contains("universal", ignoreCase = true) == true }
            ?: editionCandidates.firstOrNull()
    }

    private fun parseReleaseJson(obj: JSONObject): Release {
        val assetsArray = obj.optJSONArray("assets")
        val assets = mutableListOf<AssetsItem>()
        if (assetsArray != null) {
            for (j in 0 until assetsArray.length()) {
                val assetObj = assetsArray.getJSONObject(j)
                assets.add(
                    AssetsItem(
                        name = assetObj.optString("name").takeIf { it.isNotEmpty() },
                        contentType = assetObj.optString("content_type").takeIf { it.isNotEmpty() },
                        size = if (assetObj.has("size")) assetObj.optLong("size") else null,
                        downloadCount = if (assetObj.has("download_count")) assetObj.optInt("download_count") else null,
                        createdAt = assetObj.optString("created_at").takeIf { it.isNotEmpty() },
                        updatedAt = assetObj.optString("updated_at").takeIf { it.isNotEmpty() },
                        browserDownloadUrl = assetObj.optString("browser_download_url").takeIf { it.isNotEmpty() },
                    )
                )
            }
        }
        return Release(
            htmlUrl = obj.optString("html_url").takeIf { it.isNotEmpty() },
            tagName = obj.optString("tag_name").takeIf { it.isNotEmpty() },
            name = obj.optString("name").takeIf { it.isNotEmpty() },
            draft = if (obj.has("draft")) obj.optBoolean("draft") else false,
            preRelease = if (obj.has("prerelease")) obj.optBoolean("prerelease") else false,
            createdAt = obj.optString("created_at").takeIf { it.isNotEmpty() },
            publishedAt = obj.optString("published_at").takeIf { it.isNotEmpty() },
            assets = assets,
            body = obj.optString("body").takeIf { it.isNotEmpty() },
        )
    }

    private fun fetchJsonText(context: Context, urlStr: String): String {
        val useTor = BuildConfig.HAS_TOR && RenTorManager.isTrafficLockedToTor(context)
        if (useTor && (RenTorManager.isWaitingForTor(context) || !RenTorEngine.isConnected)) {
            throw SecurityException("Tor is not connected; update check blocked to prevent IP leak")
        }
        var currentUrl = urlStr
        var redirects = 0
        while (redirects <= MAX_REDIRECTS) {
            if (!isTrustedHttpsUrl(currentUrl, TRUSTED_API_HOSTS)) {
                throw SecurityException("Untrusted update API URL")
            }
            if (useTor) {
                RenTorHttpClient.openGet(
                    url = currentUrl,
                    proxyHost = RenTorManager.getProxyHost(context),
                    proxyPort = RenTorManager.getProxyPort(context),
                    headers = mapOf(
                        "User-Agent" to "Mozilla/5.0 RenBrowser",
                        "Accept" to "application/vnd.github.v3+json"
                    ),
                    connectTimeoutMs = 15000,
                    readTimeoutMs = 20000
                ).use { resp ->
                    val code = resp.statusCode
                    if (code == HttpURLConnection.HTTP_MOVED_TEMP ||
                        code == HttpURLConnection.HTTP_MOVED_PERM ||
                        code == HttpURLConnection.HTTP_SEE_OTHER ||
                        code == 307 || code == 308
                    ) {
                        val loc = resp.header("location")
                            ?: throw IOException("Redirect without Location header")
                        currentUrl = URL(URL(currentUrl), loc).toString()
                        redirects++
                        return@use
                    }
                    if (code !in 200..299) {
                        throw IOException("Unexpected HTTP $code")
                    }
                    return resp.bodyStream.bufferedReader(Charsets.UTF_8).use { reader ->
                        val sb = StringBuilder()
                        val buf = CharArray(4096)
                        while (true) {
                            val read = reader.read(buf)
                            if (read == -1) break
                            if (sb.length + read > MAX_JSON_CHARS) {
                                throw IOException("Release metadata exceeds 5 MB limit")
                            }
                            sb.append(buf, 0, read)
                        }
                        sb.toString()
                    }
                }
                continue
            }
            var connection: HttpURLConnection? = null
            try {
                val url = URL(currentUrl)
                connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15000
                    readTimeout = 15000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "Mozilla/5.0 RenBrowser")
                    setRequestProperty("Accept", "application/vnd.github.v3+json")
                }
                val code = connection.responseCode
                if (code == HttpURLConnection.HTTP_MOVED_TEMP ||
                    code == HttpURLConnection.HTTP_MOVED_PERM ||
                    code == HttpURLConnection.HTTP_SEE_OTHER ||
                    code == 307 || code == 308
                ) {
                    val loc = connection.getHeaderField("Location")
                        ?: throw IOException("Redirect without Location header")
                    currentUrl = URL(url, loc).toString()
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    throw IOException("Unexpected HTTP $code")
                }
                return connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                    val sb = StringBuilder()
                    val buf = CharArray(4096)
                    while (true) {
                        val read = reader.read(buf)
                        if (read == -1) break
                        if (sb.length + read > MAX_JSON_CHARS) {
                            throw IOException("Release metadata exceeds 5 MB limit")
                        }
                        sb.append(buf, 0, read)
                    }
                    sb.toString()
                }
            } finally {
                connection?.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    private fun getLatestRelease(context: Context): Release {
        val stable = PreferenceUtil.getUpdateChannel(context) == STABLE
        if (stable) {
            try {
                val bodyStr = fetchJsonText(context, "https://api.github.com/repos/$OWNER/$REPO/releases/latest")
                val rel = parseReleaseJson(JSONObject(bodyStr))
                if (rel.draft != true && rel.preRelease != true && selectTargetAsset(rel) != null) {
                    return rel
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to get latest release using /latest, falling back to all releases", e)
            }
        }
        val bodyStr = fetchJsonText(context, "https://api.github.com/repos/$OWNER/$REPO/releases")
        val jsonArray = JSONArray(bodyStr)
        val releaseList = (0 until jsonArray.length()).map { parseReleaseJson(jsonArray.getJSONObject(it)) }
        return releaseList
            .filter { rel ->
                rel.draft != true &&
                    (!stable || (rel.preRelease != true && (rel.tagName ?: rel.name).toVersion() is Version.Stable)) &&
                    selectAssetForEdition(rel.assets?.filter { it.name?.endsWith(".apk", ignoreCase = true) == true }.orEmpty()) != null
            }
            .maxByOrNull { (it.tagName ?: it.name).toVersion() }
            ?: throw Exception("null response")
    }

    fun checkForUpdate(context: Context): Release? {
        val currentVersion = context.getCurrentVersion()
        val latestRelease = getLatestRelease(context)
        val latestVersion = (latestRelease.tagName ?: latestRelease.name).toVersion()
        return if (currentVersion < latestVersion) latestRelease else null
    }

    private fun Context.getCurrentVersion(): Version =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager
                .getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
                .versionName
                .toVersion()
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).versionName.toVersion()
        }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return buildString(digest.size * 2) {
            for (b in digest) {
                append(String.format(Locale.ROOT, "%02x", b))
            }
        }
    }

    private fun getInstalledCertDigests(context: Context): Set<String> {
        return try {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val flags = PackageManager.GET_SIGNING_CERTIFICATES.toLong()
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(flags))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                }
                val signingInfo = info.signingInfo ?: return emptySet()
                val sigs = if (signingInfo.hasMultipleSigners()) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo.signingCertificateHistory
                }
                sigs?.map { sha256Hex(it.toByteArray()) }?.toSet().orEmpty()
            } else {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                info.signatures?.map { sha256Hex(it.toByteArray()) }?.toSet().orEmpty()
            }
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun isValidUpdateApk(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists() || !apkFile.isFile) return false
        val installedDigests = getInstalledCertDigests(context)
        if (installedDigests.isEmpty()) return false
        return try {
            val pm = context.packageManager
            val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val flags = PackageManager.GET_SIGNING_CERTIFICATES.toLong()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(flags))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
                }
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNATURES)
            } ?: return false

            if (archiveInfo.packageName != context.packageName) return false

            val archiveDigests = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val signingInfo = archiveInfo.signingInfo ?: return false
                val sigs = if (signingInfo.hasMultipleSigners()) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo.signingCertificateHistory
                }
                sigs?.map { sha256Hex(it.toByteArray()) }?.toSet().orEmpty()
            } else {
                @Suppress("DEPRECATION")
                archiveInfo.signatures?.map { sha256Hex(it.toByteArray()) }?.toSet().orEmpty()
            }
            archiveDigests.isNotEmpty() && archiveDigests.intersect(installedDigests).isNotEmpty()
        } catch (_: Exception) {
            false
        }
    }

    fun getEffectiveUpdateDirectory(context: Context): File {
        val configured = PreferenceUtil.getAppUpdateDirectory(context)
        if (configured.isNotBlank()) {
            val dir = File(configured)
            if (dir.exists() || dir.mkdirs()) {
                return dir
            }
        }
        val appApkDir = context.getExternalFilesDir("apk") ?: File(context.filesDir, "apk")
        if (!appApkDir.exists()) {
            appApkDir.mkdirs()
        }
        return appApkDir
    }

    private fun selectTargetAsset(release: Release): AssetsItem? {
        val apks = release.assets?.filter { it.name?.endsWith(".apk", ignoreCase = true) == true }.orEmpty()
        return selectAssetForEdition(apks)
    }

    fun getApkSaveFile(release: Release, context: Context): File {
        val dir = context.getExternalFilesDir("apk") ?: File(context.filesDir, "apk")
        if (!dir.exists()) dir.mkdirs()
        val targetAssetName = selectTargetAsset(release)?.name
        val safeFileName =
            if (!targetAssetName.isNullOrBlank()) {
                val sanitized = targetAssetName.replace(Regex("""[\\/:*?"<>|\r\n\t]"""), "_").trim()
                if (sanitized.endsWith(".apk", ignoreCase = true)) sanitized else "$sanitized.apk"
            } else {
                val rawName = release.tagName ?: release.name ?: "update"
                val safeName = rawName.replace(Regex("""[\\/:*?"<>|\r\n\t]"""), "_").ifBlank { "update" }
                "$APP_PREFIX$safeName-${BuildConfig.EDITION_NAME}.apk"
            }
        return File(dir, safeFileName)
    }

    private fun Context.getLatestApk() = File(getExternalFilesDir("apk") ?: File(filesDir, "apk"), "latest.apk")

    fun findLatestDownloadedApk(context: Context): File? {
        val currentVersion = context.getCurrentVersion()
        // Restrict lookup to app-private APK directories and verify package name + signing certificate
        val privateDirs = listOfNotNull(
            context.getExternalFilesDir("apk"),
            File(context.filesDir, "apk")
        )
        val candidates = privateDirs
            .flatMap { dir ->
                dir.listFiles { file ->
                    file.isFile &&
                        file.name.startsWith(APP_PREFIX, ignoreCase = true) &&
                        file.name.endsWith(".apk", ignoreCase = true)
                }?.toList().orEmpty()
            }
            .distinctBy { it.absolutePath }

        val validCandidate = candidates
            .mapNotNull { file ->
                if (!isValidUpdateApk(context, file)) return@mapNotNull null
                val ver = runCatching {
                    context.packageManager
                        .getPackageArchiveInfo(file.absolutePath, 0)
                        ?.versionName
                        .toVersion()
                }.getOrNull()
                if (ver != null && ver > currentVersion) file to ver else null
            }
            .maxWithOrNull(compareBy<Pair<File, Version>> { it.second }.thenBy { it.first.lastModified() })
            ?.first

        if (validCandidate != null) return validCandidate
        val legacyApk = context.getLatestApk()
        return if (legacyApk.exists() && isValidUpdateApk(context, legacyApk)) legacyApk else null
    }

    private fun showToast(context: Context, resId: Int) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context.applicationContext, context.getString(resId), Toast.LENGTH_SHORT).show()
        }
    }

    fun installLatestApk(
        context: Context,
        file: File = findLatestDownloadedApk(context) ?: context.getLatestApk(),
    ) =
        context.run {
            runCatching {
                if (!isValidUpdateApk(this, file)) {
                    throw SecurityException("APK package name or signature verification failed")
                }
                val contentUri = FileProvider.getUriForFile(this, getFileProvider(), file)
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    setDataAndType(contentUri, "application/vnd.android.package-archive")
                }
                startActivity(intent)
            }.onFailure { throwable ->
                throwable.printStackTrace()
                showToast(this, R.string.app_update_failed)
            }
        }

    fun installApkFile(
        context: Context,
        file: File = findLatestDownloadedApk(context) ?: context.getLatestApk(),
    ) =
        context.run {
            if (!isValidUpdateApk(this, file)) {
                return@run Result.failure(
                    SecurityException("APK package name or signature verification failed")
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (!packageManager.canRequestPackageInstalls()) {
                    runCatching {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:$packageName"),
                        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                        startActivity(intent)
                    }
                    return@run Result.failure(
                        SecurityException("Permission to install unknown apps required")
                    )
                }
            }
            installLatestApk(context = this, file = file)
        }

    suspend fun deleteOutdatedApk(context: Context) = context.runCatching {
        val currentVersion = context.getCurrentVersion()
        val filesToCheck = buildList {
            add(getLatestApk())
            getExternalFilesDir("apk")
                ?.listFiles { file ->
                    file.isFile && file.name.endsWith(".apk", ignoreCase = true)
                }
                ?.let { addAll(it) }
            File(filesDir, "apk")
                .listFiles { file ->
                    file.isFile && file.name.endsWith(".apk", ignoreCase = true)
                }
                ?.let { addAll(it) }
        }
        filesToCheck.distinctBy { it.absolutePath }.forEach { apkFile ->
            if (apkFile.exists()) {
                val apkVersion = packageManager
                    .getPackageArchiveInfo(apkFile.absolutePath, 0)
                    ?.versionName
                    ?.toVersion()
                if (apkVersion != null && apkVersion <= currentVersion) {
                    apkFile.delete()
                }
            }
        }
    }

    private fun resolveWritableSaveFile(context: Context, desiredFile: File): File {
        val appApkDir = context.getExternalFilesDir("apk") ?: File(context.filesDir, "apk")
        val insidePrivateDir = runCatching {
            val canonDesired = desiredFile.canonicalPath
            val extCanon = context.getExternalFilesDir("apk")?.canonicalPath
            val intCanon = File(context.filesDir, "apk").canonicalPath
            (extCanon != null && canonDesired.startsWith(extCanon + File.separator)) ||
                canonDesired.startsWith(intCanon + File.separator)
        }.getOrDefault(false)

        if (insidePrivateDir) {
            desiredFile.parentFile?.mkdirs()
            return desiredFile
        }
        appApkDir.mkdirs()
        return File(appApkDir, desiredFile.name)
    }

    private fun mirrorApkToCustomSafIfNeeded(context: Context, savedFile: File) {
        val customUriString = PreferenceUtil.getAppUpdateDirectoryUri(context)
        if (customUriString.isBlank()) return
        runCatching {
            val treeUri = Uri.parse(customUriString)
            val docDir = DocumentFile.fromTreeUri(context, treeUri)
            if (docDir != null && docDir.canWrite()) {
                docDir.findFile(savedFile.name)?.delete()
                val targetFile = docDir.createFile("application/vnd.android.package-archive", savedFile.name)
                if (targetFile != null) {
                    context.contentResolver.openOutputStream(targetFile.uri)?.use { outStream ->
                        savedFile.inputStream().use { inStream -> inStream.copyTo(outStream) }
                    }
                }
            }
        }.onFailure { Log.w(TAG, "SAF mirror failed: ${it.message}") }
    }

    suspend fun downloadApk(
        context: Context,
        release: Release,
        saveFile: File = getApkSaveFile(release, context),
    ): Flow<DownloadStatus> =
        withContext(Dispatchers.IO) {
            val actualSaveFile = resolveWritableSaveFile(context, saveFile)
            val releaseVersion = (release.tagName ?: release.name).toVersion()
            if (actualSaveFile.exists() && releaseVersion != EMPTY_VERSION && isValidUpdateApk(context, actualSaveFile)) {
                val apkVersion = context.packageManager
                    .getPackageArchiveInfo(actualSaveFile.absolutePath, 0)
                    ?.versionName
                    .toVersion()
                if (apkVersion != EMPTY_VERSION && apkVersion >= releaseVersion) {
                    return@withContext flow<DownloadStatus> { emit(DownloadStatus.Finished(actualSaveFile)) }
                }
            }

            val targetAsset = selectTargetAsset(release)
            val targetUrl = targetAsset?.browserDownloadUrl ?: return@withContext flow {
                throw IOException("No compatible APK asset found for edition ${BuildConfig.EDITION_NAME}")
            }
            if (!isTrustedHttpsUrl(targetUrl, TRUSTED_DOWNLOAD_HOSTS)) {
                return@withContext flow {
                    throw SecurityException("Untrusted update download URL")
                }
            }

            flow {
                emit(DownloadStatus.Progress(0))
                var deleteFile = true
                var connection: HttpURLConnection? = null
                var torResponse: RenTorHttpClient.TorHttpResponse? = null
                try {
                    val useTor = BuildConfig.HAS_TOR && RenTorManager.isTrafficLockedToTor(context)
                    if (useTor && (RenTorManager.isWaitingForTor(context) || !RenTorEngine.isConnected)) {
                        throw SecurityException("Tor is not connected; update download blocked to prevent IP leak")
                    }
                    var currentUrl = targetUrl
                    var redirectCount = 0
                    while (redirectCount <= MAX_REDIRECTS) {
                        if (!isTrustedHttpsUrl(currentUrl, TRUSTED_DOWNLOAD_HOSTS)) {
                            throw SecurityException("Blocked redirect to untrusted update host")
                        }
                        val parsed = URL(currentUrl)
                        val status: Int
                        val newUrl: String?
                        if (useTor) {
                            val resp = RenTorHttpClient.openGet(
                                url = currentUrl,
                                proxyHost = RenTorManager.getProxyHost(context),
                                proxyPort = RenTorManager.getProxyPort(context),
                                headers = mapOf("User-Agent" to "Mozilla/5.0 RenBrowser"),
                                connectTimeoutMs = 30000,
                                readTimeoutMs = 45000
                            )
                            status = resp.statusCode
                            newUrl = resp.header("location")
                            if (status == HttpURLConnection.HTTP_MOVED_TEMP ||
                                status == HttpURLConnection.HTTP_MOVED_PERM ||
                                status == HttpURLConnection.HTTP_SEE_OTHER ||
                                status == 307 || status == 308
                            ) {
                                resp.close()
                            } else {
                                torResponse = resp
                            }
                        } else {
                            val conn = (parsed.openConnection() as HttpURLConnection).apply {
                                instanceFollowRedirects = false
                                connectTimeout = 30000
                                readTimeout = 30000
                                setRequestProperty("User-Agent", "Mozilla/5.0 RenBrowser")
                            }
                            status = conn.responseCode
                            newUrl = conn.getHeaderField("Location")
                            if (status == HttpURLConnection.HTTP_MOVED_TEMP ||
                                status == HttpURLConnection.HTTP_MOVED_PERM ||
                                status == HttpURLConnection.HTTP_SEE_OTHER ||
                                status == 307 || status == 308
                            ) {
                                conn.disconnect()
                            } else {
                                connection = conn
                            }
                        }
                        if (status == HttpURLConnection.HTTP_MOVED_TEMP ||
                            status == HttpURLConnection.HTTP_MOVED_PERM ||
                            status == HttpURLConnection.HTTP_SEE_OTHER ||
                            status == 307 || status == 308
                        ) {
                            if (newUrl.isNullOrBlank()) {
                                throw IOException("Redirect without Location header")
                            }
                            currentUrl = URL(parsed, newUrl).toString()
                            redirectCount++
                            continue
                        }
                        break
                    }

                    val responseCode = torResponse?.statusCode ?: connection?.responseCode
                        ?: throw IOException("Too many redirects")
                    if (responseCode !in 200..299) {
                        throw IOException("Download failed with HTTP $responseCode")
                    }

                    actualSaveFile.parentFile?.mkdirs()
                    val totalBytes = torResponse?.header("content-length")?.toLongOrNull()
                        ?: connection?.contentLengthLong
                        ?: -1L
                    val rawInput = torResponse?.bodyStream ?: connection!!.inputStream
                    rawInput.use { inputStream ->
                        actualSaveFile.outputStream().use { outputStream ->
                            val data = ByteArray(8_192)
                            var progressBytes = 0L

                            while (true) {
                                val bytes = inputStream.read(data)
                                if (bytes == -1) break
                                outputStream.write(data, 0, bytes)
                                progressBytes += bytes
                                val percent = if (totalBytes > 0) {
                                    ((progressBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
                                } else {
                                    -1
                                }
                                emit(DownloadStatus.Progress(percent = percent))
                            }

                            when {
                                totalBytes > 0 && progressBytes < totalBytes -> throw Exception("missing bytes")
                                totalBytes > 0 && progressBytes > totalBytes -> throw Exception("too many bytes")
                            }
                        }
                    }

                    if (!isValidUpdateApk(context, actualSaveFile)) {
                        throw SecurityException("Downloaded APK failed package/signature verification")
                    }
                    deleteFile = false
                    mirrorApkToCustomSafIfNeeded(context, actualSaveFile)
                    emit(DownloadStatus.Finished(actualSaveFile))
                } finally {
                    torResponse?.close()
                    connection?.disconnect()
                    if (deleteFile) {
                        actualSaveFile.delete()
                    }
                }
            }
                .flowOn(Dispatchers.IO)
                .distinctUntilChanged()
        }

    data class Release(
        val htmlUrl: String? = null,
        val tagName: String? = null,
        val name: String? = null,
        val draft: Boolean? = null,
        val preRelease: Boolean? = null,
        val createdAt: String? = null,
        val publishedAt: String? = null,
        val assets: List<AssetsItem>? = null,
        val body: String? = null,
    )

    data class AssetsItem(
        val name: String? = null,
        val contentType: String? = null,
        val size: Long? = null,
        val downloadCount: Int? = null,
        val createdAt: String? = null,
        val updatedAt: String? = null,
        val browserDownloadUrl: String? = null,
    )

    sealed class DownloadStatus {
        object NotYet : DownloadStatus()
        data class Progress(val percent: Int) : DownloadStatus()
        data class Finished(val file: File) : DownloadStatus()
    }

    data class ActiveUpdateState(
        val releaseKey: String? = null,
        val status: DownloadStatus = DownloadStatus.NotYet,
    )

    private val _activeUpdateState = MutableStateFlow(ActiveUpdateState())
    val activeUpdateState: StateFlow<ActiveUpdateState> = _activeUpdateState.asStateFlow()

    private val updateDownloadLock = Any()
    private var activeDownloadJob: Job? = null

    fun getReleaseKey(release: Release): String = release.tagName ?: release.name ?: ""

    fun refreshUpdateState(release: Release) {
        val key = getReleaseKey(release)
        val current = _activeUpdateState.value
        if (
            current.releaseKey == key &&
            current.status is DownloadStatus.Finished &&
            !current.status.file.exists()
        ) {
            _activeUpdateState.value = ActiveUpdateState()
        }
    }

    fun startUpdateDownload(
        context: Context,
        release: Release,
        saveFile: File = getApkSaveFile(release, context),
    ) {
        val appContext = context.applicationContext
        val releaseKey = getReleaseKey(release)
        val releaseTitle = release.name ?: "Ren Browser Update"

        synchronized(updateDownloadLock) {
            val current = _activeUpdateState.value
            if (activeDownloadJob?.isActive == true && current.releaseKey == releaseKey) {
                return
            }
            activeDownloadJob?.cancel()
            _activeUpdateState.value = ActiveUpdateState(releaseKey, DownloadStatus.Progress(0))

            val job = updateScope.launch(start = CoroutineStart.LAZY) {
                val self = coroutineContext[Job]
                try {
                    downloadApk(
                        context = appContext,
                        release = release,
                        saveFile = saveFile,
                    ).collect { downloadStatus ->
                        _activeUpdateState.value = ActiveUpdateState(releaseKey, downloadStatus)
                        when (downloadStatus) {
                            is DownloadStatus.Progress -> {
                                val text = if (downloadStatus.percent >= 0) {
                                    "${downloadStatus.percent}% downloaded"
                                } else {
                                    "Downloading..."
                                }
                                UpdateNotificationHelper.notifyProgress(
                                    context = appContext,
                                    title = releaseTitle,
                                    notificationId = UpdateNotificationHelper.UPDATE_NOTIFICATION_ID,
                                    progress = downloadStatus.percent,
                                    text = text,
                                )
                            }
                            is DownloadStatus.Finished -> {
                                UpdateNotificationHelper.cancelNotification(
                                    appContext,
                                    UpdateNotificationHelper.UPDATE_NOTIFICATION_ID,
                                )
                                UpdateNotificationHelper.showUpdateReadyNotification(
                                    context = appContext,
                                    releaseName = releaseTitle,
                                    apkPath = downloadStatus.file.absolutePath,
                                )
                            }
                            else -> {}
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    t.printStackTrace()
                    val isCurrent = synchronized(updateDownloadLock) { activeDownloadJob === self }
                    if (isCurrent) {
                        _activeUpdateState.value = ActiveUpdateState(releaseKey, DownloadStatus.NotYet)
                        UpdateNotificationHelper.finishNotification(
                            context = appContext,
                            notificationId = UpdateNotificationHelper.UPDATE_NOTIFICATION_ID,
                            title = releaseTitle,
                            text = "Download failed",
                        )
                        showToast(appContext, R.string.app_update_failed)
                    }
                }
            }
            activeDownloadJob = job
            job.start()
        }
    }

    private val pattern = Pattern.compile("""v?(\d+)\.(\d+)(?:\.(\d+))?(?:[-.](alpha|beta|rc)(?:[\.-]?(\d+))?)?""", Pattern.CASE_INSENSITIVE)
    private val EMPTY_VERSION = Version.Stable()

    fun String?.toVersion(): Version =
        this?.run {
            val matcher = pattern.matcher(this.trim())
            if (matcher.find()) {
                val major = matcher.group(1)?.toIntOrNull() ?: 0
                val minor = matcher.group(2)?.toIntOrNull() ?: 0
                val patch = matcher.group(3)?.toIntOrNull() ?: 0
                val buildNumber = matcher.group(5)?.toIntOrNull() ?: 0
                when (matcher.group(4)?.lowercase(Locale.ROOT)) {
                    "alpha" -> Version.Alpha(major, minor, patch, buildNumber)
                    "beta" -> Version.Beta(major, minor, patch, buildNumber)
                    "rc" -> Version.ReleaseCandidate(major, minor, patch, buildNumber)
                    else -> Version.Stable(major, minor, patch)
                }
            } else EMPTY_VERSION
        } ?: EMPTY_VERSION

    sealed class Version(val major: Int, val minor: Int, val patch: Int, val build: Int = 0) :
        Comparable<Version> {
        companion object {
            private const val BUILD = 1L
            private const val VARIANT = 1_000L
            private const val PATCH = 10_000L
            private const val MINOR = 10_000_000L
            private const val MAJOR = 10_000_000_000L

            private const val ALPHA = VARIANT * 1
            private const val BETA = VARIANT * 2
            private const val RELEASE_CANDIDATE = VARIANT * 3
            private const val STABLE = VARIANT * 4
        }

        abstract fun toNumber(): Long

        protected fun baseNumber(): Long =
            major.toLong() * MAJOR +
                minor.coerceIn(0, 999).toLong() * MINOR +
                patch.coerceIn(0, 999).toLong() * PATCH

        class Alpha(
            versionMajor: Int = 0,
            versionMinor: Int = 0,
            versionPatch: Int = 0,
            versionBuild: Int = 0,
        ) : Version(versionMajor, versionMinor, versionPatch, versionBuild) {
            override fun toNumber(): Long =
                baseNumber() + ALPHA + build.coerceIn(0, 999).toLong() * BUILD
        }

        class Beta(
            versionMajor: Int = 0,
            versionMinor: Int = 0,
            versionPatch: Int = 0,
            versionBuild: Int = 0,
        ) : Version(versionMajor, versionMinor, versionPatch, versionBuild) {
            override fun toNumber(): Long =
                baseNumber() + BETA + build.coerceIn(0, 999).toLong() * BUILD
        }

        class ReleaseCandidate(
            versionMajor: Int = 0,
            versionMinor: Int = 0,
            versionPatch: Int = 0,
            versionBuild: Int = 0,
        ) : Version(versionMajor, versionMinor, versionPatch, versionBuild) {
            override fun toNumber(): Long =
                baseNumber() + RELEASE_CANDIDATE + build.coerceIn(0, 999).toLong() * BUILD
        }

        class Stable(
            versionMajor: Int = 0,
            versionMinor: Int = 0,
            versionPatch: Int = 0,
        ) : Version(versionMajor, versionMinor, versionPatch) {
            override fun toNumber(): Long =
                baseNumber() + STABLE
        }

        override operator fun compareTo(other: Version): Int =
            this.toNumber().compareTo(other.toNumber())
    }
}
