package io.legado.app.lib.mobi

import io.legado.app.lib.mobi.entities.FdstHeader
import io.legado.app.lib.mobi.entities.Fragment
import io.legado.app.lib.mobi.entities.KF8Pos
import io.legado.app.lib.mobi.entities.KF8Resource
import io.legado.app.lib.mobi.entities.KF8Section
import io.legado.app.lib.mobi.entities.MobiEntryHeaders
import io.legado.app.lib.mobi.entities.NCX
import io.legado.app.lib.mobi.entities.Skeleton
import io.legado.app.lib.mobi.entities.TOC
import io.legado.app.lib.mobi.utils.readString
import io.legado.app.lib.mobi.utils.readUInt32
import java.nio.ByteBuffer
import java.util.Locale

/**
 * Kindle Format 8 Book
 */
@Suppress("SpellCheckingInspection")
class KF8Book(
    pdbFile: PDBFile,
    headers: MobiEntryHeaders,
    kf8BoundaryOffset: Int,
    resourceStart: Int
) : MobiBook(pdbFile, headers, kf8BoundaryOffset, resourceStart) {

    private var fdstTableStarts: IntArray? = null
    private var fdstTableEnds: IntArray? = null
    private lateinit var skelTable: List<Skeleton>
    private lateinit var fragTable: List<Fragment>
    private var kf8 = requireNotNull(headers.kf8) { "Missing KF8 header" }
    lateinit var sections: List<KF8Section>
    lateinit var sectionIdMap: LinkedHashMap<Int, ArrayList<TOC>>

    init {
        readFdstTable()
        readSkelTable()
        readFragTable()
        processSections()
        processNCX()
        processSectionsMap()
    }

    /**
     * 建立 section id -> toc 的 map
     */
    private fun processSectionsMap() {
        sectionIdMap = linkedMapOf()
        val currentToc = toc ?: return
        fun fmap(item: TOC) {
            val index = getIndexByHref(item.href)
            if (index == -1) return
            val array = sectionIdMap.getOrPut(index) { arrayListOf() }
            array.add(item)
            item.subitems?.forEach(::fmap)
        }
        currentToc.forEach(::fmap)
    }

    fun parsePosURI(href: String): KF8Pos? {
        val match = kindlePosRegex.find(href) ?: return null
        val fid = match.groupValues[1].toIntOrNull(32) ?: return null
        val off = match.groupValues[2].toIntOrNull(32) ?: return null
        return KF8Pos(fid, off)
    }

    private fun parseResourceURI(href: String): KF8Resource? {
        val match = kindleResourceRegex.find(href) ?: return null
        val resourceType = match.groupValues[1]
        val id = match.groupValues[2].toIntOrNull(32) ?: return null
        val type = match.groupValues[3]
        return KF8Resource(resourceType, id, type)
    }

    fun getResourceByHref(href: String): ByteArray? {
        val resource = parseResourceURI(href) ?: return null
        if (resource.resourceType == "flow" || resource.id < 1) return null
        return getResource(resource.id - 1).array()
    }

    fun getSectionByHref(href: String): KF8Section? {
        val index = getIndexByHref(href)
        return sections.getOrNull(index)
    }

    private fun getIndexByHref(href: String): Int {
        val pos = parsePosURI(href) ?: return -1
        return getIndexByFID(pos.fid)
    }

    private fun getIndexByFID(fid: Int): Int {
        return sections.indexOfFirst {
            it.frags.any { frag ->
                frag.index == fid
            }
        }
    }

    fun getTextByHref(href: String, nextHref: String): String {
        val pos = parsePosURI(href) ?: return ""
        val nextPos = parsePosURI(nextHref)
        val index = getIndexByFID(pos.fid)
        if (index !in sections.indices) return ""
        val nextIndex = nextPos?.let { getIndexByFID(it.fid) } ?: -1
        val startFid = pos.fid
        val endFid = if (nextPos != null && index == nextIndex) nextPos.fid else Int.MAX_VALUE
        val section = sections[index]
        val skel = section.skeleton
        val droppedFrags = section.frags.filter { it.index < startFid }
        var droppedFragsLength = droppedFrags.sumOf { it.length }
        val frags = section.frags.filter { it.index in startFid..endFid }
        if (frags.isEmpty()) return ""
        val length = skel.length + frags.sumOf { it.length }
        val raw = getRaw(skel.offset, section.length)
        if (raw.size < skel.length) return ""
        val firstFragOffset = pos.offset.coerceIn(0, frags.first().length)
        val lastFragDroppedLength =
            if (nextPos != null && index == nextIndex) (frags.last().length - nextPos.offset).coerceIn(0, frags.last().length) else 0
        val targetSize = length - firstFragOffset - lastFragDroppedLength
        if (targetSize < skel.length) return ""
        val skeleton = ByteArray(targetSize)
        var leftBytes = skeleton.size
        raw.copyInto(skeleton, 0, 0, skel.length)
        leftBytes -= skel.length
        for ((i, frag) in frags.withIndex()) {
            val isFirstFrag = i == 0
            val isLastFrag = i == frags.lastIndex
            val firstTrim = if (isFirstFrag) firstFragOffset else 0
            val lastTrim = if (isLastFrag) lastFragDroppedLength else 0
            val copyLen = frag.length - firstTrim - lastTrim
            if (copyLen < 0) continue
            val insertOffset = frag.insertOffset - skel.offset - droppedFragsLength
            val offset = skel.length + frag.offset
            val currentEnd = skeleton.size - leftBytes
            if (insertOffset !in 0..currentEnd || insertOffset + copyLen > skeleton.size) {
                return ""
            }
            if (offset + firstTrim < 0 || offset + firstTrim + copyLen > raw.size) {
                return ""
            }
            skeleton.copyInto(
                skeleton,
                insertOffset + copyLen,
                insertOffset,
                currentEnd
            )
            raw.copyInto(
                skeleton,
                insertOffset,
                offset + firstTrim,
                offset + firstTrim + copyLen
            )
            leftBytes -= copyLen
            if (isFirstFrag) {
                droppedFragsLength += firstFragOffset
            }
        }
        return String(skeleton, charset)
    }

    fun getSectionText(section: KF8Section): String {
        val skel = section.skeleton
        val frags = section.frags
        val length = section.length
        val raw = getRaw(skel.offset, length)
        if (raw.size < skel.length || skel.length < 0) return ""
        val skeleton = ByteArray(raw.size)
        var leftBytes = raw.size
        raw.copyInto(skeleton, 0, 0, skel.length)
        leftBytes -= skel.length
        for (frag in frags) {
            if (frag.length < 0) continue
            val insertOffset = frag.insertOffset - skel.offset
            val offset = skel.length + frag.offset
            val currentEnd = skeleton.size - leftBytes
            if (insertOffset !in 0..currentEnd || insertOffset + frag.length > skeleton.size) {
                return ""
            }
            if (offset < 0 || offset + frag.length > raw.size) {
                return ""
            }
            skeleton.copyInto(
                skeleton,
                insertOffset + frag.length,
                insertOffset,
                currentEnd
            )
            raw.copyInto(skeleton, insertOffset, offset, offset + frag.length)
            leftBytes -= frag.length
        }
        return String(skeleton, charset)
    }

    private fun getRaw(offset: Int, len: Int): ByteArray {
        if (offset < 0 || len <= 0) return ByteArray(0)
        val inputStream = getTextRecordInputStream()
        var remainingSkip = offset.toLong()
        while (remainingSkip > 0L) {
            val skipped = inputStream.skip(remainingSkip)
            if (skipped > 0L) {
                remainingSkip -= skipped
            } else {
                if (inputStream.read() == -1) return ByteArray(0)
                remainingSkip--
            }
        }
        val byteArray = ByteArray(len)
        var totalRead = 0
        while (totalRead < len) {
            val read = inputStream.read(byteArray, totalRead, len - totalRead)
            if (read <= 0) break
            totalRead += read
        }
        return if (totalRead == len) byteArray else byteArray.copyOf(totalRead)
    }

    private fun processNCX() {
        val ncx = getNCX() ?: return
        fun fmap(item: NCX): TOC? {
            val (fid, off) = item.pos ?: return null
            val href = makePosURI(fid, off)
            return TOC(item.label, href, item.children?.mapNotNull(::fmap))
        }
        toc = ncx.mapNotNull(::fmap)
    }

    private fun makePosURI(fid: Int, off: Int): String {
        val encodedFid = fid.toString(32).uppercase(Locale.ROOT).padStart(4, '0')
        val encodedOff = off.toString(32).uppercase(Locale.ROOT).padStart(10, '0')
        return "kindle:pos:fid:$encodedFid:off:$encodedOff"
    }

    private fun processSections() {
        sections = skelTable.fold(arrayListOf()) { arr, skel ->
            val last = arr.lastOrNull()
            val index = arr.size
            val fragStart = last?.fragEnd ?: 0
            val fragEnd = fragStart + skel.numFrag
            val frags = fragTable.slice(fragStart..<fragEnd)
            val length = skel.length + frags.sumOf { it.length }
            val totalLength = (last?.totalLength ?: 0) + length
            val href = frags.firstOrNull()?.let { makePosURI(it.index, 0) } ?: ""
            val section = KF8Section(index, skel, frags, fragEnd, length, totalLength, href)
            last?.next = section
            arr.add(section)
            arr
        }
    }

    private fun readFragTable() {
        val fragData = getIndexData(kf8.frag)
        fragTable = fragData.table.map { indexEntry ->
            val tagMap = indexEntry.tagMap
            Fragment(
                indexEntry.label.toInt(),
                fragData.cncx.getValue(tagMap.getValue(2).tagValues[0]),
                tagMap.getValue(4).tagValues[0],
                tagMap.getValue(6).tagValues[0],
                tagMap.getValue(6).tagValues[1]
            )
        }
    }

    private fun readSkelTable() {
        skelTable = getIndexData(kf8.skel).table.mapIndexed { index, indexEntry ->
            val tagMap = indexEntry.tagMap
            Skeleton(
                index,
                indexEntry.label,
                tagMap.getValue(1).tagValues[0],
                tagMap.getValue(6).tagValues[0],
                tagMap.getValue(6).tagValues[1],
            )
        }
    }

    private fun readFdstTable() {
        try {
            val fdstBuffer = getRecord(kf8.fdst)
            if (fdstBuffer.limit() < 12) return
            val fdstHeader = readFdstHeader(fdstBuffer)
            val availableEntries = (fdstBuffer.limit() - 12).toLong() / 8L
            if (fdstHeader.numEntries < 0 || fdstHeader.numEntries.toLong() > availableEntries) {
                error("Invalid FDST numEntries: ${fdstHeader.numEntries}")
            }
            val starts = IntArray(fdstHeader.numEntries)
            val ends = IntArray(fdstHeader.numEntries)
            fdstBuffer.position(12)
            for (i in 0..<fdstHeader.numEntries) {
                starts[i] = fdstBuffer.readUInt32()
                ends[i] = fdstBuffer.readUInt32()
            }
            fdstTableStarts = starts
            fdstTableEnds = ends
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun readFdstHeader(buffer: ByteBuffer): FdstHeader {
        val magic = buffer.readString(0, 4)
        if (magic != "FDST") error("Missing FDST record")
        val numEntries = buffer.readUInt32(8)
        return FdstHeader(magic, numEntries)
    }

    companion object {
        val kindlePosRegex = "kindle:pos:fid:(\\w+):off:(\\w+)".toRegex()
        val kindleResourceRegex =
            "kindle:(flow|embed):(\\w+)(?:\\?mime=(\\w+/[-+.\\w]+))?".toRegex()
    }

}
