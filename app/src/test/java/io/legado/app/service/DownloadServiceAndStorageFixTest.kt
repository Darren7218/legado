package io.legado.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DownloadServiceAndStorageFixTest {

    @Test
    fun shouldCancelMissingDownloadRequiresConsecutiveThreshold() {
        assertEquals(2, MISSING_DOWNLOAD_CANCEL_THRESHOLD)
        assertFalse(shouldCancelMissingDownload(0))
        assertFalse(shouldCancelMissingDownload(1))
        assertTrue(shouldCancelMissingDownload(MISSING_DOWNLOAD_CANCEL_THRESHOLD))
        assertTrue(shouldCancelMissingDownload(3))
    }

    @Test
    fun downloadServiceSourceHelpAndLocalBookContractsHold() {
        val downloadService = projectFile("src/main/java/io/legado/app/service/DownloadService.kt")
            .readText()
            .replace("\r\n", "\n")
        assertTrue(downloadService.contains("downloadManager.query(query)?.use"))
        assertTrue(downloadService.contains("idIndex < 0 || progressIndex < 0 || fileSizeIndex < 0 || statusIndex < 0"))
        assertTrue(downloadService.contains("unregisterReceiver(downloadReceiver)"))
        assertTrue(downloadService.contains("missingPollCount"))
        assertTrue(downloadService.contains("shouldCancelMissingDownload("))

        val sourceHelp = projectFile("src/main/java/io/legado/app/help/source/SourceHelp.kt")
            .readText()
            .replace("\r\n", "\n")
        assertFalse(sourceHelp.contains("androidx.annotation.RequiresApi"))
        assertTrue(sourceHelp.contains("appCtx.assets.open(\"18PlusList.txt\").use { it.readBytes() }"))
        assertTrue(
            sourceHelp.contains(
                "fun deleteRssSource(key: String) {\n" +
                    "        appDb.runInTransaction {\n" +
                    "            deleteRssSourceInternal(key)\n" +
                    "        }"
            )
        )

        val localBook = projectFile("src/main/java/io/legado/app/model/localBook/LocalBook.kt")
            .readText()
            .replace("\r\n", "\n")
        assertTrue(localBook.contains("getBookInputStream(book, allowRecover = false)"))
        assertFalse(localBook.contains("treeDoc!!"))
        assertFalse(localBook.contains("openOutputStream(doc.uri)!!"))
        assertFalse(localBook.contains("treeUri.path!!"))
    }

    private fun projectFile(pathInApp: String): File =
        sequenceOf(File(pathInApp), File("app/$pathInApp"))
            .first(File::isFile)
}
