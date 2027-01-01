package com.tkno.ren

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.tkno.ren.util.UpdateNotificationHelper
import com.tkno.ren.util.UpdateUtil
import java.io.File

class NotificationActionReceiver : BroadcastReceiver() {
    companion object {
        private const val PACKAGE_NAME_PREFIX = "com.tkno.ren."

        const val ACTION_INSTALL_APK = 2

        const val ACTION_KEY = PACKAGE_NAME_PREFIX + "action"
        const val NOTIFICATION_ID_KEY = PACKAGE_NAME_PREFIX + "notificationId"
        const val APK_PATH_KEY = PACKAGE_NAME_PREFIX + "apk_path"
    }

    override fun onReceive(context: Context?, intent: Intent?) {
        if (intent == null || context == null) return
        val notificationId = intent.getIntExtra(NOTIFICATION_ID_KEY, 0)
        val action = intent.getIntExtra(ACTION_KEY, -1)
        if (action == ACTION_INSTALL_APK) {
            UpdateNotificationHelper.cancelNotification(context, notificationId)
            val apkPath = intent.getStringExtra(APK_PATH_KEY)
            val explicitFile = apkPath?.takeIf { it.isNotBlank() }?.let { path ->
                runCatching {
                    val candidate = File(path).canonicalFile
                    val allowedDirs = listOfNotNull(
                        context.getExternalFilesDir("apk")?.canonicalFile,
                        File(context.filesDir, "apk").canonicalFile
                    )
                    if (allowedDirs.any { dir ->
                        candidate.path.startsWith(dir.path + File.separator)
                    } && candidate.isFile && candidate.name.endsWith(".apk", ignoreCase = true)) {
                        candidate
                    } else {
                        null
                    }
                }.getOrNull()
            }
            if (explicitFile != null) {
                UpdateUtil.installApkFile(context, explicitFile)
            } else {
                UpdateUtil.installApkFile(context)
            }
        }
    }
}
