package com.tkno.ren.util

import android.webkit.CookieManager
import android.webkit.WebView

data class LanguageItem(
    val code: String,
    val name: String,
    val nativeName: String,
    val flag: String,
    val isRtl: Boolean = false
)

object TranslationManager {

    val SUPPORTED_LANGUAGES = listOf(
        LanguageItem("ar", "Arabic", "العربية", "🇸🇦", isRtl = true),
        LanguageItem("en", "English", "English", "🇬🇧", isRtl = false),
        LanguageItem("fr", "French", "Français", "🇫🇷", isRtl = false),
        LanguageItem("es", "Spanish", "Español", "🇪🇸", isRtl = false),
        LanguageItem("de", "German", "Deutsch", "🇩🇪", isRtl = false),
        LanguageItem("tr", "Turkish", "Türkçe", "🇹🇷", isRtl = false),
        LanguageItem("ru", "Russian", "Русский", "🇷🇺", isRtl = false),
        LanguageItem("it", "Italian", "Italiano", "🇮🇹", isRtl = false),
        LanguageItem("zh-CN", "Chinese", "中文", "🇨🇳", isRtl = false),
        LanguageItem("ja", "Japanese", "日本語", "🇯🇵", isRtl = false),
        LanguageItem("ko", "Korean", "한국어", "🇰🇷", isRtl = false),
        LanguageItem("pt", "Portuguese", "Português", "🇵🇹", isRtl = false),
        LanguageItem("id", "Indonesian", "Bahasa Indonesia", "🇮🇩", isRtl = false),
        LanguageItem("hi", "Hindi", "हिन्दी", "🇮🇳", isRtl = false),
        LanguageItem("fa", "Persian", "فارسی", "🇮🇷", isRtl = true),
        LanguageItem("ur", "Urdu", "اردو", "🇵🇰", isRtl = true)
    )

    fun translatePage(webView: WebView, targetLang: String, fromPageFinished: Boolean = false) {
        val currentUrl = webView.url ?: return
        if (currentUrl.startsWith("about:") || currentUrl.startsWith("chrome:") || currentUrl.startsWith("file:")) {
            return
        }

        // Strict allowlist validation to prevent JS injection via targetLang
        val langObj = SUPPORTED_LANGUAGES.find { it.code.equals(targetLang.trim(), ignoreCase = true) } ?: return
        val safeLangCode = langObj.code
        val isRtl = langObj.isRtl

        // Respect the user's cookie policy instead of globally enabling cookies
        var cookiesAllowed = false
        try {
            val cookieManager = CookieManager.getInstance()
            cookiesAllowed = cookieManager.acceptCookie()
            if (cookiesAllowed) {
                cookieManager.setCookie(currentUrl, "googtrans=/auto/$safeLangCode; path=/")
                cookieManager.flush()
            }
        } catch (_: Exception) {
            // Ignored
        }

        val script = """
            (function() {
                var targetLang = '$safeLangCode';
                var isRtl = $isRtl;
                var fromPageFinished = $fromPageFinished;
                var cookiesAllowed = $cookiesAllowed;

                var hostname = window.location.hostname || '';
                var prevActive = window.__renActiveTranslateLang || '';
                var existingCombo = document.querySelector('.goog-te-combo');
                var comboActiveVal = existingCombo ? (existingCombo.value || '') : '';
                var isSwitchingLang = (!fromPageFinished) && (
                    (prevActive && prevActive.toLowerCase() !== targetLang.toLowerCase()) ||
                    (comboActiveVal && comboActiveVal.toLowerCase() !== targetLang.toLowerCase())
                );

                // 1. Update googtrans cookie cleanly on host + hostname domain
                if (cookiesAllowed) {
                    var expire = 'Thu, 01 Jan 1970 00:00:00 UTC';
                    var parts = hostname.split('.');
                    if (parts.length > 2) {
                        var parentDomain = '.' + parts.slice(-2).join('.');
                        document.cookie = 'googtrans=; expires=' + expire + '; path=/; domain=' + parentDomain + ';';
                    }
                    document.cookie = 'googtrans=/auto/' + targetLang + '; path=/;';
                    if (hostname) {
                        document.cookie = 'googtrans=/auto/' + targetLang + '; domain=' + hostname + '; path=/;';
                    }
                }

                // Switching from one translated language (e.g. Arabic) to another (e.g. Spanish):
                // Reloading with the fresh googtrans cookie guarantees Google Translate switches 100% cleanly and immediately.
                if (isSwitchingLang && cookiesAllowed) {
                    window.__renActiveTranslateLang = targetLang;
                    window.location.reload();
                    return;
                }

                window.__renActiveTranslateLang = targetLang;

                // 2. Hide Google banner / tooltips / popups without breaking viewport dimensions
                var cleanStyleId = 'ren-translate-clean-style';
                var existingCleanStyle = document.getElementById(cleanStyleId);
                if (!existingCleanStyle) {
                    var style = document.createElement('style');
                    style.id = cleanStyleId;
                    style.innerHTML = 
                        '.goog-te-banner-frame, .skiptranslate, #goog-gt-tt, .goog-te-balloon-frame, .goog-tooltip, .goog-tooltip-skiptranslate { ' +
                        '  display: none !important; visibility: hidden !important; width: 0 !important; height: 0 !important; ' +
                        '  max-width: 0 !important; max-height: 0 !important; position: absolute !important; top: -9999px !important; ' +
                        '  left: -9999px !important; overflow: hidden !important; border: none !important; ' +
                        '} ' +
                        'body { top: 0px !important; position: static !important; } ' +
                        'html, body { -webkit-text-size-adjust: 100% !important; text-size-adjust: 100% !important; } ' +
                        '.goog-text-highlight { background: none !important; box-shadow: none !important; }';
                    (document.head || document.documentElement).appendChild(style);
                }

                // 3. Direction adjustment without layout distortion or zooming (+ Noto Sans Arabic font for Arabic)
                var rtlStyleId = 'ren-translate-rtl-style';
                var notoLinkId = 'ren-translate-noto-font';
                var notoStyleId = 'ren-translate-noto-style';
                var existingRtlStyle = document.getElementById(rtlStyleId);
                var existingNotoLink = document.getElementById(notoLinkId);
                var existingNotoStyle = document.getElementById(notoStyleId);
                if (isRtl) {
                    document.documentElement.setAttribute('dir', 'rtl');
                    document.body.setAttribute('dir', 'rtl');
                    if (!existingRtlStyle) {
                        var rtlStyle = document.createElement('style');
                        rtlStyle.id = rtlStyleId;
                        rtlStyle.innerHTML = 
                            'html[dir="rtl"], body[dir="rtl"] { ' +
                            '  direction: rtl !important; text-align: right !important; ' +
                            '  -webkit-text-size-adjust: 100% !important; text-size-adjust: 100% !important; ' +
                            '}';
                        (document.head || document.documentElement).appendChild(rtlStyle);
                    }
                    if (targetLang.toLowerCase() === 'ar') {
                        if (!existingNotoLink) {
                            var fontLink = document.createElement('link');
                            fontLink.id = notoLinkId;
                            fontLink.rel = 'stylesheet';
                            fontLink.href = 'https://fonts.googleapis.com/css2?family=Noto+Sans+Arabic:wght@400;500;600;700&display=swap';
                            (document.head || document.documentElement).appendChild(fontLink);
                        }
                        if (!existingNotoStyle) {
                            var fontStyle = document.createElement('style');
                            fontStyle.id = notoStyleId;
                            fontStyle.innerHTML =
                                'html[dir="rtl"], body[dir="rtl"], ' +
                                'body[dir="rtl"] *:not(i):not(.fa):not(.fas):not(.far):not(.fab):not([class*="icon"]):not([class*="material-icons"]):not([class*="material-symbols"]):not(code):not(pre):not(kbd) { ' +
                                '  font-family: "Noto Sans Arabic", "Noto Sans", "Noto Naskh Arabic", sans-serif !important; ' +
                                '}';
                            (document.head || document.documentElement).appendChild(fontStyle);
                        }
                    } else {
                        if (existingNotoLink) existingNotoLink.remove();
                        if (existingNotoStyle) existingNotoStyle.remove();
                    }
                } else {
                    document.documentElement.setAttribute('dir', 'ltr');
                    document.body.removeAttribute('dir');
                    if (existingRtlStyle) existingRtlStyle.remove();
                    if (existingNotoLink) existingNotoLink.remove();
                    if (existingNotoStyle) existingNotoStyle.remove();
                }

                // 4. Helper function to apply translation with reliable switching fallback
                function applyTranslationToCombo(combo) {
                    if (!combo) return false;
                    var currentVal = combo.value;
                    if (currentVal && currentVal.toLowerCase() === targetLang.toLowerCase()) {
                        return true;
                    }

                    // Fallback when cookies are disabled: reset first, wait longer, then apply new language
                    if (currentVal && currentVal !== '' && currentVal.toLowerCase() !== targetLang.toLowerCase()) {
                        combo.value = '';
                        combo.dispatchEvent(new Event('change'));
                        setTimeout(function() {
                            combo.value = targetLang;
                            combo.dispatchEvent(new Event('change'));
                        }, 300);
                    } else {
                        combo.value = targetLang;
                        combo.dispatchEvent(new Event('change'));
                    }
                    return true;
                }

                var teCombo = document.querySelector('.goog-te-combo');
                if (applyTranslationToCombo(teCombo)) {
                    return;
                }

                // Fast polling observer until Google Translate combo is mounted
                var attempts = 0;
                var pollInterval = setInterval(function() {
                    attempts++;
                    var c = document.querySelector('.goog-te-combo');
                    if (applyTranslationToCombo(c) || attempts > 60) {
                        clearInterval(pollInterval);
                    }
                }, 25);

                // 5. Mount hidden translate container if missing
                if (!document.getElementById('google-translate-element')) {
                    var div = document.createElement('div');
                    div.id = 'google-translate-element';
                    div.style.display = 'none';
                    (document.body || document.documentElement).appendChild(div);
                }

                // 6. Setup initialization callback with all languages included
                window.googleTranslateElementInit = function() {
                    try {
                        new google.translate.TranslateElement({
                            pageLanguage: 'auto',
                            layout: google.translate.TranslateElement.InlineLayout.SIMPLE,
                            autoDisplay: false
                        }, 'google-translate-element');
                    } catch(e) {}
                    var c = document.querySelector('.goog-te-combo');
                    applyTranslationToCombo(c);
                };

                // 7. Inject Google Translate script if missing
                var scriptId = 'google-translate-script';
                if (!document.getElementById(scriptId)) {
                    var s = document.createElement('script');
                    s.id = scriptId;
                    s.type = 'text/javascript';
                    s.async = true;
                    s.src = 'https://translate.google.com/translate_a/element.js?cb=googleTranslateElementInit';
                    (document.head || document.documentElement).appendChild(s);
                } else {
                    if (typeof window.googleTranslateElementInit === 'function') {
                        window.googleTranslateElementInit();
                    }
                }
            })();
        """.trimIndent()

        webView.post {
            webView.evaluateJavascript(script, null)
        }
    }

    fun restoreOriginal(webView: WebView) {
        val currentUrl = webView.url ?: return
        if (currentUrl.startsWith("about:") || currentUrl.startsWith("chrome:") || currentUrl.startsWith("file:")) {
            return
        }

        try {
            val cookieManager = CookieManager.getInstance()
            cookieManager.setCookie(currentUrl, "googtrans=; expires=Thu, 01 Jan 1970 00:00:00 UTC; path=/")
            cookieManager.flush()
        } catch (e: Exception) {
            // Ignored
        }

        val script = """
            (function() {
                window.__renActiveTranslateLang = '';
                var hostname = window.location.hostname || '';
                var domainParts = hostname.split('.');
                var domain = domainParts.length > 1 ? '.' + domainParts.slice(-2).join('.') : hostname;
                document.cookie = 'googtrans=; expires=Thu, 01 Jan 1970 00:00:00 UTC; path=/;';
                if (hostname) {
                    document.cookie = 'googtrans=; expires=Thu, 01 Jan 1970 00:00:00 UTC; domain=' + hostname + '; path=/;';
                }
                if (domain) {
                    document.cookie = 'googtrans=; expires=Thu, 01 Jan 1970 00:00:00 UTC; domain=' + domain + '; path=/;';
                }

                document.documentElement.removeAttribute('dir');
                if (document.body) document.body.removeAttribute('dir');
                document.documentElement.style.direction = '';
                if (document.body) document.body.style.direction = '';

                var rtlStyle = document.getElementById('ren-translate-rtl-style');
                if (rtlStyle) rtlStyle.remove();
                var notoLink = document.getElementById('ren-translate-noto-font');
                if (notoLink) notoLink.remove();
                var notoStyle = document.getElementById('ren-translate-noto-style');
                if (notoStyle) notoStyle.remove();

                window.location.reload();
            })();
        """.trimIndent()

        webView.post {
            webView.evaluateJavascript(script, null)
        }
    }
}
