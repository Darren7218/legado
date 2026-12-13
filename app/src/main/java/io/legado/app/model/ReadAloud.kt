package io.legado.app.model

import android.content.Context
import android.content.Intent
import android.os.Bundle
import io.legado.app.R
import io.legado.app.constant.AppLog
import io.legado.app.constant.EventBus
import io.legado.app.constant.IntentAction
import io.legado.app.data.appDb
import io.legado.app.data.entities.HttpTTS
import io.legado.app.help.config.AppConfig
import io.legado.app.lib.dialogs.SelectItem
import io.legado.app.service.BaseReadAloudService
import io.legado.app.service.HttpReadAloudService
import io.legado.app.service.TTSReadAloudService
import io.legado.app.utils.GSON
import io.legado.app.utils.LogUtils
import io.legado.app.utils.fromJsonObject
import io.legado.app.utils.postEvent
import io.legado.app.utils.startForegroundServiceCompat
import io.legado.app.utils.toastOnUi
import splitties.init.appCtx

data class ParagraphTtsStart(
    val bookUrl: String,
    val chapterIndex: Int,
    val itemId: String,
    val chapterPosition: Int
)

data class ParagraphTtsStopped(
    val bookUrl: String,
    val chapterIndex: Int,
    val readerSession: Long
)

internal fun resolveReadAloudEngineName(
    ttsEngine: String?,
    systemTtsName: String,
    httpTtsName: (Long) -> String?,
): String {
    val engine = ttsEngine?.takeIf { it.isNotBlank() } ?: return systemTtsName
    engine.toLongOrNull()?.let { id ->
        return httpTtsName(id)?.takeIf { it.isNotBlank() } ?: systemTtsName
    }
    return GSON.fromJsonObject<SelectItem<String>>(engine).getOrNull()
        ?.title?.takeIf { it.isNotBlank() }
        ?: systemTtsName
}

object ReadAloud {
    const val ACTION_PARAGRAPH_PLAY = "paragraphPlay"
    const val ACTION_PARAGRAPH_CHAPTER = "paragraphChapter"
    var httpTTS: HttpTTS? = null
    val ttsEngine get() = ReadBook.book?.getTtsEngine() ?: AppConfig.ttsEngine
    private var aloudClass: Class<*> = getReadAloudClass()

    val followReadAloudPosition: Boolean
        get() = BaseReadAloudService.followReadAloudPosition

    val readAloudChapterIndex: Int
        get() = BaseReadAloudService.readAloudChapterIndex

    val readAloudChapterStart: Int
        get() = BaseReadAloudService.readAloudChapterStart

    fun detachReadAloudFollow() {
        BaseReadAloudService.detachReadAloudFollow()
    }

    fun restoreReadAloudFollow() {
        BaseReadAloudService.restoreReadAloudFollow()
    }

    private fun getReadAloudClass(): Class<*> {
        httpTTS = null
        val ttsEngine = ttsEngine
        if (ttsEngine.isNullOrBlank()) {
            return TTSReadAloudService::class.java
        }
        ttsEngine.toLongOrNull()?.let { id ->
            httpTTS = appDb.httpTTSDao.get(id)
            if (httpTTS != null) {
                return HttpReadAloudService::class.java
            }
        }
        return TTSReadAloudService::class.java
    }

    fun upReadAloudClass() {
        stop(appCtx)
        aloudClass = getReadAloudClass()
    }

    fun play(
        context: Context,
        play: Boolean = true,
        pageIndex: Int = ReadBook.durPageIndex,
        startPos: Int = 0,
        rewindToSentenceStart: Boolean = false
    ) {
        if (!BaseReadAloudService.isRun) {
            restoreReadAloudFollow()
        }
        val intent = Intent(context, aloudClass)
        intent.action = IntentAction.play
        intent.putExtra("play", play)
        intent.putExtra("pageIndex", pageIndex)
        intent.putExtra("startPos", startPos)
        intent.putExtra("rewindToSentenceStart", rewindToSentenceStart)
        LogUtils.d("ReadAloud", intent.toString())
        try {
            context.startForegroundServiceCompat(intent)
        } catch (e: Exception) {
            val msg = "启动朗读服务出错\n${e.localizedMessage}"
            AppLog.put(msg, e)
            context.toastOnUi(msg)
        }
    }

    fun playByEventBus(
        play: Boolean = true,
        pageIndex: Int = ReadBook.durPageIndex,
        startPos: Int = 0
    ) {
        val bundle = Bundle().apply {
            putBoolean("play", play)
            putInt("pageIndex", pageIndex)
            putInt("startPos", startPos)
        }
        postEvent(EventBus.READ_ALOUD_PLAY, bundle)
    }

    fun playParagraph(
        context: Context,
        position: Int,
        itemId: String? = null,
        play: Boolean = true,
        preservePlaybackState: Boolean = false,
    ) {
        if (!BaseReadAloudService.isRun) restoreReadAloudFollow()
        val intent = Intent(context, aloudClass).apply {
            action = ACTION_PARAGRAPH_PLAY
            putExtra("position", position)
            putExtra("itemId", itemId)
            putExtra("play", play)
            putExtra("preservePlaybackState", preservePlaybackState)
            putExtra("paragraphBookUrl", ReadBook.book?.bookUrl)
            putExtra("paragraphChapterUrl", ReadBook.curTextChapter?.chapter?.url)
        }
        try {
            context.startForegroundServiceCompat(intent)
        } catch (e: Exception) {
            val msg = "启动朗读服务出错\n${e.localizedMessage}"
            AppLog.put(msg, e)
            context.toastOnUi(msg)
        }
    }

    private fun dispatchServiceCommand(
        context: Context,
        stopOnFailure: Boolean = false,
        configure: (Intent) -> Unit,
    ) {
        val intent = Intent(context, aloudClass).apply(configure)
        try {
            context.startForegroundServiceCompat(intent)
        } catch (e: Exception) {
            if (stopOnFailure) {
                runCatching { context.stopService(Intent(context, aloudClass)) }
            }
            AppLog.put("操作朗读服务出错\n${e.localizedMessage}", e)
        }
    }

    fun changeParagraphChapter(context: Context, next: Boolean) {
        if (BaseReadAloudService.isRun && followReadAloudPosition) {
            dispatchServiceCommand(context) { intent ->
                intent.action = ACTION_PARAGRAPH_CHAPTER
                intent.putExtra("next", next)
            }
        } else if (next) {
            ReadBook.moveToNextChapter(true)
        } else {
            ReadBook.moveToPrevChapter(true, toLast = false)
        }
    }

    fun cancelParagraphChapterPlayback() {
        BaseReadAloudService.cancelParagraphChapterPlayback()
    }

    fun pause(context: Context) {
        if (BaseReadAloudService.isRun) {
            dispatchServiceCommand(context) { intent ->
                intent.action = IntentAction.pause
            }
        }
    }

    fun resume(context: Context) {
        if (BaseReadAloudService.isRun) {
            dispatchServiceCommand(context) { intent ->
                intent.action = IntentAction.resume
            }
        }
    }

    fun stop(context: Context) {
        if (BaseReadAloudService.isRun) {
            dispatchServiceCommand(context, stopOnFailure = true) { intent ->
                intent.action = IntentAction.stop
            }
        }
    }

    fun prevParagraph(context: Context) {
        if (BaseReadAloudService.isRun) {
            dispatchServiceCommand(context) { intent ->
                intent.action = IntentAction.prevParagraph
            }
        }
    }

    fun nextParagraph(context: Context) {
        if (BaseReadAloudService.isRun) {
            dispatchServiceCommand(context) { intent ->
                intent.action = IntentAction.nextParagraph
            }
        }
    }

    fun prevChapter(context: Context) {
        if (BaseReadAloudService.isRun) {
            dispatchServiceCommand(context) { intent ->
                intent.action = IntentAction.prev
            }
        }
    }

    fun nextChapter(context: Context) {
        if (BaseReadAloudService.isRun) {
            dispatchServiceCommand(context) { intent ->
                intent.action = IntentAction.next
            }
        }
    }

    fun upTtsSpeechRate(context: Context) {
        if (BaseReadAloudService.isRun) {
            dispatchServiceCommand(context) { intent ->
                intent.action = IntentAction.upTtsSpeechRate
            }
        }
    }

    fun setTimer(context: Context, minute: Int) {
        if (BaseReadAloudService.isRun) {
            dispatchServiceCommand(context) { intent ->
                intent.action = IntentAction.setTimer
                intent.putExtra("minute", minute)
            }
        }
    }

    fun setChapterStop(context: Context, count: Int) {
        if (BaseReadAloudService.isRun) {
            dispatchServiceCommand(context) { intent ->
                intent.action = IntentAction.setChapterStop
                intent.putExtra("count", count)
            }
        }
    }

    fun getEngineName(context: Context): String {
        val systemTtsName = context.getString(R.string.system_tts)
        return resolveReadAloudEngineName(ttsEngine, systemTtsName) { id ->
            appDb.httpTTSDao.getName(id)
        }
    }

}
