package com.tkno.ren.util

import android.webkit.WebView

/**
 * Manages per-tab media audio detection and independent WebView volume control
 * (separate from the Android system media volume).
 */
object MediaVolumeManager {

    fun getMonitorAndVolumeScript(targetVolume: Float): String {
        val vol = targetVolume.coerceIn(0f, 1f)
        return """
            (function() {
                try {
                    window.__renTargetVolume = $vol;

                    if (!window.__renOrigVolumeDesc) {
                        var desc = Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype, 'volume');
                        if (desc && desc.get && desc.set) {
                            window.__renOrigVolumeDesc = desc;
                            Object.defineProperty(HTMLMediaElement.prototype, 'volume', {
                                configurable: true,
                                enumerable: true,
                                get: function() {
                                    var actual = desc.get.call(this);
                                    var target = (typeof window.__renTargetVolume === 'number') ? window.__renTargetVolume : 1.0;
                                    if (this.__renSiteVolume !== undefined) return this.__renSiteVolume;
                                    return target > 0 ? Math.min(1, actual / target) : 0;
                                },
                                set: function(v) {
                                    var clamped = Math.max(0, Math.min(1, Number(v)));
                                    if (isNaN(clamped)) clamped = 1;
                                    this.__renSiteVolume = clamped;
                                    var target = (typeof window.__renTargetVolume === 'number') ? window.__renTargetVolume : 1.0;
                                    desc.set.call(this, Math.max(0, Math.min(1, clamped * target)));
                                }
                            });
                        }
                    }

                    function applyVolToElement(el) {
                        try {
                            var target = (typeof window.__renTargetVolume === 'number') ? window.__renTargetVolume : 1.0;
                            if (window.__renOrigVolumeDesc) {
                                var siteVol = (el.__renSiteVolume !== undefined) ? el.__renSiteVolume : window.__renOrigVolumeDesc.get.call(el);
                                if (el.__renSiteVolume === undefined) {
                                    el.__renSiteVolume = siteVol;
                                }
                                window.__renOrigVolumeDesc.set.call(el, Math.max(0, Math.min(1, siteVol * target)));
                            } else {
                                el.volume = target;
                            }
                        } catch (_) {}
                    }

                    function elementHasAudio(el) {
                        if (!el || el.paused || el.ended || el.muted || el.readyState < 1) return false;
                        if (el.tagName === 'AUDIO') return true;
                        if (typeof el.audioTracks !== 'undefined' && el.audioTracks !== null) {
                            return el.audioTracks.length > 0;
                        }
                        if (typeof el.mozHasAudio !== 'undefined') {
                            return !!el.mozHasAudio;
                        }
                        if (typeof el.webkitAudioDecodedByteCount !== 'undefined') {
                            if (el.webkitAudioDecodedByteCount > 0) return true;
                            // Give newly started videos a brief grace period before audio bytes decode
                            return el.currentTime < 0.8;
                        }
                        return true;
                    }

                    function checkAllMedia(doc) {
                        var hasAudio = false;
                        try {
                            var els = doc.querySelectorAll('video, audio');
                            for (var i = 0; i < els.length; i++) {
                                var el = els[i];
                                applyVolToElement(el);
                                attachListeners(el);
                                if (elementHasAudio(el)) {
                                    hasAudio = true;
                                }
                            }
                        } catch (_) {}
                        return hasAudio;
                    }

                    function reportMediaState() {
                        var active = checkAllMedia(document);
                        try {
                            var frames = document.querySelectorAll('iframe');
                            for (var j = 0; j < frames.length; j++) {
                                try {
                                    var fDoc = frames[j].contentDocument;
                                    if (fDoc && checkAllMedia(fDoc)) {
                                        active = true;
                                    }
                                } catch (_) {}
                            }
                        } catch (_) {}

                        if (window.__renLastReportedAudio !== active) {
                            window.__renLastReportedAudio = active;
                            if (window.RenMediaBridge && typeof window.RenMediaBridge.onMediaAudioStateChanged === 'function') {
                                window.RenMediaBridge.onMediaAudioStateChanged(active);
                            }
                        }
                    }

                    function attachListeners(el) {
                        if (el.__renMediaHooked) return;
                        el.__renMediaHooked = true;
                        var events = ['play', 'playing', 'pause', 'ended', 'loadedmetadata', 'volumechange', 'emptied'];
                        for (var k = 0; k < events.length; k++) {
                            el.addEventListener(events[k], reportMediaState, true);
                        }
                        el.addEventListener('timeupdate', function() {
                            if (!el.__renTimeChecked || el.currentTime < 1.5) {
                                el.__renTimeChecked = true;
                                reportMediaState();
                            }
                        }, true);
                    }

                    window.__renApplyVolume = function(newVol) {
                        window.__renTargetVolume = Math.max(0, Math.min(1, Number(newVol)));
                        reportMediaState();
                    };

                    if (!window.__renMediaObserver) {
                        var mediaDebounceTimer = null;
                        var scheduleMediaCheck = function() {
                            if (mediaDebounceTimer) return;
                            mediaDebounceTimer = setTimeout(function() {
                                mediaDebounceTimer = null;
                                reportMediaState();
                            }, 250);
                        };
                        window.__renMediaObserver = new MutationObserver(scheduleMediaCheck);
                        if (document.documentElement) {
                            window.__renMediaObserver.observe(document.documentElement, { childList: true, subtree: true });
                        }
                        setInterval(reportMediaState, 1500);
                    }

                    reportMediaState();
                } catch (_) {}
            })();
        """.trimIndent()
    }

    fun applyVolume(webView: WebView, targetVolume: Float) {
        val vol = targetVolume.coerceIn(0f, 1f)
        val script = """
            (function() {
                if (typeof window.__renApplyVolume === 'function') {
                    window.__renApplyVolume($vol);
                } else {
                    ${getMonitorAndVolumeScript(vol)}
                }
            })();
        """.trimIndent()
        webView.evaluateJavascript(script, null)
    }
}
