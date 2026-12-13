package io.legado.app.lib.mobi

import io.legado.app.lib.mobi.decompress.Lz77Decompressor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

class MobiEngineDeepCoverageTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun writeUInt16(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun writeUInt32(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 24) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun writeVlq(out: ByteArrayOutputStream, v: Int) {
        val bytes = ArrayList<Int>(4)
        var rem = v
        do {
            bytes.add(rem and 0x7F)
            rem = rem ushr 7
        } while (rem > 0)
        for (i in bytes.lastIndex downTo 0) {
            val b = if (i == 0) bytes[i] or 0x80 else bytes[i]
            out.write(b)
        }
    }

    private fun buildPalmDb(name: String, records: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        val nameBytes = name.toByteArray(Charsets.US_ASCII)
        val header = ByteArray(78)
        nameBytes.copyInto(header, 0, 0, minOf(31, nameBytes.size))
        "BOOK".toByteArray(Charsets.US_ASCII).copyInto(header, 60)
        "MOBI".toByteArray(Charsets.US_ASCII).copyInto(header, 64)
        header[76] = ((records.size ushr 8) and 0xFF).toByte()
        header[77] = (records.size and 0xFF).toByte()
        out.write(header)

        var offset = 78 + records.size * 8
        for (rec in records) {
            writeUInt32(out, offset)
            writeUInt32(out, 0)
            offset += rec.size
        }
        for (rec in records) {
            out.write(rec)
        }
        return out.toByteArray()
    }

    private fun writeTempFile(name: String, bytes: ByteArray) =
        tempFolder.newFile(name).apply { writeBytes(bytes) }

    @Test
    fun pdbFile_readsHeaderRecordsAndRejectsOutOfBounds() {
        val rec0 = "HEADER0".toByteArray()
        val rec1 = "PAYLOAD1".toByteArray()
        val file = writeTempFile("sample.pdb", buildPalmDb("TestPDB", listOf(rec0, rec1)))

        RandomAccessFile(file, "r").use { raf ->
            val pdb = PDBFile(raf.channel, raf)
            assertEquals("TestPDB", pdb.name.trimEnd('\u0000', '?'))
            assertEquals("BOOK", pdb.type)
            assertEquals("MOBI", pdb.creator)
            assertEquals(2, pdb.recordCount)
            assertArrayEquals(rec0, pdb.getRecordData(0).array())
            assertArrayEquals(rec1, pdb.getRecordData(1).array())
            assertThrows(IndexOutOfBoundsException::class.java) { pdb.getRecordData(2) }
            pdb.close()
        }
    }

    @Test
    fun mobiReader_readsKf6WithExthSectionsCoverAndLz77Decompression() {
        // Test LZ77 PalmDOC decompression (plain literal + distance/length backreference)
        val lz77 = Lz77Decompressor(4096)
        // "HelloHello": literals "Hello" (5 bytes), then 0x80 | (distance=5, len=5 -> len-3=2): ((5 shl 3) or 2) = 42 -> 0x802A
        val compressed = byteArrayOf('H'.code.toByte(), 'e'.code.toByte(), 'l'.code.toByte(), 'l'.code.toByte(), 'o'.code.toByte(), 0x80.toByte(), 0x2A.toByte())
        assertEquals("HelloHello", String(lz77.decompress(compressed), Charsets.UTF_8))

        val text0 = "<p>Chapter 1 Hello</p><mbp:pagebreak/>".toByteArray(Charsets.UTF_8)
        val text1 = "<p>Chapter 2 World</p>".toByteArray(Charsets.UTF_8)
        val coverBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())

        // Build EXTH
        val exthBody = ByteArrayOutputStream().apply {
            fun strRec(type: Int, s: String) {
                val b = s.toByteArray(Charsets.UTF_8)
                writeUInt32(this, type)
                writeUInt32(this, 8 + b.size)
                write(b)
            }
            fun intRec(type: Int, v: Int) {
                writeUInt32(this, type)
                writeUInt32(this, 12)
                writeUInt32(this, v)
            }
            strRec(503, "Synthetic KF6")
            strRec(100, "Author One")
            strRec(101, "Indie Press")
            strRec(103, "Test summary")
            intRec(201, 0) // coverOffset -> resource index 0
        }.toByteArray()
        val exth = ByteArrayOutputStream().apply {
            write("EXTH".toByteArray(Charsets.US_ASCII))
            writeUInt32(this, 12 + exthBody.size)
            writeUInt32(this, 5)
            write(exthBody)
        }.toByteArray()

        val titleBytes = "Synthetic KF6".toByteArray(Charsets.UTF_8)
        val mobiHeaderLen = 232
        val rec0 = ByteArrayOutputStream().apply {
            // PalmDOC header (16 bytes)
            writeUInt16(this, 1) // Plain compression
            writeUInt16(this, 0)
            writeUInt32(this, text0.size + text1.size)
            writeUInt16(this, 2) // numTextRecords
            writeUInt16(this, 4096)
            writeUInt16(this, 0) // encryption
            writeUInt16(this, 0)
            // MOBI header starts at offset 16
            val mobi = ByteBuffer.allocate(mobiHeaderLen).order(ByteOrder.BIG_ENDIAN)
            mobi.put(0, 'M'.code.toByte())
            mobi.put(1, 'O'.code.toByte())
            mobi.put(2, 'B'.code.toByte())
            mobi.put(3, 'I'.code.toByte())
            mobi.putInt(4, mobiHeaderLen)
            mobi.putInt(8, 2)
            mobi.putInt(12, 65001) // UTF-8
            mobi.putInt(16, 42) // uid
            mobi.putInt(20, 6) // version = 6
            val titleOffset = 16 + mobiHeaderLen + exth.size
            mobi.putInt(84 - 16, titleOffset)
            mobi.putInt(88 - 16, titleBytes.size)
            mobi.put(94 - 16, 4.toByte()) // en-US region
            mobi.put(95 - 16, 9.toByte()) // en language
            mobi.putInt(108 - 16, 3) // resourceStart = record 3
            mobi.putInt(128 - 16, 0x40) // exthFlag
            mobi.putInt(240 - 16, 0) // trailingFlags
            mobi.putInt(244 - 16, -1) // indx
            write(mobi.array())
            write(exth)
            write(titleBytes)
        }.toByteArray()

        val mobiFile = writeTempFile("test6.mobi", buildPalmDb("TestKF6", listOf(rec0, text0, text1, coverBytes)))
        RandomAccessFile(mobiFile, "r").use { raf ->
            val pdb = PDBFile(raf.channel, raf)
            val book = MobiReader().readMobi(pdb) as KF6Book
            assertEquals("Synthetic KF6", book.metadata.title)
            assertEquals(listOf("Author One"), book.metadata.author)
            assertEquals("Indie Press", book.metadata.publisher)
            assertEquals("en-US", book.metadata.language)
            assertArrayEquals(coverBytes, book.getCover())
            assertArrayEquals(coverBytes, book.getResourceByHref("kindle:embed:0001?mime=image/jpeg recindex:00001"))

            assertEquals(2, book.sections.size)
            assertEquals("<p>Chapter 1 Hello</p>", book.getSectionText(book.sections[0]))
            assertEquals("<p>Chapter 2 World</p>", book.getSectionText(book.sections[1]))
            assertNotNull(book.getSectionByHref("filepos:0000000000"))
            book.close()
        }
    }

    @Test
    fun mobiReader_readsKf8SectionsAndExtractsSkeletonWithFragments() {
        val skel = "<html><body></body></html>".toByteArray(Charsets.UTF_8) // len 26
        val frag0 = "<span>Part1</span>".toByteArray(Charsets.UTF_8) // len 18
        val frag1 = "<span>Part2</span>".toByteArray(Charsets.UTF_8) // len 18
        val textRec = skel + frag0 + frag1

        // FDST record (record 2)
        val fdst = ByteArrayOutputStream().apply {
            write("FDST".toByteArray(Charsets.US_ASCII))
            writeUInt32(this, 12)
            writeUInt32(this, 1)
            writeUInt32(this, 0)
            writeUInt32(this, textRec.size)
        }.toByteArray()

        fun makeIndxPrimary(type: Int, numRecs: Int, numCncx: Int, tagDefs: List<IntArray>): ByteArray {
            val tagx = ByteArrayOutputStream().apply {
                write("TAGX".toByteArray(Charsets.US_ASCII))
                writeUInt32(this, 12 + tagDefs.size * 4)
                writeUInt32(this, 1) // numControlBytes
                for (d in tagDefs) {
                    write(d[0]); write(d[1]); write(d[2]); write(d[3])
                }
            }.toByteArray()
            val header = ByteBuffer.allocate(192).order(ByteOrder.BIG_ENDIAN)
            "INDX".toByteArray(Charsets.US_ASCII).copyInto(header.array(), 0)
            header.putInt(4, 192)
            header.putInt(8, type)
            header.putInt(20, 192 + tagx.size)
            header.putInt(24, numRecs)
            header.putInt(28, 65001)
            header.putInt(52, numCncx)
            return header.array() + tagx
        }

        fun makeIndxData(entries: List<Pair<String, List<Int>>>, controlByte: Int): ByteArray {
            val body = ByteArrayOutputStream()
            val idxtOffsets = ArrayList<Int>()
            // 192 byte INDX header first
            val base = 192
            for ((label, vlqs) in entries) {
                idxtOffsets.add(base + body.size())
                val lb = label.toByteArray(Charsets.UTF_8)
                body.write(lb.size)
                body.write(lb)
                body.write(controlByte)
                for (v in vlqs) writeVlq(body, v)
            }
            val idxtOffset = base + body.size()
            val idxt = ByteArrayOutputStream().apply {
                write("IDXT".toByteArray(Charsets.US_ASCII))
                for (o in idxtOffsets) writeUInt16(this, o)
            }.toByteArray()
            val hdr = ByteBuffer.allocate(192).order(ByteOrder.BIG_ENDIAN)
            "INDX".toByteArray(Charsets.US_ASCII).copyInto(hdr.array(), 0)
            hdr.putInt(4, 192)
            hdr.putInt(20, idxtOffset)
            hdr.putInt(24, entries.size)
            return hdr.array() + body.toByteArray() + idxt
        }

        // Frag CNCX (record 5): VLQ-encoded length (0x82 for 2) + string
        val cncxRec = ByteArrayOutputStream().apply {
            writeVlq(this, 2); write("f0".toByteArray())
            writeVlq(this, 2); write("f1".toByteArray())
        }.toByteArray()

        // Frag primary (record 3): single-bit bitmasks (0x01, 0x02, 0x04) read exact numValues VLQs
        val fragIndx = makeIndxPrimary(0, 1, 1, listOf(
            intArrayOf(2, 1, 0x01, 0),
            intArrayOf(4, 1, 0x02, 0),
            intArrayOf(6, 2, 0x04, 0),
            intArrayOf(0, 0, 0, 1),
        ))
        val fragData = makeIndxData(
            listOf(
                "12" to listOf(0, 0, 0, frag0.size),
                "${12 + frag0.size}" to listOf(3, 1, frag0.size, frag1.size),
            ),
            controlByte = 0x07,
        )

        // Skel primary (record 6): single-bit bitmasks (0x01, 0x02) read exact numValues VLQs
        val skelIndx = makeIndxPrimary(0, 1, 0, listOf(
            intArrayOf(1, 1, 0x01, 0),
            intArrayOf(6, 2, 0x02, 0),
            intArrayOf(0, 0, 0, 1),
        ))
        val skelData = makeIndxData(
            listOf("s0" to listOf(2, 0, skel.size)),
            controlByte = 0x03,
        )

        val titleBytes = "SynthKF8".toByteArray(Charsets.UTF_8)
        val mobiLen = 248
        val rec0 = ByteArrayOutputStream().apply {
            writeUInt16(this, 1) // plain
            writeUInt16(this, 0)
            writeUInt32(this, textRec.size)
            writeUInt16(this, 1) // 1 text record (rec 1)
            writeUInt16(this, 4096)
            writeUInt16(this, 0)
            writeUInt16(this, 0)
            val mobi = ByteBuffer.allocate(mobiLen).order(ByteOrder.BIG_ENDIAN)
            "MOBI".toByteArray(Charsets.US_ASCII).copyInto(mobi.array(), 0)
            mobi.putInt(4, mobiLen)
            mobi.putInt(8, 2)
            mobi.putInt(12, 65001)
            mobi.putInt(16, 777)
            mobi.putInt(20, 8) // KF8
            mobi.putInt(84 - 16, 16 + mobiLen)
            mobi.putInt(88 - 16, titleBytes.size)
            mobi.put(94 - 16, 4.toByte())
            mobi.put(95 - 16, 9.toByte())
            mobi.putInt(108 - 16, 8)
            mobi.putInt(128 - 16, 0)
            mobi.putInt(192 - 16, 2) // fdst rec 2
            mobi.putInt(196 - 16, 1)
            mobi.putInt(240 - 16, 0)
            mobi.putInt(244 - 16, -1) // no ncx
            mobi.putInt(248 - 16, 3) // frag rec 3
            mobi.putInt(252 - 16, 6) // skel rec 6
            mobi.putInt(260 - 16, -1)
            write(mobi.array())
            write(titleBytes)
        }.toByteArray()

        val kf8File = writeTempFile(
            "test8.azw3",
            buildPalmDb("TestKF8", listOf(rec0, textRec, fdst, fragIndx, fragData, cncxRec, skelIndx, skelData)),
        )
        RandomAccessFile(kf8File, "r").use { raf ->
            val pdb = PDBFile(raf.channel, raf)
            val book = MobiReader().readMobi(pdb) as KF8Book
            assertEquals("SynthKF8", book.metadata.title)
            assertEquals(1, book.sections.size)
            val html = book.getSectionText(book.sections[0])
            assertEquals("<html><body><span>Part1</span><span>Part2</span></body></html>", html)
            val pos = book.parsePosURI("kindle:pos:fid:0000:off:0000000000")
            assertNotNull(pos)
            assertEquals(0, pos?.fid)
            val second = book.getTextByHref("kindle:pos:fid:0001:off:0000000000", "")
            assertTrue(second.contains("<span>Part2</span>"))
            book.close()
        }
    }
}
