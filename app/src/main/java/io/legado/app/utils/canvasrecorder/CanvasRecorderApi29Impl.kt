package io.legado.app.utils.canvasrecorder

import android.graphics.Canvas
import android.graphics.Picture
import android.graphics.RenderNode
import android.os.Build
import androidx.annotation.RequiresApi
import io.legado.app.utils.objectpool.synchronized
import io.legado.app.utils.canvasrecorder.pools.PicturePool
import io.legado.app.utils.canvasrecorder.pools.RenderNodePool

@RequiresApi(Build.VERSION_CODES.Q)
class CanvasRecorderApi29Impl : BaseCanvasRecorder() {

    private var renderNode: RenderNode? = null
    private var picture: Picture? = null

    override val width get() = renderNode?.width ?: -1
    override val height get() = renderNode?.height ?: -1

    private fun init() {
        if (renderNode == null) {
            renderNode = renderNodePool.obtain()
        }
        if (picture == null) {
            picture = picturePool.obtain()
        }
    }

    private fun flushRenderNode(node: RenderNode, pic: Picture) {
        val rc = node.beginRecording()
        rc.drawPicture(pic)
        node.endRecording()
    }

    override fun beginRecording(width: Int, height: Int): Canvas {
        markRecordingStarted()
        init()
        val node = renderNode ?: renderNodePool.obtain().also { renderNode = it }
        val pic = picture ?: picturePool.obtain().also { picture = it }
        node.setPosition(0, 0, width, height)
        return pic.beginRecording(width, height)
    }

    override fun endRecording() {
        val pic = picture
        val node = renderNode
        if (pic != null) {
            pic.endRecording()
            if (node != null) {
                flushRenderNode(node, pic)
            }
        }
        super.endRecording()
    }

    override fun draw(canvas: Canvas) {
        val node = renderNode ?: return
        val pic = picture ?: return
        if (canvas.isHardwareAccelerated) {
            if (!node.hasDisplayList()) {
                flushRenderNode(node, pic)
            }
            canvas.drawRenderNode(node)
        } else {
            canvas.drawPicture(pic)
        }
    }

    override fun recycle() {
        super.recycle()
        val node = renderNode
        val pic = picture
        renderNode = null
        picture = null
        if (node != null) {
            renderNodePool.recycle(node)
        }
        if (pic != null) {
            picturePool.recycle(pic)
        }
    }

    companion object {
        private val picturePool = PicturePool().synchronized()
        private val renderNodePool = RenderNodePool().synchronized()
    }

}
