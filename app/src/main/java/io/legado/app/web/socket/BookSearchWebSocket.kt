package io.legado.app.web.socket

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import io.legado.app.R
import io.legado.app.data.entities.SearchBook
import io.legado.app.help.config.AppConfig
import io.legado.app.model.webBook.SearchModel
import io.legado.app.ui.book.search.SearchScope
import io.legado.app.utils.GSON
import io.legado.app.utils.fromJsonObject
import io.legado.app.utils.isJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import splitties.init.appCtx
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

class BookSearchWebSocket(handshakeRequest: NanoHTTPD.IHTTPSession) :
    NanoWSD.WebSocket(handshakeRequest),
    CoroutineScope by MainScope(),
    SearchModel.CallBack {

    private val normalClosure = NanoWSD.WebSocketFrame.CloseCode.NormalClosure
    @Volatile
    private var searchModel: SearchModel? = null
    private val searchModelLock = Any()
    @Volatile
    private var closed = false

    private val sendDispatcher = IO.limitedParallelism(1)
    private val requestReceived = AtomicBoolean(false)

    private val SEARCH_FINISH = "Search finish"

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
            try {
                while (requestReceived.get() && isOpen) {
                    delay(30_000)
                    withContext(sendDispatcher) {
                        if (isOpen) {
                            ping("ping".toByteArray())
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun sendAndClose(
        message: String? = null,
        code: NanoWSD.WebSocketFrame.CloseCode = normalClosure,
        reason: String = SEARCH_FINISH,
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

    private fun closeSearchModel() {
        val model = synchronized(searchModelLock) {
            closed = true
            searchModel.also { searchModel = null }
        }
        model?.close()
    }

    override fun onClose(
        code: NanoWSD.WebSocketFrame.CloseCode,
        reason: String,
        initiatedByRemote: Boolean
    ) {
        cancel()
        closeSearchModel()
    }

    override fun onMessage(message: NanoWSD.WebSocketFrame) {
        launch(IO) {
            kotlin.runCatching {
                if (requestReceived.get()) return@launch
                if (!message.textPayload.isJson()) {
                    sendAndClose(
                        code = NanoWSD.WebSocketFrame.CloseCode.PolicyViolation,
                        reason = "认证数据格式错误",
                    )
                    return@launch
                }
                val searchMap =
                    GSON.fromJsonObject<Map<String, String>>(message.textPayload).getOrNull()
                if (searchMap != null) {
                    val key = searchMap["key"]
                    if (key.isNullOrBlank()) {
                        sendAndClose(message = appCtx.getString(R.string.cannot_empty))
                        return@launch
                    }
                    if (!requestReceived.compareAndSet(false, true)) return@launch
                    startHeartbeat()
                    val model = synchronized(searchModelLock) {
                        if (closed || !isOpen) null else SearchModel(this@BookSearchWebSocket, this@BookSearchWebSocket).also {
                            searchModel = it
                        }
                    } ?: return@launch
                    model.search(System.currentTimeMillis(), key)
                } else {
                    sendAndClose(
                        code = NanoWSD.WebSocketFrame.CloseCode.PolicyViolation,
                        reason = "认证数据格式错误",
                    )
                }
            }
        }
    }

    override fun onPong(pong: NanoWSD.WebSocketFrame) {

    }

    override fun onException(exception: IOException) {
        cancel()
        closeSearchModel()
    }

    override fun getSearchScope(): SearchScope = SearchScope(AppConfig.searchScope)

    override fun onSearchStart() {

    }

    override fun onSearchProgress(searched: Int, total: Int) {

    }

    override fun onSearchSuccess(searchBooks: List<SearchBook>) {
        launch(sendDispatcher) {
            try {
                if (isOpen) {
                    send(GSON.toJson(searchBooks))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    override fun onSearchFinish(isEmpty: Boolean, hasMore: Boolean) {
        launch(sendDispatcher) {
            try {
                if (isOpen) {
                    close(normalClosure, SEARCH_FINISH, false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    override fun onSearchCancel(exception: Throwable?) {
        launch(sendDispatcher) {
            try {
                if (isOpen) {
                    close(normalClosure, exception?.toString() ?: SEARCH_FINISH, false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        private const val AUTH_TIMEOUT_MILLIS = 10_000L
    }

}
