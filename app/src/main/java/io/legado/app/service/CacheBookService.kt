package io.legado.app.service

import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.lifecycle.lifecycleScope
import io.legado.app.R
import io.legado.app.base.BaseService
import io.legado.app.constant.AppConst
import io.legado.app.constant.AppLog
import io.legado.app.constant.EventBus
import io.legado.app.constant.IntentAction
import io.legado.app.constant.NotificationId
import io.legado.app.data.appDb
import io.legado.app.help.config.AppConfig
import io.legado.app.model.CacheBook
import io.legado.app.model.webBook.WebBook
import io.legado.app.ui.book.cache.CacheActivity
import io.legado.app.utils.activityPendingIntent
import io.legado.app.utils.notifySafely
import io.legado.app.utils.postEvent
import io.legado.app.utils.servicePendingIntent
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Dispatchers.Main
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import splitties.init.appCtx
import splitties.systemservices.notificationManager
import kotlin.math.min

internal fun normalizeServiceThreadCount(
    requested: Int,
    maxThreads: Int = AppConst.MAX_THREAD,
): Int = requested.coerceIn(1, maxThreads.coerceAtLeast(1))

internal fun resolveCacheChapterRange(
    start: Int,
    end: Int,
    lastChapterIndex: Int,
): IntRange? {
    if (lastChapterIndex < 0) return null
    val normalizedStart = start.coerceIn(0, lastChapterIndex)
    val normalizedEnd = if (end < 0) {
        lastChapterIndex
    } else {
        min(end, lastChapterIndex)
    }
    if (normalizedEnd < normalizedStart) return null
    return normalizedStart..normalizedEnd
}

/**
 * 缓存书籍服务
 */
class CacheBookService : BaseService() {

    companion object {
        @Volatile
        var isRun = false
            private set
    }

    private val threadCount = normalizeServiceThreadCount(AppConfig.threadCount)
    private val cachePool = IO.limitedParallelism(threadCount)
    @Volatile
    private var downloadJob: Job? = null
    private val pendingAddCount = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile
    private var latestStartId = 0
    private var notificationContent = appCtx.getString(R.string.service_starting)
    private val tocLocks = io.legado.app.help.book.RefCountedMutexLock()
    private val notificationBuilder by lazy {
        val builder = NotificationCompat.Builder(this, AppConst.channelIdDownload)
            .setSmallIcon(R.drawable.ic_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentTitle(getString(R.string.offline_cache))
            .setContentIntent(activityPendingIntent<CacheActivity>("cacheActivity"))
        builder.addAction(
            R.drawable.ic_stop_black_24dp,
            getString(R.string.cancel),
            servicePendingIntent<CacheBookService>(IntentAction.stop)
        )
        builder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
    }

    override fun onCreate() {
        super.onCreate()
        isRun = true
        lifecycleScope.launch {
            while (isActive) {
                delay(1000)
                notificationContent = CacheBook.downloadSummary
                upCacheBookNotification()
                postEvent(EventBus.UP_DOWNLOAD, "")
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        intent?.action?.let { action ->
            when (action) {
                IntentAction.start -> addDownloadData(
                    intent.getStringExtra("bookUrl"),
                    intent.getIntExtra("start", 0),
                    intent.getIntExtra("end", 0)
                )

                IntentAction.remove -> removeDownload(intent.getStringExtra("bookUrl"))
                IntentAction.stop -> stopSelf()
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onDestroy() {
        isRun = false
        downloadJob?.cancel()
        downloadJob = null
        CacheBook.close()
        super.onDestroy()
        postEvent(EventBus.UP_DOWNLOAD, "")
    }

    private fun addDownloadData(bookUrl: String?, start: Int, end: Int) {
        bookUrl ?: return
        pendingAddCount.incrementAndGet()
        execute {
            val cacheBook = CacheBook.getOrCreate(bookUrl) ?: return@execute
            val chapterCount = appDb.bookChapterDao.getChapterCount(bookUrl)
            val book = cacheBook.book
            if (chapterCount == 0) {
                cacheBook.setLoading()
                val tocReady = tocLocks.withLock(bookUrl) {
                    if (appDb.bookChapterDao.getChapterCount(bookUrl) == 0) {
                        val name = book.name
                        if (book.tocUrl.isEmpty()) {
                            kotlin.runCatching {
                                WebBook.getBookInfoAwait(cacheBook.bookSource, book)
                            }.onFailure {
                                if (it is kotlinx.coroutines.CancellationException) throw it
                                lifecycleScope.launch(Main) { removeDownload(bookUrl) }
                                val msg = "《$name》目录为空且加载详情页失败\n${it.localizedMessage}"
                                AppLog.put(msg, it, true)
                                return@withLock false
                            }
                        }
                        WebBook.getChapterListAwait(cacheBook.bookSource, book).onFailure {
                            if (it is kotlinx.coroutines.CancellationException) throw it
                            if (book.totalChapterNum > 0) {
                                book.totalChapterNum = 0
                                appDb.bookDao.updatePreservingReadConfig(book)
                            }
                            lifecycleScope.launch(Main) { removeDownload(bookUrl) }
                            val msg = "《$name》目录为空且加载目录失败\n${it.localizedMessage}"
                            AppLog.put(msg, it, true)
                            return@withLock false
                        }.getOrNull()?.let { toc ->
                            appDb.bookChapterDao.insert(*toc.toTypedArray())
                        }
                        appDb.bookDao.updatePreservingReadConfig(book)
                    }
                    true
                }
                if (!tocReady) return@execute
            }
            val range = resolveCacheChapterRange(start, end, book.lastChapterIndex)
            if (range == null) {
                lifecycleScope.launch(Main) { removeDownload(bookUrl) }
                return@execute
            }
            cacheBook.addDownload(range.first, range.last)
            notificationContent = CacheBook.downloadSummary
            upCacheBookNotification()
        }.onFinally {
            pendingAddCount.decrementAndGet()
            if (downloadJob?.isActive != true && CacheBook.hasManualWork()) {
                download()
            } else if (pendingAddCount.get() == 0 && !CacheBook.hasManualWork()) {
                stopSelfResult(latestStartId)
            }
        }
    }

    private fun removeDownload(bookUrl: String?) {
        CacheBook.cacheBookMap[bookUrl]?.stop()
        postEvent(EventBus.UP_DOWNLOAD, "")
        if (downloadJob?.isActive != true && CacheBook.hasManualWork()) {
            download()
            return
        }
        if (pendingAddCount.get() == 0 && !CacheBook.hasManualWork()) {
            stopSelfResult(latestStartId)
        }
    }

    private fun download() {
        downloadJob?.cancel()
        val job = lifecycleScope.launch(cachePool) {
            CacheBook.startProcessJob(cachePool)
        }
        downloadJob = job
        job.invokeOnCompletion {
            if (downloadJob === job) {
                downloadJob = null
            }
            if (isRun && pendingAddCount.get() == 0 && !CacheBook.hasManualWork()) {
                stopSelfResult(latestStartId)
            }
        }
    }

    private fun upCacheBookNotification() {
        val notification = synchronized(notificationBuilder) {
            notificationBuilder.setContentText(notificationContent)
            notificationBuilder.build()
        }
        notificationManager.notifySafely(this, NotificationId.CacheBookService, notification)
    }

    /**
     * 更新通知
     */
    override fun startForegroundNotification() {
        val notification = synchronized(notificationBuilder) {
            notificationBuilder.setContentText(notificationContent)
            notificationBuilder.build()
        }
        startForeground(NotificationId.CacheBookService, notification)
    }

}
