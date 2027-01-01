package com.tkno.ren

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.webkit.ProfileStore
import androidx.webkit.ScriptHandler
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import android.widget.EditText
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.WindowManager
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import com.tkno.ren.model.WebTab
import com.tkno.ren.ui.BookmarksScreen
import com.tkno.ren.ui.ClearDataDialog
import com.tkno.ren.ui.DownloadConfirmDialog
import com.tkno.ren.ui.DownloadsScreen
import com.tkno.ren.ui.FindInPageBar
import com.tkno.ren.ui.FloatingBottomBar
import com.tkno.ren.ui.HistoryScreen
import com.tkno.ren.ui.HomeScreenView
import com.tkno.ren.ui.LinkContextMenuBottomSheet
import com.tkno.ren.ui.MaterialLoadingIndicatorOverlay
import com.tkno.ren.ui.MenuBottomSheet
import com.tkno.ren.ui.PagePreviewBottomSheet
import com.tkno.ren.ui.ProfileView
import com.tkno.ren.ui.PullRefreshLayout
import com.tkno.ren.ui.QrCodeBottomSheet
import com.tkno.ren.ui.TabsBottomSheet
import com.tkno.ren.ui.TabsGridView
import com.tkno.ren.ui.TextSelectionActionModeCallback
import android.content.ClipData
import android.content.ClipboardManager
import com.tkno.ren.ui.menu.MenuHost
import com.tkno.ren.ui.settings.SettingsHost
import com.tkno.ren.ui.theme.RenTheme
import com.tkno.ren.ui.theme.ThemeManager
import com.tkno.ren.util.AdBlockManager
import com.tkno.ren.util.AntiFingerprintManager
import com.tkno.ren.util.BookmarkManager
import com.tkno.ren.util.DownloadsManager
import com.tkno.ren.util.FaviconManager
import com.tkno.ren.util.HistoryManager
import com.tkno.ren.util.MediaVolumeManager
import com.tkno.ren.util.PageSaver
import com.tkno.ren.util.ReaderModeManager
import com.tkno.ren.util.SandboxManager
import com.tkno.ren.util.ScriptManager
import com.tkno.ren.util.SearchEngineManager
import com.tkno.ren.BuildConfig
import com.tkno.ren.rentor.RenTorEngine
import com.tkno.ren.rentor.RenTorManager
import com.tkno.ren.rentor.RenTorStatus
import com.tkno.ren.util.SiteConfigManager
import com.tkno.ren.util.ToastUtil
import com.tkno.ren.util.TorManager
import com.tkno.ren.util.TranslationManager
import com.tkno.ren.util.UserAgentManager
import com.tkno.ren.util.WebRtcManager
import com.tkno.ren.util.WebViewPrintHelper
import com.tkno.ren.util.TabSessionManager
import com.tkno.ren.util.SavedTab
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.JsResult
import android.webkit.JsPromptResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.lifecycleScope
import com.tkno.ren.util.IncognitoNotificationManager
import android.content.SharedPreferences
import android.net.Uri
import android.os.Environment
import java.io.File
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import com.tkno.ren.util.LanguageManager
import com.tkno.ren.util.PreferenceUtil
import com.tkno.ren.util.UpdateNotificationHelper
import java.util.Locale
import java.util.UUID

class MainActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: Context) {
        val prefs = newBase.getSharedPreferences("links_prefs", Context.MODE_PRIVATE)
        val lang = prefs.getString("app_language", "system") ?: "system"
        val wrapped = LanguageManager.wrapContext(newBase, lang)
        super.attachBaseContext(wrapped)
    }

    private val tabs = mutableListOf<WebTab>()
    private val tabsListState = mutableStateListOf<WebTab>()
    private var activeTabId: String = ""
    private val activeTabIdState = mutableStateOf("")

    private lateinit var rootContainer: FrameLayout
    private lateinit var browserLayout: FrameLayout
    private lateinit var fullscreenContainer: FrameLayout
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var originalOrientation: Int = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private lateinit var webContainer: PullRefreshLayout
    private lateinit var pullRefreshIndicatorContainer: View
    private lateinit var homeScreenOverlay: FrameLayout
    private lateinit var homeScreenContainer: ComposeView
    private lateinit var historyContainer: ComposeView
    private lateinit var tabsGridContainer: ComposeView
    private lateinit var profileContainer: ComposeView
    private lateinit var contentOverlayContainer: FrameLayout
    private var lastWindowInsets: WindowInsetsCompat? = null
    private lateinit var findInPageContainer: ComposeView
    private lateinit var taskBarView: View
    private val pullRefreshProgressState = mutableFloatStateOf(0f)
    private val pullRefreshOffsetPxState = mutableFloatStateOf(0f)
    private val isPullRefreshingState = mutableStateOf(false)
    private var isHistoryVisible = false
    private val isTabsGridVisibleState = mutableStateOf(false)
    private var isTabsGridVisible: Boolean
        get() = isTabsGridVisibleState.value
        set(value) { isTabsGridVisibleState.value = value }
    private val tabsGridOpenTokenState = mutableLongStateOf(0L)
    private val tabPulseTokenState = mutableLongStateOf(0L)
    private val tabTranslateLanguages = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var isProfileVisible = false
    private val currentBottomNavTab = mutableIntStateOf(0)
    private val isCurrentTabIncognito = mutableStateOf(false)
    private val isSandboxActiveState = mutableStateOf(false)
    private val isBrowsingState = mutableStateOf(false)
    private val currentUrlState = mutableStateOf("")
    private val isFloatingBubbleState = mutableStateOf(false)
    private val isPageLoadingState = mutableStateOf(false)
    private val loadingProgressState = mutableFloatStateOf(0f)
    private val isFindInPageVisibleState = mutableStateOf(false)
    private val findInPageQueryState = mutableStateOf("")
    private val findInPageMatchIndexState = mutableIntStateOf(0)
    private val findInPageMatchCountState = mutableIntStateOf(0)
    private val isTaskbarVisibleState = mutableStateOf(true)
    private val canGoBackState = mutableStateOf(false)
    private val canGoForwardState = mutableStateOf(false)
    private val clearSearchFocusTokenState = mutableLongStateOf(0L)
    private var bubbleCenterX: Float = 0f
    private var bubbleCenterY: Float = 0f
    private var bubbleRadiusPx: Float = 0f
    private var isBubbleTouchActive: Boolean = false
    private val searchBarBoundsInWindow = android.graphics.RectF()
    private val topNavButtonsBoundsInWindow = android.graphics.RectF()
    private var isSearchBarTouchActive: Boolean = false
    private var statusBarHeightPx: Int = 0
    private var lastHomePressTime: Long = 0L

    private fun updateNavigationHistoryState() {
        val activeWv = getActiveTab()?.webView
        canGoBackState.value = activeWv?.canGoBack() == true
        canGoForwardState.value = activeWv?.canGoForward() == true
    }

    private var isSettingsOpen = false
    private var isMenuOpen = false
    private var isDownloadsOpen = false
    private var isBookmarksOpen = false
    private var isLandscapeForced = false
    private var currentMenuSheet: MenuBottomSheet? = null
    private var currentQrCodeSheet: QrCodeBottomSheet? = null
    private var themePrefsListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private val failedTabIds = mutableSetOf<String>()
    private val tabsWithAudio = mutableSetOf<String>()
    private val tabVolumes = mutableMapOf<String, Float>()
    private val tabCurrentUrls = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val documentStartHandlers = mutableMapOf<String, MutableList<ScriptHandler>>()
    private val activeTabHasMediaAudioState = mutableStateOf(false)
    private val activeTabVolumeState = mutableFloatStateOf(1.0f)
    private var connectivityManager: ConnectivityManager? = null

    private var pendingWebPermissionRequest: android.webkit.PermissionRequest? = null
    private var pendingWebPermissionResources: Array<String> = emptyArray()
    private var pendingGeoOrigin: String? = null
    private var pendingGeoCallback: android.webkit.GeolocationPermissions.Callback? = null
    private var pendingSavePageAction: (() -> Unit)? = null
    private val pendingTorTabUrls = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var torFailClosedDialog: androidx.appcompat.app.AlertDialog? = null

    private fun setActiveTabVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        val tab = getActiveTab() ?: return
        tabVolumes[tab.id] = clamped
        activeTabVolumeState.floatValue = clamped
        MediaVolumeManager.applyVolume(tab.webView, clamped)
    }
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var lastReportedNetworkAvailable: Boolean? = null

    private fun isNetworkAvailable(): Boolean {
        val cm = connectivityManager ?: (getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)
            ?: return true
        val activeNetwork = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun applyNetworkAvailableIfChanged(available: Boolean) {
        if (lastReportedNetworkAvailable == available) return
        lastReportedNetworkAvailable = available
        for (tab in tabs) {
            tab.webView.setNetworkAvailable(available)
        }
    }

    private fun updateTabRendererPriorities(forceWaiveInactive: Boolean = false) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        for (tab in tabs) {
            val isImportant = tab.id == activeTabId || (!forceWaiveInactive && tabsWithAudio.contains(tab.id))
            val policy = if (isImportant) {
                WebView.RENDERER_PRIORITY_IMPORTANT
            } else {
                WebView.RENDERER_PRIORITY_WAIVED
            }
            runCatching {
                tab.webView.setRendererPriorityPolicy(policy, true)
            }
        }
    }

    private fun registerNetworkMonitor() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        connectivityManager = cm
        lastReportedNetworkAvailable = isNetworkAvailable()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                runOnUiThread {
                    if (!isDestroyed) {
                        applyNetworkAvailableIfChanged(true)
                    }
                }
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val hasInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                runOnUiThread {
                    if (!isDestroyed) {
                        applyNetworkAvailableIfChanged(hasInternet)
                    }
                }
            }

            override fun onLost(network: Network) {
                runOnUiThread {
                    if (!isDestroyed) {
                        applyNetworkAvailableIfChanged(isNetworkAvailable())
                    }
                }
            }
        }
        networkCallback = callback
        try {
            cm.registerDefaultNetworkCallback(callback)
        } catch (_: Exception) {
            networkCallback = null
        }
    }

    private fun reloadTab(tab: WebTab? = getActiveTab()) {
        if (tab == null) return
        val netAvailable = isNetworkAvailable()
        if (lastReportedNetworkAvailable != netAvailable) {
            applyNetworkAvailableIfChanged(netAvailable)
        }
        val wvUrl = tab.webView.url
        val isErrorPage = failedTabIds.contains(tab.id) ||
            wvUrl.isNullOrBlank() ||
            wvUrl.startsWith("data:") ||
            wvUrl.startsWith("chrome-error:")
        if (tab.id == activeTabId) {
            isPageLoadingState.value = true
            loadingProgressState.floatValue = 0.15f
        }
        if (isErrorPage && tab.url.isNotBlank() && tab.url != "about:blank") {
            failedTabIds.remove(tab.id)
            loadUrlWithPrivacyHeaders(tab.webView, upgradeUrlIfHttpsOnly(tab.url))
        } else {
            tab.webView.reload()
        }
    }

    private fun isTorBlockingOnion(url: String): Boolean {
        val torLocked = BuildConfig.HAS_TOR && RenTorManager.isTrafficLockedToTor(this)
        return RenTorManager.isOnionUrl(url) && !torLocked
    }

    private fun upgradeUrlIfHttpsOnly(url: String): String {
        val torLocked = BuildConfig.HAS_TOR && RenTorManager.isTrafficLockedToTor(this)
        val isOnion = RenTorManager.isOnionUrl(url)
        return if (SiteConfigManager.isHttpsOnlyMode(this) &&
            url.startsWith("http://", ignoreCase = true) &&
            !(torLocked && isOnion)
        ) {
            "https://" + url.substring(7)
        } else {
            url
        }
    }

    private fun loadUrlWithPrivacyHeaders(webView: WebView, rawUrl: String) {
        if (isTorBlockingOnion(rawUrl)) {
            ToastUtil.show(this, "Enable Ren-Tor to open .onion sites", Toast.LENGTH_SHORT)
            return
        }
        val isHttp = rawUrl.startsWith("http://", ignoreCase = true) || rawUrl.startsWith("https://", ignoreCase = true)
        if (BuildConfig.HAS_TOR && isHttp && RenTorManager.isWaitingForTor(this)) {
            val matchingTab = tabs.find { it.webView === webView }
            if (matchingTab != null) {
                pendingTorTabUrls[matchingTab.id] = rawUrl
            }
            ToastUtil.show(this, getString(R.string.tor_connecting), Toast.LENGTH_SHORT)
            if (RenTorEngine.state.value.status == RenTorStatus.ERROR) {
                showTorFailClosedDialog()
            }
            return
        }
        val url = upgradeUrlIfHttpsOnly(rawUrl)
        if (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) {
            val headers = SiteConfigManager.getPrivacyHeaders(this)
            if (headers.isNotEmpty()) {
                webView.loadUrl(url, headers)
                return
            }
        }
        webView.loadUrl(url)
    }

    /**
     * Defers WebView.loadUrl out of shouldOverrideUrlLoading to avoid re-entrant Chromium SIGTRAP crashes.
     */
    private fun postLoadUrlWithPrivacyHeaders(webView: WebView, rawUrl: String) {
        webView.post {
            if (!isFinishing && !isDestroyed && tabs.any { it.webView === webView }) {
                loadUrlWithPrivacyHeaders(webView, rawUrl)
            }
        }
    }

    private fun showTorFailClosedDialog() {
        if (!BuildConfig.HAS_TOR || isFinishing || isDestroyed) return
        if (torFailClosedDialog?.isShowing == true) return
        val reason = RenTorEngine.state.value.lastError ?: "Ren-Tor connection is unavailable."
        torFailClosedDialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Ren-Tor disconnected")
            .setMessage("Traffic is paused to prevent exposing your real IP.\n\n$reason")
            .setCancelable(false)
            .setPositiveButton("Reconnect Tor") { dialog, _ ->
                dialog.dismiss()
                torFailClosedDialog = null
                ToastUtil.show(this, getString(R.string.tor_connecting), Toast.LENGTH_SHORT)
                RenTorManager.reconnectTor(this) { ok ->
                    if (ok) {
                        updateAllTabsPrivacySettings()
                        replayPendingTorLoads()
                        ToastUtil.show(this, getString(R.string.tor_network_enabled), Toast.LENGTH_SHORT)
                    } else {
                        showTorFailClosedDialog()
                    }
                }
            }
            .setNegativeButton("Disable Tor & browse directly") { dialog, _ ->
                dialog.dismiss()
                torFailClosedDialog = null
                pendingTorTabUrls.clear()
                RenTorManager.forceDisableAndClearProxy(this) {
                    updateAllTabsPrivacySettings()
                    ToastUtil.show(this, getString(R.string.tor_network_disabled), Toast.LENGTH_SHORT)
                }
            }
            .show()
    }

    private fun replayPendingTorLoads() {
        val pending = pendingTorTabUrls.toMap()
        pendingTorTabUrls.clear()
        for ((tabId, url) in pending) {
            val tab = tabs.find { it.id == tabId } ?: continue
            loadUrlWithPrivacyHeaders(tab.webView, url)
        }
    }

    private fun handleTorFailClosedChange(failClosed: Boolean) {
        if (!BuildConfig.HAS_TOR) return
        updateAllTabsPrivacySettings()
        if (failClosed) {
            for (tab in tabs) {
                tab.webView.stopLoading()
            }
            if (RenTorEngine.state.value.status == RenTorStatus.ERROR) {
                showTorFailClosedDialog()
            }
        } else {
            torFailClosedDialog?.dismiss()
            torFailClosedDialog = null
            replayPendingTorLoads()
        }
    }

    private fun isPrivateAppFilePath(rawPath: String): Boolean {
        return try {
            val targetCanon = File(rawPath).canonicalPath
            val privateRoots = buildList {
                applicationInfo?.dataDir?.let { add(File(it).canonicalPath) }
                add(filesDir.canonicalPath)
                add(cacheDir.canonicalPath)
                noBackupFilesDir?.let { add(it.canonicalPath) }
                codeCacheDir?.let { add(it.canonicalPath) }
                add("/data/data")
                add("/data/user")
            }
            privateRoots.any { root -> targetCanon == root || targetCanon.startsWith(root + File.separator) }
        } catch (_: Exception) {
            true
        }
    }

    private fun isSafeIncomingUrl(rawUrl: String, intent: Intent?): Boolean {
        val trimmed = rawUrl.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower.startsWith("http://") || lower.startsWith("https://")) return true
        if (lower.startsWith("javascript:") || lower.startsWith("data:") || lower.startsWith("blob:") || lower.startsWith("vbscript:")) {
            return false
        }
        if (lower.startsWith("file://")) {
            val path = Uri.parse(trimmed).path ?: return false
            return !isPrivateAppFilePath(path)
        }
        if (lower.startsWith("content://")) {
            val mime = intent?.type ?: runCatching { contentResolver.getType(Uri.parse(trimmed)) }.getOrNull() ?: ""
            val lowerMime = mime.lowercase(Locale.ROOT)
            return lowerMime == "text/html" ||
                lowerMime == "application/xhtml+xml" ||
                lowerMime == "multipart/related" ||
                lowerMime == "message/rfc822"
        }
        return false
    }

    private fun buildDocumentStartBundle(
        tabId: String,
        isDesktopSite: Boolean,
        isSandbox: Boolean
    ): String {
        val targetVol = tabVolumes[tabId] ?: 1.0f
        return buildString {
            append(MediaVolumeManager.getMonitorAndVolumeScript(targetVol))
            append('\n')
            if (isDesktopSite) {
                append(UserAgentManager.getDesktopModePreHookScript(this@MainActivity, isDesktopSite = true))
                append('\n')
            }
            append(SiteConfigManager.getPrivacyPolyfillScript(this@MainActivity))
            append('\n')
            if (AntiFingerprintManager.isAntiFingerprintEnabled(this@MainActivity)) {
                val antiFpScript = AntiFingerprintManager.getAntiFingerprintScript(this@MainActivity, isDesktopSite = isDesktopSite)
                if (antiFpScript.isNotBlank()) {
                    append(antiFpScript)
                    append('\n')
                }
            }
            if (AdBlockManager.isAdBlockEnabled(this@MainActivity)) {
                append(AdBlockManager.getCosmeticHidingScript(this@MainActivity))
                append('\n')
                if (AdBlockManager.isAntiAdblockEnabled(this@MainActivity)) {
                    append(AdBlockManager.getAntiAdblockScript())
                    append('\n')
                }
            }
            val forceBlockWebRtc = isSandbox && SandboxManager.isBlockWebRtc(this@MainActivity)
            if (forceBlockWebRtc || WebRtcManager.isWebRtcBlockEnabled(this@MainActivity)) {
                val webRtcScript = WebRtcManager.getWebRtcBlockScript(this@MainActivity, forceBlockAll = forceBlockWebRtc)
                if (webRtcScript.isNotBlank()) {
                    append(webRtcScript)
                    append('\n')
                }
            }
        }
    }

    private fun refreshDocumentStartScripts(
        webView: WebView,
        tabId: String,
        isDesktopSite: Boolean,
        isSandbox: Boolean = SandboxManager.isSandboxEnabled(this)
    ) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        documentStartHandlers.remove(tabId)?.forEach { handler ->
            runCatching { handler.remove() }
        }
        val script = buildDocumentStartBundle(tabId, isDesktopSite, isSandbox)
        if (script.isNotBlank()) {
            runCatching {
                val handler = WebViewCompat.addDocumentStartJavaScript(webView, script, setOf("*"))
                documentStartHandlers[tabId] = mutableListOf(handler)
            }
        }
    }

    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null
    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (fileUploadCallback == null) return@registerForActivityResult
        var results: Array<Uri>? = null
        if (result.resultCode == RESULT_OK) {
            val data = result.data
            if (data != null) {
                val dataString = data.dataString
                val clipData = data.clipData
                if (clipData != null && clipData.itemCount > 0) {
                    val uriList = ArrayList<Uri>()
                    for (i in 0 until clipData.itemCount) {
                        clipData.getItemAt(i)?.uri?.let { uriList.add(it) }
                    }
                    results = uriList.toTypedArray()
                } else if (!dataString.isNullOrBlank()) {
                    results = arrayOf(Uri.parse(dataString))
                }
            }
        }
        fileUploadCallback?.onReceiveValue(results)
        fileUploadCallback = null
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            updateIncognitoNotification()
        }
    }

    private val webRuntimePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        // Handle pending WebRTC / media permission request
        val req = pendingWebPermissionRequest
        val reqResources = pendingWebPermissionResources
        pendingWebPermissionRequest = null
        pendingWebPermissionResources = emptyArray()
        if (req != null) {
            val grantedResources = reqResources.filter { res ->
                when (res) {
                    android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE ->
                        results[Manifest.permission.CAMERA] == true ||
                            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                    android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE ->
                        results[Manifest.permission.RECORD_AUDIO] == true ||
                            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    android.webkit.PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID ->
                        SiteConfigManager.isProtectedContentEnabled(this)
                    else -> false
                }
            }.toTypedArray()
            if (grantedResources.isNotEmpty()) {
                runCatching { req.grant(grantedResources) }
            } else {
                runCatching { req.deny() }
            }
        }

        // Handle pending geolocation request
        val geoCb = pendingGeoCallback
        val geoOrigin = pendingGeoOrigin
        pendingGeoCallback = null
        pendingGeoOrigin = null
        if (geoCb != null && geoOrigin != null) {
            val hasLoc = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                results[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            geoCb.invoke(geoOrigin, hasLoc, false)
        }
    }

    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        val action = pendingSavePageAction
        pendingSavePageAction = null
        if (isGranted) {
            action?.invoke()
        } else {
            ToastUtil.show(this, "Storage permission is required to save pages", Toast.LENGTH_SHORT)
        }
    }

    private fun handleDownloadWithPermissionCheck(
        url: String,
        customFileName: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        referer: String?,
        isIncognito: Boolean
    ) {
        val perm = SiteConfigManager.getAutomaticDownloadsPermission(this)
        val openHtmlFallback: (String) -> Unit = { fallbackUrl ->
            if (!isFinishing && !isDestroyed) {
                navigateToUrl(fallbackUrl)
            }
        }
        when (perm) {
            "block" -> {
                ToastUtil.show(this, "Download blocked by site settings", Toast.LENGTH_SHORT)
            }
            "ask" -> {
                if (isFinishing || isDestroyed) return
                val displayName = customFileName.ifBlank {
                    DownloadsManager.inferPreviewFileName(url, contentDisposition, mimeType)
                }
                DownloadConfirmDialog(
                    context = this,
                    fileName = displayName,
                    sourceUrl = url,
                    onConfirm = {
                        val item = DownloadsManager.addDownload(
                            context = this@MainActivity,
                            url = url,
                            customFileName = customFileName.ifBlank { null },
                            userAgent = userAgent,
                            contentDisposition = contentDisposition,
                            mimeType = mimeType,
                            referer = referer,
                            isIncognito = isIncognito,
                            onHtmlPageReturned = openHtmlFallback
                        )
                        if (item != null) {
                            ToastUtil.show(this@MainActivity, "Download started: ${item.fileName}", Toast.LENGTH_SHORT)
                        }
                    }
                ).show()
            }
            else -> {
                val item = DownloadsManager.addDownload(
                    context = this@MainActivity,
                    url = url,
                    customFileName = customFileName.ifBlank { null },
                    userAgent = userAgent,
                    contentDisposition = contentDisposition,
                    mimeType = mimeType,
                    referer = referer,
                    isIncognito = isIncognito,
                    onHtmlPageReturned = openHtmlFallback
                )
                if (item != null) {
                    ToastUtil.show(this@MainActivity, "Download started: ${item.fileName}", Toast.LENGTH_SHORT)
                }
            }
        }
    }

    private fun checkNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun updateIncognitoNotification() {
        val incognitoCount = tabs.count { it.isIncognito }
        if (incognitoCount > 0) {
            IncognitoNotificationManager.showNotification(this, incognitoCount)
        } else {
            IncognitoNotificationManager.cancelNotification(this)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == IncognitoNotificationManager.ACTION_CLOSE_INCOGNITO) {
            closeAllIncognitoTabs()
        } else {
            handleIncomingIntent(intent)
        }
    }

    private fun handleIncomingIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        val navTarget = intent.getStringExtra(UpdateNotificationHelper.EXTRA_NAVIGATE_TO)
        if (navTarget == UpdateNotificationHelper.NAV_TARGET_AUTO_UPDATE) {
            val trigger = intent.getBooleanExtra(UpdateNotificationHelper.EXTRA_TRIGGER_UPDATE, false)
            openMenu(initialScreen = "update", triggerUpdate = trigger)
            return true
        }
        val targetUrl = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_WEB_SEARCH -> {
                val query = intent.getStringExtra(android.app.SearchManager.QUERY) ?: intent.getStringExtra("query")
                if (!query.isNullOrBlank()) SearchEngineManager.buildSearchUrl(this, query) else null
            }
            Intent.ACTION_SEND -> {
                if (intent.type == "text/plain") {
                    intent.getStringExtra(Intent.EXTRA_TEXT)
                } else null
            }
            else -> intent.dataString
        }

        if (!targetUrl.isNullOrBlank() && targetUrl != "about:blank") {
            val lower = targetUrl.trim().lowercase(Locale.ROOT)
            val candidateUrl = if (lower.contains("://") ||
                lower.startsWith("javascript:") ||
                lower.startsWith("data:") ||
                lower.startsWith("blob:") ||
                lower.startsWith("vbscript:")
            ) {
                if (!isSafeIncomingUrl(targetUrl, intent)) {
                    ToastUtil.show(this, "Blocked unsafe incoming link", Toast.LENGTH_SHORT)
                    return false
                }
                upgradeUrlIfHttpsOnly(targetUrl.trim())
            } else if (lower.startsWith("www.") || (targetUrl.contains(".") && !targetUrl.contains(" "))) {
                "https://${targetUrl.trim()}"
            } else {
                SearchEngineManager.buildSearchUrl(this, targetUrl)
            }

            val activeTab = getActiveTab()
            if (activeTab != null && (activeTab.url == "about:blank" || !isBrowsingState.value)) {
                activeTab.url = candidateUrl
                tabCurrentUrls[activeTab.id] = candidateUrl
                loadUrlWithPrivacyHeaders(activeTab.webView, candidateUrl)
                currentUrlState.value = candidateUrl
            } else {
                createNewTab(candidateUrl, candidateUrl, switchToTab = true)
            }
            showBrowsingScreen(resetTaskbar = false)
            return true
        }
        return false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PreferenceUtil.init(this)
        UpdateNotificationHelper.createNotificationChannel(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ThemeManager.init(this)
        if (BuildConfig.HAS_TOR) {
            RenTorManager.onFailClosedChanged = { failClosed ->
                runOnUiThread { handleTorFailClosedChange(failClosed) }
            }
            lifecycleScope.launch {
                RenTorEngine.state.collect { st ->
                    if (st.status == RenTorStatus.ERROR && RenTorManager.isTrafficLockedToTor(this@MainActivity)) {
                        for (tab in tabs) {
                            tab.webView.stopLoading()
                        }
                        showTorFailClosedDialog()
                    }
                }
            }
            TorManager.initAtStartup(this)
        } else if (TorManager.isTorEnabled(this)) {
            TorManager.setTorEnabled(this, false)
            TorManager.clearProxyOverride(this)
        }
        AdBlockManager.initAtStartup(this)
        IncognitoNotificationManager.initChannel(this)
        DownloadsManager.ensureNotificationChannel(this)
        checkNotificationPermission()

        isSandboxActiveState.value = SandboxManager.isSandboxEnabled(this)
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (customView != null) {
                    hideCustomView()
                    return
                }
                if (isFindInPageVisibleState.value) {
                    closeFindInPage()
                    return
                }
                if (isFloatingBubbleState.value) {
                    isFloatingBubbleState.value = false
                    return
                }
                if (isProfileVisible || isTabsGridVisible || isHistoryVisible) {
                    val activeTab = getActiveTab()
                    if (activeTab?.url == "about:blank" || activeTab?.url.isNullOrEmpty()) {
                        showHomeScreen()
                    } else {
                        showBrowsingScreen()
                    }
                    return
                }
                val activeTab = getActiveTab()
                if (activeTab != null && activeTab.url != "about:blank" && activeTab.webView.canGoBack()) {
                    activeTab.webView.goBack()
                    updateNavigationHistoryState()
                } else if (activeTab != null && activeTab.url != "about:blank") {
                    activeTab.url = "about:blank"
                    activeTab.title = if (activeTab.isIncognito) "Incognito" else "Blank page"
                    tabTranslateLanguages.remove(activeTab.id)
                    activeTab.webView.loadUrl("about:blank")
                    showHomeScreen()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })
        buildBrowserUI()
        registerNetworkMonitor()

        val themePrefs = getSharedPreferences("links_prefs", Context.MODE_PRIVATE)
        themePrefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "dark_theme") {
                updateAllTabsNightMode(isNightModeActive())
            }
        }
        themePrefs.registerOnSharedPreferenceChangeListener(themePrefsListener)

        if (intent?.action == IncognitoNotificationManager.ACTION_CLOSE_INCOGNITO) {
            closeAllIncognitoTabs()
        } else {
            val restoreOption = TabSessionManager.getRestoreTabsStartupOption(this)
            val savedTabs = TabSessionManager.getSavedOpenTabs(this)
            val activeSavedId = TabSessionManager.getSavedActiveTabId(this)
            var restored = false

            if (restoreOption.equals(TabSessionManager.OPTION_ALWAYS_RESTORE, ignoreCase = true) && savedTabs.isNotEmpty()) {
                for (st in savedTabs) {
                    createNewTab(
                        url = st.url,
                        title = st.title,
                        isIncognito = false,
                        isDesktopSite = st.isDesktopSite,
                        pendingReaderMode = st.isReaderMode,
                        switchToTab = (st.id == activeSavedId)
                    )
                }
                if (getActiveTab() == null && tabs.isNotEmpty()) {
                    switchTab(tabs.first())
                }
                restored = true
            }

            if (!restored) {
                val linksPrefs = getSharedPreferences("links_prefs", Context.MODE_PRIVATE)
                if (linksPrefs.contains("private_mode_enabled")) {
                    linksPrefs.edit().remove("private_mode_enabled").apply()
                }
                createNewTab(
                    url = "about:blank",
                    title = "Blank page",
                    isIncognito = false
                )
            }

            val handledIntent = handleIncomingIntent(intent)
            if (!restored &&
                !handledIntent &&
                restoreOption.equals(TabSessionManager.OPTION_ASK_FIRST, ignoreCase = true) &&
                savedTabs.isNotEmpty() &&
                !isFinishing && !isDestroyed
            ) {
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Restore tabs on startup")
                    .setMessage("Restore ${savedTabs.size} tab(s) from your previous session?")
                    .setPositiveButton("Restore") { dialog, _ ->
                        val emptyTab = getActiveTab()?.takeIf { !it.isIncognito && it.url == "about:blank" }
                        for (st in savedTabs) {
                            createNewTab(
                                url = st.url,
                                title = st.title,
                                isIncognito = false,
                                isDesktopSite = st.isDesktopSite,
                                pendingReaderMode = st.isReaderMode,
                                switchToTab = (st.id == activeSavedId)
                            )
                        }
                        if (emptyTab != null && tabs.size > 1) {
                            closeTab(emptyTab)
                        }
                        dialog.dismiss()
                    }
                    .setNegativeButton("Start fresh") { dialog, _ ->
                        TabSessionManager.clearOpenTabs(this)
                        dialog.dismiss()
                    }
                    .show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isSandboxActiveState.value = SandboxManager.isSandboxEnabled(this)
        getActiveTab()?.webView?.let { wv ->
            wv.onResume()
            applyNetworkAvailableIfChanged(isNetworkAvailable())
            updateTabRendererPriorities()
        }
    }

    private fun buildBrowserUI() {
        rootContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        browserLayout = FrameLayout(this).apply {
            background = null
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Web Container fills screen with Pull-to-Refresh support
        webContainer = PullRefreshLayout(this).apply {
            background = null
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            onRefresh = {
                isPullRefreshingState.value = true
                reloadTab(getActiveTab())
            }
            onPullProgress = { progress, offsetPx ->
                pullRefreshProgressState.floatValue = progress
                pullRefreshOffsetPxState.floatValue = offsetPx
            }
        }
        browserLayout.addView(webContainer)

        // Pull to Refresh Material 3 Expressive Loading Indicator Overlay
        pullRefreshIndicatorContainer = createPullRefreshIndicatorComposeView()
        browserLayout.addView(pullRefreshIndicatorContainer)

        // Home & Animated Search Bar Overlay (Custom FrameLayout with intelligent touch pass-through)
        homeScreenOverlay = createHomeScreenOverlay()
        browserLayout.addView(homeScreenOverlay)

        // History Container fills screen (hidden by default)
        historyContainer = createHistoryComposeView()
        historyContainer.visibility = View.GONE
        browserLayout.addView(historyContainer)

        // Tabs Grid Container (hidden by default)
        tabsGridContainer = createTabsGridComposeView()
        tabsGridContainer.visibility = View.GONE
        browserLayout.addView(tabsGridContainer)

        // Profile Container (hidden by default)
        profileContainer = createProfileComposeView()
        profileContainer.visibility = View.GONE
        browserLayout.addView(profileContainer)

        // Content Overlay Container for Menu, Settings, Downloads (hidden by default)
        contentOverlayContainer = FrameLayout(this).apply {
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        browserLayout.addView(contentOverlayContainer)

        // Find in Page Container (hidden by default)
        findInPageContainer = createFindInPageComposeView()
        findInPageContainer.visibility = View.GONE
        browserLayout.addView(findInPageContainer)

        // Floating Bottom TaskBar (Jetpack Compose Pill Dock)
        taskBarView = createComposeTaskBar()
        browserLayout.addView(taskBarView)

        // Window insets listener to handle status bar and bottom navigation insets cleanly
        ViewCompat.setOnApplyWindowInsetsListener(browserLayout) { _, insets ->
            lastWindowInsets = insets
            val statusInsets = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            val navInsets = insets.getInsets(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.ime())
            statusBarHeightPx = statusInsets.top

            // Web container extends from status bar to bottom under floating taskbar
            val webParams = webContainer.layoutParams as? FrameLayout.LayoutParams
            webParams?.let {
                it.topMargin = statusInsets.top
                it.bottomMargin = 0
                webContainer.layoutParams = it
            }

            // Home screen overlay extends to bottom under floating taskbar (handles its own statusBarsPadding)
            val homeParams = homeScreenOverlay.layoutParams as? FrameLayout.LayoutParams
            homeParams?.let {
                it.topMargin = 0
                it.bottomMargin = 0
                homeScreenOverlay.layoutParams = it
            }

            // History container extends to bottom under floating taskbar (handles its own statusBarsPadding)
            val historyParams = historyContainer.layoutParams as? FrameLayout.LayoutParams
            historyParams?.let {
                it.topMargin = 0
                it.bottomMargin = 0
                historyContainer.layoutParams = it
            }

            // Tabs grid container extends to bottom under floating taskbar (handles its own statusBarsPadding)
            val tabsParams = tabsGridContainer.layoutParams as? FrameLayout.LayoutParams
            tabsParams?.let {
                it.topMargin = 0
                it.bottomMargin = 0
                tabsGridContainer.layoutParams = it
            }

            // Profile container extends to bottom under floating taskbar
            val profileParams = profileContainer.layoutParams as? FrameLayout.LayoutParams
            profileParams?.let {
                it.topMargin = 0
                it.bottomMargin = 0
                profileContainer.layoutParams = it
            }

            // Find in page container extends from top
            val findParams = findInPageContainer.layoutParams as? FrameLayout.LayoutParams
            findParams?.let {
                it.topMargin = 0
                it.bottomMargin = 0
                findInPageContainer.layoutParams = it
            }

            if (contentOverlayContainer.visibility == View.VISIBLE) {
                ViewCompat.dispatchApplyWindowInsets(contentOverlayContainer, insets)
            }

            insets
        }

        fullscreenContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        rootContainer.addView(browserLayout)
        rootContainer.addView(fullscreenContainer)
        setContentView(rootContainer)
    }

    private fun showCustomView(
        view: View?,
        requestedOrientation: Int = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
        callback: WebChromeClient.CustomViewCallback?
    ) {
        if (customView != null) {
            hideCustomView()
            return
        }
        if (view == null) return

        customView = view
        customViewCallback = callback
        originalOrientation = this.requestedOrientation

        if (requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
            this.requestedOrientation = requestedOrientation
        }

        browserLayout.visibility = View.GONE
        fullscreenContainer.removeAllViews()
        fullscreenContainer.addView(
            view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        )
        fullscreenContainer.visibility = View.VISIBLE

        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController.hide(WindowInsetsCompat.Type.systemBars())

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun hideCustomView() {
        if (customView == null) return

        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.show(WindowInsetsCompat.Type.systemBars())

        fullscreenContainer.removeAllViews()
        fullscreenContainer.visibility = View.GONE
        browserLayout.visibility = View.VISIBLE

        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        this.requestedOrientation = originalOrientation

        try {
            customViewCallback?.onCustomViewHidden()
        } catch (_: Throwable) {}

        customView = null
        customViewCallback = null
    }

    private fun createHomeScreenOverlay(): FrameLayout {
        val overlay = object : FrameLayout(this) {
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                if (isBrowsingState.value && !isHistoryVisible && !isTabsGridVisible && !isProfileVisible) {
                    if (isFloatingBubbleState.value) {
                        val touchPadding = dp(20).toFloat()
                        val baseRadius = if (bubbleRadiusPx > 0f) bubbleRadiusPx else dp(26).toFloat()
                        val effectiveRadius = baseRadius + touchPadding
                        val cx = if (bubbleCenterX > 0f) bubbleCenterX else searchBarBoundsInWindow.centerX()
                        val cy = if (bubbleCenterY > 0f) bubbleCenterY else searchBarBoundsInWindow.centerY()
                        val dx = ev.x - cx
                        val dy = ev.y - cy
                        val isInsideBubble = (dx * dx + dy * dy) <= (effectiveRadius * effectiveRadius)

                        if (ev.action == MotionEvent.ACTION_DOWN) {
                            isBubbleTouchActive = isInsideBubble
                        }

                        if (isBubbleTouchActive) {
                            val res = super.dispatchTouchEvent(ev)
                            if (ev.action == MotionEvent.ACTION_UP || ev.action == MotionEvent.ACTION_CANCEL) {
                                isBubbleTouchActive = false
                            }
                            return res
                        } else {
                            return false
                        }
                    } else {
                        val touchPadding = dp(10).toFloat()
                        val isInsideSearchBar = (
                            ev.x >= searchBarBoundsInWindow.left - touchPadding &&
                            ev.x <= searchBarBoundsInWindow.right + touchPadding &&
                            ev.y >= searchBarBoundsInWindow.top - touchPadding &&
                            ev.y <= searchBarBoundsInWindow.bottom + touchPadding
                        ) || (
                            !topNavButtonsBoundsInWindow.isEmpty &&
                            ev.x >= topNavButtonsBoundsInWindow.left - touchPadding &&
                            ev.x <= topNavButtonsBoundsInWindow.right + touchPadding &&
                            ev.y >= topNavButtonsBoundsInWindow.top - touchPadding &&
                            ev.y <= topNavButtonsBoundsInWindow.bottom + touchPadding
                        )

                        if (ev.action == MotionEvent.ACTION_DOWN) {
                            isSearchBarTouchActive = isInsideSearchBar
                        }

                        if (isSearchBarTouchActive) {
                            val res = super.dispatchTouchEvent(ev)
                            if (ev.action == MotionEvent.ACTION_UP || ev.action == MotionEvent.ACTION_CANCEL) {
                                isSearchBarTouchActive = false
                            }
                            return res
                        } else {
                            return false
                        }
                    }
                }
                return super.dispatchTouchEvent(ev)
            }
        }.apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        homeScreenContainer = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setContent {
                RenTheme {
                    val isBrowsing by isBrowsingState
                    val currentUrl by currentUrlState
                    val incognito by isCurrentTabIncognito
                    val isSandbox by isSandboxActiveState
                    val isFloatingBubble by isFloatingBubbleState
                    val isPageLoading by isPageLoadingState
                    val loadingProgress by loadingProgressState
                    val canGoBack by canGoBackState
                    val canGoForward by canGoForwardState
                    val hasMediaAudio by activeTabHasMediaAudioState
                    val mediaVolume by activeTabVolumeState
                    val isTaskbarVisible by isTaskbarVisibleState
                    val tabCount = if (incognito) {
                        tabsListState.count { it.isIncognito }
                    } else {
                        tabsListState.count { !it.isIncognito }
                    }.coerceAtLeast(1)
                    HomeScreenView(
                        isBrowsing = isBrowsing,
                        currentUrl = currentUrl,
                        isPageLoading = isPageLoading,
                        loadingProgress = loadingProgress,
                        canGoBack = canGoBack,
                        canGoForward = canGoForward,
                        hasMediaAudio = hasMediaAudio,
                        mediaVolume = mediaVolume,
                        onMediaVolumeChange = { newVolume ->
                            setActiveTabVolume(newVolume)
                        },
                        onGoBack = {
                            val activeTab = getActiveTab()
                            if (activeTab != null && activeTab.webView.canGoBack()) {
                                activeTab.webView.goBack()
                            } else {
                                showHomeScreen()
                            }
                            updateNavigationHistoryState()
                        },
                        onGoForward = {
                            val activeTab = getActiveTab()
                            if (activeTab != null && activeTab.webView.canGoForward()) {
                                activeTab.webView.goForward()
                            }
                            updateNavigationHistoryState()
                        },
                        tabsCount = tabCount,
                        tabPulseToken = tabPulseTokenState.longValue,
                        onOpenTabs = {
                            showTabsGridScreen()
                        },
                        onTabsLongClick = {
                            showTabsSheet()
                        },
                        onNewTab = {
                            val isIncog = getActiveTab()?.isIncognito == true
                            val newTab = createNewTab(
                                url = "about:blank",
                                title = if (isIncog) "Incognito" else "Blank page",
                                isIncognito = isIncog
                            )
                            switchTab(newTab)
                            showHomeScreen()
                        },
                        onOpenProfile = {
                            showProfileScreen()
                        },
                        isTaskbarVisible = isTaskbarVisible,
                        clearSearchFocusToken = clearSearchFocusTokenState.longValue,
                        onToggleTaskbar = {
                            isTaskbarVisibleState.value = !isTaskbarVisibleState.value
                        },
                        onSearch = { query ->
                            performSearchOrNavigate(query)
                        },
                        onOpenUrl = { url ->
                            navigateToUrl(url)
                        },
                        onReload = {
                            reloadTab(getActiveTab())
                        },
                        onStopLoading = {
                            getActiveTab()?.webView?.stopLoading()
                            isPageLoadingState.value = false
                            loadingProgressState.floatValue = 0f
                            isPullRefreshingState.value = false
                            webContainer.setRefreshing(false)
                        },
                        onIncognitoClick = {
                            toggleIncognitoMode()
                        },
                        isIncognitoActive = incognito,
                        onSandboxClick = {
                            toggleSandboxMode()
                        },
                        isSandboxActive = isSandbox,
                        isFloatingBubbleMode = isFloatingBubble,
                        onToggleFloatingBubble = {
                            isFloatingBubbleState.value = !isFloatingBubbleState.value
                        },
                        onBubblePositionChanged = { cx, cy, rad ->
                            bubbleCenterX = cx
                            bubbleCenterY = cy
                            bubbleRadiusPx = rad
                        },
                        onSearchBarBoundsChanged = { left, top, right, bottom ->
                            searchBarBoundsInWindow.set(left, top, right, bottom)
                        },
                        onTopNavButtonsBoundsChanged = { left, top, right, bottom ->
                            if (isBrowsingState.value && !isFloatingBubbleState.value) {
                                topNavButtonsBoundsInWindow.set(left, top, right, bottom)
                            } else {
                                topNavButtonsBoundsInWindow.setEmpty()
                            }
                        }
                    )
                }
            }
        }
        overlay.addView(homeScreenContainer)
        return overlay
    }

    private fun createTabsGridComposeView(): ComposeView {
        return ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setContent {
                val activeId by activeTabIdState
                val openToken by tabsGridOpenTokenState
                val isSandbox by isSandboxActiveState
                TabsGridView(
                    tabs = tabsListState,
                    activeTabId = activeId,
                    openToken = openToken,
                    isVisible = isTabsGridVisibleState.value,
                    isSandbox = isSandbox,
                    onSelectTab = { selectedTab ->
                        switchTab(selectedTab)
                        if (selectedTab.url == "about:blank" || selectedTab.url.isEmpty()) {
                            showHomeScreen()
                        } else {
                            showBrowsingScreen()
                        }
                    },
                    onCloseTab = { closedTab ->
                        closeTab(closedTab)
                    },
                    onNewTab = { isIncog ->
                        val newTab = createNewTab(
                            url = "about:blank",
                            title = if (isIncog) "Incognito" else "Blank page",
                            isIncognito = isIncog
                        )
                        switchTab(newTab)
                        showHomeScreen()
                    },
                    onCloseAllIncognito = {
                        closeAllIncognitoTabs()
                    }
                )
            }
        }
    }

    private fun createHistoryComposeView(): ComposeView {
        return ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setContent {
                val incognito by isCurrentTabIncognito
                RenTheme(isIncognito = incognito) {
                    HistoryScreen(
                        onOpenUrl = { selectedUrl ->
                            navigateToUrl(selectedUrl)
                        },
                        isIncognito = incognito
                    )
                }
            }
        }
    }

    private fun createProfileComposeView(): ComposeView {
        return ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setContent {
                val incognito by isCurrentTabIncognito
                RenTheme(isIncognito = incognito) {
                    ProfileView(
                        onBack = {
                            val activeTab = getActiveTab()
                            if (activeTab?.url == "about:blank" || activeTab?.url.isNullOrEmpty()) {
                                showHomeScreen()
                            } else {
                                showBrowsingScreen()
                            }
                        },
                        onSettingsClick = {
                            openSettings()
                        }
                    )
                }
            }
        }
    }

    private fun createComposeTaskBar(): View {
        return ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
            setContent {
                RenTheme {
                    com.tkno.ren.ui.menu.AppUpdater()
                    val selectedTab by currentBottomNavTab
                    val isFloatingBubble by isFloatingBubbleState
                    val isIncognito by isCurrentTabIncognito
                    val isTaskbarVisible by isTaskbarVisibleState
                    val isBrowsing by isBrowsingState
                    FloatingBottomBar(
                        selectedTab = selectedTab,
                        isVisible = !isFloatingBubble && (isTaskbarVisible || !isBrowsing),
                        isIncognito = isIncognito,
                        isBrowsing = isBrowsing,
                        onTabSelect = { index ->
                            when (index) {
                                0 -> {
                                    val isAnyOverlayOpen = isHistoryVisible || isTabsGridVisible || isProfileVisible || isSettingsOpen || isMenuOpen || isDownloadsOpen || isBookmarksOpen || currentMenuSheet?.isShowing == true || currentQrCodeSheet?.isShowing == true
                                    if (isAnyOverlayOpen) {
                                        closeAllOverlays()
                                        val activeTab = getActiveTab()
                                        if (activeTab != null && activeTab.url != "about:blank" && activeTab.url.isNotEmpty()) {
                                            showBrowsingScreen()
                                        } else {
                                            showHomeScreen()
                                        }
                                    } else {
                                        val activeTab = getActiveTab()
                                        val isActuallyBrowsing = isBrowsingState.value && activeTab != null && activeTab.url != "about:blank" && activeTab.url.isNotEmpty()
                                        if (isActuallyBrowsing) {
                                            val currentTime = System.currentTimeMillis()
                                            if (currentTime - lastHomePressTime < 2000) {
                                                lastHomePressTime = 0L
                                                activeTab.url = "about:blank"
                                                activeTab.title = if (activeTab.isIncognito) "Incognito" else "Blank page"
                                                activeTab.webView.loadUrl("about:blank")
                                                showHomeScreen()
                                            } else {
                                                lastHomePressTime = currentTime
                                                ToastUtil.show(this@MainActivity, R.string.press_again_to_go_home, Toast.LENGTH_SHORT)
                                            }
                                        } else {
                                            showHomeScreen()
                                        }
                                    }
                                }
                                1 -> {
                                    closeAllOverlays()
                                    showHistoryScreen()
                                }
                                2 -> {
                                    closeAllOverlays()
                                    showProfileScreen()
                                }
                                3 -> {
                                    showMenuSheet()
                                }
                            }
                        },
                        onTabLongClick = { index ->
                            when (index) {
                                3 -> {
                                    openSettings()
                                }
                            }
                        }
                    )
            }
        }
    }
}

    private fun createFindInPageComposeView(): ComposeView {
        return ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
            setContent {
                RenTheme {
                    val isVisible by isFindInPageVisibleState
                    val query by findInPageQueryState
                    val matchIndex by findInPageMatchIndexState
                    val matchCount by findInPageMatchCountState

                    FindInPageBar(
                        isVisible = isVisible,
                        query = query,
                        onQueryChange = { newQuery ->
                            onFindInPageQueryChanged(newQuery)
                        },
                        matchIndex = matchIndex,
                        matchCount = matchCount,
                        onPrevious = {
                            findInPagePrevious()
                        },
                        onNext = {
                            findInPageNext()
                        },
                        onClose = {
                            closeFindInPage()
                        }
                    )
                }
            }
        }
    }

    private fun createPullRefreshIndicatorComposeView(): View {
        val overlay = object : FrameLayout(this) {
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                return false
            }
        }.apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val composeView = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setContent {
                RenTheme {
                    val isRefreshing by isPullRefreshingState
                    val pullProgress by pullRefreshProgressState
                    val pullOffsetPx by pullRefreshOffsetPxState
                    MaterialLoadingIndicatorOverlay(
                        isRefreshing = isRefreshing,
                        pullProgress = pullProgress,
                        pullOffsetPx = pullOffsetPx,
                        statusBarHeightPx = statusBarHeightPx
                    )
                }
            }
        }
        overlay.addView(composeView)
        return overlay
    }

    private fun setupWebViewFindListener(webView: WebView) {
        webView.setFindListener { activeMatchOrdinal, numberOfMatches, _ ->
            if (numberOfMatches > 0) {
                findInPageMatchIndexState.intValue = activeMatchOrdinal + 1
                findInPageMatchCountState.intValue = numberOfMatches
            } else {
                findInPageMatchIndexState.intValue = 0
                findInPageMatchCountState.intValue = 0
            }
        }
    }

    private fun openFindInPage() {
        closeAllOverlays()
        isFindInPageVisibleState.value = true
        findInPageContainer.visibility = View.VISIBLE
        findInPageContainer.bringToFront()
        val activeWebView = getActiveTab()?.webView
        if (activeWebView != null) {
            setupWebViewFindListener(activeWebView)
            val currentQuery = findInPageQueryState.value
            if (currentQuery.isNotEmpty()) {
                activeWebView.findAllAsync(currentQuery)
            }
        }
    }

    private fun closeFindInPage() {
        isFindInPageVisibleState.value = false
        findInPageContainer.visibility = View.GONE
        findInPageQueryState.value = ""
        findInPageMatchIndexState.intValue = 0
        findInPageMatchCountState.intValue = 0
        val activeWebView = getActiveTab()?.webView
        activeWebView?.clearMatches()
        hideKeyboard()
    }

    private fun onFindInPageQueryChanged(newQuery: String) {
        findInPageQueryState.value = newQuery
        val activeWebView = getActiveTab()?.webView ?: return
        if (newQuery.isBlank()) {
            activeWebView.clearMatches()
            findInPageMatchIndexState.intValue = 0
            findInPageMatchCountState.intValue = 0
        } else {
            activeWebView.findAllAsync(newQuery)
        }
    }

    private fun findInPageNext() {
        val activeWebView = getActiveTab()?.webView ?: return
        activeWebView.findNext(true)
    }

    private fun findInPagePrevious() {
        val activeWebView = getActiveTab()?.webView ?: return
        activeWebView.findNext(false)
    }

    private fun navigateToUrl(url: String) {
        hideKeyboard()
        val safeUrl = upgradeUrlIfHttpsOnly(url)
        val activeTab = getActiveTab() ?: createNewTab()
        activeTab.url = safeUrl
        tabCurrentUrls[activeTab.id] = safeUrl
        if (activeTab.isReaderMode) {
            activeTab.isReaderMode = false
            activeTab.webView.settings.javaScriptEnabled = SiteConfigManager.isJavaScriptEnabled(this)
        }
        UserAgentManager.applyToWebView(this@MainActivity, activeTab.webView, isDesktopSite = activeTab.isDesktopSite)
        loadUrlWithPrivacyHeaders(activeTab.webView, safeUrl)
        currentUrlState.value = safeUrl
        showBrowsingScreen(resetTaskbar = true)
    }

    private fun looksLikeDomainOrHost(input: String): Boolean {
        if (input.contains(" ")) return false
        val hostAndPort = input.substringBefore('/').substringBefore('?').substringBefore('#')
        val host = hostAndPort.substringBefore(':').lowercase()
        if (host == "localhost") return true
        val ipv4Match = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$").matchEntire(host)
        if (ipv4Match != null) {
            return ipv4Match.groupValues.drop(1).all { it.toIntOrNull() in 0..255 }
        }
        val dotIdx = host.lastIndexOf('.')
        if (dotIdx <= 0 || dotIdx >= host.length - 1) return false
        val tld = host.substring(dotIdx + 1)
        return tld.length >= 2 && tld.all { it in 'a'..'z' }
    }

    private fun performSearchOrNavigate(rawQuery: String? = null) {
        val raw = (rawQuery ?: currentUrlState.value).trim()
        hideKeyboard()

        if (raw.isEmpty()) return

        val url = if (raw.startsWith("http://", ignoreCase = true) ||
            raw.startsWith("https://", ignoreCase = true) ||
            raw.startsWith("file://", ignoreCase = true) ||
            raw.startsWith("about:", ignoreCase = true)
        ) {
            raw
        } else if (looksLikeDomainOrHost(raw)) {
            "https://$raw"
        } else {
            SearchEngineManager.buildSearchUrl(this@MainActivity, raw)
        }

        navigateToUrl(url)
    }

    private fun toggleIncognitoMode() {
        val activeTab = getActiveTab()
        if (activeTab != null && activeTab.isIncognito) {
            val normalTab = tabs.firstOrNull { !it.isIncognito }
            if (normalTab != null) {
                switchTab(normalTab)
            } else {
                val newTab = createNewTab(
                    url = "about:blank",
                    title = "Blank page",
                    isIncognito = false
                )
                switchTab(newTab)
                showHomeScreen()
            }
        } else {
            val incognitoTab = tabs.firstOrNull { it.isIncognito }
            if (incognitoTab != null) {
                switchTab(incognitoTab)
            } else {
                val newTab = createNewTab(
                    url = "about:blank",
                    title = "Incognito",
                    isIncognito = true
                )
                switchTab(newTab)
                showHomeScreen()
            }
        }
    }

    private fun destroyTabWebView(tab: WebTab) {
        try {
            documentStartHandlers.remove(tab.id)?.forEach { handler ->
                runCatching { handler.remove() }
            }
            tabCurrentUrls.remove(tab.id)
            tabTranslateLanguages.remove(tab.id)
            failedTabIds.remove(tab.id)
            tabsWithAudio.remove(tab.id)
            tabVolumes.remove(tab.id)
            (tab.webView.parent as? ViewGroup)?.removeView(tab.webView)
            tab.webView.stopLoading()
            tab.webView.onPause()
            tab.webView.clearAnimation()
            tab.webView.webChromeClient = null
            tab.webView.webViewClient = WebViewClient()
            tab.webView.setDownloadListener(null)
            tab.webView.setFindListener(null)
            tab.webView.removeAllViews()
            tab.webView.destroy()
        } catch (_: Exception) {}
    }

    private fun resetSessionForSandbox(newEnabled: Boolean, purgeBeforeRecreate: Boolean = false) {
        for (tab in tabs) {
            try {
                tab.webView.clearCache(true)
                tab.webView.clearFormData()
                tab.webView.clearHistory()
                tab.webView.clearSslPreferences()
                tab.webView.clearMatches()
            } catch (_: Exception) {}
            destroyTabWebView(tab)
        }
        tabs.clear()
        tabsListState.clear()
        tabTranslateLanguages.clear()
        webContainer.removeAllViews()

        currentUrlState.value = ""
        isBrowsingState.value = false
        canGoBackState.value = false
        canGoForwardState.value = false

        val finishReset = {
            val freshTab = createNewTab("about:blank", "Blank page", isIncognito = false)
            switchTab(freshTab)
            updateAllTabsPrivacySettings()
            showHomeScreen()
            updateTabCount()
            updateNavigationHistoryState()
        }

        if (purgeBeforeRecreate) {
            SandboxManager.purgeSandboxData(this, emptyList()) {
                finishReset()
            }
        } else {
            finishReset()
        }
    }

    private fun toggleSandboxMode() {
        val newEnabled = !SandboxManager.isSandboxEnabled(this)
        isSandboxActiveState.value = newEnabled
        // Destroy existing WebViews before purging sandbox_profile so no live WebView holds profile locks
        for (tab in tabs) {
            destroyTabWebView(tab)
        }
        tabs.clear()
        tabsListState.clear()
        tabTranslateLanguages.clear()
        webContainer.removeAllViews()

        SandboxManager.setSandboxEnabled(this, newEnabled, emptyList()) {
            val msg = if (newEnabled) {
                getString(R.string.sandbox_enabled_msg)
            } else {
                getString(R.string.sandbox_disabled_msg)
            }
            ToastUtil.show(this@MainActivity, msg, Toast.LENGTH_SHORT)
            resetSessionForSandbox(newEnabled, purgeBeforeRecreate = false)
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun createNewTab(
        url: String = "about:blank",
        title: String = "Blank page",
        isIncognito: Boolean = false,
        isDesktopSite: Boolean = false,
        switchToTab: Boolean = true,
        pendingReaderMode: Boolean = false
    ): WebTab {
        val tabId = UUID.randomUUID().toString()
        val webView = buildTabWebView(tabId, isIncognito, isDesktopSite)

        val tab = WebTab(
            id = tabId,
            title = title,
            url = url,
            webView = webView,
            isIncognito = isIncognito,
            isDesktopSite = isDesktopSite,
            pendingReaderMode = pendingReaderMode
        )

        if (isIncognito) {
            checkNotificationPermission()
        }

        tabs.add(tab)
        tabsListState.add(tab)
        if (url != "about:blank") {
            tabCurrentUrls[tabId] = url
        }
        if (switchToTab) {
            switchTab(tab)
        }
        updateTabCount()
        updateIncognitoNotification()

        if (url != "about:blank") {
            loadUrlWithPrivacyHeaders(webView, url)
        }

        return tab
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun buildTabWebView(
        tabId: String,
        isIncognito: Boolean,
        isDesktopSite: Boolean
    ): WebView {
        return object : WebView(this@MainActivity) {
            override fun startActionMode(callback: android.view.ActionMode.Callback?, type: Int): android.view.ActionMode? {
                val wrappedCallback = TextSelectionActionModeCallback(
                    context = this@MainActivity,
                    webView = this,
                    originalCallback = callback,
                    onWebSearch = { searchUrl ->
                        val activeIsIncog = getActiveTab()?.isIncognito == true
                        createNewTab(url = searchUrl, isIncognito = activeIsIncog, switchToTab = true)
                        showBrowsingScreen()
                    }
                )
                return super.startActionMode(wrappedCallback, type)
            }

            override fun startActionMode(callback: android.view.ActionMode.Callback?): android.view.ActionMode? {
                val wrappedCallback = TextSelectionActionModeCallback(
                    context = this@MainActivity,
                    webView = this,
                    originalCallback = callback,
                    onWebSearch = { searchUrl ->
                        val activeIsIncog = getActiveTab()?.isIncognito == true
                        createNewTab(url = searchUrl, isIncognito = activeIsIncog, switchToTab = true)
                        showBrowsingScreen()
                    }
                )
                return super.startActionMode(wrappedCallback)
            }
        }.apply {
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.bg_black))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )

            val isSandbox = SandboxManager.isSandboxEnabled(this@MainActivity)
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                try {
                    val profileStore = ProfileStore.getInstance()
                    if (isIncognito) {
                        profileStore.getOrCreateProfile("incognito_profile")
                        WebViewCompat.setProfile(this, "incognito_profile")
                    } else if (isSandbox) {
                        profileStore.getOrCreateProfile(SandboxManager.SANDBOX_PROFILE_NAME)
                        WebViewCompat.setProfile(this, SandboxManager.SANDBOX_PROFILE_NAME)
                    }
                } catch (_: Exception) {
                    // Fallback
                }
            }

            val savedTextZoom = getSharedPreferences("links_prefs", Context.MODE_PRIVATE).getInt("web_text_zoom", 100)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = !isIncognito && !isSandbox
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                useWideViewPort = true
                loadWithOverviewMode = true
                textZoom = savedTextZoom
                cacheMode = if (isIncognito || isSandbox) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
                val blockGeoForTor = BuildConfig.HAS_TOR && RenTorManager.isTrafficLockedToTor(this@MainActivity) && RenTorManager.isBlockGeolocation(this@MainActivity)
                setGeolocationEnabled(!blockGeoForTor && !isSandbox && !isIncognito && SiteConfigManager.getLocationPermission(this@MainActivity) != "block")
                allowFileAccess = !isSandbox && !isIncognito
                allowContentAccess = !isIncognito
                databaseEnabled = !isIncognito && !isSandbox
                mediaPlaybackRequiresUserGesture = false
            }
            UserAgentManager.applyToWebView(this@MainActivity, this, isDesktopSite)
            SiteConfigManager.applyToWebView(this@MainActivity, this, isIncognito = isIncognito, isSandbox = isSandbox)
            applyNightModeToWebView(this, if (isIncognito) true else isNightModeActive())
            setupWebViewFindListener(this)
            refreshDocumentStartScripts(this, tabId, isDesktopSite, isSandbox)
            addJavascriptInterface(object {
                @JavascriptInterface
                fun onMediaAudioStateChanged(hasAudio: Boolean) {
                    runOnUiThread {
                        if (hasAudio) {
                            tabsWithAudio.add(tabId)
                        } else {
                            tabsWithAudio.remove(tabId)
                        }
                        if (tabId == activeTabId) {
                            activeTabHasMediaAudioState.value = hasAudio
                        }
                        updateTabRendererPriorities()
                    }
                }
            }, "RenMediaBridge")

            var lastTouchX = 0
            var lastTouchY = 0
            setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE) {
                    lastTouchX = event.x.toInt()
                    lastTouchY = event.y.toInt()
                }
                false
            }

            setOnLongClickListener { v ->
                val wv = v as? WebView ?: return@setOnLongClickListener false
                val hitResult = wv.hitTestResult
                val hitType = hitResult.type
                val hitExtra = hitResult.extra

                val isLinkOrImage = (
                    hitType == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                    hitType == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE ||
                    hitType == WebView.HitTestResult.IMAGE_TYPE ||
                    hitType == WebView.HitTestResult.EMAIL_TYPE ||
                    hitType == WebView.HitTestResult.PHONE_TYPE ||
                    hitType == WebView.HitTestResult.GEO_TYPE
                )

                val jsDensity = resources.displayMetrics.density
                val cssX = (lastTouchX / jsDensity).toInt()
                val cssY = (lastTouchY / jsDensity).toInt()
                val extractScript = """
                    (function() {
                        try {
                            var elem = document.elementFromPoint($cssX, $cssY);
                            var a = elem ? elem.closest('a') : null;
                            var img = elem ? (elem.tagName === 'IMG' ? elem : elem.querySelector('img')) : null;
                            return JSON.stringify({
                                href: a ? (a.href || '') : '',
                                text: a ? (a.innerText || a.textContent || '').trim() : '',
                                title: a ? (a.title || '') : '',
                                imgSrc: img ? (img.src || '') : ''
                            });
                        } catch(e) {
                            return JSON.stringify({ href: '', text: '', title: '', imgSrc: '' });
                        }
                    })();
                """.trimIndent()

                wv.evaluateJavascript(extractScript) { resultJson ->
                    var extractedHref = ""
                    var extractedText = ""
                    var extractedTitle = ""
                    var extractedImgSrc = ""

                    try {
                        if (!resultJson.isNullOrBlank() && resultJson != "null") {
                            val cleanJson = if (resultJson.startsWith("\"") && resultJson.endsWith("\"")) {
                                org.json.JSONTokener(resultJson).nextValue() as? String ?: resultJson
                            } else resultJson
                            val json = org.json.JSONObject(cleanJson)
                            extractedHref = json.optString("href", "")
                            extractedText = json.optString("text", "")
                            extractedTitle = json.optString("title", "")
                            extractedImgSrc = json.optString("imgSrc", "")
                        }
                    } catch (_: Exception) {}

                    val finalTargetUrl = when {
                        extractedHref.isNotBlank() -> extractedHref
                        hitType == WebView.HitTestResult.SRC_ANCHOR_TYPE -> hitExtra
                        hitType == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> hitExtra
                        hitType == WebView.HitTestResult.EMAIL_TYPE -> hitExtra
                        hitType == WebView.HitTestResult.PHONE_TYPE -> hitExtra
                        hitType == WebView.HitTestResult.GEO_TYPE -> hitExtra
                        else -> null
                    }

                    val finalImageUrl = when {
                        extractedImgSrc.isNotBlank() -> extractedImgSrc
                        hitType == WebView.HitTestResult.IMAGE_TYPE -> hitExtra
                        hitType == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> hitExtra
                        else -> null
                    }

                    val finalLinkText = when {
                        extractedText.isNotBlank() -> extractedText
                        extractedTitle.isNotBlank() -> extractedTitle
                        else -> finalTargetUrl
                    }

                    if (!finalTargetUrl.isNullOrBlank() || !finalImageUrl.isNullOrBlank()) {
                        showLinkContextMenu(
                            targetUrl = finalTargetUrl,
                            linkText = finalLinkText,
                            imageUrl = finalImageUrl
                        )
                    }
                }

                if (isLinkOrImage) {
                    true
                } else {
                    false
                }
            }

            setDownloadListener { downloadUrl, userAgent, contentDisposition, mimetype, _ ->
                val pageUrl = this.url
                handleDownloadWithPermissionCheck(
                    url = downloadUrl,
                    customFileName = "",
                    userAgent = userAgent,
                    contentDisposition = contentDisposition,
                    mimeType = mimetype,
                    referer = pageUrl,
                    isIncognito = isIncognito
                )
            }

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val targetUri = request.url ?: return false
                    val targetUrl = targetUri.toString()
                    val scheme = targetUri.scheme?.lowercase() ?: ""

                    val currentTab = tabs.find { it.id == tabId }
                    if (targetUrl == ReaderModeManager.EXIT_READER_URL) {
                        exitReaderMode(currentTab)
                        return true
                    }
                    if (currentTab?.isReaderMode == true) {
                        currentTab.isReaderMode = false
                        view.settings.javaScriptEnabled = SiteConfigManager.isJavaScriptEnabled(this@MainActivity)
                    }

                    val isSandboxActive = SandboxManager.isSandboxEnabled(this@MainActivity)

                    // Standard web navigation schemes handled natively by WebView engine
                    if (scheme == "http" || scheme == "https") {
                        if (isTorBlockingOnion(targetUrl)) {
                            ToastUtil.show(this@MainActivity, "Enable Ren-Tor to open .onion sites", Toast.LENGTH_SHORT)
                            return true
                        }
                        if (BuildConfig.HAS_TOR && RenTorManager.isWaitingForTor(this@MainActivity)) {
                            pendingTorTabUrls[tabId] = targetUrl
                            if (RenTorEngine.state.value.status == RenTorStatus.ERROR) {
                                showTorFailClosedDialog()
                            }
                            return true
                        }
                        val torLocked = BuildConfig.HAS_TOR && RenTorManager.isTrafficLockedToTor(this@MainActivity)
                        if (scheme == "http" && SiteConfigManager.isHttpsOnlyMode(this@MainActivity) && !(torLocked && RenTorManager.isOnionUrl(targetUrl))) {
                            val httpsUrl = targetUrl.replaceFirst("http://", "https://", ignoreCase = true)
                            postLoadUrlWithPrivacyHeaders(view, httpsUrl)
                            return true
                        }
                        // Let WebView's real setDownloadListener handle downloads instead of guessing by URL extension
                        return false
                    }
                    if (scheme == "about" || scheme == "data" || scheme == "blob" || scheme == "javascript") {
                        return false
                    }

                    // For external schemes (intent://, market://, mailto:, tel:, etc.)
                    if (isSandboxActive && SandboxManager.isBlockIntents(this@MainActivity)) {
                        // Block opening external app intents while in sandbox
                        return true
                    }

                    return try {
                        val intent = Intent.parseUri(targetUrl, Intent.URI_INTENT_SCHEME)
                        if (intent != null) {
                            intent.addCategory(Intent.CATEGORY_BROWSABLE)
                            intent.component = null
                            intent.selector = null
                            try {
                                startActivity(intent)
                            } catch (_: android.content.ActivityNotFoundException) {
                                val fallbackUrl = intent.getStringExtra("browser_fallback_url")
                                if (!fallbackUrl.isNullOrBlank() && (fallbackUrl.startsWith("http://", ignoreCase = true) || fallbackUrl.startsWith("https://", ignoreCase = true))) {
                                    postLoadUrlWithPrivacyHeaders(view, upgradeUrlIfHttpsOnly(fallbackUrl))
                                }
                            }
                            true
                        } else {
                            true
                        }
                    } catch (e: Exception) {
                        true
                    }
                }

                override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                    try {
                        val tab = tabs.find { it.id == tabId }
                        if (tab != null) {
                            failedTabIds.remove(tab.id)
                            val newWebView = buildTabWebView(tab.id, tab.isIncognito, tab.isDesktopSite)
                            destroyTabWebView(tab)
                            tab.webView = newWebView
                            if (tab.id == activeTabId) {
                                isPullRefreshingState.value = false
                                webContainer.setRefreshing(false)
                                isPageLoadingState.value = false
                                loadingProgressState.floatValue = 0f
                                webContainer.removeAllViews()
                                webContainer.addView(newWebView)
                                newWebView.onResume()
                                if (tab.url.isNotBlank() && tab.url != "about:blank") {
                                    loadUrlWithPrivacyHeaders(newWebView, tab.url)
                                } else {
                                    showHomeScreen()
                                }
                            } else if (tab.url.isNotBlank() && tab.url != "about:blank") {
                                loadUrlWithPrivacyHeaders(newWebView, tab.url)
                            }
                        }
                    } catch (_: Throwable) {
                        // Protect against secondary failure
                    }
                    return true
                }

                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): android.webkit.WebResourceResponse? {
                    try {
                        val reqUrl = request?.url?.toString() ?: return super.shouldInterceptRequest(view, request)
                        val isMainFrame = request?.isForMainFrame == true
                        val isSandboxActive = SandboxManager.isSandboxEnabled(this@MainActivity)

                        val isHttpReq = reqUrl.startsWith("http://", ignoreCase = true) || reqUrl.startsWith("https://", ignoreCase = true)
                        if (BuildConfig.HAS_TOR && isHttpReq && (RenTorManager.isWaitingForTor(this@MainActivity) || isTorBlockingOnion(reqUrl))) {
                            return android.webkit.WebResourceResponse(
                                "text/plain",
                                "UTF-8",
                                503,
                                "Blocked until Ren-Tor is connected",
                                emptyMap(),
                                java.io.ByteArrayInputStream(ByteArray(0))
                            )
                        }

                        if (!SiteConfigManager.isLocalNetworkAccessAllowed(this@MainActivity) && SiteConfigManager.isLocalNetworkTarget(reqUrl)) {
                            return android.webkit.WebResourceResponse(
                                "text/plain",
                                "UTF-8",
                                java.io.ByteArrayInputStream(ByteArray(0))
                            )
                        }

                        if (!isMainFrame && isSandboxActive && SandboxManager.isBlockTrackers(this@MainActivity)) {
                            if (SandboxManager.shouldBlockRequest(reqUrl)) {
                                return android.webkit.WebResourceResponse(
                                    "text/plain",
                                    "UTF-8",
                                    java.io.ByteArrayInputStream(ByteArray(0))
                                )
                            }
                        }
                        val pageUrl = tabCurrentUrls[tabId]
                        if (!isMainFrame && AdBlockManager.shouldBlock(
                                context = this@MainActivity,
                                url = reqUrl,
                                pageUrl = pageUrl,
                                recordStats = !isIncognito && !isSandboxActive
                            )
                        ) {
                            if (AdBlockManager.isAntiAdblockEnabled(this@MainActivity) && AdBlockManager.isBaitScriptRequest(reqUrl)) {
                                val baitCode = AdBlockManager.getBaitScriptResponse()
                                return android.webkit.WebResourceResponse(
                                    "application/javascript",
                                    "UTF-8",
                                    java.io.ByteArrayInputStream(baitCode.toByteArray(Charsets.UTF_8))
                                )
                            }
                            val isJs = reqUrl.endsWith(".js") || reqUrl.contains(".js?") || reqUrl.contains("/js/")
                            val mime = if (isJs) "application/javascript" else "text/plain"
                            return android.webkit.WebResourceResponse(
                                mime,
                                "UTF-8",
                                403,
                                "Blocked by AdBlock",
                                mapOf("Access-Control-Allow-Origin" to "*"),
                                java.io.ByteArrayInputStream(ByteArray(0))
                            )
                        }
                    } catch (e: Exception) {
                        // Protect WebView worker thread from crashing
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    failedTabIds.remove(tabId)
                    tabsWithAudio.remove(tabId)
                    if (tabId == activeTabId) {
                        activeTabHasMediaAudioState.value = false
                    }
                    val currentTab = tabs.find { it.id == tabId }
                    if (currentTab != null && !url.isNullOrBlank() && !url.startsWith("data:") && !url.startsWith("chrome-error:")) {
                        val prevHost = runCatching { Uri.parse(tabCurrentUrls[tabId] ?: "").host }.getOrNull()
                        val nextHost = runCatching { Uri.parse(url).host }.getOrNull()
                        if (url == "about:blank" || (!prevHost.isNullOrBlank() && !nextHost.isNullOrBlank() && !prevHost.equals(nextHost, ignoreCase = true))) {
                            tabTranslateLanguages.remove(tabId)
                        }
                        currentTab.url = url
                        tabCurrentUrls[tabId] = url
                    }
                    val isDesktop = (currentTab?.isDesktopSite == true)
                    val isSandboxNow = SandboxManager.isSandboxEnabled(this@MainActivity)
                    if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                        val fallbackBundle = buildDocumentStartBundle(tabId, isDesktop, isSandboxNow)
                        if (fallbackBundle.isNotBlank()) {
                            (view ?: this@apply).evaluateJavascript(fallbackBundle, null)
                        }
                    }

                    if (ScriptManager.isScriptsEnabled(this@MainActivity) && !url.isNullOrBlank()) {
                        val startScripts = ScriptManager.getMatchingScripts(
                            context = this@MainActivity,
                            url = url,
                            stage = "document-start",
                            isIncognito = isIncognito,
                            isSandbox = isSandboxNow
                        )
                        for (script in startScripts) {
                            val code = script.getCode(this@MainActivity)
                            if (code.isNotBlank()) {
                                (view ?: this@apply).evaluateJavascript(code, null)
                            }
                        }
                    }

                    if (tabId == activeTabId) {
                        updateNavigationHistoryState()
                        if (!url.isNullOrBlank() && url != "about:blank") {
                            currentUrlState.value = url
                            showBrowsingScreen(resetTaskbar = false)
                            isPageLoadingState.value = true
                            loadingProgressState.floatValue = 0.15f
                        }
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    val currentTab = tabs.find { it.id == tabId }
                    val isDesktop = (currentTab?.isDesktopSite == true)
                    val targetVol = tabVolumes[tabId] ?: 1.0f
                    (view ?: this@apply).evaluateJavascript(MediaVolumeManager.getMonitorAndVolumeScript(targetVol), null)

                    val savedPageZoom = getSharedPreferences("links_prefs", Context.MODE_PRIVATE).getInt("web_page_zoom", 100)
                    if (savedPageZoom != 100) {
                        applyPageZoomToWebView(view ?: this@apply, savedPageZoom)
                    }

                    val activeLang = tabTranslateLanguages[tabId]
                    if (!activeLang.isNullOrBlank() && !url.isNullOrBlank() &&
                        (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true))
                    ) {
                        TranslationManager.translatePage(view ?: this@apply, activeLang, fromPageFinished = true)
                    }

                    if (isDesktop) {
                        val desktopPostHook = UserAgentManager.getDesktopModePostHookScript()
                        (view ?: this@apply).evaluateJavascript(desktopPostHook, null)
                    }

                    if (AdBlockManager.isAdBlockEnabled(this@MainActivity)) {
                        val cosmeticScript = AdBlockManager.getCosmeticHidingScript(this@MainActivity)
                        (view ?: this@apply).evaluateJavascript(cosmeticScript, null)

                        if (AdBlockManager.isAntiAdblockEnabled(this@MainActivity)) {
                            val antiAdblockScript = AdBlockManager.getAntiAdblockScript()
                            (view ?: this@apply).evaluateJavascript(antiAdblockScript, null)
                        }
                    }

                    val isSandboxNow = SandboxManager.isSandboxEnabled(this@MainActivity)
                    if (ScriptManager.isScriptsEnabled(this@MainActivity) && !url.isNullOrBlank()) {
                        val endScripts = ScriptManager.getMatchingScripts(
                            context = this@MainActivity,
                            url = url,
                            stage = "document-end",
                            isIncognito = isIncognito,
                            isSandbox = isSandboxNow
                        )
                        for (script in endScripts) {
                            val code = script.getCode(this@MainActivity)
                            if (code.isNotBlank()) {
                                (view ?: this@apply).evaluateJavascript(code, null)
                            }
                        }
                    }
                    if (tabId == activeTabId) {
                        updateNavigationHistoryState()
                        isPageLoadingState.value = false
                        loadingProgressState.floatValue = 0f
                        if (isPullRefreshingState.value) {
                            isPullRefreshingState.value = false
                            webContainer.setRefreshing(false)
                        }
                        val pageTitle = view?.title ?: ""
                        val tab = tabs.find { it.id == tabId } ?: getActiveTab()
                        if (tab != null) {
                            tab.title = if (pageTitle.isNotBlank()) pageTitle else if (tab.isIncognito) "Incognito" else "Blank page"
                            tab.url = url ?: ""
                            val idx = tabsListState.indexOfFirst { it.id == tabId }
                            if (idx != -1) {
                                tabsListState[idx] = tabsListState[idx].copy(title = tab.title, url = url ?: "")
                            }
                            if (url == "about:blank") {
                                showHomeScreen()
                            } else {
                                currentUrlState.value = url ?: ""
                            }
                            if (tab.pendingReaderMode && !url.isNullOrBlank() && url != "about:blank") {
                                tab.pendingReaderMode = false
                                enterReaderMode(tab)
                            }
                        }
                        val isSandboxActive = SandboxManager.isSandboxEnabled(this@MainActivity)
                        if (isIncognito && !url.isNullOrBlank() && url != "about:blank") {
                            HistoryManager.addIncognitoHistory(pageTitle, url)
                        } else if (!isIncognito && !isSandboxActive && !url.isNullOrBlank() && url != "about:blank") {
                            HistoryManager.addHistory(this@MainActivity, pageTitle, url)
                            val favBmp = view?.favicon
                            if (favBmp != null) {
                                FaviconManager.saveFavicon(this@MainActivity, url, favBmp)
                                if (tab != null && tab.favicon == null) {
                                    tab.favicon = favBmp
                                    val idx2 = tabsListState.indexOfFirst { it.id == tabId }
                                    if (idx2 != -1) {
                                        tabsListState[idx2] = tabsListState[idx2].copy(favicon = favBmp)
                                    }
                                }
                            } else {
                                FaviconManager.loadFaviconAsync(this@MainActivity, url) { netFav ->
                                    if (tab != null && tab.favicon == null) {
                                        tab.favicon = netFav
                                        val idx2 = tabsListState.indexOfFirst { it.id == tabId }
                                        if (idx2 != -1) {
                                            tabsListState[idx2] = tabsListState[idx2].copy(favicon = netFav)
                                        }
                                    }
                                }
                            }
                        }
                        view?.postDelayed({
                            captureActiveTabSnapshot()
                        }, 400)
                    }
                }

                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                    super.doUpdateVisitedHistory(view, url, isReload)
                    if (!url.isNullOrBlank() && !url.startsWith("data:") && !url.startsWith("chrome-error:")) {
                        val currentTab = tabs.find { it.id == tabId }
                        if (currentTab != null) {
                            currentTab.url = url
                            tabCurrentUrls[tabId] = url
                            if (tabId == activeTabId && url != "about:blank") {
                                currentUrlState.value = url
                            }
                        }
                    }
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame == true) {
                        failedTabIds.add(tabId)
                        if (tabId == activeTabId) {
                            isPageLoadingState.value = false
                            loadingProgressState.floatValue = 0f
                            if (isPullRefreshingState.value) {
                                isPullRefreshingState.value = false
                                webContainer.setRefreshing(false)
                            }
                        }
                    }
                }

                override fun onReceivedHttpAuthRequest(
                    view: WebView?,
                    handler: android.webkit.HttpAuthHandler?,
                    host: String?,
                    realm: String?
                ) {
                    if (isFinishing || isDestroyed) {
                        handler?.cancel()
                        return
                    }
                    val layout = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        val pad = (16 * resources.displayMetrics.density).toInt()
                        setPadding(pad, pad / 2, pad, 0)
                    }
                    val userInput = EditText(this@MainActivity).apply {
                        hint = "Username"
                    }
                    val passInput = EditText(this@MainActivity).apply {
                        hint = "Password"
                        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                    }
                    layout.addView(userInput)
                    layout.addView(passInput)

                    androidx.appcompat.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle("Authentication: $host")
                        .setMessage(realm ?: "Sign in to access this website")
                        .setView(layout)
                        .setPositiveButton("Sign In") { dialog, _ ->
                            handler?.proceed(userInput.text.toString(), passInput.text.toString())
                            dialog.dismiss()
                        }
                        .setNegativeButton(android.R.string.cancel) { dialog, _ ->
                            handler?.cancel()
                            dialog.dismiss()
                        }
                        .setOnCancelListener {
                            handler?.cancel()
                        }
                        .show()
                }

                override fun onReceivedSslError(
                    view: WebView?,
                    handler: android.webkit.SslErrorHandler?,
                    error: android.net.http.SslError?
                ) {
                    if (isFinishing || isDestroyed) {
                        handler?.cancel()
                        return
                    }
                    val errorMsg = when (error?.primaryError) {
                        android.net.http.SslError.SSL_EXPIRED -> "The security certificate has expired."
                        android.net.http.SslError.SSL_IDMISMATCH -> "The security certificate hostname does not match."
                        android.net.http.SslError.SSL_NOTYETVALID -> "The security certificate is not yet valid."
                        android.net.http.SslError.SSL_UNTRUSTED -> "The certificate authority is not trusted."
                        android.net.http.SslError.SSL_DATE_INVALID -> "The certificate date is invalid."
                        else -> "A certificate security error occurred."
                    }

                    androidx.appcompat.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle("⚠️ Security Certificate Warning")
                        .setMessage("$errorMsg\n\nVisiting this site may compromise your privacy or security. Do you want to proceed anyway?")
                        .setPositiveButton("Proceed (Unsafe)") { dialog, _ ->
                            handler?.proceed()
                            dialog.dismiss()
                        }
                        .setNegativeButton("Go Back (Recommended)") { dialog, _ ->
                            handler?.cancel()
                            dialog.dismiss()
                        }
                        .setOnCancelListener {
                            handler?.cancel()
                        }
                        .show()
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: android.os.Message?
                ): Boolean {
                    if (resultMsg == null) return false
                    val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false

                    val isPopupsBlocked = SiteConfigManager.isPopupsBlocked(this@MainActivity)
                    if (isPopupsBlocked && !isUserGesture) {
                        return false
                    }

                    val currentTab = tabs.find { it.id == tabId }
                    val isIncog = currentTab?.isIncognito ?: (getActiveTab()?.isIncognito ?: false)
                    val isDesktop = currentTab?.isDesktopSite ?: false

                    val newTab = createNewTab(
                        url = "about:blank",
                        title = "Loading...",
                        isIncognito = isIncog,
                        isDesktopSite = isDesktop,
                        switchToTab = true
                    )
                    tabPulseTokenState.longValue = System.currentTimeMillis()
                    showBrowsingScreen(resetTaskbar = false)

                    transport.webView = newTab.webView
                    resultMsg.sendToTarget()
                    return true
                }

                override fun onCloseWindow(window: WebView?) {
                    super.onCloseWindow(window)
                    val tabToClose = tabs.find { it.webView == window || it.id == tabId }
                    if (tabToClose != null) {
                        closeTab(tabToClose)
                    }
                }

                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    super.onProgressChanged(view, newProgress)
                    if (tabId == activeTabId) {
                        val prog = (newProgress / 100f).coerceIn(0f, 1f)
                        loadingProgressState.floatValue = prog
                        isPageLoadingState.value = newProgress < 100
                        if (newProgress >= 100) {
                            view?.postDelayed({
                                if (tabId == activeTabId && loadingProgressState.floatValue >= 1f) {
                                    isPageLoadingState.value = false
                                    loadingProgressState.floatValue = 0f
                                    if (isPullRefreshingState.value) {
                                        isPullRefreshingState.value = false
                                        webContainer.setRefreshing(false)
                                    }
                                }
                            }, 250)
                        }
                    }
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    super.onReceivedTitle(view, title)
                    val tab = tabs.find { it.id == tabId }
                    if (tab != null && !title.isNullOrBlank()) {
                        tab.title = title
                        val idx = tabsListState.indexOfFirst { it.id == tabId }
                        if (idx != -1) {
                            tabsListState[idx] = tabsListState[idx].copy(title = title)
                        }
                    }
                }

                override fun onReceivedIcon(view: WebView?, icon: Bitmap?) {
                    super.onReceivedIcon(view, icon)
                    val tab = tabs.find { it.id == tabId }
                    if (tab != null && icon != null) {
                        tab.favicon = icon
                        val idx = tabsListState.indexOfFirst { it.id == tabId }
                        if (idx != -1) {
                            tabsListState[idx] = tabsListState[idx].copy(favicon = icon)
                        }
                        val isSandboxActive = SandboxManager.isSandboxEnabled(this@MainActivity)
                        val torLocked = BuildConfig.HAS_TOR && RenTorManager.isTrafficLockedToTor(this@MainActivity)
                        if (!tab.isIncognito && !isSandboxActive && !torLocked) {
                            val currentUrl = view?.url ?: tab.url
                            FaviconManager.saveFavicon(this@MainActivity, currentUrl, icon)
                        }
                    }
                }

                override fun onGeolocationPermissionsShowPrompt(
                    origin: String?,
                    callback: android.webkit.GeolocationPermissions.Callback?
                ) {
                    if (origin.isNullOrBlank() || callback == null) {
                        callback?.invoke(origin, false, false)
                        return
                    }
                    val isSandboxActive = SandboxManager.isSandboxEnabled(this@MainActivity)
                    val torBlocksGeo = BuildConfig.HAS_TOR && RenTorManager.isTrafficLockedToTor(this@MainActivity) && RenTorManager.isBlockGeolocation(this@MainActivity)
                    val locPerm = SiteConfigManager.getLocationPermission(this@MainActivity)
                    if (isIncognito || torBlocksGeo || (isSandboxActive && SandboxManager.isBlockHardware(this@MainActivity)) || locPerm == "block") {
                        callback.invoke(origin, false, false)
                        return
                    }
                    val hasRuntimeLoc = ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                        ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

                    if (locPerm == "allow") {
                        if (hasRuntimeLoc) {
                            callback.invoke(origin, true, false)
                        } else {
                            pendingGeoOrigin = origin
                            pendingGeoCallback = callback
                            webRuntimePermissionLauncher.launch(
                                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                            )
                        }
                        return
                    }

                    if (isFinishing || isDestroyed) {
                        callback.invoke(origin, false, false)
                        return
                    }
                    val host = runCatching { Uri.parse(origin).host?.ifBlank { origin } ?: origin }.getOrDefault(origin)
                    androidx.appcompat.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle("Location permission")
                        .setMessage("Allow $host to access your location?")
                        .setPositiveButton("Allow") { dialog, _ ->
                            if (hasRuntimeLoc) {
                                callback.invoke(origin, true, false)
                            } else {
                                pendingGeoOrigin = origin
                                pendingGeoCallback = callback
                                webRuntimePermissionLauncher.launch(
                                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                                )
                            }
                            dialog.dismiss()
                        }
                        .setNegativeButton("Deny") { dialog, _ ->
                            callback.invoke(origin, false, false)
                            dialog.dismiss()
                        }
                        .setOnCancelListener {
                            callback.invoke(origin, false, false)
                        }
                        .show()
                }

                override fun onPermissionRequestCanceled(request: android.webkit.PermissionRequest?) {
                    if (pendingWebPermissionRequest === request) {
                        pendingWebPermissionRequest = null
                        pendingWebPermissionResources = emptyArray()
                    }
                }

                override fun onPermissionRequest(request: android.webkit.PermissionRequest?) {
                    if (request == null || isFinishing || isDestroyed) {
                        request?.deny()
                        return
                    }
                    val isSandboxActive = SandboxManager.isSandboxEnabled(this@MainActivity)
                    if (isSandboxActive && SandboxManager.isBlockHardware(this@MainActivity)) {
                        request.deny()
                        return
                    }
                    val resources = request.resources ?: emptyArray()
                    val camPerm = SiteConfigManager.getCameraPermission(this@MainActivity)
                    val micPerm = SiteConfigManager.getMicrophonePermission(this@MainActivity)
                    val protectedPerm = SiteConfigManager.isProtectedContentEnabled(this@MainActivity)

                    // Deny any unknown WebView permission resources strictly
                    val candidateResources = resources.filter { res ->
                        when (res) {
                            android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE -> camPerm != "block"
                            android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE -> micPerm != "block"
                            android.webkit.PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> protectedPerm
                            else -> false
                        }
                    }

                    if (candidateResources.isEmpty()) {
                        request.deny()
                        return
                    }

                    val needsPrompt = candidateResources.any { res ->
                        (res == android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE && camPerm != "allow") ||
                            (res == android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE && micPerm != "allow")
                    }

                    fun grantWithRuntimeCheck(approved: List<String>) {
                        val runtimeNeeded = mutableListOf<String>()
                        if (approved.contains(android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE) &&
                            ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                        ) {
                            runtimeNeeded.add(Manifest.permission.CAMERA)
                        }
                        if (approved.contains(android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE) &&
                            ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
                        ) {
                            runtimeNeeded.add(Manifest.permission.RECORD_AUDIO)
                        }
                        if (runtimeNeeded.isEmpty()) {
                            runCatching { request.grant(approved.toTypedArray()) }
                        } else {
                            pendingWebPermissionRequest = request
                            pendingWebPermissionResources = approved.toTypedArray()
                            webRuntimePermissionLauncher.launch(runtimeNeeded.toTypedArray())
                        }
                    }

                    if (!needsPrompt) {
                        grantWithRuntimeCheck(candidateResources)
                        return
                    }

                    val labels = candidateResources.mapNotNull { res ->
                        when (res) {
                            android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE -> "Camera"
                            android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE -> "Microphone"
                            android.webkit.PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> "Protected media"
                            else -> null
                        }
                    }.joinToString(", ")
                    val originHost = runCatching { request.origin?.host?.ifBlank { request.origin.toString() } ?: "This site" }.getOrDefault("This site")

                    androidx.appcompat.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle("Site permission request")
                        .setMessage("Allow $originHost to use: $labels?")
                        .setPositiveButton("Allow") { dialog, _ ->
                            grantWithRuntimeCheck(candidateResources)
                            dialog.dismiss()
                        }
                        .setNegativeButton("Deny") { dialog, _ ->
                            runCatching { request.deny() }
                            dialog.dismiss()
                        }
                        .setOnCancelListener {
                            runCatching { request.deny() }
                        }
                        .show()
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    fileUploadCallback?.onReceiveValue(null)
                    fileUploadCallback = filePathCallback

                    val intent = fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    }
                    if (fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                    return try {
                        fileChooserLauncher.launch(intent)
                        true
                    } catch (e: Exception) {
                        fileUploadCallback = null
                        false
                    }
                }

                override fun onJsAlert(
                    view: WebView?,
                    url: String?,
                    message: String?,
                    result: JsResult?
                ): Boolean {
                    if (isFinishing || isDestroyed) {
                        result?.cancel()
                        return true
                    }
                    androidx.appcompat.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle(try { Uri.parse(url ?: "").host ?: "Web page" } catch (_: Exception) { "Web page" })
                        .setMessage(message ?: "")
                        .setPositiveButton(android.R.string.ok) { dialog, _ ->
                            result?.confirm()
                            dialog.dismiss()
                        }
                        .setOnCancelListener {
                            result?.cancel()
                        }
                        .show()
                    return true
                }

                override fun onJsConfirm(
                    view: WebView?,
                    url: String?,
                    message: String?,
                    result: JsResult?
                ): Boolean {
                    if (isFinishing || isDestroyed) {
                        result?.cancel()
                        return true
                    }
                    androidx.appcompat.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle(try { Uri.parse(url ?: "").host ?: "Web page" } catch (_: Exception) { "Web page" })
                        .setMessage(message ?: "")
                        .setPositiveButton(android.R.string.ok) { dialog, _ ->
                            result?.confirm()
                            dialog.dismiss()
                        }
                        .setNegativeButton(android.R.string.cancel) { dialog, _ ->
                            result?.cancel()
                            dialog.dismiss()
                        }
                        .setOnCancelListener {
                            result?.cancel()
                        }
                        .show()
                    return true
                }

                override fun onJsPrompt(
                    view: WebView?,
                    url: String?,
                    message: String?,
                    defaultValue: String?,
                    result: JsPromptResult?
                ): Boolean {
                    if (isFinishing || isDestroyed) {
                        result?.cancel()
                        return true
                    }
                    val input = EditText(this@MainActivity).apply {
                        setText(defaultValue ?: "")
                        setSelection(text.length)
                    }
                    val container = FrameLayout(this@MainActivity).apply {
                        val pad = (16 * resources.displayMetrics.density).toInt()
                        setPadding(pad, pad / 2, pad, 0)
                        addView(input)
                    }
                    androidx.appcompat.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle(try { Uri.parse(url ?: "").host ?: "Web page" } catch (_: Exception) { "Web page" })
                        .setMessage(message ?: "")
                        .setView(container)
                        .setPositiveButton(android.R.string.ok) { dialog, _ ->
                            result?.confirm(input.text.toString())
                            dialog.dismiss()
                        }
                        .setNegativeButton(android.R.string.cancel) { dialog, _ ->
                            result?.cancel()
                            dialog.dismiss()
                        }
                        .setOnCancelListener {
                            result?.cancel()
                        }
                        .show()
                    return true
                }

                override fun onJsBeforeUnload(
                    view: WebView?,
                    url: String?,
                    message: String?,
                    result: JsResult?
                ): Boolean {
                    if (isFinishing || isDestroyed) {
                        result?.cancel()
                        return true
                    }
                    androidx.appcompat.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle("Leave page?")
                        .setMessage(message ?: "Changes you made may not be saved.")
                        .setPositiveButton("Leave") { dialog, _ ->
                            result?.confirm()
                            dialog.dismiss()
                        }
                        .setNegativeButton("Stay") { dialog, _ ->
                            result?.cancel()
                            dialog.dismiss()
                        }
                        .setOnCancelListener {
                            result?.cancel()
                        }
                        .show()
                    return true
                }

                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    showCustomView(view, ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, callback)
                }

                override fun onShowCustomView(
                    view: View?,
                    requestedOrientation: Int,
                    callback: CustomViewCallback?
                ) {
                    showCustomView(view, requestedOrientation, callback)
                }

                override fun onHideCustomView() {
                    hideCustomView()
                }

                override fun getDefaultVideoPoster(): Bitmap? {
                    return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                }
            }
        }
    }

    private fun captureActiveTabSnapshot() {
        val activeTab = getActiveTab() ?: return
        try {
            val wv = activeTab.webView
            if (wv.isAttachedToWindow && wv.width > 0 && wv.height > 0 && wv.visibility == View.VISIBLE) {
                val scale = 0.5f
                val w = (wv.width * scale).toInt().coerceAtLeast(1)
                val h = (wv.height * scale).toInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
                val canvas = android.graphics.Canvas(bmp)
                canvas.scale(scale, scale)
                wv.draw(canvas)
                activeTab.snapshot = bmp
                val idx = tabsListState.indexOfFirst { it.id == activeTab.id }
                if (idx != -1) {
                    tabsListState[idx] = activeTab.copy(snapshot = bmp)
                }
            }
        } catch (t: Throwable) {
            // Protect against any native Skia/HWUI draw crash or OOM
        }
    }

    private fun switchTab(tab: WebTab) {
        if (customView != null) {
            hideCustomView()
        }
        isFloatingBubbleState.value = false
        isPullRefreshingState.value = false
        webContainer.setRefreshing(false)
        if (webContainer.visibility == View.VISIBLE) {
            captureActiveTabSnapshot()
        }
        val previousTab = getActiveTab()
        if (previousTab != null && previousTab.id != tab.id) {
            previousTab.webView.onPause()
        }
        activeTabId = tab.id
        activeTabIdState.value = tab.id
        if (tab.webView.parent != webContainer) {
            (tab.webView.parent as? ViewGroup)?.removeView(tab.webView)
            webContainer.removeAllViews()
            webContainer.addView(tab.webView)
        }
        tab.webView.onResume()
        if (lastReportedNetworkAvailable == false) {
            tab.webView.setNetworkAvailable(false)
        }
        updateTabRendererPriorities()
        activeTabHasMediaAudioState.value = tabsWithAudio.contains(tab.id)
        activeTabVolumeState.floatValue = tabVolumes[tab.id] ?: 1.0f
        isCurrentTabIncognito.value = tab.isIncognito
        ThemeManager.setIncognito(tab.isIncognito)
        applyNightModeToWebView(tab.webView, if (tab.isIncognito) true else isNightModeActive())

        val prog = tab.webView.progress
        loadingProgressState.floatValue = (prog / 100f).coerceIn(0f, 1f)
        isPageLoadingState.value = prog in 1..99
        updateNavigationHistoryState()

        if (tab.url == "about:blank" || tab.url.isEmpty()) {
            showHomeScreen()
        } else {
            showBrowsingScreen()
            tab.webView.requestFocus()
        }

        if (isFindInPageVisibleState.value) {
            setupWebViewFindListener(tab.webView)
            val query = findInPageQueryState.value
            if (query.isNotEmpty()) {
                tab.webView.findAllAsync(query)
            }
        }
    }

    private fun closeTab(tab: WebTab) {
        if (customView != null) {
            hideCustomView()
        }
        val index = tabs.indexOfFirst { it.id == tab.id }
        if (index == -1) return

        val removedTab = tabs[index]
        val isTabIncognito = removedTab.isIncognito
        val isSandboxActive = SandboxManager.isSandboxEnabled(this)
        if (isSandboxActive && SandboxManager.isForgetOnSiteCloseEnabled(this)) {
            SandboxManager.clearSiteData(this, removedTab.webView)
        }
        if (!isTabIncognito && removedTab.url.isNotBlank() && removedTab.url != "about:blank") {
            TabSessionManager.pushClosedTab(this, removedTab)
        }

        val wasActive = (removedTab.id == activeTabId)
        tabs.removeAt(index)
        tabsListState.removeIf { it.id == removedTab.id }
        destroyTabWebView(removedTab)

        if (isTabIncognito && tabs.none { it.isIncognito }) {
            cleanupIncognitoProfileData()
            HistoryManager.clearIncognitoHistory()
        }
        updateIncognitoNotification()

        if (tabs.isEmpty()) {
            activeTabId = ""
            activeTabIdState.value = ""
            isCurrentTabIncognito.value = false
            ThemeManager.setIncognito(false)
            webContainer.removeAllViews()
            if (!isTabsGridVisible) {
                val newTab = createNewTab()
                switchTab(newTab)
            }
        } else if (wasActive) {
            val newIndex = if (index >= tabs.size) tabs.size - 1 else index
            val newActiveTab = tabs[newIndex]
            activeTabId = newActiveTab.id
            activeTabIdState.value = newActiveTab.id
            webContainer.removeAllViews()
            webContainer.addView(newActiveTab.webView)
            isCurrentTabIncognito.value = newActiveTab.isIncognito
            ThemeManager.setIncognito(newActiveTab.isIncognito)
            applyNightModeToWebView(newActiveTab.webView, if (newActiveTab.isIncognito) true else isNightModeActive())

            if (!isTabsGridVisible) {
                if (newActiveTab.url == "about:blank" || newActiveTab.url.isEmpty()) {
                    showHomeScreen()
                } else {
                    showBrowsingScreen()
                }
            }
        }
        TabSessionManager.saveOpenTabs(this, tabs, activeTabId)
        updateTabCount()
        updateNavigationHistoryState()
    }

    private fun closeAllIncognitoTabs() {
        if (customView != null) {
            hideCustomView()
        }
        val incognitoTabsList = tabs.filter { it.isIncognito }
        if (incognitoTabsList.isEmpty()) return

        // Detach and destroy all incognito WebViews BEFORE deleting incognito_profile
        for (tab in incognitoTabsList) {
            tabs.removeAll { it.id == tab.id }
            tabsListState.removeIf { it.id == tab.id }
            destroyTabWebView(tab)
        }
        cleanupIncognitoProfileData()
        HistoryManager.clearIncognitoHistory()
        updateIncognitoNotification()

        val remainingNormalTab = tabs.firstOrNull { !it.isIncognito }
        if (remainingNormalTab != null) {
            switchTab(remainingNormalTab)
        } else {
            val newTab = createNewTab("about:blank", "Blank page", isIncognito = false)
            switchTab(newTab)
            showHomeScreen()
        }
        TabSessionManager.saveOpenTabs(this, tabs, activeTabId)
        updateTabCount()
        updateNavigationHistoryState()
    }

    private fun cleanupIncognitoProfileData() {
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                val profileStore = ProfileStore.getInstance()
                val incognitoProfile = profileStore.getProfile("incognito_profile")
                if (incognitoProfile != null) {
                    incognitoProfile.cookieManager.removeAllCookies(null)
                    incognitoProfile.cookieManager.flush()
                    incognitoProfile.webStorage.deleteAllData()
                    incognitoProfile.geolocationPermissions.clearAll()
                    profileStore.deleteProfile("incognito_profile")
                }
            }
        } catch (e: Exception) {
            // Ignore if profile cleanup fails
        }
    }

    private fun updateTabCount() {
        // Tab count updated
    }

    private fun getActiveTab(): WebTab? {
        return tabs.find { it.id == activeTabId }
    }

    private fun showHomeScreen() {
        closeAllOverlays()
        isFloatingBubbleState.value = false
        isHistoryVisible = false
        isTabsGridVisible = false
        isProfileVisible = false
        isPullRefreshingState.value = false
        webContainer.setRefreshing(false)
        webContainer.isPullToRefreshEnabled = false
        currentBottomNavTab.intValue = 0
        if (tabs.isEmpty()) {
            val newTab = createNewTab()
            switchTab(newTab)
            return
        }
        val activeTab = getActiveTab()
        val isIncog = activeTab?.isIncognito ?: false
        isCurrentTabIncognito.value = isIncog
        ThemeManager.setIncognito(isIncog)
        isBrowsingState.value = false
        activeTabHasMediaAudioState.value = false
        isTaskbarVisibleState.value = true
        currentUrlState.value = ""
        updateNavigationHistoryState()
        homeScreenOverlay.visibility = View.VISIBLE
        webContainer.visibility = View.GONE
        historyContainer.visibility = View.GONE
        tabsGridContainer.visibility = View.GONE
        profileContainer.visibility = View.GONE
    }

    private fun showBrowsingScreen(resetTaskbar: Boolean = false) {
        closeAllOverlays()
        isHistoryVisible = false
        isTabsGridVisible = false
        isProfileVisible = false
        webContainer.isPullToRefreshEnabled = true
        currentBottomNavTab.intValue = 0
        val activeTab = getActiveTab()
        val isIncog = activeTab?.isIncognito ?: false
        isCurrentTabIncognito.value = isIncog
        ThemeManager.setIncognito(isIncog)
        val wasBrowsing = isBrowsingState.value
        isBrowsingState.value = true
        if (resetTaskbar || !wasBrowsing) {
            isTaskbarVisibleState.value = false
        }
        currentUrlState.value = activeTab?.url ?: ""
        updateNavigationHistoryState()
        homeScreenOverlay.visibility = View.VISIBLE
        webContainer.visibility = View.VISIBLE
        historyContainer.visibility = View.GONE
        tabsGridContainer.visibility = View.GONE
        profileContainer.visibility = View.GONE
        clearSearchFocusAndHideKeyboard()
    }

    private fun showHistoryScreen() {
        closeAllOverlays()
        isFloatingBubbleState.value = false
        isPullRefreshingState.value = false
        webContainer.setRefreshing(false)
        webContainer.isPullToRefreshEnabled = false
        captureActiveTabSnapshot()
        isHistoryVisible = true
        isTabsGridVisible = false
        isProfileVisible = false
        currentBottomNavTab.intValue = 1
        homeScreenOverlay.visibility = View.GONE
        webContainer.visibility = View.GONE
        historyContainer.visibility = View.VISIBLE
        tabsGridContainer.visibility = View.GONE
        profileContainer.visibility = View.GONE
        hideKeyboard()
    }

    private fun showTabsGridScreen() {
        closeAllOverlays()
        isFloatingBubbleState.value = false
        isPullRefreshingState.value = false
        webContainer.setRefreshing(false)
        webContainer.isPullToRefreshEnabled = false
        captureActiveTabSnapshot()
        isTabsGridVisible = true
        isHistoryVisible = false
        isProfileVisible = false
        tabsGridOpenTokenState.longValue = System.currentTimeMillis()
        homeScreenOverlay.visibility = View.GONE
        webContainer.visibility = View.GONE
        historyContainer.visibility = View.GONE
        tabsGridContainer.visibility = View.VISIBLE
        profileContainer.visibility = View.GONE
        hideKeyboard()
    }

    private fun showProfileScreen() {
        closeAllOverlays()
        isFloatingBubbleState.value = false
        isPullRefreshingState.value = false
        webContainer.setRefreshing(false)
        webContainer.isPullToRefreshEnabled = false
        captureActiveTabSnapshot()
        isProfileVisible = true
        isHistoryVisible = false
        isTabsGridVisible = false
        currentBottomNavTab.intValue = 2
        homeScreenOverlay.visibility = View.GONE
        webContainer.visibility = View.GONE
        historyContainer.visibility = View.GONE
        tabsGridContainer.visibility = View.GONE
        profileContainer.visibility = View.VISIBLE
        hideKeyboard()
    }

    private fun showTabsSheet() {
        val activeTab = getActiveTab()
        val isIncog = activeTab?.isIncognito == true
        val filteredTabs = if (isIncog) tabs.filter { it.isIncognito } else tabs.filter { !it.isIncognito }
        val sheet = TabsBottomSheet(
            context = this,
            tabs = filteredTabs,
            activeTabId = activeTabId,
            isIncognito = isIncog,
            onSelectTab = { selectedTab ->
                switchTab(selectedTab)
            },
            onCloseTab = { closedTab ->
                closeTab(closedTab)
            },
            onNewTab = { newIsIncog ->
                val newTab = createNewTab(
                    url = "about:blank",
                    title = if (newIsIncog) "Incognito" else "Blank page",
                    isIncognito = newIsIncog
                )
                switchTab(newTab)
                showHomeScreen()
            }
        )
        sheet.show()
    }

    private fun showMenuSheet() {
        if (currentMenuSheet?.isShowing == true) {
            currentMenuSheet?.dismiss()
            currentMenuSheet = null
            return
        }
        val activeTab = getActiveTab()
        currentBottomNavTab.intValue = 3
        val sheet = MenuBottomSheet(
            context = this,
            onOpenSettings = {
                openSettings()
            },
            onOpenMenu = {
                openMenu()
            },
            onReload = {
                if (activeTab?.url == "about:blank") {
                    showHomeScreen()
                } else {
                    showBrowsingScreen()
                }
            },
            onExit = {
                finish()
            },
            onClearData = {
                showClearDataDialog()
            },
            onOpenHistory = {
                showHistoryScreen()
            },
            onOpenBookmarks = {
                openBookmarks()
            },
            onToggleBookmark = {
                val tab = getActiveTab()
                if (tab != null && tab.url.isNotBlank() && tab.url != "about:blank") {
                    val wasAdded = BookmarkManager.toggleBookmark(this@MainActivity, tab.title, tab.url)
                    val msg = if (wasAdded) "Added to Favorites" else "Removed from Favorites"
                    ToastUtil.show(this@MainActivity, msg, Toast.LENGTH_SHORT)
                } else {
                    openBookmarks()
                }
            },
            isCurrentPageBookmarked = activeTab?.url?.let { BookmarkManager.isBookmarked(this@MainActivity, it) } == true,
            onToggleUserAgent = { enabled ->
                updateAllTabsUserAgent()
                reloadTab(getActiveTab())
            },
            onOpenUserAgentSettings = {
                openUserAgentSettings()
            },
            onOpenAdBlockingSettings = {
                openAdBlockingSettings()
            },
            onToggleAdBlock = { enabled ->
                reloadTab(getActiveTab())
            },
            onOpenTorSettings = {
                openTorSettings()
            },
            onToggleTor = { _ ->
                updateAllTabsPrivacySettings()
                reloadTab(getActiveTab())
            },
            isTorActive = BuildConfig.HAS_TOR && RenTorManager.isTrafficLockedToTor(this),
            onToggleIncognito = {
                toggleIncognitoMode()
            },
            isIncognitoActive = (activeTab?.isIncognito == true),
            isDesktopSiteActive = (activeTab?.isDesktopSite == true),
            onToggleDesktopSite = { enabled ->
                val tab = getActiveTab()
                if (tab != null) {
                    tab.isDesktopSite = enabled
                    val idx = tabsListState.indexOfFirst { it.id == tab.id }
                    if (idx != -1) {
                        tabsListState[idx] = tabsListState[idx].copy(isDesktopSite = enabled)
                    }
                    UserAgentManager.applyToWebView(this, tab.webView, isDesktopSite = enabled)
                    refreshDocumentStartScripts(tab.webView, tab.id, enabled)
                    if (tab.url != "about:blank" && tab.url.isNotEmpty()) {
                        tab.webView.reload()
                    }
                }
            },
            onToggleNightMode = { isDark ->
                updateAllTabsNightMode(isDark)
            },
            isOrientationActive = isLandscapeForced || (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE),
            onToggleOrientation = { enableLandscape ->
                toggleOrientation(enableLandscape)
            },
            onShare = {
                shareCurrentUrl()
            },
            onToggleSandbox = { _ ->
                toggleSandboxMode()
            },
            onOpenSandboxSettings = {
                openSettings("sandbox")
            },
            isSandboxActive = SandboxManager.isSandboxEnabled(this),
            onOpenDownloads = {
                openDownloads()
            },
            onFindInPage = {
                openFindInPage()
            },
            onSavePage = {
                saveCurrentPage()
            },
            onPrint = {
                printCurrentPage()
            },
            isReaderModeActive = (activeTab?.isReaderMode == true),
            onToggleReaderMode = {
                toggleReaderMode()
            },
            onOpenSiteConfig = {
                openSettings("site_config")
            },
            onOpenScriptsSettings = {
                openSettings("scripts")
            },
            onOpenQrCode = {
                showQrCodeSheet()
            },
            onAddToHomeScreen = {
                addCurrentPageToHomeScreen()
            },
            onOpenWith = {
                openCurrentUrlInExternalApp()
            },
            onTextSizeChanged = { zoom ->
                getActiveTab()?.webView?.settings?.textZoom = zoom
            },
            onPageZoomChanged = { zoom ->
                getActiveTab()?.webView?.let { applyPageZoomToWebView(it, zoom) }
            },
            activeTranslateLang = activeTab?.let { tabTranslateLanguages[it.id] },
            onTranslatePage = { targetLang ->
                getActiveTab()?.let { tab ->
                    tabTranslateLanguages[tab.id] = targetLang
                    TranslationManager.translatePage(tab.webView, targetLang)
                }
            },
            onRestoreOriginalPage = {
                getActiveTab()?.let { tab ->
                    tabTranslateLanguages.remove(tab.id)
                    TranslationManager.restoreOriginal(tab.webView)
                }
            }
        )
        sheet.setOnDismissListener {
            if (currentMenuSheet == sheet) {
                currentMenuSheet = null
            }
            restoreNavTabAfterOverlay()
        }
        currentMenuSheet = sheet
        sheet.show()
    }

    private fun showQrCodeSheet() {
        if (currentQrCodeSheet?.isShowing == true) {
            currentQrCodeSheet?.dismiss()
            currentQrCodeSheet = null
            return
        }
        closeAllOverlays()
        val activeTab = getActiveTab()
        val rawUrl = activeTab?.url?.takeIf { it.isNotBlank() && it != "about:blank" }
            ?: currentUrlState.value.takeIf { it.isNotBlank() && it != "about:blank" }
            ?: ""

        currentBottomNavTab.intValue = 3
        val sheet = QrCodeBottomSheet(
            context = this,
            url = rawUrl,
            pageTitle = activeTab?.title,
            onShare = {
                shareCurrentUrl()
            }
        )
        sheet.setOnDismissListener {
            if (currentQrCodeSheet == sheet) {
                currentQrCodeSheet = null
            }
            restoreNavTabAfterOverlay()
        }
        currentQrCodeSheet = sheet
        sheet.show()
    }

    private fun toggleReaderMode() {
        val tab = getActiveTab() ?: return
        if (tab.isReaderMode) {
            exitReaderMode(tab)
        } else {
            enterReaderMode(tab)
        }
    }

    private fun enterReaderMode(tab: WebTab) {
        val currentUrl = tab.url.takeIf { it.isNotBlank() && it != "about:blank" } ?: currentUrlState.value
        if (currentUrl.isBlank() || currentUrl == "about:blank") {
            ToastUtil.show(this, "No article to display in Reader Mode", Toast.LENGTH_SHORT)
            return
        }

        tab.originalUrlBeforeReader = currentUrl
        clearSearchFocusAndHideKeyboard()
        ToastUtil.show(this, "Loading Reader Mode...", Toast.LENGTH_SHORT)

        val isDark = isNightModeActive()
        tab.webView.evaluateJavascript(ReaderModeManager.getExtractionScript()) { resultJson ->
            val article = ReaderModeManager.parseExtractionResult(resultJson ?: "")
            if (article != null && article.contentHtml.isNotBlank()) {
                tab.isReaderMode = true
                // Disable JavaScript strictly while displaying extracted Reader Mode HTML
                tab.webView.settings.javaScriptEnabled = false
                val readerHtml = ReaderModeManager.generateReaderHtml(article, isDark)
                tab.webView.loadDataWithBaseURL(
                    tab.originalUrlBeforeReader,
                    readerHtml,
                    "text/html",
                    "UTF-8",
                    null
                )
            } else {
                ToastUtil.show(this, "Could not extract article for Reader Mode", Toast.LENGTH_SHORT)
            }
        }
    }

    private fun exitReaderMode(tab: WebTab?) {
        if (tab == null) return
        tab.isReaderMode = false
        tab.webView.settings.javaScriptEnabled = SiteConfigManager.isJavaScriptEnabled(this)
        val originalUrl = tab.originalUrlBeforeReader
        tab.originalUrlBeforeReader = null
        if (!originalUrl.isNullOrBlank() && originalUrl != "about:blank") {
            loadUrlWithPrivacyHeaders(tab.webView, originalUrl)
        } else {
            tab.webView.reload()
        }
    }

    private fun printCurrentPage() {
        val activeTab = getActiveTab()
        val url = activeTab?.url ?: currentUrlState.value
        if (activeTab == null || url.isBlank() || url == "about:blank") {
            ToastUtil.show(this, "No web page to print", Toast.LENGTH_SHORT)
            return
        }

        try {
            val pageTitle = activeTab.title.takeIf { it.isNotBlank() && it != "Blank page" && it != "Incognito" }
                ?: Uri.parse(url).host?.takeIf { !it.isNullOrBlank() }
                ?: "Document"

            val jobName = "${getString(R.string.app_name)} - $pageTitle"
            WebViewPrintHelper.printWebView(
                activity = this,
                webView = activeTab.webView,
                jobName = jobName,
                overlaysToHide = listOf(homeScreenOverlay, taskBarView)
            )
        } catch (e: Exception) {
            ToastUtil.show(this, "Failed to print: ${e.localizedMessage}", Toast.LENGTH_SHORT)
        }
    }

    private fun saveCurrentPage() {
        val activeTab = getActiveTab()
        val url = activeTab?.url ?: currentUrlState.value
        if (activeTab == null || url.isBlank() || url == "about:blank") {
            ToastUtil.show(this, "No web page to save", Toast.LENGTH_SHORT)
            return
        }

        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingSavePageAction = { saveCurrentPage() }
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }

        val pageTitle = activeTab.title.takeIf { it.isNotBlank() && it != "Blank page" && it != "Incognito" }
            ?: Uri.parse(url).host?.takeIf { !it.isNullOrBlank() }
            ?: "page"

        val sanitizedTitle = pageTitle.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(50)
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val baseFileName = "${sanitizedTitle}_$timeStamp.html"
        val isIncogTab = activeTab.isIncognito

        ToastUtil.show(this, "Saving page...", Toast.LENGTH_SHORT)

        PageSaver.saveWebViewAsCompleteHtml(
            context = this,
            webView = activeTab.webView,
            pageUrl = url,
            sanitizedTitle = sanitizedTitle,
            fileName = baseFileName,
            isIncognito = isIncogTab
        ) { success, _ ->
            if (isFinishing || isDestroyed) return@saveWebViewAsCompleteHtml
            if (success) {
                ToastUtil.show(this@MainActivity, "Page saved: $baseFileName", Toast.LENGTH_SHORT)
            } else {
                ToastUtil.show(this@MainActivity, "Failed to save page", Toast.LENGTH_SHORT)
            }
        }
    }

    private fun shareCurrentUrl() {
        val activeTab = getActiveTab()
        val url = activeTab?.url?.takeIf { it.isNotBlank() && it != "about:blank" }
            ?: currentUrlState.value.takeIf { it.isNotBlank() && it != "about:blank" }

        if (url.isNullOrBlank()) {
            ToastUtil.show(this, "No URL to share", Toast.LENGTH_SHORT)
            return
        }

        val pageTitle = activeTab?.title?.takeIf { it.isNotBlank() && it != "Blank page" && it != "Incognito" } ?: url
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, url)
            putExtra(Intent.EXTRA_SUBJECT, pageTitle)
            putExtra(Intent.EXTRA_TITLE, pageTitle)
        }
        val shareIntent = Intent.createChooser(sendIntent, "Share link")
        startActivity(shareIntent)
    }

    private fun applyPageZoomToWebView(webView: WebView, zoomPercent: Int) {
        val clamped = zoomPercent.coerceIn(50, 300)
        val script = if (clamped == 100) {
            "(function(){ if (document.documentElement) { document.documentElement.style.zoom = ''; } })();"
        } else {
            val factor = String.format(Locale.US, "%.2f", clamped / 100.0)
            "(function(){ if (document.documentElement) { document.documentElement.style.zoom = '$factor'; } })();"
        }
        webView.post {
            webView.evaluateJavascript(script, null)
        }
    }

    private fun addCurrentPageToHomeScreen() {
        val activeTab = getActiveTab()
        val url = activeTab?.url ?: currentUrlState.value
        if (url.isBlank() || url == "about:blank") {
            ToastUtil.show(this, "No web page to add to home screen", Toast.LENGTH_SHORT)
            return
        }

        val pageTitle = activeTab?.title?.takeIf { it.isNotBlank() && it != "Blank page" && it != "Incognito" }
            ?: try { Uri.parse(url).host?.takeIf { !it.isNullOrBlank() } } catch (_: Exception) { null }
            ?: "Shortcut"

        val shortcutIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            setClass(this@MainActivity, MainActivity::class.java)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val initialFavicon = activeTab?.favicon
        val launchShortcutFetch: (List<String>, String?) -> Unit = { candidateUrls, manifestUrl ->
            FaviconManager.fetchHighResShortcutIconAsync(
                context = this,
                url = url,
                fallbackFavicon = initialFavicon,
                title = pageTitle,
                candidateIconUrls = candidateUrls,
                manifestUrl = manifestUrl
            ) { adaptiveBmp ->
                if (isFinishing || isDestroyed) return@fetchHighResShortcutIconAsync

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val shortcutManager = getSystemService(android.content.pm.ShortcutManager::class.java)
                    if (shortcutManager != null && shortcutManager.isRequestPinShortcutSupported) {
                        val icon = android.graphics.drawable.Icon.createWithAdaptiveBitmap(adaptiveBmp)
                        val pinShortcutInfo = android.content.pm.ShortcutInfo.Builder(this, "shortcut_${UUID.randomUUID()}")
                            .setShortLabel(pageTitle.take(20))
                            .setLongLabel(pageTitle)
                            .setIcon(icon)
                            .setIntent(shortcutIntent)
                            .build()

                        shortcutManager.requestPinShortcut(pinShortcutInfo, null)
                        ToastUtil.show(this, "Added to home screen: $pageTitle", Toast.LENGTH_SHORT)
                        return@fetchHighResShortcutIconAsync
                    }
                }

                @Suppress("DEPRECATION")
                val addIntent = Intent("com.android.launcher.action.INSTALL_SHORTCUT").apply {
                    putExtra(Intent.EXTRA_SHORTCUT_INTENT, shortcutIntent)
                    putExtra(Intent.EXTRA_SHORTCUT_NAME, pageTitle)
                    putExtra(Intent.EXTRA_SHORTCUT_ICON, android.graphics.Bitmap.createScaledBitmap(adaptiveBmp, 256, 256, true))
                    putExtra("duplicate", false)
                }
                sendBroadcast(addIntent)
                ToastUtil.show(this, "Added to home screen: $pageTitle", Toast.LENGTH_SHORT)
            }
        }

        val webView = activeTab?.webView
        if (webView == null) {
            launchShortcutFetch(emptyList(), null)
            return
        }

        val iconDiscoveryJs = """
            (function(){
                try {
                    var icons = [];
                    var links = document.querySelectorAll('link[rel]');
                    var manifest = '';
                    for (var i = 0; i < links.length; i++) {
                        var el = links[i];
                        var rel = (el.getAttribute('rel') || '').toLowerCase();
                        var href = el.getAttribute('href');
                        if (!href) continue;
                        var abs = '';
                        try { abs = new URL(href, document.baseURI).href; } catch (e) { continue; }
                        if (rel.indexOf('manifest') !== -1 && !manifest) {
                            manifest = abs;
                        } else if (rel.indexOf('apple-touch-icon') !== -1 || rel.indexOf('icon') !== -1 || rel.indexOf('fluid-icon') !== -1) {
                            var sizes = (el.getAttribute('sizes') || '').toLowerCase();
                            var score = 0;
                            if (rel.indexOf('apple-touch-icon') !== -1) score += 1000;
                            if (abs.toLowerCase().indexOf('.png') !== -1 || abs.toLowerCase().indexOf('.webp') !== -1) score += 200;
                            if (sizes === 'any') score += 500;
                            var m = sizes.match(/(\d+)\s*x\s*\d+/);
                            if (m) score += parseInt(m[1], 10);
                            icons.push({ url: abs, score: score });
                        }
                    }
                    icons.sort(function(a, b) { return b.score - a.score; });
                    var seen = {};
                    var out = [];
                    for (var j = 0; j < icons.length && out.length < 8; j++) {
                        if (!seen[icons[j].url]) { seen[icons[j].url] = true; out.push(icons[j].url); }
                    }
                    return JSON.stringify({ icons: out, manifest: manifest });
                } catch (e) {
                    return JSON.stringify({ icons: [], manifest: '' });
                }
            })();
        """.trimIndent()

        webView.evaluateJavascript(iconDiscoveryJs) { raw ->
            val candidates = mutableListOf<String>()
            var manifest: String? = null
            if (!raw.isNullOrBlank() && raw != "null") {
                runCatching {
                    val str = org.json.JSONTokener(raw).nextValue() as? String ?: ""
                    val obj = org.json.JSONObject(str)
                    val arr = obj.optJSONArray("icons")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            arr.optString(i).takeIf { it.isNotBlank() }?.let { candidates.add(it) }
                        }
                    }
                    manifest = obj.optString("manifest").takeIf { it.isNotBlank() }
                }
            }
            launchShortcutFetch(candidates, manifest)
        }
    }

    private fun openCurrentUrlInExternalApp() {
        val activeTab = getActiveTab()
        val url = activeTab?.url ?: currentUrlState.value
        if (url.isBlank() || url == "about:blank") {
            ToastUtil.show(this, "No page to open", Toast.LENGTH_SHORT)
            return
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            val chooser = Intent.createChooser(intent, "Open with...")
            startActivity(chooser)
        } catch (e: Exception) {
            ToastUtil.show(this, "No application found to open link", Toast.LENGTH_SHORT)
        }
    }

    private fun showLinkContextMenu(
        targetUrl: String?,
        linkText: String?,
        imageUrl: String?
    ) {
        val activeTab = getActiveTab()
        val currentIsIncog = activeTab?.isIncognito == true
        val sheet = LinkContextMenuBottomSheet(
            context = this,
            targetUrl = targetUrl,
            linkText = linkText,
            imageUrl = imageUrl,
            onOpenInNewTab = { url ->
                clearSearchFocusAndHideKeyboard()
                createNewTab(url = url, isIncognito = currentIsIncog, switchToTab = true)
                showBrowsingScreen()
            },
            onOpenInIncognito = { url ->
                clearSearchFocusAndHideKeyboard()
                createNewTab(url = url, isIncognito = true, switchToTab = true)
                showBrowsingScreen()
            },
            onOpenInBackground = { url ->
                createNewTab(url = url, isIncognito = currentIsIncog, switchToTab = false)
                tabPulseTokenState.longValue = System.currentTimeMillis()
                ToastUtil.show(this, R.string.tab_opened_in_background, Toast.LENGTH_SHORT)
            },
            onPreviewPage = { url ->
                showPagePreview(url)
            },
            onCopyLinkAddress = { url ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("Link Address", url))
                ToastUtil.show(this, R.string.link_copied_toast, Toast.LENGTH_SHORT)
            },
            onCopyLinkText = { text ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("Link Text", text))
                ToastUtil.show(this, R.string.link_text_copied_toast, Toast.LENGTH_SHORT)
            },
            onShareLink = { url ->
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, url)
                    if (!linkText.isNullOrBlank()) {
                        putExtra(Intent.EXTRA_SUBJECT, linkText)
                    }
                }
                startActivity(Intent.createChooser(sendIntent, getString(R.string.share_link)))
            },
            onOpenInReadingMode = { url ->
                clearSearchFocusAndHideKeyboard()
                createNewTab(url = url, isIncognito = currentIsIncog, switchToTab = true, pendingReaderMode = true)
                showBrowsingScreen()
            },
            onOpenImageInNewTab = { imgUrl ->
                clearSearchFocusAndHideKeyboard()
                createNewTab(url = imgUrl, isIncognito = currentIsIncog, switchToTab = true)
                showBrowsingScreen()
            },
            onDownloadImage = { imgUrl ->
                val currentTab = tabs.find { it.id == activeTabId }
                val userAgent = currentTab?.webView?.settings?.userAgentString
                val currentUrl = currentTab?.webView?.url
                val guessName = android.webkit.URLUtil.guessFileName(imgUrl, null, "image/*")
                val item = DownloadsManager.addDownload(
                    context = this,
                    url = imgUrl,
                    customFileName = guessName,
                    userAgent = userAgent,
                    mimeType = "image/*",
                    referer = currentUrl,
                    isIncognito = currentIsIncog
                )
                if (item != null && !imgUrl.startsWith("data:", ignoreCase = true)) {
                    ToastUtil.show(this, "Download started: ${item.fileName}", Toast.LENGTH_SHORT)
                }
            },
            onCopyImageAddress = { imgUrl ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("Image Address", imgUrl))
                ToastUtil.show(this, R.string.image_link_copied_toast, Toast.LENGTH_SHORT)
            },
            onShareImage = { imgUrl ->
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, imgUrl)
                }
                startActivity(Intent.createChooser(sendIntent, getString(R.string.share_image)))
            }
        )
        sheet.show()
    }

    private fun showPagePreview(url: String) {
        val activeTab = getActiveTab()
        val isIncog = activeTab?.isIncognito == true
        val isDark = isNightModeActive()
        val previewSheet = PagePreviewBottomSheet(
            context = this,
            previewUrl = url,
            isIncognito = isIncog,
            isDarkTheme = isDark,
            onOpenInTab = { finalUrl ->
                createNewTab(url = finalUrl, isIncognito = isIncog, switchToTab = true)
                showBrowsingScreen()
            },
            onShare = { shareUrl ->
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, shareUrl)
                }
                startActivity(Intent.createChooser(sendIntent, getString(R.string.share)))
            }
        )
        previewSheet.show()
    }

    private fun toggleOrientation(enableLandscape: Boolean) {
        isLandscapeForced = enableLandscape
        requestedOrientation = if (enableLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    private fun isNightModeActive(): Boolean {
        val activeTab = getActiveTab()
        if (activeTab?.isIncognito == true || ThemeManager.isIncognitoActive) {
            return true
        }
        val isSystemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        return ThemeManager.isDark(isSystemDark)
    }

    private fun applyNightModeToWebView(webView: WebView, isDark: Boolean) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, isDark)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            webView.settings.isAlgorithmicDarkeningAllowed = isDark
        }
    }

    private fun updateAllTabsNightMode(isDark: Boolean = isNightModeActive()) {
        for (tab in tabs) {
            val tabDark = if (tab.isIncognito) true else isDark
            applyNightModeToWebView(tab.webView, tabDark)
            if (tab.isReaderMode) {
                tab.webView.evaluateJavascript(
                    "document.body.className = '${if (tabDark) "dark" else "light"}';",
                    null
                )
            }
        }
    }

    private fun showClearDataDialog() {
        ClearDataDialog(this) { selectedOptions ->
            performClearData(selectedOptions)
        }.show()
    }

    private fun performClearData(selectedOptions: Set<String>, showToast: Boolean = true) {
        if (selectedOptions.contains("cache")) {
            for (tab in tabs) {
                tab.webView.clearCache(true)
            }
            try {
                cacheDir?.deleteRecursively()
            } catch (e: Exception) {
                // ignore
            }
        }

        if (selectedOptions.contains("form_data")) {
            for (tab in tabs) {
                tab.webView.clearFormData()
            }
        }

        if (selectedOptions.contains("history")) {
            for (tab in tabs) {
                tab.webView.clearHistory()
            }
            HistoryManager.clearHistory(this)
        }

        if (selectedOptions.contains("closed_tabs")) {
            TabSessionManager.clearClosedTabs(this)
        }

        if (selectedOptions.contains("open_tabs")) {
            closeAllOpenTabsForClearData(showHome = !isFinishing && !isDestroyed)
        }

        if (selectedOptions.contains("web_storage")) {
            android.webkit.WebStorage.getInstance().deleteAllData()
            android.webkit.GeolocationPermissions.getInstance().clearAll()
        }

        if (selectedOptions.contains("cookies")) {
            android.webkit.CookieManager.getInstance().removeAllCookies(null)
            android.webkit.CookieManager.getInstance().flush()
        }

        if (selectedOptions.contains("app_cache")) {
            try {
                codeCacheDir?.deleteRecursively()
            } catch (e: Exception) {
                // ignore
            }
        }

        if (showToast) {
            ToastUtil.show(this, "Browser data cleared", Toast.LENGTH_SHORT)
        }
    }

    private fun closeAllOpenTabsForClearData(showHome: Boolean) {
        if (customView != null) {
            hideCustomView()
        }
        val allTabsCopy = tabs.toList()
        tabs.clear()
        tabsListState.clear()
        for (tab in allTabsCopy) {
            destroyTabWebView(tab)
        }
        cleanupIncognitoProfileData()
        HistoryManager.clearIncognitoHistory()
        IncognitoNotificationManager.cancelNotification(this)
        TabSessionManager.clearOpenTabs(this)
        activeTabId = ""
        activeTabIdState.value = ""
        isCurrentTabIncognito.value = false
        ThemeManager.setIncognito(false)
        webContainer.removeAllViews()
        if (showHome) {
            val freshTab = createNewTab(url = "about:blank", title = "Blank page", isIncognito = false, switchToTab = true)
            switchTab(freshTab)
            showHomeScreen()
        }
        updateTabCount()
        updateNavigationHistoryState()
    }

    private fun updateAllTabsUserAgent() {
        for (tab in tabs) {
            UserAgentManager.applyToWebView(this, tab.webView, tab.isDesktopSite)
            refreshDocumentStartScripts(tab.webView, tab.id, tab.isDesktopSite)
        }
    }

    private fun updateAllTabsPrivacySettings() {
        val torBlocksGeo = BuildConfig.HAS_TOR && RenTorManager.isTrafficLockedToTor(this) && RenTorManager.isBlockGeolocation(this)
        val sandboxEnabled = SandboxManager.isSandboxEnabled(this)
        for (tab in tabs) {
            SiteConfigManager.applyToWebView(
                context = this,
                webView = tab.webView,
                isIncognito = tab.isIncognito,
                isSandbox = sandboxEnabled
            )
            tab.webView.settings.apply {
                domStorageEnabled = !tab.isIncognito && !sandboxEnabled
                cacheMode = if (tab.isIncognito || sandboxEnabled) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
                setGeolocationEnabled(!torBlocksGeo && !sandboxEnabled && !tab.isIncognito && SiteConfigManager.getLocationPermission(this@MainActivity) != "block")
                allowFileAccess = !sandboxEnabled && !tab.isIncognito
                allowContentAccess = !tab.isIncognito
                databaseEnabled = !tab.isIncognito && !sandboxEnabled
                if (tab.isReaderMode) {
                    javaScriptEnabled = false
                }
            }
            refreshDocumentStartScripts(tab.webView, tab.id, tab.isDesktopSite, sandboxEnabled)
        }
    }

    private fun createSettingsComposeView(initialScreen: String = "main"): View {
        return ComposeView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setContent {
                CompositionLocalProvider(
                    LocalActivityResultRegistryOwner provides this@MainActivity
                ) {
                    RenTheme {
                        SettingsHost(
                            initialScreen = initialScreen,
                            onClose = {
                                val newSandbox = SandboxManager.isSandboxEnabled(this@MainActivity)
                                if (isSandboxActiveState.value != newSandbox) {
                                    isSandboxActiveState.value = newSandbox
                                    resetSessionForSandbox(newSandbox, purgeBeforeRecreate = true)
                                } else {
                                    updateAllTabsPrivacySettings()
                                }
                                closeSettings()
                            },
                            onClearData = { showClearDataDialog() },
                            onClearDataOptions = { options -> performClearData(options) },
                            onUserAgentChanged = { updateAllTabsUserAgent() }
                        )
                    }
                }
            }
        }
    }

    private fun showOverlayView(view: View) {
        contentOverlayContainer.removeAllViews()
        contentOverlayContainer.addView(view)
        contentOverlayContainer.visibility = View.VISIBLE
        lastWindowInsets?.let { insets ->
            ViewCompat.dispatchApplyWindowInsets(contentOverlayContainer, insets)
            ViewCompat.dispatchApplyWindowInsets(view, insets)
        }
        ViewCompat.requestApplyInsets(contentOverlayContainer)
        ViewCompat.requestApplyInsets(view)
        taskBarView.bringToFront()
    }

    private fun openSettings(initialScreen: String = "main") {
        closeAllOverlays()
        webContainer.isPullToRefreshEnabled = false
        isSettingsOpen = true
        currentBottomNavTab.intValue = 3
        val settingsView = createSettingsComposeView(initialScreen)
        showOverlayView(settingsView)
        taskBarView.visibility = View.GONE
    }

    private fun openUserAgentSettings() {
        openSettings("user_agent")
    }

    private fun openAdBlockingSettings() {
        openSettings("ad_blocking")
    }

    private fun openTorSettings() {
        openSettings("tor")
    }

    private fun createMenuComposeView(
        initialScreen: String = "main",
        triggerUpdate: Boolean = false
    ): View {
        return ComposeView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setContent {
                CompositionLocalProvider(
                    LocalActivityResultRegistryOwner provides this@MainActivity
                ) {
                    RenTheme {
                        MenuHost(
                            onClose = { closeMenu() },
                            onClearData = { showClearDataDialog() },
                            onClearDataOptions = { options -> performClearData(options) },
                            onUserAgentChanged = { updateAllTabsUserAgent() },
                            onTaskBarVisibilityChange = { visible ->
                                taskBarView.visibility = if (visible) View.VISIBLE else View.GONE
                            },
                            initialScreen = initialScreen,
                            initialTriggerUpdate = triggerUpdate
                        )
                    }
                }
            }
        }
    }

    private fun openMenu(
        initialScreen: String = "main",
        triggerUpdate: Boolean = false
    ) {
        closeAllOverlays()
        webContainer.isPullToRefreshEnabled = false
        isMenuOpen = true
        currentBottomNavTab.intValue = 3
        val menuView = createMenuComposeView(
            initialScreen = initialScreen,
            triggerUpdate = triggerUpdate
        )
        showOverlayView(menuView)
    }

    private fun closeMenu() {
        val newSandbox = SandboxManager.isSandboxEnabled(this@MainActivity)
        if (isSandboxActiveState.value != newSandbox) {
            isSandboxActiveState.value = newSandbox
            resetSessionForSandbox(newSandbox, purgeBeforeRecreate = true)
        } else {
            updateAllTabsPrivacySettings()
        }
        isMenuOpen = false
        contentOverlayContainer.removeAllViews()
        contentOverlayContainer.visibility = View.GONE
        taskBarView.visibility = View.VISIBLE
        restoreNavTabAfterOverlay()
    }

    private fun createDownloadsComposeView(): View {
        return ComposeView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setContent {
                RenTheme {
                    DownloadsScreen(
                        onClose = { closeDownloads() },
                        onOpenItem = { item ->
                            val isArchiveDoc = item.fileName.endsWith(".mht", true) ||
                                item.fileName.endsWith(".mhtml", true)
                            val isHtmlFile = item.fileName.endsWith(".html", true) ||
                                item.fileName.endsWith(".htm", true) ||
                                item.fileName.endsWith(".xhtml", true)
                            if (item.filePath.isNotBlank() && isHtmlFile) {
                                closeDownloads()
                                val tab = getActiveTab() ?: createNewTab()
                                tab.url = item.url.ifBlank { item.filePath }
                                tab.title = item.fileName
                                tabCurrentUrls[tab.id] = tab.url
                                currentUrlState.value = tab.url
                                showBrowsingScreen(resetTaskbar = true)
                                PageSaver.openSavedHtmlInWebView(
                                    context = this@MainActivity,
                                    webView = tab.webView,
                                    pathOrUri = item.filePath,
                                    fallbackBaseUrl = item.url
                                ) { loaded ->
                                    if (!loaded && !isFinishing && !isDestroyed) {
                                        ToastUtil.show(this@MainActivity, "Failed to open saved page", Toast.LENGTH_SHORT)
                                    }
                                }
                            } else if (item.filePath.isNotBlank() && isArchiveDoc) {
                                closeDownloads()
                                val target = when {
                                    item.filePath.startsWith("content://") -> item.filePath
                                    item.filePath.startsWith("file://") -> item.filePath
                                    else -> "file://${item.filePath}"
                                }
                                navigateToUrl(target)
                            } else {
                                DownloadsManager.openDownloadedFile(this@MainActivity, item)
                            }
                        }
                    )
                }
            }
        }
    }

    private fun openDownloads() {
        closeAllOverlays()
        webContainer.isPullToRefreshEnabled = false
        isDownloadsOpen = true
        currentBottomNavTab.intValue = 3
        val downloadsView = createDownloadsComposeView()
        showOverlayView(downloadsView)
    }

    private fun closeDownloads() {
        isDownloadsOpen = false
        contentOverlayContainer.removeAllViews()
        contentOverlayContainer.visibility = View.GONE
        restoreNavTabAfterOverlay()
    }

    private fun createBookmarksComposeView(): View {
        return ComposeView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setContent {
                val incognito by isCurrentTabIncognito
                CompositionLocalProvider(
                    LocalActivityResultRegistryOwner provides this@MainActivity
                ) {
                    RenTheme(isIncognito = incognito) {
                        BookmarksScreen(
                            onClose = { closeBookmarks() },
                            onOpenBookmark = { url ->
                                closeBookmarks()
                                navigateToUrl(url)
                            },
                            onOpenInNewTab = { url ->
                                createNewTab(url = url, isIncognito = incognito, switchToTab = false)
                            },
                            isIncognito = incognito
                        )
                    }
                }
            }
        }
    }

    private fun openBookmarks() {
        closeAllOverlays()
        webContainer.isPullToRefreshEnabled = false
        isBookmarksOpen = true
        currentBottomNavTab.intValue = 3
        val bookmarksView = createBookmarksComposeView()
        showOverlayView(bookmarksView)
    }

    private fun closeBookmarks() {
        isBookmarksOpen = false
        contentOverlayContainer.removeAllViews()
        contentOverlayContainer.visibility = View.GONE
        restoreNavTabAfterOverlay()
    }

    private fun closeSettings() {
        isSettingsOpen = false
        contentOverlayContainer.removeAllViews()
        contentOverlayContainer.visibility = View.GONE
        taskBarView.visibility = View.VISIBLE
        restoreNavTabAfterOverlay()
    }

    private fun closeAllOverlays() {
        currentMenuSheet?.dismiss()
        currentMenuSheet = null
        currentQrCodeSheet?.dismiss()
        currentQrCodeSheet = null
        isMenuOpen = false
        isSettingsOpen = false
        isDownloadsOpen = false
        isBookmarksOpen = false
        contentOverlayContainer.removeAllViews()
        contentOverlayContainer.visibility = View.GONE
        taskBarView.visibility = View.VISIBLE
    }

    private fun restoreNavTabAfterOverlay() {
        webContainer.isPullToRefreshEnabled = isBrowsingState.value && !isHistoryVisible && !isTabsGridVisible && !isProfileVisible
        if (isSettingsOpen || isMenuOpen || isDownloadsOpen || isBookmarksOpen || currentMenuSheet?.isShowing == true || currentQrCodeSheet?.isShowing == true) {
            currentBottomNavTab.intValue = 3
        } else if (isHistoryVisible) {
            currentBottomNavTab.intValue = 1
        } else if (isProfileVisible) {
            currentBottomNavTab.intValue = 2
        } else {
            currentBottomNavTab.intValue = 0
        }
    }

    private fun clearSearchFocusAndHideKeyboard() {
        clearSearchFocusTokenState.longValue += 1L
        currentFocus?.clearFocus()
        hideKeyboard()
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        currentFocus?.let {
            imm?.hideSoftInputFromWindow(it.windowToken, 0)
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    @Deprecated("Deprecated in Java", ReplaceWith("onBackPressedDispatcher.onBackPressed()"))
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (customView != null) {
            hideCustomView()
            return
        }

        if (onBackPressedDispatcher.hasEnabledCallbacks()) {
            onBackPressedDispatcher.onBackPressed()
            return
        }

        if (isFindInPageVisibleState.value) {
            closeFindInPage()
            return
        }

        if (isFloatingBubbleState.value) {
            isFloatingBubbleState.value = false
            return
        }

        if (isProfileVisible) {
            val activeTab = getActiveTab()
            if (activeTab?.url == "about:blank" || activeTab?.url.isNullOrEmpty()) {
                showHomeScreen()
            } else {
                showBrowsingScreen()
            }
            return
        }

        if (isTabsGridVisible) {
            val activeTab = getActiveTab()
            if (activeTab?.url == "about:blank" || activeTab?.url.isNullOrEmpty()) {
                showHomeScreen()
            } else {
                showBrowsingScreen()
            }
            return
        }

        if (isHistoryVisible) {
            val activeTab = getActiveTab()
            if (activeTab?.url == "about:blank" || activeTab?.url.isNullOrEmpty()) {
                showHomeScreen()
            } else {
                showBrowsingScreen()
            }
            return
        }

        val activeTab = getActiveTab()
        if (activeTab != null && activeTab.url != "about:blank" && activeTab.webView.canGoBack()) {
            activeTab.webView.goBack()
        } else if (activeTab != null && activeTab.url != "about:blank") {
            activeTab.url = "about:blank"
            activeTab.title = if (activeTab.isIncognito) "Incognito" else "Blank page"
            activeTab.webView.loadUrl("about:blank")
            showHomeScreen()
        } else {
            super.onBackPressed()
        }
    }

    override fun onPause() {
        super.onPause()
        if (customView != null) {
            hideCustomView()
        }
        getActiveTab()?.webView?.onPause()
        TabSessionManager.saveOpenTabsImmediately(this, tabs, activeTabId)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            FaviconManager.trimMemory()
            updateTabRendererPriorities(
                forceWaiveInactive = level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
            )
        }
        if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE
        ) {
            // Release RAM-only WebView caches without touching disk cache, cookies, or open tabs
            runCatching {
                getActiveTab()?.webView?.clearCache(false)
            }
        }
    }

    override fun onDestroy() {
        if (customView != null) {
            hideCustomView()
        }
        ToastUtil.cancelCurrent()
        pendingWebPermissionRequest = null
        pendingWebPermissionResources = emptyArray()
        pendingGeoOrigin = null
        pendingGeoCallback = null
        pendingSavePageAction = null
        fileUploadCallback?.onReceiveValue(null)
        fileUploadCallback = null
        networkCallback?.let { cb ->
            try {
                connectivityManager?.unregisterNetworkCallback(cb)
            } catch (_: Exception) {}
        }
        networkCallback = null
        themePrefsListener?.let {
            getSharedPreferences("links_prefs", Context.MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(it)
        }
        TabSessionManager.saveOpenTabsImmediately(this, tabs, activeTabId)

        // Detach and destroy all WebViews to prevent leaks
        val tabsCopy = tabs.toList()
        tabs.clear()
        tabsListState.clear()
        for (tab in tabsCopy) {
            destroyTabWebView(tab)
        }

        if (isFinishing && !isChangingConfigurations) {
            if (BuildConfig.HAS_TOR) {
                RenTorManager.onFailClosedChanged = null
                RenTorEngine.stop(this)
            }
            torFailClosedDialog?.dismiss()
            torFailClosedDialog = null
            pendingTorTabUrls.clear()
            IncognitoNotificationManager.cancelNotification(this)
            cleanupIncognitoProfileData()
            HistoryManager.clearIncognitoHistory()
            val clearOnExitOptions = ClearDataDialog.getClearOnExitOptions(this)
            if (clearOnExitOptions.isNotEmpty()) {
                performClearData(clearOnExitOptions, showToast = false)
            }
        }
        super.onDestroy()
    }
}
