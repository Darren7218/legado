package io.legado.app.utils

import android.graphics.Color
import android.widget.PopupWindow
import androidx.core.graphics.drawable.toDrawable
import io.legado.app.lib.theme.popupBackground

fun PopupWindow.applyMd3PopupStyle() {
    setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
    elevation = 8f.dpToPx()
    contentView?.let { it.background = it.context.popupBackground }
    isClippingEnabled = true
}
