package io.legado.app.ui.book.manga.entities

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import androidx.annotation.IntRange
import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool
import com.bumptech.glide.load.resource.bitmap.BitmapTransformation
import java.security.MessageDigest

/**
 * 墨水屏图片转换器。
 * 将彩色图片转换为灰度图，并可选择进行简单的二值化处理，以提高墨水屏显示效果。
 *
 * @param threshold 二值化的阈值（0-255）。低于此值的像素变为黑色，高于此值的像素变为白色。
 *                  仅当applyBinarization为true时有效。
 */
class EpaperTransformation(
    @param:IntRange(0, 255) private val threshold: Int = 128,
) : BitmapTransformation() {

    private val ID =
        "io.legado.app.model.EpaperTransformation.${threshold}"
    private val ID_BYTES = ID.toByteArray(CHARSET)

    override fun transform(
        pool: BitmapPool,
        toTransform: Bitmap,
        outWidth: Int,
        outHeight: Int,
    ): Bitmap {
        val resultBitmap = pool.get(outWidth, outHeight, Bitmap.Config.ARGB_8888)
        resultBitmap.eraseColor(Color.WHITE)
        val canvas = Canvas(resultBitmap)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)

        val colorMatrix = ColorMatrix()
        colorMatrix.setSaturation(0f)
        val filter = ColorMatrixColorFilter(colorMatrix)
        paint.colorFilter = filter
        canvas.drawBitmap(
            toTransform,
            null,
            android.graphics.Rect(0, 0, outWidth, outHeight),
            paint,
        )

        val rowPixels = IntArray(outWidth)
        for (y in 0 until outHeight) {
            resultBitmap.getPixels(rowPixels, 0, outWidth, 0, y, outWidth, 1)
            for (x in 0 until outWidth) {
                val gray = Color.red(rowPixels[x])
                rowPixels[x] = if (gray < threshold) Color.BLACK else Color.WHITE
            }
            resultBitmap.setPixels(rowPixels, 0, outWidth, 0, y, outWidth, 1)
        }

        return resultBitmap
    }

    override fun updateDiskCacheKey(messageDigest: MessageDigest) {
        messageDigest.update(ID_BYTES)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as EpaperTransformation

        if (threshold != other.threshold) return false
        if (ID != other.ID) return false

        return true
    }

    override fun hashCode(): Int {
        var result = 31 + threshold
        result = 31 * result + ID.hashCode()
        return result
    }
}