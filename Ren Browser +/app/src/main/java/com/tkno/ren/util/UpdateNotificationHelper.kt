package com.tkno.ren.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.tkno.ren.MainActivity
import com.tkno.ren.NotificationActionReceiver
import com.tkno.ren.R

object UpdateNotificationHelper {

    const val CHANNEL_ID = "ren_app_updates"
    const val UPDATE_NOTIFICATION_ID = 999

    const val EXTRA_NAVIGATE_TO = "navigate_to"
    const val NAV_TARGET_AUTO_UPDATE = "auto_update"
    const val EXTRA_TRIGGER_UPDATE = "trigger_update"

    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = context.getString(R.string.update_notification_channel_name)
            val descriptionText = context.getString(R.string.update_notification_channel_desc)
            val channel = NotificationChannel(
                CHANNEL_ID,
                name,
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = descriptionText
            }
            val notificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            notificationManager?.createNotificationChannel(channel)
        }
    }

    private fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    fun cancelNotification(context: Context, notificationId: Int) {
        NotificationManagerCompat.from(context).cancel(notificationId)
    }

    fun notifyProgress(
        context: Context,
        title: String,
        notificationId: Int = UPDATE_NOTIFICATION_ID,
        progress: Int,
        text: String,
    ) {
        if (!hasNotificationPermission(context)) return
        createNotificationChannel(context)

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_downloads)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress.coerceIn(0, 100), progress <= 0)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        }
    }

    fun finishNotification(
        context: Context,
        notificationId: Int = UPDATE_NOTIFICATION_ID,
        title: String,
        text: String,
    ) {
        if (!hasNotificationPermission(context)) return
        createNotificationChannel(context)

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_downloads)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(false)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        }
    }

    fun showUpdateNotification(context: Context, releaseName: String) {
        if (!hasNotificationPermission(context)) return
        createNotificationChannel(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_NAVIGATE_TO, NAV_TARGET_AUTO_UPDATE)
            putExtra(EXTRA_TRIGGER_UPDATE, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            UPDATE_NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_downloads)
            .setContentTitle(context.getString(R.string.update_available_title, releaseName))
            .setContentText(context.getString(R.string.update_available_desc))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .addAction(0, context.getString(R.string.download), pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

        runCatching {
            NotificationManagerCompat.from(context).notify(UPDATE_NOTIFICATION_ID, builder.build())
        }
    }

    fun showUpdateDownloadProgressNotification(
        context: Context,
        progress: Int,
        releaseName: String,
    ) {
        if (!hasNotificationPermission(context)) return
        createNotificationChannel(context)

        val title = context.getString(R.string.downloading) + " ($releaseName)"
        val text = "$progress%"
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_downloads)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress.coerceIn(0, 100), progress <= 0)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        runCatching {
            NotificationManagerCompat.from(context).notify(UPDATE_NOTIFICATION_ID, builder.build())
        }
    }

    fun showUpdateReadyNotification(
        context: Context,
        releaseName: String,
        apkPath: String? = null,
    ) {
        if (!hasNotificationPermission(context)) return
        createNotificationChannel(context)

        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            putExtra(NotificationActionReceiver.NOTIFICATION_ID_KEY, UPDATE_NOTIFICATION_ID)
            putExtra(NotificationActionReceiver.ACTION_KEY, NotificationActionReceiver.ACTION_INSTALL_APK)
            if (!apkPath.isNullOrBlank()) {
                putExtra(NotificationActionReceiver.APK_PATH_KEY, apkPath)
            }
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            UPDATE_NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_downloads)
            .setContentTitle(context.getString(R.string.update_downloaded_title))
            .setContentText(context.getString(R.string.update_downloaded_desc, releaseName))
            .setAutoCancel(true)
            .setOngoing(false)
            .setContentIntent(pendingIntent)
            .addAction(0, context.getString(R.string.install_update), pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

        runCatching {
            NotificationManagerCompat.from(context).notify(UPDATE_NOTIFICATION_ID, builder.build())
        }
    }
}
