package io.legado.app.ui.book.manga

import android.app.Application
import android.content.Intent
import android.net.Uri
import io.legado.app.R
import io.legado.app.base.BaseViewModel
import io.legado.app.constant.AppConst
import io.legado.app.constant.AppLog
import io.legado.app.constant.BookType
import io.legado.app.constant.EventBus
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.replaceBookAfterSourceChange
import io.legado.app.data.entities.BookChapter
import io.legado.app.data.entities.BookProgress
import io.legado.app.exception.NoStackTraceException
import io.legado.app.help.AppWebDav
import io.legado.app.help.book.BookHelp
import io.legado.app.help.book.isLocal
import io.legado.app.help.book.isLocalModified
import io.legado.app.help.book.removeType
import io.legado.app.help.book.simulatedTotalChapterNum
import io.legado.app.help.book.update
import io.legado.app.help.config.AppConfig
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.model.ReadManga
import io.legado.app.model.localBook.LocalBook
import io.legado.app.model.webBook.WebBook
import io.legado.app.ui.about.ReadRecordRestoreTarget
import io.legado.app.ui.about.extractReadRecordRestoreTarget
import io.legado.app.ui.about.resolveChapterPositionFromReadRecord
import io.legado.app.utils.ACache
import io.legado.app.utils.FileDoc
import io.legado.app.utils.createFileIfNotExist
import io.legado.app.utils.mapParallelSafe
import io.legado.app.utils.postEvent
import io.legado.app.utils.toastOnUi
import io.legado.app.utils.writeFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onEmpty
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.take
import splitties.init.appCtx

class ReadMangaViewModel(application: Application) : BaseViewModel(application) {

    private var changeSourceCoroutine: Coroutine<*>? = null

    /**
     * 初始化
     */
    fun initData(intent: Intent, success: (() -> Unit)? = null) {
        execute {
            ReadManga.inBookshelf = intent.getBooleanExtra("inBookshelf", true)
            val readRecordTarget = extractReadRecordRestoreTarget(intent)
            ReadManga.chapterChanged =
                intent.getBooleanExtra("chapterChanged", false) || readRecordTarget != null
            val bookUrl = intent.getStringExtra("bookUrl")
            val book = when {
                bookUrl.isNullOrEmpty() -> appDb.bookDao.lastReadBook
                else -> appDb.bookDao.getBook(bookUrl)
            } ?: ReadManga.book
            when {
                book != null -> initManga(book, readRecordTarget)
                else -> {
                    ReadManga.loadFail(context.getString(R.string.no_book), false)
                    AppLog.put("未找到漫画书籍\nbookUrl:$bookUrl")
                }
            }
        }.onSuccess {
            success?.invoke()
        }.onError {
            val msg = "初始化数据失败\n${it.localizedMessage}"
            AppLog.put(msg, it)
            ReadManga.loadFail(msg)
        }.onFinally {
            ReadManga.saveRead()
        }
    }

    private suspend fun initManga(
        book: Book,
        readRecordTarget: ReadRecordRestoreTarget? = null,
    ) {
        val isSameBook = ReadManga.book?.bookUrl == book.bookUrl
        if (isSameBook) {
            ReadManga.upData(book)
        } else {
            ReadManga.resetData(book)
        }
        if (!book.isLocal && book.tocUrl.isEmpty() && !loadBookInfo(book)) {
            return
        }

        if (book.isLocal && !checkLocalBookFileExist(book)) {
            return
        }

        if ((ReadManga.chapterSize == 0 || book.isLocalModified()) && !loadChapterListAwait(book)) {
            return
        }

        if (readRecordTarget != null) {
            val chapters = appDb.bookChapterDao.getChapterList(book.bookUrl)
            val (resolvedIndex, resolvedPos) =
                resolveChapterPositionFromReadRecord(readRecordTarget, chapters)
            book.durChapterIndex = resolvedIndex
            book.durChapterPos = resolvedPos
            chapters.getOrNull(resolvedIndex)?.title?.takeIf { it.isNotBlank() }?.let {
                book.durChapterTitle = it
            }
            ReadManga.durChapterIndex = resolvedIndex
            ReadManga.durChapterPos = resolvedPos
            book.update()
        }

        //开始加载内容
        if (!isSameBook || readRecordTarget != null) {
            ReadManga.loadContent()
        } else {
            ReadManga.loadOrUpContent()
        }

        if (ReadManga.chapterChanged) {
            // 有章节跳转不同步阅读进度
            ReadManga.chapterChanged = false
        } else if (ReadManga.inBookshelf) {
            if (AppConfig.syncBookProgressPlus) {
                ReadManga.syncProgress(
                    { progress -> ReadManga.mCallback?.sureNewProgress(progress) })
            } else {
                syncBookProgress(book)
            }
        }

        //自动换源
        if (!book.isLocal && ReadManga.bookSource == null) {
            autoChangeSource(book.name, book.author)
            return
        }
    }

    private suspend fun loadChapterListAwait(book: Book): Boolean {
        if (book.isLocal) {
            return runCatching {
                val cList = LocalBook.getChapterList(book)
                appDb.bookChapterDao.replaceByBook(book.bookUrl, cList)
                book.update()
                ReadManga.onChapterListUpdated(book)
                true
            }.getOrElse {
                currentCoroutineContext().ensureActive()
                ReadManga.loadFail(appCtx.getString(R.string.error_load_toc))
                false
            }
        }
        val bookSource = ReadManga.bookSource ?: run {
            ReadManga.loadFail(appCtx.getString(R.string.error_no_source))
            return false
        }
        val oldBook = book.copy()
        WebBook.getChapterListAwait(bookSource, book, true).onSuccess { cList ->
            if (oldBook.bookUrl == book.bookUrl) {
                book.update()
            } else {
                appDb.bookDao.replace(oldBook, book)
                BookHelp.updateCacheFolder(oldBook, book)
            }
            appDb.bookChapterDao.replaceByBook(book.bookUrl, cList)
            ReadManga.onChapterListUpdated(book)
            return true
        }.onFailure {
            currentCoroutineContext().ensureActive()
            //加载章节出错
            ReadManga.mCallback?.loadFail(appCtx.getString(R.string.error_load_toc))
            return false
        }
        return true
    }

    /**
     * 加载详情页
     */
    private suspend fun loadBookInfo(book: Book): Boolean {
        val source = ReadManga.bookSource ?: return true
        try {
            WebBook.getBookInfoAwait(source, book, canReName = false)
            return true
        } catch (e: Throwable) {
            currentCoroutineContext().ensureActive()
            ReadManga.mCallback?.loadFail("详情页出错: ${e.localizedMessage}")
            return false
        }
    }

    /**
     * 自动换源
     */
    private fun autoChangeSource(name: String, author: String) {
        if (!AppConfig.autoChangeSource) return
        execute {
            val sources = appDb.bookSourceDao.allImageEnabledPart
            flow {
                for (source in sources) {
                    source.getBookSource()?.let {
                        emit(it)
                    }
                }
            }.onStart {
                // 自动换源

            }.mapParallelSafe(AppConfig.threadCount) { source ->
                val book = WebBook.preciseSearchAwait(source, name, author).getOrThrow()
                if (book.tocUrl.isEmpty()) {
                    WebBook.getBookInfoAwait(source, book)
                }
                val toc = WebBook.getChapterListAwait(source, book).getOrThrow()
                if (toc.isEmpty()) throw NoStackTraceException("目录为空")
                val chapter = toc.getOrElse(book.durChapterIndex) {
                    toc.last()
                }
                val nextChapter = toc.getOrElse(chapter.index + 1) {
                    toc.first()
                }
                WebBook.getContentAwait(
                    bookSource = source,
                    book = book,
                    bookChapter = chapter,
                    nextChapterUrl = nextChapter.url
                )
                book to toc
            }.take(1).onEach { (book, toc) ->
                changeTo(book, toc)
            }.onEmpty {
                throw NoStackTraceException("没有合适书源")
            }.onCompletion {
                // 换源完成
            }.catch {
                AppLog.put("自动换源失败\n${it.localizedMessage}", it)
                context.toastOnUi("自动换源失败\n${it.localizedMessage}")
            }.collect()
        }
    }

    /**
     * 同步进度
     */
    fun syncBookProgress(
        book: Book,
        alertSync: ((progress: BookProgress) -> Unit)? = null
    ) {
        if (!AppConfig.syncBookProgress) return
        execute {
            AppWebDav.getBookProgress(book)
        }.onError {
            AppLog.put("拉取阅读进度失败《${book.name}》\n${it.localizedMessage}", it)
        }.onSuccess { progress ->
            progress ?: return@onSuccess
            if (progress.durChapterIndex == book.durChapterIndex && progress.durChapterPos == book.durChapterPos) {
                return@onSuccess
            }
            if (progress.durChapterIndex < book.durChapterIndex ||
                (progress.durChapterIndex == book.durChapterIndex
                        && progress.durChapterPos < book.durChapterPos)
            ) {
                alertSync?.invoke(progress)
            } else if (progress.durChapterIndex < book.simulatedTotalChapterNum()) {
                ReadManga.setProgress(progress)
                AppLog.put("自动同步阅读进度成功《${book.name}》 ${progress.durChapterTitle}")
                context.toastOnUi("已同步最新漫画阅读进度")
            }
        }
    }

    /**
     * 换源
     */
    fun changeTo(book: Book, toc: List<BookChapter>, onSuccess: () -> Unit = {}) {
        changeSourceCoroutine?.cancel()
        changeSourceCoroutine = execute {
            //换源中
            ReadManga.upReadTime()
            ReadManga.book?.migrateTo(book, toc)
            book.removeType(BookType.updateError)
            replaceBookAfterSourceChange(ReadManga.book, book, toc)
            ReadManga.resetData(book)
            ReadManga.loadContent()
        }.onSuccess {
            onSuccess()
        }.onError {
            AppLog.put("换源失败\n$it", it, true)
            ReadManga.loadFail("换源失败: ${it.localizedMessage}")
        }.onFinally {
            postEvent(EventBus.SOURCE_CHANGED, book.bookUrl)
        }
    }

    private fun checkLocalBookFileExist(book: Book): Boolean {
        return try {
            LocalBook.getBookInputStream(book).use { }
            true
        } catch (e: Throwable) {
            ReadManga.loadFail("打开本地漫画出错: ${e.localizedMessage}", false)
            false
        }
    }

    fun openChapter(index: Int, durChapterPos: Int = 0) {
        if (index < ReadManga.chapterSize) {
            ReadManga.showLoading()
            ReadManga.durChapterIndex = index
            ReadManga.durChapterPos = durChapterPos
            ReadManga.saveRead()
            ReadManga.loadContent()
        }
    }

    fun removeFromBookshelf(success: (() -> Unit)?) {
        val book = ReadManga.book
        execute {
            book?.delete()
        }.onSuccess {
            success?.invoke()
        }
    }

    override fun onCleared() {
        super.onCleared()
        changeSourceCoroutine?.cancel()
    }

    fun refreshContentDur(book: Book) {
        execute {
            val chapter = appDb.bookChapterDao.getChapter(book.bookUrl, ReadManga.durChapterIndex)
            if (chapter == null) {
                ReadManga.loadFail("未找到章节")
                return@execute
            }
            BookHelp.delContent(book, chapter)
            openChapter(ReadManga.durChapterIndex, ReadManga.durChapterPos)
        }
    }

    fun saveImage(src: String?, uri: Uri) {
        src ?: return
        val book = ReadManga.book ?: return
        execute {
            BookHelp.saveImage(ReadManga.bookSource, book, src)
            val image = BookHelp.getImage(book, src)
            if (!image.isFile) throw NoStackTraceException("图片下载失败")
            try {
                FileDoc.fromDir(uri).createFileIfNotExist(image.name).writeFile(image)
            } catch (error: Exception) {
                ACache.get().remove(AppConst.imagePathKey)
                throw error
            }
        }.onError {
            AppLog.put("保存图片出错\n${it.localizedMessage}", it)
            context.toastOnUi("保存图片出错\n${it.localizedMessage}")
        }
    }
}
