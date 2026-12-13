package io.legado.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave20StorageDbWebBugSweepTest {

    @Test
    fun safStreamsDaoQueriesAndExportFixesMatchContracts() {
        val localBook = readRepoFile("app/src/main/java/io/legado/app/model/localBook/LocalBook.kt")
        assertTrue(localBook.contains("appCtx.contentResolver.openOutputStream(doc.uri, \"wt\")"))

        val uriExt = readRepoFile("app/src/main/java/io/legado/app/utils/UriExtensions.kt")
        assertTrue(uriExt.contains("context.contentResolver.openOutputStream(uri, \"wt\")!!"))

        val fileDocExt = readRepoFile("app/src/main/java/io/legado/app/utils/FileDocExtensions.kt")
        assertTrue(fileDocExt.contains("appCtx.contentResolver.openOutputStream(uri, \"wt\")"))

        val bookDao = readRepoFile("app/src/main/java/io/legado/app/data/dao/BookDao.kt")
        assertFalse(bookDao.contains("SELECT sum(groupId)"))
        assertTrue(bookDao.contains("SELECT coalesce(sum(groupId), 0)"))

        val bookGroupDao = readRepoFile("app/src/main/java/io/legado/app/data/dao/BookGroupDao.kt")
        assertFalse(bookGroupDao.contains("SELECT sum(groupId)"))
        assertTrue(bookGroupDao.contains("SELECT coalesce(sum(groupId), 0)"))
        assertTrue(bookGroupDao.contains("coalesce(MAX(`order`), 0)"))

        val exportService = readRepoFile("app/src/main/java/io/legado/app/service/ExportBookService.kt")
        assertTrue(exportService.contains("runCatching { Charset.forName(AppConfig.exportCharset) }.getOrDefault(Charsets.UTF_8)"))
        val fixPic = exportService.substringAfter("private fun fixPic(").substringBefore("private fun setEpubMetadata(")
        assertTrue(fixPic.contains("text1 = text1.replace(it, \"../\${href}\")"))
        assertFalse(fixPic.contains("text1.replace(src,"))
    }

    @Test
    fun websocketServiceAndWebControllerFixesMatchContracts() {
        listOf(
            "app/src/main/java/io/legado/app/web/socket/BookSearchWebSocket.kt",
            "app/src/main/java/io/legado/app/web/socket/BookSourceDebugWebSocket.kt",
            "app/src/main/java/io/legado/app/web/socket/RssSourceDebugWebSocket.kt",
        ).forEach { path ->
            val source = readRepoFile(path)
            val onOpenAndHeartbeat = source.substringAfter("override fun onOpen()").substringBefore("override fun onClose(")
            assertTrue("$path onOpen missing sendDispatcher", onOpenAndHeartbeat.contains("withContext(sendDispatcher)"))
            assertTrue("$path heartbeat missing ping", onOpenAndHeartbeat.contains("ping(\"ping\".toByteArray())"))
        }

        val httpTtsService = readRepoFile("app/src/main/java/io/legado/app/service/HttpReadAloudService.kt")
        val getSpeakStream = httpTtsService.substringAfter("private suspend fun getSpeakStream(")
            .substringBefore("var handedOff = false")
        assertTrue(getSpeakStream.contains("var handedOffRaw = false"))
        assertTrue(getSpeakStream.contains("var handedOffErr = false"))
        assertTrue(getSpeakStream.contains("runCatching { rawResponse.close() }"))
        assertTrue(getSpeakStream.contains("runCatching { errResponse.close() }"))
        assertTrue(getSpeakStream.contains("runCatching { evaluated.close() }"))

        val audioCacheService = readRepoFile("app/src/main/java/io/legado/app/service/AudioCacheService.kt")
        assertTrue(audioCacheService.contains("private val notificationLock = Any()"))
        assertTrue(audioCacheService.contains("synchronized(notificationLock) { buildNotification().build() }"))
        assertTrue(audioCacheService.contains("@Volatile\n    private var doneCount = 0"))

        val checkController = readRepoFile("app/src/main/java/io/legado/app/api/controller/BookSourceCheckController.kt")
        assertTrue(checkController.contains("Debug.finishChecking(session)"))

        val bookController = readRepoFile("app/src/main/java/io/legado/app/api/controller/BookController.kt")
        assertTrue(bookController.contains("Glide.with(appCtx).clear(ftBitmap)"))
        assertTrue(bookController.contains("Glide.with(appCtx).clear(target)"))
        assertTrue(bookController.contains("loaded.copy(loaded.config ?: Bitmap.Config.ARGB_8888, false)"))
    }

    private fun readRepoFile(relativePath: String): String {
        val userDir = requireNotNull(System.getProperty("user.dir"))
        return generateSequence(File(userDir)) { it.parentFile }
            .first { File(it, "app/src/main").isDirectory }
            .let { File(it, relativePath) }
            .readText()
            .replace("\r\n", "\n")
    }
}
