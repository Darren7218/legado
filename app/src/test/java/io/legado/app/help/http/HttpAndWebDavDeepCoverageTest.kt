package io.legado.app.help.http

import io.legado.app.lib.webdav.Authorization
import io.legado.app.lib.webdav.WebDav
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPOutputStream

class HttpAndWebDavDeepCoverageTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private data class HttpReq(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: ByteArray,
    )

    private data class HttpResp(
        val status: Int,
        val reason: String = "OK",
        val headers: Map<String, String> = emptyMap(),
        val body: ByteArray = ByteArray(0),
    )

    private class MiniHttpServer(
        private val handler: (HttpReq) -> HttpResp,
    ) : AutoCloseable {
        private val running = AtomicBoolean(true)
        private val server = ServerSocket(0, 16, InetAddress.getLoopbackAddress())
        val port: Int get() = server.localPort

        private val thread = Thread {
            while (running.get()) {
                val sock = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                Thread {
                    sock.use { client ->
                        val input = BufferedInputStream(client.getInputStream())
                        val out = client.getOutputStream()
                        val req = readHttpRequest(input) ?: return@use
                        val resp = handler(req)
                        val head = buildString {
                            append("HTTP/1.1 ${resp.status} ${resp.reason}\r\n")
                            append("Content-Length: ${resp.body.size}\r\n")
                            append("Connection: close\r\n")
                            resp.headers.forEach { (k, v) -> append("$k: $v\r\n") }
                            append("\r\n")
                        }
                        out.write(head.toByteArray(StandardCharsets.US_ASCII))
                        if (resp.body.isNotEmpty()) {
                            out.write(resp.body)
                        }
                        out.flush()
                    }
                }.start()
            }
        }.apply {
            isDaemon = true
            start()
        }

        private fun readHttpRequest(input: BufferedInputStream): HttpReq? {
            val headerBytes = ByteArrayOutputStream()
            var state = 0
            while (true) {
                val b = input.read()
                if (b == -1) return null
                headerBytes.write(b)
                state = when {
                    state == 0 && b == '\r'.code -> 1
                    state == 1 && b == '\n'.code -> 2
                    state == 2 && b == '\r'.code -> 3
                    state == 3 && b == '\n'.code -> 4
                    b == '\r'.code -> 1
                    else -> 0
                }
                if (state == 4) break
            }
            val lines = headerBytes.toString(StandardCharsets.US_ASCII.name())
                .split("\r\n")
                .filter { it.isNotEmpty() }
            if (lines.isEmpty()) return null
            val parts = lines[0].split(" ")
            val method = parts[0]
            val path = parts[1].substringBefore("?")
            val headers = LinkedHashMap<String, String>()
            for (i in 1 until lines.size) {
                val idx = lines[i].indexOf(':')
                if (idx > 0) {
                    headers[lines[i].substring(0, idx).trim().lowercase()] =
                        lines[i].substring(idx + 1).trim()
                }
            }
            val contentLen = headers["content-length"]?.toIntOrNull() ?: 0
            val body = ByteArray(contentLen)
            var read = 0
            while (read < contentLen) {
                val n = input.read(body, read, contentLen - read)
                if (n <= 0) break
                read += n
            }
            return HttpReq(method, path, headers, body)
        }

        override fun close() {
            running.set(false)
            runCatching { server.close() }
            thread.join(1_000)
        }
    }

    @Test
    fun cookieManager_prunesMergesAndFormatsCookies() {
        assertEquals(
            "a=1; b=3",
            CookieManager.mergeCookies("a=1; b=2", "b=3"),
        )
        assertEquals(
            "b=2",
            CookieManager.pruneCookieKeys("a=1; b=2; c=3", setOf("a", "c")),
        )
        val mergedMap = CookieManager.mergeCookiesToMap("k1=v1", null, "k2=v2")
        assertEquals("v1", mergedMap["k1"])
        assertEquals("v2", mergedMap["k2"])
    }

    @Test
    fun okHttpUtils_retryPolicyBuildersDecompressionAndEncodingWork() {
        assertTrue(shouldRetryStatusCode(429))
        assertTrue(shouldRetryStatusCode(503))
        assertFalse(shouldRetryStatusCode(404))
        assertTrue(shouldRetryException(SocketTimeoutException("timeout")))
        assertTrue(shouldRetryException(IOException("other")))
        assertFalse(shouldRetryException(java.net.MalformedURLException("bad url")))
        assertTrue(computeRetryDelayMs(0, "2") >= 2_000L)
        assertTrue(computeRetryDelayMs(1, null) > 0L)

        val req = Request.Builder()
            .apply {
                addHeaders(mapOf("X-Test" to "1"))
                get("https://example.com/search", mapOf("q" to "hello world"), encoded = false)
            }
            .build()
        assertEquals("1", req.header("X-Test"))
        assertTrue(req.url.toString().contains("q=hello"))

        val postFormReq = Request.Builder()
            .url("https://example.com/submit")
            .apply { postForm(mapOf("k" to "v"), encoded = false) }
            .build()
        assertEquals("POST", postFormReq.method)

        val jsonReq = Request.Builder()
            .url("https://example.com/json")
            .apply { postJson("{\"ok\":true}") }
            .build()
        assertTrue(jsonReq.body?.contentType().toString().contains("application/json"))

        val gbkBytes = "中文测试".toByteArray(charset("GBK"))
        assertEquals("中文测试", gbkBytes.toResponseBody().text("GBK"))

        val raw = "compressed body".toByteArray()
        val zipBytes = ByteArrayOutputStream().use { out ->
            java.util.zip.ZipOutputStream(out).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("body.txt"))
                zos.write(raw)
                zos.closeEntry()
            }
            out.toByteArray()
        }
        assertArrayEquals(raw, zipBytes.toResponseBody("application/zip".toMediaType()).decompressed().bytes())
    }

    @Test
    fun socks5Proxy_resolvesSyntheticDnsAndRejectsBrokenHandshake() {
        val addrs = socks5ProxyDns.lookup("proxy-target.example")
        assertEquals(1, addrs.size)
        assertEquals("proxy-target.example", addrs[0].hostName)

        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val port = server.localPort
            val worker = Thread {
                server.accept().use { client ->
                    client.getInputStream().read()
                    client.getOutputStream().write(byteArrayOf(0x04, 0x00))
                }
            }
            worker.start()
            val factory = Socks5SocketFactory(
                "127.0.0.1",
                port,
                ProxyCredentials("user", "pass"),
            )
            assertThrows(IOException::class.java) {
                factory.createSocket("target.example", 80)
            }
            worker.join(2_000)
        }
    }

    @Test
    fun obsoleteUrlFactory_executesGetPostHeadersAndErrorStreamsOverHttp() {
        MiniHttpServer { req ->
            when (req.path) {
                "/ok" -> HttpResp(
                    status = 200,
                    headers = mapOf("X-Server" to "ok"),
                    body = "method=${req.method};hdr=${req.headers["x-custom"]}".toByteArray(),
                )
                "/err" -> HttpResp(
                    status = 400,
                    reason = "Bad Request",
                    body = "bad-request".toByteArray(),
                )
                else -> HttpResp(status = 404, reason = "Not Found")
            }
        }.use { server ->
            val factory = ObsoleteUrlFactory(OkHttpClient())

            val conn = factory.open(URL("http://127.0.0.1:${server.port}/ok"))
            conn.setRequestProperty("X-Custom", "abc")
            assertEquals(200, conn.responseCode)
            assertEquals("ok", conn.getHeaderField("X-Server"))
            assertEquals("method=GET;hdr=abc", conn.inputStream.bufferedReader().readText())
            conn.disconnect()

            val post = factory.open(URL("http://127.0.0.1:${server.port}/ok"))
            post.requestMethod = "POST"
            post.doOutput = true
            post.outputStream.use { it.write("body".toByteArray()) }
            assertEquals(200, post.responseCode)
            assertTrue(post.inputStream.bufferedReader().readText().startsWith("method=POST"))
            post.disconnect()

            val errConn = factory.open(URL("http://127.0.0.1:${server.port}/err"))
            assertEquals(400, errConn.responseCode)
            assertEquals("bad-request", errConn.errorStream.bufferedReader().readText())
            errConn.disconnect()
        }
    }

    @Test
    fun webDav_supportsPropFindUploadDownloadExistsMkcolAndDeleteOverHttp() = runBlocking {
        val files = ConcurrentHashMap<String, ByteArray>()
        files["/dav/hello.txt"] = "initial-dav".toByteArray(StandardCharsets.UTF_8)

        MiniHttpServer { req ->
            when (req.method.uppercase()) {
                "PROPFIND" -> {
                    val xml = """
                        <?xml version="1.0" encoding="utf-8"?>
                        <D:multistatus xmlns:D="DAV:">
                          <D:response>
                            <D:href>/dav/</D:href>
                            <D:propstat><D:prop>
                              <D:displayname>dav</D:displayname>
                              <D:resourcetype><D:collection/></D:resourcetype>
                            </D:prop></D:propstat>
                          </D:response>
                          <D:response>
                            <D:href>/dav/hello.txt</D:href>
                            <D:propstat><D:prop>
                              <D:displayname>hello.txt</D:displayname>
                              <D:getcontentlength>${files["/dav/hello.txt"]?.size ?: 0}</D:getcontentlength>
                              <D:resourcetype/>
                            </D:prop></D:propstat>
                          </D:response>
                        </D:multistatus>
                    """.trimIndent().toByteArray(StandardCharsets.UTF_8)
                    HttpResp(207, "Multi-Status", mapOf("Content-Type" to "application/xml"), xml)
                }
                "PUT" -> {
                    files[req.path] = req.body
                    HttpResp(201, "Created")
                }
                "GET" -> {
                    val data = files[req.path]
                    if (data == null) HttpResp(404, "Not Found") else HttpResp(200, "OK", emptyMap(), data)
                }
                "MKCOL" -> HttpResp(201, "Created")
                "DELETE" -> {
                    files.remove(req.path)
                    HttpResp(204, "No Content")
                }
                else -> HttpResp(200, "OK")
            }
        }.use { server ->
            val auth = Authorization("u", "p")
            val dirDav = WebDav("http://127.0.0.1:${server.port}/dav/", auth)
            assertTrue(dirDav.exists())
            assertEquals(WebDav.CheckStatus.OK, dirDav.checkStatus())
            val listed = dirDav.listFiles()
            assertTrue(listed.any { it.displayName == "hello.txt" })

            val fileDav = WebDav("http://127.0.0.1:${server.port}/dav/uploaded.txt", auth)
            fileDav.upload("uploaded-content".toByteArray(StandardCharsets.UTF_8))
            assertEquals("uploaded-content", String(fileDav.download(), StandardCharsets.UTF_8))

            val saved = tempFolder.newFile("downloaded.txt")
            fileDav.downloadTo(saved.absolutePath, replaceExisting = true)
            assertEquals("uploaded-content", saved.readText())
            assertTrue(fileDav.delete())

            val subDir = WebDav("http://127.0.0.1:${server.port}/dav/newdir/", auth)
            assertTrue(subDir.makeAsDir())
        }
    }
}
