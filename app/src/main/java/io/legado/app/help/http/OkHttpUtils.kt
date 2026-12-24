package io.legado.app.help.http

import io.legado.app.utils.EncodingDetect
import io.legado.app.utils.GSON
import io.legado.app.utils.Utf8BomUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.internal.http.RealResponseBody
import okio.buffer
import okio.source
import java.io.File
import java.io.IOException
import java.net.MalformedURLException
import java.net.ProtocolException
import java.nio.charset.Charset
import java.util.zip.ZipInputStream
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal fun shouldRetryStatusCode(code: Int): Boolean {
    return code == 408 || code == 429 || code in 500..599
}

internal fun shouldRetryException(error: IOException): Boolean {
    return error !is SSLException &&
        error !is ProtocolException &&
        error !is MalformedURLException
}

internal fun computeRetryDelayMs(attempt: Int, retryAfterHeader: String?): Long {
    val retryAfterSeconds = retryAfterHeader?.trim()?.toLongOrNull()
    if (retryAfterSeconds != null && retryAfterSeconds >= 0L) {
        return (retryAfterSeconds * 1000L).coerceIn(0L, 5_000L)
    }
    return (250L shl attempt.coerceIn(0, 4)).coerceAtMost(2_000L)
}

suspend fun OkHttpClient.newCallResponse(
    retry: Int = 0,
    builder: Request.Builder.() -> Unit
): Response {
    val requestBuilder = Request.Builder()
    requestBuilder.apply(builder)
    val initialRequest = requestBuilder.build()
    var retriesRemaining = if (initialRequest.body?.isOneShot() == true) {
        0
    } else {
        retry.coerceIn(0, 5)
    }
    var attempt = 0
    while (true) {
        val request = if (attempt == 0) initialRequest else requestBuilder.build()
        val response = try {
            newCall(request).await()
        } catch (e: IOException) {
            if (retriesRemaining == 0 || !shouldRetryException(e)) {
                throw e
            }
            val delayMs = computeRetryDelayMs(attempt, null)
            attempt++
            retriesRemaining--
            delay(delayMs)
            continue
        }
        if (response.isSuccessful ||
            response.code in 300..399 ||
            retriesRemaining == 0 ||
            !shouldRetryStatusCode(response.code)
        ) {
            return response
        }
        val delayMs = computeRetryDelayMs(attempt, response.header("Retry-After"))
        response.close()
        attempt++
        retriesRemaining--
        delay(delayMs)
    }
}

suspend fun OkHttpClient.newCallResponseBody(
    retry: Int = 0,
    builder: Request.Builder.() -> Unit
): ResponseBody {
    return newCallResponse(retry, builder).body
}

suspend fun OkHttpClient.newCallStrResponse(
    retry: Int = 0,
    builder: Request.Builder.() -> Unit
): StrResponse {
    val response = newCallResponse(retry, builder)
    return try {
        StrResponse(response, response.body.text())
    } catch (e: Throwable) {
        response.close()
        throw e
    }
}

suspend fun Call.await(): Response = suspendCancellableCoroutine { block ->

    block.invokeOnCancellation {
        cancel()
    }

    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            block.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            block.resume(response) { _, value, _ -> value.close() }
        }
    })

}

internal fun readBoundedBytes(body: ResponseBody, maxBytes: Long): ByteArray {
    return body.use { responseBody ->
        if (responseBody.contentLength() > maxBytes) {
            throw java.io.IOException("Response body exceeds limit of $maxBytes bytes")
        }
        responseBody.byteStream().use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    throw java.io.IOException("Response body exceeds limit of $maxBytes bytes")
                }
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
    }
}

private const val MAX_RESPONSE_TEXT_BYTES = 32L * 1024 * 1024

fun ResponseBody.text(encode: String? = null): String {
    val responseBytes = Utf8BomUtils.removeUTF8BOM(readBoundedBytes(this, MAX_RESPONSE_TEXT_BYTES))
    val explicitCharset = encode?.trim()?.takeIf { it.isNotEmpty() }

    if (explicitCharset != null) {
        val resolved = runCatching { Charset.forName(explicitCharset) }.getOrNull()
        if (resolved != null) {
            return String(responseBytes, resolved)
        }
    }

    //根据http头判断
    contentType()?.charset()?.let { charset ->
        return String(responseBytes, charset)
    }

    //根据内容判断
    val detected = EncodingDetect.getHtmlEncode(responseBytes)
    val resolved = runCatching { Charset.forName(detected) }.getOrDefault(Charsets.UTF_8)
    return String(responseBytes, resolved)
}

fun ResponseBody.decompressed(): ResponseBody {
    val contentType = contentType()?.toString()
    if (contentType != "application/zip") {
        return this
    }
    val source = ZipInputStream(byteStream()).apply {
        try {
            nextEntry
        } catch (e: Exception) {
            close()
            throw e
        }
    }.source().buffer()
    return RealResponseBody(null, -1, source)
}

fun Request.Builder.addHeaders(headers: Map<String, String>) {
    headers.forEach {
        addHeader(it.key, it.value)
    }
}

fun Request.Builder.get(url: String, queryMap: Map<String, String>, encoded: Boolean = false) {
    val httpBuilder = url.toHttpUrl().newBuilder()
    queryMap.forEach {
        if (encoded) {
            httpBuilder.addEncodedQueryParameter(it.key, it.value)
        } else {
            httpBuilder.addQueryParameter(it.key, it.value)
        }
    }
    url(httpBuilder.build())
}

fun Request.Builder.get(url: String, encodedQuery: String?) {
    val httpBuilder = url.toHttpUrl().newBuilder()
    httpBuilder.encodedQuery(encodedQuery)
    url(httpBuilder.build())
}

private val formContentType = "application/x-www-form-urlencoded".toMediaType()

fun Request.Builder.postForm(encodedForm: String) {
    post(encodedForm.toRequestBody(formContentType))
}

@Suppress("unused")
fun Request.Builder.postForm(form: Map<String, String>, encoded: Boolean = false) {
    val formBody = FormBody.Builder()
    form.forEach {
        if (encoded) {
            formBody.addEncoded(it.key, it.value)
        } else {
            formBody.add(it.key, it.value)
        }
    }
    post(formBody.build())
}

internal data class MultipartFilePart(
    val fileName: String,
    val file: Any?,
    val contentType: String?,
)

fun Request.Builder.postMultipart(type: String?, form: Map<String, Any>) {
    val multipartBody = MultipartBody.Builder()
    type?.let {
        multipartBody.setType(type.toMediaType())
    }
    form.forEach {
        when (val value = it.value) {
            is MultipartFilePart -> {
                val mediaType = value.contentType?.toMediaType()
                val requestBody = when (val file = value.file) {
                    is File -> file.asRequestBody(mediaType)
                    is ByteArray -> file.toRequestBody(mediaType)
                    is String -> file.toRequestBody(mediaType)
                    else -> GSON.toJson(file).toRequestBody(mediaType)
                }
                multipartBody.addFormDataPart(it.key, value.fileName, requestBody)
            }

            is Map<*, *> -> {
                val fileName = value["fileName"] as? String
                if (fileName != null && value.containsKey("file")) {
                    val file = value["file"]
                    val mediaType = (value["contentType"] as? String)?.toMediaType()
                    val requestBody = when (file) {
                        is File -> file.asRequestBody(mediaType)
                        is ByteArray -> file.toRequestBody(mediaType)
                        is String -> file.toRequestBody(mediaType)
                        else -> GSON.toJson(file).toRequestBody(mediaType)
                    }
                    multipartBody.addFormDataPart(it.key, fileName, requestBody)
                } else {
                    multipartBody.addFormDataPart(it.key, GSON.toJson(value))
                }
            }

            else -> multipartBody.addFormDataPart(it.key, it.value.toString())
        }
    }
    post(multipartBody.build())
}

fun Request.Builder.postJson(json: String?) {
    json?.let {
        val requestBody = json.toRequestBody("application/json; charset=UTF-8".toMediaType())
        post(requestBody)
    }
}
