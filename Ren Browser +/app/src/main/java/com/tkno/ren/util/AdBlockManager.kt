package com.tkno.ren.util

import android.content.Context
import android.content.SharedPreferences
import com.tkno.ren.BuildConfig
import com.tkno.ren.rentor.RenTorEngine
import com.tkno.ren.rentor.RenTorHttpClient
import com.tkno.ren.rentor.RenTorManager
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Arrays
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class FilterSubscription(
    val id: String,
    var title: String,
    val url: String,
    var filterCount: Int = 0,
    var lastUpdatedTime: Long = 0L,
    var isEnabled: Boolean = true,
    val isCustom: Boolean = false,
    var extraName: String = ""
) {
    fun getFormattedUpdate(): String {
        if (lastUpdatedTime <= 0L) return "Not downloaded yet"
        val diff = System.currentTimeMillis() - lastUpdatedTime
        return when {
            diff < 60_000L -> "updated just now"
            diff < 3600_000L -> {
                val mins = (diff / 60_000L).coerceAtLeast(1)
                "updated $mins minute${if (mins > 1) "s" else ""} ago"
            }
            diff < 86400_000L -> "updated Today"
            diff < 172800_000L -> "updated Yesterday"
            else -> {
                val sdf = SimpleDateFormat("MMM d", Locale.ENGLISH)
                "updated on " + sdf.format(Date(lastUpdatedTime))
            }
        }
    }
}

object AdBlockManager {

    private const val PREFS_NAME = "ren_adblock_prefs"
    private const val KEY_ADBLOCK_ENABLED = "adblock_enabled"
    private const val KEY_ANTI_ADBLOCK_ENABLED = "anti_adblock_enabled"
    private const val KEY_BLOCKED_ADS_COUNT = "blocked_ads_count"
    private const val KEY_SAVED_DATA_BYTES = "saved_data_bytes"
    private const val KEY_CUSTOM_FILTERS_TEXT = "custom_filters_text"
    private const val KEY_UPDATE_INTERVAL = "update_interval"
    private const val KEY_SUBSCRIPTIONS_JSON = "subscriptions_json"
    private const val MAX_SUBSCRIPTION_BYTES = 25 * 1024 * 1024L // 25 MB
    private const val MAX_REDIRECTS = 5
    private const val RULE_CACHE_FILE_NAME = "parsed_rules_v1.bin"
    private const val RULE_CACHE_MAGIC = 0x52454E41 // "RENA"
    private const val RULE_CACHE_VERSION = 1
    private const val MAX_CACHE_BUCKET_ITEMS = 1_500_000
    private const val MAX_CACHE_STRING_BYTES = 65_536
    private val SAFE_SUB_ID_REGEX = Regex("^[a-zA-Z0-9_-]{1,80}$")

    internal class ParsedRuleSet(
        val domains: Array<String> = emptyArray(),
        val exacts: Array<String> = emptyArray(),
        val keywords: Array<String> = emptyArray(),
        val thirdPartyDomains: Array<String> = emptyArray(),
        val thirdPartyKeywords: Array<String> = emptyArray(),
        val exceptionDomains: Array<String> = emptyArray(),
        val exceptionKeywords: Array<String> = emptyArray()
    )

    internal fun sortAndDedupe(items: ArrayList<String>): Array<String> {
        if (items.isEmpty()) return emptyArray()
        items.sort()
        var uniqueCount = 1
        var prev = items[0]
        for (i in 1 until items.size) {
            val cur = items[i]
            if (cur != prev) {
                items[uniqueCount] = cur
                prev = cur
                uniqueCount++
            }
        }
        val result = Array(uniqueCount) { idx -> items[idx] }
        items.clear()
        items.trimToSize()
        return result
    }

    // Default presets with honest initial state (not downloaded yet)
    private val DEFAULT_PRESETS = listOf(
        FilterSubscription(
            id = "easylist",
            title = "EasyList",
            url = "https://easylist.to/easylist/easylist.txt",
            filterCount = 0,
            lastUpdatedTime = 0L,
            isEnabled = true,
            isCustom = false,
            extraName = "Primary ad blocking list"
        ),
        FilterSubscription(
            id = "easyprivacy",
            title = "EasyPrivacy",
            url = "https://easylist.to/easylist/easyprivacy.txt",
            filterCount = 0,
            lastUpdatedTime = 0L,
            isEnabled = true,
            isCustom = false,
            extraName = "Tracking & telemetry protection"
        ),
        FilterSubscription(
            id = "anti_adblock",
            title = "Adblock Warning Removal List",
            url = "https://easylist-downloads.adblockplus.org/antiadblockfilters.txt",
            filterCount = 0,
            lastUpdatedTime = 0L,
            isEnabled = true,
            isCustom = false,
            extraName = "Anti-adblock warnings & popups"
        ),
        FilterSubscription(
            id = "adguard_spyware",
            title = "AdGuard Tracking Protection",
            url = "https://raw.githubusercontent.com/AdguardTeam/FiltersRegistry/master/filters/filter_3_Spyware/filter.txt",
            filterCount = 0,
            lastUpdatedTime = 0L,
            isEnabled = false,
            isCustom = false,
            extraName = "filter_3_Spyware • Tracking & counters"
        ),
        FilterSubscription(
            id = "adguard_trackparam",
            title = "AdGuard URL Tracking Protection",
            url = "https://raw.githubusercontent.com/AdguardTeam/FiltersRegistry/master/filters/filter_7_TrackParam/filter.txt",
            filterCount = 0,
            lastUpdatedTime = 0L,
            isEnabled = true,
            isCustom = false,
            extraName = "filter_7_TrackParam • URL tracking strips"
        ),
        FilterSubscription(
            id = "adguard_experimental",
            title = "AdGuard Experimental",
            url = "https://raw.githubusercontent.com/AdguardTeam/FiltersRegistry/master/filters/filter_1_Experimental/filter.txt",
            filterCount = 0,
            lastUpdatedTime = 0L,
            isEnabled = true,
            isCustom = false,
            extraName = "filter_1_Experimental • Experimental rules"
        ),
        FilterSubscription(
            id = "adguard_dns",
            title = "AdGuard DNS Filter",
            url = "https://adguardteam.github.io/HostlistsRegistry/assets/filter_1.txt",
            filterCount = 0,
            lastUpdatedTime = 0L,
            isEnabled = true,
            isCustom = false,
            extraName = "AdGuard DNS • Host-based blocking"
        )
    )

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun isAdBlockEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_ADBLOCK_ENABLED, true)
    }

    fun setAdBlockEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_ADBLOCK_ENABLED, enabled).apply()
    }

    fun isAntiAdblockEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_ANTI_ADBLOCK_ENABLED, true)
    }

    fun setAntiAdblockEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_ANTI_ADBLOCK_ENABLED, enabled).apply()
    }

    private val BUILTIN_AD_DOMAINS = hashSetOf(
        "doubleclick.net", "googleads.g.doubleclick.net", "pagead2.googlesyndication.com",
        "adservice.google.com", "googlesyndication.com", "adclick.g.doubleclick.net",
        "partnerad.l.doubleclick.net", "securepubads.g.doubleclick.net", "tpc.googlesyndication.com",
        "criteo.com", "criteo.net", "outbrain.com", "taboola.com", "adnxs.com", "appnexus.com",
        "rubiconproject.com", "amazon-adsystem.com", "aax.amazon-adsystem.com",
        "popads.net", "popcash.net", "propellerads.com", "adsterra.com", "adform.net",
        "casalemedia.com", "openx.net", "inmobi.com", "moatads.com", "adcolony.com",
        "unityads.unity3d.com", "applovin.com", "ironsrc.com", "vungle.com", "chartboost.com",
        "fyber.com", "admob.com", "advertising.com", "adroll.com", "bidswitch.net",
        "smartadserver.com", "scorecardresearch.com", "zedo.com", "trafficfactory.biz",
        "exoclick.com", "juicyads.com", "ero-advertising.com", "adtech.de", "exponential.com",
        "yieldmo.com", "sovrn.com", "triplelift.com", "sharethrough.com", "mgid.com",
        "revcontent.com", "adblade.com", "adtrue.com", "adthrive.com", "mediavine.com",
        "monetag.com", "admaven.com", "hilltopads.net", "clickadu.com", "richaudience.com",
        "teads.tv", "smaato.net", "undertone.com", "gumgum.com", "conversantmedia.com",
        "adkernel.com", "contextweb.com", "e-planning.net", "trafficjunky.com", "adsupply.com",
        "adreactor.com", "liveadvert.com", "adtilt.com", "chitika.net", "clicksor.com",
        "adcash.com", "yieldoptimizer.com", "yieldlab.net", "indexexchange.com",
        "media.net", "bidvertiser.com", "infolinks.com", "adpushup.com", "admixer.net",
        "pubmatic.com", "sonobi.com", "quantcount.com", "quantserve.com",
        "google-analytics.com", "ssl.google-analytics.com", "googletagmanager.com",
        "googletagservices.com", "hotjar.com", "mouseflow.com", "clarity.ms"
    )

    private val BUILTIN_AD_KEYWORDS = listOf(
        "/pagead/",
        "/ads/ad_",
        "/adserver/",
        "/adsystem/",
        "/show_ads.js",
        "/show_ads_impl.js",
        "adsbygoogle.js",
        "google_ads.js",
        "/adframe.",
        "/prebid.js",
        "/prebid-",
        "/ad_banner",
        "/ad_refresher",
        "/popads.",
        "/adsterra.",
        "/outbrain.js",
        "/taboola.js"
    )

    fun initAtStartup(context: Context) {
        updateCustomFilterCache(getCustomFilters(context))
        loadActiveRules(context)
    }

    fun isBaitScriptRequest(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        val path = extractPath(lower)
        val filename = path.substringAfterLast('/')

        return filename == "fuckadblock.js" ||
            filename == "blockadblock.js" ||
            filename == "adblock-detector.js" ||
            filename == "detect-adblock.js" ||
            filename == "adblock-checker.js" ||
            filename == "adblocker.js" ||
            filename == "prebid-ads.js" ||
            filename == "ads-prebid.js" ||
            filename == "ads-check.js" ||
            filename == "ad-check.js" ||
            lower.contains("/fuckadblock") ||
            lower.contains("/blockadblock") ||
            lower.contains("/adblock-detector")
    }

    fun getBaitScriptResponse(): String {
        return """
            (function() {
                try {
                    var noop = {
                        check: function() { return true; },
                        on: function(flag, fn) { return this; },
                        onDetected: function() { return this; },
                        onNotDetected: function(fn) { if (typeof fn === 'function') { try { fn(); } catch(e) {} } return this; },
                        setOption: function() { return this; },
                        clearEvent: function() { return this; }
                    };
                    window.BlockAdBlock = function() { return noop; };
                    window.blockAdBlock = noop;
                    window.FuckAdBlock = function() { return noop; };
                    window.fuckAdBlock = noop;
                    window.SnackAdBlock = noop;
                    window.AdBlocker = { isDetected: false };
                } catch(e) {}
            })();
        """.trimIndent()
    }

    fun getCosmeticHidingScript(context: Context): String {
        val includeIntrusive = SiteConfigManager.isIntrusiveAdsBlocked(context)
        return getCosmeticHidingScript(includeIntrusive)
    }

    fun getCosmeticHidingScript(includeIntrusive: Boolean = true): String {
        val extraIntrusiveCss = if (includeIntrusive) {
            ", .popup-ad, .interstitial-ad, .sticky-ad, [class*=\"sticky-ad\"], [id*=\"sticky-ad\"], [class*=\"floating-ad\"], [id*=\"floating-ad\"]"
        } else {
            ""
        }
        return """
            (function() {
                try {
                    var styleId = 'ren-adblock-cosmetic-style';
                    if (!document.getElementById(styleId)) {
                        var style = document.createElement('style');
                        style.id = styleId;
                        style.type = 'text/css';
                        style.innerHTML = 'ins.adsbygoogle, .adsbygoogle, .ad-banner, .ad-container, .ad-box, .advertisement, .ad-slot, .ad-wrapper, [id^="google_ads_"], [id^="div-gpt-ad"], [id^="ad-slot-"], [class*="ad_slot"], [class*="ad-slot"], [class*="ad-banner"], [id*="ad-banner"], [class*="ad-container"], [id*="ad-container"], [class*="ad-wrapper"], [id*="ad-wrapper"], .outbrain_widget, .trc_related_container, .taboola-placeholder, .taboola, .outbrain, #sponsored-posts, .sponsored-content, [data-ad-unit], [data-ad-client], [data-ad-slot], iframe[src*="doubleclick.net"], iframe[src*="googlesyndication.com"], iframe[src*="adnxs.com"], iframe[src*="criteo.com"], iframe[src*="rubiconproject.com"], iframe[src*="amazon-adsystem.com"], iframe[src*="popads.net"], iframe[src*="propellerads.com"], iframe[src*="adsterra.com"], div[class*="adsbox"], div[class*="ad-placement"], div[id*="ad-placement"], div[class*="dfp-ad"], div[id*="dfp-ad"]$extraIntrusiveCss { display: none !important; visibility: hidden !important; height: 0 !important; max-height: 0 !important; width: 0 !important; min-height: 0 !important; margin: 0 !important; padding: 0 !important; border: none !important; pointer-events: none !important; }';
                        (document.head || document.documentElement).appendChild(style);
                    }

                    var removeAdElements = function() {
                        try {
                            var adSelectors = [
                                'ins.adsbygoogle',
                                'iframe[src*="doubleclick"]',
                                'iframe[src*="googlesyndication"]',
                                'iframe[src*="adnxs"]',
                                'iframe[src*="criteo"]',
                                'iframe[src*="amazon-adsystem"]',
                                'iframe[src*="popads"]',
                                'iframe[src*="propeller"]',
                                'iframe[src*="adsterra"]',
                                'div[id^="google_ads_"]',
                                'div[id^="div-gpt-ad"]',
                                'div[class*="ad-placement"]',
                                'div[class*="adsbox"]'
                            ];
                            var els = document.querySelectorAll(adSelectors.join(','));
                            for (var i = 0; i < els.length; i++) {
                                els[i].style.setProperty('display', 'none', 'important');
                                els[i].style.setProperty('visibility', 'hidden', 'important');
                            }
                        } catch(e) {}
                    };

                    if (document.readyState === 'loading') {
                        document.addEventListener('DOMContentLoaded', removeAdElements);
                    } else {
                        removeAdElements();
                    }

                    if (window.MutationObserver && !window.__renAdCosmeticObserver) {
                        var debounceTimer = null;
                        window.__renAdCosmeticObserver = new MutationObserver(function() {
                            if (debounceTimer) return;
                            debounceTimer = setTimeout(function() {
                                debounceTimer = null;
                                removeAdElements();
                            }, 150);
                        });
                        window.__renAdCosmeticObserver.observe(document.documentElement || document.body, { childList: true, subtree: true });
                    }
                } catch(e) {}
            })();
        """.trimIndent()
    }

    fun getAntiAdblockScript(): String {
        return """
            (function() {
                try {
                    var noop = {
                        check: function() { return true; },
                        on: function(flag, fn) { return this; },
                        onDetected: function() { return this; },
                        onNotDetected: function(fn) { if (typeof fn === 'function') { try { fn(); } catch(e) {} } return this; },
                        setOption: function() { return this; },
                        clearEvent: function() { return this; }
                    };
                    window.BlockAdBlock = function() { return noop; };
                    window.blockAdBlock = noop;
                    window.FuckAdBlock = function() { return noop; };
                    window.fuckAdBlock = noop;
                    window.SnackAdBlock = noop;
                    window.AdBlocker = { isDetected: false };

                    var restoreScrollAndCleanModals = function() {
                        try {
                            if (document.documentElement && document.documentElement.style.overflow === 'hidden') {
                                document.documentElement.style.setProperty('overflow', 'auto', 'important');
                            }
                            if (document.body && document.body.style.overflow === 'hidden') {
                                document.body.style.setProperty('overflow', 'auto', 'important');
                            }
                            var selectors = [
                                '#adblock-overlay', '.adblock-overlay',
                                '#adblock-modal', '.adblock-modal',
                                '.adblock-backdrop', '#adblock-backdrop',
                                '#anti-adblock', '.anti-adblock',
                                '#adblock-blocker', '.adblock-blocker',
                                'div[class*="adblock-notice"]',
                                'div[id*="adblock-notice"]',
                                'div[class*="adblock_warning"]',
                                'div[id*="adblock_warning"]',
                                'div[class*="anti-adblock"]',
                                'div[id*="anti-adblock"]',
                                'div[class*="adblock-dialog"]',
                                'div[id*="adblock-dialog"]'
                            ];
                            var found = document.querySelectorAll(selectors.join(','));
                            for (var i = 0; i < found.length; i++) {
                                var el = found[i];
                                if (el && el.parentNode) {
                                    el.style.setProperty('display', 'none', 'important');
                                    el.style.setProperty('visibility', 'hidden', 'important');
                                }
                            }
                        } catch(e) {}
                    };

                    if (document.readyState === 'loading') {
                        document.addEventListener('DOMContentLoaded', restoreScrollAndCleanModals);
                    } else {
                        restoreScrollAndCleanModals();
                    }
                    window.addEventListener('load', restoreScrollAndCleanModals);
                    var cleanInterval = setInterval(restoreScrollAndCleanModals, 1000);
                    setTimeout(function() { clearInterval(cleanInterval); }, 6000);
                } catch(e) {}
            })();
        """.trimIndent()
    }

    private val memoryBlockedCount = AtomicLong(-1L)
    private val memorySavedBytes = AtomicLong(-1L)
    private val lastSaveTime = AtomicLong(0L)

    fun getBlockedStats(context: Context): Pair<Long, Long> {
        val prefs = getPrefs(context)
        if (memoryBlockedCount.get() < 0) {
            val count = prefs.getLong(KEY_BLOCKED_ADS_COUNT, 0L)
            val bytes = prefs.getLong(KEY_SAVED_DATA_BYTES, 0L)
            memoryBlockedCount.compareAndSet(-1L, count)
            memorySavedBytes.compareAndSet(-1L, bytes)
        }
        return Pair(memoryBlockedCount.get(), memorySavedBytes.get())
    }

    fun getFormattedStatsSubtitle(context: Context): String {
        if (!isAdBlockEnabled(context)) {
            return "Disabled"
        }
        val (count, bytes) = getBlockedStats(context)
        val formattedSize = formatDataSize(bytes)
        return "Enabled: $count ads blocked, $formattedSize saved"
    }

    internal fun formatDataSize(bytes: Long): String {
        if (bytes <= 0L) return "0 KB"
        return when {
            bytes >= 1024L * 1024L * 1024L -> {
                val gb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
                String.format(Locale.ENGLISH, "%.2f GB", gb)
            }
            bytes >= 1024L * 1024L -> {
                val mb = bytes.toDouble() / (1024.0 * 1024.0)
                String.format(Locale.ENGLISH, "%.1f MB", mb)
            }
            else -> {
                val kb = (bytes / 1024L).coerceAtLeast(1)
                "$kb KB"
            }
        }
    }

    internal fun estimateBlockedBytes(lowerUrl: String): Long {
        return when {
            lowerUrl.contains(".mp4") || lowerUrl.contains(".m3u8") || lowerUrl.contains(".webm") ||
                lowerUrl.contains("vast") || lowerUrl.contains("vpaid") || lowerUrl.contains("preroll") ||
                lowerUrl.contains("/video") -> 460800L
            lowerUrl.contains(".js") || lowerUrl.contains("analytics") || lowerUrl.contains("gtag") ||
                lowerUrl.contains("fbevents") || lowerUrl.contains("pagead") || lowerUrl.contains("prebid") -> 87040L
            lowerUrl.contains(".png") || lowerUrl.contains(".jpg") || lowerUrl.contains(".jpeg") ||
                lowerUrl.contains(".webp") || lowerUrl.contains(".gif") || lowerUrl.contains("banner") ||
                lowerUrl.contains("creative") -> 66560L
            lowerUrl.contains("pixel") || lowerUrl.contains("beacon") || lowerUrl.contains("collect") ||
                lowerUrl.contains("telemetry") || lowerUrl.contains("metrics") || lowerUrl.contains("ping") -> 4096L
            else -> 32768L
        }
    }

    fun recordBlockedAd(context: Context, estimatedBytes: Long = 32768L) {
        if (memoryBlockedCount.get() < 0) {
            val prefs = getPrefs(context)
            val count = prefs.getLong(KEY_BLOCKED_ADS_COUNT, 0L)
            val bytes = prefs.getLong(KEY_SAVED_DATA_BYTES, 0L)
            memoryBlockedCount.compareAndSet(-1L, count)
            memorySavedBytes.compareAndSet(-1L, bytes)
        }
        memoryBlockedCount.incrementAndGet()
        memorySavedBytes.addAndGet(estimatedBytes)

        val now = System.currentTimeMillis()
        val prev = lastSaveTime.get()
        if (now - prev > 1000L && lastSaveTime.compareAndSet(prev, now)) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    getPrefs(context).edit()
                        .putLong(KEY_BLOCKED_ADS_COUNT, memoryBlockedCount.get())
                        .putLong(KEY_SAVED_DATA_BYTES, memorySavedBytes.get())
                        .apply()
                } catch (_: Exception) {}
            }
        }
    }

    fun resetStats(context: Context) {
        memoryBlockedCount.set(0L)
        memorySavedBytes.set(0L)
        lastSaveTime.set(System.currentTimeMillis())
        getPrefs(context).edit()
            .putLong(KEY_BLOCKED_ADS_COUNT, 0L)
            .putLong(KEY_SAVED_DATA_BYTES, 0L)
            .apply()
    }

    fun getCustomFilters(context: Context): String {
        return getPrefs(context).getString(KEY_CUSTOM_FILTERS_TEXT, "") ?: ""
    }

    fun setCustomFilters(context: Context, text: String) {
        getPrefs(context).edit().putString(KEY_CUSTOM_FILTERS_TEXT, text).apply()
        updateCustomFilterCache(text)
    }

    fun getUpdateInterval(context: Context): String {
        return getPrefs(context).getString(KEY_UPDATE_INTERVAL, "Never") ?: "Never"
    }

    fun setUpdateInterval(context: Context, interval: String) {
        getPrefs(context).edit().putString(KEY_UPDATE_INTERVAL, interval).apply()
    }

    fun getSubscriptions(context: Context): List<FilterSubscription> {
        val jsonStr = getPrefs(context).getString(KEY_SUBSCRIPTIONS_JSON, null)
        if (jsonStr.isNullOrEmpty()) {
            saveSubscriptions(context, DEFAULT_PRESETS)
            return DEFAULT_PRESETS.map { it.copy() }
        }

        val list = mutableListOf<FilterSubscription>()
        try {
            val arr = JSONArray(jsonStr)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    FilterSubscription(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        title = obj.optString("title", ""),
                        url = obj.optString("url", ""),
                        filterCount = obj.optInt("filterCount", 0),
                        lastUpdatedTime = obj.optLong("lastUpdatedTime", 0L),
                        isEnabled = obj.optBoolean("isEnabled", true),
                        isCustom = obj.optBoolean("isCustom", false),
                        extraName = obj.optString("extraName", "")
                    )
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
            return DEFAULT_PRESETS.map { it.copy() }
        }

        val presetMap = DEFAULT_PRESETS.associateBy { it.id }
        var hasChanges = list.removeAll { !it.isCustom && it.id == "adguard_base" }
        if (hasChanges) {
            try {
                val legacyFile = File(getRulesDir(context), "sub_adguard_base.txt")
                if (legacyFile.exists()) legacyFile.delete()
            } catch (_: Exception) {}
        }
        for (sub in list) {
            if (!sub.isCustom) {
                presetMap[sub.id]?.let { defaultPreset ->
                    if (sub.title != defaultPreset.title || sub.extraName != defaultPreset.extraName) {
                        sub.title = defaultPreset.title
                        sub.extraName = defaultPreset.extraName
                        hasChanges = true
                    }
                }
            }
        }
        if (hasChanges) {
            saveSubscriptions(context, list)
        }

        return list
    }

    fun saveSubscriptions(context: Context, list: List<FilterSubscription>) {
        val arr = JSONArray()
        for (item in list) {
            val obj = JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("url", item.url)
                put("filterCount", item.filterCount)
                put("lastUpdatedTime", item.lastUpdatedTime)
                put("isEnabled", item.isEnabled)
                put("isCustom", item.isCustom)
                put("extraName", item.extraName)
            }
            arr.put(obj)
        }
        getPrefs(context).edit().putString(KEY_SUBSCRIPTIONS_JSON, arr.toString()).apply()
    }

    @Volatile
    private var subRuleSet = ParsedRuleSet()
    @Volatile
    private var lastLoadedFingerprint: String = ""
    @Volatile
    private var customFilterTextCached: String? = null
    @Volatile
    private var customRuleSet = ParsedRuleSet()
    @Volatile
    private var isRulesLoaded = false

    private val isLoadingRules = AtomicBoolean(false)
    private val pendingReload = AtomicBoolean(false)

    private fun computeSubscriptionsFingerprint(enabledSubs: List<FilterSubscription>, dir: File): String {
        if (enabledSubs.isEmpty()) return "EMPTY"
        return enabledSubs.sortedBy { it.id }.joinToString("|") { sub ->
            val file = resolveRuleFile(dir, sub.id, "txt")
            if (file != null && file.exists()) {
                "${sub.id}:${file.length()}:${file.lastModified()}"
            } else {
                "${sub.id}:-1:-1"
            }
        }
    }

    private fun getRulesDir(context: Context): File {
        val dir = File(context.filesDir, "adblock_rules")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun resolveRuleFile(dir: File, id: String, ext: String = "txt"): File? {
        if (!SAFE_SUB_ID_REGEX.matches(id)) return null
        val file = File(dir, "sub_${id}.$ext")
        return try {
            if (file.canonicalPath.startsWith(dir.canonicalPath + File.separator)) file else null
        } catch (_: Exception) {
            null
        }
    }

    private fun parseRuleLines(lines: Sequence<String>): ParsedRuleSet {
        val domains = ArrayList<String>()
        val exacts = ArrayList<String>()
        val keywords = ArrayList<String>()
        val tpDomains = ArrayList<String>()
        val tpKeywords = ArrayList<String>()
        val excDomains = ArrayList<String>()
        val excKeywords = ArrayList<String>()

        for (line in lines) {
            parseFilterRuleInternal(
                line,
                domains,
                exacts,
                keywords,
                tpDomains,
                tpKeywords,
                excDomains,
                excKeywords
            )
        }
        return ParsedRuleSet(
            domains = sortAndDedupe(domains),
            exacts = sortAndDedupe(exacts),
            keywords = sortAndDedupe(keywords),
            thirdPartyDomains = sortAndDedupe(tpDomains),
            thirdPartyKeywords = sortAndDedupe(tpKeywords),
            exceptionDomains = sortAndDedupe(excDomains),
            exceptionKeywords = sortAndDedupe(excKeywords)
        )
    }

    private fun updateCustomFilterCache(text: String) {
        if (text.isEmpty()) {
            customRuleSet = ParsedRuleSet()
            customFilterTextCached = ""
            return
        }
        customRuleSet = parseRuleLines(text.lineSequence())
        customFilterTextCached = text
    }

    internal fun writeRuleCache(cacheFile: File, fingerprint: String, ruleSet: ParsedRuleSet): Boolean {
        val tempFile = File(cacheFile.parentFile ?: return false, "${cacheFile.name}.tmp")
        return try {
            DataOutputStream(BufferedOutputStream(FileOutputStream(tempFile), 64 * 1024)).use { out ->
                out.writeInt(RULE_CACHE_MAGIC)
                out.writeInt(RULE_CACHE_VERSION)
                writeUtf8Bytes(out, fingerprint)
                writeStringArray(out, ruleSet.domains)
                writeStringArray(out, ruleSet.exacts)
                writeStringArray(out, ruleSet.keywords)
                writeStringArray(out, ruleSet.thirdPartyDomains)
                writeStringArray(out, ruleSet.thirdPartyKeywords)
                writeStringArray(out, ruleSet.exceptionDomains)
                writeStringArray(out, ruleSet.exceptionKeywords)
            }
            if (!tempFile.renameTo(cacheFile)) {
                tempFile.copyTo(cacheFile, overwrite = true)
                tempFile.delete()
            }
            true
        } catch (_: Exception) {
            runCatching { tempFile.delete() }
            false
        }
    }

    internal fun readRuleCache(cacheFile: File, expectedFingerprint: String): ParsedRuleSet? {
        if (!cacheFile.exists() || cacheFile.length() < 12L) return null
        return try {
            DataInputStream(BufferedInputStream(FileInputStream(cacheFile), 64 * 1024)).use { inp ->
                if (inp.readInt() != RULE_CACHE_MAGIC) return null
                if (inp.readInt() != RULE_CACHE_VERSION) return null
                val bufHolder = arrayOf(ByteArray(256))
                val cachedFp = readUtf8Bytes(inp, bufHolder) ?: return null
                if (cachedFp != expectedFingerprint) return null
                val domains = readStringArray(inp, bufHolder) ?: return null
                val exacts = readStringArray(inp, bufHolder) ?: return null
                val keywords = readStringArray(inp, bufHolder) ?: return null
                val tpDomains = readStringArray(inp, bufHolder) ?: return null
                val tpKeywords = readStringArray(inp, bufHolder) ?: return null
                val excDomains = readStringArray(inp, bufHolder) ?: return null
                val excKeywords = readStringArray(inp, bufHolder) ?: return null
                ParsedRuleSet(
                    domains = domains,
                    exacts = exacts,
                    keywords = keywords,
                    thirdPartyDomains = tpDomains,
                    thirdPartyKeywords = tpKeywords,
                    exceptionDomains = excDomains,
                    exceptionKeywords = excKeywords
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun writeUtf8Bytes(out: DataOutputStream, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        out.writeInt(bytes.size)
        out.write(bytes)
    }

    private fun readUtf8Bytes(inp: DataInputStream, bufHolder: Array<ByteArray>): String? {
        val len = inp.readInt()
        if (len < 0 || len > MAX_CACHE_STRING_BYTES) return null
        if (len == 0) return ""
        var buf = bufHolder[0]
        if (buf.size < len) {
            buf = ByteArray(maxOf(len, buf.size * 2).coerceAtMost(MAX_CACHE_STRING_BYTES))
            bufHolder[0] = buf
        }
        inp.readFully(buf, 0, len)
        return String(buf, 0, len, Charsets.UTF_8)
    }

    private fun writeStringArray(out: DataOutputStream, items: Array<String>) {
        out.writeInt(items.size)
        for (item in items) {
            writeUtf8Bytes(out, item)
        }
    }

    private fun readStringArray(inp: DataInputStream, bufHolder: Array<ByteArray>): Array<String>? {
        val count = inp.readInt()
        if (count < 0 || count > MAX_CACHE_BUCKET_ITEMS) return null
        if (count == 0) return emptyArray()
        return Array(count) {
            readUtf8Bytes(inp, bufHolder) ?: return null
        }
    }

    private fun reloadRulesFromDisk(enabledSubs: List<FilterSubscription>, dir: File, force: Boolean = false): Boolean {
        val fingerprint = computeSubscriptionsFingerprint(enabledSubs, dir)
        if (!force && isRulesLoaded && fingerprint == lastLoadedFingerprint) {
            runCatching {
                Log.i("AdBlockManager", "Skipped redundant reload (subscriptions unchanged)")
            }
            return subRuleSet.domains.isNotEmpty() ||
                subRuleSet.keywords.isNotEmpty() ||
                subRuleSet.thirdPartyDomains.isNotEmpty() ||
                subRuleSet.exacts.isNotEmpty() ||
                subRuleSet.exceptionDomains.isNotEmpty()
        }

        val startMs = System.currentTimeMillis()
        val cacheFile = File(dir, RULE_CACHE_FILE_NAME)

        if (fingerprint == "EMPTY") {
            subRuleSet = ParsedRuleSet()
            lastLoadedFingerprint = ""
            isRulesLoaded = true
            runCatching { if (cacheFile.exists()) cacheFile.delete() }
            return false
        }

        if (!force) {
            val cached = readRuleCache(cacheFile, fingerprint)
            if (cached != null) {
                subRuleSet = cached
                lastLoadedFingerprint = fingerprint
                isRulesLoaded = true
                val elapsedMs = System.currentTimeMillis() - startMs
                runCatching {
                    Log.i(
                        "AdBlockManager",
                        "Loaded rules from binary cache in ${elapsedMs}ms (domains=${cached.domains.size}, kw=${cached.keywords.size}, tpDomains=${cached.thirdPartyDomains.size}, tpKw=${cached.thirdPartyKeywords.size}, exc=${cached.exceptionDomains.size + cached.exceptionKeywords.size})"
                    )
                }
                return cached.domains.isNotEmpty() ||
                    cached.keywords.isNotEmpty() ||
                    cached.thirdPartyDomains.isNotEmpty() ||
                    cached.exacts.isNotEmpty() ||
                    cached.exceptionDomains.isNotEmpty()
            }
        }

        val domains = ArrayList<String>()
        val exacts = ArrayList<String>()
        val keywords = ArrayList<String>()
        val tpDomains = ArrayList<String>()
        val tpKeywords = ArrayList<String>()
        val excDomains = ArrayList<String>()
        val excKeywords = ArrayList<String>()
        var hasAnyRuleFile = false

        for (sub in enabledSubs) {
            val file = resolveRuleFile(dir, sub.id, "txt") ?: continue
            if (file.exists() && file.length() > 0) {
                hasAnyRuleFile = true
                try {
                    file.bufferedReader(Charsets.UTF_8, 32 * 1024).useLines { seq ->
                        for (line in seq) {
                            parseFilterRuleInternal(
                                line,
                                domains,
                                exacts,
                                keywords,
                                tpDomains,
                                tpKeywords,
                                excDomains,
                                excKeywords
                            )
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }

        val parsedRuleSet = ParsedRuleSet(
            domains = sortAndDedupe(domains),
            exacts = sortAndDedupe(exacts),
            keywords = sortAndDedupe(keywords),
            thirdPartyDomains = sortAndDedupe(tpDomains),
            thirdPartyKeywords = sortAndDedupe(tpKeywords),
            exceptionDomains = sortAndDedupe(excDomains),
            exceptionKeywords = sortAndDedupe(excKeywords)
        )
        subRuleSet = parsedRuleSet
        lastLoadedFingerprint = if (hasAnyRuleFile) fingerprint else ""
        isRulesLoaded = true
        if (hasAnyRuleFile) {
            writeRuleCache(cacheFile, fingerprint, parsedRuleSet)
        } else {
            runCatching { if (cacheFile.exists()) cacheFile.delete() }
        }
        val elapsedMs = System.currentTimeMillis() - startMs
        if (hasAnyRuleFile) {
            runCatching {
                Log.i(
                    "AdBlockManager",
                    "Loaded rules in ${elapsedMs}ms (domains=${parsedRuleSet.domains.size}, kw=${parsedRuleSet.keywords.size}, tpDomains=${parsedRuleSet.thirdPartyDomains.size}, tpKw=${parsedRuleSet.thirdPartyKeywords.size}, exc=${parsedRuleSet.exceptionDomains.size + parsedRuleSet.exceptionKeywords.size})"
                )
            }
        }
        return hasAnyRuleFile
    }

    fun loadActiveRules(context: Context) {
        val appContext = context.applicationContext
        if (!isLoadingRules.compareAndSet(false, true)) {
            pendingReload.set(true)
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                do {
                    pendingReload.set(false)
                    if (customFilterTextCached == null) {
                        updateCustomFilterCache(getCustomFilters(appContext))
                    }
                    val enabledSubs = getSubscriptions(appContext).filter { it.isEnabled }
                    val dir = getRulesDir(appContext)
                    val hasAnyRuleFile = reloadRulesFromDisk(enabledSubs, dir)

                    if (!hasAnyRuleFile && !(BuildConfig.HAS_TOR && RenTorManager.isWaitingForTor(appContext))) {
                        val primarySubs = enabledSubs.take(3)
                        var anyDownloaded = false
                        val currentList = getSubscriptions(appContext).toMutableList()

                        for (sub in primarySubs) {
                            val count = downloadAndSaveSubscription(appContext, sub)
                            if (count > 0) {
                                anyDownloaded = true
                                val idx = currentList.indexOfFirst { it.id == sub.id }
                                if (idx >= 0) {
                                    currentList[idx].filterCount = count
                                    currentList[idx].lastUpdatedTime = System.currentTimeMillis()
                                }
                            }
                        }
                        if (anyDownloaded) {
                            saveSubscriptions(appContext, currentList)
                            reloadRulesFromDisk(getSubscriptions(appContext).filter { it.isEnabled }, dir)
                        }
                    }
                } while (pendingReload.get())
            } finally {
                isLoadingRules.set(false)
            }
        }
    }

    private fun downloadAndSaveSubscription(context: Context, sub: FilterSubscription): Int {
        val dir = getRulesDir(context)
        val tempFile = resolveRuleFile(dir, sub.id, "tmp") ?: return 0
        val targetFile = resolveRuleFile(dir, sub.id, "txt") ?: return 0
        val useTor = BuildConfig.HAS_TOR && RenTorManager.isTrafficLockedToTor(context)
        if (useTor && (RenTorManager.isWaitingForTor(context) || !RenTorEngine.isConnected)) {
            return 0
        }
        var count = 0
        var currentUrl = sub.url.trim()
        var redirects = 0

        try {
            while (redirects <= MAX_REDIRECTS) {
                val parsed = URL(currentUrl)
                if (!parsed.protocol.equals("https", ignoreCase = true)) {
                    return 0
                }
                if (useTor) {
                    RenTorHttpClient.openGet(
                        url = currentUrl,
                        proxyHost = RenTorManager.getProxyHost(context),
                        proxyPort = RenTorManager.getProxyPort(context),
                        headers = mapOf("User-Agent" to "RenBrowser/1.0 (Android)"),
                        connectTimeoutMs = 15000,
                        readTimeoutMs = 25000
                    ).use { resp ->
                        val code = resp.statusCode
                        if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                            code == HttpURLConnection.HTTP_MOVED_TEMP ||
                            code == HttpURLConnection.HTTP_SEE_OTHER ||
                            code == 307 || code == 308
                        ) {
                            val loc = resp.header("location") ?: return 0
                            val nextUrl = URL(parsed, loc).toString()
                            if (!nextUrl.startsWith("https://", ignoreCase = true)) return 0
                            currentUrl = nextUrl
                            redirects++
                            return@use
                        }
                        if (code !in 200..299) {
                            return 0
                        }
                        val contentLength = resp.header("content-length")?.toLongOrNull() ?: -1L
                        if (contentLength > MAX_SUBSCRIPTION_BYTES) {
                            return 0
                        }
                        var bytesWritten = 0L
                        tempFile.bufferedWriter(Charsets.UTF_8).use { writer ->
                            BufferedReader(InputStreamReader(resp.bodyStream, Charsets.UTF_8)).use { reader ->
                                var line: String?
                                while (reader.readLine().also { line = it } != null) {
                                    val trimmed = line?.trim() ?: continue
                                    bytesWritten += trimmed.length + 1
                                    if (bytesWritten > MAX_SUBSCRIPTION_BYTES) {
                                        throw java.io.IOException("Subscription file exceeded 25 MB limit")
                                    }
                                    if (trimmed.isNotEmpty() && !trimmed.startsWith("!") && !trimmed.startsWith("[")) {
                                        writer.write(trimmed)
                                        writer.newLine()
                                        count++
                                    }
                                }
                            }
                        }
                        if (tempFile.exists() && count > 0) {
                            if (!tempFile.renameTo(targetFile)) {
                                tempFile.copyTo(targetFile, overwrite = true)
                                tempFile.delete()
                            }
                        }
                        return count
                    }
                    continue
                }
                var conn: HttpURLConnection? = null
                try {
                    conn = (parsed.openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10000
                        readTimeout = 15000
                        requestMethod = "GET"
                        instanceFollowRedirects = false
                        setRequestProperty("User-Agent", "RenBrowser/1.0 (Android)")
                    }
                    val code = conn.responseCode
                    if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                        code == HttpURLConnection.HTTP_MOVED_TEMP ||
                        code == HttpURLConnection.HTTP_SEE_OTHER ||
                        code == 307 || code == 308
                    ) {
                        val loc = conn.getHeaderField("Location") ?: return 0
                        val nextUrl = URL(parsed, loc).toString()
                        if (!nextUrl.startsWith("https://", ignoreCase = true)) return 0
                        currentUrl = nextUrl
                        redirects++
                        continue
                    }
                    if (code !in 200..299) {
                        return 0
                    }
                    val contentLength = conn.contentLengthLong
                    if (contentLength > MAX_SUBSCRIPTION_BYTES) {
                        return 0
                    }

                    var bytesWritten = 0L
                    tempFile.bufferedWriter(Charsets.UTF_8).use { writer ->
                        BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                            var line: String?
                            while (reader.readLine().also { line = it } != null) {
                                val trimmed = line?.trim() ?: continue
                                bytesWritten += trimmed.length + 1
                                if (bytesWritten > MAX_SUBSCRIPTION_BYTES) {
                                    throw java.io.IOException("Subscription file exceeded 25 MB limit")
                                }
                                if (trimmed.isNotEmpty() && !trimmed.startsWith("!") && !trimmed.startsWith("[")) {
                                    writer.write(trimmed)
                                    writer.newLine()
                                    count++
                                }
                            }
                        }
                    }
                    if (tempFile.exists() && count > 0) {
                        if (!tempFile.renameTo(targetFile)) {
                            tempFile.copyTo(targetFile, overwrite = true)
                            tempFile.delete()
                        }
                    }
                    return count
                } finally {
                    conn?.disconnect()
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            count = 0
        } finally {
            try { tempFile.delete() } catch (_: Exception) {}
        }
        return count
    }

    fun isValidSubscriptionUrl(url: String): Boolean {
        val clean = url.trim()
        if (clean.isEmpty()) return false
        val lower = clean.lowercase(Locale.ROOT)
        if (lower.startsWith("http://")) return false
        val normalized = if (!lower.startsWith("https://")) {
            if (lower.contains("://")) return false
            "https://$clean"
        } else {
            clean
        }
        return try {
            val u = URL(normalized)
            u.protocol.equals("https", ignoreCase = true) && !u.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    fun addSubscription(
        context: Context,
        url: String,
        title: String? = null,
        onComplete: ((FilterSubscription) -> Unit)? = null
    ): FilterSubscription {
        val list = getSubscriptions(context).toMutableList()
        val cleanUrl = url.trim()
        val lower = cleanUrl.lowercase(Locale.ROOT)
        val normalizedUrl = when {
            lower.startsWith("https://") -> cleanUrl
            lower.startsWith("http://") -> "https://" + cleanUrl.substring(7)
            !lower.contains("://") -> "https://$cleanUrl"
            else -> cleanUrl
        }

        val formattedTitle = if (!title.isNullOrBlank()) {
            title.trim()
        } else {
            if (normalizedUrl.length > 36) {
                val prefix = normalizedUrl.substring(0, 24)
                val lastSlash = normalizedUrl.lastIndexOf('/')
                val suffix = if (lastSlash >= 0) normalizedUrl.substring(lastSlash) else ""
                "$prefix...$suffix"
            } else {
                normalizedUrl
            }
        }

        val newSub = FilterSubscription(
            id = UUID.randomUUID().toString(),
            title = formattedTitle,
            url = normalizedUrl,
            filterCount = 0,
            lastUpdatedTime = 0L,
            isEnabled = true,
            isCustom = true
        )

        list.add(newSub)
        saveSubscriptions(context, list)

        CoroutineScope(Dispatchers.IO).launch {
            val count = downloadAndSaveSubscription(context, newSub)
            if (count > 0) {
                newSub.filterCount = count
                newSub.lastUpdatedTime = System.currentTimeMillis()
                val currentList = getSubscriptions(context).toMutableList()
                val idx = currentList.indexOfFirst { it.id == newSub.id }
                if (idx >= 0) {
                    currentList[idx] = newSub
                    saveSubscriptions(context, currentList)
                }
                loadActiveRules(context)
            }
            withContext(Dispatchers.Main) {
                onComplete?.invoke(newSub)
            }
        }

        return newSub
    }

    fun toggleSubscription(context: Context, id: String, isEnabled: Boolean) {
        val list = getSubscriptions(context).toMutableList()
        val index = list.indexOfFirst { it.id == id }
        if (index >= 0) {
            list[index].isEnabled = isEnabled
            saveSubscriptions(context, list)
            loadActiveRules(context)
        }
    }

    fun deleteSubscription(context: Context, id: String) {
        val list = getSubscriptions(context).filterNot { it.id == id }
        saveSubscriptions(context, list)
        try {
            val dir = getRulesDir(context)
            val targetFile = resolveRuleFile(dir, id, "txt")
            if (targetFile != null && targetFile.exists()) targetFile.delete()
            val cacheFile = File(dir, RULE_CACHE_FILE_NAME)
            if (cacheFile.exists()) cacheFile.delete()
        } catch (_: Exception) {}
        loadActiveRules(context)
    }

    fun updateAllSubscriptions(
        context: Context,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        onComplete: (Boolean) -> Unit = {}
    ) {
        val list = getSubscriptions(context).toMutableList()
        CoroutineScope(Dispatchers.IO).launch {
            val total = list.size
            for (i in list.indices) {
                val item = list[i]
                if (item.isEnabled) {
                    val count = downloadAndSaveSubscription(context, item)
                    if (count > 0) {
                        item.filterCount = count
                        item.lastUpdatedTime = System.currentTimeMillis()
                    }
                }
                withContext(Dispatchers.Main) {
                    onProgress(i + 1, total)
                }
            }
            saveSubscriptions(context, list)
            loadActiveRules(context)
            withContext(Dispatchers.Main) {
                onComplete(true)
            }
        }
    }

    internal fun extractHost(url: String): String {
        return try {
            val uri = java.net.URI(url)
            uri.host?.lowercase(Locale.ROOT) ?: ""
        } catch (_: Exception) {
            try {
                Uri.parse(url).host?.lowercase(Locale.ROOT) ?: ""
            } catch (_: Exception) {
                ""
            }
        }
    }

    internal fun extractPath(url: String): String {
        return try {
            val uri = java.net.URI(url)
            uri.path?.lowercase(Locale.ROOT) ?: url.lowercase(Locale.ROOT)
        } catch (_: Exception) {
            url.lowercase(Locale.ROOT)
        }
    }

    private fun isThirdPartyRequest(requestHost: String, pageHost: String): Boolean {
        if (requestHost.isEmpty() || pageHost.isEmpty()) return false
        if (requestHost == pageHost) return false
        val reqBase = registrableApprox(requestHost)
        val pageBase = registrableApprox(pageHost)
        return reqBase != pageBase
    }

    private fun registrableApprox(host: String): String {
        val parts = host.trimEnd('.').split('.')
        return if (parts.size >= 2) {
            "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
        } else {
            host
        }
    }

    internal fun parseFilterRule(
        rawLine: String,
        outDomains: MutableSet<String>,
        outExacts: MutableSet<String>,
        outKeywords: MutableCollection<String>
    ) {
        parseFilterRuleInternal(
            rawLine,
            outDomains,
            outExacts,
            outKeywords,
            null,
            null,
            null,
            null
        )
    }

    private fun parseFilterRuleInternal(
        rawLine: String,
        outDomains: MutableCollection<String>,
        outExacts: MutableCollection<String>,
        outKeywords: MutableCollection<String>,
        outThirdPartyDomains: MutableCollection<String>?,
        outThirdPartyKeywords: MutableCollection<String>?,
        outExceptionDomains: MutableCollection<String>?,
        outExceptionKeywords: MutableCollection<String>?
    ) {
        val preTrim = rawLine.trim()
        // Fast-path skip comments, metadata, and cosmetic rules before allocating lowercase strings.
        if (preTrim.isEmpty() ||
            preTrim[0] == '!' ||
            preTrim[0] == '[' ||
            preTrim.contains("##") ||
            preTrim.contains("#@#") ||
            preTrim.contains("#?#")
        ) {
            return
        }

        var trimmed = preTrim.lowercase(Locale.ROOT)
        val isException = trimmed.startsWith("@@")
        if (isException) {
            if (outExceptionDomains == null && outExceptionKeywords == null) return
            trimmed = trimmed.substring(2).trim()
            if (trimmed.isEmpty()) return
        }

        var isThirdPartyOnly = false
        val dollarIdx = trimmed.indexOf('$')
        if (dollarIdx >= 0) {
            val options = trimmed.substring(dollarIdx + 1)
            if (options.contains("removeparam") ||
                options.contains("badfilter") ||
                options.contains("csp") ||
                options.contains("redirect") ||
                options.contains("replace") ||
                options.contains("hls") ||
                options.contains("jsonprune") ||
                options.contains("cookie") ||
                options.contains("header") ||
                options.contains("stealth") ||
                options.contains("permissions") ||
                options.contains("referrerpolicy") ||
                options.contains("elemhide") ||
                options.contains("generichide") ||
                options.contains("specifichide") ||
                options.contains("document") ||
                options.contains("popup") ||
                options.contains("domain=")
            ) {
                return
            }
            var start = 0
            val optLen = options.length
            while (start <= optLen) {
                val comma = options.indexOf(',', start)
                val end = if (comma < 0) optLen else comma
                var s = start
                var e = end
                while (s < e && options[s] <= ' ') s++
                while (e > s && options[e - 1] <= ' ') e--
                val tokLen = e - s
                when {
                    tokLen == 11 && options.regionMatches(s, "third-party", 0, 11) -> isThirdPartyOnly = true
                    tokLen == 2 && options.regionMatches(s, "3p", 0, 2) -> isThirdPartyOnly = true
                    tokLen == 12 && options.regionMatches(s, "~third-party", 0, 12) -> return
                    tokLen == 11 && options.regionMatches(s, "first-party", 0, 11) -> return
                    tokLen == 2 && options.regionMatches(s, "1p", 0, 2) -> return
                }
                if (comma < 0) break
                start = comma + 1
            }
        }
        val rule = (if (dollarIdx >= 0) trimmed.substring(0, dollarIdx) else trimmed).trim()
        if (rule.isEmpty()) return

        if (rule[0] == '/' && rule[rule.length - 1] == '/' && rule.length > 2) {
            return
        }

        val targetDomains = when {
            isException -> outExceptionDomains ?: return
            isThirdPartyOnly && outThirdPartyDomains != null -> outThirdPartyDomains
            else -> outDomains
        }
        val targetKeywords = when {
            isException -> outExceptionKeywords ?: return
            isThirdPartyOnly && outThirdPartyKeywords != null -> outThirdPartyKeywords
            else -> outKeywords
        }

        if (rule.startsWith("||")) {
            val body = rule.substring(2).trimEnd('^')
            if (body.isEmpty()) return
            var sepIdx = -1
            for (i in body.indices) {
                val c = body[i]
                if (c == '^' || c == '/' || c == '*') {
                    sepIdx = i
                    break
                }
            }
            if (sepIdx < 0) {
                targetDomains.add(body)
            } else if (sepIdx > 0) {
                val cleanSub = (if (body.indexOf('^') >= 0) body.replace("^", "") else body).trimEnd('*')
                if (cleanSub.length >= 3) targetKeywords.add(cleanSub)
            }
        } else if (rule[0] == '|' && rule[rule.length - 1] == '|' && rule.length > 2 && !isException) {
            outExacts.add(rule.substring(1, rule.length - 1))
        } else {
            val cleanKeyword = (if (rule.indexOf('^') >= 0) rule.replace("^", "") else rule).trim('*')
            if (cleanKeyword.length >= 3) {
                targetKeywords.add(cleanKeyword)
            }
        }
    }

    private fun hostMatchesArray(host: String, sortedDomains: Array<String>): Boolean {
        if (host.isEmpty() || sortedDomains.isEmpty()) return false
        var currentHost = host
        while (currentHost.isNotEmpty()) {
            if (Arrays.binarySearch(sortedDomains, currentHost) >= 0) return true
            val dotIdx = currentHost.indexOf('.')
            if (dotIdx in 0 until currentHost.length - 1) {
                currentHost = currentHost.substring(dotIdx + 1)
            } else {
                break
            }
        }
        return false
    }

    private fun hostMatchesSet(host: String, domainSet: Set<String>): Boolean {
        if (host.isEmpty() || domainSet.isEmpty()) return false
        var currentHost = host
        while (currentHost.isNotEmpty()) {
            if (domainSet.contains(currentHost)) return true
            val dotIdx = currentHost.indexOf('.')
            if (dotIdx in 0 until currentHost.length - 1) {
                currentHost = currentHost.substring(dotIdx + 1)
            } else {
                break
            }
        }
        return false
    }

    private fun matchesException(ruleSet: ParsedRuleSet, host: String, lowerUrl: String): Boolean {
        if (hostMatchesArray(host, ruleSet.exceptionDomains)) return true
        for (kw in ruleSet.exceptionKeywords) {
            if (lowerUrl.contains(kw)) return true
        }
        return false
    }

    private fun matchesBlock(
        ruleSet: ParsedRuleSet,
        host: String,
        lowerUrl: String,
        isThirdParty: Boolean?
    ): Boolean {
        if ((ruleSet.exacts.isNotEmpty() && Arrays.binarySearch(ruleSet.exacts, lowerUrl) >= 0) ||
            hostMatchesArray(host, ruleSet.domains)
        ) {
            return true
        }
        if (isThirdParty != false) {
            if (hostMatchesArray(host, ruleSet.thirdPartyDomains)) return true
            for (kw in ruleSet.thirdPartyKeywords) {
                if (lowerUrl.contains(kw)) return true
            }
        }
        for (kw in ruleSet.keywords) {
            if (lowerUrl.contains(kw)) return true
        }
        return false
    }

    internal fun matchesAnyRule(
        url: String,
        customFiltersText: String = "",
        pageUrl: String? = null
    ): Boolean {
        if (url.startsWith("about:") || url.startsWith("file:") || url.startsWith("chrome:") || url.startsWith("javascript:") || url.startsWith("data:")) {
            return false
        }

        val lowerUrl = url.lowercase(Locale.ROOT)
        val host = extractHost(url)
        val isThirdParty = if (!pageUrl.isNullOrBlank()) {
            isThirdPartyRequest(host, extractHost(pageUrl))
        } else {
            null
        }

        val effectiveCustom = if (customFiltersText.isNotEmpty()) {
            if (customFiltersText == customFilterTextCached) {
                customRuleSet
            } else {
                parseRuleLines(customFiltersText.lineSequence())
            }
        } else {
            null
        }

        // 1. Honor @@ exception rules from custom filters and subscriptions before blocking
        if (effectiveCustom != null && matchesException(effectiveCustom, host, lowerUrl)) {
            return false
        }
        if (matchesException(subRuleSet, host, lowerUrl)) {
            return false
        }

        // 2. Custom filter blocks
        if (effectiveCustom != null && matchesBlock(effectiveCustom, host, lowerUrl, isThirdParty)) {
            return true
        }

        // 3. Built-in fast domains check
        if (hostMatchesSet(host, BUILTIN_AD_DOMAINS)) {
            return true
        }

        // 4. Built-in fast keywords check
        for (kw in BUILTIN_AD_KEYWORDS) {
            if (lowerUrl.contains(kw)) return true
        }

        // 5. Subscriptions check
        return matchesBlock(subRuleSet, host, lowerUrl, isThirdParty)
    }

    fun shouldBlock(context: Context, url: String): Boolean {
        return shouldBlock(context, url, pageUrl = null, recordStats = true)
    }

    fun shouldBlock(
        context: Context,
        url: String,
        pageUrl: String? = null,
        recordStats: Boolean = true
    ): Boolean {
        if (!isAdBlockEnabled(context)) return false
        if (!isRulesLoaded) {
            loadActiveRules(context)
        }
        val customText = customFilterTextCached ?: getCustomFilters(context).also { updateCustomFilterCache(it) }
        if (matchesAnyRule(url, customText, pageUrl)) {
            if (recordStats) {
                recordBlockedAd(context, estimateBlockedBytes(url.lowercase(Locale.ROOT)))
            }
            return true
        }
        return false
    }
}
