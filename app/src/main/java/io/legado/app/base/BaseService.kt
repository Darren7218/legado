package io.legado.app.base

import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.annotation.CallSuper
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import io.legado.app.R
import io.legado.app.help.LifecycleHelp
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.lib.permission.Permissions
import io.legado.app.lib.permission.PermissionsCompat
import io.legado.app.utils.LogUtils
import io.legado.app.utils.isForegroundServiceStartDenied
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.CoroutineContext
import android.provider.Settings
import androidx.annotation.RequiresApi

abstract class BaseService : LifecycleService() {

    companion object {
        private val permissionRationaleGate = PermissionRationaleGate()
    }

    private val simpleName = this::class.simpleName.toString()
    private var isForeground = false

    fun <T> execute(
        scope: CoroutineScope = lifecycleScope,
        context: CoroutineContext = Dispatchers.IO,
        start: CoroutineStart = CoroutineStart.DEFAULT,
        executeContext: CoroutineContext = Dispatchers.Main,
        semaphore: Semaphore? = null,
        block: suspend CoroutineScope.() -> T
    ) = Coroutine.async(scope, context, start, executeContext, semaphore, block)

    @CallSuper
    override fun onCreate() {
        super.onCreate()
        LifecycleHelp.onServiceCreate(this)
    }

    @CallSuper
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        LogUtils.d(simpleName) {
            "onStartCommand $intent ${intent?.toUri(0)}"
        }
        if (!isForeground) {
            if (!tryStartForegroundNotification()) {
                stopSelfResult(startId)
                return START_NOT_STICKY
            }
            isForeground = true
        }
        return super.onStartCommand(intent, flags, startId)
    }

    @CallSuper
    override fun onTaskRemoved(rootIntent: Intent?) {
        LogUtils.d(simpleName, "onTaskRemoved")
        super.onTaskRemoved(rootIntent)
        stopSelf()
    }

    override fun onBind(intent: Intent): IBinder? {
        super.onBind(intent)
        return null
    }

    @CallSuper
    override fun onDestroy() {
        super.onDestroy()
        LifecycleHelp.onServiceDestroy(this)
    }

    @CallSuper
    override fun onTimeout(startId: Int, fgsType: Int) {
        super.onTimeout(startId, fgsType)
        LogUtils.d(simpleName, "onTimeout startId:$startId fgsType:$fgsType")
        stopSelf()
    }

    /**
     * 开启前台服务并发送通知
     */
    open fun startForegroundNotification() {

    }

    /**
     * Never launch PermissionActivity from a Service (blocked by Android 10+ BAL rules).
     * Request notification permissions from the initiating Activity before starting services.
     */
    @Suppress("unused")
    private fun checkPermission() {
        // Intentionally no-op inside Service lifecycle; kept only to avoid unexpected BAL crashes.
    }

    protected fun tryStartForegroundNotification(): Boolean {
        return runCatching {
            startForegroundNotification()
        }.fold(
            onSuccess = { true },
            onFailure = { error ->
                if (!error.isForegroundServiceStartDenied()) throw error
                LogUtils.e(
                    simpleName,
                    "Foreground notification start denied: ${error.localizedMessage}"
                )
                false
            }
        )
    }

    /**
     * 检测悬浮窗权限
     */
    fun checkFloatPermission() {
        PermissionsCompat.Builder()
            .addPermissions(Permissions.SYSTEM_ALERT_WINDOW)
            .rationale(R.string.float_permission_rationale)
            .request()
    }
}

internal class PermissionRationaleGate {
    private val acquired = AtomicBoolean(false)

    fun acquire(): Boolean = acquired.compareAndSet(false, true)
}
