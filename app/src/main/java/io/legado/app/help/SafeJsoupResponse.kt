package io.legado.app.help

import org.jsoup.Connection
import org.jsoup.nodes.Document
import org.jsoup.parser.StreamParser
import java.io.BufferedInputStream
import java.net.URL

/**
 * Rhino-visible delegating adapter for [Connection.Response] so `org.jsoup.helper`
 * can stay blocked by `RhinoClassShutter` while `java.get/head/post` remain usable.
 */
class SafeJsoupResponse(
    private val delegate: Connection.Response,
) : Connection.Response {
    override fun url(): URL = delegate.url()
    override fun url(url: URL): Connection.Response = apply { delegate.url(url) }
    override fun method(): Connection.Method = delegate.method()
    override fun method(method: Connection.Method): Connection.Response = apply { delegate.method(method) }
    override fun header(name: String): String? = delegate.header(name)
    override fun headers(name: String): List<String> = delegate.headers(name)
    override fun header(name: String, value: String): Connection.Response = apply { delegate.header(name, value) }
    override fun addHeader(name: String, value: String): Connection.Response = apply { delegate.addHeader(name, value) }
    override fun hasHeader(name: String): Boolean = delegate.hasHeader(name)
    override fun hasHeaderWithValue(name: String, value: String): Boolean = delegate.hasHeaderWithValue(name, value)
    override fun removeHeader(name: String): Connection.Response = apply { delegate.removeHeader(name) }
    override fun headers(): Map<String, String> = delegate.headers()
    override fun multiHeaders(): Map<String, List<String>> = delegate.multiHeaders()
    override fun cookie(name: String): String? = delegate.cookie(name)
    override fun cookie(name: String, value: String): Connection.Response = apply { delegate.cookie(name, value) }
    override fun hasCookie(name: String): Boolean = delegate.hasCookie(name)
    override fun removeCookie(name: String): Connection.Response = apply { delegate.removeCookie(name) }
    override fun cookies(): Map<String, String> = delegate.cookies()
    override fun statusCode(): Int = delegate.statusCode()
    override fun statusMessage(): String = delegate.statusMessage()
    override fun charset(): String? = delegate.charset()
    override fun charset(charset: String): Connection.Response = apply { delegate.charset(charset) }
    override fun contentType(): String? = delegate.contentType()
    override fun parse(): Document = delegate.parse()
    override fun readBody(): String = delegate.readBody()
    override fun body(): String = delegate.body()
    override fun bodyAsBytes(): ByteArray = delegate.bodyAsBytes()
    override fun readFully(): Connection.Response = apply { delegate.readFully() }
    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun bufferUp(): Connection.Response = apply { delegate.bufferUp() }
    override fun bodyStream(): BufferedInputStream = delegate.bodyStream()
    override fun streamParser(): StreamParser = delegate.streamParser()
}
