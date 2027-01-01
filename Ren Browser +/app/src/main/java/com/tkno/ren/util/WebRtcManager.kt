package com.tkno.ren.util

import android.content.Context
import android.content.SharedPreferences
import com.tkno.ren.BuildConfig
import com.tkno.ren.rentor.RenTorManager

object WebRtcManager {

    private const val PREFS_NAME = "ren_webrtc_prefs"

    // Master switch
    private const val KEY_WEBRTC_BLOCK_ENABLED = "webrtc_block_enabled"

    // Granular protection vectors
    private const val KEY_BLOCK_PEER_CONNECTION = "webrtc_block_peer_connection"
    private const val KEY_PREVENT_IP_LEAKS = "webrtc_prevent_ip_leaks"
    private const val KEY_BLOCK_STUN_TURN = "webrtc_block_stun_turn"
    private const val KEY_BLOCK_DATA_CHANNELS = "webrtc_block_data_channels"
    private const val KEY_RESTRICT_MEDIA_DEVICES = "webrtc_restrict_media_devices"
    private const val KEY_TOR_ISOLATION = "webrtc_tor_isolation"

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    // --- Master Toggle ---

    fun isWebRtcBlockEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_WEBRTC_BLOCK_ENABLED, true)
    }

    fun setWebRtcBlockEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_WEBRTC_BLOCK_ENABLED, enabled).apply()
    }

    // --- Granular Vectors ---

    fun isPeerConnectionBlocked(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_BLOCK_PEER_CONNECTION, true)
    }

    fun setPeerConnectionBlocked(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_BLOCK_PEER_CONNECTION, enabled).apply()
    }

    fun isIpLeakProtectionEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_PREVENT_IP_LEAKS, true)
    }

    fun setIpLeakProtectionEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_PREVENT_IP_LEAKS, enabled).apply()
    }

    fun isStunTurnBlocked(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_BLOCK_STUN_TURN, true)
    }

    fun setStunTurnBlocked(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_BLOCK_STUN_TURN, enabled).apply()
    }

    fun isDataChannelsBlocked(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_BLOCK_DATA_CHANNELS, true)
    }

    fun setDataChannelsBlocked(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_BLOCK_DATA_CHANNELS, enabled).apply()
    }

    fun isMediaDevicesRestricted(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_RESTRICT_MEDIA_DEVICES, true)
    }

    fun setMediaDevicesRestricted(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_RESTRICT_MEDIA_DEVICES, enabled).apply()
    }

    fun isTorIsolationEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_TOR_ISOLATION, true)
    }

    fun setTorIsolationEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_TOR_ISOLATION, enabled).apply()
    }

    /**
     * Generates a JavaScript payload injected into WebViews to neutralize WebRTC IP leaks
     * and restrict/block WebRTC protocols according to configured vectors.
     */
    fun getWebRtcBlockScript(context: Context, forceBlockAll: Boolean = false): String {
        val sandboxForceBlock = SandboxManager.isSandboxEnabled(context) && SandboxManager.isBlockWebRtc(context)
        val torForceBlock = BuildConfig.HAS_TOR && RenTorManager.isTrafficLockedToTor(context) && isTorIsolationEnabled(context)
        val hardBlock = forceBlockAll || sandboxForceBlock || torForceBlock
        if (!hardBlock && !isWebRtcBlockEnabled(context)) {
            return ""
        }

        val blockPeerConn = hardBlock || isPeerConnectionBlocked(context)
        val preventIpLeaks = hardBlock || isIpLeakProtectionEnabled(context)
        val blockStunTurn = hardBlock || isStunTurnBlocked(context)
        val blockDataChannels = hardBlock || isDataChannelsBlocked(context)
        val restrictMedia = hardBlock || isMediaDevicesRestricted(context)

        return """
            (function() {
                'use strict';
                if (window.__ren_webrtc_shield_injected__) return;
                window.__ren_webrtc_shield_injected__ = true;

                var blockPeerConn = $blockPeerConn;
                var preventIpLeaks = $preventIpLeaks;
                var blockStunTurn = $blockStunTurn;
                var blockDataChannels = $blockDataChannels;
                var restrictMedia = $restrictMedia;

                // 1. Complete PeerConnection Blocking
                if (blockPeerConn) {
                    var noopPeerConnection = function() {
                        throw new DOMException('WebRTC RTCPeerConnection is disabled by Ren Privacy Shield', 'NotSupportedError');
                    };
                    try {
                        Object.defineProperty(window, 'RTCPeerConnection', { value: noopPeerConnection, configurable: true, writable: false });
                        Object.defineProperty(window, 'webkitRTCPeerConnection', { value: noopPeerConnection, configurable: true, writable: false });
                        Object.defineProperty(window, 'mozRTCPeerConnection', { value: noopPeerConnection, configurable: true, writable: false });
                        window.RTCSessionDescription = function() {};
                        window.RTCIceCandidate = function() {};
                    } catch (e) {}
                    return;
                }

                // Helper to strip host, srflx, and prflx candidates for both CRLF and LF SDP endings
                var sanitizeSdp = function(sdp) {
                    if (!sdp || typeof sdp !== 'string') return sdp;
                    return sdp.replace(/^a=candidate:.*?\btyp\s+(?:host|srflx|prflx)\b.*?(?:\r?\n|$)/gm, '');
                };

                var isLeakyCandidate = function(candidateStr) {
                    if (!candidateStr) return false;
                    return /\btyp\s+(?:host|srflx|prflx)\b/i.test(candidateStr);
                };

                // 2. Granular Protection: Intercept RTCPeerConnection
                var OriginalPeerConnection = window.RTCPeerConnection || window.webkitRTCPeerConnection || window.mozRTCPeerConnection;
                if (OriginalPeerConnection) {
                    var CustomPeerConnection = function(config, constraints) {
                        var sanitizedConfig = config ? Object.assign({}, config) : {};

                        // Block STUN / TURN Servers if enabled
                        if (blockStunTurn && sanitizedConfig.iceServers) {
                            sanitizedConfig.iceServers = [];
                        }

                        var pc = new OriginalPeerConnection(sanitizedConfig, constraints);

                        // Block Data Channels
                        if (blockDataChannels) {
                            pc.createDataChannel = function() {
                                throw new DOMException('WebRTC Data Channels are blocked', 'NotSupportedError');
                            };
                        }

                        // Prevent IP Leaks by stripping Host/SRFLX/PRFLX candidates from SDP & ICE callbacks
                        if (preventIpLeaks) {
                            var wrapDesc = function(desc) {
                                if (!desc || !desc.sdp) return desc;
                                return { type: desc.type, sdp: sanitizeSdp(desc.sdp) };
                            };

                            var originalCreateOffer = pc.createOffer.bind(pc);
                            pc.createOffer = function(options) {
                                return originalCreateOffer(options).then(wrapDesc);
                            };

                            var originalCreateAnswer = pc.createAnswer.bind(pc);
                            pc.createAnswer = function(options) {
                                return originalCreateAnswer(options).then(wrapDesc);
                            };

                            ['localDescription', 'currentLocalDescription', 'pendingLocalDescription'].forEach(function(prop) {
                                try {
                                    var desc = Object.getOwnPropertyDescriptor(OriginalPeerConnection.prototype, prop);
                                    if (desc && desc.get) {
                                        Object.defineProperty(pc, prop, {
                                            configurable: true,
                                            get: function() { return wrapDesc(desc.get.call(pc)); }
                                        });
                                    }
                                } catch (e) {}
                            });

                            var originalAddEventListener = pc.addEventListener.bind(pc);
                            pc.addEventListener = function(type, listener, options) {
                                if (type === 'icecandidate' && typeof listener === 'function') {
                                    var wrappedListener = function(event) {
                                        if (event && event.candidate && isLeakyCandidate(event.candidate.candidate)) {
                                            return;
                                        }
                                        listener(event);
                                    };
                                    return originalAddEventListener(type, wrappedListener, options);
                                }
                                return originalAddEventListener(type, listener, options);
                            };

                            try {
                                var userOnIceCandidate = null;
                                var iceDesc = Object.getOwnPropertyDescriptor(OriginalPeerConnection.prototype, 'onicecandidate');
                                Object.defineProperty(pc, 'onicecandidate', {
                                    configurable: true,
                                    get: function() { return userOnIceCandidate; },
                                    set: function(fn) {
                                        userOnIceCandidate = fn;
                                        if (iceDesc && iceDesc.set) {
                                            iceDesc.set.call(pc, typeof fn === 'function' ? function(event) {
                                                if (event && event.candidate && isLeakyCandidate(event.candidate.candidate)) {
                                                    return;
                                                }
                                                fn.call(pc, event);
                                            } : fn);
                                        }
                                    }
                                });
                            } catch (e) {}

                            if (pc.getStats) {
                                var origGetStats = pc.getStats.bind(pc);
                                pc.getStats = function() {
                                    return origGetStats().then(function(report) {
                                        var filtered = new Map();
                                        report.forEach(function(stat, key) {
                                            if (stat.type === 'local-candidate' || stat.type === 'remote-candidate' || stat.type === 'candidate-pair') {
                                                return;
                                            }
                                            filtered.set(key, stat);
                                        });
                                        return filtered;
                                    });
                                };
                            }
                        }

                        return pc;
                    };

                    CustomPeerConnection.prototype = OriginalPeerConnection.prototype;
                    try {
                        window.RTCPeerConnection = CustomPeerConnection;
                        window.webkitRTCPeerConnection = CustomPeerConnection;
                        window.mozRTCPeerConnection = CustomPeerConnection;
                    } catch (e) {}
                }

                // 3. Media Devices Protection
                if (restrictMedia && navigator.mediaDevices && navigator.mediaDevices.enumerateDevices) {
                    var origEnumerate = navigator.mediaDevices.enumerateDevices.bind(navigator.mediaDevices);
                    navigator.mediaDevices.enumerateDevices = function() {
                        return origEnumerate().then(function(devices) {
                            return devices.map(function(d) {
                                return {
                                    deviceId: '',
                                    groupId: '',
                                    kind: d.kind,
                                    label: ''
                                };
                            });
                        });
                    };
                }
            })();
        """.trimIndent()
    }
}
