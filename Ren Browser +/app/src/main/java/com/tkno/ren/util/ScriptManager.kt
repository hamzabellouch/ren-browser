package com.tkno.ren.util

import android.content.Context
import android.content.SharedPreferences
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
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID

data class UserScript(
    val id: String,
    var name: String,
    var description: String = "",
    var version: String = "1.0",
    var author: String = "",
    var matchPatterns: List<String> = listOf("*"),
    var excludePatterns: List<String> = emptyList(),
    var runAt: String = "document-end", // "document-start", "document-end", "document-idle"
    var isEnabled: Boolean = true,
    var sourceUrl: String? = null,
    var lastUpdatedTime: Long = System.currentTimeMillis()
) {
    fun getCode(context: Context): String {
        return ScriptManager.getScriptCode(context, id)
    }
}

object ScriptManager {

    private const val PREFS_NAME = "ren_scripts_prefs"
    private const val KEY_SCRIPTS_ENABLED = "scripts_enabled"
    private const val KEY_SCRIPTS_JSON = "scripts_json"
    private const val MAX_SCRIPT_CHARS = 2 * 1024 * 1024 // 2 MB
    private const val MAX_REDIRECTS = 5
    private val SAFE_ID_REGEX = Regex("^[a-zA-Z0-9_-]{1,80}$")

    private val scriptLock = Any()

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun isScriptsEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_SCRIPTS_ENABLED, true)
    }

    fun setScriptsEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_SCRIPTS_ENABLED, enabled).apply()
    }

    private fun getScriptsDir(context: Context): File {
        val dir = File(context.filesDir, "user_scripts")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun resolveScriptFile(context: Context, scriptId: String): File? {
        if (!SAFE_ID_REGEX.matches(scriptId)) return null
        val dir = getScriptsDir(context)
        val file = File(dir, "$scriptId.js")
        return try {
            val dirCanon = dir.canonicalPath
            val fileCanon = file.canonicalPath
            if (fileCanon.startsWith(dirCanon + File.separator)) file else null
        } catch (_: Exception) {
            null
        }
    }

    fun getScriptCode(context: Context, scriptId: String): String {
        val file = resolveScriptFile(context, scriptId) ?: return ""
        return if (file.exists()) {
            try {
                file.readText(Charsets.UTF_8)
            } catch (_: Exception) {
                ""
            }
        } else {
            ""
        }
    }

    fun saveScriptCode(context: Context, scriptId: String, code: String) {
        val file = resolveScriptFile(context, scriptId) ?: return
        try {
            file.writeText(code, Charsets.UTF_8)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun getScripts(context: Context): List<UserScript> {
        synchronized(scriptLock) {
            val jsonStr = getPrefs(context).getString(KEY_SCRIPTS_JSON, null) ?: return emptyList()
            val list = mutableListOf<UserScript>()
            try {
                val arr = JSONArray(jsonStr)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val matchPatterns = mutableListOf<String>()
                    val matchesArr = obj.optJSONArray("matchPatterns")
                    if (matchesArr != null) {
                        for (j in 0 until matchesArr.length()) {
                            matchPatterns.add(matchesArr.getString(j))
                        }
                    }
                    if (matchPatterns.isEmpty()) {
                        matchPatterns.add("*")
                    }

                    val excludePatterns = mutableListOf<String>()
                    val excludesArr = obj.optJSONArray("excludePatterns")
                    if (excludesArr != null) {
                        for (j in 0 until excludesArr.length()) {
                            excludePatterns.add(excludesArr.getString(j))
                        }
                    }

                    val id = obj.optString("id", UUID.randomUUID().toString())
                    if (!SAFE_ID_REGEX.matches(id)) continue

                    list.add(
                        UserScript(
                            id = id,
                            name = obj.optString("name", "Unnamed Script"),
                            description = obj.optString("description", ""),
                            version = obj.optString("version", "1.0"),
                            author = obj.optString("author", ""),
                            matchPatterns = matchPatterns,
                            excludePatterns = excludePatterns,
                            runAt = obj.optString("runAt", "document-end"),
                            isEnabled = obj.optBoolean("isEnabled", true),
                            sourceUrl = if (obj.has("sourceUrl") && !obj.isNull("sourceUrl")) obj.optString("sourceUrl") else null,
                            lastUpdatedTime = obj.optLong("lastUpdatedTime", System.currentTimeMillis())
                        )
                    )
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
            return list
        }
    }

    fun saveScripts(context: Context, list: List<UserScript>) {
        synchronized(scriptLock) {
            val arr = JSONArray()
            for (item in list) {
                val obj = JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("description", item.description)
                    put("version", item.version)
                    put("author", item.author)
                    val matchesArr = JSONArray()
                    for (p in item.matchPatterns) {
                        matchesArr.put(p)
                    }
                    put("matchPatterns", matchesArr)
                    val excludesArr = JSONArray()
                    for (p in item.excludePatterns) {
                        excludesArr.put(p)
                    }
                    put("excludePatterns", excludesArr)
                    put("runAt", item.runAt)
                    put("isEnabled", item.isEnabled)
                    if (item.sourceUrl != null) put("sourceUrl", item.sourceUrl)
                    put("lastUpdatedTime", item.lastUpdatedTime)
                }
                arr.put(obj)
            }
            getPrefs(context).edit().putString(KEY_SCRIPTS_JSON, arr.toString()).apply()
        }
    }

    fun toggleScript(context: Context, id: String, isEnabled: Boolean) {
        synchronized(scriptLock) {
            val list = getScripts(context).toMutableList()
            val index = list.indexOfFirst { it.id == id }
            if (index >= 0) {
                list[index].isEnabled = isEnabled
                saveScripts(context, list)
            }
        }
    }

    fun deleteScript(context: Context, id: String) {
        synchronized(scriptLock) {
            val list = getScripts(context).filterNot { it.id == id }
            saveScripts(context, list)
            val file = resolveScriptFile(context, id)
            try {
                if (file != null && file.exists()) file.delete()
            } catch (_: Exception) {}
        }
    }

    private fun extractDirectiveValue(content: String, directive: String): String? {
        if (!content.startsWith(directive, ignoreCase = true)) return null
        if (content.length == directive.length) return ""
        val nextChar = content[directive.length]
        if (!nextChar.isWhitespace()) return null
        return content.substring(directive.length).trim()
    }

    // Parses standard Greasemonkey / Tampermonkey header metadata from script code
    fun parseScriptMetadata(code: String): UserScript {
        var name = "Custom Script"
        var description = ""
        var version = "1.0"
        var author = ""
        var downloadUrl: String? = null
        var updateUrl: String? = null
        val matchPatterns = mutableListOf<String>()
        val excludePatterns = mutableListOf<String>()
        var runAt = "document-end"

        val lines = code.lines()
        var inMeta = false

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.contains("==UserScript==", ignoreCase = true)) {
                inMeta = true
                continue
            }
            if (trimmed.contains("==/UserScript==", ignoreCase = true)) {
                inMeta = false
                break
            }
            if (inMeta && trimmed.startsWith("//")) {
                val content = trimmed.substring(2).trim()
                extractDirectiveValue(content, "@name")?.let {
                    if (it.isNotBlank()) name = it
                } ?: extractDirectiveValue(content, "@description")?.let {
                    description = it
                } ?: extractDirectiveValue(content, "@version")?.let {
                    if (it.isNotBlank()) version = it
                } ?: extractDirectiveValue(content, "@author")?.let {
                    author = it
                } ?: extractDirectiveValue(content, "@match")?.let {
                    if (it.isNotEmpty()) matchPatterns.add(it)
                } ?: extractDirectiveValue(content, "@include")?.let {
                    if (it.isNotEmpty()) matchPatterns.add(it)
                } ?: extractDirectiveValue(content, "@exclude-match")?.let {
                    if (it.isNotEmpty()) excludePatterns.add(it)
                } ?: extractDirectiveValue(content, "@exclude")?.let {
                    if (it.isNotEmpty()) excludePatterns.add(it)
                } ?: extractDirectiveValue(content, "@downloadURL")?.let {
                    if (it.isNotEmpty() && it.startsWith("https://", ignoreCase = true)) downloadUrl = it
                } ?: extractDirectiveValue(content, "@updateURL")?.let {
                    if (it.isNotEmpty() && it.startsWith("https://", ignoreCase = true)) updateUrl = it
                } ?: extractDirectiveValue(content, "@run-at")?.let {
                    val r = it.lowercase(Locale.ROOT)
                    runAt = when {
                        r.contains("start") -> "document-start"
                        r.contains("idle") -> "document-idle"
                        else -> "document-end"
                    }
                }
            }
        }

        if (matchPatterns.isEmpty()) {
            matchPatterns.add("*")
        }

        return UserScript(
            id = UUID.randomUUID().toString(),
            name = name,
            description = description,
            version = version,
            author = author,
            matchPatterns = matchPatterns,
            excludePatterns = excludePatterns,
            runAt = runAt,
            isEnabled = true,
            sourceUrl = downloadUrl ?: updateUrl,
            lastUpdatedTime = System.currentTimeMillis()
        )
    }

    fun addScript(context: Context, code: String, sourceUrl: String? = null): UserScript {
        synchronized(scriptLock) {
            val script = parseScriptMetadata(code)
            val safeSource = sourceUrl?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) }
            if (safeSource != null) {
                script.sourceUrl = safeSource
            }

            val list = getScripts(context).toMutableList()
            val hasCustomName = !script.name.equals("Custom Script", ignoreCase = true)
            val existingIndex = list.indexOfFirst { existing ->
                (script.sourceUrl != null && existing.sourceUrl == script.sourceUrl) ||
                    (hasCustomName && existing.name.equals(script.name, ignoreCase = true))
            }
            if (existingIndex >= 0) {
                val existing = list[existingIndex]
                existing.name = script.name
                existing.description = script.description
                existing.version = script.version
                existing.author = script.author
                existing.matchPatterns = script.matchPatterns
                existing.excludePatterns = script.excludePatterns
                existing.runAt = script.runAt
                existing.lastUpdatedTime = System.currentTimeMillis()
                if (script.sourceUrl != null) existing.sourceUrl = script.sourceUrl
                saveScriptCode(context, existing.id, code)
                saveScripts(context, list)
                return existing
            } else {
                saveScriptCode(context, script.id, code)
                list.add(script)
                saveScripts(context, list)
                return script
            }
        }
    }

    private fun normalizeHttpsUrl(raw: String): String? {
        val clean = raw.trim()
        if (clean.isEmpty()) return null
        val lower = clean.lowercase(Locale.ROOT)
        if (lower.startsWith("http://")) return null
        val candidate = if (!lower.startsWith("https://")) {
            if (lower.contains("://")) return null
            "https://$clean"
        } else {
            clean
        }
        return try {
            val url = URL(candidate)
            if (url.protocol.equals("https", ignoreCase = true) && !url.host.isNullOrBlank()) {
                url.toString()
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchHttpsScript(context: Context, rawUrl: String): Result<Pair<String, String>> {
        var currentUrl = normalizeHttpsUrl(rawUrl)
            ?: return Result.failure(SecurityException("Only HTTPS URLs are allowed for userscripts"))
        val useTor = BuildConfig.HAS_TOR && RenTorManager.isTrafficLockedToTor(context)
        if (useTor && (RenTorManager.isWaitingForTor(context) || !RenTorEngine.isConnected)) {
            return Result.failure(SecurityException("Tor is not connected; script fetch blocked to prevent IP leak"))
        }
        var redirects = 0
        while (redirects <= MAX_REDIRECTS) {
            val url = URL(currentUrl)
            if (!url.protocol.equals("https", ignoreCase = true)) {
                return Result.failure(SecurityException("Blocked non-HTTPS userscript redirect"))
            }
            if (useTor) {
                try {
                    RenTorHttpClient.openGet(
                        url = currentUrl,
                        proxyHost = RenTorManager.getProxyHost(context),
                        proxyPort = RenTorManager.getProxyPort(context),
                        headers = mapOf("User-Agent" to "RenBrowser/1.0"),
                        connectTimeoutMs = 15000,
                        readTimeoutMs = 20000
                    ).use { resp ->
                        val code = resp.statusCode
                        if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                            code == HttpURLConnection.HTTP_MOVED_TEMP ||
                            code == HttpURLConnection.HTTP_SEE_OTHER ||
                            code == 307 || code == 308
                        ) {
                            val loc = resp.header("location")
                                ?: return Result.failure(Exception("Redirect without Location header"))
                            val nextUrl = URL(url, loc).toString()
                            if (!nextUrl.startsWith("https://", ignoreCase = true)) {
                                return Result.failure(SecurityException("Blocked HTTPS-to-HTTP downgrade"))
                            }
                            currentUrl = nextUrl
                            redirects++
                            return@use
                        }
                        if (code !in 200..299) {
                            return Result.failure(Exception("Server returned HTTP $code"))
                        }
                        val body = BufferedReader(InputStreamReader(resp.bodyStream, Charsets.UTF_8)).use { reader ->
                            val sb = StringBuilder()
                            val buf = CharArray(4096)
                            while (true) {
                                val read = reader.read(buf)
                                if (read == -1) break
                                if (sb.length + read > MAX_SCRIPT_CHARS) {
                                    return Result.failure(Exception("Script exceeds maximum allowed size (2 MB)"))
                                }
                                sb.append(buf, 0, read)
                            }
                            sb.toString()
                        }
                        return Result.success(currentUrl to body)
                    }
                    continue
                } catch (e: Exception) {
                    return Result.failure(e)
                }
            }
            var conn: HttpURLConnection? = null
            try {
                conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 15000
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "RenBrowser/1.0")
                }
                val code = conn.responseCode
                if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                    code == HttpURLConnection.HTTP_MOVED_TEMP ||
                    code == HttpURLConnection.HTTP_SEE_OTHER ||
                    code == 307 || code == 308
                ) {
                    val loc = conn.getHeaderField("Location")
                        ?: return Result.failure(Exception("Redirect without Location header"))
                    val nextUrl = URL(url, loc).toString()
                    if (!nextUrl.startsWith("https://", ignoreCase = true)) {
                        return Result.failure(SecurityException("Blocked HTTPS-to-HTTP downgrade"))
                    }
                    currentUrl = nextUrl
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    return Result.failure(Exception("Server returned HTTP $code"))
                }
                val body = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                    val sb = StringBuilder()
                    val buf = CharArray(4096)
                    while (true) {
                        val read = reader.read(buf)
                        if (read == -1) break
                        if (sb.length + read > MAX_SCRIPT_CHARS) {
                            return Result.failure(Exception("Script exceeds maximum allowed size (2 MB)"))
                        }
                        sb.append(buf, 0, read)
                    }
                    sb.toString()
                }
                return Result.success(currentUrl to body)
            } catch (e: Exception) {
                return Result.failure(e)
            } finally {
                conn?.disconnect()
            }
        }
        return Result.failure(Exception("Too many redirects"))
    }

    fun updateScript(
        context: Context,
        script: UserScript,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val source = script.sourceUrl
        if (source.isNullOrBlank()) {
            onComplete(false, "No source URL for this script")
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            var updated = false
            var message = ""
            val result = fetchHttpsScript(context, source)
            result.onSuccess { (_, newCode) ->
                if (newCode.isNotBlank()) {
                    val parsed = parseScriptMetadata(newCode)
                    synchronized(scriptLock) {
                        val list = getScripts(context).toMutableList()
                        val idx = list.indexOfFirst { it.id == script.id }
                        if (idx >= 0) {
                            val target = list[idx]
                            target.name = parsed.name
                            target.description = parsed.description
                            target.version = parsed.version
                            target.author = parsed.author
                            target.matchPatterns = parsed.matchPatterns
                            target.excludePatterns = parsed.excludePatterns
                            target.runAt = parsed.runAt
                            target.lastUpdatedTime = System.currentTimeMillis()
                            saveScripts(context, list)
                            saveScriptCode(context, target.id, newCode)
                            updated = true
                            message = "Updated \"${target.name}\" to v${target.version}"
                        }
                    }
                } else {
                    message = "Downloaded script is empty"
                }
            }.onFailure { err ->
                message = err.localizedMessage ?: "Failed to update script"
            }

            withContext(Dispatchers.Main) {
                onComplete(updated, message)
            }
        }
    }

    fun updateAllScripts(
        context: Context,
        onComplete: (updatedCount: Int, totalOnlineCount: Int) -> Unit
    ) {
        val scriptsWithSource = getScripts(context).filter { !it.sourceUrl.isNullOrBlank() }
        if (scriptsWithSource.isEmpty()) {
            onComplete(0, 0)
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            var updatedCount = 0
            for (script in scriptsWithSource) {
                val source = script.sourceUrl ?: continue
                fetchHttpsScript(context, source).onSuccess { (_, newCode) ->
                    if (newCode.isNotBlank()) {
                        val parsed = parseScriptMetadata(newCode)
                        synchronized(scriptLock) {
                            val list = getScripts(context).toMutableList()
                            val idx = list.indexOfFirst { it.id == script.id }
                            if (idx >= 0) {
                                val target = list[idx]
                                target.name = parsed.name
                                target.description = parsed.description
                                target.version = parsed.version
                                target.author = parsed.author
                                target.matchPatterns = parsed.matchPatterns
                                target.excludePatterns = parsed.excludePatterns
                                target.runAt = parsed.runAt
                                target.lastUpdatedTime = System.currentTimeMillis()
                                saveScripts(context, list)
                                saveScriptCode(context, target.id, newCode)
                                updatedCount++
                            }
                        }
                    }
                }
            }
            withContext(Dispatchers.Main) {
                onComplete(updatedCount, scriptsWithSource.size)
            }
        }
    }

    fun downloadScriptFromUrl(
        context: Context,
        urlString: String,
        onComplete: (UserScript?) -> Unit
    ) {
        CoroutineScope(Dispatchers.IO).launch {
            var script: UserScript? = null
            val normalizedInitial = normalizeHttpsUrl(urlString)
            if (normalizedInitial != null) {
                fetchHttpsScript(context, normalizedInitial).onSuccess { (_, code) ->
                    if (code.isNotBlank()) {
                        script = addScript(context, code, normalizedInitial)
                    }
                }
            }
            withContext(Dispatchers.Main) {
                onComplete(script)
            }
        }
    }

    /**
     * Linear-time case-insensitive glob matcher supporting '*' and '?' without regex backtracking (ReDoS safe).
     */
    fun matchesUrl(pattern: String, url: String): Boolean {
        val p = pattern.trim()
        if (p == "*" || p == "*://*/*" || p == "<all_urls>") return true
        if (p.isEmpty()) return false

        val pl = p.lowercase(Locale.ROOT)
        val ul = url.lowercase(Locale.ROOT)

        var pi = 0
        var ui = 0
        var starIdx = -1
        var matchIdx = 0

        while (ui < ul.length) {
            when {
                pi < pl.length && (pl[pi] == ul[ui] || pl[pi] == '?') -> {
                    pi++
                    ui++
                }
                pi < pl.length && pl[pi] == '*' -> {
                    starIdx = pi
                    matchIdx = ui
                    pi++
                }
                starIdx != -1 -> {
                    pi = starIdx + 1
                    matchIdx++
                    ui = matchIdx
                }
                else -> return false
            }
        }
        while (pi < pl.length && pl[pi] == '*') {
            pi++
        }
        return pi == pl.length
    }

    // Returns matching active scripts for the given URL and execution stage
    fun getMatchingScripts(
        context: Context,
        url: String,
        stage: String,
        isIncognito: Boolean = false,
        isSandbox: Boolean = false
    ): List<UserScript> {
        if (isIncognito || isSandbox) return emptyList()
        if (!isScriptsEnabled(context)) return emptyList()
        val lower = url.trim().lowercase(Locale.ROOT)
        if (lower.startsWith("about:") ||
            lower.startsWith("chrome:") ||
            lower.startsWith("file:") ||
            lower.startsWith("content:") ||
            lower.startsWith("data:") ||
            lower.startsWith("blob:") ||
            lower.startsWith("javascript:")
        ) {
            return emptyList()
        }

        val allScripts = getScripts(context).filter { it.isEnabled }
        val matching = mutableListOf<UserScript>()

        for (script in allScripts) {
            val scriptStage = script.runAt.lowercase(Locale.ROOT)
            val stageMatch = when (stage) {
                "document-start" -> scriptStage == "document-start"
                "document-end" -> scriptStage == "document-end" || scriptStage == "document-idle"
                else -> true
            }

            if (stageMatch) {
                val excluded = script.excludePatterns.any { pattern ->
                    matchesUrl(pattern, url)
                }
                if (excluded) continue

                val matches = script.matchPatterns.any { pattern ->
                    matchesUrl(pattern, url)
                }
                if (matches) {
                    matching.add(script)
                }
            }
        }
        return matching
    }
}
