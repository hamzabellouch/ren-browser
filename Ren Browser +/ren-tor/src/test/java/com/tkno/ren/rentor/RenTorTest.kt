package com.tkno.ren.rentor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class RenTorTest {

    @Test
    fun testBridgeTypeParsing() {
        assertEquals(BridgeType.NONE, BridgeType.fromCode("none"))
        assertEquals(BridgeType.SNOWFLAKE, BridgeType.fromCode("snowflake"))
        assertEquals(BridgeType.OBFS4, BridgeType.fromCode("obfs4"))
        assertEquals(BridgeType.MEEK_AZURE, BridgeType.fromCode("meek_azure"))
        assertEquals(BridgeType.WEBTUNNEL, BridgeType.fromCode("webtunnel"))
        assertEquals(BridgeType.CUSTOM, BridgeType.fromCode("custom"))
        assertEquals(BridgeType.NONE, BridgeType.fromCode("unknown_type"))
    }

    @Test
    fun testRenTorSettingsDefaultValues() {
        val settings = RenTorSettings()
        assertEquals(9050, settings.socksPort)
        assertEquals(9051, settings.controlPort)
        assertEquals(9053, settings.dnsPort)
        assertEquals(BridgeType.NONE, settings.bridgeType)
        assertTrue(settings.customBridges.isEmpty())
        assertNull(settings.preferredExitCountry)
        assertFalse(settings.strictNodes)
        assertTrue(settings.isolateDestPort)
        assertTrue(settings.isolateDestAddr)
        assertTrue(settings.blockGeolocation)
    }

    @Test
    fun testRenTorEngineStateTransitions() {
        val initial = RenTorEngineState()
        assertEquals(RenTorStatus.DISCONNECTED, initial.status)
        assertEquals(0, initial.bootstrapProgress)
        assertFalse(initial.isTorVerified)
        assertNull(initial.currentExitIp)

        val connecting = initial.copy(
            status = RenTorStatus.BOOTSTRAPPING,
            bootstrapProgress = 50,
            bootstrapMessage = "Loading relay descriptors 50%"
        )
        assertEquals(RenTorStatus.BOOTSTRAPPING, connecting.status)
        assertEquals(50, connecting.bootstrapProgress)

        val connected = connecting.copy(
            status = RenTorStatus.CONNECTED,
            bootstrapProgress = 100,
            currentExitIp = "185.220.101.5",
            isTorVerified = true
        )
        assertEquals(RenTorStatus.CONNECTED, connected.status)
        assertEquals(100, connected.bootstrapProgress)
        assertTrue(connected.isTorVerified)
        assertEquals("185.220.101.5", connected.currentExitIp)
    }

    @Test
    fun testRenTorCircuitModel() {
        val circuit = RenTorCircuit(
            id = "1",
            status = "BUILT",
            path = listOf("$AAAA~GuardNode", "$BBBB~MiddleNode", "$CCCC~ExitNode")
        )
        assertEquals("1", circuit.id)
        assertEquals("BUILT", circuit.status)
        assertEquals(3, circuit.path.size)
        assertEquals("$AAAA~GuardNode", circuit.path[0])
        assertEquals("$CCCC~ExitNode", circuit.path[2])
    }

    @Test
    fun testConfigValidationHelpers() {
        assertTrue(RenTorConfig.isValidPort(9050))
        assertFalse(RenTorConfig.isValidPort(0))
        assertFalse(RenTorConfig.isValidPort(70000))

        assertTrue(RenTorConfig.isValidExitCountry("ch"))
        assertTrue(RenTorConfig.isValidExitCountry(" DE "))
        assertEquals("de", RenTorConfig.normalizeExitCountry(" DE "))
        assertFalse(RenTorConfig.isValidExitCountry("de}\nControlPort 0.0.0.0:9051"))
        assertNull(RenTorConfig.normalizeExitCountry("usa"))

        assertTrue(RenTorConfig.isValidBridgeLine("192.0.2.1:443 0123456789ABCDEF0123456789ABCDEF01234567"))
        assertTrue(RenTorConfig.isValidBridgeLine("obfs4 192.0.2.2:9001 $AAAA cert=abc iat-mode=0"))
        assertFalse(RenTorConfig.isValidBridgeLine("# comment line"))
        assertFalse(RenTorConfig.isValidBridgeLine("192.0.2.1:443\nControlPort 0.0.0.0:9051"))
        assertFalse(RenTorConfig.isValidBridgeLine("ControlPort 0.0.0.0:9051"))
    }

    @Test
    fun testControllerSafetyAndHex() {
        assertTrue(RenTorController.isSafeControlCommand("SIGNAL NEWNYM"))
        assertFalse(RenTorController.isSafeControlCommand("SIGNAL NEWNYM\r\nSETCONF SocksPort=0.0.0.0:9050"))
        assertFalse(RenTorController.isSafeControlCommand("GETINFO version\n"))
        assertFalse(RenTorController.isSafeControlCommand(""))
        assertEquals("000a1bff", RenTorController.bytesToHex(byteArrayOf(0x00, 0x0A, 0x1B, 0xFF.toByte())))
    }

    @Test
    fun testManagerHostAndOnionHelpers() {
        assertTrue(RenTorManager.isValidProxyHost("127.0.0.1"))
        assertFalse(RenTorManager.isValidProxyHost("127.0.0.1@evil.com"))
        assertFalse(RenTorManager.isValidProxyHost("127.0.0.1/path"))
        assertFalse(RenTorManager.isValidProxyHost("   "))

        assertTrue(RenTorManager.isOnionUrl("http://duckduckgogg42xjoc72x3sjasowoarfbgcmvfimaftt6twagswzczad.onion/"))
        assertTrue(RenTorManager.isOnionUrl("http://sub.example.onion:8080/test"))
        assertFalse(RenTorManager.isOnionUrl("https://onion.example.com/"))
        assertFalse(RenTorManager.isOnionUrl("https://example.com/?q=test.onion"))
    }

    @Test
    fun testSocks5hClientUsesRemoteDnsAndDecodesChunked() {
        val targetHost = "example.onion"
        var capturedAtyp = -1
        var capturedDomain = ""

        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val serverThread = thread(start = true) {
            server.use { ss ->
                ss.accept().use { client ->
                    val input = BufferedInputStream(client.getInputStream())
                    val out = client.getOutputStream()

                    // Read SOCKS5 greeting
                    val greeting = ByteArray(3)
                    input.read(greeting)
                    out.write(byteArrayOf(0x05, 0x00))
                    out.flush()

                    // Read CONNECT request
                    val hdr = ByteArray(4)
                    input.read(hdr)
                    capturedAtyp = hdr[3].toInt() and 0xFF
                    val domainLen = input.read()
                    val domainBytes = ByteArray(domainLen)
                    input.read(domainBytes)
                    capturedDomain = String(domainBytes, Charsets.US_ASCII)
                    input.read(ByteArray(2)) // port

                    // Reply success
                    out.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 127, 0, 0, 1, 0x00, 0x50))
                    out.flush()

                    // Drain HTTP request headers
                    val reqBuf = StringBuilder()
                    while (!reqBuf.contains("\r\n\r\n")) {
                        val b = input.read()
                        if (b == -1) break
                        reqBuf.append(b.toChar())
                    }

                    val response = buildString {
                        append("HTTP/1.1 200 OK\r\n")
                        append("Transfer-Encoding: chunked\r\n")
                        append("Content-Type: text/plain\r\n")
                        append("\r\n")
                        append("5\r\nhello\r\n")
                        append("6\r\n world\r\n")
                        append("0\r\n\r\n")
                    }
                    out.write(response.toByteArray(Charsets.ISO_8859_1))
                    out.flush()
                }
            }
        }

        val (status, body) = RenTorHttpClient.fetchText(
            url = "http://$targetHost/hello",
            proxyHost = "127.0.0.1",
            proxyPort = server.localPort,
            maxBytes = 1024
        )
        serverThread.join(3000)

        assertEquals(0x03, capturedAtyp)
        assertEquals(targetHost, capturedDomain)
        assertEquals(200, status)
        assertEquals("hello world", body)
    }

    @Test(expected = IOException::class)
    fun testSocks5hClientEnforcesMaxBytes() {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val serverThread = thread(start = true) {
            server.use { ss ->
                ss.accept().use { client ->
                    val input = BufferedInputStream(client.getInputStream())
                    val out = client.getOutputStream()
                    input.read(ByteArray(3))
                    out.write(byteArrayOf(0x05, 0x00))
                    out.flush()
                    val hdr = ByteArray(4)
                    input.read(hdr)
                    val len = input.read()
                    input.read(ByteArray(len + 2))
                    out.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 127, 0, 0, 1, 0x00, 0x50))
                    out.flush()
                    val reqBuf = StringBuilder()
                    while (!reqBuf.contains("\r\n\r\n")) {
                        val b = input.read()
                        if (b == -1) break
                        reqBuf.append(b.toChar())
                    }
                    val payload = "A".repeat(200)
                    val resp = "HTTP/1.1 200 OK\r\nContent-Length: ${payload.length}\r\n\r\n$payload"
                    out.write(resp.toByteArray(Charsets.ISO_8859_1))
                    out.flush()
                }
            }
        }
        try {
            RenTorHttpClient.fetchText(
                url = "http://oversized.onion/file",
                proxyHost = "127.0.0.1",
                proxyPort = server.localPort,
                maxBytes = 50
            )
        } finally {
            serverThread.join(3000)
        }
    }

    companion object {
        private const val AAAA = "0123456789ABCDEF0123456789ABCDEF01234567"
        private const val BBBB = "1123456789ABCDEF0123456789ABCDEF01234567"
        private const val CCCC = "2123456789ABCDEF0123456789ABCDEF01234567"
    }
}
