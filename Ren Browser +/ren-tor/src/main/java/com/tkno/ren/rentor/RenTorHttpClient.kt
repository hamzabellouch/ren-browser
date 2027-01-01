package com.tkno.ren.rentor

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Minimal SOCKS5h (remote DNS) HTTP/1.1 & HTTPS client for Tor routing.
 * Never resolves target hostnames via local OS DNS — supports both clearnet and `.onion` addresses.
 */
object RenTorHttpClient {

    private const val SOCKS_VERSION: Byte = 0x05
    private const val AUTH_NONE: Byte = 0x00
    private const val CMD_CONNECT: Byte = 0x01
    private const val ATYP_IPV4: Byte = 0x01
    private const val ATYP_DOMAIN: Byte = 0x03
    private const val ATYP_IPV6: Byte = 0x04

    class TorHttpResponse(
        val statusCode: Int,
        val headers: Map<String, List<String>>,
        val bodyStream: InputStream,
        private val socket: Socket
    ) : Closeable {
        fun header(name: String): String? = headers[name.lowercase()]?.firstOrNull()

        override fun close() {
            runCatching { bodyStream.close() }
            runCatching { socket.close() }
        }
    }

    /**
     * Opens a raw TCP tunnel through a SOCKS5 proxy using remote hostname resolution (ATYP=0x03).
     */
    @Throws(IOException::class)
    fun openSocks5hSocket(
        proxyHost: String,
        proxyPort: Int,
        targetHost: String,
        targetPort: Int,
        connectTimeoutMs: Int = 15000,
        readTimeoutMs: Int = 20000
    ): Socket {
        if (proxyHost.isBlank() || proxyHost.any { it.isWhitespace() || it == '\r' || it == '\n' }) {
            throw IOException("Invalid SOCKS5 proxy host.")
        }
        if (proxyPort !in 1..65535) throw IOException("Invalid SOCKS5 proxy port: $proxyPort")
        if (targetPort !in 1..65535) throw IOException("Invalid target port: $targetPort")
        val cleanTarget = targetHost.trim().trimStart('[').trimEnd(']')
        val hostBytes = cleanTarget.toByteArray(Charsets.US_ASCII)
        if (cleanTarget.isEmpty() || hostBytes.isEmpty() || hostBytes.size > 255 ||
            cleanTarget.any { it.isWhitespace() || it == '\r' || it == '\n' || it == '\u0000' }
        ) {
            throw IOException("Invalid target host for SOCKS5h tunnel.")
        }

        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(proxyHost, proxyPort), connectTimeoutMs)
            socket.soTimeout = readTimeoutMs
            val out: OutputStream = socket.getOutputStream()
            val input = BufferedInputStream(socket.getInputStream())

            // Greeting: VER=5, NMETHODS=1, METHOD=0 (no auth)
            out.write(byteArrayOf(SOCKS_VERSION, 0x01, AUTH_NONE))
            out.flush()

            val greetingReply = readFully(input, 2)
            if (greetingReply[0] != SOCKS_VERSION || greetingReply[1] != AUTH_NONE) {
                throw IOException("SOCKS5 proxy rejected no-auth negotiation.")
            }

            // CONNECT request with domain name (forces remote DNS resolution inside Tor)
            val request = ByteArray(7 + hostBytes.size)
            request[0] = SOCKS_VERSION
            request[1] = CMD_CONNECT
            request[2] = 0x00
            request[3] = ATYP_DOMAIN
            request[4] = hostBytes.size.toByte()
            System.arraycopy(hostBytes, 0, request, 5, hostBytes.size)
            request[5 + hostBytes.size] = ((targetPort ushr 8) and 0xFF).toByte()
            request[6 + hostBytes.size] = (targetPort and 0xFF).toByte()
            out.write(request)
            out.flush()

            val replyHeader = readFully(input, 4)
            if (replyHeader[0] != SOCKS_VERSION || replyHeader[1].toInt() != 0x00) {
                throw IOException("SOCKS5 CONNECT failed with code ${replyHeader[1].toInt() and 0xFF}")
            }
            when (replyHeader[3]) {
                ATYP_IPV4 -> readFully(input, 4)
                ATYP_IPV6 -> readFully(input, 16)
                ATYP_DOMAIN -> {
                    val len = input.read()
                    if (len < 0) throw EOFException("Unexpected EOF reading SOCKS5 bound domain length.")
                    readFully(input, len)
                }
                else -> throw IOException("Unsupported SOCKS5 address type: ${replyHeader[3]}")
            }
            readFully(input, 2) // bound port
            return socket
        } catch (e: Exception) {
            runCatching { socket.close() }
            if (e is IOException) throw e
            throw IOException("SOCKS5h connection failed: ${e.message}", e)
        }
    }

    /**
     * Performs an HTTP/1.1 GET over SOCKS5h (supporting both http:// and https://, without automatic redirects).
     */
    @Throws(IOException::class)
    fun openGet(
        url: String,
        proxyHost: String = "127.0.0.1",
        proxyPort: Int = 9050,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 15000,
        readTimeoutMs: Int = 20000
    ): TorHttpResponse {
        val uri = try {
            URI(url)
        } catch (e: Exception) {
            throw IOException("Invalid URL: ${e.message}", e)
        }
        val scheme = uri.scheme?.lowercase() ?: throw IOException("Missing URL scheme.")
        if (scheme != "http" && scheme != "https") {
            throw IOException("Unsupported URL scheme for Tor client: $scheme")
        }
        val host = uri.host?.trim()?.trimStart('[')?.trimEnd(']')?.takeIf { it.isNotEmpty() }
            ?: throw IOException("Missing URL host.")
        val isHttps = scheme == "https"
        val port = if (uri.port != -1) uri.port else if (isHttps) 443 else 80
        val rawPath = uri.rawPath.takeIf { !it.isNullOrEmpty() } ?: "/"
        val target = if (!uri.rawQuery.isNullOrEmpty()) "$rawPath?${uri.rawQuery}" else rawPath
        if (target.any { it == '\r' || it == '\n' || it == '\u0000' }) {
            throw IOException("Unsafe control character in URL path.")
        }

        val rawSocket = openSocks5hSocket(
            proxyHost = proxyHost,
            proxyPort = proxyPort,
            targetHost = host,
            targetPort = port,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs
        )

        var activeSocket: Socket = rawSocket
        try {
            if (isHttps) {
                val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
                val sslSocket = sslFactory.createSocket(rawSocket, host, port, true) as SSLSocket
                sslSocket.soTimeout = readTimeoutMs
                sslSocket.startHandshake()
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, sslSocket.session)) {
                    throw IOException("TLS hostname verification failed for $host")
                }
                activeSocket = sslSocket
            }

            val hostHeader = buildString {
                if (host.contains(":")) append('[').append(host).append(']') else append(host)
                val defaultPort = if (isHttps) 443 else 80
                if (port != defaultPort) append(':').append(port)
            }

            val reqBuilder = StringBuilder()
            reqBuilder.append("GET ").append(target).append(" HTTP/1.1\r\n")
            reqBuilder.append("Host: ").append(hostHeader).append("\r\n")
            reqBuilder.append("Connection: close\r\n")
            var hasUserAgent = false
            for ((k, v) in headers) {
                val cleanKey = k.trim()
                val cleanVal = v.trim()
                if (cleanKey.isEmpty() || cleanKey.any { it == '\r' || it == '\n' || it == ':' || it == '\u0000' }) continue
                if (cleanVal.any { it == '\r' || it == '\n' || it == '\u0000' }) continue
                if (cleanKey.equals("Host", true) || cleanKey.equals("Connection", true) || cleanKey.equals("Accept-Encoding", true)) {
                    continue
                }
                if (cleanKey.equals("User-Agent", true)) hasUserAgent = true
                reqBuilder.append(cleanKey).append(": ").append(cleanVal).append("\r\n")
            }
            if (!hasUserAgent) {
                reqBuilder.append("User-Agent: RenTorBrowser/1.0\r\n")
            }
            reqBuilder.append("Accept-Encoding: identity\r\n")
            reqBuilder.append("\r\n")

            val out = activeSocket.getOutputStream()
            out.write(reqBuilder.toString().toByteArray(Charsets.ISO_8859_1))
            out.flush()

            val buffered = BufferedInputStream(activeSocket.getInputStream())
            val statusLine = readAsciiLine(buffered, maxLen = 4096)
                ?: throw EOFException("Empty HTTP response over Tor.")
            val statusParts = statusLine.split(" ", limit = 3)
            val statusCode = statusParts.getOrNull(1)?.toIntOrNull()
                ?: throw IOException("Malformed HTTP status line: $statusLine")

            val responseHeaders = LinkedHashMap<String, MutableList<String>>()
            var headerBytes = statusLine.length
            while (true) {
                val line = readAsciiLine(buffered, maxLen = 8192)
                    ?: throw EOFException("Unexpected EOF while reading HTTP headers.")
                if (line.isEmpty()) break
                headerBytes += line.length
                if (headerBytes > 65536) throw IOException("HTTP response headers too large.")
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val key = line.substring(0, colon).trim().lowercase()
                    val value = line.substring(colon + 1).trim()
                    responseHeaders.getOrPut(key) { mutableListOf() }.add(value)
                }
            }

            val transferEncoding = responseHeaders["transfer-encoding"]?.joinToString(",")?.lowercase().orEmpty()
            val contentLength = responseHeaders["content-length"]?.firstOrNull()?.toLongOrNull()
            val bodyStream: InputStream = when {
                transferEncoding.contains("chunked") -> ChunkedInputStream(buffered)
                contentLength != null && contentLength >= 0L -> LimitedInputStream(buffered, contentLength)
                else -> buffered
            }

            return TorHttpResponse(
                statusCode = statusCode,
                headers = responseHeaders,
                bodyStream = bodyStream,
                socket = activeSocket
            )
        } catch (e: Exception) {
            runCatching { activeSocket.close() }
            if (e is IOException) throw e
            throw IOException("Tor HTTP request failed: ${e.message}", e)
        }
    }

    /**
     * Fetches UTF-8 text via SOCKS5h with a strict byte limit.
     */
    @Throws(IOException::class)
    fun fetchText(
        url: String,
        proxyHost: String = "127.0.0.1",
        proxyPort: Int = 9050,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Int = 262144,
        connectTimeoutMs: Int = 10000,
        readTimeoutMs: Int = 15000
    ): Pair<Int, String> {
        openGet(url, proxyHost, proxyPort, headers, connectTimeoutMs, readTimeoutMs).use { response ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = response.bodyStream.read(buffer)
                if (read == -1) break
                total += read
                if (total > maxBytes) {
                    throw IOException("Tor response exceeded max allowed size ($maxBytes bytes).")
                }
                out.write(buffer, 0, read)
            }
            return Pair(response.statusCode, out.toString(Charsets.UTF_8.name()))
        }
    }

    private fun readFully(input: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = input.read(buf, offset, count - offset)
            if (read < 0) throw EOFException("Unexpected EOF during SOCKS5 handshake.")
            offset += read
        }
        return buf
    }

    private fun readAsciiLine(input: InputStream, maxLen: Int): String? {
        val out = ByteArrayOutputStream()
        var sawAny = false
        while (true) {
            val b = input.read()
            if (b == -1) return if (sawAny) out.toString(Charsets.ISO_8859_1.name()) else null
            sawAny = true
            if (b == '\n'.code) {
                val bytes = out.toByteArray()
                val end = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.size - 1 else bytes.size
                return String(bytes, 0, end, Charsets.ISO_8859_1)
            }
            if (out.size() >= maxLen) throw IOException("HTTP line exceeded max length.")
            out.write(b)
        }
    }

    private class LimitedInputStream(
        private val delegate: InputStream,
        private var remaining: Long
    ) : InputStream() {
        override fun read(): Int {
            if (remaining <= 0L) return -1
            val value = delegate.read()
            if (value >= 0) remaining--
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0L) return -1
            val toRead = minOf(len.toLong(), remaining).toInt()
            val count = delegate.read(b, off, toRead)
            if (count > 0) remaining -= count
            return count
        }

        override fun close() = delegate.close()
    }

    private class ChunkedInputStream(
        private val delegate: InputStream
    ) : InputStream() {
        private var currentChunkRemaining = 0
        private var eof = false

        override fun read(): Int {
            val one = ByteArray(1)
            val count = read(one, 0, 1)
            return if (count == -1) -1 else (one[0].toInt() and 0xFF)
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (eof) return -1
            if (len == 0) return 0
            if (currentChunkRemaining == 0) {
                val sizeLine = readAsciiLine(delegate, 1024) ?: run {
                    eof = true
                    return -1
                }
                val hex = sizeLine.substringBefore(';').trim()
                val size = hex.toIntOrNull(16) ?: throw IOException("Invalid chunk size: $hex")
                if (size < 0) throw IOException("Negative chunk size.")
                if (size == 0) {
                    // Drain optional trailer headers until blank line.
                    while (true) {
                        val trailer = readAsciiLine(delegate, 4096) ?: break
                        if (trailer.isEmpty()) break
                    }
                    eof = true
                    return -1
                }
                currentChunkRemaining = size
            }
            val count = delegate.read(b, off, minOf(len, currentChunkRemaining))
            if (count < 0) throw EOFException("Unexpected EOF inside HTTP chunk.")
            currentChunkRemaining -= count
            if (currentChunkRemaining == 0) {
                // Consume CRLF terminating the chunk.
                readAsciiLine(delegate, 16)
            }
            return count
        }

        override fun close() = delegate.close()
    }
}
