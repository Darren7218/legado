package io.legado.app.help

import androidx.annotation.Keep
import io.legado.app.exception.NoStackTraceException
import io.legado.app.model.analyzeRule.AnalyzeRule
import io.legado.app.model.analyzeRule.AnalyzeRule.Companion.setCoroutineContext
import io.legado.app.model.analyzeRule.AnalyzeUrl
import io.legado.app.utils.ACache
import io.legado.app.utils.FileUtils
import io.legado.app.utils.GSON
import io.legado.app.utils.compress.ZipUtils
import io.legado.app.utils.createFileReplace
import io.legado.app.utils.externalCache
import io.legado.app.utils.fromJsonArray
import io.legado.app.utils.fromJsonObject
import kotlinx.coroutines.currentCoroutineContext
import splitties.init.appCtx
import java.io.File

@Suppress("MemberVisibilityCanBePrivate")
object DirectLinkUpload {

    const val ruleFileName = "directLinkUploadRule.json"

    @Throws(NoStackTraceException::class)
    suspend fun upLoad(
        fileName: String,
        file: Any,
        contentType: String,
        rule: Rule = getRule()
    ): String {
        val url = rule.uploadUrl
        if (url.isBlank()) {
            throw NoStackTraceException("上传url未配置")
        }
        val downloadUrlRule = rule.downloadUrlRule
        if (downloadUrlRule.isBlank()) {
            throw NoStackTraceException("下载地址规则未配置")
        }
        val safeBaseName = sanitizeUploadFileName(fileName)
        var mFileName = safeBaseName
        var mFile = file
        var mContentType = contentType
        var tempZipFile: File? = null
        val res = try {
            if (rule.compress && contentType != "application/zip") {
                mFileName = "$safeBaseName.zip"
                mContentType = "application/zip"
                mFile = when (file) {
                    is File -> {
                        val uploadDir = FileUtils.createFolderIfNotExist(appCtx.externalCache, "upload")
                        val zipFile = File.createTempFile("upload-", ".zip", uploadDir)
                        tempZipFile = zipFile
                        ZipUtils.zipFile(file, zipFile)
                        zipFile
                    }

                    is ByteArray -> ZipUtils.zipByteArray(file, safeBaseName)
                    is String -> ZipUtils.zipByteArray(file.toByteArray(), safeBaseName)
                    else -> ZipUtils.zipByteArray(GSON.toJson(file).toByteArray(), safeBaseName)
                }
            }
            val analyzeUrl = AnalyzeUrl(url)
            analyzeUrl.upload(mFileName, mFile, mContentType)
        } finally {
            tempZipFile?.delete()
        }
        val analyzeRule = AnalyzeRule().setContent(res.body, res.url)
            .setCoroutineContext(currentCoroutineContext())
        val downloadUrl = analyzeRule.getString(downloadUrlRule)
        if (downloadUrl.isBlank()) {
            throw NoStackTraceException("上传失败,${res.body}")
        }
        return downloadUrl
    }

    val defaultRules: List<Rule> by lazy {
        val json = appCtx.assets.open("defaultData${File.separator}directLinkUpload.json").use {
            String(it.readBytes())
        }
        GSON.fromJsonArray<Rule>(json).getOrThrow()
    }

    fun getRule(): Rule {
        return getConfig() ?: defaultRules[0]
    }

    fun getConfig(): Rule? {
        val json = ACache.get(cacheDir = false).getAsString(ruleFileName)
        return GSON.fromJsonObject<Rule>(json).getOrNull()
    }

    fun putConfig(rule: Rule) {
        ACache.get(cacheDir = false).put(ruleFileName, GSON.toJson(rule))
    }

    fun delConfig() {
        ACache.get(cacheDir = false).remove(ruleFileName)
    }

    fun getSummary(): String {
        return getRule().summary
    }

    fun getExpiryDate(): Int {
        return getRule().expiryDate
    }

    @Keep
    data class Rule(
        var uploadUrl: String, //创建分享链接
        var downloadUrlRule: String, //下载链接规则
        var summary: String, //注释
        var compress: Boolean = false, //是否压缩
        var expiryDate: Int = 0, //有效期/天，0为永久
    ) {

        override fun toString(): String {
            return summary
        }

    }

}

internal fun sanitizeUploadFileName(fileName: String): String {
    val baseName = fileName
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .trim()
        .filter { !Character.isISOControl(it) }
    if (baseName.isEmpty() || baseName == "." || baseName == "..") {
        return "upload.bin"
    }
    return baseName
}
