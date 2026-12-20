package io.legado.app.model.localBook

import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.utils.DebugLog
import io.legado.app.utils.FileUtils
import io.legado.app.utils.printOnDebug
import me.ag2s.umdlib.domain.UmdBook
import me.ag2s.umdlib.umd.UmdReader
import java.io.File
import java.io.InputStream

class UmdFile(var book: Book) {
    companion object : BaseLocalBookParse {
        private var uFile: UmdFile? = null

        @Synchronized
        private fun getUFile(book: Book): UmdFile {
            if (uFile == null || uFile?.openedBookUrl != book.bookUrl) {
                uFile = UmdFile(book)
                return uFile!!
            }
            uFile?.book = book
            return uFile!!
        }

        @Synchronized
        override fun getChapterList(book: Book): ArrayList<BookChapter> {
            return getUFile(book).getChapterList()
        }

        @Synchronized
        override fun getContent(book: Book, chapter: BookChapter): String? {
            return getUFile(book).getContent(chapter)
        }

        @Synchronized
        override fun getImage(
            book: Book,
            href: String
        ): InputStream? {
            return getUFile(book).getImage(href)
        }


        @Synchronized
        override fun upBookInfo(book: Book) {
            return getUFile(book).upBookInfo()
        }

        @Synchronized
        fun clear(bookUrl: String) {
            if (uFile?.openedBookUrl == bookUrl) {
                uFile = null
            }
        }

        @Synchronized
        fun clear() {
            uFile = null
        }
    }

    private val openedBookUrl = book.bookUrl

    private var umdBook: UmdBook? = null
        get() {
            if (field != null) {
                return field
            }
            field = readUmd()
            return field
        }

    init {
        upBookCover(true)
    }

    private fun readUmd(): UmdBook? {
        return LocalBook.getBookInputStream(book).use {
            UmdReader().read(it)
        }
    }

    private fun upBookCover(fastCheck: Boolean = false) {
        try {
            umdBook?.let {
                val coverPath = book.coverUrl?.takeIf { path -> path.isNotBlank() }
                    ?: LocalBook.getCoverPath(book).also { path -> book.coverUrl = path }
                if (fastCheck && File(coverPath).exists()) {
                    return
                }
                val coverData = it.cover?.coverData?.takeIf { data -> data.isNotEmpty() } ?: return@let
                FileUtils.writeBytes(coverPath, coverData)
            }
        } catch (e: Exception) {
            e.printOnDebug()
        }
    }

    private fun upBookInfo() {
        val umd = umdBook
        if (umd == null) {
            uFile = null
            book.intro = "书籍导入异常"
        } else {
            upBookCover()
            val hd = umd.header
            book.name = hd.title ?: book.originName
            book.author = hd.author.orEmpty()
            book.kind = hd.bookType
        }
    }

    private fun getContent(chapter: BookChapter): String? {
        return umdBook?.chapters?.getContentString(chapter.index)
    }

    private fun getChapterList(): ArrayList<BookChapter> {
        val chapterList = ArrayList<BookChapter>()
        val chapters = umdBook?.chapters ?: return chapterList
        chapters.titles?.forEachIndexed { index, _ ->
            val title = chapters.getTitle(index)
            val chapter = BookChapter()
            chapter.title = title
            chapter.index = index
            chapter.bookUrl = book.bookUrl
            chapter.url = index.toString()
            DebugLog.d(javaClass.name, chapter.url)
            chapterList.add(chapter)
        }
        return chapterList
    }

    private fun getImage(@Suppress("UNUSED_PARAMETER") href: String): InputStream? {
        return null
    }

}
