package com.tkno.ren.util

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import java.io.File

object FileUtil {
    private const val TAG = "FileUtil"

    fun Context.getFileProvider() = "$packageName.fileprovider"

    fun getRealPath(context: Context, treeUri: Uri): String {
        val path = Uri.decode(treeUri.path.toString())
        Log.d(TAG, "getRealPath treeUri.path: $path")

        val primaryRoot = Environment.getExternalStorageDirectory().absolutePath
        if (path.contains(primaryRoot)) {
            return primaryRoot + path.substringAfter(primaryRoot)
        }

        if (path.contains("primary:")) {
            val last = path.split("primary:").last().trimStart('/')
            val base = Environment.getExternalStorageDirectory().absolutePath
            return if (last.isEmpty()) base else "$base/$last"
        }

        val sdCardRegex = """([A-Fa-f0-9]{4}-[A-Fa-f0-9]{4}):""".toRegex()
        val match = sdCardRegex.findAll(path).lastOrNull()
        if (match != null) {
            val uuid = match.groupValues[1]
            val last = path.substring(match.range.last + 1).trimStart('/')
            return if (last.isEmpty()) "/storage/$uuid" else "/storage/$uuid/$last"
        }

        Toast.makeText(context, "This directory is not supported", Toast.LENGTH_SHORT).show()
        return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
    }

    inline fun openFile(context: Context, path: String, onFailureCallback: (Throwable) -> Unit) =
        path
            .runCatching {
                createIntentForOpeningFile(context, this)?.run { context.startActivity(this) }
                    ?: throw Exception()
            }
            .onFailure { onFailureCallback(it) }

    fun createIntentForOpeningFile(context: Context, path: String?): Intent? {
        if (path == null) return null
        val uri =
            path
                .runCatching {
                    if (startsWith("content://")) {
                        DocumentFile.fromSingleUri(context, Uri.parse(this))
                            ?.takeIf { it.exists() }
                            ?.uri
                    } else {
                        val localPath =
                            if (startsWith("file://")) Uri.parse(this).path ?: this else this
                        File(localPath).takeIf { it.exists() }?.let { file ->
                            FileProvider.getUriForFile(context, context.getFileProvider(), file)
                        }
                    }
                }
                .getOrNull() ?: return null

        return Intent(Intent.ACTION_VIEW).apply {
            flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
            data = uri
        }
    }

    fun openDirectory(context: Context, directory: File): Boolean {
        val customUriString = PreferenceUtil.getAppUpdateDirectoryUri(context)
        if (customUriString.isNotBlank() && directory.absolutePath == PreferenceUtil.getAppUpdateDirectory(context)) {
            val safIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(customUriString), "vnd.android.document/directory")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (runCatching { context.startActivity(safIntent) }.isSuccess) {
                return true
            }
        }

        val targetDir =
            if (directory.isDirectory) directory else directory.parentFile ?: directory
        if (!targetDir.exists()) {
            targetDir.mkdirs()
        }

        val extDir = Environment.getExternalStorageDirectory()
        val extRoot = runCatching { extDir.canonicalPath }.getOrNull()
        val dirPath = runCatching { targetDir.canonicalPath }.getOrNull()
        if (
            extRoot != null &&
                dirPath != null &&
                (dirPath == extRoot || dirPath.startsWith(extRoot + File.separator))
        ) {
            val relativePath =
                if (dirPath == extRoot) ""
                else dirPath.substring(extRoot.length + 1).replace(File.separatorChar, '/')
            val docId = if (relativePath.isEmpty()) "primary:" else "primary:$relativePath"
            val docUri =
                DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents",
                    docId,
                )
            val docIntent =
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
            if (runCatching { context.startActivity(docIntent) }.isSuccess) {
                return true
            }
        }

        val contentUri =
            runCatching {
                    FileProvider.getUriForFile(context, context.getFileProvider(), targetDir)
                }
                .getOrNull()
        if (contentUri != null) {
            val providerIntent =
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(contentUri, DocumentsContract.Document.MIME_TYPE_DIR)
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
            if (runCatching { context.startActivity(providerIntent) }.isSuccess) {
                return true
            }
        }

        return runCatching {
            val downloadsIntent = Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(downloadsIntent)
            true
        }.getOrDefault(false)
    }
}
