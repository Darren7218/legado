package io.legado.app.ui.about

import android.content.Intent
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.data.entities.ReadRecord
import io.legado.app.data.entities.ReadRecordAuthors
import io.legado.app.data.entities.ReadRecordShow
import io.legado.app.help.book.isNotShelf
import io.legado.app.help.book.resolveDurChapterIndex
import io.legado.app.utils.cnCompare

internal const val READ_RECORD_SORT_NAME = 0
internal const val READ_RECORD_SORT_DURATION = 1
internal const val READ_RECORD_SORT_LAST_READ = 2

internal const val EXTRA_FROM_READ_RECORD = "fromReadRecord"
internal const val EXTRA_READ_RECORD_CHAPTER_TITLE = "readRecordChapterTitle"

internal data class ReadRecordRestoreTarget(
    val chapterIndex: Int,
    val chapterPos: Int,
    val chapterTitle: String?,
)

internal fun sortReadRecords(
    records: List<ReadRecordShow>,
    sortMode: Int,
): List<ReadRecordShow> {
    return when (sortMode) {
        READ_RECORD_SORT_DURATION -> records.sortedWith(
            Comparator { o1, o2 ->
                o2.readTime.compareTo(o1.readTime).takeIf { it != 0 }
                    ?: o2.lastRead.compareTo(o1.lastRead).takeIf { it != 0 }
                    ?: o1.bookName.cnCompare(o2.bookName).takeIf { it != 0 }
                    ?: o1.displayAuthor.cnCompare(o2.displayAuthor)
            }
        )

        READ_RECORD_SORT_LAST_READ -> records.sortedWith(
            Comparator { o1, o2 ->
                o2.lastRead.compareTo(o1.lastRead).takeIf { it != 0 }
                    ?: o2.readTime.compareTo(o1.readTime).takeIf { it != 0 }
                    ?: o1.bookName.cnCompare(o2.bookName).takeIf { it != 0 }
                    ?: o1.displayAuthor.cnCompare(o2.displayAuthor)
            }
        )

        else -> records.sortedWith(
            Comparator { o1, o2 ->
                o1.bookName.cnCompare(o2.bookName).takeIf { it != 0 }
                    ?: o1.displayAuthor.cnCompare(o2.displayAuthor)
            }
        )
    }
}

internal fun readRecordCandidateNames(
    item: ReadRecordShow,
    physicalRecords: List<ReadRecord>,
): List<String> {
    val names = linkedSetOf<String>()
    if (item.bookName.isNotBlank()) {
        names.add(item.bookName)
    }
    physicalRecords.forEach { record ->
        if (record.bookName.isNotBlank()) {
            names.add(record.bookName)
        }
    }
    return names.toList()
}

private fun pickBestBookCandidate(matches: List<Book>): Book? {
    return matches.sortedWith(
        compareByDescending<Book> { !it.isNotShelf }
            .thenByDescending { it.durChapterTime }
    ).firstOrNull()
}

internal fun findBookForReadRecord(
    item: ReadRecordShow,
    physicalRecords: List<ReadRecord>,
    candidates: List<Book>,
): Book? {
    if (candidates.isEmpty()) return null

    pickBestBookCandidate(
        candidates.filter { it.name == item.bookName && it.author == item.author }
    )?.let { return it }

    val physicalKeys = physicalRecords.flatMapTo(hashSetOf()) { record ->
        buildList {
            add(record.bookName to record.author)
            record.resolvedAuthor?.let { resolved ->
                add(record.bookName to resolved)
            }
        }
    }
    if (physicalKeys.isNotEmpty()) {
        pickBestBookCandidate(
            candidates.filter { (it.name to it.author) in physicalKeys }
        )?.let { return it }
    }

    val candidateNames = readRecordCandidateNames(item, physicalRecords).toSet()
    if (item.hasCombinedAuthors) {
        val decodedAuthors = ReadRecordAuthors.decode(item.author)
        pickBestBookCandidate(
            candidates.filter { it.name in candidateNames && it.author in decodedAuthors }
        )?.let { return it }
    }

    if (item.author.isBlank() || physicalRecords.any { it.author.isBlank() }) {
        pickBestBookCandidate(
            candidates.filter { it.name in candidateNames }
        )?.let { return it }
    }

    return null
}

internal fun resolveSearchBookIdentityCandidates(
    item: ReadRecordShow,
    physicalRecords: List<ReadRecord>,
): List<Pair<String, String>> {
    val identities = linkedSetOf<Pair<String, String>>()
    identities.add(item.bookName to item.author)
    physicalRecords.forEach { record ->
        identities.add(record.bookName to record.author)
        record.resolvedAuthor?.takeIf { it.isNotBlank() }?.let { resolved ->
            identities.add(record.bookName to resolved)
        }
    }
    val candidateNames = readRecordCandidateNames(item, physicalRecords)
    if (item.hasCombinedAuthors) {
        val decodedAuthors = ReadRecordAuthors.decode(item.author)
        candidateNames.forEach { name ->
            decodedAuthors.forEach { author ->
                identities.add(name to author)
            }
        }
    }
    if (item.author.isBlank() || physicalRecords.any { it.author.isBlank() }) {
        candidateNames.forEach { name ->
            identities.add(name to "")
        }
    }
    return identities.toList()
}

internal fun resolveReadRecordRestoreTarget(
    book: Book,
    item: ReadRecordShow,
): ReadRecordRestoreTarget? {
    if (item.lastChapterIndex < 0 && item.lastChapterTitle.isNullOrBlank()) {
        return null
    }
    val snapshotIndex = item.lastChapterIndex.coerceAtLeast(0)
    val snapshotPos = item.lastChapterPos.coerceAtLeast(0)
    val hasSnapshotProgress =
        snapshotIndex > 0 || snapshotPos > 0 || !item.lastChapterTitle.isNullOrBlank()
    val shouldRestore =
        (book.durChapterIndex == 0 && book.durChapterPos == 0 && hasSnapshotProgress) ||
            (item.lastRead > book.durChapterTime &&
                (snapshotIndex != book.durChapterIndex || snapshotPos != book.durChapterPos))
    if (!shouldRestore) return null
    return ReadRecordRestoreTarget(
        chapterIndex = snapshotIndex,
        chapterPos = snapshotPos,
        chapterTitle = item.lastChapterTitle,
    )
}

internal fun resolveChapterPositionFromReadRecord(
    target: ReadRecordRestoreTarget,
    chapters: List<BookChapter>,
): Pair<Int, Int> {
    val requestedIndex = target.chapterIndex.coerceAtLeast(0)
    val requestedPos = target.chapterPos.coerceAtLeast(0)
    if (chapters.isEmpty()) {
        return requestedIndex to requestedPos
    }
    val clampedIndex = requestedIndex.coerceIn(0, chapters.lastIndex)
    val title = target.chapterTitle?.trim().orEmpty()
    if (title.isEmpty()) {
        return clampedIndex to if (clampedIndex == requestedIndex) requestedPos else 0
    }
    if (chapters[clampedIndex].title.trim() == title) {
        return clampedIndex to if (clampedIndex == requestedIndex) requestedPos else 0
    }
    if (clampedIndex == 0) {
        val exactMatch = chapters.indexOfFirst { it.title.trim() == title }
        return if (exactMatch >= 0) {
            exactMatch to if (exactMatch == requestedIndex) requestedPos else 0
        } else {
            0 to if (requestedIndex == 0) requestedPos else 0
        }
    }
    val matchedIndex = resolveDurChapterIndex(
        oldDurChapterIndex = clampedIndex,
        oldDurChapterName = title,
        newChapterList = chapters,
        searchAllChapterNumbers = true,
    ).coerceIn(0, chapters.lastIndex)
    return matchedIndex to if (matchedIndex == requestedIndex) requestedPos else 0
}

internal fun extractReadRecordRestoreTarget(intent: Intent): ReadRecordRestoreTarget? {
    if (!intent.getBooleanExtra(EXTRA_FROM_READ_RECORD, false)) {
        return null
    }
    val index = intent.getIntExtra("index", -1)
    val chapterPos = intent.getIntExtra("chapterPos", 0)
    val title = intent.getStringExtra(EXTRA_READ_RECORD_CHAPTER_TITLE)
    intent.removeExtra(EXTRA_FROM_READ_RECORD)
    intent.removeExtra(EXTRA_READ_RECORD_CHAPTER_TITLE)
    intent.removeExtra("index")
    intent.removeExtra("chapterPos")
    if (index < 0 && title.isNullOrBlank()) {
        return null
    }
    return ReadRecordRestoreTarget(
        chapterIndex = index.coerceAtLeast(0),
        chapterPos = chapterPos.coerceAtLeast(0),
        chapterTitle = title,
    )
}
