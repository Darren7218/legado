package io.legado.app.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Phase15PlatformServicesImportTest {

    @Test
    fun `services and Android 14-16 compatibility contracts remain intact`() {
        val videoService = projectFile("app/src/main/java/io/legado/app/service/VideoPlayService.kt")
        val mcpService = projectFile("app/src/main/java/io/legado/app/service/McpService.kt")
        val ctxExt = projectFile("app/src/main/java/io/legado/app/utils/ContextExtensions.kt")
        val networkListener = projectFile("app/src/main/java/io/legado/app/receiver/NetworkChangedListener.kt")
        val readAloudService = projectFile("app/src/main/java/io/legado/app/service/BaseReadAloudService.kt")
        val freezeMonitor = projectFile("app/src/main/java/io/legado/app/help/AppFreezeMonitor.kt")
        val readBookActivity = projectFile("app/src/main/java/io/legado/app/ui/book/read/ReadBookActivity.kt")
        val manifest = projectFile("app/src/main/AndroidManifest.xml")
        val filePaths = projectFile("app/src/main/res/xml/file_paths.xml")

        val videoDestroy = videoService.substringAfter("override fun onDestroy()")
        assertTrue(
            videoDestroy.indexOf("upMediaSessionPlaybackState(MediaPlaybackState.STOPPED)") in
                0 until videoDestroy.indexOf("mediaSession.release()")
        )
        assertTrue(videoDestroy.contains("if (playerInitialized && !handingOffToActivity)"))
        assertTrue(videoDestroy.contains("cancelAnimator()"))
        assertTrue(videoDestroy.contains("notificationManager.cancel(NotificationId.VideoPlayService)"))
        assertTrue(videoService.contains("params.width = parentWidth"))
        assertTrue(videoService.contains("ContextCompat.RECEIVER_NOT_EXPORTED"))

        assertTrue(mcpService.contains("context.startForegroundServiceCompat("))
        assertTrue(mcpService.contains("private val serverDispatcher = IO.limitedParallelism(1)"))
        val mcpDestroy = mcpService.substringAfter("override fun onDestroy()")
            .substringBefore("private fun stopServiceWithNotification")
        assertFalse(mcpDestroy.contains("stopEngine()"))
        assertTrue(mcpDestroy.contains("engineToStop.stop(500, 1_000)"))
        val updateAddresses = mcpService.substringAfter("private fun updateAddresses(")
            .substringBefore("private fun getPort(")
        assertTrue(updateAddresses.contains("notificationManager.notifySafely(this, NotificationId.McpService"))

        val pendingIntentSection = ctxExt.substringAfter("servicePendingIntent")
            .substringBefore("fun Context.startForegroundServiceCompat")
        assertTrue(pendingIntentSection.contains("FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE"))
        assertTrue(pendingIntentSection.contains("mutable: Boolean = false"))
        assertTrue(readAloudService.contains("MediaStyleNotificationHelper.MediaStyle(mediaSession)"))
        assertTrue(readAloudService.contains("TelephonyCallback.CallStateListener"))
        assertTrue(readAloudService.contains("ContextCompat.RECEIVER_NOT_EXPORTED"))
        assertTrue(freezeMonitor.contains("ContextCompat.RECEIVER_NOT_EXPORTED"))
        assertTrue(readBookActivity.contains("ContextCompat.RECEIVER_NOT_EXPORTED"))

        assertTrue(networkListener.contains("return@lazy NetworkChangedReceiver()"))
        assertTrue(networkListener.contains("if (!registered) return"))
        assertTrue(networkListener.contains("ContextCompat.RECEIVER_NOT_EXPORTED"))

        val tileService = manifest.substringAfter("android:name=\".service.WebTileService\"")
            .substringBefore("</service>")
        assertFalse(tileService.contains("foregroundServiceType"))
        assertFalse(filePaths.contains("com.kunfei.bookshelf"))
    }

    @Test
    fun `deep-link and remote import hardening contracts remain intact`() {
        val onlineActivity = projectFile("app/src/main/java/io/legado/app/ui/association/OnLineImportActivity.kt")
        val onlineVm = projectFile("app/src/main/java/io/legado/app/ui/association/OnLineImportViewModel.kt")
        val fileAssocVm = projectFile("app/src/main/java/io/legado/app/ui/association/FileAssociationViewModel.kt")
        val fileAssocAct = projectFile("app/src/main/java/io/legado/app/ui/association/FileAssociationActivity.kt")
        val baseAssocVm = projectFile("app/src/main/java/io/legado/app/ui/association/BaseAssociationViewModel.kt")
        val addToShelf = projectFile("app/src/main/java/io/legado/app/ui/association/AddToBookshelfDialog.kt")
        val bookshelfVm = projectFile("app/src/main/java/io/legado/app/ui/main/bookshelf/BookshelfViewModel.kt")

        assertTrue(onlineActivity.contains("if (!it.isHierarchical)"))
        assertTrue(onlineActivity.contains("} ?: finish()"))
        assertTrue(onlineVm.contains("contentType?.let { \"\${it.type}/\${it.subtype}\".lowercase() }"))
        assertTrue(onlineVm.contains("val maxBytes = 20L * 1024 * 1024"))
        assertFalse(fileAssocVm.contains("books.single()"))
        assertTrue(fileAssocVm.contains("books.firstOrNull()"))
        assertTrue(fileAssocAct.contains("isAppPrivateCacheOrFilesUri(uri)"))
        assertFalse(baseAssocVm.contains("read<Map<String, *>>"))
        assertTrue(baseAssocVm.contains("as? Map<*, *>"))
        assertTrue(addToShelf.contains("if (!isAdded || isStateSaved)"))
        assertTrue(addToShelf.contains("dismissAllowingStateLoss()"))
        assertTrue(bookshelfVm.contains("depth: Int = 0"))
        assertTrue(bookshelfVm.contains("if (depth >= 1)"))
    }

    private fun projectFile(path: String): String =
        sequenceOf(File(path), File("../$path"))
            .first { it.isFile }
            .readText()
            .replace("\r\n", "\n")
}
