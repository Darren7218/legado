package io.legado.app.lib.webdav

import android.annotation.SuppressLint
import android.net.Uri
import cn.hutool.core.net.URLDecoder
import io.legado.app.constant.AppLog
import io.legado.app.exception.NoStackTraceException
import io.legado.app.help.http.OkHttpExceptionInterceptor
import io.legado.app.help.http.newCallResponse
import io.legado.app.help.http.text
import io.legado.app.model.analyzeRule.AnalyzeUrl
import io.legado.app.model.analyzeRule.CustomUrl
import io.legado.app.utils.NetworkUtils
import io.legado.app.utils.findNS
import io.legado.app.utils.findNSPrefix
import io.legado.app.utils.printOnDebug
import io.legado.app.utils.toRequestBody
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.ConnectionSpec
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.intellij.lang.annotations.Language
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.MalformedURLException
import java.net.URL
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.TimeUnit

@Suppress("unused", "MemberVisibilityCanBePrivate")
open class WebDav(
    val path: String,
    val authorization: Authorization
) {
    companion object {

        fun fromPath(path: String): WebDav {
            val id = AnalyzeUrl(path).serverID ?: throw WebDavException("没有serverID")
            val authorization = Authorization(id)
            return WebDav(path, authorization)
        }

        @SuppressLint("DateTimeFormatter")
        private val dateTimeFormatter = DateTimeFormatter.RFC_1123_DATE_TIME

        // 指定返回哪些属性
        @Language("xml")
        private const val DIR =
            """<?xml version="1.0"?>
            <a:propfind xmlns:a="DAV:">
                <a:prop>
                    <a:displayname/>
                    <a:resourcetype/>
                    <a:getcontentlength/>
                    <a:creationdate/>
                    <a:getlastmodified/>
                    %s
                </a:prop>
            </a:propfind>"""

        @Language("xml")
        private const val EXISTS =
            """<?xml version="1.0"?>
            <propfind xmlns="DAV:">
               <prop>
                  <resourcetype />
               </prop>
            </propfind>"""

        private const val DEFAULT_CONTENT_TYPE = "application/octet-stream"
        private const val WEBDAV_RETRY_COUNT = 2
        private const val MAX_ERROR_BODY_BYTES = 64 * 1024
        private const val MAX_IN_MEMORY_DOWNLOAD_BYTES = 64 * 1024 * 1024

        private val strictWebDavBaseClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .callTimeout(0, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .connectionSpecs(
                    listOf(
                        ConnectionSpec.MODERN_TLS,
                        ConnectionSpec.COMPATIBLE_TLS,
                        ConnectionSpec.CLEARTEXT,
                    )
                )
                .followRedirects(true)
                .followSslRedirects(true)
                .addInterceptor(OkHttpExceptionInterceptor)
                .build()
        }
    }

    enum class CheckStatus {
        OK, UNAUTHORIZED, NETWORK_ERROR
    }


    private val rawUrl: String = CustomUrl(path).getUrl()
    private val httpUrl: String? = resolveWebDavHttpUrl(rawUrl)
    private val url: URL? = httpUrl?.let { kotlin.runCatching { URL(it) }.getOrNull() }
    private val webDavClient by lazy {
        val authInterceptor = Interceptor { chain ->
            var request = chain.request()
            if (url != null && shouldForwardWebDavAuth(url, request.url.scheme, request.url.host, request.url.port)) {
                request = request
                    .newBuilder()
                    .header(authorization.name, authorization.data)
                    .build()
            }
            chain.proceed(request)
        }
        strictWebDavBaseClient.newBuilder().run {
            callTimeout(0, TimeUnit.SECONDS)
            interceptors().add(0, authInterceptor)
            addNetworkInterceptor(authInterceptor)
            build()
        }
    }
    private val host: String?
        get() = url?.host?.let {
            if (it.startsWith("[")) {
                it.substring(1, it.lastIndex)
            } else {
                it
            }
        }

    /**
     * 获取当前url文件信息
     */
    @Throws(WebDavException::class)
    suspend fun getWebDavFile(): WebDavFile? {
        return propFindResponse(depth = 0)?.let {
            parseBody(it).firstOrNull()
        }
    }

    /**
     * 列出当前路径下的文件
     * @return 文件列表
     */
    @Throws(WebDavException::class)
    suspend fun listFiles(): List<WebDavFile> {
        propFindResponse()?.let { body ->
            val selfNormalized = normalizeWebDavUrlForCompare(httpUrl ?: path)
            return parseBody(body).filter {
                normalizeWebDavUrlForCompare(it.path) != selfNormalized
            }
        }
        return emptyList()
    }

    /**
     * @param propsList 指定列出文件的哪些属性
     */
    @Throws(WebDavException::class)
    private suspend fun propFindResponse(
        propsList: List<String> = emptyList(),
        depth: Int = 1
    ): String? {
        val requestProps = StringBuilder()
        for (p in propsList) {
            requestProps.append("<a:").append(p).append("/>\n")
        }
        val requestPropsStr: String = if (requestProps.toString().isEmpty()) {
            DIR.replace("%s", "")
        } else {
            String.format(DIR, requestProps.toString() + "\n")
        }
        val url = httpUrl ?: return null
        return webDavClient.newCallResponse(retry = WEBDAV_RETRY_COUNT) {
            url(url)
            addHeader("Depth", depth.toString())
            // 添加RequestBody对象，可以只返回的属性。如果设为null，则会返回全部属性
            // 注意：尽量手动指定需要返回的属性。若返回全部属性，可能后由于Prop.java里没有该属性名，而崩溃。
            val requestBody = requestPropsStr.toRequestBody("application/xml; charset=utf-8".toMediaType())
            method("PROPFIND", requestBody)
        }.use { response ->
            checkResult(response)
            response.body.text()
        }
    }

    /**
     * 解析webDav返回的xml
     */
    private fun parseBody(s: String): List<WebDavFile> {
        val list = ArrayList<WebDavFile>()
        val document = kotlin.runCatching {
            Jsoup.parse(s, Parser.xmlParser())
        }.getOrElse {
            Jsoup.parse(s)
        }
        val ns = document.findNSPrefix("DAV:")
        val elements = document.findNS("response", ns)
        val urlStr = httpUrl ?: return list
        val baseUrl = if (urlStr.endsWith("/")) urlStr else "$urlStr/"
        for (element in elements) {
            //依然是优化支持 caddy 自建的 WebDav ，其目录后缀都为“/”, 所以删除“/”的判定，不然无法获取该目录项
            val href = element.findNS("href", ns).firstOrNull()?.text() ?: continue
            val hrefDecode = URLDecoder.decodeForPath(href, Charsets.UTF_8)
            val fileName = hrefDecode.removeSuffix("/").substringAfterLast("/")
            val webDavFile: WebDav
            try {
                val urlName = hrefDecode.ifEmpty {
                    url?.file?.replace("/", "").orEmpty()
                }
                val displayName = element
                    .findNS("displayname", ns)
                    .firstOrNull()?.text()?.takeIf { it.isNotEmpty() }
                    ?: fileName
                val contentType = element
                    .findNS("getcontenttype", ns)
                    .firstOrNull()?.text().orEmpty()
                val resourceType = element
                    .findNS("resourcetype", ns)
                    .firstOrNull()?.html()?.trim().orEmpty()
                val size = kotlin.runCatching {
                    element.findNS("getcontentlength", ns)
                        .firstOrNull()?.text()?.toLong() ?: 0
                }.getOrDefault(0)
                val lastModify: Long = element.findNS("getlastmodified", ns)
                    .firstOrNull()?.text()?.let { parseWebDavTimestamp(it) } ?: 0L
                var fullURL = NetworkUtils.getAbsoluteURL(baseUrl, href)
                if (WebDavFile.isDir(contentType, resourceType) && !fullURL.endsWith("/")) {
                    fullURL += "/"
                }
                val origin = url ?: continue
                val childHttpUrl = fullURL.toHttpUrlOrNull() ?: continue
                if (!shouldForwardWebDavAuth(origin, childHttpUrl.scheme, childHttpUrl.host, childHttpUrl.port)) {
                    continue
                }
                webDavFile = WebDavFile(
                    fullURL,
                    authorization,
                    displayName = displayName,
                    urlName = urlName,
                    size = size,
                    contentType = contentType,
                    resourceType = resourceType,
                    lastModify = lastModify
                )
                list.add(webDavFile)
            } catch (e: MalformedURLException) {
                e.printOnDebug()
            }
        }
        return list
    }

    /**
     * 文件是否存在
     */
    suspend fun exists(): Boolean {
        val url = httpUrl ?: return false
        return kotlin.runCatching {
            return webDavClient.newCallResponse(retry = WEBDAV_RETRY_COUNT) {
                url(url)
                addHeader("Depth", "0")
                val requestBody = EXISTS.toRequestBody("application/xml".toMediaType())
                method("PROPFIND", requestBody)
            }.use { it.isSuccessful }
        }.onFailure {
            currentCoroutineContext().ensureActive()
        }.getOrDefault(false)
    }

    /**
     * 检查用户名密码是否有效
     */
    suspend fun check(): Boolean {
        val requestUrl = httpUrl ?: return false
        return runCatching {
            checkStatus() == CheckStatus.OK
        }.getOrDefault(false)
    }

    suspend fun checkStatus(): CheckStatus {
        val requestUrl = httpUrl ?: return CheckStatus.NETWORK_ERROR
        return kotlin.runCatching {
            webDavClient.newCallResponse(retry = WEBDAV_RETRY_COUNT) {
                url(requestUrl)
                addHeader("Depth", "0")
                val requestBody = EXISTS.toRequestBody("application/xml".toMediaType())
                method("PROPFIND", requestBody)
            }.use { response ->
                when {
                    response.code == 401 || response.code == 403 -> CheckStatus.UNAUTHORIZED
                    response.isSuccessful || response.code == 404 -> CheckStatus.OK
                    else -> CheckStatus.NETWORK_ERROR
                }
            }
        }.onFailure {
            currentCoroutineContext().ensureActive()
        }.getOrDefault(CheckStatus.NETWORK_ERROR)
    }

    /**
     * 根据自己的URL，在远程处创建对应的文件夹
     * @return 是否创建成功
     */
    suspend fun makeAsDir(): Boolean {
        val url = httpUrl ?: return false
        //防止报错
        return kotlin.runCatching {
            if (!exists()) {
                webDavClient.newCallResponse {
                    url(url)
                    method("MKCOL", null)
                }.use {
                    checkResult(it)
                }
            }
        }.onFailure {
            currentCoroutineContext().ensureActive()
            AppLog.put("WebDav创建目录失败\n${it.localizedMessage}", it)
        }.isSuccess
    }

    /**
     * 下载到本地
     * @param savedPath       本地的完整路径，包括最后的文件名
     * @param replaceExisting 是否替换本地的同名文件
     */
    @Throws(WebDavException::class)
    suspend fun downloadTo(savedPath: String, replaceExisting: Boolean) {
        val file = File(savedPath)
        if (file.exists() && !replaceExisting) {
            return
        }
        downloadInputStream().use { byteStream ->
            writeStreamAtomically(byteStream, file)
        }
    }

    /**
     * 下载文件,返回ByteArray
     */
    @Throws(WebDavException::class)
    suspend fun download(): ByteArray {
        return downloadInputStream().use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0L
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                total += read
                if (total > MAX_IN_MEMORY_DOWNLOAD_BYTES) {
                    throw WebDavException("WebDav文件过大，超过内存下载上限")
                }
                out.write(buf, 0, read)
            }
            out.toByteArray()
        }
    }

    /**
     * 上传文件
     */
    @Throws(WebDavException::class)
    suspend fun upload(
        localPath: String,
        contentType: String = DEFAULT_CONTENT_TYPE,
        overwrite: Boolean = true,
    ) {
        upload(File(localPath), contentType, overwrite)
    }

    @Throws(WebDavException::class)
    suspend fun upload(
        file: File,
        contentType: String = DEFAULT_CONTENT_TYPE,
        overwrite: Boolean = true,
    ) {
        kotlin.runCatching {
            withContext(IO) {
                if (!file.exists()) throw WebDavException("文件不存在")
                // 务必注意RequestBody不要嵌套，不然上传时内容可能会被追加多余的文件信息
                val fileBody = file.asRequestBody(contentType.toMediaType())
                val url = httpUrl ?: throw WebDavException("url不能为空")
                webDavClient.newCallResponse(retry = WEBDAV_RETRY_COUNT) {
                    url(url)
                    if (!overwrite) addHeader("If-None-Match", "*")
                    put(fileBody)
                }.use {
                    checkResult(it)
                }
            }
        }.onFailure {
            currentCoroutineContext().ensureActive()
            AppLog.put("WebDav上传失败\n${it.localizedMessage}", it)
            throw WebDavException(
                "WebDav上传失败\n${it.localizedMessage}",
                (it as? WebDavException)?.responseCode,
            )
        }
    }

    @Throws(WebDavException::class)
    suspend fun upload(byteArray: ByteArray, contentType: String = DEFAULT_CONTENT_TYPE) {
        // 务必注意RequestBody不要嵌套，不然上传时内容可能会被追加多余的文件信息
        kotlin.runCatching {
            withContext(IO) {
                val fileBody = byteArray.toRequestBody(contentType.toMediaType())
                val url = httpUrl ?: throw NoStackTraceException("url不能为空")
                webDavClient.newCallResponse(retry = WEBDAV_RETRY_COUNT) {
                    url(url)
                    put(fileBody)
                }.use {
                    checkResult(it)
                }
            }
        }.onFailure {
            currentCoroutineContext().ensureActive()
            AppLog.put("WebDav上传失败\n${it.localizedMessage}", it)
            throw WebDavException(
                "WebDav上传失败\n${it.localizedMessage}",
                (it as? WebDavException)?.responseCode,
            )
        }
    }

    @Throws(WebDavException::class)
    suspend fun upload(
        uri: Uri,
        contentType: String = DEFAULT_CONTENT_TYPE,
        overwrite: Boolean = true,
    ) {
        // 务必注意RequestBody不要嵌套，不然上传时内容可能会被追加多余的文件信息
        kotlin.runCatching {
            withContext(IO) {
                val fileBody = uri.toRequestBody(contentType.toMediaType())
                val url = httpUrl ?: throw NoStackTraceException("url不能为空")
                webDavClient.newCallResponse {
                    url(url)
                    if (!overwrite) addHeader("If-None-Match", "*")
                    put(fileBody)
                }.use {
                    checkResult(it)
                }
            }
        }.onFailure {
            currentCoroutineContext().ensureActive()
            AppLog.put("WebDav上传失败\n${it.localizedMessage}", it)
            throw WebDavException(
                "WebDav上传失败\n${it.localizedMessage}",
                (it as? WebDavException)?.responseCode,
            )
        }
    }

    @Throws(WebDavException::class)
    suspend fun downloadInputStream(): InputStream {
        val url = httpUrl ?: throw WebDavException("WebDav下载出错\nurl为空")
        val response = webDavClient.newCallResponse(retry = WEBDAV_RETRY_COUNT) {
            url(url)
        }
        try {
            checkResult(response)
        } catch (error: Throwable) {
            response.close()
            throw error
        }
        return response.body.byteStream()
    }

    /**
     * 移除文件/文件夹
     */
    suspend fun delete(): Boolean {
        val url = httpUrl ?: return false
        //防止报错
        return kotlin.runCatching {
            webDavClient.newCallResponse {
                url(url)
                method("DELETE", null)
            }.use {
                checkResult(it)
            }
        }.onFailure {
            currentCoroutineContext().ensureActive()
            AppLog.put("WebDav删除失败\n${it.localizedMessage}", it)
        }.isSuccess
    }

    /**
     * 检测返回结果是否正确
     */
    private fun checkResult(response: Response) {
        if (!response.isSuccessful) {
            val body = readBoundedErrorBody(response)
            if (response.code == 401) {
                val headers = response.headers("WWW-Authenticate")
                val supportBasicAuth = headers.any {
                    it.startsWith("Basic", ignoreCase = true)
                }
                if (headers.isNotEmpty() && !supportBasicAuth) {
                    AppLog.put("服务器不支持BasicAuth认证")
                }
            }

            if (body.isNotBlank()) {
                val document = kotlin.runCatching {
                    Jsoup.parse(body, Parser.xmlParser())
                }.getOrElse {
                    Jsoup.parse(body)
                }
                val exception = document.getElementsByTag("s:exception").firstOrNull()?.text()
                val message = document.getElementsByTag("s:message").firstOrNull()?.text()
                if (exception == "ObjectNotFound") {
                    throw ObjectNotFoundException(
                        message ?: "$path doesn't exist. code:${response.code}",
                        response.code,
                    )
                }
                if (!message.isNullOrBlank()) {
                    throw WebDavException(message, response.code)
                }
            }
            if (response.message.isNotBlank()) {
                throw WebDavException(
                    "${url}\n${response.code}:${response.message}",
                    response.code,
                )
            }
            throw WebDavException(
                "未知错误 code:${response.code}",
                response.code,
            )
        }
    }

    private fun readBoundedErrorBody(response: Response): String {
        return kotlin.runCatching {
            response.body.byteStream().use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(4096)
                var remaining = MAX_ERROR_BODY_BYTES
                while (remaining > 0) {
                    val read = input.read(buf, 0, minOf(buf.size, remaining))
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    remaining -= read
                }
                out.toString(Charsets.UTF_8.name())
            }
        }.getOrDefault("")
    }

}

internal fun parseWebDavTimestamp(raw: String): Long {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return 0L
    return kotlin.runCatching {
        ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
    }.recoverCatching {
        OffsetDateTime.parse(trimmed).toInstant().toEpochMilli()
    }.recoverCatching {
        Instant.parse(trimmed).toEpochMilli()
    }.getOrDefault(0L)
}

internal fun normalizeWebDavUrlForCompare(raw: String): String {
    val resolved = resolveWebDavHttpUrl(raw) ?: raw
    val parsed = resolved.toHttpUrlOrNull() ?: return resolved.trimEnd('/')
    val normalizedPath = parsed.encodedPath.trimEnd('/')
    return "${parsed.scheme}://${parsed.host}:${parsed.port}$normalizedPath"
}

internal fun shouldForwardWebDavAuth(
    originUrl: URL,
    targetScheme: String,
    targetHost: String,
    targetPort: Int,
): Boolean {
    val originHost = originUrl.host?.let {
        if (it.startsWith("[") && it.endsWith("]")) it.substring(1, it.lastIndex) else it
    } ?: return false
    if (!targetHost.equals(originHost, ignoreCase = true)) return false
    if (!targetScheme.equals(originUrl.protocol, ignoreCase = true)) return false
    val originPort = if (originUrl.port != -1) originUrl.port else originUrl.defaultPort
    return originPort == targetPort
}

internal fun resolveWebDavHttpUrl(rawUrl: String): String? {
    val normalized = when {
        rawUrl.startsWith("davs://", ignoreCase = true) -> "https://" + rawUrl.substring(7)
        rawUrl.startsWith("dav://", ignoreCase = true) -> "http://" + rawUrl.substring(6)
        else -> rawUrl
    }
    return kotlin.runCatching {
        normalized.toHttpUrl().toString()
    }.getOrNull()
}

internal fun writeStreamAtomically(input: InputStream, destFile: File) {
    val targetDir = destFile.parentFile ?: File(".")
    check(targetDir.isDirectory || targetDir.mkdirs()) {
        "Cannot create target directory: ${targetDir.absolutePath}"
    }
    val tempFile = File(targetDir, "${destFile.name}.tmp.${UUID.randomUUID()}")
    var succeeded = false
    try {
        FileOutputStream(tempFile).use { output ->
            input.copyTo(output)
            output.fd.sync()
        }
        if (tempFile.renameTo(destFile)) {
            succeeded = true
            return
        }
        if (destFile.exists()) {
            val previousFile = File(targetDir, "${destFile.name}.bak.${UUID.randomUUID()}")
            if (!destFile.renameTo(previousFile)) {
                throw IOException("Failed to rotate existing file: ${destFile.name}")
            }
            if (tempFile.renameTo(destFile)) {
                previousFile.delete()
                succeeded = true
                return
            }
            previousFile.renameTo(destFile)
            throw IOException("Failed to replace file: ${destFile.name}")
        }
        throw IOException("Failed to move downloaded file into place: ${destFile.name}")
    } finally {
        if (!succeeded) {
            tempFile.delete()
        }
    }
}
