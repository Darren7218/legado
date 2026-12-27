@file:Suppress("DEPRECATION")

package io.legado.app.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.annotation.CallSuper
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper
import com.bumptech.glide.Glide
import io.legado.app.R
import io.legado.app.base.BaseService
import io.legado.app.constant.AppConst
import io.legado.app.constant.AppLog
import io.legado.app.constant.AppPattern
import io.legado.app.constant.EventBus
import io.legado.app.constant.IntentAction
import io.legado.app.constant.NotificationId
import io.legado.app.constant.PreferKey
import io.legado.app.constant.Status
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.help.AudioFocusHandle
import io.legado.app.help.MediaHelp
import io.legado.app.help.MediaPlaybackState
import io.legado.app.help.RemoteControlPlayer
import io.legado.app.help.book.BookHelp
import io.legado.app.help.config.AppConfig
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.help.glide.ImageLoader
import io.legado.app.lib.permission.Permissions
import io.legado.app.lib.permission.PermissionsCompat
import io.legado.app.model.CacheBook
import io.legado.app.model.ReadAloud
import io.legado.app.model.ReadBook
import io.legado.app.model.isContentLoadFailurePlaceholder
import io.legado.app.model.ParagraphTtsStart
import io.legado.app.model.ParagraphTtsStopped
import io.legado.app.receiver.MediaButtonReceiver
import io.legado.app.ui.book.read.ReadBookActivity
import io.legado.app.ui.book.read.page.entities.TextChapter
import io.legado.app.ui.book.read.page.provider.ChapterProvider
import io.legado.app.ui.book.read.paragraph.ParagraphAloudHighlight
import io.legado.app.ui.book.read.paragraph.ParagraphPosition
import io.legado.app.utils.LogUtils
import io.legado.app.utils.activityPendingIntent
import io.legado.app.utils.notifySafely
import io.legado.app.utils.getPrefBoolean
import io.legado.app.utils.isForegroundServiceStartDenied
import io.legado.app.utils.observeEvent
import io.legado.app.utils.observeSharedPreferences
import io.legado.app.utils.postEvent
import io.legado.app.utils.toastOnUi
import java.text.BreakIterator
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Dispatchers.Main
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import splitties.init.appCtx
import splitties.systemservices.notificationManager
import splitties.systemservices.powerManager
import splitties.systemservices.telephonyManager
import splitties.systemservices.wifiManager

internal fun shouldRewindReadAloudToSentenceStart(
    rewindToSentenceStart: Boolean,
    toLast: Boolean
): Boolean = rewindToSentenceStart && !toLast

internal fun shouldPlayParagraphCommand(
    requestedPlay: Boolean,
    preservePlaybackState: Boolean,
    paused: Boolean,
): Boolean = requestedPlay && (!preservePlaybackState || !paused)

internal fun shouldLoadDetachedParagraphChapter(
    waiting: Boolean,
    following: Boolean,
    alreadyLoading: Boolean,
): Boolean = waiting && !following && !alreadyLoading

internal fun findReadAloudSentenceStart(text: String, visibleOffset: Int): Int {
    if (text.isEmpty()) return 0
    val limit = visibleOffset.coerceIn(0, text.length)
    val sentenceIterator = BreakIterator.getSentenceInstance().apply { setText(text) }
    val searchOffset = if (limit < text.length) limit + 1 else limit
    return sentenceIterator.preceding(searchOffset).coerceAtLeast(0)
}

/**
 * 朗读服务
 */
abstract class BaseReadAloudService : BaseService(),
    AudioManager.OnAudioFocusChangeListener {

    data class ParagraphProgress(
        val bookUrl: String,
        val chapterIndex: Int,
        val chapterPosition: Int,
        val anchor: Book.ParagraphAnchor
    )

    companion object {
        private val mediaSessionIdSeq = java.util.concurrent.atomic.AtomicLong(0)
        @Volatile private var currentService: BaseReadAloudService? = null

        fun currentParagraphProgress(): ParagraphProgress? = currentService?.let { service ->
            if (isRun && service.paragraphMode) service.lastStartedParagraphProgress else null
        }

        /** Resolve visible speech from the active service, never from the browsing position. */
        internal fun currentParagraphHighlight(): ParagraphAloudHighlight? {
            val service = currentService ?: return null
            if (!isPlay() || !service.isParagraphPlaybackCurrent()) return null
            val chapter = service.textChapter?.chapter ?: return null
            val progress = service.lastStartedParagraphProgress ?: return null
            val item = service.paragraphSpeechItems.getOrNull(service.nowSpeak)?.item ?: return null
            if (progress.bookUrl != chapter.bookUrl || progress.chapterIndex != chapter.index ||
                progress.anchor.chapterUrl != chapter.url || progress.anchor.itemId != item.id ||
                readAloudChapterIndex != chapter.index || readAloudChapterStart < 0
            ) return null
            return ParagraphAloudHighlight(chapter.bookUrl, chapter.url, item.id, readAloudChapterStart)
        }

        fun cancelParagraphChapterPlayback() {
            val service = currentService ?: return
            service.lifecycleScope.launch(Main.immediate) {
                if (currentService === service && service.paragraphMode) {
                    service.invalidateParagraphPlayback()
                }
            }
        }

        @JvmStatic
        @Volatile
        var isRun = false
            private set

        @JvmStatic
        @Volatile
        var pause = true
            private set

        @JvmStatic
        @Volatile
        var timeMinute: Int = 0
            private set

        @JvmStatic
        @Volatile
        var chapterToStop: Int = 0
            private set

        fun isPlay(): Boolean {
            return isRun && !pause
        }

        private const val TAG = "BaseReadAloudService"
        private val speechFollowState = SpeechFollowState()

        /** 当前朗读所在章节索引(朗读游标),脱离跟随后与显示章节可能不同; -1 表示无 */
        @JvmStatic
        @Volatile
        var readAloudChapterIndex: Int = -1
            private set

        /** 当前朗读位置在章内的字符偏移(朗读游标); -1 表示无。由 upTtsProgress 持续更新, 进程内存活。 */
        @JvmStatic
        @Volatile
        var readAloudChapterStart: Int = -1
            private set

        @JvmStatic
        val followReadAloudPosition: Boolean
            get() = speechFollowState.followReadAloudPosition

        @JvmStatic
        fun detachReadAloudFollow() {
            speechFollowState.detachForManualNavigation()
            postEvent(EventBus.READ_ALOUD_FOLLOW, speechFollowState.followReadAloudPosition)
        }

        @JvmStatic
        fun restoreReadAloudFollow() {
            speechFollowState.restoreForNewSpeechSession()
            postEvent(EventBus.READ_ALOUD_FOLLOW, speechFollowState.followReadAloudPosition)
        }

        @JvmStatic
        fun shouldSyncSpeechNavigation(): Boolean {
            return speechFollowState.shouldSyncSpeechNavigation()
        }

        @JvmStatic
        internal fun updateReadAloudChapterIndex(index: Int) {
            readAloudChapterIndex = index
        }

        @JvmStatic
        fun shouldApplySpeechProgressToVisibleReader(isSpeechPlaying: Boolean): Boolean {
            return speechFollowState.shouldApplySpeechProgressToVisibleReader(isSpeechPlaying)
        }

        @JvmStatic
        fun nextChapterDecision(
            hasNextSpeechChapter: Boolean,
            visibleSyncMoved: Boolean
        ): SpeechFollowState.NextChapterDecision {
            return speechFollowState.nextChapterDecision(
                hasNextSpeechChapter = hasNextSpeechChapter,
                visibleSyncMoved = visibleSyncMoved
            )
        }
    }

    private val useWakeLock = appCtx.getPrefBoolean(PreferKey.readAloudWakeLock, false)
    private val wakeLockDelegate = lazy {
        powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "legado:ReadAloudService")
            .apply {
                this.setReferenceCounted(false)
            }
    }
    private val wakeLock by wakeLockDelegate
    private val wifiLockDelegate = lazy {
        val lockType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            @Suppress("DEPRECATION")
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        wifiManager?.createWifiLock(lockType, "legado:ReadAloudService")
            ?.apply {
                setReferenceCounted(false)
            }
    }
    private val wifiLock by wifiLockDelegate

    private fun releaseLocksSafely() {
        if (wakeLockDelegate.isInitialized()) {
            kotlin.runCatching {
                if (wakeLock.isHeld) wakeLock.release()
            }
        }
        if (wifiLockDelegate.isInitialized()) {
            kotlin.runCatching {
                wifiLock?.takeIf { it.isHeld }?.release()
            }
        }
    }
    private val mFocusRequestDelegate = lazy {
        MediaHelp.buildAudioFocusRequest(this)
    }
    private val mFocusRequest: AudioFocusHandle by mFocusRequestDelegate
    @OptIn(UnstableApi::class)
    private val remotePlayerDelegate = lazy {
        RemoteControlPlayer(
            mediaId = "readAloud",
            onPlay = ::resumeReadAloud,
            onPause = { pauseReadAloud() },
            onStop = ::stopSelf,
            onSkipToNext = {
                if (getPrefBoolean("mediaButtonPerNext", false)) {
                    nextChapter()
                } else {
                    nextP()
                }
            },
            onSkipToPrevious = {
                if (getPrefBoolean("mediaButtonPerNext", false)) {
                    prevChapter()
                } else {
                    prevP()
                }
            },
        )
    }
    private val remotePlayer by remotePlayerDelegate
    @OptIn(UnstableApi::class)
    private val mediaSessionDelegate = lazy {
        RemoteControlPlayer.buildMediaSession(
            context = this,
            id = "readAloud:${this::class.simpleName}:${mediaSessionIdSeq.incrementAndGet()}",
            player = remotePlayer,
            customActions = mapOf(
                "ACTION_ADD_TIMER" to ::addTimer,
            ),
            onMediaButtonEvent = {
                MediaButtonReceiver.handleIntent(this@BaseReadAloudService, it)
            },
        )
    }
    private val mediaSession: MediaSession by mediaSessionDelegate
    private val phoneStateListener by lazy {
        @Suppress("DEPRECATION")
        ReadAloudPhoneStateListener()
    }
    private val phoneStateCallback: Any? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            createTelephonyCallback()
        } else {
            null
        }
    }
    internal var contentList = emptyList<String>()
    internal var nowSpeak: Int = 0
    internal var readAloudNumber: Int = 0
    internal var textChapter: TextChapter? = null
    internal var pageIndex = 0
    private var needResumeOnAudioFocusGain = false
    private var needResumeOnCallStateIdle = false
    private var registeredPhoneStateListener = false
    private val chapterStopTimer = ChapterStopTimer()
    private var dsJob: Job? = null
    private var readAloudJob: Coroutine<*>? = null
    private val readAloudGeneration = AtomicLong()
    private var upNotificationJob: Coroutine<*>? = null
    @Volatile
    private var isDestroyed = false
    @Volatile
    private var cover: Bitmap =
        BitmapFactory.decodeResource(appCtx.resources, R.drawable.icon_read_book)
    var pageChanged = false
    private var toLast = false
    var paragraphStartPos = 0
    var readAloudByPage = false
        private set

    internal var paragraphMode = false
        private set
    @Volatile internal var paragraphSession = 0L
        private set
    internal var paragraphSpeechItems = emptyList<ParagraphSpeechItem>()
        private set
    internal var paragraphWaitingForChapter = false
        private set
    private var paragraphBookUrl = ""
    private var waitingParagraphChapterIndex: Int? = null
    private var paragraphDetachedLoadStarted = false
    private var announcedParagraphId: String? = null
    @Volatile private var lastStartedParagraphProgress: ParagraphProgress? = null
    protected open val paragraphSpeechLimit: Int get() = Int.MAX_VALUE

    private fun invalidateParagraphPlayback() {
        readAloudGeneration.incrementAndGet()
        readAloudJob?.cancel()
        paragraphSession++
        paragraphWaitingForChapter = true
        playStop()
    }

    internal fun restartParagraphSession() {
        paragraphSession++
        announcedParagraphId = null
    }

    internal fun paragraphUtteranceId(index: Int): String = "paragraph:$paragraphSession:$index"

    internal fun isParagraphPlaybackCurrent(): Boolean = currentService === this && isRun &&
        paragraphMode && !paragraphWaitingForChapter &&
        ReadBook.book?.bookUrl == paragraphBookUrl

    internal fun paragraphIndex(id: String?): Int? {
        val parts = id?.split(':') ?: return null
        if (parts.size != 3 || parts[0] != "paragraph" || !paragraphMode || pause
            || paragraphWaitingForChapter || parts[1].toLongOrNull() != paragraphSession
            || ReadBook.book?.bookUrl != paragraphBookUrl
        ) return null
        return parts[2].toIntOrNull()?.takeIf { it in paragraphSpeechItems.indices }
    }

    internal fun paragraphStarted(index: Int) {
        if (!isParagraphPlaybackCurrent()) return
        val speech = paragraphSpeechItems.getOrNull(index) ?: return
        val chapter = textChapter ?: return
        nowSpeak = index
        readAloudNumber = speech.item.canonicalPositionAt(speech.textStart)
        pageIndex = chapter.getPageIndexByCharIndex(readAloudNumber)
        updateReadAloudChapterIndex(chapter.chapter.index)
        upTtsProgress(readAloudNumber)
        val anchor = Book.ParagraphAnchor(chapter.chapter.url, speech.item.id, speech.item.chapterPosition)
        lastStartedParagraphProgress = ParagraphProgress(
            paragraphBookUrl, chapter.chapter.index, speech.item.chapterPosition, anchor
        )
        if (ReadBook.paragraphReaderVisibleSession == 0L) {
            ReadBook.saveParagraphSpeechProgress(
                paragraphBookUrl, chapter.chapter.index, speech.item.chapterPosition, anchor
            )
        }
        if (announcedParagraphId == speech.item.id) return
        announcedParagraphId = speech.item.id
        if (followReadAloudPosition && ReadBook.durChapterIndex == chapter.chapter.index) {
            ReadBook.durChapterPos = speech.item.chapterPosition
            ReadBook.book?.config?.paragraphAnchor = anchor
            ReadBook.saveRead(true)
        }
        postEvent(EventBus.PARAGRAPH_TTS_START, ParagraphTtsStart(
            paragraphBookUrl, chapter.chapter.index, speech.item.id, speech.item.chapterPosition
        ))
    }

    internal fun paragraphFinished(index: Int) {
        if (index != nowSpeak) return
        paragraphStartPos = 0
        if (index == paragraphSpeechItems.lastIndex) nextChapter(auto = true)
        else {
            nowSpeak = index + 1
            val next = paragraphSpeechItems[nowSpeak]
            readAloudNumber = next.item.canonicalPositionAt(next.textStart)
        }
    }

    private fun prepareParagraphChapter(chapter: TextChapter, position: Int, itemId: String?) {
        waitingParagraphChapterIndex = null
        paragraphDetachedLoadStarted = false
        paragraphMode = true
        paragraphWaitingForChapter = false
        paragraphBookUrl = chapter.chapter.bookUrl
        textChapter = chapter
        readAloudByPage = false
        announcedParagraphId = null
        val items = chapter.paragraphItems
        val startIndex = items.indexOfFirst { it.id == itemId }.takeIf { it >= 0 }
            ?: ParagraphPosition.findItemIndex(items, position).coerceAtLeast(0)
        val displayIndices = items.mapIndexed { index, item -> item.id to index }.toMap()
        paragraphSpeechItems = ParagraphSpeechQueue.build(items, paragraphSpeechLimit)
        contentList = paragraphSpeechItems.map { it.text }
        nowSpeak = paragraphSpeechItems.indexOfFirst { (displayIndices[it.item.id] ?: -1) >= startIndex }
            .takeIf { it >= 0 } ?: paragraphSpeechItems.size
        paragraphStartPos = 0
        readAloudNumber = paragraphSpeechItems.getOrNull(nowSpeak)?.let {
            it.item.canonicalPositionAt(it.textStart)
        } ?: position
        pageIndex = chapter.getPageIndexByCharIndex(readAloudNumber)
        updateReadAloudChapterIndex(chapter.chapter.index)
        readAloudChapterStart = readAloudNumber
    }

    private fun newParagraphReadAloud(play: Boolean, position: Int, itemId: String?) {
        val chapter = ReadBook.curTextChapter?.takeIf { it.isCompleted } ?: return
        invalidateParagraphPlayback()
        lastStartedParagraphProgress = null
        restoreReadAloudFollow()
        prepareParagraphChapter(chapter, position, itemId)
        if (play) {
            resumeReadAloudInternal()
            if (nowSpeak >= contentList.size) nextChapter(auto = true) else play()
        } else {
            pageChanged = true
            pauseReadAloud()
        }
    }

    private fun seekParagraphItem(next: Boolean) {
        val index = ParagraphSpeechQueue.adjacentItemStart(paragraphSpeechItems, nowSpeak, next)
        if (index == null) {
            changeParagraphChapter(next)
            return
        }
        restartParagraphSession()
        playStop()
        nowSpeak = index
        paragraphStartPos = 0
        play()
    }

    private data class PreparedReadAloud(
        val textChapter: TextChapter,
        val pageIndex: Int,
        val readAloudNumber: Int,
        val readAloudByPage: Boolean,
        val contentList: List<String>,
        val nowSpeak: Int,
        val readAloudChapterStart: Int,
        val paragraphStartPos: Int,
        val consumedToLast: Boolean
    )

    private val broadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY == intent.action) {
                pauseReadAloud()
            }
        }
    }

    @SuppressLint("WakelockTimeout")
    override fun onCreate() {
        super.onCreate()
        currentService = this
        isRun = true
        pause = false
        chapterStopTimer.clear()
        chapterToStop = 0
        restoreReadAloudFollow()
        observeLiveBus()
        initMediaSession()
        initBroadcastReceiver()
        initPhoneStateListener()
        upMediaSessionPlaybackState(MediaPlaybackState.PLAYING)
        setTimer(AppConfig.ttsTimer)
        if (AppConfig.ttsTimer > 0) {
            toastOnUi("朗读定时 ${AppConfig.ttsTimer} 分钟")
        }
        execute {
            val book = ReadBook.book
            val target = ImageLoader
                .loadBitmap(
                    this@BaseReadAloudService,
                    book?.getDisplayCover(),
                    book?.getCoverSourceOrigin(),
                )
                .override(512, 512)
                .submit()
            try {
                val loaded = target.get()
                val copyConfig = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                    loaded.config == Bitmap.Config.HARDWARE
                ) {
                    Bitmap.Config.ARGB_8888
                } else {
                    loaded.config ?: Bitmap.Config.ARGB_8888
                }
                loaded.copy(copyConfig, false)
            } finally {
                Glide.with(this@BaseReadAloudService).clear(target)
            }
        }.onSuccess {
            if (isDestroyed || it == null) return@onSuccess
            if (it.width > 16 && it.height > 16) {
                cover = it
                upReadAloudNotification()
            }
        }
    }

    fun observeLiveBus() {
        observeEvent<Boolean>(EventBus.READ_ALOUD_FOLLOW) { following ->
            val target = waitingParagraphChapterIndex
            if (paragraphMode && ReadBook.book?.bookUrl == paragraphBookUrl &&
                target != null && shouldLoadDetachedParagraphChapter(
                    paragraphWaitingForChapter, following, paragraphDetachedLoadStarted
                )
            ) {
                paragraphDetachedLoadStarted = true
                loadSpeechChapterOnly(target)
            }
        }
        observeEvent<Bundle>(EventBus.READ_ALOUD_PLAY) {
            val play = it.getBoolean("play")
            val pageIndex = it.getInt("pageIndex")
            val startPos = it.getInt("startPos")
            val rewindToSentenceStart = it.getBoolean("rewindToSentenceStart")
            newReadAloud(play, pageIndex, startPos, rewindToSentenceStart)
        }
        observeSharedPreferences { _, key ->
            when (key) {
                PreferKey.ignoreAudioFocus,
                PreferKey.pauseReadAloudWhilePhoneCalls -> {
                    initPhoneStateListener()
                }
            }
        }
    }

    override fun onDestroy() {
        isDestroyed = true
        readAloudGeneration.incrementAndGet()
        readAloudJob?.cancel()
        upNotificationJob?.cancel()
        paragraphSession++
        val wasCurrentService = currentService === this
        if (wasCurrentService) currentService = null
        if (paragraphMode && wasCurrentService) {
            lastStartedParagraphProgress?.let { progress ->
                ReadBook.saveParagraphSpeechProgress(
                    progress.bookUrl, progress.chapterIndex, progress.chapterPosition, progress.anchor
                )
            }
        }
        super.onDestroy()
        if (useWakeLock) {
            releaseLocksSafely()
        }
        if (mFocusRequestDelegate.isInitialized()) {
            abandonFocus()
        }
        kotlin.runCatching {
            unregisterReceiver(broadcastReceiver)
        }
        if (mediaSessionDelegate.isInitialized()) {
            upMediaSessionPlaybackState(MediaPlaybackState.STOPPED)
            mediaSession.release()
        }
        if (remotePlayerDelegate.isInitialized()) {
            remotePlayer.release()
        }
        unregisterPhoneStateListener(phoneStateListener)
        // Switching engines can create the replacement before the old service is destroyed.
        if (!wasCurrentService) return
        restoreReadAloudFollow()
        updateReadAloudChapterIndex(-1)
        readAloudChapterStart = -1
        isRun = false
        pause = true
        timeMinute = 0
        chapterStopTimer.clear()
        chapterToStop = 0
        postEvent(EventBus.READ_ALOUD_DS, 0)
        postEvent(EventBus.READ_ALOUD_CHAPTER_STOP, 0)
        postEvent(EventBus.ALOUD_STATE, Status.STOP)
        if (paragraphMode) postEvent(EventBus.PARAGRAPH_TTS_STOP, ParagraphTtsStopped(
            paragraphBookUrl, textChapter?.chapter?.index ?: -1, ReadBook.paragraphReaderVisibleSession
        ))
        notificationManager.cancel(NotificationId.ReadAloudService)
        ReadBook.uploadProgress()
        upNotificationJob?.invokeOnCompletion {
            if (currentService == null) notificationManager.cancel(NotificationId.ReadAloudService)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val startResult = super.onStartCommand(intent, flags, startId)
        if (startResult == START_NOT_STICKY) return startResult
        if (intent == null) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        when (intent.action) {
            ReadAloud.ACTION_PARAGRAPH_PLAY -> {
                if (intent.getStringExtra("paragraphBookUrl") == ReadBook.book?.bookUrl &&
                    intent.getStringExtra("paragraphChapterUrl") == ReadBook.curTextChapter?.chapter?.url
                ) {
                    val requestedPlay = intent.getBooleanExtra("play", true)
                    val keepState = intent.getBooleanExtra("preservePlaybackState", false) && paragraphMode
                    if (!keepState || followReadAloudPosition) {
                        newParagraphReadAloud(
                            shouldPlayParagraphCommand(requestedPlay, keepState, pause),
                            intent.getIntExtra("position", ReadBook.durChapterPos),
                            intent.getStringExtra("itemId")
                        )
                    }
                }
            }
            ReadAloud.ACTION_PARAGRAPH_CHAPTER -> changeParagraphChapter(
                intent.getBooleanExtra("next", true)
            )
            IntentAction.play -> newReadAloud(
                intent.getBooleanExtra("play", true),
                intent.getIntExtra("pageIndex", ReadBook.durPageIndex),
                intent.getIntExtra("startPos", 0),
                intent.getBooleanExtra("rewindToSentenceStart", false)
            )

            IntentAction.pause -> pauseReadAloud()
            IntentAction.resume -> resumeReadAloud()
            IntentAction.upTtsSpeechRate -> upSpeechRate(true)
            IntentAction.prevParagraph -> prevP()
            IntentAction.nextParagraph -> nextP()
            IntentAction.prev -> prevChapter()
            IntentAction.next -> nextChapter()
            IntentAction.addTimer -> addTimer()
            IntentAction.setTimer -> setTimer(intent.getIntExtra("minute", 0))
            IntentAction.setChapterStop -> setChapterStop(intent.getIntExtra("count", 0))
            IntentAction.stop -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun newReadAloud(
        play: Boolean,
        pageIndex: Int,
        startPos: Int,
        rewindToSentenceStart: Boolean
    ) {
        if (AppConfig.paragraphReadMode) {
            newParagraphReadAloud(play, ReadBook.durChapterPos, null)
            return
        }
        paragraphSession++
        paragraphMode = false
        waitingParagraphChapterIndex = null
        paragraphDetachedLoadStarted = false
        paragraphWaitingForChapter = false
        lastStartedParagraphProgress = null
        val generation = readAloudGeneration.incrementAndGet()
        val toLast = this@BaseReadAloudService.toLast
        readAloudJob?.cancel()
        playStop()
        restoreReadAloudFollow()
        readAloudJob = execute(executeContext = IO) {
            val textChapter = ReadBook.curTextChapter ?: return@execute
            if (!textChapter.isCompleted) return@execute
            val readAloudByPage = getPrefBoolean(PreferKey.readAloudByPage)
            val contentList = textChapter.getNeedReadAloud(0, readAloudByPage, 0)
                .split("\n")
                .filter { it.isNotEmpty() }
            var readAloudNumber = textChapter.getReadLength(pageIndex) + startPos
            if (shouldRewindReadAloudToSentenceStart(rewindToSentenceStart, toLast)) {
                val paragraphIndex = textChapter.getParagraphNum(readAloudNumber + 1, false) - 1
                val paragraph = textChapter.paragraphs.getOrNull(paragraphIndex)
                if (paragraph != null) {
                    val sentenceStart = findReadAloudSentenceStart(
                        paragraph.text, readAloudNumber - paragraph.chapterPosition
                    )
                    readAloudNumber = paragraph.chapterPosition + sentenceStart
                }
            }
            if (toLast) readAloudNumber = textChapter.getLastParagraphPosition()
            val targetParagraphs = textChapter.getParagraphs(readAloudByPage)
            if (targetParagraphs.isEmpty() || contentList.isEmpty()) return@execute
            val nowSpeak = (textChapter.getParagraphNum(readAloudNumber + 1, readAloudByPage) - 1)
                .coerceIn(0, minOf(targetParagraphs.lastIndex, contentList.lastIndex))
            val pos = (readAloudNumber - textChapter.getParagraphs(readAloudByPage)[nowSpeak].chapterPosition)
                .coerceAtLeast(0)
            val prepared = PreparedReadAloud(
                textChapter = textChapter,
                pageIndex = textChapter.getPageIndexByCharIndex(readAloudNumber),
                readAloudNumber = readAloudNumber,
                readAloudByPage = readAloudByPage,
                contentList = contentList,
                nowSpeak = nowSpeak,
                readAloudChapterStart = readAloudNumber,
                paragraphStartPos = pos,
                consumedToLast = toLast
            )
            ensureActive()
            withContext(Main.immediate) {
                if (generation != readAloudGeneration.get()) return@withContext
                this@BaseReadAloudService.pageIndex = prepared.pageIndex
                this@BaseReadAloudService.textChapter = prepared.textChapter
                this@BaseReadAloudService.readAloudNumber = prepared.readAloudNumber
                this@BaseReadAloudService.readAloudByPage = prepared.readAloudByPage
                this@BaseReadAloudService.contentList = prepared.contentList
                this@BaseReadAloudService.nowSpeak = prepared.nowSpeak
                updateReadAloudChapterIndex(prepared.textChapter.chapter.index)
                BaseReadAloudService.readAloudChapterStart = prepared.readAloudChapterStart
                this@BaseReadAloudService.paragraphStartPos = prepared.paragraphStartPos
                if (prepared.consumedToLast) this@BaseReadAloudService.toLast = false
                if (play) play() else pageChanged = true
            }
        }.onError(Main) {
            if (it !is CancellationException && generation == readAloudGeneration.get()) {
                AppLog.put("启动朗读出错\n${it.localizedMessage}", it, true)
            }
        }
    }

    @SuppressLint("WakelockTimeout")
    open fun play() {
        if (useWakeLock) {
            wakeLock.acquire()
            wifiLock?.acquire()
        }
        isRun = true
        pause = false
        needResumeOnAudioFocusGain = false
        needResumeOnCallStateIdle = false
        upReadAloudNotification()
        upMediaSessionPlaybackState(MediaPlaybackState.PLAYING)
        postEvent(EventBus.ALOUD_STATE, Status.PLAY)
    }

    abstract fun playStop()

    @CallSuper
    open fun pauseReadAloud(abandonFocus: Boolean = true) {
        if (useWakeLock) {
            releaseLocksSafely()
        }
        pause = true
        if (abandonFocus) {
            abandonFocus()
        }
        upReadAloudNotification()
        upMediaSessionPlaybackState(MediaPlaybackState.PAUSED)
        postEvent(EventBus.ALOUD_STATE, Status.PAUSE)
        ReadBook.uploadProgress()
        doDs()
    }

    @SuppressLint("WakelockTimeout")
    @CallSuper
    open fun resumeReadAloud() {
        if (!requestFocus()) return
        resumeReadAloudInternal()
    }

    @SuppressLint("WakelockTimeout")
    private fun resumeReadAloudInternal() {
        if (useWakeLock) {
            wakeLock.acquire()
            wifiLock?.acquire()
        }
        pause = false
        needResumeOnAudioFocusGain = false
        needResumeOnCallStateIdle = false
        upReadAloudNotification()
        upMediaSessionPlaybackState(MediaPlaybackState.PLAYING)
        postEvent(EventBus.ALOUD_STATE, Status.PLAY)
    }

    abstract fun upSpeechRate(reset: Boolean = false)

    fun upTtsProgress(progress: Int) {
        readAloudChapterStart = progress
        postEvent(EventBus.TTS_PROGRESS, progress)
    }

    private fun prevP() {
        if (paragraphMode) {
            seekParagraphItem(false)
            return
        }
        if (nowSpeak > 0 && contentList.isNotEmpty()) {
            playStop()
            nowSpeak = nowSpeak.coerceAtMost(contentList.size)
            while (nowSpeak > 0) {
                nowSpeak--
                readAloudNumber -= contentList[nowSpeak].length + 1 + paragraphStartPos
                paragraphStartPos = 0
                if (!contentList[nowSpeak].matches(AppPattern.notReadAloudRegex)) {
                    break
                }
            }
            if (contentList[nowSpeak].matches(AppPattern.notReadAloudRegex)) {
                toLast = true
                if (shouldSyncSpeechNavigation()) {
                    ReadBook.moveToPrevChapter(true, syncReadAloudFollow = true)
                } else {
                    loadSpeechChapterOnly(speechChapterIndex() - 1)
                }
                return
            }
            textChapter?.let {
                if (readAloudByPage) {
                    val paragraphs = it.getParagraphs(true)
                    if (paragraphs.getOrNull(nowSpeak)?.isParagraphEnd == false) readAloudNumber++
                }
                if (pageIndex > 0 && readAloudNumber < it.getReadLength(pageIndex)) {
                    pageIndex--
                    ReadBook.moveToPrevPage(syncReadAloudFollow = true)
                }
            }
            upTtsProgress(readAloudNumber)
            play()
        } else {
            toLast = true
            if (shouldSyncSpeechNavigation()) {
                ReadBook.moveToPrevChapter(true, syncReadAloudFollow = true)
            } else {
                loadSpeechChapterOnly(speechChapterIndex() - 1)
            }
        }
    }

    private fun nextP() {
        if (paragraphMode) {
            seekParagraphItem(true)
            return
        }
        if (nowSpeak in 0 until contentList.size - 1) {
            playStop()
            readAloudNumber += contentList[nowSpeak].length.plus(1) - paragraphStartPos
            paragraphStartPos = 0
            nowSpeak++
            while (nowSpeak < contentList.size - 1 && contentList[nowSpeak].matches(AppPattern.notReadAloudRegex)) {
                readAloudNumber += contentList[nowSpeak].length.plus(1)
                nowSpeak++
            }
            if (contentList[nowSpeak].matches(AppPattern.notReadAloudRegex)) {
                nextChapter()
                return
            }
            textChapter?.let {
                if (readAloudByPage) {
                    val paragraphs = it.getParagraphs(true)
                    if (paragraphs.getOrNull(nowSpeak)?.isParagraphEnd == false) readAloudNumber--
                }
                while (pageIndex + 1 < it.pageSize
                    && readAloudNumber >= it.getReadLength(pageIndex + 1)
                ) {
                    pageIndex++
                    ReadBook.moveToNextPage(syncReadAloudFollow = true)
                }
            }
            upTtsProgress(readAloudNumber)
            play()
        } else {
            nextChapter()
        }
    }

    private fun setTimer(minute: Int) {
        timeMinute = minute.coerceIn(0, 180)
        chapterStopTimer.clear()
        chapterToStop = 0
        postEvent(EventBus.READ_ALOUD_CHAPTER_STOP, 0)
        doDs()
    }

    private fun addTimer() {
        val next = nextSleepTimerIncrement(
            timeMinute, chapterToStop, AppConfig.sleepTimerPreferChapter
        )
        if (next.chapter > 0) setChapterStop(next.chapter) else setTimer(next.minute)
    }

    private fun setChapterStop(count: Int) {
        chapterToStop = chapterStopTimer.set(count)
        timeMinute = 0
        dsJob?.cancel()
        postEvent(EventBus.READ_ALOUD_DS, 0)
        postEvent(EventBus.READ_ALOUD_CHAPTER_STOP, chapterToStop)
        upReadAloudNotification()
    }

    /**
     * 定时
     */
    @Synchronized
    private fun doDs() {
        postEvent(EventBus.READ_ALOUD_DS, timeMinute)
        upReadAloudNotification()
        dsJob?.cancel()
        if (timeMinute <= 0) return
        dsJob = lifecycleScope.launch {
            while (isActive) {
                delay(60000)
                if (!pause) {
                    if (timeMinute >= 0) {
                        timeMinute--
                    }
                    if (timeMinute == 0) {
                        ReadAloud.stop(this@BaseReadAloudService)
                        postEvent(EventBus.READ_ALOUD_DS, timeMinute)
                        break
                    }
                }
                postEvent(EventBus.READ_ALOUD_DS, timeMinute)
                upReadAloudNotification()
            }
        }
    }

    /**
     * 请求音频焦点
     * @return 音频焦点
     */
    fun requestFocus(): Boolean {
        if (AppConfig.ignoreAudioFocus) {
            return true
        }
        val requestFocus = MediaHelp.requestFocus(mFocusRequest)
        if (!requestFocus) {
            pauseReadAloud(false)
            toastOnUi("未获取到音频焦点")
        }
        return requestFocus
    }

    /**
     * 放弃音频焦点
     */
    private fun abandonFocus() {
        MediaHelp.abandonFocus(mFocusRequest)
    }

    /**
     * 更新媒体状态
     */
    @OptIn(UnstableApi::class)
    private fun upMediaSessionPlaybackState(state: MediaPlaybackState) {
        remotePlayer.updatePlaybackState(
            state = state,
            positionMs = nowSpeak.toLong(),
        )
    }

    /**
     * 初始化MediaSession, 注册多媒体按钮
     */
    private fun initMediaSession() {
        mediaSession
    }

    @OptIn(UnstableApi::class)
    private fun upMediaMetadata() {
        var nTitle: String = when {
            pause -> getString(R.string.read_aloud_pause)
            chapterToStop > 0 -> getString(R.string.read_aloud_timer_chapter, chapterToStop)
            timeMinute > 0 -> getString(
                R.string.read_aloud_timer,
                timeMinute
            )

            else -> getString(R.string.read_aloud_t)
        }
        nTitle += ": ${ReadBook.book?.name}"
        remotePlayer.updateMetadata(
            title = ReadBook.curTextChapter?.title ?: "null",
            artist = nTitle,
            album = ReadBook.book?.author ?: "null",
            artwork = cover,
        )
    }

    /**
     * 注册多媒体按钮监听
     */
    private fun initBroadcastReceiver() {
        val intentFilter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        ContextCompat.registerReceiver(
            this,
            broadcastReceiver,
            intentFilter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    /**
     * 音频焦点变化
     */
    override fun onAudioFocusChange(focusChange: Int) {
        if (AppConfig.ignoreAudioFocus) {
            AppLog.put("忽略音频焦点处理(TTS)")
            return
        }
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (needResumeOnAudioFocusGain) {
                    AppLog.put("音频焦点获得,继续朗读")
                    resumeReadAloud()
                } else {
                    AppLog.put("音频焦点获得")
                }
            }

            AudioManager.AUDIOFOCUS_LOSS -> {
                AppLog.put("音频焦点丢失,暂停朗读")
                needResumeOnAudioFocusGain = false
                pauseReadAloud()
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                AppLog.put("音频焦点暂时丢失并会很快再次获得,暂停朗读")
                if (!pause) {
                    needResumeOnAudioFocusGain = true
                    pauseReadAloud(false)
                }
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                // 短暂丢失焦点，这种情况是被其他应用申请了短暂的焦点希望其他声音能压低音量（或者关闭声音）凸显这个声音（比如短信提示音），
                AppLog.put("音频焦点短暂丢失,不做处理")
            }
        }
    }

    private fun upReadAloudNotification() {
        if (isDestroyed) return
        upNotificationJob?.cancel()
        upNotificationJob = execute {
            try {
                if (isDestroyed) return@execute
                upMediaMetadata()
                val notification = createNotification()
                if (!isDestroyed) {
                    notificationManager.notifySafely(
                        this@BaseReadAloudService,
                        NotificationId.ReadAloudService,
                        notification.build(),
                    )
                }
            } catch (e: Exception) {
                AppLog.put("创建朗读通知出错,${e.localizedMessage}", e, true)
            }
        }
    }

    private fun createNotification(): NotificationCompat.Builder {
        var nTitle: String = when {
            pause -> getString(R.string.read_aloud_pause)
            chapterToStop > 0 -> getString(R.string.read_aloud_timer_chapter, chapterToStop)
            timeMinute > 0 -> getString(
                R.string.read_aloud_timer,
                timeMinute
            )

            else -> getString(R.string.read_aloud_t)
        }
        nTitle += ": ${ReadBook.book?.name}"
        var nSubtitle = ReadBook.curTextChapter?.title
        if (nSubtitle.isNullOrBlank())
            nSubtitle = getString(R.string.read_aloud_s)
        val builder = NotificationCompat
            .Builder(this, AppConst.channelIdReadAloud)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setSmallIcon(R.drawable.ic_volume_up)
            .setSubText(getString(R.string.read_aloud))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentTitle(nTitle)
            .setContentText(nSubtitle)
            .setContentIntent(
                activityPendingIntent<ReadBookActivity>("activity")
            )
            .setVibrate(null)
            .setSound(null)
            .setLights(0, 0, 0)
        builder.setLargeIcon(cover)
        // 按钮定义：上一章、播放、停止、下一章、定时
        builder.addAction(
            R.drawable.ic_skip_previous,
            getString(R.string.previous_chapter),
            aloudServicePendingIntent(IntentAction.prev)
        )
        if (pause) {
            builder.addAction(
                R.drawable.ic_play_24dp,
                getString(R.string.resume),
                aloudServicePendingIntent(IntentAction.resume)
            )
        } else {
            builder.addAction(
                R.drawable.ic_pause_24dp,
                getString(R.string.pause),
                aloudServicePendingIntent(IntentAction.pause)
            )
        }
        builder.addAction(
            R.drawable.ic_skip_next,
            getString(R.string.next_chapter),
            aloudServicePendingIntent(IntentAction.next)
        )
        builder.addAction(
            R.drawable.ic_stop_black_24dp,
            getString(R.string.stop),
            aloudServicePendingIntent(IntentAction.stop)
        )
        builder.addAction(
            R.drawable.ic_time_add_24dp,
            getString(R.string.set_timer),
            aloudServicePendingIntent(IntentAction.addTimer)
        )
        applyMediaStyle(builder)
        return builder
    }

    @OptIn(UnstableApi::class)
    private fun applyMediaStyle(builder: NotificationCompat.Builder) {
        builder.setStyle(
            MediaStyleNotificationHelper.MediaStyle(mediaSession)
                .setShowActionsInCompactView(0, 1, 2)
        )
    }

    /**
     * 更新通知
     */
    override fun startForegroundNotification() {
        try {
            if (!isDestroyed) {
                upMediaMetadata()
            }
            val notification = createNotification()
            startForeground(NotificationId.ReadAloudService, notification.build())
        } catch (e: Exception) {
            if (e.isForegroundServiceStartDenied()) {
                throw e
            }
            AppLog.put("创建朗读通知出错,${e.localizedMessage}", e, true)
            //创建通知出错不结束服务就会崩溃,服务必须绑定通知
            stopSelf()
        }
    }

    abstract fun aloudServicePendingIntent(actionStr: String): PendingIntent?

    open fun prevChapter() {
        if (paragraphMode) {
            changeParagraphChapter(false)
            return
        }
        toLast = false
        resumeReadAloudInternal()
        if (shouldSyncSpeechNavigation()) {
            ReadBook.moveToPrevChapter(true, toLast = false, syncReadAloudFollow = true)
        } else {
            loadSpeechChapterOnly(speechChapterIndex() - 1)
        }
    }

    open fun nextChapter(auto: Boolean = false) {
        ReadBook.upReadTime()
        if (auto) {
            chapterStopTimer.onChapterCompleted()?.let { stopResult ->
                chapterToStop = stopResult.remaining
                postEvent(EventBus.READ_ALOUD_CHAPTER_STOP, chapterToStop)
                if (stopResult.shouldStop) {
                    stopSelf()
                    return
                }
                upReadAloudNotification()
            }
        }
        if (paragraphMode) {
            changeParagraphChapter(true)
            return
        }
        AppLog.putDebug("${ReadBook.curTextChapter?.chapter?.title} 朗读结束跳转下一章并朗读")
        resumeReadAloudInternal()
        val hasNextChapter = speechChapterIndex() < ReadBook.simulatedChapterSize - 1
        val visibleSyncMoved = ReadBook.moveToNextChapter(true, syncReadAloudFollow = true)
        when (nextChapterDecision(
            hasNextSpeechChapter = hasNextChapter,
            visibleSyncMoved = visibleSyncMoved
        )) {
            SpeechFollowState.NextChapterDecision.ContinueWithVisibleSync -> Unit
            SpeechFollowState.NextChapterDecision.ContinueSpeechOnly -> {
                loadSpeechChapterOnly(speechChapterIndex() + 1)
            }
            SpeechFollowState.NextChapterDecision.Stop -> stopSelf()
        }
    }

    private fun speechChapterIndex(): Int {
        return textChapter?.chapter?.index ?: ReadBook.durChapterIndex
    }

    private fun changeParagraphChapter(next: Boolean) {
        val chapterIndex = speechChapterIndex() + if (next) 1 else -1
        if (chapterIndex !in 0 until minOf(ReadBook.chapterSize, ReadBook.simulatedChapterSize)) {
            if (next) stopSelf()
            return
        }
        val visibleCanFollow = followReadAloudPosition && ReadBook.durChapterIndex == speechChapterIndex()
        invalidateParagraphPlayback()
        waitingParagraphChapterIndex = chapterIndex
        paragraphDetachedLoadStarted = false
        lastStartedParagraphProgress = null
        // PLAY observers must see that the previous chapter's speech has already ended.
        resumeReadAloudInternal()
        if (visibleCanFollow) {
            val moved = if (next) ReadBook.moveToNextChapter(true, syncReadAloudFollow = true)
                else ReadBook.moveToPrevChapter(true, toLast = false, syncReadAloudFollow = true)
            if (moved) return
        }
        paragraphDetachedLoadStarted = true
        loadSpeechChapterOnly(chapterIndex)
    }

    /** Load a speech chapter without moving the independently browsed reading viewport. */
    internal suspend fun loadParagraphSpeechChapter(book: Book, chapterIndex: Int): TextChapter? =
        withContext(IO) {
            if (ReadBook.book?.bookUrl != book.bookUrl) return@withContext null
            val cached = withContext(Main.immediate) {
                listOfNotNull(ReadBook.prevTextChapter, ReadBook.curTextChapter, ReadBook.nextTextChapter)
                    .firstOrNull { it.isCompleted && it.chapter.bookUrl == book.bookUrl
                        && it.chapter.index == chapterIndex }
            }
            if (cached != null) return@withContext cached
            val chapter = appDb.bookChapterDao.getChapter(book.bookUrl, chapterIndex)
                ?: return@withContext null
            val contentToken = BookHelp.contentSaveToken(book, chapter)
            val source = ReadBook.bookSource?.takeIf { ReadBook.book?.bookUrl == book.bookUrl }
            val content = BookHelp.getContent(book, chapter)
                ?: source?.let { CacheBook.getOrCreate(it, book).downloadAwait(chapter) }
                ?: return@withContext null
            currentCoroutineContext().ensureActive()
            if (ReadBook.book?.bookUrl != book.bookUrl) return@withContext null
            val (title, contents) = ReadBook.processChapterContent(book, chapter, content)
            coroutineScope {
                val loaded = ChapterProvider.getTextChapterAsync(
                    this, book, chapter, title, contents, ReadBook.simulatedChapterSize,
                    saveChapterData = false, hasBodyContent = contents.textList.isNotEmpty() &&
                        !content.isContentLoadFailurePlaceholder()
                )
                try {
                    for (page in loaded.layoutChannel) currentCoroutineContext().ensureActive()
                    loaded
                } catch (error: Throwable) {
                    loaded.cancelLayout()
                    throw error
                }
            }.takeIf { ReadBook.book?.bookUrl == book.bookUrl && it.isCompleted &&
                BookHelp.isContentSaveCurrent(contentToken) }
        }

    private fun loadSpeechChapterOnly(chapterIndex: Int) {
        if (chapterIndex !in 0..<ReadBook.simulatedChapterSize) return
        val generation = readAloudGeneration.incrementAndGet()
        readAloudJob?.cancel()
        if (paragraphMode) {
            paragraphSession++
            paragraphWaitingForChapter = true
        }
        playStop()
        val paragraphPlayback = paragraphMode
        val book = ReadBook.book ?: return
        readAloudJob = execute(executeContext = IO) {
            val nextTextChapter = loadParagraphSpeechChapter(book, chapterIndex) ?: return@execute null
            ensureActive()
            nextTextChapter
        }.onSuccess(Main) { nextTextChapter ->
            if (generation != readAloudGeneration.get() || ReadBook.book?.bookUrl != book.bookUrl) return@onSuccess
            if (nextTextChapter == null) {
                stopSelf()
                return@onSuccess
            }
            if (paragraphPlayback) {
                prepareParagraphChapter(nextTextChapter, 0, null)
                if (pause) pageChanged = true
                else if (contentList.isEmpty()) nextChapter(auto = true) else play()
                return@onSuccess
            }
            textChapter = nextTextChapter
            updateReadAloudChapterIndex(chapterIndex)
            readAloudChapterStart = 0
            pageIndex = 0
            readAloudNumber = 0
            nowSpeak = 0
            paragraphStartPos = 0
            contentList = nextTextChapter.getNeedReadAloud(0, readAloudByPage, 0)
                .split("\n")
                .filter { it.isNotEmpty() }
            if (contentList.isNotEmpty()) {
                if (toLast) {
                    toLast = false
                    nowSpeak = contentList.lastIndex
                    val totalLen = contentList.sumOf { it.length + 1 }
                    readAloudNumber = (totalLen - contentList.last().length - 1).coerceAtLeast(0)
                    upTtsProgress(readAloudNumber)
                } else {
                    upTtsProgress(0)
                }
                if (pause) pageChanged = true else play()
            } else {
                toLast = false
                stopSelf()
            }
        }.onError(Main) {
            if (generation != readAloudGeneration.get() || it is CancellationException) return@onError
            AppLog.put("加载朗读下一章出错\n${it.localizedMessage}", it, true)
            stopSelf()
        }
    }

    private fun initPhoneStateListener() {
        val needRegister = AppConfig.ignoreAudioFocus && AppConfig.pauseReadAloudWhilePhoneCalls
        if (needRegister && registeredPhoneStateListener) {
            return
        }
        if (needRegister) {
            registerPhoneStateListener(phoneStateListener)
        } else {
            unregisterPhoneStateListener(phoneStateListener)
        }
    }

    private fun unregisterPhoneStateListener(@Suppress("UNUSED_PARAMETER") l: PhoneStateListener) {
        if (registeredPhoneStateListener) {
            try {
                kotlin.runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        (phoneStateCallback as? TelephonyCallback)?.let {
                            telephonyManager.unregisterTelephonyCallback(it)
                        }
                    } else {
                        @Suppress("DEPRECATION")
                        telephonyManager.listen(phoneStateListener, PhoneStateListener.LISTEN_NONE)
                    }
                }
            } finally {
                registeredPhoneStateListener = false
            }
        }
    }

    private fun registerPhoneStateListener(@Suppress("UNUSED_PARAMETER") l: PhoneStateListener) {
        withReadPhoneStatePermission {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (phoneStateCallback as? TelephonyCallback)?.let {
                    telephonyManager.registerTelephonyCallback(mainExecutor, it)
                }
            } else {
                @Suppress("DEPRECATION")
                telephonyManager.listen(phoneStateListener, PhoneStateListener.LISTEN_CALL_STATE)
            }
            registeredPhoneStateListener = true
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun createTelephonyCallback(): TelephonyCallback {
        return object : TelephonyCallback(), TelephonyCallback.CallStateListener {
            override fun onCallStateChanged(state: Int) {
                handleCallStateChanged(state)
            }
        }
    }

    private fun handleCallStateChanged(state: Int) {
        when (state) {
            TelephonyManager.CALL_STATE_IDLE -> {
                if (needResumeOnCallStateIdle) {
                    AppLog.put("来电结束,继续朗读")
                    resumeReadAloud()
                } else {
                    AppLog.put("来电结束")
                }
            }

            TelephonyManager.CALL_STATE_RINGING -> {
                if (!pause) {
                    AppLog.put("来电响铃,暂停朗读")
                    needResumeOnCallStateIdle = true
                    pauseReadAloud()
                } else {
                    AppLog.put("来电响铃")
                }
            }

            TelephonyManager.CALL_STATE_OFFHOOK -> {
                AppLog.put("来电接听,不做处理")
            }
        }
    }

    private fun withReadPhoneStatePermission(block: () -> Unit) {
        try {
            block.invoke()
        } catch (_: SecurityException) {
            // Never launch PermissionActivity from a Service (blocked by Android 10+ BAL rules).
            LogUtils.d(TAG, "READ_PHONE_STATE permission unavailable; skipping call-state listener.")
        }
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    inner class ReadAloudPhoneStateListener : PhoneStateListener() {
        override fun onCallStateChanged(state: Int, phoneNumber: String?) {
            super.onCallStateChanged(state, phoneNumber)
            handleCallStateChanged(state)
        }
    }

}
