package io.legado.app.receiver

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.os.Build
import androidx.core.content.ContextCompat
import splitties.systemservices.connectivityManager

/**
 * 监测网络变化
 */
@SuppressLint("ObsoleteSdkInt")
class NetworkChangedListener(
    private val context: Context,
    private val includeDetailedChanges: Boolean = false,
) {

    var onNetworkChanged: (() -> Unit)? = null

    @Volatile
    private var registered = false

    private val receiver: NetworkChangedReceiver? by lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return@lazy NetworkChangedReceiver()
        }
        return@lazy null
    }

    private val networkCallback: ConnectivityManager.NetworkCallback? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            return@lazy object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    onNetworkChanged?.invoke()
                }

                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                    if (includeDetailedChanges) {
                        onNetworkChanged?.invoke()
                    }
                }

                override fun onLost(network: Network) {
                    if (includeDetailedChanges) {
                        onNetworkChanged?.invoke()
                    }
                }
            }
        }
        return@lazy null
    }

    @SuppressLint("MissingPermission", "UnspecifiedRegisterReceiverFlag")
    fun register() {
        if (registered) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                networkCallback?.let {
                    connectivityManager.registerDefaultNetworkCallback(it)
                    registered = true
                }
            } else {
                receiver?.let {
                    ContextCompat.registerReceiver(
                        context,
                        it,
                        it.filter,
                        ContextCompat.RECEIVER_NOT_EXPORTED,
                    )
                    registered = true
                }
            }
        }
    }

    fun unRegister() {
        if (!registered) return
        registered = false
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                networkCallback?.let {
                    connectivityManager.unregisterNetworkCallback(it)
                }
            } else {
                receiver?.let {
                    context.unregisterReceiver(it)
                }
            }
        }
    }

    inner class NetworkChangedReceiver : BroadcastReceiver() {

        val filter = IntentFilter().apply {
            @Suppress("DEPRECATION")
            addAction(ConnectivityManager.CONNECTIVITY_ACTION)
        }

        override fun onReceive(context: Context, intent: Intent) {
            onNetworkChanged?.invoke()
        }

    }

}
