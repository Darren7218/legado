package io.legado.app.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave36NotificationsPickerA11yTest {

    private fun readFile(relPath: String): String {
        val candidates = listOf(File(relPath), File("../$relPath"))
        val file = candidates.firstOrNull { it.exists() }
            ?: error("File not found: $relPath")
        return file.readText().replace("\r\n", "\n")
    }

    @Test
    fun `BaseService avoids BAL PermissionActivity launches and services use notifySafely`() {
        val baseService = readFile("app/src/main/java/io/legado/app/base/BaseService.kt")
        val onCreate = baseService.substringAfter("override fun onCreate()")
            .substringBefore("override fun onStartCommand")
        val checkPermission = baseService.substringAfter("private fun checkPermission()")
            .substringBefore("protected fun tryStartForegroundNotification")
        assertFalse(onCreate.contains("checkPermission()"))
        assertFalse(checkPermission.contains("PermissionsCompat.Builder()"))

        val permActivity = readFile("app/src/main/java/io/legado/app/lib/permission/PermissionActivity.kt")
        assertFalse(permActivity.contains("override fun onRequestPermissionsResult("))

        listOf(
            "AudioCacheService.kt",
            "AudioPlayService.kt",
            "BaseReadAloudService.kt",
            "CacheBookService.kt",
            "CheckSourceService.kt",
            "DownloadService.kt",
            "ExportBookService.kt",
            "McpService.kt",
            "VideoPlayService.kt",
            "WebService.kt",
        ).forEach { name ->
            val src = readFile("app/src/main/java/io/legado/app/service/$name")
            assertTrue("$name must use notifySafely", src.contains("notificationManager.notifySafely("))
            assertFalse("$name still has raw notificationManager.notify(", src.contains("notificationManager.notify("))
        }
    }

    @Test
    fun `dedicated notification channels, Photo Picker, foldable configChanges, and WindowMetrics hold`() {
        val appConst = readFile("app/src/main/java/io/legado/app/constant/AppConst.kt")
        assertTrue(appConst.contains("channelIdCheckSource = \"channel_check_source\""))
        assertTrue(appConst.contains("channelIdAutoTask = \"channel_auto_task\""))

        val checkSource = readFile("app/src/main/java/io/legado/app/service/CheckSourceService.kt")
        assertTrue(checkSource.contains("AppConst.channelIdCheckSource"))

        val autoTask = readFile("app/src/main/java/io/legado/app/model/AutoTaskProtocol.kt")
        assertTrue(autoTask.contains("AppConst.channelIdAutoTask"))
        assertFalse(autoTask.contains("AppConst.channelIdWeb"))

        val contracts = readFile("app/src/main/java/io/legado/app/utils/ActivityResultContracts.kt")
        assertTrue(contracts.contains("PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)"))
        assertFalse(contracts.contains("Intent.ACTION_GET_CONTENT"))

        val manifest = readFile("app/src/main/AndroidManifest.xml")
        assertFalse(
            "Found activity with orientation|screenSize missing screenLayout|smallestScreenSize",
            manifest.contains("android:configChanges=\"orientation|screenSize\""),
        )

        val video = readFile("app/src/main/java/io/legado/app/ui/video/VideoPlayerActivity.kt")
        assertTrue(video.contains("WindowMetricsCalculator.getOrCreate()"))
    }

    @Test
    fun `core layouts fix missing contentDescriptions, touch targets, and hardcoded strings`() {
        listOf(
            "video_layout_controller_full.xml",
            "video_player_control.xml",
            "video_layout_controller.xml",
            "video_layout_floating.xml",
            "item_http_tts.xml",
            "item_text_select_menu_config.xml",
        ).forEach { layout ->
            val xml = readFile("app/src/main/res/layout/$layout")
            assertTrue(
                "$layout missing accessibility labels",
                xml.contains("android:contentDescription=") || xml.contains("android:importantForAccessibility=\"no\""),
            )
        }
        val readAloud = readFile("app/src/main/res/layout/dialog_read_aloud.xml")
        assertFalse(readAloud.contains("android:layout_width=\"30dp\""))
        assertFalse(readFile("app/src/main/res/layout/activity_welcome.xml").contains("android:text=\"阅读\""))
        assertFalse(readFile("app/src/main/res/layout/activity_manga.xml").contains("android:text=\"重新加载\""))
    }
}
