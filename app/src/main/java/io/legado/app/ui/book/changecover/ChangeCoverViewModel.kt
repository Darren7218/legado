package io.legado.app.ui.book.changecover

import android.app.Application
import android.os.Bundle
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import io.legado.app.base.BaseViewModel
import io.legado.app.constant.AppConst
import io.legado.app.constant.AppLog
import io.legado.app.constant.AppPattern
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.BookSourcePart
import io.legado.app.data.entities.SearchBook
import io.legado.app.help.config.AppConfig
import io.legado.app.model.BookCover
import io.legado.app.model.webBook.WebBook
import io.legado.app.utils.mapParallelSafe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.util.concurrent.Executors
import kotlin.math.min

class ChangeCoverViewModel(application: Application) : BaseViewModel(application) {
    private val threadCount = AppConfig.threadCount
    private val searchStateLock = Any()
    private var searchPool: ExecutorCoroutineDispatcher? = null
    private var searchSuccess: ((SearchBook) -> Unit)? = null
    private var upAdapter: (() -> Unit)? = null
    private var bookSourceParts = arrayListOf<BookSourcePart>()
    private val defaultCover by lazy {
        listOf(
            SearchBook(
                bookUrl = "default_cover://local",
                originName = "默认封面",
                name = name,
                author = author,
                coverUrl = "use_default_cover"
            )
        )
    }
    private var task: Job? = null
    val searchStateData = MutableLiveData<Int>()
    var name: String = ""
    var author: String = ""
    val searchBooks: MutableList<SearchBook> = arrayListOf()
    val dataFlow = callbackFlow {

        searchSuccess = { searchBook ->
            val snapshot = synchronized(searchBooks) {
                if (!searchBooks.contains(searchBook)) {
                    searchBooks.add(searchBook)
                    defaultCover + searchBooks.sortedBy { it.originOrder }
                } else {
                    null
                }
            }
            if (snapshot != null) {
                trySend(snapshot)
            }
        }

        upAdapter = {
            val snapshot = synchronized(searchBooks) {
                defaultCover + searchBooks.sortedBy { it.originOrder }
            }
            trySend(snapshot)
        }

        val initialBooks = appDb.searchBookDao.getEnableHasCover(name, author)
        val initialSize = synchronized(searchBooks) {
            searchBooks.addAll(initialBooks)
            trySend(defaultCover + searchBooks.toList())
            searchBooks.size
        }

        if (initialSize <= 1) {
            startSearch()
        }

        awaitClose {
            synchronized(searchBooks) {
                searchBooks.clear()
            }
            searchSuccess = null
            upAdapter = null
        }
    }.flowOn(IO)

    fun initData(arguments: Bundle?) {
        arguments?.let { bundle ->
            bundle.getString("name")?.let {
                name = it
            }
            bundle.getString("author")?.let {
                author = it.replace(AppPattern.authorRegex, "")
            }
        }
    }

    private fun initSearchPool() {
        searchPool?.close()
        searchPool = Executors
            .newFixedThreadPool(min(threadCount, AppConst.MAX_THREAD)).asCoroutineDispatcher()
    }

    private fun startSearch() {
        execute {
            val enabledParts = if (searchStateData.value == 2) null else appDb.bookSourceDao.allEnabledPart
            synchronized(searchStateLock) {
                stopSearch()
                if (searchStateData.value == 2) {
                    upAdapter?.invoke()
                    initSearchPool()
                    search()
                    return@execute
                }
                synchronized(searchBooks) {
                    searchBooks.clear()
                }
                upAdapter?.invoke()
                bookSourceParts.clear()
                bookSourceParts.addAll(enabledParts.orEmpty())
                initSearchPool()
                searchWithBookCover()
            }
        }
    }

    private fun searchWithBookCover() {
        val pool = searchPool ?: return
        task = viewModelScope.launch(pool) {
            searchStateData.postValue(1)
            try {
                val tempBook = Book(name = name, author = author)
                val coverUrl = BookCover.searchCover(tempBook)
                if (!coverUrl.isNullOrEmpty()) {
                    val searchBook = SearchBook(
                        bookUrl = "book_cover_rule://$coverUrl",
                        originName = "封面规则",
                        name = name,
                        author = author,
                        coverUrl = coverUrl,
                        originOrder = -1
                    )
                    searchSuccess?.invoke(searchBook)
                    searchStateData.postValue(2)
                } else {
                    runSourceSearch()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.put("封面规则搜索出错\n${e.localizedMessage}", e)
                runSourceSearch()
            }
        }
    }

    private fun search() {
        val pool = searchPool ?: return
        task = viewModelScope.launch(pool) {
            runSourceSearch()
        }
    }

    private suspend fun runSourceSearch() {
        val sourcesSnapshot = synchronized(searchStateLock) { bookSourceParts.toList() }
        flow {
            for (bs in sourcesSnapshot) {
                bs.getBookSource()?.let {
                    emit(it)
                }
            }
        }.onStart {
            searchStateData.postValue(1)
        }.mapParallelSafe(threadCount) {
            withTimeout(60000L) {
                search(it)
            }
        }.onCompletion {
            searchStateData.postValue(0)
        }.catch {
            AppLog.put("封面换源搜索出错\n${it.localizedMessage}", it)
        }.collect()
    }

    private suspend fun search(source: BookSource) {
        if (source.getSearchRule().coverUrl.isNullOrBlank()) {
            return
        }
        val searchBook = WebBook.searchBookAwait(
            source,
            name,
            filter = { fName, fAuthor, _ -> fName == name && fAuthor == author },
            shouldBreak = { it > 0 }
        ).firstOrNull() ?: return
        if (!searchBook.coverUrl.isNullOrEmpty()) {
            appDb.searchBookDao.insert(searchBook)
            searchSuccess?.invoke(searchBook)
        }
    }

    fun startOrStopSearch() {
        synchronized(searchStateLock) {
            if (task == null || task?.isActive != true) {
                startSearch()
            } else {
                searchStateData.postValue(0)
                stopSearch()
            }
        }
    }

    private fun stopSearch() {
        synchronized(searchStateLock) {
            task?.cancel()
            task = null
            searchPool?.close()
            searchPool = null
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopSearch()
    }

}