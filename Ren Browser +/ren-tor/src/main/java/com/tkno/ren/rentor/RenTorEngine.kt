package com.tkno.ren.rentor

import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Ren-Tor Engine: High-performance embedded Tor daemon controller & privacy engine
 * tailored specifically for Ren Browser +.
 */
object RenTorEngine {
    private const val TAG = "RenTorEngine"
    private const val VERIFY_URL = "https://check.torproject.org/api/ip"
    private const val VERIFY_MAX_BYTES = 65536

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _state = MutableStateFlow(RenTorEngineState())
    val state: StateFlow<RenTorEngineState> = _state.asStateFlow()

    private val _logs = MutableSharedFlow<RenTorLogEntry>(
        replay = 50,
        extraBufferCapacity = 64
    )
    val logs: SharedFlow<RenTorLogEntry> = _logs.asSharedFlow()

    @Volatile
    private var controller: RenTorController? = null
    @Volatile
    private var monitorJob: Job? = null
    @Volatile
    private var streamJob: Job? = null
    @Volatile
    private var statsJob: Job? = null
    @Volatile
    private var torProcess: Process? = null
    @Volatile
    private var activeCookieFile: File? = null
    private val isStarting = AtomicBoolean(false)

    @Volatile
    var onUnexpectedDisconnect: (() -> Unit)? = null

    val bootstrapProgress: Int
        get() = _state.value.bootstrapProgress

    val isConnected: Boolean
        get() = _state.value.status == RenTorStatus.CONNECTED

    /**
     * Checks whether the local SOCKS proxy port is currently listening and accepting connections.
     */
    fun isSocksPortOpen(host: String = "127.0.0.1", port: Int = 9050, timeoutMs: Int = 1200): Boolean {
        if (port !in 1..65535 || host.isBlank()) return false
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun appendLog(level: RenTorLogEntry.LogLevel, message: String) {
        when (level) {
            RenTorLogEntry.LogLevel.INFO -> Log.i(TAG, message)
            RenTorLogEntry.LogLevel.WARN -> Log.w(TAG, message)
            RenTorLogEntry.LogLevel.ERROR -> Log.e(TAG, message)
            RenTorLogEntry.LogLevel.DEBUG -> Log.d(TAG, message)
        }
        _logs.tryEmit(RenTorLogEntry(level, message))
    }

    /**
     * Finds the native Tor executable strictly inside the read-only nativeLibraryDir.
     */
    private fun findTorExecutable(context: Context): File? {
        val nativeLibDir = context.applicationInfo.nativeLibraryDir ?: return null
        val nativeDir = File(nativeLibDir)
        val files = nativeDir.listFiles() ?: return null
        return files.firstOrNull { (it.name == "libtor.so" || it.name == "libKmpTor.so") && it.isFile }
    }

    private fun terminateProcess(proc: Process?) {
        if (proc == null) return
        runCatching { proc.inputStream.close() }
        runCatching { proc.outputStream.close() }
        runCatching { proc.errorStream.close() }
        runCatching { proc.destroy() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val deadline = System.currentTimeMillis() + 300L
            while (proc.isAlive && System.currentTimeMillis() < deadline) {
                try {
                    Thread.sleep(25L)
                } catch (_: InterruptedException) {
                    break
                }
            }
            if (proc.isAlive) {
                runCatching { proc.destroyForcibly() }
            }
        }
    }

    /**
     * Starts the embedded Ren-Tor daemon with the given settings.
     */
    fun start(
        context: Context,
        settings: RenTorSettings = RenTorSettings(),
        onProgress: (Int, String) -> Unit = { _, _ -> },
        onComplete: (Boolean, String) -> Unit
    ) {
        val appContext = context.applicationContext
        val host = "127.0.0.1"
        val port = settings.socksPort
        val ctrlPort = settings.controlPort

        if (!RenTorConfig.isValidPort(port) || !RenTorConfig.isValidPort(ctrlPort) || !RenTorConfig.isValidPort(settings.dnsPort)) {
            val err = "Invalid Tor port configuration."
            appendLog(RenTorLogEntry.LogLevel.ERROR, err)
            _state.update { it.copy(status = RenTorStatus.ERROR, lastError = err) }
            onComplete(false, err)
            return
        }

        _state.update {
            it.copy(
                socksPort = port,
                controlPort = ctrlPort,
                dnsPort = settings.dnsPort,
                activeBridge = settings.bridgeType,
                exitCountry = settings.preferredExitCountry
            )
        }

        if (isConnected) {
            onProgress(100, "Ren-Tor is active and connected.")
            onComplete(true, "Connected")
            return
        }

        if (!isStarting.compareAndSet(false, true)) {
            onProgress(_state.value.bootstrapProgress, "Ren-Tor is already initializing...")
            return
        }

        _state.update {
            it.copy(
                status = RenTorStatus.INITIALIZING,
                bootstrapProgress = 10,
                bootstrapMessage = "Starting Ren-Tor privacy engine...",
                lastError = null
            )
        }
        appendLog(RenTorLogEntry.LogLevel.INFO, "Initializing Ren-Tor daemon on SOCKS:$port CTRL:$ctrlPort")
        onProgress(10, "Starting Ren-Tor privacy engine...")

        monitorJob?.cancel()
        monitorJob = engineScope.launch(Dispatchers.IO) {
            val config = RenTorConfig(appContext, settings)

            if (isSocksPortOpen(host, port)) {
                isStarting.set(false)
                val existingCookie = config.cookieAuthFile.takeIf { it.isFile && it.canRead() }
                activeCookieFile = existingCookie
                if (existingCookie == null) {
                    appendLog(RenTorLogEntry.LogLevel.WARN, "External SOCKS proxy detected on port $port (ControlPort stats unavailable without auth cookie).")
                } else {
                    appendLog(RenTorLogEntry.LogLevel.INFO, "Ren-Tor daemon is already running and accessible on port $port.")
                }
                if (!isActive || _state.value.status == RenTorStatus.DISCONNECTED || _state.value.status == RenTorStatus.STOPPING) {
                    return@launch
                }
                _state.update {
                    it.copy(
                        status = RenTorStatus.CONNECTED,
                        bootstrapProgress = 100,
                        bootstrapMessage = "Ren-Tor is active and connected."
                    )
                }
                withContext(Dispatchers.Main) {
                    if (!isActive || _state.value.status != RenTorStatus.CONNECTED) return@withContext
                    onProgress(100, "Ren-Tor is active and connected.")
                    startStatsPolling(ctrlPort, existingCookie)
                    onComplete(true, "Connected")
                }
                return@launch
            }

            val torrcFile = try {
                config.generateTorrc()
            } catch (e: Exception) {
                val msg = e.message ?: "Failed to generate Tor configuration (torrc)."
                appendLog(RenTorLogEntry.LogLevel.ERROR, "Failed to generate torrc: $msg")
                isStarting.set(false)
                _state.update {
                    it.copy(
                        status = RenTorStatus.ERROR,
                        lastError = msg
                    )
                }
                withContext(Dispatchers.Main) {
                    onProgress(0, msg)
                    onComplete(false, msg)
                }
                return@launch
            }

            val executable = findTorExecutable(appContext)
            if (executable == null) {
                val errMsg = "Native Tor binary (libtor.so) not found in ${appContext.applicationInfo.nativeLibraryDir}"
                appendLog(RenTorLogEntry.LogLevel.ERROR, errMsg)
                isStarting.set(false)
                _state.update {
                    it.copy(
                        status = RenTorStatus.ERROR,
                        lastError = errMsg
                    )
                }
                withContext(Dispatchers.Main) {
                    onProgress(0, "Error: Tor binary missing")
                    onComplete(false, errMsg)
                }
                return@launch
            }

            activeCookieFile = config.cookieAuthFile

            try {
                torProcess?.let { existing ->
                    torProcess = null
                    terminateProcess(existing)
                }

                // Clear stale cookie file before launching a new Tor daemon.
                if (config.cookieAuthFile.exists()) {
                    runCatching { config.cookieAuthFile.delete() }
                }

                val cmd = listOf(executable.absolutePath, "-f", torrcFile.absolutePath)
                val pb = ProcessBuilder(cmd)
                pb.environment()["HOME"] = config.torDir.absolutePath
                pb.directory(config.torDir)
                pb.redirectErrorStream(true)
                val process = pb.start()
                torProcess = process
                appendLog(RenTorLogEntry.LogLevel.INFO, "Started Tor daemon process from ${executable.name}")

                streamJob?.cancel()
                streamJob = engineScope.launch(Dispatchers.IO) {
                    try {
                        process.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                            while (isActive) {
                                val line = reader.readLine() ?: break
                                appendLog(RenTorLogEntry.LogLevel.DEBUG, "[Tor] $line")

                                if (line.contains("Bootstrapped ")) {
                                    val match = Regex("""Bootstrapped\s+(\d+)%""").find(line)
                                    match?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { percent ->
                                        val cleanMsg = line.substringAfter("] ").ifEmpty { line }
                                        _state.update { current ->
                                            if (current.status == RenTorStatus.DISCONNECTED || current.status == RenTorStatus.STOPPING) {
                                                current
                                            } else {
                                                current.copy(
                                                    status = if (percent >= 100) RenTorStatus.CONNECTED else RenTorStatus.BOOTSTRAPPING,
                                                    bootstrapProgress = percent,
                                                    bootstrapMessage = cleanMsg
                                                )
                                            }
                                        }
                                        withContext(Dispatchers.Main) {
                                            if (isActive) onProgress(percent, cleanMsg)
                                        }
                                    }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        appendLog(RenTorLogEntry.LogLevel.DEBUG, "Tor output stream ended: ${e.message}")
                    }
                }
            } catch (e: Exception) {
                appendLog(RenTorLogEntry.LogLevel.ERROR, "Failed to start Tor process: ${e.message}")
                isStarting.set(false)
                activeCookieFile = null
                _state.update {
                    it.copy(
                        status = RenTorStatus.ERROR,
                        lastError = "Failed to launch Tor process: ${e.localizedMessage}"
                    )
                }
                withContext(Dispatchers.Main) {
                    onProgress(0, "Error starting Tor process")
                    onComplete(false, "Failed to launch Tor process: ${e.localizedMessage}")
                }
                return@launch
            }

            var attempts = 0
            val maxAttempts = 120
            var connected = false

            while (isActive && attempts < maxAttempts) {
                delay(500)
                attempts++

                if (_state.value.status == RenTorStatus.DISCONNECTED || _state.value.status == RenTorStatus.STOPPING) {
                    break
                }

                if (isSocksPortOpen(host, port)) {
                    connected = true
                    _state.update {
                        it.copy(
                            status = RenTorStatus.CONNECTED,
                            bootstrapProgress = 100,
                            bootstrapMessage = "Ren-Tor connection established."
                        )
                    }
                    break
                }

                val proc = torProcess
                if (proc != null && !proc.isAlive) {
                    val exitCode = try { proc.exitValue() } catch (_: Exception) { -1 }
                    appendLog(RenTorLogEntry.LogLevel.ERROR, "Tor process exited unexpectedly with code $exitCode")
                    _state.update {
                        it.copy(
                            status = RenTorStatus.ERROR,
                            lastError = "Tor daemon process exited unexpectedly (code: $exitCode)"
                        )
                    }
                    break
                }
            }

            val wasCancelled = !isActive ||
                _state.value.status == RenTorStatus.DISCONNECTED ||
                _state.value.status == RenTorStatus.STOPPING

            if (!connected) {
                val orphan = torProcess
                torProcess = null
                streamJob?.cancel()
                terminateProcess(orphan)
                activeCookieFile = null
            }

            isStarting.set(false)
            if (wasCancelled) {
                return@launch
            }

            withContext(Dispatchers.Main) {
                if (connected) {
                    appendLog(RenTorLogEntry.LogLevel.INFO, "Ren-Tor connected successfully!")
                    startStatsPolling(ctrlPort, config.cookieAuthFile)
                    onProgress(100, "Ren-Tor connected successfully!")
                    onComplete(true, "Ren-Tor connected successfully")
                } else {
                    val errMsg = _state.value.lastError
                        ?: "Could not establish Ren-Tor circuit. Please check internet access or bridge settings."
                    _state.update {
                        it.copy(
                            status = RenTorStatus.ERROR,
                            lastError = errMsg
                        )
                    }
                    appendLog(RenTorLogEntry.LogLevel.ERROR, "Ren-Tor bootstrap failed: $errMsg")
                    onComplete(false, errMsg)
                }
            }
        }
    }

    /**
     * Periodically monitors Tor daemon health and queries circuits/bandwidth when cookie auth is available.
     */
    private fun startStatsPolling(controlPort: Int, cookieFile: File?) {
        statsJob?.cancel()
        controller?.close()
        val ctrl = if (cookieFile != null) {
            RenTorController(port = controlPort, cookieAuthFile = cookieFile)
        } else {
            null
        }
        controller = ctrl

        statsJob = engineScope.launch(Dispatchers.IO) {
            ctrl?.connect()
            var consecutivePortFailures = 0
            while (isActive && isConnected) {
                val proc = torProcess
                val processDied = proc != null && !proc.isAlive
                val socksOpen = isSocksPortOpen("127.0.0.1", _state.value.socksPort, timeoutMs = 800)
                if (!socksOpen) {
                    consecutivePortFailures++
                } else {
                    consecutivePortFailures = 0
                }
                if (processDied || consecutivePortFailures >= 2) {
                    val reason = if (processDied) {
                        "Tor process stopped unexpectedly in the background."
                    } else {
                        "Tor SOCKS proxy stopped responding."
                    }
                    appendLog(RenTorLogEntry.LogLevel.ERROR, reason)
                    controller?.close()
                    controller = null
                    torProcess = null
                    activeCookieFile = null
                    _state.update {
                        it.copy(
                            status = RenTorStatus.ERROR,
                            bootstrapProgress = 0,
                            bootstrapMessage = "",
                            currentExitIp = null,
                            isTorVerified = false,
                            circuits = emptyList(),
                            lastError = reason
                        )
                    }
                    withContext(Dispatchers.Main) {
                        onUnexpectedDisconnect?.invoke()
                    }
                    break
                }

                if (ctrl != null) {
                    try {
                        val circuits = ctrl.getCircuits()
                        val traffic = ctrl.getTraffic()
                        _state.update {
                            it.copy(
                                circuits = circuits,
                                traffic = traffic
                            )
                        }
                    } catch (e: Exception) {
                        Log.d(TAG, "Stats polling tick error: ${e.message}")
                    }
                }
                delay(4000)
            }
        }
    }

    /**
     * Request an instantaneous new circuit & identity (SIGNAL NEWNYM).
     * Rotates exit IP and switches Tor relays without restarting the daemon.
     */
    fun renewIdentity(onResult: (Boolean, String) -> Unit) {
        engineScope.launch {
            val cookie = activeCookieFile
            if (controller == null && cookie == null) {
                onResult(false, "Cannot rotate circuit: Tor control authentication unavailable.")
                return@launch
            }
            _state.update { it.copy(status = RenTorStatus.REFRESHING_IDENTITY) }
            val ctrl = controller ?: RenTorController(
                port = _state.value.controlPort,
                cookieAuthFile = cookie
            ).also { controller = it }
            val success = ctrl.signalNewnym()

            if (success) {
                appendLog(RenTorLogEntry.LogLevel.INFO, "Ren-Tor: New identity requested (Circuit rotated)")
                _state.update {
                    it.copy(
                        status = if (isSocksPortOpen("127.0.0.1", it.socksPort, 600)) RenTorStatus.CONNECTED else RenTorStatus.ERROR,
                        currentExitIp = null,
                        isTorVerified = false
                    )
                }
                onResult(true, "Ren-Tor identity renewed successfully. Reload tabs to use the new exit IP.")
            } else {
                appendLog(RenTorLogEntry.LogLevel.WARN, "Ren-Tor: Failed to renew identity")
                _state.update {
                    it.copy(status = if (torProcess?.isAlive != false) RenTorStatus.CONNECTED else RenTorStatus.ERROR)
                }
                onResult(false, "Failed to send NEWNYM signal to Ren-Tor daemon.")
            }
        }
    }

    /**
     * Configures preferred Exit Node country codes (e.g. "ch", "is", "de").
     */
    fun setExitCountry(countryCode: String?, strict: Boolean = true, onResult: ((Boolean) -> Unit)? = null) {
        engineScope.launch {
            val normalized = if (countryCode.isNullOrBlank()) {
                null
            } else {
                RenTorConfig.normalizeExitCountry(countryCode) ?: run {
                    onResult?.invoke(false)
                    return@launch
                }
            }
            val cookie = activeCookieFile
            if (controller == null && cookie == null) {
                onResult?.invoke(false)
                return@launch
            }
            val ctrl = controller ?: RenTorController(
                port = _state.value.controlPort,
                cookieAuthFile = cookie
            ).also { controller = it }
            val codes = if (normalized == null) emptyList() else listOf(normalized)
            val ok = ctrl.setExitNodes(codes, strict)
            if (ok) {
                _state.update { it.copy(exitCountry = normalized) }
                appendLog(RenTorLogEntry.LogLevel.INFO, "Ren-Tor Exit country set to: ${normalized ?: "Any"}")
            }
            onResult?.invoke(ok)
        }
    }

    /**
     * Stops the Ren-Tor daemon and cancels background monitors cleanly.
     */
    fun stop(context: Context, onStopped: (() -> Unit)? = null) {
        _state.update { it.copy(status = RenTorStatus.STOPPING) }
        monitorJob?.cancel()
        streamJob?.cancel()
        statsJob?.cancel()
        monitorJob = null
        streamJob = null
        statsJob = null
        isStarting.set(false)

        val ctrl = controller
        controller = null
        val proc = torProcess
        torProcess = null
        activeCookieFile = null

        engineScope.launch(Dispatchers.IO) {
            try {
                ctrl?.signalShutdown()
            } catch (_: Exception) {}
            ctrl?.close()
            terminateProcess(proc)
            withContext(Dispatchers.Main) {
                onStopped?.invoke()
            }
        }

        _state.update {
            it.copy(
                status = RenTorStatus.DISCONNECTED,
                bootstrapProgress = 0,
                bootstrapMessage = "",
                currentExitIp = null,
                isTorVerified = false,
                circuits = emptyList()
            )
        }
        appendLog(RenTorLogEntry.LogLevel.INFO, "Ren-Tor daemon stopped.")
    }

    /**
     * Verifies routing by querying check.torproject.org strictly over SOCKS5h (zero local DNS leak).
     */
    fun verifyConnection(
        host: String = "127.0.0.1",
        port: Int = 9050,
        onResult: (isTor: Boolean, ip: String?, message: String) -> Unit
    ) {
        val effectivePort = if (port in 1..65535) port else _state.value.socksPort
        engineScope.launch(Dispatchers.IO) {
            try {
                val (statusCode, body) = RenTorHttpClient.fetchText(
                    url = VERIFY_URL,
                    proxyHost = host,
                    proxyPort = effectivePort,
                    headers = mapOf("User-Agent" to "RenTorBrowser/1.0"),
                    maxBytes = VERIFY_MAX_BYTES,
                    connectTimeoutMs = 10000,
                    readTimeoutMs = 12000
                )

                if (statusCode in 200..299) {
                    val json = JSONObject(body)
                    val isTor = json.optBoolean("IsTor", false)
                    val ip = json.optString("IP", "Unknown")

                    _state.update {
                        it.copy(
                            currentExitIp = ip,
                            isTorVerified = isTor
                        )
                    }

                    withContext(Dispatchers.Main) {
                        onResult(
                            isTor,
                            ip,
                            if (isTor) "Connected via Ren-Tor Exit Node" else "Connected via proxy (Not recognized as Tor exit)"
                        )
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        onResult(false, null, "HTTP $statusCode while checking Ren-Tor status")
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, null, "Ren-Tor verification failed: ${e.localizedMessage ?: "Connection error"}")
                }
            }
        }
    }
}
