package com.tkno.ren.util

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class HistoryItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val timestamp: Long = System.currentTimeMillis()
)

object HistoryManager {

    private const val PREFS_NAME = "ren_browser_history_prefs"
    private const val KEY_HISTORY_JSON = "browser_history_json"
    private const val MAX_HISTORY_ITEMS = 200

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun getHistory(context: Context): List<HistoryItem> {
        val jsonStr = getPrefs(context).getString(KEY_HISTORY_JSON, null) ?: return emptyList()
        val list = mutableListOf<HistoryItem>()
        try {
            val jsonArray = JSONArray(jsonStr)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val id = obj.optString("id", UUID.randomUUID().toString())
                val title = obj.optString("title", "Untitled")
                val url = obj.optString("url", "")
                val timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                if (url.isNotBlank() && url != "about:blank") {
                    list.add(HistoryItem(id, title, url, timestamp))
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return list.sortedByDescending { it.timestamp }
    }

    private fun normalizeUrlForDedup(url: String): String {
        return try {
            val uri = java.net.URI(url.trim())
            val scheme = uri.scheme?.lowercase(java.util.Locale.ROOT) ?: ""
            val host = uri.host?.lowercase(java.util.Locale.ROOT) ?: ""
            val port = if (uri.port != -1) ":${uri.port}" else ""
            val path = uri.rawPath ?: ""
            val query = if (uri.rawQuery != null) "?${uri.rawQuery}" else ""
            val fragment = if (uri.rawFragment != null) "#${uri.rawFragment}" else ""
            if (scheme.isNotEmpty() && host.isNotEmpty()) "$scheme://$host$port$path$query$fragment" else url.trim()
        } catch (_: Exception) {
            url.trim()
        }
    }

    private fun isRecordableUrl(url: String): Boolean {
        val lower = url.trim().lowercase(java.util.Locale.ROOT)
        return lower.isNotEmpty() &&
            lower != "about:blank" &&
            !lower.startsWith("javascript:") &&
            !lower.startsWith("data:") &&
            !lower.startsWith("blob:")
    }

    fun addHistory(context: Context, title: String, url: String) {
        if (!isRecordableUrl(url)) return

        val displayTitle = if (title.isBlank() || title == "Blank page") {
            try {
                val uri = android.net.Uri.parse(url)
                uri.host ?: url
            } catch (e: Exception) {
                url
            }
        } else {
            title
        }

        val currentList = getHistory(context).toMutableList()
        val normalizedTarget = normalizeUrlForDedup(url)

        // Remove duplicates of same URL (scheme+host case-insensitive, path/query case-sensitive)
        currentList.removeAll { normalizeUrlForDedup(it.url) == normalizedTarget }

        currentList.add(0, HistoryItem(
            id = UUID.randomUUID().toString(),
            title = displayTitle,
            url = url,
            timestamp = System.currentTimeMillis()
        ))

        // Keep list within max items
        val trimmed = if (currentList.size > MAX_HISTORY_ITEMS) {
            currentList.subList(0, MAX_HISTORY_ITEMS)
        } else {
            currentList
        }

        saveHistory(context, trimmed)
    }

    fun deleteHistoryItem(context: Context, id: String) {
        val currentList = getHistory(context).toMutableList()
        currentList.removeAll { it.id == id }
        saveHistory(context, currentList)
    }

    fun clearHistory(context: Context) {
        getPrefs(context).edit().remove(KEY_HISTORY_JSON).apply()
    }

    /* ---------------- Isolated In-Memory Incognito History ---------------- */
    private val incognitoHistoryList = mutableListOf<HistoryItem>()

    @Synchronized
    fun getIncognitoHistory(): List<HistoryItem> {
        return incognitoHistoryList.toList().sortedByDescending { it.timestamp }
    }

    @Synchronized
    fun addIncognitoHistory(title: String, url: String) {
        if (!isRecordableUrl(url)) return

        val displayTitle = if (title.isBlank() || title == "Blank page" || title == "Incognito") {
            try {
                val uri = android.net.Uri.parse(url)
                uri.host ?: url
            } catch (e: Exception) {
                url
            }
        } else {
            title
        }

        val normalizedTarget = normalizeUrlForDedup(url)
        incognitoHistoryList.removeAll { normalizeUrlForDedup(it.url) == normalizedTarget }
        incognitoHistoryList.add(0, HistoryItem(
            id = UUID.randomUUID().toString(),
            title = displayTitle,
            url = url,
            timestamp = System.currentTimeMillis()
        ))

        if (incognitoHistoryList.size > MAX_HISTORY_ITEMS) {
            incognitoHistoryList.removeAt(incognitoHistoryList.size - 1)
        }
    }

    @Synchronized
    fun deleteIncognitoHistoryItem(id: String) {
        incognitoHistoryList.removeAll { it.id == id }
    }

    @Synchronized
    fun clearIncognitoHistory() {
        incognitoHistoryList.clear()
    }

    private fun saveHistory(context: Context, items: List<HistoryItem>) {
        val jsonArray = JSONArray()
        for (item in items) {
            val obj = JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("url", item.url)
                put("timestamp", item.timestamp)
            }
            jsonArray.put(obj)
        }
        getPrefs(context).edit().putString(KEY_HISTORY_JSON, jsonArray.toString()).apply()
    }
}
