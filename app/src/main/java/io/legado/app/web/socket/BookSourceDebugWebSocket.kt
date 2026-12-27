package io.legado.app.web.socket


import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import io.legado.app.R
import io.legado.app.data.appDb
import io.legado.app.model.Debug
import io.legado.app.utils.*
import kotlinx.coroutines.*
import kotlinx.coroutines.Dispatchers.IO
import splitties.init.appCtx

import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * web端书源调试
 */
class BookSourceDebugWebSocket(handshakeRequest: NanoHTTPD.IHTTPSession) :
    NanoWSD.WebSocket(handshakeRequest),
    CoroutineScope by MainScope(),
    Debug.Callback {

    private val notPrintState = arrayOf(10, 20, 30, 40)

    private val sendDispatcher = IO.limitedParallelism(1)
    private val requestReceived = AtomicBoolean(false)

    override fun onOpen() {
        launch(IO) {
            delay(AUTH_TIMEOUT_MILLIS)
            withContext(sendDispatcher) {
                runCatching {
                    if (!requestReceived.get() && isOpen) {
                        close(
                            NanoWSD.WebSocketFrame.CloseCode.PolicyViolation,
                            "认证超时",
                            false
                        )
                    }
                }
            }
        }
    }

    private fun startHeartbeat() {
        launch(IO) {
            kotlin.runCatching {
                while (requestReceived.get() && isOpen) {
                    delay(30_000)
                    withContext(sendDispatcher) {
                        if (isOpen) {
                            ping("ping".toByteArray())
                        }
                    }
                }
            }.onFailure {
                cancelOwnedDebug()
                if (it is CancellationException) throw it
                it.printOnDebug()
                runCatching {
                    withContext(sendDispatcher) {
                        close(
                            NanoWSD.WebSocketFrame.CloseCode.InternalServerError,
                            "调试连接异常",
                            false
                        )
                    }
                }
            }
        }
    }

    private val lifecycleLock = Any()
    @Volatile
    private var closed = false

    override fun onClose(
        code: NanoWSD.WebSocketFrame.CloseCode,
        reason: String,
        initiatedByRemote: Boolean
    ) {
        synchronized(lifecycleLock) {
            closed = true
        }
        cancel()
        cancelOwnedDebug()
    }

    private suspend fun sendAndClose(
        message: String? = null,
        code: NanoWSD.WebSocketFrame.CloseCode = NanoWSD.WebSocketFrame.CloseCode.NormalClosure,
        reason: String = "调试结束",
    ) {
        withContext(sendDispatcher) {
            runCatching {
                if (isOpen) {
                    message?.let { send(it) }
                    close(code, reason, false)
                }
            }
        }
    }

    override fun onMessage(message: NanoWSD.WebSocketFrame) {
        launch(IO) {
            kotlin.runCatching {
                if (!requestReceived.compareAndSet(false, true)) return@launch
                if (!message.textPayload.isJson()) {
                    sendAndClose(
                        code = NanoWSD.WebSocketFrame.CloseCode.PolicyViolation,
                        reason = "认证数据格式错误",
                    )
                    return@launch
                }
                val debugBean =
                    GSON.fromJsonObject<Map<String, String>>(message.textPayload).getOrNull()
                if (debugBean != null) {
                    val tag = debugBean["tag"]
                    val key = debugBean["key"]
                    if (tag.isNullOrBlank() || key.isNullOrBlank()) {
                        sendAndClose(message = appCtx.getString(R.string.cannot_empty))
                        return@launch
                    }
                    val source = appDb.bookSourceDao.getBookSource(tag)
                    if (source == null) {
                        sendAndClose(message = "书源不存在")
                        return@launch
                    }
                    val acquired = synchronized(lifecycleLock) {
                        if (closed || !isOpen || !isActive) {
                            return@launch
                        }
                        Debug.tryAcquireCallback(this@BookSourceDebugWebSocket)
                    }
                    if (!acquired) {
                        sendAndClose(message = "调试通道占用中，请稍后重试")
                        return@launch
                    }
                    try {
                        startHeartbeat()
                        Debug.startDebug(this, source, key, owner = this@BookSourceDebugWebSocket)
                    } catch (e: Throwable) {
                        cancelOwnedDebug()
                        throw e
                    }
                } else {
                    sendAndClose(
                        code = NanoWSD.WebSocketFrame.CloseCode.PolicyViolation,
                        reason = "认证数据格式错误",
                    )
                    return@launch
                }
            }.onFailure {
                if (it is CancellationException) throw it
                cancelOwnedDebug()
                it.printOnDebug()
                sendAndClose(
                    code = NanoWSD.WebSocketFrame.CloseCode.InternalServerError,
                    reason = "调试失败",
                )
            }
        }
    }

    override fun onPong(pong: NanoWSD.WebSocketFrame) {

    }

    override fun onException(exception: IOException) {
        synchronized(lifecycleLock) {
            closed = true
        }
        cancel()
        cancelOwnedDebug()
    }

    override fun printLog(state: Int, msg: String) {
        if (state in notPrintState) {
            return
        }
        launch(sendDispatcher) {
            runCatching {
                send(msg)
                if (state == -1 || state == 1000) {
                    cancelOwnedDebug()
                    close(NanoWSD.WebSocketFrame.CloseCode.NormalClosure, "调试结束", false)
                }
            }.onFailure {
                cancelOwnedDebug()
                if (it is CancellationException) throw it
                it.printOnDebug()
                runCatching {
                    withContext(sendDispatcher) {
                        close(
                            NanoWSD.WebSocketFrame.CloseCode.InternalServerError,
                            "调试连接异常",
                            false
                        )
                    }
                }
            }
        }
    }

    private fun cancelOwnedDebug() {
        Debug.cancelDebug(this)
    }

    companion object {
        private const val AUTH_TIMEOUT_MILLIS = 10_000L
    }

}
