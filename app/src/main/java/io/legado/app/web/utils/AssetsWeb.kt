package io.legado.app.web.utils

import android.content.res.AssetManager
import android.text.TextUtils
import fi.iki.elonen.NanoHTTPD
import splitties.init.appCtx
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException


class AssetsWeb(rootPath: String) {
    private val assetManager: AssetManager = appCtx.assets
    private var rootPath = "web"

    init {
        if (!TextUtils.isEmpty(rootPath)) {
            this.rootPath = rootPath
        }
    }

    @Throws(IOException::class)
    fun getResponse(path: String): NanoHTTPD.Response {
        val normalized = resolveSafeAssetPath(rootPath, path) ?: return NanoHTTPD.newFixedLengthResponse(
            NanoHTTPD.Response.Status.NOT_FOUND,
            "text/plain; charset=utf-8",
            "Not Found"
        )
        val inputStream = try {
            assetManager.open(normalized)
        } catch (_: FileNotFoundException) {
            return NanoHTTPD.newFixedLengthResponse(
                NanoHTTPD.Response.Status.NOT_FOUND,
                "text/plain; charset=utf-8",
                "Not Found"
            )
        }
        return try {
            NanoHTTPD.newChunkedResponse(
                NanoHTTPD.Response.Status.OK,
                getMimeType(normalized),
                inputStream
            )
        } catch (t: Throwable) {
            runCatching { inputStream.close() }
            throw t
        }
    }

    internal fun getMimeType(path: String): String {
        val ext = path.substringAfterLast('/', path)
            .substringAfterLast('.', "")
            .lowercase()
        return when (ext) {
            "html", "htm" -> "text/html"
            "js", "mjs" -> "text/javascript"
            "css" -> "text/css"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "ico" -> "image/x-icon"
            "json", "map" -> "application/json"
            "woff" -> "font/woff"
            "woff2" -> "font/woff2"
            "ttf" -> "font/ttf"
            else -> "application/octet-stream"
        }
    }
}

internal fun resolveSafeAssetPath(rootPath: String, requestPath: String): String? {
    if (requestPath.indexOf('\u0000') >= 0 || requestPath.indexOf('\\') >= 0) {
        return null
    }
    val cleanRoot = rootPath.trim('/').ifEmpty { "web" }
    val segments = requestPath.split('/').filter { it.isNotEmpty() }
    if (segments.any { it == "." || it == ".." }) {
        return null
    }
    if (segments.isEmpty()) {
        return null
    }
    return (listOf(cleanRoot) + segments).joinToString("/")
}
