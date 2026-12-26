package io.legado.app.service

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import androidx.lifecycle.lifecycleScope
import io.legado.app.R
import io.legado.app.base.BaseService
import io.legado.app.constant.AppConst
import io.legado.app.constant.EventBus
import io.legado.app.constant.IntentAction
import io.legado.app.constant.NotificationId
import io.legado.app.constant.PreferKey
import io.legado.app.receiver.NetworkChangedListener
import io.legado.app.utils.NetworkUtils
import io.legado.app.utils.applyPromotedProgress
import io.legado.app.utils.notifySafely
import io.legado.app.utils.getPrefBoolean
import io.legado.app.utils.getPrefInt
import io.legado.app.utils.postEvent
import io.legado.app.utils.printOnDebug
import io.legado.app.utils.sendToClip
import io.legado.app.utils.servicePendingIntent
import io.legado.app.utils.startForegroundServiceCompat
import io.legado.app.utils.startService
import io.legado.app.utils.stopService
import io.legado.app.utils.toastOnUi
import io.legado.app.web.HttpServer
import io.legado.app.web.WebSocketServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import splitties.init.appCtx
import splitties.systemservices.powerManager
import splitties.systemservices.wifiManager
import splitties.systemservices.notificationManager
import java.io.IOException

class WebService : BaseService() {

    companion object {
        private const val TERMINAL_NOTIFICATION_DURATION = 4_500L

        @Volatile
        var isRun = false
        @Volatile
        var hostAddress = ""
        @Volatile
        private var activeInstance: WebService? = null

        fun start(context: Context) {
            context.startForegroundServiceCompat(Intent(context, WebService::class.java))
        }

        fun startForeground(context: Context) {
            val intent = Intent(context, WebService::class.java)
            context.startForegroundServiceCompat(intent)
        }

        fun stop(context: Context) {
            if (isRun) {
                runCatching {
                    context.startForegroundServiceCompat(
                        Intent(context, WebService::class.java).apply {
                            action = IntentAction.stop
                        }
                    )
                }.onFailure {
                    context.stopService<WebService>()
                }
            } else {
                context.stopService<WebService>()
            }
        }

        fun serve() {
            activeInstance?.acquireLocksIfNeeded()
        }
    }

    private val serverDispatcher = Dispatchers.IO.limitedParallelism(1)
    private var serverJob: Job? = null

    private val useWakeLock = appCtx.getPrefBoolean(PreferKey.webServiceWakeLock, false)
    private val wakeLockDelegate = lazy {
        powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "legado:WebService")
            .apply {
                setReferenceCounted(false)
            }
    }
    private val wakeLock: PowerManager.WakeLock by wakeLockDelegate
    private val wifiLockDelegate = lazy {
        val lockType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            @Suppress("DEPRECATION")
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        wifiManager?.createWifiLock(lockType, "legado:WebService")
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

    @Volatile
    private var httpServer: HttpServer? = null
    @Volatile
    private var webSocketServer: WebSocketServer? = null
    @Volatile
    private var notificationList: List<String> = listOf(appCtx.getString(R.string.service_starting))
    @Volatile
    private var stopping = false
    private var terminalStopJob: Job? = null
    private val networkChangedListener by lazy {
        NetworkChangedListener(this)
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireLocksIfNeeded() {
        if (useWakeLock && !stopping) {
            kotlin.runCatching {
                wakeLock.acquire()
                wifiLock?.acquire()
            }
        }
    }

    @SuppressLint("WakelockTimeout")
    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        stopping = false
        acquireLocksIfNeeded()
        isRun = true
        upTile(true)
        networkChangedListener.register()
        networkChangedListener.onNetworkChanged = {
            if (!stopping) {
                val addressList = NetworkUtils.getLocalIPAddress()
                if (addressList.any()) {
                    val updated = addressList.map { address ->
                        getString(
                            R.string.http_ip,
                            address.hostAddress,
                            getPort()
                        )
                    }
                    notificationList = updated
                    hostAddress = updated.first()
                } else {
                    val unavailable = getString(R.string.network_connection_unavailable)
                    hostAddress = unavailable
                    notificationList = listOf(unavailable)
                }
                updateNotification()
                postEvent(EventBus.WEB_SERVICE, hostAddress)
            }
        }
    }

    @SuppressLint("WakelockTimeout")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val startResult = super.onStartCommand(intent, flags, startId)
        if (startResult == START_NOT_STICKY) return startResult
        when (intent?.action) {
            IntentAction.stop -> stopServiceWithNotification()
            "copyHostAddress" -> sendToClip(hostAddress)
            "serve" -> acquireLocksIfNeeded()

            else -> {
                terminalStopJob?.cancel()
                terminalStopJob = null
                synchronized(serverStateLock) {
                    stopping = false
                }
                serverJob?.cancel()
                serverJob = lifecycleScope.launch {
                    upWebServer()
                }
            }
        }
        return startResult
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        terminalStopJob?.cancel()
        terminalStopJob = null
        serverJob?.cancel()
        serverJob = null
        super.onDestroy()
        if (useWakeLock) {
            releaseLocksSafely()
        }
        kotlin.runCatching { networkChangedListener.unRegister() }
        isRun = false
        synchronized(serverStateLock) {
            stopping = true
            val http = httpServer
            val ws = webSocketServer
            httpServer = null
            webSocketServer = null
            launchServerStopLocked(http, ws)
        }
        hostAddress = ""
        postEvent(EventBus.WEB_SERVICE, "")
        upTile(false)
    }

    private val serverStateLock = Any()
    private var pendingStopThread: Thread? = null

    private fun launchServerStopLocked(http: HttpServer?, ws: WebSocketServer?) {
        val previous = pendingStopThread
        if (http == null && ws == null && previous == null) return
        val thread = Thread({
            kotlin.runCatching { previous?.join(5_000L) }
            kotlin.runCatching { if (http?.isAlive == true) http.stop() }
            kotlin.runCatching { if (ws?.isAlive == true) ws.stop() }
        }, "WebServiceStop")
        pendingStopThread = thread
        thread.start()
    }

    private fun stopServiceWithNotification() {
        synchronized(serverStateLock) {
            if (stopping) return
            stopping = true
            val http = httpServer
            val ws = webSocketServer
            httpServer = null
            webSocketServer = null
            launchServerStopLocked(http, ws)
        }
        serverJob?.cancel()
        serverJob = null
        isRun = false
        hostAddress = ""
        postEvent(EventBus.WEB_SERVICE, "")
        upTile(false)
        val (builder, promoted) = createNotification(terminal = true)
        if (!promoted) {
            stopSelf()
            return
        }
        startForeground(NotificationId.WebService, builder.build())
        terminalStopJob?.cancel()
        terminalStopJob = lifecycleScope.launch {
            delay(TERMINAL_NOTIFICATION_DURATION)
            notificationManager.cancel(NotificationId.WebService)
            stopSelf()
        }
    }

    private fun stopServers() {
        val (http, ws, pending) = synchronized(serverStateLock) {
            val triple = Triple(httpServer, webSocketServer, pendingStopThread)
            httpServer = null
            webSocketServer = null
            pendingStopThread = null
            triple
        }
        kotlin.runCatching { pending?.join(5_000L) }
        if (http?.isAlive == true) {
            http.stop()
        }
        if (ws?.isAlive == true) {
            ws.stop()
        }
    }

    private suspend fun upWebServer() {
        if (stopping) return
        val result = withContext(serverDispatcher) {
            stopServers()
            val addressList = NetworkUtils.getLocalIPAddress()
            if (!addressList.any()) {
                return@withContext Result.failure<List<String>>(IOException("web service cant start, no ip address"))
            }
            val port = getPort()
            val newHttp = HttpServer(port)
            val newWs = WebSocketServer(port + 1)
            var published = false
            try {
                newHttp.start()
                newWs.start(1000 * 30) // 通信超时设置
                published = synchronized(serverStateLock) {
                    if (stopping || !isActive) {
                        false
                    } else {
                        httpServer = newHttp
                        webSocketServer = newWs
                        true
                    }
                }
                if (!published) {
                    Result.failure(kotlinx.coroutines.CancellationException("WebService stopping"))
                } else {
                    Result.success(
                        addressList.map { address ->
                            getString(
                                R.string.http_ip,
                                address.hostAddress,
                                port
                            )
                        }
                    )
                }
            } catch (e: IOException) {
                Result.failure(e)
            } finally {
                if (!published) {
                    kotlin.runCatching { if (newHttp.isAlive) newHttp.stop() }
                    kotlin.runCatching { if (newWs.isAlive) newWs.stop() }
                }
            }
        }
        if (stopping) {
            withContext(serverDispatcher) { stopServers() }
            return
        }
        result.onSuccess { updated ->
            notificationList = updated
            hostAddress = updated.first()
            isRun = true
            postEvent(EventBus.WEB_SERVICE, hostAddress)
            startForegroundNotification()
        }.onFailure { e ->
            toastOnUi(e.localizedMessage ?: "")
            e.printOnDebug()
            stopSelf()
        }
    }

    private fun getPort(): Int {
        var port = getPrefInt(PreferKey.webPort, 1122)
        if (port !in 1024..65530) {
            port = 1122
        }
        return port
    }

    /**
     * 更新通知
     */
    override fun startForegroundNotification() {
        val (builder, _) = createNotification(terminal = stopping)
        startForeground(NotificationId.WebService, builder.build())
    }

    private fun updateNotification() {
        val (builder, _) = createNotification(terminal = stopping)
        notificationManager.notifySafely(this, NotificationId.WebService, builder.build())
    }

    private fun createNotification(terminal: Boolean = false): Pair<NotificationCompat.Builder, Boolean> {
        val statusText = getString(
            if (terminal) R.string.web_service_live_stopped else R.string.web_service_live_started
        )
        val builder = NotificationCompat.Builder(this, AppConst.channelIdWeb)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSmallIcon(R.drawable.ic_web_service_noti)
            .setOngoing(!terminal)
            .setContentTitle(statusText)
            .setContentText(notificationList.joinToString("\n"))
            .setContentIntent(
                servicePendingIntent<WebService>("copyHostAddress")
            )
        val promoted = builder.applyPromotedProgress(
            this,
            AppConst.channelIdWeb,
            eligible = terminal || httpServer?.isAlive == true,
            ongoing = true,
            max = 0,
            progress = 0,
            criticalText = statusText,
            terminal = terminal
        )
        if (!promoted) {
            builder.setContentTitle(getString(R.string.web_service))
        }
        if (!terminal) {
            builder.addAction(
                R.drawable.ic_stop_black_24dp,
                getString(R.string.cancel),
                servicePendingIntent<WebService>(IntentAction.stop)
            )
        } else if (promoted) {
            builder.setTimeoutAfter(TERMINAL_NOTIFICATION_DURATION)
        }
        return builder to promoted
    }

    @SuppressLint("ObsoleteSdkInt")
    private fun upTile(@Suppress("UNUSED_PARAMETER") active: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            kotlin.runCatching {
                TileService.requestListeningState(
                    this,
                    ComponentName(this, WebTileService::class.java)
                )
            }
        }
    }
}
