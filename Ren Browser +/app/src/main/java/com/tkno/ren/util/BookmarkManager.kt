package com.tkno.ren.util

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.util.Locale
import java.util.UUID
import java.util.regex.Pattern

data class BookmarkFolder(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val parentId: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)

data class BookmarkItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val favicon: String? = null,
    val folderId: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)

data class BookmarkImportResult(
    val importedBookmarks: Int,
    val importedFolders: Int,
    val isSuccess: Boolean,
    val errorMessage: String? = null
)

object BookmarkManager {

    private const val BOOKMARKS_FILE_NAME = "bookmarks.json"
    private const val PREFS_NAME = "ren_bookmarks_prefs"
    private const val KEY_INITIALIZED = "bookmarks_initialized"

    private val folderList = mutableListOf<BookmarkFolder>()
    private val bookmarkList = mutableListOf<BookmarkItem>()
    private var isLoaded = false
    private val lock = Any()

    internal fun isSafeBookmarkUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty() || trimmed.equals("about:blank", ignoreCase = true)) return false
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
            (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            val lower = trimmed.lowercase(Locale.ROOT)
            (lower.startsWith("http://") || lower.startsWith("https://")) && lower.length > 8
        }
    }

    /**
     * Initializes bookmarks and loads stored data into memory.
     */
    private fun ensureLoaded(context: Context) {
        synchronized(lock) {
            if (isLoaded) return

            val file = File(context.filesDir, BOOKMARKS_FILE_NAME)
            if (file.exists()) {
                try {
                    val content = file.readText(Charsets.UTF_8)
                    loadFromJsonString(content)
                    isLoaded = true
                    return
                } catch (e: Exception) {
                    e.printStackTrace()
                    // Preserve corrupted bookmarks file for recovery instead of silently overwriting it
                    try {
                        val backup = File(context.filesDir, "$BOOKMARKS_FILE_NAME.corrupt")
                        file.copyTo(backup, overwrite = true)
                    } catch (_: Exception) {}
                }
            }

            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val alreadyInit = prefs.getBoolean(KEY_INITIALIZED, false)

            if (!alreadyInit || (folderList.isEmpty() && bookmarkList.isEmpty())) {
                populateDefaults()
                prefs.edit().putBoolean(KEY_INITIALIZED, true).apply()
                saveToFile(context)
            }
            isLoaded = true
        }
    }

    private fun populateDefaults() {
        folderList.clear()
        bookmarkList.clear()

        val now = System.currentTimeMillis()
        val defaultItems = listOf(
            BookmarkItem(title = "Google", url = "https://www.google.com", timestamp = now),
            BookmarkItem(title = "Wikipedia", url = "https://www.wikipedia.org", timestamp = now + 1),
            BookmarkItem(title = "GitHub", url = "https://github.com", timestamp = now + 2),
            BookmarkItem(title = "DuckDuckGo", url = "https://duckduckgo.com", timestamp = now + 3),
            BookmarkItem(title = "Tor Project", url = "https://www.torproject.org", timestamp = now + 4),
            BookmarkItem(title = "Ren Browser", url = "https://github.com/hamzabellouch/ren-browser", timestamp = now + 5)
        )
        bookmarkList.addAll(defaultItems)
    }

    private fun loadFromJsonString(jsonString: String) {
        folderList.clear()
        bookmarkList.clear()

        val rootObj = JSONObject(jsonString)
        val foldersArray = rootObj.optJSONArray("folders") ?: JSONArray()
        for (i in 0 until foldersArray.length()) {
            val fObj = foldersArray.getJSONObject(i)
            val id = fObj.optString("id", UUID.randomUUID().toString())
            val title = fObj.optString("title", "Folder")
            val parentId = if (fObj.has("parentId") && !fObj.isNull("parentId")) {
                val p = fObj.optString("parentId")
                if (p.isNotBlank() && p != "null") p else null
            } else null
            val timestamp = fObj.optLong("timestamp", System.currentTimeMillis())

            folderList.add(BookmarkFolder(id, title, parentId, timestamp))
        }

        val bookmarksArray = rootObj.optJSONArray("bookmarks") ?: JSONArray()
        for (i in 0 until bookmarksArray.length()) {
            val bObj = bookmarksArray.getJSONObject(i)
            val id = bObj.optString("id", UUID.randomUUID().toString())
            val title = bObj.optString("title", "Untitled")
            val url = bObj.optString("url", "")
            val favicon = if (bObj.has("favicon") && !bObj.isNull("favicon")) bObj.optString("favicon") else null
            val folderId = if (bObj.has("folderId") && !bObj.isNull("folderId")) {
                val f = bObj.optString("folderId")
                if (f.isNotBlank() && f != "null") f else null
            } else null
            val timestamp = bObj.optLong("timestamp", System.currentTimeMillis())

            if (isSafeBookmarkUrl(url)) {
                bookmarkList.add(BookmarkItem(id, title, url.trim(), favicon, folderId, timestamp))
            }
        }
    }

    private fun saveToFile(context: Context) {
        synchronized(lock) {
            val tmpFile = File(context.filesDir, "$BOOKMARKS_FILE_NAME.tmp")
            val targetFile = File(context.filesDir, BOOKMARKS_FILE_NAME)
            try {
                val rootObj = JSONObject()
                rootObj.put("version", 1)

                val foldersArray = JSONArray()
                for (f in folderList) {
                    val fObj = JSONObject().apply {
                        put("id", f.id)
                        put("title", f.title)
                        put("parentId", f.parentId ?: JSONObject.NULL)
                        put("timestamp", f.timestamp)
                    }
                    foldersArray.put(fObj)
                }
                rootObj.put("folders", foldersArray)

                val bookmarksArray = JSONArray()
                for (b in bookmarkList) {
                    val bObj = JSONObject().apply {
                        put("id", b.id)
                        put("title", b.title)
                        put("url", b.url)
                        put("favicon", b.favicon ?: JSONObject.NULL)
                        put("folderId", b.folderId ?: JSONObject.NULL)
                        put("timestamp", b.timestamp)
                    }
                    bookmarksArray.put(bObj)
                }
                rootObj.put("bookmarks", bookmarksArray)

                tmpFile.writeText(rootObj.toString(2), Charsets.UTF_8)
                if (!tmpFile.renameTo(targetFile)) {
                    targetFile.writeText(rootObj.toString(2), Charsets.UTF_8)
                    tmpFile.delete()
                }
            } catch (e: Exception) {
                try { tmpFile.delete() } catch (_: Exception) {}
                e.printStackTrace()
            }
        }
    }

    // ==========================================
    // Folder CRUD Operations
    // ==========================================

    fun getFolders(context: Context): List<BookmarkFolder> {
        ensureLoaded(context)
        synchronized(lock) {
            return folderList.toList()
        }
    }

    fun getFolderById(context: Context, folderId: String): BookmarkFolder? {
        ensureLoaded(context)
        synchronized(lock) {
            return folderList.firstOrNull { it.id == folderId }
        }
    }

    fun getSubfolders(context: Context, parentId: String?): List<BookmarkFolder> {
        ensureLoaded(context)
        synchronized(lock) {
            return folderList
                .filter { it.parentId == parentId }
                .sortedBy { it.title.lowercase(Locale.ROOT) }
        }
    }

    fun addFolder(context: Context, title: String, parentId: String? = null): BookmarkFolder {
        ensureLoaded(context)
        val cleanTitle = title.trim().ifBlank { "New Folder" }
        val newFolder = BookmarkFolder(
            id = UUID.randomUUID().toString(),
            title = cleanTitle,
            parentId = parentId,
            timestamp = System.currentTimeMillis()
        )
        synchronized(lock) {
            folderList.add(newFolder)
            saveToFile(context)
        }
        return newFolder
    }

    private fun isDescendantOf(candidateParentId: String?, folderId: String): Boolean {
        var current = candidateParentId
        val visited = mutableSetOf<String>()
        while (current != null && visited.add(current)) {
            if (current == folderId) return true
            current = folderList.firstOrNull { it.id == current }?.parentId
        }
        return false
    }

    fun updateFolder(
        context: Context,
        folderId: String,
        newTitle: String,
        newParentId: String? = null,
        updateParentId: Boolean = false
    ): Boolean {
        ensureLoaded(context)
        synchronized(lock) {
            val index = folderList.indexOfFirst { it.id == folderId }
            if (index != -1) {
                val current = folderList[index]
                val resolvedParent = if (updateParentId) {
                    if (isDescendantOf(newParentId, folderId)) current.parentId else newParentId
                } else {
                    val candidate = newParentId ?: current.parentId
                    if (isDescendantOf(candidate, folderId)) current.parentId else candidate
                }
                folderList[index] = current.copy(
                    title = newTitle.trim().ifBlank { current.title },
                    parentId = resolvedParent
                )
                saveToFile(context)
                return true
            }
        }
        return false
    }

    fun deleteFolder(context: Context, folderId: String, recursive: Boolean = true): Boolean {
        ensureLoaded(context)
        synchronized(lock) {
            val folderToDelete = folderList.firstOrNull { it.id == folderId } ?: return false

            if (recursive) {
                val allFolderIdsToDelete = mutableSetOf<String>()
                fun collectIds(id: String) {
                    if (!allFolderIdsToDelete.add(id)) return
                    val children = folderList.filter { it.parentId == id }
                    for (c in children) {
                        collectIds(c.id)
                    }
                }
                collectIds(folderId)

                folderList.removeAll { allFolderIdsToDelete.contains(it.id) }
                bookmarkList.removeAll { it.folderId != null && allFolderIdsToDelete.contains(it.folderId) }
            } else {
                val parent = folderToDelete.parentId
                for (i in folderList.indices) {
                    if (folderList[i].parentId == folderId) {
                        folderList[i] = folderList[i].copy(parentId = parent)
                    }
                }
                for (i in bookmarkList.indices) {
                    if (bookmarkList[i].folderId == folderId) {
                        bookmarkList[i] = bookmarkList[i].copy(folderId = parent)
                    }
                }
                folderList.removeAll { it.id == folderId }
            }

            saveToFile(context)
            return true
        }
    }

    fun getBreadcrumbs(context: Context, folderId: String?): List<BookmarkFolder> {
        ensureLoaded(context)
        if (folderId == null) return emptyList()

        val breadcrumbs = mutableListOf<BookmarkFolder>()
        synchronized(lock) {
            var currId: String? = folderId
            val visited = mutableSetOf<String>()
            while (currId != null && visited.add(currId)) {
                val folder = folderList.firstOrNull { it.id == currId } ?: break
                breadcrumbs.add(0, folder)
                currId = folder.parentId
            }
        }
        return breadcrumbs
    }

    fun getFolderPath(context: Context, folderId: String?): String {
        if (folderId == null) return "Root"
        val crumbs = getBreadcrumbs(context, folderId)
        return if (crumbs.isEmpty()) "Root" else crumbs.joinToString(" / ") { it.title }
    }

    // ==========================================
    // Bookmark CRUD Operations
    // ==========================================

    fun getBookmarks(context: Context): List<BookmarkItem> {
        ensureLoaded(context)
        synchronized(lock) {
            return bookmarkList.toList().sortedByDescending { it.timestamp }
        }
    }

    fun getBookmarkById(context: Context, id: String): BookmarkItem? {
        ensureLoaded(context)
        synchronized(lock) {
            return bookmarkList.firstOrNull { it.id == id }
        }
    }

    fun getBookmarkByUrl(context: Context, url: String): BookmarkItem? {
        ensureLoaded(context)
        if (url.isBlank() || url == "about:blank") return null
        val normalizedUrl = normalizeUrl(url)
        synchronized(lock) {
            return bookmarkList.firstOrNull { normalizeUrl(it.url) == normalizedUrl }
        }
    }

    fun isBookmarked(context: Context, url: String): Boolean {
        return getBookmarkByUrl(context, url) != null
    }

    fun getBookmarksInFolder(context: Context, folderId: String?): List<BookmarkItem> {
        ensureLoaded(context)
        synchronized(lock) {
            return bookmarkList
                .filter { it.folderId == folderId }
                .sortedByDescending { it.timestamp }
        }
    }

    fun addBookmark(
        context: Context,
        title: String,
        url: String,
        folderId: String? = null,
        favicon: String? = null
    ): BookmarkItem? {
        ensureLoaded(context)
        val cleanUrl = url.trim()
        if (!isSafeBookmarkUrl(cleanUrl)) return null

        val cleanTitle = if (title.isBlank() || title == "Blank page") {
            try {
                URI(cleanUrl).host ?: cleanUrl
            } catch (_: Exception) {
                cleanUrl
            }
        } else {
            title.trim()
        }

        val newItem = BookmarkItem(
            id = UUID.randomUUID().toString(),
            title = cleanTitle,
            url = cleanUrl,
            favicon = favicon,
            folderId = folderId,
            timestamp = System.currentTimeMillis()
        )

        synchronized(lock) {
            bookmarkList.removeAll { normalizeUrl(it.url) == normalizeUrl(cleanUrl) }
            bookmarkList.add(0, newItem)
            saveToFile(context)
        }
        return newItem
    }

    fun updateBookmark(
        context: Context,
        id: String,
        title: String,
        url: String,
        folderId: String? = null,
        favicon: String? = null,
        updateFolderId: Boolean = false
    ): Boolean {
        ensureLoaded(context)
        val trimmedUrl = url.trim()
        synchronized(lock) {
            val index = bookmarkList.indexOfFirst { it.id == id }
            if (index != -1) {
                val current = bookmarkList[index]
                val resolvedUrl = when {
                    trimmedUrl.isBlank() -> current.url
                    isSafeBookmarkUrl(trimmedUrl) -> trimmedUrl
                    else -> return false
                }
                bookmarkList[index] = current.copy(
                    title = title.trim().ifBlank { current.title },
                    url = resolvedUrl,
                    folderId = if (updateFolderId) folderId else (folderId ?: current.folderId),
                    favicon = favicon ?: current.favicon
                )
                saveToFile(context)
                return true
            }
        }
        return false
    }

    fun deleteBookmark(context: Context, id: String): Boolean {
        ensureLoaded(context)
        synchronized(lock) {
            val removed = bookmarkList.removeAll { it.id == id }
            if (removed) {
                saveToFile(context)
            }
            return removed
        }
    }

    fun deleteBookmarkByUrl(context: Context, url: String): Boolean {
        ensureLoaded(context)
        val normalized = normalizeUrl(url)
        synchronized(lock) {
            val removed = bookmarkList.removeAll { normalizeUrl(it.url) == normalized }
            if (removed) {
                saveToFile(context)
            }
            return removed
        }
    }

    fun toggleBookmark(context: Context, title: String, url: String, folderId: String? = null): Boolean {
        ensureLoaded(context)
        val existing = getBookmarkByUrl(context, url)
        return if (existing != null) {
            deleteBookmark(context, existing.id)
            false
        } else {
            addBookmark(context, title, url, folderId) != null
        }
    }

    fun moveBookmark(context: Context, id: String, newFolderId: String?): Boolean {
        ensureLoaded(context)
        synchronized(lock) {
            val index = bookmarkList.indexOfFirst { it.id == id }
            if (index != -1) {
                bookmarkList[index] = bookmarkList[index].copy(folderId = newFolderId)
                saveToFile(context)
                return true
            }
        }
        return false
    }

    fun searchBookmarks(context: Context, query: String): List<BookmarkItem> {
        ensureLoaded(context)
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isBlank()) return emptyList()

        synchronized(lock) {
            return bookmarkList.filter {
                it.title.lowercase(Locale.ROOT).contains(q) || it.url.lowercase(Locale.ROOT).contains(q)
            }.sortedByDescending { it.timestamp }
        }
    }

    fun clearAll(context: Context) {
        synchronized(lock) {
            folderList.clear()
            bookmarkList.clear()
            saveToFile(context)
        }
    }

    // ==========================================
    // Netscape HTML & JSON Export
    // ==========================================

    fun exportToNetscapeHtml(context: Context): String {
        ensureLoaded(context)
        val sb = StringBuilder()
        sb.append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n")
        sb.append("<!-- This is an automatically generated file.\n")
        sb.append("     It will be read and overwritten.\n")
        sb.append("     DO NOT EDIT! -->\n")
        sb.append("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n")
        sb.append("<TITLE>Bookmarks</TITLE>\n")
        sb.append("<H1>Bookmarks</H1>\n")
        sb.append("<DL><p>\n")

        synchronized(lock) {
            exportFolderChildrenHtml(null, sb, "    ")
        }

        sb.append("</DL><p>\n")
        return sb.toString()
    }

    private fun exportFolderChildrenHtml(
        folderId: String?,
        sb: StringBuilder,
        indent: String
    ) {
        val subfolders = folderList.filter { it.parentId == folderId }.sortedBy { it.title }
        for (folder in subfolders) {
            val addDate = folder.timestamp / 1000
            val escapedTitle = escapeHtml(folder.title)
            sb.append("$indent<DT><H3 ADD_DATE=\"$addDate\" LAST_MODIFIED=\"$addDate\">$escapedTitle</H3>\n")
            sb.append("$indent<DL><p>\n")
            exportFolderChildrenHtml(folder.id, sb, "$indent    ")
            sb.append("$indent</DL><p>\n")
        }

        val bookmarks = bookmarkList.filter { it.folderId == folderId }.sortedBy { it.title }
        for (item in bookmarks) {
            val addDate = item.timestamp / 1000
            val escapedUrl = escapeHtml(item.url)
            val escapedTitle = escapeHtml(item.title)
            val iconAttr = if (!item.favicon.isNullOrBlank()) " ICON=\"${escapeHtml(item.favicon)}\"" else ""
            sb.append("$indent<DT><A HREF=\"$escapedUrl\" ADD_DATE=\"$addDate\"$iconAttr>$escapedTitle</A>\n")
        }
    }

    fun exportToJson(context: Context): String {
        ensureLoaded(context)
        synchronized(lock) {
            val rootObj = JSONObject()
            rootObj.put("version", 1)

            val foldersArray = JSONArray()
            for (f in folderList) {
                foldersArray.put(JSONObject().apply {
                    put("id", f.id)
                    put("title", f.title)
                    put("parentId", f.parentId ?: JSONObject.NULL)
                    put("timestamp", f.timestamp)
                })
            }
            rootObj.put("folders", foldersArray)

            val bookmarksArray = JSONArray()
            for (b in bookmarkList) {
                bookmarksArray.put(JSONObject().apply {
                    put("id", b.id)
                    put("title", b.title)
                    put("url", b.url)
                    put("favicon", b.favicon ?: JSONObject.NULL)
                    put("folderId", b.folderId ?: JSONObject.NULL)
                    put("timestamp", b.timestamp)
                })
            }
            rootObj.put("bookmarks", bookmarksArray)
            return rootObj.toString(2)
        }
    }

    // ==========================================
    // Netscape HTML & JSON Import
    // ==========================================

    fun importFromJson(context: Context, jsonString: String, clearExisting: Boolean = false): BookmarkImportResult {
        ensureLoaded(context)
        return try {
            val trimmed = jsonString.trim()
            if (trimmed.isBlank()) {
                return BookmarkImportResult(0, 0, false, "JSON content is empty")
            }

            var importedBookmarks = 0
            var importedFolders = 0

            synchronized(lock) {
                if (clearExisting) {
                    folderList.clear()
                    bookmarkList.clear()
                }

                if (trimmed.startsWith("[")) {
                    val arr = JSONArray(trimmed)
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val title = obj.optString("title", "Untitled")
                        val url = obj.optString("url", "")
                        if (isSafeBookmarkUrl(url)) {
                            addBookmarkInternal(title, url, null, null)
                            importedBookmarks++
                        }
                    }
                } else {
                    val rootObj = JSONObject(trimmed)
                    val foldersArray = rootObj.optJSONArray("folders") ?: JSONArray()
                    val folderIdMap = mutableMapOf<String, String>() // oldId -> newId
                    val pendingParents = mutableListOf<Pair<String, String>>() // newId -> oldParentId

                    // Pass 1: create all folders so child folders appearing before parents preserve hierarchy
                    for (i in 0 until foldersArray.length()) {
                        val fObj = foldersArray.getJSONObject(i)
                        val oldId = fObj.optString("id", "")
                        val title = fObj.optString("title", "Folder")
                        val oldParentId = if (fObj.has("parentId") && !fObj.isNull("parentId")) {
                            fObj.optString("parentId").takeIf { it.isNotBlank() && it != "null" }
                        } else null

                        val newFolder = BookmarkFolder(
                            id = UUID.randomUUID().toString(),
                            title = title,
                            parentId = null,
                            timestamp = fObj.optLong("timestamp", System.currentTimeMillis())
                        )
                        if (oldId.isNotBlank()) {
                            folderIdMap[oldId] = newFolder.id
                        }
                        if (oldParentId != null) {
                            pendingParents.add(newFolder.id to oldParentId)
                        }
                        folderList.add(newFolder)
                        importedFolders++
                    }

                    // Pass 2: link parentId references
                    for ((newId, oldParentId) in pendingParents) {
                        val mappedParent = folderIdMap[oldParentId] ?: continue
                        val idx = folderList.indexOfFirst { it.id == newId }
                        if (idx >= 0 && !isDescendantOf(mappedParent, newId)) {
                            folderList[idx] = folderList[idx].copy(parentId = mappedParent)
                        }
                    }

                    val bookmarksArray = rootObj.optJSONArray("bookmarks") ?: JSONArray()
                    for (i in 0 until bookmarksArray.length()) {
                        val bObj = bookmarksArray.getJSONObject(i)
                        val title = bObj.optString("title", "Untitled")
                        val url = bObj.optString("url", "")
                        val favicon = if (bObj.has("favicon") && !bObj.isNull("favicon")) bObj.optString("favicon") else null
                        val oldFolderId = if (bObj.has("folderId") && !bObj.isNull("folderId")) bObj.optString("folderId") else null
                        val newFolderId = if (oldFolderId != null) folderIdMap[oldFolderId] else null
                        val timestamp = bObj.optLong("timestamp", System.currentTimeMillis())

                        if (isSafeBookmarkUrl(url)) {
                            addBookmarkInternal(title, url, newFolderId, favicon, timestamp)
                            importedBookmarks++
                        }
                    }
                }

                saveToFile(context)
            }

            BookmarkImportResult(importedBookmarks, importedFolders, true)
        } catch (e: Exception) {
            BookmarkImportResult(0, 0, false, "JSON parse error: ${e.localizedMessage}")
        }
    }

    internal fun parseNetscapeHtml(
        htmlContent: String,
        targetFolderId: String? = null
    ): Pair<List<BookmarkFolder>, List<BookmarkItem>> {
        val parsedFolders = mutableListOf<BookmarkFolder>()
        val parsedBookmarks = mutableListOf<BookmarkItem>()

        val folderStack = ArrayDeque<String?>()
        folderStack.addLast(targetFolderId)
        var pendingFolderId: String? = null

        val tagPattern = Pattern.compile(
            "(?i)(<h3\\b([^>]*)>(.*?)</h3>)|(<a\\b([^>]*?)>(.*?)</a>)|(<dl\\b[^>]*>)|(</dl>)",
            Pattern.DOTALL
        )

        val matcher = tagPattern.matcher(htmlContent)
        while (matcher.find()) {
            when {
                matcher.group(1) != null -> {
                    val attrs = matcher.group(2) ?: ""
                    val rawTitle = matcher.group(3) ?: "Folder"
                    val folderTitle = unescapeHtml(rawTitle.trim().replace(Regex("<[^>]*>"), ""))
                    val addDateSec = extractAttributeValue(attrs, "ADD_DATE")?.toLongOrNull()
                    val timestamp = if (addDateSec != null) {
                        if (addDateSec < 100_000_000_000L) addDateSec * 1000 else addDateSec
                    } else System.currentTimeMillis()

                    val parent = if (folderStack.isNotEmpty()) folderStack.last() else targetFolderId
                    val newFolder = BookmarkFolder(
                        id = UUID.randomUUID().toString(),
                        title = folderTitle.ifBlank { "Folder" },
                        parentId = parent,
                        timestamp = timestamp
                    )
                    parsedFolders.add(newFolder)
                    pendingFolderId = newFolder.id
                }
                matcher.group(4) != null -> {
                    val attrs = matcher.group(5) ?: ""
                    val rawTitle = matcher.group(6) ?: ""
                    val bookmarkTitle = unescapeHtml(rawTitle.trim().replace(Regex("<[^>]*>"), ""))

                    val rawUrl = extractAttributeValue(attrs, "HREF")
                    val icon = extractAttributeValue(attrs, "ICON")
                    val addDateSec = extractAttributeValue(attrs, "ADD_DATE")?.toLongOrNull()
                    val timestamp = if (addDateSec != null) {
                        if (addDateSec < 100_000_000_000L) addDateSec * 1000 else addDateSec
                    } else System.currentTimeMillis()

                    if (!rawUrl.isNullOrBlank()) {
                        val cleanUrl = unescapeHtml(rawUrl).trim()
                        if (isSafeBookmarkUrl(cleanUrl)) {
                            val currentFolder = if (folderStack.isNotEmpty()) folderStack.last() else targetFolderId
                            parsedBookmarks.add(
                                BookmarkItem(
                                    id = UUID.randomUUID().toString(),
                                    title = bookmarkTitle.ifBlank { cleanUrl },
                                    url = cleanUrl,
                                    favicon = icon,
                                    folderId = currentFolder,
                                    timestamp = timestamp
                                )
                            )
                        }
                    }
                }
                matcher.group(7) != null -> {
                    if (pendingFolderId != null) {
                        folderStack.addLast(pendingFolderId)
                        pendingFolderId = null
                    } else {
                        folderStack.addLast(folderStack.lastOrNull() ?: targetFolderId)
                    }
                }
                matcher.group(8) != null -> {
                    pendingFolderId = null
                    if (folderStack.size > 1) {
                        folderStack.removeLast()
                    }
                }
            }
        }
        return parsedFolders to parsedBookmarks
    }

    fun importFromNetscapeHtml(
        context: Context,
        htmlContent: String,
        targetFolderId: String? = null,
        clearExisting: Boolean = false
    ): BookmarkImportResult {
        ensureLoaded(context)
        return try {
            val content = htmlContent.trim()
            if (content.isBlank()) {
                return BookmarkImportResult(0, 0, false, "HTML content is empty")
            }

            val (parsedFolders, parsedBookmarks) = parseNetscapeHtml(content, targetFolderId)

            synchronized(lock) {
                if (clearExisting) {
                    folderList.clear()
                    bookmarkList.clear()
                }
                folderList.addAll(parsedFolders)
                for (item in parsedBookmarks) {
                    addBookmarkInternal(
                        title = item.title,
                        url = item.url,
                        folderId = item.folderId,
                        favicon = item.favicon,
                        timestamp = item.timestamp
                    )
                }
                saveToFile(context)
            }

            BookmarkImportResult(parsedBookmarks.size, parsedFolders.size, true)
        } catch (e: Exception) {
            BookmarkImportResult(0, 0, false, "Import failed: ${e.localizedMessage}")
        }
    }

    private fun addBookmarkInternal(
        title: String,
        url: String,
        folderId: String?,
        favicon: String?,
        timestamp: Long = System.currentTimeMillis()
    ) {
        val cleanUrl = url.trim()
        val cleanTitle = title.trim().ifBlank { cleanUrl }
        bookmarkList.removeAll { normalizeUrl(it.url) == normalizeUrl(cleanUrl) }
        bookmarkList.add(
            BookmarkItem(
                id = UUID.randomUUID().toString(),
                title = cleanTitle,
                url = cleanUrl,
                favicon = favicon,
                folderId = folderId,
                timestamp = timestamp
            )
        )
    }

    internal fun extractAttributeValue(attrString: String, attrName: String): String? {
        val pattern = Pattern.compile(
            "(?i)\\b${Pattern.quote(attrName)}\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))"
        )
        val m = pattern.matcher(attrString)
        if (m.find()) {
            return m.group(1) ?: m.group(2) ?: m.group(3)
        }
        return null
    }

    internal fun escapeHtml(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
    }

    internal fun unescapeHtml(text: String): String {
        if (!text.contains('&')) return text
        val numericDecoded = Regex("&#(x[0-9a-fA-F]+|\\d+);").replace(text) { match ->
            val raw = match.groupValues[1]
            val codePoint = if (raw.startsWith("x", ignoreCase = true)) {
                raw.substring(1).toIntOrNull(16)
            } else {
                raw.toIntOrNull(10)
            }
            if (codePoint != null && Character.isValidCodePoint(codePoint)) {
                String(Character.toChars(codePoint))
            } else {
                match.value
            }
        }
        return numericDecoded
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
    }

    private fun normalizeUrl(url: String): String {
        var clean = url.trim().lowercase(Locale.ROOT)
        if (clean.endsWith("/")) {
            clean = clean.dropLast(1)
        }
        return clean
    }
}
