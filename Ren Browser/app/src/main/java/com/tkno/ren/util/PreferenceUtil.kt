package com.tkno.ren.util

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

const val STABLE = 0
const val PRE_RELEASE = 1
const val AUTO_UPDATE = "auto_update_enabled"
const val UPDATE_CHANNEL = "update_channel"
const val APP_UPDATE_DIRECTORY = "app_update_directory"
const val APP_UPDATE_DIRECTORY_URI = "app_update_directory_uri"
const val UPDATE_BELL = "update_bell_enabled"
const val APP_UPDATE_LAST_CHECK_TIME = "app_last_update_check_time"
const val APP_UPDATE_INTERVAL_TWO_DAYS = 2 * 86_400_000L

object PreferenceUtil {
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences("links_prefs", Context.MODE_PRIVATE)
    }

    private fun ensurePrefs(context: Context): SharedPreferences {
        return prefs ?: context.applicationContext.getSharedPreferences("links_prefs", Context.MODE_PRIVATE).also {
            prefs = it
        }
    }

    fun isAutoUpdateEnabled(context: Context): Boolean =
        ensurePrefs(context).getBoolean(AUTO_UPDATE, false)

    fun setAutoUpdateEnabled(context: Context, enabled: Boolean) {
        ensurePrefs(context).edit().putBoolean(AUTO_UPDATE, enabled).apply()
    }

    fun getUpdateChannel(context: Context): Int =
        ensurePrefs(context).getInt(UPDATE_CHANNEL, PRE_RELEASE)

    fun setUpdateChannel(context: Context, channel: Int) {
        ensurePrefs(context).edit().putInt(UPDATE_CHANNEL, channel).apply()
    }

    fun getAppUpdateDirectory(context: Context): String =
        ensurePrefs(context).getString(APP_UPDATE_DIRECTORY, "") ?: ""

    fun setAppUpdateDirectory(context: Context, path: String) {
        ensurePrefs(context).edit().putString(APP_UPDATE_DIRECTORY, path).apply()
    }

    fun getAppUpdateDirectoryUri(context: Context): String =
        ensurePrefs(context).getString(APP_UPDATE_DIRECTORY_URI, "") ?: ""

    fun setAppUpdateDirectoryUri(context: Context, uriString: String) {
        ensurePrefs(context).edit().putString(APP_UPDATE_DIRECTORY_URI, uriString).apply()
    }

    fun isUpdateBellEnabled(context: Context): Boolean =
        ensurePrefs(context).getBoolean(UPDATE_BELL, true)

    fun setUpdateBellEnabled(context: Context, enabled: Boolean) {
        ensurePrefs(context).edit().putBoolean(UPDATE_BELL, enabled).apply()
    }

    fun isAppUpdateCheckDue(context: Context, intervalMillis: Long = APP_UPDATE_INTERVAL_TWO_DAYS): Boolean {
        val lastCheck = ensurePrefs(context).getLong(APP_UPDATE_LAST_CHECK_TIME, 0L)
        return System.currentTimeMillis() - lastCheck >= intervalMillis
    }

    fun recordAppUpdateCheckTime(context: Context) {
        ensurePrefs(context).edit().putLong(APP_UPDATE_LAST_CHECK_TIME, System.currentTimeMillis()).apply()
    }

    fun isNetworkAvailableForDownload(context: Context): Boolean {
        val connectivityManager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
        val network = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
