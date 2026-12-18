package io.legado.app.help.http

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class Socks5ProxyBehavioralTest {

    private fun withMockSocks5Server(
        handler: (java.net.Socket) -> Unit,
        block: (port: Int) -> Unit,
    ) {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val worker = thread(start = true) {
                server.accept().use { client ->
                    handler(client)
                }
            }
            try {
                block(server.localPort)
            } finally {
                worker.join(3_000)
            }
        }
    }

    @Test
    fun `connect completes username password handshake with ipv4 and domain targets`() {
        var capturedUsername = ""
        var capturedPassword = ""
        var capturedAtyp = -1
        var capturedDomain = ""
        var capturedPort = -1

        withMockSocks5Server(handler = { client ->
            val input = client.getInputStream()
            val output = client.getOutputStream()
            // Greeting: VER=5, NMETHODS=1, METHOD=2
            val greeting = ByteArray(3)
            assertEquals(3, input.read(greeting))
            assertEquals(5, greeting[0].toInt() and 0xff)
            assertEquals(2, greeting[2].toInt() and 0xff)
            output.write(byteArrayOf(0x05, 0x02))
            output.flush()

            // Auth: VER=1, ULEN, UNAME, PLEN, PASSWD
            assertEquals(0x01, input.read())
            val uLen = input.read()
            val uBytes = ByteArray(uLen)
            assertEquals(uLen, input.read(uBytes))
            capturedUsername = String(uBytes, Charsets.UTF_8)
            val pLen = input.read()
            val pBytes = ByteArray(pLen)
            assertEquals(pLen, input.read(pBytes))
            capturedPassword = String(pBytes, Charsets.UTF_8)
            output.write(byteArrayOf(0x01, 0x00))
            output.flush()

            // CONNECT request
            assertEquals(0x05, input.read())
            assertEquals(0x01, input.read())
            assertEquals(0x00, input.read())
            capturedAtyp = input.read()
            val dLen = input.read()
            val dBytes = ByteArray(dLen)
            assertEquals(dLen, input.read(dBytes))
            capturedDomain = String(dBytes, Charsets.UTF_8)
            val portHi = input.read()
            val portLo = input.read()
            capturedPort = (portHi shl 8) or portLo

            // Reply with IPv4 127.0.0.1:8080
            output.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 127, 0, 0, 1, 0x1f, 0x90.toByte()))
            output.flush()
        }) { port ->
            java.net.Socket(InetAddress.getLoopbackAddress(), port).use { socket ->
                Socks5Protocol.connect(
                    socket.getInputStream(),
                    socket.getOutputStream(),
                    "example.com",
                    443,
                    ProxyCredentials("alice", "s3cr3t"),
                )
            }
        }

        assertEquals("alice", capturedUsername)
        assertEquals("s3cr3t", capturedPassword)
        assertEquals(0x03, capturedAtyp)
        assertEquals("example.com", capturedDomain)
        assertEquals(443, capturedPort)
    }

    @Test
    fun `connect rejects unsupported auth method and failed credentials`() {
        withMockSocks5Server(handler = { client ->
            val input = client.getInputStream()
            input.read(ByteArray(3))
            client.getOutputStream().write(byteArrayOf(0x05, 0x00))
            client.getOutputStream().flush()
        }) { port ->
            java.net.Socket(InetAddress.getLoopbackAddress(), port).use { socket ->
                try {
                    Socks5Protocol.connect(
                        socket.getInputStream(),
                        socket.getOutputStream(),
                        "example.com",
                        443,
                        ProxyCredentials("alice", "s3cr3t"),
                    )
                    fail("Expected IOException for rejected auth method")
                } catch (e: IOException) {
                    assertTrue(e.message.orEmpty().contains("rejected"))
                }
            }
        }

        withMockSocks5Server(handler = { client ->
            val input = client.getInputStream()
            val output = client.getOutputStream()
            input.read(ByteArray(3))
            output.write(byteArrayOf(0x05, 0x02))
            output.flush()
            input.read()
            val uLen = input.read()
            input.read(ByteArray(uLen))
            val pLen = input.read()
            input.read(ByteArray(pLen))
            output.write(byteArrayOf(0x01, 0x01))
            output.flush()
        }) { port ->
            java.net.Socket(InetAddress.getLoopbackAddress(), port).use { socket ->
                try {
                    Socks5Protocol.connect(
                        socket.getInputStream(),
                        socket.getOutputStream(),
                        "example.com",
                        443,
                        ProxyCredentials("alice", "wrong"),
                    )
                    fail("Expected IOException for failed auth")
                } catch (e: IOException) {
                    assertTrue(e.message.orEmpty().contains("authentication failed"))
                }
            }
        }
    }

    @Test(expected = IOException::class)
    fun `connect rejects empty credentials`() {
        val dummyIn = java.io.ByteArrayInputStream(ByteArray(0))
        val dummyOut = java.io.ByteArrayOutputStream()
        Socks5Protocol.connect(dummyIn, dummyOut, "example.com", 443, ProxyCredentials("", "pw"))
    }

    @Test(expected = IOException::class)
    fun `connect rejects invalid port`() {
        val dummyIn = java.io.ByteArrayInputStream(ByteArray(0))
        val dummyOut = java.io.ByteArrayOutputStream()
        Socks5Protocol.connect(dummyIn, dummyOut, "example.com", 0, ProxyCredentials("user", "pw"))
    }
}
