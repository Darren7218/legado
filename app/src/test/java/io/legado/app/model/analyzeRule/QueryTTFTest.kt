package io.legado.app.model.analyzeRule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets

class QueryTTFTest {

    @Test
    fun `parses synthetic ttf with short and long loca, all cmap formats, and glyf variants`() {
        listOf<Short>(0, 1).forEach { locFormat ->
            val font = QueryTTF(buildSyntheticTtf(locFormat))

            assertEquals(2, font.getGlyfIdByUnicode('A'.code))
            assertEquals(3, font.getGlyfIdByUnicode('B'.code))
            assertEquals(4, font.getGlyfIdByUnicode('C'.code))
            assertEquals(5, font.getGlyfIdByUnicode('D'.code))
            assertEquals(6, font.getGlyfIdByUnicode('E'.code))
            assertEquals(0, font.getGlyfIdByUnicode('Z'.code))

            assertEquals("10,-3|20,-4|-5,0", font.getGlyfByUnicode('A'.code))
            assertEquals("0,15|300,-200", font.getGlyfByUnicode('B'.code))
            assertEquals('A'.code, font.getUnicodeByGlyf("10,-3|20,-4|-5,0"))
            assertEquals('B'.code, font.getUnicodeByGlyf("0,15|300,-200"))

            val compositeC = font.getGlyfByUnicode('C'.code)
            assertNotNull(compositeC)
            assertTrue(compositeC!!.contains("glyphIndex:2"))
            assertTrue(compositeC.contains("glyphIndex:3"))
            assertTrue(compositeC.contains("xScale:0.5"))
            assertTrue(compositeC.contains("yScale:2.0"))

            val compositeD = font.getGlyfByUnicode('D'.code)
            assertNotNull(compositeD)
            assertTrue(compositeD!!.contains("arg1:-12"))
            assertTrue(compositeD.contains("arg1:300"))

            // Glyph 0 (empty loca) and glyph 6 (0 contours) are null
            assertNull(font.getGlyfById(0))
            assertNull(font.getGlyfById(6))
            assertNull(font.getGlyfByUnicode('Z'.code))
            assertEquals(0, font.getUnicodeByGlyf("unknown-glyph"))
        }
    }

    @Test
    fun `isBlankUnicode identifies whitespace codepoints accurately`() {
        val font = QueryTTF(buildSyntheticTtf(0))
        val blanks = listOf(
            0x0009, 0x0020, 0x00A0, 0x2002, 0x2003, 0x2007,
            0x200A, 0x200B, 0x200C, 0x200D, 0x202F, 0x205F
        )
        blanks.forEach { cp -> assertTrue("Expected blank: $cp", font.isBlankUnicode(cp)) }
        assertFalse(font.isBlankUnicode('A'.code))
        assertFalse(font.isBlankUnicode('中'.code))
    }

    private fun buildSyntheticTtf(indexToLocFormat: Short): ByteArray {
        val nameTable = buildNameTable()
        val headTable = buildHeadTable(indexToLocFormat)
        val cmapTable = buildCmapTable()
        val (glyfTable, offsets) = buildGlyfAndOffsets()
        val locaTable = buildLocaTable(offsets, indexToLocFormat)
        val maxpTable = buildMaxpTable(numGlyphs = 7)

        val tables = linkedMapOf(
            "name" to nameTable,
            "head" to headTable,
            "cmap" to cmapTable,
            "loca" to locaTable,
            "maxp" to maxpTable,
            "glyf" to glyfTable
        )

        val out = ByteArrayOutputStream()
        val data = DataOutputStream(out)
        data.writeInt(0x00010000)
        data.writeShort(tables.size)
        data.writeShort(64)
        data.writeShort(2)
        data.writeShort(32)

        var currentOffset = 12 + tables.size * 16
        for ((tag, bytes) in tables) {
            data.write(tag.toByteArray(StandardCharsets.US_ASCII))
            data.writeInt(0)
            data.writeInt(currentOffset)
            data.writeInt(bytes.size)
            currentOffset += paddedLength(bytes.size)
        }
        for (bytes in tables.values) {
            data.write(bytes)
            val pad = paddedLength(bytes.size) - bytes.size
            repeat(pad) { data.writeByte(0) }
        }
        data.flush()
        return out.toByteArray()
    }

    private fun paddedLength(len: Int): Int = (len + 3) and 3.inv()

    private fun buildNameTable(): ByteArray = bytes {
        writeShort(0) // format
        writeShort(1) // count
        writeShort(18) // stringOffset
        writeShort(3) // platformID
        writeShort(1) // encodingID
        writeShort(0x0409) // languageID
        writeShort(1) // nameID
        writeShort(2) // length
        writeShort(0) // offset
        writeShort('F'.code)
    }

    private fun buildHeadTable(indexToLocFormat: Short): ByteArray = bytes {
        writeShort(1) // majorVersion
        writeShort(0) // minorVersion
        writeInt(0x00010000) // fontRevision
        writeInt(0) // checkSumAdjustment
        writeInt(0x5F0F3CF5) // magicNumber
        writeShort(0) // flags
        writeShort(1000) // unitsPerEm
        writeLong(0L) // created
        writeLong(0L) // modified
        writeShort(0) // xMin
        writeShort(0) // yMin
        writeShort(500) // xMax
        writeShort(500) // yMax
        writeShort(0) // macStyle
        writeShort(8) // lowestRecPPEM
        writeShort(2) // fontDirectionHint
        writeShort(indexToLocFormat.toInt())
        writeShort(0) // glyphDataFormat
    }

    private fun buildCmapTable(): ByteArray = bytes {
        val fmt0 = bytes {
            writeShort(0) // format
            writeShort(72) // length = 6 + 66
            writeShort(0) // language
            for (i in 0 until 66) {
                writeByte(if (i == 'A'.code) 2 else 0)
            }
        }
        val fmt4 = bytes {
            writeShort(4) // format
            writeShort(34) // length = 16 + 2*8 + 2
            writeShort(0) // language
            writeShort(4) // segCountX2 (segCount=2)
            writeShort(4) // searchRange
            writeShort(1) // entrySelector
            writeShort(0) // rangeShift
            // endCode
            writeShort('C'.code)
            writeShort('D'.code)
            writeShort(0) // reservedPad
            // startCode
            writeShort('B'.code)
            writeShort('D'.code)
            // idDelta ('B'->3, 'C'->4; 'D' uses glyphIdArray[0]=5)
            writeShort(3 - 'B'.code)
            writeShort(0)
            // idRangeOffsets
            writeShort(0)
            writeShort(2)
            // glyphIdArray[0]
            writeShort(5)
        }
        val fmt6 = bytes {
            writeShort(6) // format
            writeShort(12) // length
            writeShort(0) // language
            writeShort('E'.code) // firstCode
            writeShort(1) // entryCount
            writeShort(6) // glyphIdArray[0]
        }

        val headerAndRecords = 4 + 3 * 8
        val fmt0Offset = headerAndRecords
        val fmt4Offset = fmt0Offset + fmt0.size
        val fmt6Offset = fmt4Offset + fmt4.size

        writeShort(0) // version
        writeShort(3) // numTables
        // Record 0 (format 0)
        writeShort(1); writeShort(0); writeInt(fmt0Offset)
        // Record 1 (format 4)
        writeShort(3); writeShort(1); writeInt(fmt4Offset)
        // Record 2 (format 6)
        writeShort(0); writeShort(3); writeInt(fmt6Offset)

        write(fmt0)
        write(fmt4)
        write(fmt6)
    }

    private fun buildGlyfAndOffsets(): Pair<ByteArray, IntArray> {
        val glyph1ZeroContours = bytes {
            writeShort(0); writeShort(0); writeShort(0); writeShort(0); writeShort(0)
        }
        // Simple glyph 2 ('A'): 3 points with repeat flag + +/- uint8 and 0 delta
        val glyph2Simple = bytes {
            writeShort(1); writeShort(0); writeShort(0); writeShort(100); writeShort(100)
            writeShort(2) // endPtsOfContours[0]
            writeShort(1) // instructionLength
            writeByte(0x90) // instruction byte
            // flags: pt0=0x1E (repeat 1 -> pt0, pt1 have pos u8 X, neg u8 Y), pt2=0x22 (neg u8 X, 0 delta Y)
            writeByte(0x1E)
            writeByte(1) // repeatCount
            writeByte(0x22)
            // xCoordinates: 10, 20, -5 (raw 5 because flag & 0x12 == 0x02)
            writeByte(10); writeByte(20); writeByte(5)
            // yCoordinates: -3, -4 (pt2 flag & 0x24 == 0x20 -> 0)
            writeByte(3); writeByte(4)
        }
        // Simple glyph 3 ('B'): 2 points with X=0 / Y=+u8, then X=int16 / Y=int16
        val glyph3Simple = bytes {
            writeShort(1); writeShort(0); writeShort(0); writeShort(300); writeShort(300)
            writeShort(1) // endPtsOfContours[0]
            writeShort(0) // instructionLength
            writeByte(0x34) // pt0: 0x10 (X=0) | 0x24 (Y=+u8)
            writeByte(0x00) // pt1: int16 X and int16 Y
            writeShort(300) // x1
            writeByte(15) // y0
            writeShort(-200) // y1
        }
        // Composite glyph 4 ('C'): uint8 + int16 args, uniform scale + xy scale
        val glyph4Composite = bytes {
            writeShort(-1); writeShort(0); writeShort(0); writeShort(500); writeShort(500)
            // component 0: more components (0x20), uint8 args (0b00), uniform scale (0b00001000)
            writeShort(0x20 or 0b00001000)
            writeShort(2) // glyphIndex
            writeByte(10); writeByte(20)
            writeShort(16384) // 1.0f
            // component 1: int16 args (0b11), xy scale (0b01000000)
            writeShort(0b01000011)
            writeShort(3) // glyphIndex
            writeShort(-5); writeShort(15)
            writeShort(8192) // xScale = 0.5f
            writeShort(32768) // yScale = 2.0f
        }
        // Composite glyph 5 ('D'): int8 args (0b10) + 2x2 matrix (0b10000000), then uint16 args (0b01)
        val glyph5Composite = bytes {
            writeShort(-1); writeShort(0); writeShort(0); writeShort(500); writeShort(500)
            writeShort(0x20 or 0b10 or 0b10000000)
            writeShort(2) // glyphIndex
            writeByte(-12); writeByte(8)
            writeShort(16384); writeShort(0); writeShort(0); writeShort(16384)
            writeShort(0b01)
            writeShort(3) // glyphIndex
            writeShort(300); writeShort(400)
        }
        val glyph6ZeroContours = bytes {
            writeShort(0); writeShort(0); writeShort(0); writeShort(0); writeShort(0)
        }

        // Pad each glyph to an even length so short loca (offset / 2) is exact
        val allGlyphs = listOf(
            ByteArray(0), // id 0 (loca[0] == loca[1])
            evenPad(glyph1ZeroContours),
            evenPad(glyph2Simple),
            evenPad(glyph3Simple),
            evenPad(glyph4Composite),
            evenPad(glyph5Composite),
            evenPad(glyph6ZeroContours)
        )
        val offsets = IntArray(allGlyphs.size + 1)
        val glyfOut = ByteArrayOutputStream()
        var pos = 0
        allGlyphs.forEachIndexed { idx, g ->
            offsets[idx] = pos
            glyfOut.write(g)
            pos += g.size
        }
        offsets[allGlyphs.size] = pos
        return glyfOut.toByteArray() to offsets
    }

    private fun evenPad(src: ByteArray): ByteArray =
        if (src.size % 2 == 0) src else src + byteArrayOf(0)

    private fun buildLocaTable(offsets: IntArray, indexToLocFormat: Short): ByteArray = bytes {
        if (indexToLocFormat.toInt() == 0) {
            offsets.forEach { writeShort(it / 2) }
        } else {
            offsets.forEach { writeInt(it) }
        }
    }

    private fun buildMaxpTable(numGlyphs: Int): ByteArray = bytes {
        writeInt(0x00010000)
        writeShort(numGlyphs)
        writeShort(10) // maxPoints
        writeShort(4) // maxContours
        writeShort(20) // maxCompositePoints
        writeShort(8) // maxCompositeContours
        writeShort(2) // maxZones
        writeShort(0) // maxTwilightPoints
        writeShort(0) // maxStorage
        writeShort(0) // maxFunctionDefs
        writeShort(0) // maxInstructionDefs
        writeShort(0) // maxStackElements
        writeShort(16) // maxSizeOfInstructions
        writeShort(4) // maxComponentElements
        writeShort(2) // maxComponentDepth
    }

    private inline fun bytes(block: DataOutputStream.() -> Unit): ByteArray {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use {
            it.block()
            it.flush()
        }
        return baos.toByteArray()
    }
}
