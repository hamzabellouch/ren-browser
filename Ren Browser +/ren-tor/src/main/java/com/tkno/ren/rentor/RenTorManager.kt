package com.tkno.ren.rentor

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import android.webkit.GeolocationPermissions
import androidx.core.content.ContextCompat
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URI
import java.util.concurrent.Executor

/**
 * High-level manager orchestrating Ren-Tor Engine preferences, zero-leak WebView proxy overrides,
 * fail-closed disconnect protection, and system lifecycle integration.
 */
object RenTorManager {
    private const val TAG = "RenTorManager"
    private const val PREFS_NAME = "ren_tor_prefs"

    private const val KEY_TOR_ENABLED = "tor_enabled"
    private const val KEY_PROXY_HOST = "tor_proxy_host"
    private const val KEY_PROXY_PORT = "tor_proxy_port"
    private const val KEY_CONTROL_PORT = "tor_control_port"
    private const val KEY_DNS_PORT = "tor_dns_port"
    private const val KEY_BLOCK_GEOLOCATION = "tor_block_geolocation"
    private const val KEY_USE_BRIDGES = "tor_use_bridges"
    private const val KEY_BRIDGE_TYPE = "tor_bridge_type"
    private const val KEY_CUSTOM_BRIDGES = "tor_custom_bridges"
    private const val KEY_EXIT_COUNTRY = "tor_exit_country"
    private const val KEY_STRICT_NODES = "tor_strict_nodes"

    private const val DEFAULT_HOST = "127.0.0.1"
    private const val DEFAULT_PORT = 9050
    private const val DEFAULT_CONTROL_PORT = 9051
    private const val DEFAULT_DNS_PORT = 9053

    private val _isProxyApplied = MutableStateFlow(false)
    val isProxyApplied: StateFlow<Boolean> = _isProxyApplied.asStateFlow()

    /**
     * When true, Tor is enabled (or recently dropped unexpectedly) while the daemon is not ready.
     * The proxy override stays locked so WebView traffic never silently falls back to the real IP.
     */
    private val _isFailClosed = MutableStateFlow(false)
    val isFailClosed: StateFlow<Boolean> = _isFailClosed.asStateFlow()

    /**
     * Optional hook invoked before Tor is enabled (e.g. to disable conflicting proxy managers).
     */
    var onBeforeTorEnable: ((Context) -> Unit)? = null

    /**
     * Optional callback invoked whenever the fail-closed state changes (e.g. unexpected Tor drop).
     */
    @Volatile
    var onFailClosedChanged: ((Boolean) -> Unit)? = null

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun isValidProxyHost(host: String): Boolean {
        val clean = host.trim()
        if (clean.isEmpty() || clean.length > 253) return false
        return clean.none { ch ->
            ch.isWhitespace() || ch == '/' || ch == '@' || ch == '?' || ch == '#' || ch == '\r' || ch == '\n' || ch == '\u0000'
        }
    }

    fun isValidPort(port: Int): Boolean = RenTorConfig.isValidPort(port)

    fun isOnionUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val host = try {
            URI(url.trim()).host
        } catch (_: Exception) {
            null
        } ?: run {
            val withoutScheme = url.trim().substringAfter("://", url.trim())
            val authority = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
            authority.substringAfterLast('@').substringBefore(':')
        }
        val cleanHost = host.lowercase().trimEnd('.')
        return cleanHost == "onion" || cleanHost.endsWith(".onion")
    }

    fun isTorEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_TOR_ENABLED, false)
    }

    fun setTorEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_TOR_ENABLED, enabled).apply()
    }

    fun isTrafficLockedToTor(context: Context): Boolean {
        return isTorEnabled(context) || _isFailClosed.value
    }

    fun isWaitingForTor(context: Context): Boolean {
        return isTorEnabled(context) && (!RenTorEngine.isConnected || !_isProxyApplied.value || _isFailClosed.value)
    }

    fun getProxyHost(context: Context): String {
        val saved = getPrefs(context).getString(KEY_PROXY_HOST, DEFAULT_HOST) ?: DEFAULT_HOST
        return if (isValidProxyHost(saved)) saved else DEFAULT_HOST
    }

    fun setProxyHost(context: Context, host: String): Boolean {
        val clean = host.trim()
        if (!isValidProxyHost(clean)) return false
        getPrefs(context).edit().putString(KEY_PROXY_HOST, clean).apply()
        return true
    }

    fun getProxyPort(context: Context): Int {
        val port = getPrefs(context).getInt(KEY_PROXY_PORT, DEFAULT_PORT)
        return if (isValidPort(port)) port else DEFAULT_PORT
    }

    fun setProxyPort(context: Context, port: Int): Boolean {
        if (!isValidPort(port)) return false
        getPrefs(context).edit().putInt(KEY_PROXY_PORT, port).apply()
        return true
    }

    fun getControlPort(context: Context): Int {
        val port = getPrefs(context).getInt(KEY_CONTROL_PORT, DEFAULT_CONTROL_PORT)
        return if (isValidPort(port)) port else DEFAULT_CONTROL_PORT
    }

    fun setControlPort(context: Context, port: Int): Boolean {
        if (!isValidPort(port)) return false
        getPrefs(context).edit().putInt(KEY_CONTROL_PORT, port).apply()
        return true
    }

    fun getDnsPort(context: Context): Int {
        val port = getPrefs(context).getInt(KEY_DNS_PORT, DEFAULT_DNS_PORT)
        return if (isValidPort(port)) port else DEFAULT_DNS_PORT
    }

    fun setDnsPort(context: Context, port: Int): Boolean {
        if (!isValidPort(port)) return false
        getPrefs(context).edit().putInt(KEY_DNS_PORT, port).apply()
        return true
    }

    fun isBlockGeolocation(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_BLOCK_GEOLOCATION, true)
    }

    fun setBlockGeolocation(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_BLOCK_GEOLOCATION, enabled).apply()
        if (enabled && isTorEnabled(context)) {
            runCatching { GeolocationPermissions.getInstance().clearAll() }
        }
    }

    fun isUseBridgesEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_USE_BRIDGES, false)
    }

    fun setUseBridgesEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_USE_BRIDGES, enabled).apply()
    }

    fun getBridgeType(context: Context): BridgeType {
        val code = getPrefs(context).getString(KEY_BRIDGE_TYPE, BridgeType.NONE.code) ?: BridgeType.NONE.code
        return BridgeType.fromCode(code)
    }

    fun setBridgeType(context: Context, type: BridgeType) {
        getPrefs(context).edit().putString(KEY_BRIDGE_TYPE, type.code).apply()
    }

    fun getCustomBridges(context: Context): String {
        return getPrefs(context).getString(KEY_CUSTOM_BRIDGES, "") ?: ""
    }

    fun setCustomBridges(context: Context, bridges: String) {
        val cleaned = bridges.replace("\r\n", "\n").replace('\r', '\n').trim()
        getPrefs(context).edit().putString(KEY_CUSTOM_BRIDGES, cleaned).apply()
    }

    fun getExitCountry(context: Context): String? {
        val code = getPrefs(context).getString(KEY_EXIT_COUNTRY, null)
        return RenTorConfig.normalizeExitCountry(code)
    }

    fun setExitCountry(context: Context, countryCode: String?) {
        val normalized = if (countryCode.isNullOrBlank()) null else RenTorConfig.normalizeExitCountry(countryCode)
        if (!countryCode.isNullOrBlank() && normalized == null) {
            Log.w(TAG, "Ignored invalid exit country code.")
            return
        }
        getPrefs(context).edit().putString(KEY_EXIT_COUNTRY, normalized).apply()
        if (isTorEnabled(context) && RenTorEngine.isConnected) {
            RenTorEngine.setExitCountry(normalized, isStrictNodes(context))
        }
    }

    fun isStrictNodes(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_STRICT_NODES, false)
    }

    fun setStrictNodes(context: Context, strict: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_STRICT_NODES, strict).apply()
    }

    /**
     * Builds the complete settings snapshot for initializing RenTorEngine.
     */
    fun getSettings(context: Context): RenTorSettings {
        val custom = getCustomBridges(context)
            .split("\n", ",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        return RenTorSettings(
            socksPort = getProxyPort(context),
            controlPort = getControlPort(context),
            dnsPort = getDnsPort(context),
            bridgeType = if (isUseBridgesEnabled(context)) getBridgeType(context) else BridgeType.NONE,
            customBridges = custom,
            preferredExitCountry = getExitCountry(context),
            strictNodes = isStrictNodes(context),
            blockGeolocation = isBlockGeolocation(context)
        )
    }

    private fun setFailClosed(failClosed: Boolean) {
        if (_isFailClosed.value != failClosed) {
            _isFailClosed.value = failClosed
            onFailClosedChanged?.invoke(failClosed)
        }
    }

    private fun registerUnexpectedDisconnectHandler(context: Context) {
        val appCtx = context.applicationContext
        RenTorEngine.onUnexpectedDisconnect = {
            // Fail-closed: keep proxy override locked pointing to the local SOCKS port
            // so open WebViews never fall back to the real IP silently.
            Log.w(TAG, "Tor disconnected unexpectedly; entering fail-closed mode.")
            _isProxyApplied.value = false
            setFailClosed(true)
            applyProxyOverride(appCtx)
        }
    }

    /**
     * Applies Strict Zero-Leak Proxy configuration to Android System WebView.
     * All direct traffic is denied to prevent real IP leaks.
     */
    fun applyProxyOverride(context: Context, onComplete: ((Boolean) -> Unit)? = null) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            Log.w(TAG, "Proxy override is not supported on this Android WebView engine.")
            _isProxyApplied.value = false
            onComplete?.invoke(false)
            return
        }

        val host = getProxyHost(context)
        val port = getProxyPort(context)
        if (!isValidProxyHost(host) || !isValidPort(port)) {
            Log.e(TAG, "Invalid Tor proxy endpoint.")
            _isProxyApplied.value = false
            onComplete?.invoke(false)
            return
        }

        try {
            // Strict SOCKS5h routing - NO DIRECT fallback allowed
            val proxyConfig = ProxyConfig.Builder()
                .addProxyRule("socks5://$host:$port")
                .addProxyRule("socks://$host:$port")
                .build()

            ProxyController.getInstance().setProxyOverride(
                proxyConfig,
                ContextCompat.getMainExecutor(context),
                {
                    _isProxyApplied.value = true
                    if (isBlockGeolocation(context)) {
                        runCatching { GeolocationPermissions.getInstance().clearAll() }
                    }
                    Log.d(TAG, "Ren-Tor Zero-Leak Proxy strictly applied to WebView: socks5://$host:$port")
                    onComplete?.invoke(true)
                }
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error applying Ren-Tor Proxy override", e)
            _isProxyApplied.value = false
            onComplete?.invoke(false)
        }
    }

    /**
     * Clears proxy configuration from WebView.
     */
    fun clearProxyOverride(context: Context? = null, onComplete: ((Boolean) -> Unit)? = null) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            _isProxyApplied.value = false
            onComplete?.invoke(true)
            return
        }

        try {
            val executor: Executor = if (context != null) {
                ContextCompat.getMainExecutor(context)
            } else {
                Executor { runnable -> runnable.run() }
            }

            ProxyController.getInstance().clearProxyOverride(
                executor,
                {
                    _isProxyApplied.value = false
                    Log.d(TAG, "Ren-Tor Proxy cleared from WebView.")
                    onComplete?.invoke(true)
                }
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error clearing Ren-Tor Proxy override", e)
            onComplete?.invoke(false)
        }
    }

    /**
     * Toggles Ren-Tor on or off with strict cleanup on failure (never leaves orphan daemon running).
     */
    fun toggleTor(
        context: Context,
        onProgress: ((Int, String) -> Unit)? = null,
        onComplete: ((Boolean, Boolean) -> Unit)? = null
    ) {
        val newEnabled = !isTorEnabled(context)
        if (newEnabled) {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                setTorEnabled(context, false)
                setFailClosed(false)
                onComplete?.invoke(false, false)
                return
            }

            setTorEnabled(context, true)
            onBeforeTorEnable?.invoke(context)

            val warpPrefs = context.getSharedPreferences("ren_warp_prefs", Context.MODE_PRIVATE)
            if (warpPrefs.getBoolean("warp_enabled", false)) {
                warpPrefs.edit().putBoolean("warp_enabled", false).apply()
            }

            registerUnexpectedDisconnectHandler(context)
            // Lock proxy override immediately while bootstrapping so no clearnet packets escape.
            setFailClosed(true)
            applyProxyOverride(context)

            val settings = getSettings(context)
            RenTorEngine.start(
                context = context,
                settings = settings,
                onProgress = { progress, msg ->
                    onProgress?.invoke(progress, msg)
                },
                onComplete = { success, _ ->
                    if (success) {
                        applyProxyOverride(context) { proxySuccess ->
                            if (proxySuccess) {
                                setTorEnabled(context, true)
                                setFailClosed(false)
                                onComplete?.invoke(true, true)
                            } else {
                                RenTorEngine.stop(context)
                                setTorEnabled(context, false)
                                setFailClosed(false)
                                clearProxyOverride(context) {
                                    onComplete?.invoke(false, false)
                                }
                            }
                        }
                    } else {
                        RenTorEngine.stop(context)
                        setTorEnabled(context, false)
                        setFailClosed(false)
                        clearProxyOverride(context) {
                            onComplete?.invoke(false, false)
                        }
                    }
                }
            )
        } else {
            forceDisableAndClearProxy(context) { success ->
                onComplete?.invoke(false, success)
            }
        }
    }

    /**
     * Explicitly disables Tor, stops the daemon, exits fail-closed mode, and clears the WebView proxy.
     */
    fun forceDisableAndClearProxy(context: Context, onComplete: ((Boolean) -> Unit)? = null) {
        setTorEnabled(context, false)
        RenTorEngine.onUnexpectedDisconnect = null
        RenTorEngine.stop(context)
        setFailClosed(false)
        clearProxyOverride(context) { success ->
            onComplete?.invoke(success)
        }
    }

    /**
     * Attempts to restart the Tor daemon while keeping fail-closed protection active until connected.
     */
    fun reconnectTor(
        context: Context,
        onProgress: ((Int, String) -> Unit)? = null,
        onComplete: ((Boolean) -> Unit)? = null
    ) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            forceDisableAndClearProxy(context) { onComplete?.invoke(false) }
            return
        }
        setTorEnabled(context, true)
        setFailClosed(true)
        registerUnexpectedDisconnectHandler(context)
        applyProxyOverride(context)
        val settings = getSettings(context)
        RenTorEngine.stop(context) {
            RenTorEngine.start(
                context = context,
                settings = settings,
                onProgress = { progress, msg -> onProgress?.invoke(progress, msg) },
                onComplete = { success, _ ->
                    if (success) {
                        applyProxyOverride(context) { proxyOk ->
                            if (proxyOk) {
                                setFailClosed(false)
                            }
                            onComplete?.invoke(proxyOk)
                        }
                    } else {
                        setFailClosed(true)
                        onComplete?.invoke(false)
                    }
                }
            )
        }
    }

    /**
     * Renews the current Ren-Tor circuit and identity (NEWNYM).
     */
    fun renewIdentity(onResult: (Boolean, String) -> Unit) {
        RenTorEngine.renewIdentity(onResult)
    }

    /**
     * Initializes Ren-Tor at application startup if enabled by user.
     * Enforces fail-closed proxy override immediately before tabs can load.
     */
    fun initAtStartup(context: Context) {
        if (isTorEnabled(context)) {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                forceDisableAndClearProxy(context)
                return
            }
            registerUnexpectedDisconnectHandler(context)
            setFailClosed(true)
            applyProxyOverride(context)

            val settings = getSettings(context)
            RenTorEngine.start(context, settings) { success, _ ->
                if (success) {
                    applyProxyOverride(context) { proxyOk ->
                        if (proxyOk) {
                            setFailClosed(false)
                        }
                    }
                } else {
                    // Stay fail-closed so restored tabs never leak over the real IP on startup failure.
                    setFailClosed(true)
                }
            }
        }
    }
}
