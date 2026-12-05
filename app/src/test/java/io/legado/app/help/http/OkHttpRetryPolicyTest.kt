package io.legado.app.help.http

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.EOFException
import java.net.ConnectException
import java.net.MalformedURLException
import java.net.ProtocolException
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLHandshakeException
import kotlin.concurrent.thread

class OkHttpRetryPolicyTest {

    @Test
    fun shouldRetryStatusCodeCoversOnlyTransientResponses() {
        assertTrue(shouldRetryStatusCode(408))
        assertTrue(shouldRetryStatusCode(429))
        assertTrue(shouldRetryStatusCode(500))
        assertTrue(shouldRetryStatusCode(502))
        assertTrue(shouldRetryStatusCode(503))

        assertFalse(shouldRetryStatusCode(200))
        assertFalse(shouldRetryStatusCode(302))
        assertFalse(shouldRetryStatusCode(400))
        assertFalse(shouldRetryStatusCode(401))
        assertFalse(shouldRetryStatusCode(403))
        assertFalse(shouldRetryStatusCode(404))
    }

    @Test
    fun shouldRetryExceptionAllowsTransientErrorsAndRejectsPermanentFailures() {
        assertTrue(shouldRetryException(SocketTimeoutException("timeout")))
        assertTrue(shouldRetryException(ConnectException("refused")))
        assertTrue(shouldRetryException(EOFException("unexpected end of stream")))

        assertFalse(shouldRetryException(SSLHandshakeException("cert failure")))
        assertFalse(shouldRetryException(ProtocolException("bad protocol")))
        assertFalse(shouldRetryException(MalformedURLException("bad url")))
    }

    @Test
    fun computeRetryDelayMsUsesBoundedBackoffAndCapsRetryAfter() {
        assertEquals(250L, computeRetryDelayMs(0, null))
        assertEquals(500L, computeRetryDelayMs(1, null))
        assertEquals(1000L, computeRetryDelayMs(2, null))
        assertEquals(2000L, computeRetryDelayMs(3, null))
        assertEquals(2000L, computeRetryDelayMs(6, null))

        assertEquals(1000L, computeRetryDelayMs(0, "1"))
        assertEquals(5000L, computeRetryDelayMs(0, "60"))
        assertEquals(250L, computeRetryDelayMs(0, "Wed, 21 Oct 2026 07:28:00 GMT"))
    }

    @Test
    fun newCallResponseRetriesTransient503AndEofButDoesNotRetry403() = runBlocking {
        val requests = AtomicInteger(0)
        val server = ServerSocket(0)
        val client = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .build()
        val worker = thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (_: Throwable) {
                    break
                }
                socket.use { s ->
                    val reader = s.getInputStream().bufferedReader()
                    val requestLine = reader.readLine().orEmpty()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val count = requests.incrementAndGet()
                    when {
                        requestLine.contains("/retry-503") && count == 1 -> {
                            s.getOutputStream().write(
                                (
                                    "HTTP/1.1 503 Service Unavailable\r\n" +
                                        "Retry-After: 0\r\n" +
                                        "Content-Length: 4\r\n" +
                                        "Connection: close\r\n\r\nbusy"
                                    ).toByteArray()
                            )
                        }

                        requestLine.contains("/retry-eof") && count == 1 -> {
                            // Close immediately without writing a response to trigger transient EOF.
                        }

                        requestLine.contains("/forbidden") -> {
                            s.getOutputStream().write(
                                (
                                    "HTTP/1.1 403 Forbidden\r\n" +
                                        "Content-Length: 6\r\n" +
                                        "Connection: close\r\n\r\ndenied"
                                    ).toByteArray()
                            )
                        }

                        else -> {
                            s.getOutputStream().write(
                                (
                                    "HTTP/1.1 200 OK\r\n" +
                                        "Content-Length: 2\r\n" +
                                        "Connection: close\r\n\r\nok"
                                    ).toByteArray()
                            )
                        }
                    }
                    s.getOutputStream().flush()
                }
            }
        }
        try {
            val port = server.localPort

            requests.set(0)
            client.newCallResponse(retry = 2) {
                url("http://127.0.0.1:$port/retry-503")
            }.use { res ->
                assertEquals(200, res.code)
                assertEquals("ok", res.body.string())
            }
            assertEquals(2, requests.get())

            requests.set(0)
            client.newCallResponse(retry = 2) {
                url("http://127.0.0.1:$port/retry-eof")
            }.use { res ->
                assertEquals(200, res.code)
                assertEquals("ok", res.body.string())
            }
            assertEquals(2, requests.get())

            requests.set(0)
            client.newCallResponse(retry = 2) {
                url("http://127.0.0.1:$port/forbidden")
            }.use { res ->
                assertEquals(403, res.code)
                assertEquals("denied", res.body.string())
            }
            assertEquals(1, requests.get())
        } finally {
            runCatching { server.close() }
            runCatching { worker.join(1000) }
        }
    }
}
