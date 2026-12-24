package io.legado.app.ui.widget.image

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import androidx.core.content.withStyledAttributes
import androidx.core.graphics.toColorInt
import io.legado.app.R

/**
 * 弧形View
 */
class ArcView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private var mWidth = 0
    private var mHeight = 0

    //弧形高度
    private val mArcHeight: Int

    //背景颜色
    private var mBgColor: Int
    private val mPaint: Paint = Paint().apply {
        isAntiAlias = true
    }
    private val mDirectionTop: Boolean
    private val rect = Rect()
    private val path = Path()

    init {
        var arcHeight = 0
        var bgColor = "#303F9F".toColorInt()
        var directionTop = false
        context.withStyledAttributes(attrs, R.styleable.ArcView) {
            arcHeight = getDimensionPixelSize(R.styleable.ArcView_arcHeight, 0)
            bgColor = getColor(R.styleable.ArcView_bgColor, bgColor)
            directionTop = getBoolean(R.styleable.ArcView_arcDirectionTop, false)
        }
        mArcHeight = arcHeight
        mBgColor = bgColor
        mDirectionTop = directionTop
        mPaint.style = Paint.Style.FILL
        mPaint.color = mBgColor
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (mDirectionTop) {
            rect.set(0, mArcHeight, mWidth, mHeight)
            canvas.drawRect(rect, mPaint)
            path.reset()
            path.moveTo(0f, mArcHeight.toFloat())
            path.quadTo(mWidth / 2.toFloat(), 0f, mWidth.toFloat(), mArcHeight.toFloat())
            canvas.drawPath(path, mPaint)
        } else {
            rect.set(0, 0, mWidth, mHeight - mArcHeight)
            canvas.drawRect(rect, mPaint)
            path.reset()
            path.moveTo(0f, mHeight - mArcHeight.toFloat())
            path.quadTo(
                mWidth / 2.toFloat(),
                mHeight.toFloat(),
                mWidth.toFloat(),
                mHeight - mArcHeight.toFloat()
            )
            canvas.drawPath(path, mPaint)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val widthSize = MeasureSpec.getSize(widthMeasureSpec)
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        val heightSize = MeasureSpec.getSize(heightMeasureSpec)
        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        if (widthMode == MeasureSpec.EXACTLY) {
            mWidth = widthSize
        }
        if (heightMode == MeasureSpec.EXACTLY) {
            mHeight = heightSize
        }
        setMeasuredDimension(mWidth, mHeight)
    }

    fun setBgColor(color: Int) {
        if (mBgColor != color) {
            mBgColor = color
            mPaint.color = mBgColor
            invalidate()
        }
    }
}