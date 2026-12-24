package io.legado.app

import io.legado.app.help.book.RefCountedMutexLock
import io.legado.app.model.analyzeRule.QueryTTF
import io.legado.app.model.analyzeRule.RuleAnalyzer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.charset.StandardCharsets

class Wave13BugSweepTest {

    @Test
    fun `RuleAnalyzer innerRule does not skip subsequent brace blocks after null or empty match`() {
        val adjacent = RuleAnalyzer("{$.a}{$.b}{$.c}").innerRule("{") { key ->
            when (key) {
                "$.a" -> null
                "$.b" -> ""
                "$.c" -> "found"
                else -> null
            }
        }
        assertEquals("{$.a}{$.b}found", adjacent)

        val wrapped = RuleAnalyzer("pre{$.empty}{$.ok}post").innerRule("{") { key ->
            if (key == "$.ok") "VALUE" else null
        }
        assertEquals("pre{$.empty}VALUEpost", wrapped)
    }

    @Test
    fun `QueryTTF cmap4 idRangeOffset wraps modulo 65536 on negative idDelta and guards negative glyfId`() {
        val font = QueryTTF(buildCmap4WrapTtf())
        // rawGlyphId = 10, idDelta = -6 -> (10 - 6) & 0xFFFF = 4 (glyph 4 -> simple glyph "1,2")
        // With rawGlyphId = 2, idDelta = -65534 -> (2 - 65534) would be negative without & 0xFFFF -> wrapped to 4
        // Actually idDelta is int16 (-8): rawGlyphId = 65540? Wait: rawGlyphId is uint16; if idDelta = -10 and rawGlyphId = 5:
        // (5 + (-10)) & 0xFFFF = 65531; here rawGlyphId = 10, idDelta = -8 -> 2!
        assertEquals(2, font.getGlyfIdByUnicode('X'.code))
        assertEquals("7,8", font.getGlyfByUnicode('X'.code))
        // rawGlyphId == 0 in glyphIdArray stays unmapped (0) even with negative idDelta
        assertEquals(0, font.getGlyfIdByUnicode('Y'.code))
        // idDelta = -8; rawGlyphId = 2 -> (2 + (-8)) & 0xFFFF = -6 & 0xFFFF = 0xFFFA (65530)
        assertEquals(0xFFFA, font.getGlyfIdByUnicode('Z'.code))
        assertNull(font.getGlyfById(-1))
        assertNull(font.getGlyfById(999))
    }

    @Test
    fun `RefCountedMutexLock removes entry when waiter is cancelled before acquiring lock`() = runBlocking {
        val lock = RefCountedMutexLock()
        val holderEntered = CompletableDeferred<Unit>()
        val releaseHolder = CompletableDeferred<Unit>()
        val waiterStarted = CompletableDeferred<Unit>()

        val holder = launch(Dispatchers.Default) {
            lock.withLock("img-key") {
                holderEntered.complete(Unit)
                releaseHolder.await()
            }
        }
        holderEntered.await()

        val waiter = launch(Dispatchers.Default) {
            waiterStarted.complete(Unit)
            lock.withLock("img-key") {
                error("should have been cancelled")
            }
        }
        waiterStarted.await()
        // Wait briefly so waiter increments refs and suspends on mutex.lock()
        while (lock.activeCount() < 1) {
            Thread.sleep(5)
        }
        waiter.cancel(CancellationException("abort image load"))
        waiter.join()

        releaseHolder.complete(Unit)
        holder.join()

        assertEquals(0, lock.activeCount())
    }

    @Test
    fun `Group A parser and concurrency contracts hold`() {
        val kf8 = readRepoFile("app/src/main/java/io/legado/app/lib/mobi/KF8Book.kt")
        assertTrue(kf8.contains("val nextPos = parsePosURI(nextHref)\n"))
        assertTrue(kf8.contains("val nextIndex = nextPos?.let { getIndexByFID(it.fid) } ?: -1"))
        assertTrue(kf8.contains("if (nextPos != null && index == nextIndex)"))

        val mobiFile = readRepoFile("app/src/main/java/io/legado/app/model/localBook/MobiFile.kt")
        assertEquals(2, Regex("nextSectionTarget\\.isNotEmpty\\(\\) && section\\.href == nextSectionTarget").findAll(mobiFile).count())

        val textFile = readRepoFile("app/src/main/java/io/legado/app/model/localBook/TextFile.kt")
        assertTrue(textFile.contains("findSafeChunkEnd(buffer, totalBytes, charset, blank)"))
        assertTrue(textFile.contains("if (bytesRead < 0 && bufferStart == 0) break"))
        val splitIdx = textFile.indexOf("val lastChapter = toc.lastOrNull()")
        val replaceIdx = textFile.indexOf("val title = replacement(")
        val mutateIdx = textFile.indexOf("lastChapter?.let {")
        assertTrue(splitIdx in 1 until replaceIdx)
        assertTrue(mutateIdx > replaceIdx)

        val mobiBook = readRepoFile("app/src/main/java/io/legado/app/lib/mobi/MobiBook.kt")
        assertTrue(mobiBook.contains("if (mask != 0)"))
        assertTrue(mobiBook.contains("while (count < ptagx.valueBytes!! && pos < array.size)"))
    }

    @Test
    fun `Group B resource lifecycle and bitmap contracts hold`() {
        listOf(
            "app/src/main/java/io/legado/app/ui/book/read/config/BgTextConfigDialog.kt",
            "app/src/main/java/io/legado/app/ui/book/read/config/ClickActionConfigDialog.kt",
            "app/src/main/java/io/legado/app/ui/book/read/config/MoreConfigDialog.kt",
            "app/src/main/java/io/legado/app/ui/book/read/config/PaddingConfigDialog.kt",
            "app/src/main/java/io/legado/app/ui/book/read/config/ReadAloudDialog.kt",
            "app/src/main/java/io/legado/app/ui/book/read/config/ReadStyleDialog.kt",
        ).forEach { path ->
            val src = readRepoFile(path)
            assertFalse("$path must not unsafe-cast ReadBookActivity in onDismiss", src.contains("(activity as ReadBookActivity).bottomDialog--"))
            assertTrue("$path must safe-cast ReadBookActivity in onDismiss", src.contains("(activity as? ReadBookActivity)?.let { it.bottomDialog-- }"))
        }

        listOf(
            "app/src/main/java/io/legado/app/ui/widget/text/ScrollTextView.kt",
            "app/src/main/java/io/legado/app/ui/widget/text/ScrollMultiAutoCompleteTextView.kt",
        ).forEach { path ->
            val src = readRepoFile(path)
            assertTrue("$path must override onDetachedFromWindow", src.contains("override fun onDetachedFromWindow()"))
            assertTrue("$path must recycle velocityTracker", src.contains("runCatching { it.recycle() }"))
            assertTrue("$path must stop fling on detach", src.contains("mViewFling.stop()"))
        }

        val gesture = readRepoFile("app/src/main/java/io/legado/app/ui/book/manga/recyclerview/GestureDetectorWithLongTap.kt")
        assertFalse(gesture.contains("lastDownEvent!!"))
        assertTrue(gesture.contains("fun release()"))

        val webtoon = readRepoFile("app/src/main/java/io/legado/app/ui/book/manga/recyclerview/WebtoonRecyclerView.kt")
        assertTrue(webtoon.contains("detector.release()"))

        val audioAct = readRepoFile("app/src/main/java/io/legado/app/ui/book/audio/AudioPlayActivity.kt")
        assertTrue(audioAct.contains("speedControlPopupLazy.isInitialized() && speedControlPopup.isShowing"))

        val readConfig = readRepoFile("app/src/main/java/io/legado/app/help/config/ReadBookConfig.kt")
        assertFalse(readConfig.contains("tmp.bitmap?.recycle()"))

        val viewExt = readRepoFile("app/src/main/java/io/legado/app/utils/ViewExtensions.kt")
        assertTrue(viewExt.contains("!bitmap.isRecycled"))

        val audioSvc = readRepoFile("app/src/main/java/io/legado/app/service/AudioPlayService.kt")
        assertTrue(audioSvc.contains("ContextCompat.registerReceiver("))
    }

    @Test
    fun `Group C UI async, collection safety, and bounds contracts hold`() {
        val variableDlg = readRepoFile("app/src/main/java/io/legado/app/ui/widget/dialog/VariableDialog.kt")
        assertTrue(variableDlg.contains("if (!isAdded || getView() == null) return@init"))

        val reviewDlg = readRepoFile("app/src/main/java/io/legado/app/ui/book/read/ReviewDetailDialog.kt")
        assertTrue(reviewDlg.contains("if (!isAdded || view == null) return@onSuccess"))
        assertTrue(reviewDlg.contains("if (!isAdded || view == null) return@onError"))

        val bgTextDlg = readRepoFile("app/src/main/java/io/legado/app/ui/book/read/config/BgTextConfigDialog.kt")
        assertFalse(bgTextDlg.contains("\n            longToast("))

        val fontDlg = readRepoFile("app/src/main/java/io/legado/app/ui/font/FontSelectDialog.kt")
        assertFalse(fontDlg.contains("\n            toastOnUi("))

        val highlightDlg = readRepoFile("app/src/main/java/io/legado/app/ui/highlight/HighlightGroupManageDialog.kt")
        assertTrue(highlightDlg.contains("viewLifecycleOwner.lifecycleScope.launch"))
        assertTrue(highlightDlg.contains("if (!isAdded) return@launch"))

        val groupEdit = readRepoFile("app/src/main/java/io/legado/app/ui/book/group/GroupEditDialog.kt")
        assertTrue(groupEdit.contains("this@GroupEditDialog.view == null"))

        val infoMap = readRepoFile("app/src/main/java/io/legado/app/utils/InfoMap.kt")
        assertTrue(infoMap.contains("ConcurrentHashMap<String, String>"))
        assertTrue(infoMap.contains("LinkedHashMap(actualMap)"))

        val sourceLogin = readRepoFile("app/src/main/java/io/legado/app/ui/login/SourceLoginDialog.kt")
        assertTrue(sourceLogin.contains("ifEmpty { listOf(\"chars is null\") }"))

        val exploreAdapter = readRepoFile("app/src/main/java/io/legado/app/ui/main/explore/ExploreAdapter.kt")
        assertTrue(exploreAdapter.contains("ifEmpty { listOf(\"chars\", \"is null\") }"))

        listOf(
            "app/src/main/java/io/legado/app/ui/file/FileManageActivity.kt",
            "app/src/main/java/io/legado/app/ui/file/FilePickerDialog.kt",
        ).forEach { path ->
            val src = readRepoFile(path)
            assertTrue("$path must bounds-check adapter position before subList", src.contains("if (pos !in 0..viewModel.subDocs.size)"))
            assertTrue("$path must copy subList", src.contains("ArrayList(viewModel.subDocs.subList(0, pos))"))
        }

        val rssJs = readRepoFile("app/src/main/java/io/legado/app/ui/rss/read/RssJsExtensions.kt")
        assertTrue(rssJs.contains("if (end >= 4) it.substring(4, end) else it.substring(4)"))

        val videoAct = readRepoFile("app/src/main/java/io/legado/app/ui/video/VideoPlayerActivity.kt")
        assertTrue(videoAct.contains("runCatching {\n                    startActivity(intent)"))
    }

    private fun buildCmap4WrapTtf(): ByteArray {
        val nameTable = bytes {
            writeShort(0); writeShort(1); writeShort(18)
            writeShort(3); writeShort(1); writeShort(0x0409); writeShort(1); writeShort(2); writeShort(0)
            writeShort('T'.code)
        }
        val headTable = bytes {
            writeShort(1); writeShort(0); writeInt(0x00010000); writeInt(0); writeInt(0x5F0F3CF5)
            writeShort(0); writeShort(1000); writeLong(0L); writeLong(0L)
            writeShort(0); writeShort(0); writeShort(500); writeShort(500)
            writeShort(0); writeShort(8); writeShort(2); writeShort(0); writeShort(0)
        }
        // 1 cmap format 4 subtable covering 'X' (88), 'Y' (89), 'Z' (90)
        // idDelta = -8; idRangeOffset = 2; glyphIdArray = [10, 0, 2]
        // X -> (10 - 8) & 0xFFFF = 2; Y -> 0 (unmapped); Z -> (2 - 8) & 0xFFFF = 0xFFFC
        val fmt4 = bytes {
            writeShort(4) // format
            writeShort(30) // length = 16 + 1*8 + 6
            writeShort(0) // language
            writeShort(2) // segCountX2 (segCount=1)
            writeShort(2); writeShort(0); writeShort(0)
            writeShort('Z'.code) // endCode
            writeShort(0) // reservedPad
            writeShort('X'.code) // startCode
            writeShort(-8) // idDelta (signed int16!)
            writeShort(2) // idRangeOffset
            writeShort(10) // glyphIdArray[0] for 'X'
            writeShort(0) // glyphIdArray[1] for 'Y'
            writeShort(2) // glyphIdArray[2] for 'Z'
        }
        val cmapTable = bytes {
            writeShort(0); writeShort(1)
            writeShort(3); writeShort(1); writeInt(12)
            write(fmt4)
        }
        val g2 = evenPad(bytes {
            writeShort(1); writeShort(0); writeShort(0); writeShort(50); writeShort(50)
            writeShort(0); writeShort(0)
            writeByte(0x12 or 0x24)
            writeByte(7); writeByte(8)
        })
        val glyfOut = ByteArrayOutputStream()
        val offsets = IntArray(4) // 3 glyphs (0, 1 empty, 2 non-empty) + sentinel
        offsets[0] = 0; offsets[1] = 0; offsets[2] = 0
        glyfOut.write(g2)
        offsets[3] = g2.size
        val locaTable = bytes { offsets.forEach { writeShort(it / 2) } }
        val maxpTable = bytes {
            writeInt(0x00010000); writeShort(3)
            writeShort(4); writeShort(2); writeShort(0); writeShort(0)
            writeShort(2); writeShort(0); writeShort(0); writeShort(0); writeShort(0)
            writeShort(0); writeShort(0); writeShort(0); writeShort(1)
        }
        val tables = linkedMapOf(
            "name" to nameTable,
            "head" to headTable,
            "cmap" to cmapTable,
            "loca" to locaTable,
            "maxp" to maxpTable,
            "glyf" to glyfOut.toByteArray()
        )
        return bytes {
            writeInt(0x00010000); writeShort(tables.size); writeShort(64); writeShort(2); writeShort(32)
            var off = 12 + tables.size * 16
            for ((tag, b) in tables) {
                write(tag.toByteArray(StandardCharsets.US_ASCII))
                writeInt(0); writeInt(off); writeInt(b.size)
                off += (b.size + 3) and 3.inv()
            }
            for (b in tables.values) {
                write(b)
                repeat(((b.size + 3) and 3.inv()) - b.size) { writeByte(0) }
            }
        }
    }

    private fun evenPad(src: ByteArray): ByteArray = if (src.size % 2 == 0) src else src + byteArrayOf(0)

    private inline fun bytes(block: DataOutputStream.() -> Unit): ByteArray {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use {
            it.block()
            it.flush()
        }
        return baos.toByteArray()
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
