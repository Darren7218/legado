package io.legado.app.service

import android.app.PendingIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import io.legado.app.R
import io.legado.app.constant.AppConst
import io.legado.app.constant.AppLog
import io.legado.app.constant.AppPattern
import io.legado.app.exception.NoStackTraceException
import io.legado.app.help.MediaHelp
import io.legado.app.help.config.AppConfig
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.lib.dialogs.SelectItem
import io.legado.app.model.ReadAloud
import io.legado.app.model.ReadBook
import io.legado.app.utils.GSON
import io.legado.app.utils.LogUtils
import io.legado.app.utils.buildMainHandler
import io.legado.app.utils.fromJsonObject
import io.legado.app.utils.servicePendingIntent
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.util.concurrent.atomic.AtomicLong

internal fun pendingSpeechPageMoves(currentPageIndex: Int, targetPageIndex: Int): Int =
    (targetPageIndex - currentPageIndex).coerceAtLeast(0)

/** Keep a paragraph intact unless the engine's UTF-16 input limit requires a split. */
internal fun speechChunkEnd(text: String, start: Int, limit: Int): Int {
    var end = minOf(text.length, start + limit)
    if (end == text.length) return end
    val boundary = text.lastIndexOfAny(charArrayOf('。', '！', '？', '.', '!', '?', '；', ';', ' '), end - 1)
    if (boundary >= start) return boundary + 1
    if (Character.isHighSurrogate(text[end - 1]) && Character.isLowSurrogate(text[end])) end--
    return end
}

internal const val MAX_TTS_AUTO_REINIT_ATTEMPTS = 1

internal fun shouldRetryTtsInit(
    consecutiveAttempts: Int,
    maxAttempts: Int = MAX_TTS_AUTO_REINIT_ATTEMPTS,
): Boolean = consecutiveAttempts < maxAttempts

/**
 * 本地朗读
 */
class TTSReadAloudService : BaseReadAloudService() {

    override val paragraphSpeechLimit: Int get() = TextToSpeech.getMaxSpeechInputLength()

    private var textToSpeech: TextToSpeech? = null
    private var ttsInitFinish = false
    private var ttsInitGeneration = 0L
    private var ttsReinitAttempts = 0
    private val ttsUtteranceListener = TTSUtteranceListener()
    private var speakJob: Coroutine<*>? = null
    private val playbackSessionId = AtomicLong()
    private val callbackHandler by lazy { buildMainHandler() }
    private val TAG = "TTSReadAloudService"

    override fun onCreate() {
        super.onCreate()
        kotlin.runCatching {
            initTts()
        }.onFailure {
            if (AppConfig.paragraphReadMode) pauseReadAloud()
            AppLog.put("${getString(R.string.tts_init_failed)}\n$it", it, true)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        clearTTS()
        callbackHandler.removeCallbacksAndMessages(null)
    }

    @Synchronized
    private fun initTts() {
        ttsInitFinish = false
        val generation = ++ttsInitGeneration
        val listener = TextToSpeech.OnInitListener { status ->
            // Construction and shutdown can finish before their asynchronous init callback.
            callbackHandler.post { onTtsInitialized(generation, status) }
        }
        val engine = GSON.fromJsonObject<SelectItem<String>>(ReadAloud.ttsEngine).getOrNull()?.value
        LogUtils.d(TAG, "initTts engine:$engine")
        textToSpeech = if (engine.isNullOrBlank()) {
            TextToSpeech(this, listener)
        } else {
            TextToSpeech(this, listener, engine)
        }
        upSpeechRate()
    }

    @Synchronized
    fun clearTTS() {
        ttsInitGeneration++
        playbackSessionId.incrementAndGet()
        speakJob?.cancel()
        speakJob = null
        textToSpeech?.runCatching {
            stop()
            shutdown()
        }
        textToSpeech = null
        ttsInitFinish = false
    }

    @Synchronized
    private fun onTtsInitialized(generation: Long, status: Int) {
        if (generation != ttsInitGeneration) return
        if (status == TextToSpeech.SUCCESS) {
            textToSpeech?.let {
                it.setOnUtteranceProgressListener(ttsUtteranceListener)
                ttsInitFinish = true
                upSpeechRate(reset = false)
                if (pause) return
                play()
            }
        } else {
            if (AppConfig.paragraphReadMode) pauseReadAloud()
            toastOnUi(R.string.tts_init_failed)
        }
    }

    @Synchronized
    override fun play() {
        val sessionId = playbackSessionId.incrementAndGet()
        if (paragraphMode && paragraphWaitingForChapter) return
        if (!ttsInitFinish) return
        if (!requestFocus()) return
        if (contentList.isEmpty()) {
            AppLog.putDebug("朗读列表为空")
            ReadBook.readAloud()
            return
        }
        super.play()
        if (paragraphMode) {
            restartParagraphSession()
            playParagraphQueue(sessionId)
            return
        }
        MediaHelp.playSilentSound(this@TTSReadAloudService)
        speakJob?.cancel()
        val startSpeak = nowSpeak
        val startParagraphPos = paragraphStartPos
        val speechChapter = textChapter ?: return
        val paragraphs = speechChapter.getParagraphs(readAloudByPage)
        val queuedContent = contentList
        speakJob = execute {
            LogUtils.d(TAG, "朗读列表大小 ${contentList.size}")
            LogUtils.d(TAG, "朗读页数 ${textChapter?.pageSize}")
            if (textToSpeech == null) throw NoStackTraceException("tts is null")
            val contentList = queuedContent
            var isAddedText = false
            for (i in startSpeak until contentList.size) {
                ensureActive()
                if (!isCurrentPlayback(sessionId)) return@execute
                val paragraphText = contentList[i]
                val paragraph = paragraphs.getOrNull(i) ?: continue
                val firstOffset = (if (i == startSpeak) startParagraphPos else 0)
                    .coerceIn(0, paragraphText.length)
                val text = paragraphText.substring(firstOffset)
                if (text.matches(AppPattern.notReadAloudRegex)) continue
                var chunkStart = paragraph.chapterPosition + firstOffset
                val textEnd = chunkStart + text.length
                // A visual page break is not a speech boundary: splitting here changes word
                // pronunciation. Follow actual range callbacks; range-less engines only report
                // paragraph/chunk starts. Explicit readAloudByPage is already in contentList.
                while (chunkStart < textEnd) {
                    val chunkEnd = paragraph.chapterPosition + speechChunkEnd(
                        paragraphText, chunkStart - paragraph.chapterPosition,
                        TextToSpeech.getMaxSpeechInputLength()
                    )
                    val chunk = paragraphText.substring(
                        chunkStart - paragraph.chapterPosition, chunkEnd - paragraph.chapterPosition
                    )
                    val result = speakCurrent(
                        sessionId, chunk,
                        if (isAddedText) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH,
                        i, chunkStart, chunkEnd == textEnd
                    ) ?: return@execute
                    if (result == TextToSpeech.ERROR) {
                        if (!isAddedText) {
                            val shouldReinit = synchronized(this@TTSReadAloudService) {
                                if (!isCurrentPlayback(sessionId)) {
                                    false
                                } else if (shouldRetryTtsInit(ttsReinitAttempts)) {
                                    ttsReinitAttempts++
                                    true
                                } else {
                                    false
                                }
                            }
                            if (shouldReinit) {
                                AppLog.put("tts出错 尝试重新初始化")
                                clearTTS()
                                initTts()
                            } else if (isCurrentPlayback(sessionId)) {
                                AppLog.put("tts朗读失败，已停止重试")
                                toastOnUi(R.string.tts_init_failed)
                                callbackHandler.post {
                                    if (isCurrentPlayback(sessionId)) pauseReadAloud()
                                }
                            }
                            return@execute
                        }
                        AppLog.put("tts朗读出错:$chunk")
                    }
                    isAddedText = true
                    chunkStart = chunkEnd
                }
            }
            LogUtils.d(TAG, "朗读内容添加完成")
            if (!isAddedText && isCurrentPlayback(sessionId)) {
                playStop()
                val stoppedSessionId = playbackSessionId.get()
                delay(1000)
                if (stoppedSessionId == playbackSessionId.get()) nextChapter(auto = true)
            }
        }.onError {
            AppLog.put("tts朗读出错\n${it.localizedMessage}", it, true)
        }
    }

    private fun playParagraphQueue(sessionId: Long) {
        MediaHelp.playSilentSound(this)
        speakJob?.cancel()
        val queuedItems = paragraphSpeechItems
        val firstSpeak = nowSpeak
        speakJob = execute {
            var added = false
            for (index in firstSpeak until queuedItems.size) {
                ensureActive()
                if (!isCurrentPlayback(sessionId)) return@execute
                val speech = queuedItems[index]
                val result = speakCurrent(
                    sessionId, speech.text,
                    if (added) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH,
                    index, speech.item.canonicalPositionAt(speech.textStart), true
                ) ?: return@execute
                if (result == TextToSpeech.ERROR) {
                    callbackHandler.post {
                        if (isCurrentPlayback(sessionId)) pauseReadAloud()
                    }
                    return@execute
                }
                added = true
            }
            if (!added && isCurrentPlayback(sessionId)) {
                callbackHandler.post {
                    if (isCurrentPlayback(sessionId)) nextChapter(auto = true)
                }
            }
        }.onError {
            if (isCurrentPlayback(sessionId)) {
                AppLog.put("tts朗读出错\n${it.localizedMessage}", it, true)
                callbackHandler.post {
                    if (isCurrentPlayback(sessionId)) pauseReadAloud()
                }
            }
        }
    }

    @Synchronized
    override fun playStop() {
        playbackSessionId.incrementAndGet()
        speakJob?.cancel()
        textToSpeech?.runCatching {
            stop()
        }
    }

    /**
     * 更新朗读速度
     */
    override fun upSpeechRate(reset: Boolean) {
        if (AppConfig.ttsFlowSys) {
            if (reset) {
                synchronized(this) {
                    ttsReinitAttempts = 0
                }
                clearTTS()
                initTts()
            }
        } else {
            val speechRate = (AppConfig.ttsSpeechRate + 5) / 10f
            textToSpeech?.setSpeechRate(speechRate)
            if (reset && !pause) {
                playStop()
                play()
            }
        }
    }

    /**
     * 暂停朗读
     */
    override fun pauseReadAloud(abandonFocus: Boolean) {
        super.pauseReadAloud(abandonFocus)
        playStop()
    }

    /**
     * 恢复朗读
     */
    override fun resumeReadAloud() {
        super.resumeReadAloud()
        if (pause) return
        play()
    }

    /**
     * 朗读监听
     */
    private inner class TTSUtteranceListener : UtteranceProgressListener() {

        private val TAG = "TTSUtteranceListener"
        private var startCallbackLogged = false
        private var rangeCallbackLogged = false

        override fun onStart(s: String) {
            dispatchCurrentCallback(s) {
                ttsReinitAttempts = 0
                if (paragraphMode) {
                    utteranceParagraphIndex(s)?.let(::paragraphStarted)
                    return@dispatchCurrentCallback
                }
                val msg = "onStart nowSpeak:$nowSpeak pageIndex:$pageIndex utteranceId:$s"
                LogUtils.d(TAG, msg)
                if (AppConfig.recordLog && !startCallbackLogged) {
                    startCallbackLogged = true
                    AppLog.putDebug("$TAG $msg")
                }
                if (textChapter != null) {
                    rawUtteranceIndex(s)?.takeIf { it in contentList.indices }?.let { idx ->
                        nowSpeak = idx
                    }
                    if (contentList.getOrNull(nowSpeak)?.matches(AppPattern.notReadAloudRegex) == true) {
                        nextParagraph()
                    }
                    val position = utterancePosition(s)
                    moveToSpeechPage(position)
                    upTtsProgress(position)
                }
            }
        }

        override fun onDone(s: String) {
            dispatchCurrentCallback(s) {
                if (paragraphMode) {
                    utteranceParagraphIndex(s)?.let(::paragraphFinished)
                    return@dispatchCurrentCallback
                }
                LogUtils.d(TAG, "onDone utteranceId:$s")
                if (s.substringAfterLast(':') != "false") {
                    rawUtteranceIndex(s)?.takeIf { it in contentList.indices }?.let { idx ->
                        nowSpeak = idx
                    }
                    nextParagraph()
                }
            }
        }

        override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
            super.onRangeStart(utteranceId, start, end, frame)
            dispatchCurrentCallback(utteranceId) {
                if (paragraphMode) {
                    val index = utteranceParagraphIndex(utteranceId) ?: return@dispatchCurrentCallback
                    val speech = paragraphSpeechItems.getOrNull(index)
                        ?: return@dispatchCurrentCallback
                    upTtsProgress(speech.item.canonicalPositionAt(speech.textStart + start))
                    return@dispatchCurrentCallback
                }
                val msg =
                    "onRangeStart nowSpeak:$nowSpeak pageIndex:$pageIndex utteranceId:$utteranceId start:$start end:$end frame:$frame"
                LogUtils.d(TAG, msg)
                if (AppConfig.recordLog && !rangeCallbackLogged) {
                    rangeCallbackLogged = true
                    AppLog.putDebug("$TAG $msg")
                }
                val position = utterancePosition(utteranceId) + start
                moveToSpeechPage(position)
                upTtsProgress(position)
            }
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            dispatchCurrentCallback(utteranceId) {
                if (paragraphMode) {
                    pauseReadAloud()
                    return@dispatchCurrentCallback
                }
                LogUtils.d(
                    TAG,
                    "onError nowSpeak:$nowSpeak pageIndex:$pageIndex utteranceId:$utteranceId errorCode:$errorCode"
                )
                if (utteranceId?.substringAfterLast(':') != "false") nextParagraph()
            }
        }

        private fun nextParagraph() {
            //跳过全标点段落
            do {
                paragraphStartPos = 0
                nowSpeak++
                if (nowSpeak >= contentList.size) {
                    nextChapter(auto = true)
                    return
                }
                val paragraph = textChapter?.getParagraphs(readAloudByPage)?.getOrNull(nowSpeak)
                if (paragraph == null) {
                    pauseReadAloud()
                    return
                }
                readAloudNumber = paragraph.chapterPosition
            } while (contentList.getOrNull(nowSpeak)?.matches(AppPattern.notReadAloudRegex) == true)
        }

        @Deprecated("Deprecated in Java")
        override fun onError(s: String) {
            dispatchCurrentCallback(s) {
                if (paragraphMode) {
                    pauseReadAloud()
                    return@dispatchCurrentCallback
                }
                LogUtils.d(TAG, "onError nowSpeak:$nowSpeak pageIndex:$pageIndex s:$s")
                if (s.substringAfterLast(':') != "false") nextParagraph()
            }
        }

        private fun moveToSpeechPage(position: Int): Boolean {
            val targetPageIndex = textChapter?.getPageIndexByCharIndex(position) ?: return false
            val moves = pendingSpeechPageMoves(pageIndex, targetPageIndex)
            repeat(moves) {
                pageIndex++
                ReadBook.moveToNextPage(syncReadAloudFollow = true)
            }
            return moves > 0
        }

    }

    private fun utterancePosition(id: String?): Int =
        id?.split(':', limit = 5)?.getOrNull(3)?.toIntOrNull() ?: readAloudNumber

    private fun rawUtteranceIndex(id: String?): Int? =
        id?.split(':', limit = 5)?.getOrNull(2)?.toIntOrNull()

    private fun utteranceParagraphIndex(id: String?): Int? =
        rawUtteranceIndex(id)?.takeIf {
            !pause && isParagraphPlaybackCurrent() && it in paragraphSpeechItems.indices
        }

    private fun utteranceId(sessionId: Long, index: Int, position: Int, last: Boolean): String {
        return "${AppConst.APP_TAG}:$sessionId:$index:$position:$last"
    }

    private fun speakCurrent(
        sessionId: Long,
        text: String,
        queueMode: Int,
        index: Int,
        position: Int,
        last: Boolean
    ): Int? {
        synchronized(this) {
            if (!isCurrentPlayback(sessionId)) return null
            val tts = textToSpeech ?: return TextToSpeech.ERROR
            return tts.runCatching {
                speak(text, queueMode, null, utteranceId(sessionId, index, position, last))
            }.getOrElse {
                AppLog.put("tts出错\n${it.localizedMessage}", it, true)
                TextToSpeech.ERROR
            }
        }
    }

    private fun isCurrentPlayback(sessionId: Long): Boolean {
        return sessionId == playbackSessionId.get()
    }

    private fun dispatchCurrentCallback(utteranceId: String?, block: () -> Unit) {
        val prefix = "${AppConst.APP_TAG}:"
        val sessionId = utteranceId
            ?.takeIf { it.startsWith(prefix) }
            ?.substringAfter(prefix)
            ?.substringBefore(':')
            ?.toLongOrNull()
            ?: return
        if (sessionId != playbackSessionId.get()) return
        callbackHandler.post {
            synchronized(this) {
                if (sessionId == playbackSessionId.get()) block()
            }
        }
    }

    override fun aloudServicePendingIntent(actionStr: String): PendingIntent? {
        return servicePendingIntent<TTSReadAloudService>(actionStr)
    }

}
