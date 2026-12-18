package io.legado.app.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave32Media3SessionMigrationTest {

    private fun projectFile(relPath: String): File {
        val candidates = listOf(File(relPath), File("../$relPath"))
        return candidates.firstOrNull { it.exists() }
            ?: error("Project file not found: $relPath")
    }

    private fun readNormalized(relPath: String): String =
        projectFile(relPath).readText().replace("\r\n", "\n")

    @Test
    fun `legacy androidx media library and imports are completely removed`() {
        val mainJavaDir = projectFile("app/src/main/java")
        val legacyHits = mainJavaDir.walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
            .filter { file ->
                val text = file.readText()
                text.contains("androidx.media.") || text.contains("android.support.v4.media.")
            }
            .map { it.relativeTo(mainJavaDir).path }
            .toList()
        assertTrue("Unexpected legacy media references: $legacyHits", legacyHits.isEmpty())

        val appGradle = readNormalized("app/build.gradle")
        assertTrue(appGradle.contains("implementation(libs.media3.session)"))
        assertFalse(appGradle.contains("libs.media.media"))

        val versionCatalog = readNormalized("gradle/libs.versions.toml")
        assertTrue(versionCatalog.contains("media3-session ="))
        assertFalse(versionCatalog.contains("media-media ="))
        assertFalse(Regex("""(?m)^media\s*=""").containsMatchIn(versionCatalog))
    }

    @Test
    fun `MediaHelp and RemoteControlPlayer replace MediaSessionCompat and AudioFocusRequestCompat`() {
        val mediaHelp = readNormalized("app/src/main/java/io/legado/app/help/MediaHelp.kt")
        assertTrue(mediaHelp.contains("enum class MediaPlaybackState"))
        assertTrue(mediaHelp.contains("BUFFERING"))
        assertTrue(mediaHelp.contains("class AudioFocusHandle"))
        assertTrue(mediaHelp.contains("fun buildAudioFocusRequest("))
        assertTrue(mediaHelp.contains("fun requestFocus(focusRequest: AudioFocusHandle)"))
        assertTrue(mediaHelp.contains("fun abandonFocus(focusRequest: AudioFocusHandle)"))

        val remotePlayer = readNormalized("app/src/main/java/io/legado/app/help/RemoteControlPlayer.kt")
        assertTrue(remotePlayer.contains(": SimpleBasePlayer(Looper.getMainLooper())"))
        assertTrue(remotePlayer.contains("fun buildMediaSession("))
        assertTrue(remotePlayer.contains("onCustomCommand("))
        assertTrue(remotePlayer.contains("onMediaButtonEvent("))
    }

    @Test
    fun `all three media services use Media3 session and safe teardown`() {
        listOf(
            "app/src/main/java/io/legado/app/service/AudioPlayService.kt",
            "app/src/main/java/io/legado/app/service/BaseReadAloudService.kt",
            "app/src/main/java/io/legado/app/service/VideoPlayService.kt",
        ).forEach { path ->
            val src = readNormalized(path)
            assertTrue("$path missing MediaStyleNotificationHelper", src.contains("MediaStyleNotificationHelper.MediaStyle(mediaSession)"))
            assertTrue("$path missing lazy mediaSession guard", src.contains("if (mediaSessionDelegate.isInitialized())"))
            assertTrue("$path missing lazy remotePlayer guard", src.contains("if (remotePlayerDelegate.isInitialized())"))
            assertTrue("$path missing lazy focus guard", src.contains("if (mFocusRequestDelegate.isInitialized())"))
        }

        val audio = readNormalized("app/src/main/java/io/legado/app/service/AudioPlayService.kt")
        val audioDestroy = audio.substringAfter("override fun onDestroy()")
        assertTrue(
            audioDestroy.indexOf("upMediaSessionPlaybackState(MediaPlaybackState.STOPPED)") in
                0 until audioDestroy.indexOf("exoPlayer.release()")
        )
    }

    @Test
    fun `VideoPlayService implements audio focus management`() {
        val video = readNormalized("app/src/main/java/io/legado/app/service/VideoPlayService.kt")
        assertTrue(video.contains("AudioManager.OnAudioFocusChangeListener"))
        assertTrue(video.contains("override fun onAudioFocusChange(focusChange: Int)"))
        assertTrue(video.contains("AudioManager.AUDIOFOCUS_LOSS_TRANSIENT"))
        assertTrue(video.contains("needResumeOnAudioFocusGain"))
        assertTrue(video.contains("if (!requestFocus())"))
    }
}
