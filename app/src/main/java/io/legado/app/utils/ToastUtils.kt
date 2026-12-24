@file:Suppress("unused")

package io.legado.app.utils

import android.annotation.SuppressLint
import android.content.Context
import android.widget.Toast
import androidx.fragment.app.Fragment
import io.legado.app.BuildConfig
import io.legado.app.databinding.ViewToastBinding
import io.legado.app.help.config.AppConfig
import io.legado.app.lib.theme.bottomBackground
import io.legado.app.lib.theme.getPrimaryTextColor
import splitties.systemservices.layoutInflater
import java.lang.ref.WeakReference

private var toastRef: WeakReference<Toast>? = null

private var toastLegacyRef: WeakReference<Toast>? = null

fun Context.toastOnUi(message: Int, duration: Int = Toast.LENGTH_SHORT) {
    toastOnUi(getString(message), duration)
}

@SuppressLint("InflateParams")
@Suppress("DEPRECATION")
fun Context.toastOnUi(message: CharSequence?, duration: Int = Toast.LENGTH_SHORT) {
    runOnUI {
        kotlin.runCatching {
            toastRef?.get()?.cancel()
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R &&
                this !is android.app.Activity
            ) {
                val created = Toast.makeText(this, message ?: "", duration)
                toastRef = WeakReference(created)
                created.show()
                return@runCatching
            }
            val created = Toast(this)
            toastRef = WeakReference(created)
            val isLight = ColorUtils.isColorLight(bottomBackground)
            ViewToastBinding.inflate(layoutInflater).run {
                created.view = root
                cvToast.setCardBackgroundColor(bottomBackground)
                tvText.setTextColor(getPrimaryTextColor(isLight))
                tvText.text = message
            }
            created.duration = duration
            created.show()
        }
    }
}

fun Context.toastOnUiLegacy(message: CharSequence) {
    runOnUI {
        kotlin.runCatching {
            val existing = toastLegacyRef?.get()
            val target = if (existing == null || BuildConfig.DEBUG || AppConfig.recordLog) {
                Toast.makeText(this, message, Toast.LENGTH_SHORT).also {
                    toastLegacyRef = WeakReference(it)
                }
            } else {
                existing.setText(message)
                existing.duration = Toast.LENGTH_SHORT
                existing
            }
            target.show()
        }
    }
}

fun Context.longToastOnUi(message: Int) {
    toastOnUi(message, Toast.LENGTH_LONG)
}

fun Context.longToastOnUi(message: CharSequence?) {
    toastOnUi(message, Toast.LENGTH_LONG)
}

fun Context.longToastOnUiLegacy(message: CharSequence) {
    runOnUI {
        kotlin.runCatching {
            val existing = toastLegacyRef?.get()
            val target = if (existing == null || BuildConfig.DEBUG || AppConfig.recordLog) {
                Toast.makeText(this, message, Toast.LENGTH_LONG).also {
                    toastLegacyRef = WeakReference(it)
                }
            } else {
                existing.setText(message)
                existing.duration = Toast.LENGTH_LONG
                existing
            }
            target.show()
        }
    }
}

fun Fragment.toastOnUi(message: Int) {
    activity?.toastOnUi(message)
}

fun Fragment.toastOnUi(message: CharSequence?) {
    activity?.toastOnUi(message)
}

fun Fragment.longToast(message: Int) {
    context?.longToastOnUi(message)
}

fun Fragment.longToast(message: CharSequence?) {
    context?.longToastOnUi(message)
}
