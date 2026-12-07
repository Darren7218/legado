package io.legado.app.help.glide

import android.graphics.Bitmap
import androidx.annotation.IntRange
import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool
import com.bumptech.glide.load.resource.bitmap.BitmapTransformation
import io.legado.app.utils.stackBlur
import java.security.MessageDigest

/**
 * 模糊
 * @radius: 0..25
 */
class BlurTransformation(
    @param:IntRange(from = 0, to = 25) private val radius: Int
) : BitmapTransformation() {

    private companion object {
        const val ID = "io.legado.app.help.glide.BlurTransformation"
        val ID_BYTES = ID.toByteArray(Charsets.UTF_8)
    }

    private val safeRadius: Int = radius.coerceIn(0, 25)

    override fun transform(
        pool: BitmapPool,
        toTransform: Bitmap,
        outWidth: Int,
        outHeight: Int
    ): Bitmap {
        if (safeRadius <= 0) return toTransform
        if (toTransform.config == Bitmap.Config.ARGB_8888) {
            return toTransform.stackBlur(safeRadius)
        }
        val argb = toTransform.copy(Bitmap.Config.ARGB_8888, false) ?: return toTransform
        val blurred = argb.stackBlur(safeRadius)
        if (blurred !== argb) {
            argb.recycle()
        }
        return blurred
    }

    override fun updateDiskCacheKey(messageDigest: MessageDigest) {
        messageDigest.update(ID_BYTES)
        messageDigest.update(":$safeRadius".toByteArray(Charsets.UTF_8))
    }

    override fun equals(other: Any?): Boolean {
        return other is BlurTransformation && other.safeRadius == safeRadius
    }

    override fun hashCode(): Int {
        return 31 * ID.hashCode() + safeRadius
    }
}
