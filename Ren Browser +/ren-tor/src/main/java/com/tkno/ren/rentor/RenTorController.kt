package com.tkno.ren.rentor

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Low-level Tor Control Port Client for Ren-Tor Engine.
 * Supports cookie authentication, serialized command execution, and safe input validation.
 */
class RenTorController(
    private val host: String = "127.0.0.1",
    private val port: Int = 9051,
    private val timeoutMs: Int = 3000,
    private val cookieAuthFile: File? = null
) {
    companion object {
        private const val TAG = "RenTorController"
        private const val MAX_COOKIE_BYTES = 256
        private val COUNTRY_CODE_REGEX = Regex("^[a-z]{2}$")

        internal fun isSafeControlCommand(command: String): Boolean {
            if (command.isBlank() || command.length > 2048) return false
            return command.none { it == '\r' || it == '\n' || it == '\u0000' }
        }

        internal fun bytesToHex(bytes: ByteArray): String {
            val hexChars = CharArray(bytes.size * 2)
            val alphabet = "0123456789abcdef"
            for (i in bytes.indices) {
                val v = bytes[i].toInt() and 0xFF
                hexChars[i * 2] = alphabet[v ushr 4]
                hexChars[i * 2 + 1] = alphabet[v and 0x0F]
            }
            return String(hexChars)
        }
    }

    private val commandMutex = Mutex()
    private val socketLock = Any()

    @Volatile
    private var socket: Socket? = null
    @Volatile
    private var reader: BufferedReader? = null
    @Volatile
    private var writer: OutputStreamWriter? = null
    @Volatile
    private var isAuthenticated = false

    private fun readAuthCommand(): String? {
        val cookieFile = cookieAuthFile
        if (cookieFile != null) {
            if (!cookieFile.isFile || !cookieFile.canRead()) {
                Log.w(TAG, "Tor control auth cookie missing or unreadable: ${cookieFile.absolutePath}")
                return null
            }
            val length = cookieFile.length()
            if (length <= 0L || length > MAX_COOKIE_BYTES) {
                Log.w(TAG, "Tor control auth cookie has unexpected size: $length")
                return null
            }
            val cookieBytes = runCatching { cookieFile.readBytes() }.getOrNull() ?: return null
            if (cookieBytes.isEmpty()) return null
            return "AUTHENTICATE ${bytesToHex(cookieBytes)}"
        }
        // Only used when explicitly connecting without a cookie file (e.g., external proxy daemon).
        return "AUTHENTICATE \"\""
    }

    /**
     * Connect and authenticate with the Tor Control daemon.
     */
    suspend fun connect(): Boolean = withContext(Dispatchers.IO) {
        commandMutex.withLock {
            connectLocked()
        }
    }

    private fun connectLocked(): Boolean {
        if (port !in 1..65535) return false
        val authCommand = readAuthCommand() ?: return false
        return try {
            closeLocked()
            val sock = Socket()
            sock.connect(InetSocketAddress(host, port), timeoutMs)
            sock.soTimeout = timeoutMs

            val r = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
            val w = OutputStreamWriter(sock.getOutputStream(), Charsets.UTF_8)

            synchronized(socketLock) {
                socket = sock
                reader = r
                writer = w
            }

            w.write("$authCommand\r\n")
            w.flush()

            val response = r.readLine() ?: ""
            if (response.startsWith("250")) {
                isAuthenticated = true
                Log.d(TAG, "RenTorController authenticated successfully with ControlPort ($port).")
                true
            } else {
                Log.w(TAG, "Tor ControlPort authentication failed: $response")
                closeLocked()
                false
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to connect to RenTor ControlPort at $host:$port: ${e.message}")
            closeLocked()
            false
        }
    }

    /**
     * Sends a validated command to Tor Control Port and returns the response lines.
     */
    suspend fun sendCommand(command: String): List<String> = withContext(Dispatchers.IO) {
        if (!isSafeControlCommand(command)) {
            Log.w(TAG, "Rejected unsafe control command.")
            return@withContext emptyList()
        }

        commandMutex.withLock {
            val activeSocket = synchronized(socketLock) { socket }
            if (!isAuthenticated || activeSocket == null || !activeSocket.isConnected || activeSocket.isClosed) {
                if (!connectLocked()) return@withContext emptyList()
            }

            val responses = mutableListOf<String>()
            try {
                val (w, r) = synchronized(socketLock) { Pair(writer, reader) }
                if (w == null || r == null) return@withContext emptyList()

                w.write("$command\r\n")
                w.flush()

                var inMultiLine = false
                while (true) {
                    val line = r.readLine() ?: break
                    responses.add(line)
                    if (inMultiLine) {
                        if (line == ".") {
                            inMultiLine = false
                            // Wait for the trailing "250 OK" / error status line so the stream stays synchronized.
                        }
                        continue
                    }
                    when {
                        line.startsWith("250+") -> {
                            inMultiLine = true
                        }
                        line.startsWith("250 ") || line.startsWith("4") || line.startsWith("5") -> {
                            break
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error executing control command on RenTor ControlPort", e)
                closeLocked()
            }
            responses
        }
    }

    /**
     * Signals Tor daemon to build new circuits and switch exit IP (NEWNYM).
     */
    suspend fun signalNewnym(): Boolean = withContext(Dispatchers.IO) {
        val result = sendCommand("SIGNAL NEWNYM")
        val success = result.any { it.startsWith("250") }
        if (success) {
            Log.d(TAG, "Ren-Tor Identity renewed successfully (SIGNAL NEWNYM delivered).")
        } else {
            Log.w(TAG, "Ren-Tor SIGNAL NEWNYM failed: $result")
        }
        success
    }

    /**
     * Signals Tor daemon to reload configuration (RELOAD / HUP).
     */
    suspend fun signalReload(): Boolean = withContext(Dispatchers.IO) {
        val result = sendCommand("SIGNAL RELOAD")
        result.any { it.startsWith("250") }
    }

    /**
     * Signals Tor daemon to shutdown cleanly.
     */
    suspend fun signalShutdown(): Boolean = withContext(Dispatchers.IO) {
        val result = sendCommand("SIGNAL SHUTDOWN")
        result.any { it.startsWith("250") }
    }

    /**
     * Queries active circuits from Tor daemon.
     */
    suspend fun getCircuits(): List<RenTorCircuit> = withContext(Dispatchers.IO) {
        val lines = sendCommand("GETINFO circuit-status")
        val circuits = mutableListOf<RenTorCircuit>()

        for (line in lines) {
            if (line.startsWith("250") || line == ".") continue
            val parts = line.split(" ")
            if (parts.size >= 2) {
                val id = parts[0]
                val status = parts[1]
                val path = if (parts.size > 2 && !parts[2].startsWith("PURPOSE")) {
                    parts[2].split(",")
                } else {
                    emptyList()
                }
                circuits.add(RenTorCircuit(id = id, status = status, path = path))
            }
        }
        circuits
    }

    /**
     * Queries live bandwidth consumption from Tor daemon.
     */
    suspend fun getTraffic(): RenTorTraffic = withContext(Dispatchers.IO) {
        val lines = sendCommand("GETINFO traffic/read traffic/written")
        var bytesRead = 0L
        var bytesWritten = 0L

        for (line in lines) {
            val trimmed = line.trim()
            val payload = when {
                trimmed.startsWith("250-") -> trimmed.substring(4)
                trimmed.startsWith("250 ") -> trimmed.substring(4)
                else -> continue
            }
            if (payload.startsWith("traffic/read=")) {
                bytesRead = payload.substringAfter("=").trim().toLongOrNull() ?: bytesRead
            } else if (payload.startsWith("traffic/written=")) {
                bytesWritten = payload.substringAfter("=").trim().toLongOrNull() ?: bytesWritten
            }
        }
        RenTorTraffic(bytesRead = bytesRead, bytesWritten = bytesWritten)
    }

    /**
     * Configures preferred Exit Node Countries (e.g., "{ch},{de},{is}").
     */
    suspend fun setExitNodes(countryCodes: List<String>, strict: Boolean = true): Boolean = withContext(Dispatchers.IO) {
        if (countryCodes.isEmpty()) {
            val res1 = sendCommand("RESETCONF ExitNodes")
            val res2 = sendCommand("RESETCONF StrictNodes")
            res1.any { it.startsWith("250") } && res2.any { it.startsWith("250") }
        } else {
            val normalized = countryCodes.map { it.trim().lowercase() }
            if (normalized.any { !COUNTRY_CODE_REGEX.matches(it) }) {
                Log.w(TAG, "Rejected invalid exit country code.")
                return@withContext false
            }
            val nodes = normalized.joinToString(",") { "{$it}" }
            val res1 = sendCommand("SETCONF ExitNodes=$nodes")
            val res2 = sendCommand("SETCONF StrictNodes=${if (strict) "1" else "0"}")
            res1.any { it.startsWith("250") } && res2.any { it.startsWith("250") }
        }
    }

    private fun closeLocked() {
        isAuthenticated = false
        val r: BufferedReader?
        val w: OutputStreamWriter?
        val s: Socket?
        synchronized(socketLock) {
            r = reader
            w = writer
            s = socket
            reader = null
            writer = null
            socket = null
        }
        try { r?.close() } catch (_: Exception) {}
        try { w?.close() } catch (_: Exception) {}
        try { s?.close() } catch (_: Exception) {}
    }

    /**
     * Safely closes the control socket immediately (even if a command read is blocked).
     */
    fun close() {
        closeLocked()
    }
}
