package com.tkno.ren.rentor

import android.content.Context
import java.io.File
import java.io.FileOutputStream

/**
 * Configuration definition for the Ren-Tor Engine.
 */
data class RenTorSettings(
    val socksPort: Int = 9050,
    val controlPort: Int = 9051,
    val dnsPort: Int = 9053,
    val bridgeType: BridgeType = BridgeType.NONE,
    val customBridges: List<String> = emptyList(),
    val preferredExitCountry: String? = null,
    val strictNodes: Boolean = false,
    val isolateDestPort: Boolean = true,
    val isolateDestAddr: Boolean = true,
    val blockGeolocation: Boolean = true
)

/**
 * Configuration provider and torrc generator for the Ren-Tor privacy daemon.
 * Self-contained implementation without external dependencies.
 */
class RenTorConfig(
    private val context: Context,
    val settings: RenTorSettings = RenTorSettings()
) {
    companion object {
        private val COUNTRY_CODE_REGEX = Regex("^[a-z]{2}$")
        private val KNOWN_TRANSPORTS = mapOf(
            "snowflake" to listOf("libsnowflake.so"),
            "obfs4" to listOf("libobfs4.so"),
            "meek_lite" to listOf("libmeek_client.so", "libmeek.so"),
            "webtunnel" to listOf("libwebtunnel.so")
        )

        fun isValidPort(port: Int): Boolean = port in 1..65535

        fun isValidExitCountry(code: String?): Boolean {
            if (code.isNullOrBlank()) return false
            return COUNTRY_CODE_REGEX.matches(code.trim().lowercase())
        }

        fun normalizeExitCountry(code: String?): String? {
            if (code.isNullOrBlank()) return null
            val normalized = code.trim().lowercase()
            return if (COUNTRY_CODE_REGEX.matches(normalized)) normalized else null
        }

        fun isValidBridgeLine(raw: String): Boolean {
            val line = raw.trim()
            if (line.isEmpty() || line.length > 1024) return false
            if (line.startsWith("#")) return false
            // Allow printable ASCII only; reject control chars, CR/LF, and null bytes to prevent torrc injection.
            if (line.any { ch -> ch.code < 0x20 || ch.code > 0x7E }) return false
            val tokens = line.split(Regex("\\s+")).filter { it.isNotEmpty() }
            return tokens.isNotEmpty() && tokens.first().let { first ->
                first.contains(":") || first.lowercase() in KNOWN_TRANSPORTS.keys || first.equals("scramblesuit", ignoreCase = true)
            }
        }

        private fun findTransportBinary(nativeLibDir: String, transportKey: String): File? {
            val candidates = KNOWN_TRANSPORTS[transportKey] ?: return null
            val dir = File(nativeLibDir)
            return candidates.map { File(dir, it) }.firstOrNull { it.isFile && it.canExecute() }
        }

        fun isBridgeTransportAvailable(context: Context, type: BridgeType): Boolean {
            val nativeLibDir = context.applicationInfo.nativeLibraryDir ?: return false
            return when (type) {
                BridgeType.NONE, BridgeType.CUSTOM -> true
                BridgeType.SNOWFLAKE -> findTransportBinary(nativeLibDir, "snowflake") != null
                BridgeType.OBFS4 -> findTransportBinary(nativeLibDir, "obfs4") != null
                BridgeType.MEEK_AZURE -> findTransportBinary(nativeLibDir, "meek_lite") != null
                BridgeType.WEBTUNNEL -> findTransportBinary(nativeLibDir, "webtunnel") != null
            }
        }

        private fun enforceOwnerOnly(file: File, isDirectory: Boolean) {
            try {
                file.setReadable(false, false)
                file.setWritable(false, false)
                file.setReadable(true, true)
                file.setWritable(true, true)
                if (isDirectory) {
                    file.setExecutable(false, false)
                    file.setExecutable(true, true)
                } else {
                    file.setExecutable(false, false)
                }
            } catch (_: Exception) {}
        }
    }

    val torDir: File by lazy {
        File(context.filesDir, "rentor").apply {
            mkdirs()
            enforceOwnerOnly(this, isDirectory = true)
        }
    }

    val dataDir: File by lazy {
        File(torDir, "data").apply {
            mkdirs()
            enforceOwnerOnly(this, isDirectory = true)
        }
    }

    val cookieAuthFile: File by lazy {
        File(dataDir, "control_auth_cookie")
    }

    val torrcFile: File by lazy {
        File(torDir, "torrc")
    }

    /**
     * Extracts GeoIP database files from bundled assets atomically if needed.
     */
    fun extractGeoipFiles(): Pair<File?, File?> {
        return Pair(
            extractAssetIfMissing("geoip"),
            extractAssetIfMissing("geoip6")
        )
    }

    private fun extractAssetIfMissing(assetName: String): File? {
        val target = File(torDir, assetName)
        if (target.isFile && target.length() > 0L) return target
        val tmp = File(torDir, "$assetName.tmp")
        return try {
            context.assets.open(assetName).use { input ->
                FileOutputStream(tmp).use { output ->
                    input.copyTo(output)
                }
            }
            if (tmp.length() <= 0L) {
                tmp.delete()
                return null
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            enforceOwnerOnly(target, isDirectory = false)
            if (target.isFile && target.length() > 0L) target else null
        } catch (_: Exception) {
            runCatching { tmp.delete() }
            null
        }
    }

    /**
     * Generates a strictly validated torrc file based on [settings].
     */
    fun generateTorrc(): File {
        require(isValidPort(settings.socksPort)) { "Invalid SOCKS port: ${settings.socksPort}" }
        require(isValidPort(settings.controlPort)) { "Invalid Control port: ${settings.controlPort}" }
        require(isValidPort(settings.dnsPort)) { "Invalid DNS port: ${settings.dnsPort}" }
        require(
            settings.socksPort != settings.controlPort &&
                settings.socksPort != settings.dnsPort &&
                settings.controlPort != settings.dnsPort
        ) { "Tor SOCKS, Control, and DNS ports must be distinct." }

        val lines = mutableListOf<String>()
        lines.add("# Ren-Tor Generated Configuration")
        lines.add("DataDirectory ${dataDir.absolutePath}")

        val (geoip, geoip6) = extractGeoipFiles()
        if (geoip != null) {
            lines.add("GeoIPFile ${geoip.absolutePath}")
        }
        if (geoip6 != null) {
            lines.add("GeoIPv6File ${geoip6.absolutePath}")
        }

        // SOCKS port with circuit isolation and loopback-only policy
        val isolation = buildString {
            if (settings.isolateDestAddr) append(" IsolateDestAddr")
            if (settings.isolateDestPort) append(" IsolateDestPort")
        }
        lines.add("SocksPort 127.0.0.1:${settings.socksPort}$isolation")
        lines.add("SocksPolicy accept 127.0.0.1")
        lines.add("SocksPolicy reject *")

        // Control Port protected by owner-only cookie authentication
        lines.add("ControlPort 127.0.0.1:${settings.controlPort}")
        lines.add("CookieAuthentication 1")
        lines.add("CookieAuthFile ${cookieAuthFile.absolutePath}")
        lines.add("CookieAuthFileGroupReadable 0")

        // DNS Port (loopback only)
        lines.add("DNSPort 127.0.0.1:${settings.dnsPort}")

        // Auto-cancel dormant mode when browser initializes
        lines.add("DormantCanceledByStartup 1")

        // Enable Network immediately & minimize disk writes
        lines.add("DisableNetwork 0")
        lines.add("AvoidDiskWrites 1")

        // Exit node country constraints (strict 2-letter ISO code validation)
        if (!settings.preferredExitCountry.isNullOrBlank()) {
            val cc = normalizeExitCountry(settings.preferredExitCountry)
                ?: throw IllegalArgumentException("Invalid exit country code: ${settings.preferredExitCountry}")
            lines.add("ExitNodes {$cc}")
            lines.add("StrictNodes ${if (settings.strictNodes) 1 else 0}")
        }

        // Bridge configuration
        val nativeLibDir = context.applicationInfo.nativeLibraryDir.orEmpty()
        when (settings.bridgeType) {
            BridgeType.NONE -> {
                lines.add("UseBridges 0")
            }
            BridgeType.SNOWFLAKE -> {
                val client = findTransportBinary(nativeLibDir, "snowflake")
                    ?: throw IllegalStateException("Snowflake transport binary (libsnowflake.so) is not bundled in this build.")
                lines.add("UseBridges 1")
                lines.add("ClientTransportPlugin snowflake exec ${client.absolutePath}")
                lines.add("Bridge snowflake 192.0.2.3:1 2B280B23E1107BB62ABFC40DDCC816B6D32973E2")
            }
            BridgeType.OBFS4 -> {
                throw IllegalStateException("obfs4 requires custom obfs4 bridge lines. Select Custom Bridge Line and provide valid bridges.")
            }
            BridgeType.MEEK_AZURE -> {
                val client = findTransportBinary(nativeLibDir, "meek_lite")
                    ?: throw IllegalStateException("Meek transport binary is not bundled in this build.")
                lines.add("UseBridges 1")
                lines.add("ClientTransportPlugin meek_lite exec ${client.absolutePath}")
            }
            BridgeType.WEBTUNNEL -> {
                val client = findTransportBinary(nativeLibDir, "webtunnel")
                    ?: throw IllegalStateException("WebTunnel transport binary is not bundled in this build.")
                lines.add("UseBridges 1")
                lines.add("ClientTransportPlugin webtunnel exec ${client.absolutePath}")
            }
            BridgeType.CUSTOM -> {
                if (settings.customBridges.isEmpty()) {
                    lines.add("UseBridges 0")
                } else {
                    val validBridges = settings.customBridges
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                    if (validBridges.any { !isValidBridgeLine(it) }) {
                        throw IllegalArgumentException("One or more custom bridge lines are invalid.")
                    }
                    val neededTransports = validBridges
                        .mapNotNull { it.split(Regex("\\s+")).firstOrNull()?.lowercase() }
                        .filter { it in KNOWN_TRANSPORTS.keys }
                        .distinct()
                    val addedPlugins = mutableListOf<String>()
                    for (transport in neededTransports) {
                        val bin = findTransportBinary(nativeLibDir, transport)
                            ?: throw IllegalStateException("Bridge transport '$transport' binary is not bundled in this build.")
                        addedPlugins.add("ClientTransportPlugin $transport exec ${bin.absolutePath}")
                    }
                    lines.add("UseBridges 1")
                    lines.addAll(addedPlugins)
                    for (bridge in validBridges) {
                        lines.add("Bridge $bridge")
                    }
                }
            }
        }

        val tmp = File(torDir, "torrc.tmp")
        tmp.writeText(lines.joinToString("\n") + "\n", Charsets.UTF_8)
        if (!tmp.renameTo(torrcFile)) {
            tmp.copyTo(torrcFile, overwrite = true)
            tmp.delete()
        }
        enforceOwnerOnly(torrcFile, isDirectory = false)
        return torrcFile
    }
}
