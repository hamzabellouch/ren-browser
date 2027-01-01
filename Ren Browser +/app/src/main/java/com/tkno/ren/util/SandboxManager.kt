package com.tkno.ren.util

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import java.util.Locale

object SandboxManager {

    const val SANDBOX_PROFILE_NAME = "sandbox_profile"

    private const val PREFS_NAME = "ren_sandbox_prefs"
    private const val KEY_SANDBOX_ENABLED = "sandbox_enabled"
    private const val KEY_BLOCK_TRACKERS = "sandbox_block_trackers"
    private const val KEY_BLOCK_HARDWARE = "sandbox_block_hardware"
    private const val KEY_BLOCK_INTENTS = "sandbox_block_intents"
    private const val KEY_BLOCK_WEBRTC = "sandbox_block_webrtc"
    private const val KEY_FORGET_ON_SITE_CLOSE = "sandbox_forget_on_site_close"

    // Domain-based telemetry, tracking, analytics, and beacon hosts
    private val TRACKER_DOMAINS = hashSetOf(
        "google-analytics.com",
        "analytics.google.com",
        "googletagmanager.com",
        "doubleclick.net",
        "app-measurement.com",
        "crashlytics.com",
        "segment.io",
        "segment.com",
        "sentry.io",
        "hotjar.com",
        "mixpanel.com",
        "amplitude.com",
        "scorecardresearch.com",
        "branch.io",
        "appsflyer.com",
        "adjust.com",
        "quantserve.com",
        "newrelic.com",
        "datadoghq.com",
        "connect.facebook.net"
    )

    // Path/prefix telemetry indicators checked with boundaries to avoid false positives
    private val TRACKER_PATH_PATTERNS = listOf(
        "/beacon/",
        "/collect?",
        "/telemetry?",
        "/analytics/",
        "/event-logging"
    )

    private val mainHandler = Handler(Looper.getMainLooper())

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun isSandboxEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_SANDBOX_ENABLED, false)
    }

    /**
     * Toggles Sandbox mode using an isolated WebView profile when MULTI_PROFILE is supported,
     * preserving the user's normal cookies/logins while guaranteeing sandbox data is purged
     * when toggled off (or on transition).
     */
    fun setSandboxEnabled(
        context: Context,
        enabled: Boolean,
        webViews: List<WebView> = emptyList(),
        onPurged: (() -> Unit)? = null
    ) {
        val wasEnabled = isSandboxEnabled(context)
        getPrefs(context).edit().putBoolean(KEY_SANDBOX_ENABLED, enabled).apply()

        if (wasEnabled != enabled) {
            purgeSandboxData(context, webViews, onComplete = onPurged)
        } else {
            onPurged?.invoke()
        }
    }

    fun isBlockTrackers(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_BLOCK_TRACKERS, true)
    }

    fun setBlockTrackers(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_BLOCK_TRACKERS, enabled).apply()
    }

    fun isBlockHardware(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_BLOCK_HARDWARE, true)
    }

    fun setBlockHardware(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_BLOCK_HARDWARE, enabled).apply()
    }

    fun isBlockIntents(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_BLOCK_INTENTS, true)
    }

    fun setBlockIntents(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_BLOCK_INTENTS, enabled).apply()
    }

    fun isBlockWebRtc(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_BLOCK_WEBRTC, true)
    }

    fun setBlockWebRtc(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_BLOCK_WEBRTC, enabled).apply()
    }

    fun isForgetOnSiteCloseEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_FORGET_ON_SITE_CLOSE, true)
    }

    fun setForgetOnSiteCloseEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_FORGET_ON_SITE_CLOSE, enabled).apply()
    }

    /**
     * Clears cookies, WebStorage, and cache for the isolated sandbox profile (or clears
     * WebView state only when MULTI_PROFILE is unavailable so normal sessions aren't wiped).
     */
    fun clearSiteData(context: Context, webView: WebView? = null) {
        try {
            webView?.apply {
                stopLoading()
                clearCache(true)
                clearFormData()
                clearHistory()
                clearSslPreferences()
                clearMatches()
            }
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                val sandboxProfile = ProfileStore.getInstance().getProfile(SANDBOX_PROFILE_NAME)
                if (sandboxProfile != null) {
                    sandboxProfile.cookieManager.removeAllCookies {
                        sandboxProfile.cookieManager.removeSessionCookies {
                            sandboxProfile.cookieManager.flush()
                        }
                    }
                    sandboxProfile.webStorage.deleteAllData()
                    sandboxProfile.geolocationPermissions.clearAll()
                    return
                }
            }
            // Fallback when MULTI_PROFILE is unavailable: clear only if sandbox is currently active
            if (isSandboxEnabled(context)) {
                val cookieManager = CookieManager.getInstance()
                cookieManager.removeAllCookies {
                    cookieManager.removeSessionCookies {
                        cookieManager.flush()
                    }
                }
                WebStorage.getInstance().deleteAllData()
            }
        } catch (_: Exception) {
            // ignore cleanup errors
        }
    }

    /**
     * Checks whether an outbound network request matches a known tracking/telemetry domain or path.
     */
    fun shouldBlockRequest(url: String): Boolean {
        val lowerUrl = url.lowercase(Locale.ROOT)
        val host = try {
            java.net.URI(lowerUrl).host ?: Uri.parse(lowerUrl).host.orEmpty()
        } catch (_: Exception) {
            ""
        }
        val cleanHost = host.trimEnd('.')
        if (cleanHost.isNotEmpty()) {
            var current = cleanHost
            while (current.isNotEmpty()) {
                if (TRACKER_DOMAINS.contains(current)) return true
                val dotIdx = current.indexOf('.')
                if (dotIdx in 0 until current.length - 1) {
                    current = current.substring(dotIdx + 1)
                } else {
                    break
                }
            }
            if (cleanHost.startsWith("beacon.") || cleanHost.startsWith("telemetry.")) return true
            if ((cleanHost == "facebook.com" || cleanHost.endsWith(".facebook.com")) &&
                (lowerUrl.contains("/tr?") || lowerUrl.contains("/tr/"))
            ) {
                return true
            }
        }
        for (pattern in TRACKER_PATH_PATTERNS) {
            if (lowerUrl.contains(pattern)) return true
        }
        return false
    }

    /**
     * Purges sandboxed cookies, storage, permissions, and caches safely without deleting live
     * Chromium database files out from under the default WebView profile.
     * Invokes [onComplete] on the main thread after asynchronous cookie removal completes.
     */
    fun purgeSandboxData(
        context: Context,
        webViews: List<WebView> = emptyList(),
        onComplete: (() -> Unit)? = null
    ) {
        val notifyDone = {
            if (onComplete != null) {
                mainHandler.post { onComplete.invoke() }
            }
        }
        try {
            // 1. Stop and clear provided WebViews in memory
            for (wv in webViews) {
                try {
                    wv.stopLoading()
                    wv.clearCache(true)
                    wv.clearFormData()
                    wv.clearHistory()
                    wv.clearSslPreferences()
                    wv.clearMatches()
                } catch (_: Exception) {}
            }

            // 2. Clear isolated sandbox profile without touching normal browsing logins/cookies
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                val profileStore = ProfileStore.getInstance()
                val sandboxProfile = profileStore.getProfile(SANDBOX_PROFILE_NAME)
                if (sandboxProfile != null) {
                    sandboxProfile.webStorage.deleteAllData()
                    sandboxProfile.geolocationPermissions.clearAll()
                    sandboxProfile.cookieManager.removeAllCookies {
                        sandboxProfile.cookieManager.removeSessionCookies {
                            sandboxProfile.cookieManager.flush()
                            runCatching { profileStore.deleteProfile(SANDBOX_PROFILE_NAME) }
                            notifyDone()
                        }
                    }
                    return
                }
                notifyDone()
                return
            }

            // 3. Fallback when MULTI_PROFILE is unavailable (API/WebView without multi-profile support)
            WebStorage.getInstance().deleteAllData()
            GeolocationPermissions.getInstance().clearAll()
            val cookieManager = CookieManager.getInstance()
            cookieManager.removeAllCookies {
                cookieManager.removeSessionCookies {
                    cookieManager.flush()
                    notifyDone()
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            notifyDone()
        }
    }
}
