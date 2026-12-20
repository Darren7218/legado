package io.legado.app.help

import android.net.Uri
import io.legado.app.R
import io.legado.app.constant.AppLog
import io.legado.app.constant.PreferKey
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookProgress
import io.legado.app.exception.NoStackTraceException
import io.legado.app.help.book.update
import io.legado.app.help.config.AppConfig
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.help.storage.Backup
import io.legado.app.help.storage.Restore
import io.legado.app.lib.webdav.Authorization
import io.legado.app.lib.webdav.WebDav
import io.legado.app.lib.webdav.WebDavException
import io.legado.app.lib.webdav.WebDavFile
import io.legado.app.model.remote.RemoteBookWebDav
import io.legado.app.utils.AlphanumComparator
import io.legado.app.utils.FileUtils
import io.legado.app.utils.GSON
import io.legado.app.utils.NetworkUtils
import io.legado.app.utils.UrlUtil
import io.legado.app.utils.fromJsonObject
import io.legado.app.utils.getPrefString
import io.legado.app.utils.isJson
import io.legado.app.utils.normalizeFileName
import io.legado.app.utils.removePref
import io.legado.app.utils.runCatchingCancellable
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import splitties.init.appCtx
import java.io.File

/**
 * webDav初始化会访问网络,不要放到主线程
 */
object AppWebDav {
    private const val defaultWebDavUrl = "https://dav.jianguoyun.com/dav/"
    private val bookProgressUrl get() = "${rootWebDavUrl}bookProgress/"
    private val exportsWebDavUrl get() = "${rootWebDavUrl}books/"
    private val bgWebDavUrl get() = "${rootWebDavUrl}background/"

    @Volatile
    var authorization: Authorization? = null
        private set

    @Volatile
    var defaultBookWebDav: RemoteBookWebDav? = null

    private val configMutex = Mutex()

    val isOk get() = authorization != null

    val isJianGuoYun get() = rootWebDavUrl.startsWith(defaultWebDavUrl, true)

    init {
        Coroutine.async {
            upConfig()
        }
    }

    private val rootWebDavUrl: String
        get() {
            val configUrl = appCtx.getPrefString(PreferKey.webDavUrl)?.trim()
            var url = if (configUrl.isNullOrEmpty()) defaultWebDavUrl else configUrl
            if (!url.endsWith("/")) url = "${url}/"
            AppConfig.webDavDir?.trim()?.let {
                if (it.isNotEmpty()) {
                    url = "${url}${it}/"
                }
            }
            return url
        }

    suspend fun upConfig() {
        configMutex.withLock {
            runCatchingCancellable {
                authorization = null
                defaultBookWebDav = null
                val account = appCtx.getPrefString(PreferKey.webDavAccount)
                val password = appCtx.getPrefString(PreferKey.webDavPassword)
                if (!account.isNullOrEmpty() && !password.isNullOrEmpty()) {
                    val mAuthorization = Authorization(account, password)
                    checkAuthorization(mAuthorization)
                    WebDav(rootWebDavUrl, mAuthorization).makeAsDir()
                    WebDav(bookProgressUrl, mAuthorization).makeAsDir()
                    WebDav(exportsWebDavUrl, mAuthorization).makeAsDir()
                    WebDav(bgWebDavUrl, mAuthorization).makeAsDir()
                    defaultBookWebDav = RemoteBookWebDav(exportsWebDavUrl, mAuthorization)
                    authorization = mAuthorization
                }
            }.onFailure {
                AppLog.put("WebDav配置初始化失败\n${it.localizedMessage}", it)
            }
        }
    }

    @Throws(WebDavException::class)
    private suspend fun checkAuthorization(authorization: Authorization) {
        when (WebDav(rootWebDavUrl, authorization).checkStatus()) {
            WebDav.CheckStatus.OK -> Unit
            WebDav.CheckStatus.UNAUTHORIZED -> {
                appCtx.toastOnUi(R.string.webdav_application_authorization_error)
                throw WebDavException(appCtx.getString(R.string.webdav_application_authorization_error))
            }
            WebDav.CheckStatus.NETWORK_ERROR -> {
                throw WebDavException("WebDAV network unavailable")
            }
        }
    }

    @Throws(Exception::class)
    suspend fun getBackupNames(): ArrayList<String> {
        val names = arrayListOf<String>()
        authorization?.let {
            var files = WebDav(rootWebDavUrl, it).listFiles()
            files = files.sortedWith { o1, o2 ->
                AlphanumComparator.compare(o1.displayName, o2.displayName)
            }.reversed()
            files.forEach { webDav ->
                val name = webDav.displayName
                if (name.startsWith("backup")) {
                    names.add(name)
                }
            }
        } ?: throw NoStackTraceException("webDav没有配置")
        return names
    }

    @Throws(WebDavException::class)
    suspend fun restoreWebDav(name: String) {
        authorization?.let {
            val webDav = WebDav(rootWebDavUrl + encodeWebDavPathSegment(name), it)
            val archive = File.createTempFile("webdav-restore-", ".zip", appCtx.cacheDir)
            try {
                webDav.downloadTo(archive.absolutePath, true)
                Restore.restoreOrThrow(appCtx, Uri.fromFile(archive))
            } finally {
                archive.delete()
            }
        }
    }

    suspend fun hasBackUp(backUpName: String): Boolean {
        authorization?.let {
            val url = "$rootWebDavUrl${encodeWebDavPathSegment(backUpName)}"
            return WebDav(url, it).exists()
        }
        return false
    }

    suspend fun lastBackUp(): Result<WebDavFile?> {
        return runCatchingCancellable {
            authorization?.let {
                var lastBackupFile: WebDavFile? = null
                WebDav(rootWebDavUrl, it).listFiles().reversed().forEach { webDavFile ->
                    if (webDavFile.displayName.startsWith("backup")) {
                        if (lastBackupFile == null
                            || webDavFile.lastModify > lastBackupFile.lastModify
                        ) {
                            lastBackupFile = webDavFile
                        }
                    }
                }
                lastBackupFile
            }
        }
    }

    /**
     * webDav备份
     * @param fileName 备份文件名
     */
    @Throws(Exception::class)
    suspend fun backUpWebDav(fileName: String, localZipPath: String = Backup.zipFilePath) {
        val authorization = authorization ?: throw NoStackTraceException("webDav未配置或授权失败")
        if (!NetworkUtils.isAvailable()) throw NoStackTraceException("网络未连接")
        val putUrl = "$rootWebDavUrl${encodeWebDavPathSegment(fileName)}"
        WebDav(putUrl, authorization).upload(localZipPath)
        // 上传成功后清理同一设备的历史备份，只保留刚上传的这份
        kotlin.runCatching {
            pruneOldBackups(authorization, fileName)
        }.onFailure {
            currentCoroutineContext().ensureActive()
            AppLog.put("清理旧备份失败\n${it.localizedMessage}", it)
        }
    }

    /**
     * 清理 WebDAV 上的历史备份，只保留最近 [AppConfig.webDavBackupKeepCount] 份。
     *
     * 阅读的备份名是 `backup<yyyy-MM-dd>-<deviceName>.zip`，每备份一次就新建一个文件，
     * 不同日期的不会互相覆盖，于是长期使用会不断累积（实测 4 个多月攒了 17 个）。
     *
     * 保留份数由「WebDAV 备份保留数量」设置控制，**默认 0 表示不自动清理**，
     * 需要用户显式填正整数才生效（填 1 即只保留最新一份）。
     * 默认不清理是为了避免存量用户升级后，历史备份在下一次备份时被一次性删掉。
     *
     * 顺序上先上传成功再清理，最坏情况只是多留一份（下次备份会再清），不会丢数据。
     * 失败只记日志，不影响备份本身。
     */
    private suspend fun pruneOldBackups(authorization: Authorization, currentFileName: String) {
        val keep = AppConfig.webDavBackupKeepCount
        if (keep <= 0) return
        val deviceName = AppConfig.webDavDeviceName
        val listed = WebDav(rootWebDavUrl, authorization).listFiles()
            .filter { !it.isDir }
        val deviceNames = filterDeviceBackupNames(listed.map { it.displayName }, deviceName).toSet()
        val all = listed
            .filter { it.displayName in deviceNames }
            .sortedWith(compareByDescending<WebDavFile> { it.lastModify }.thenByDescending { it.displayName })
        val others = all.filter { it.displayName != currentFileName }
        others.drop((keep - 1).coerceAtLeast(0)).forEach { file ->
            runCatchingCancellable {
                WebDav(file.path, authorization).delete()
            }
        }
    }

    /**
     * 获取云端所有背景名称
     */
    private suspend fun getAllBgWebDavFiles(): Result<List<WebDavFile>> {
        return runCatchingCancellable {
            if (!NetworkUtils.isAvailable())
                throw NoStackTraceException("网络未连接")
            authorization.let {
                it ?: throw NoStackTraceException("webDav未配置")
                WebDav(bgWebDavUrl, it).listFiles()
            }
        }
    }

    /**
     * 上传背景图片
     */
    suspend fun upBgs(files: Array<File>) {
        val authorization = authorization ?: throw NoStackTraceException("webDav未配置或授权失败")
        if (!NetworkUtils.isAvailable()) throw NoStackTraceException("网络未连接")
        val bgWebDavFiles = getAllBgWebDavFiles().getOrThrow()
            .map { it.displayName }
            .toSet()
        files.forEach {
            if (!bgWebDavFiles.contains(it.name) && it.exists()) {
                WebDav("$bgWebDavUrl${encodeWebDavPathSegment(it.name)}", authorization)
                    .upload(it)
            }
        }
    }

    /**
     * 下载背景图片
     */
    suspend fun downBgs() {
        val authorization = authorization ?: return
        if (!NetworkUtils.isAvailable()) return
        val bgWebDavFiles = getAllBgWebDavFiles().getOrThrow()
            .map { it.displayName }
            .toSet()
    }

    @Suppress("unused")
    suspend fun exportWebDav(byteArray: ByteArray, fileName: String) {
        if (!NetworkUtils.isAvailable()) return
        try {
            authorization?.let {
                // 如果导出的本地文件存在,开始上传
                val putUrl = exportsWebDavUrl + encodeWebDavPathSegment(fileName)
                WebDav(putUrl, it).upload(byteArray, FileUtils.getMimeType(fileName))
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            AppLog.put("WebDav导出失败\n${e.localizedMessage}", e, true)
        }
    }

    suspend fun exportWebDav(uri: Uri, fileName: String) {
        if (!NetworkUtils.isAvailable()) return
        try {
            authorization?.let {
                // 如果导出的本地文件存在,开始上传
                val putUrl = exportsWebDavUrl + encodeWebDavPathSegment(fileName)
                WebDav(putUrl, it).upload(uri, FileUtils.getMimeType(fileName))
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            AppLog.put("WebDav导出失败\n${e.localizedMessage}", e, true)
        }
    }

    suspend fun uploadBookProgress(
        book: Book,
        toast: Boolean = false,
        onSuccess: (() -> Unit)? = null
    ) {
        val authorization = authorization ?: return
        if (!AppConfig.syncBookProgress) return
        if (!NetworkUtils.isAvailable()) return
        try {
            val bookProgress = BookProgress(book)
            val json = GSON.toJson(bookProgress)
            val url = getProgressUrl(book.name, book.author)
            WebDav(url, authorization).upload(json.toByteArray(), "application/json")
            book.syncTime = System.currentTimeMillis()
            book.update()
            onSuccess?.invoke()
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            AppLog.put("上传进度失败\n${e.localizedMessage}", e, toast)
        }
    }

    suspend fun uploadBookProgress(bookProgress: BookProgress, onSuccess: (() -> Unit)? = null) {
        try {
            val authorization = authorization ?: return
            if (!AppConfig.syncBookProgress) return
            if (!NetworkUtils.isAvailable()) return
            val json = GSON.toJson(bookProgress)
            val url = getProgressUrl(bookProgress.name, bookProgress.author)
            WebDav(url, authorization).upload(json.toByteArray(), "application/json")
            onSuccess?.invoke()
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            AppLog.put("上传进度失败\n${e.localizedMessage}", e)
        }
    }

    private fun getProgressUrl(name: String, author: String): String {
        return bookProgressUrl + encodeWebDavPathSegment(progressDisplayName(name, author))
    }

    private fun getProgressFileName(name: String, author: String): String {
        return encodeWebDavPathSegment("${name}_${author}".normalizeFileName()) + ".json"
    }

    /**
     * 获取书籍进度
     */
    suspend fun getBookProgress(book: Book): BookProgress? {
        return getBookProgressByUrl(getProgressUrl(book.name, book.author))
    }

    private suspend fun getBookProgressByUrl(url: String): BookProgress? {
        kotlin.runCatching {
            val authorization = authorization ?: return null
            WebDav(url, authorization).download().let { byteArray ->
                val json = String(byteArray)
                if (json.isJson()) {
                    return GSON.fromJsonObject<BookProgress>(json).getOrNull()
                }
            }
        }.onFailure {
            currentCoroutineContext().ensureActive()
            AppLog.put("获取书籍进度失败\n${it.localizedMessage}", it)
        }
        return null
    }

    suspend fun downloadAllBookProgress() {
        val authorization = authorization ?: return
        if (!NetworkUtils.isAvailable()) return
        val bookProgressFiles = WebDav(bookProgressUrl, authorization).listFiles()
        val map = hashMapOf<String, WebDavFile>()
        bookProgressFiles.forEach {
            map[it.displayName] = it
        }
        appDb.bookDao.all.forEach { book ->
            currentCoroutineContext().ensureActive()
            val webDavFile = map[progressDisplayName(book.name, book.author)]
                ?: map[getProgressFileName(book.name, book.author)]
                ?: return@forEach
            if (webDavFile.lastModify > 0L && webDavFile.lastModify <= book.syncTime) {
                //本地同步时间大于上传时间不用同步
                return@forEach
            }
            getBookProgressByUrl(webDavFile.path)?.let { bookProgress ->
                if (bookProgress.durChapterIndex > book.durChapterIndex
                    || (bookProgress.durChapterIndex == book.durChapterIndex
                            && bookProgress.durChapterPos > book.durChapterPos)
                ) {
                    book.durChapterIndex = bookProgress.durChapterIndex
                    book.durChapterPos = bookProgress.durChapterPos
                    book.durChapterTitle = bookProgress.durChapterTitle
                    book.durChapterTime = bookProgress.durChapterTime
                    book.syncTime = System.currentTimeMillis()
                    book.update()
                }
            }
        }
    }

}

internal fun progressDisplayName(name: String, author: String): String =
    "${name}_${author}".normalizeFileName() + ".json"

internal fun encodeWebDavPathSegment(segment: String): String =
    UrlUtil.replaceReservedChar(segment)

private val unnamedDeviceBackupRegex = Regex("""^backup\d{4}-\d{2}-\d{2}\.zip$""")

internal fun filterDeviceBackupNames(names: List<String>, deviceName: String?): List<String> {
    val trimmed = deviceName?.trim().orEmpty()
    return if (trimmed.isNotEmpty()) {
        val suffix = "-${trimmed}.zip".normalizeFileName()
        names.filter { it.startsWith("backup") && it.endsWith(suffix) }
    } else {
        names.filter { unnamedDeviceBackupRegex.matches(it) }
    }
}
