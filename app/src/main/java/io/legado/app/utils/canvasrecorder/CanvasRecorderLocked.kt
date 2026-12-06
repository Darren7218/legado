package io.legado.app.utils.canvasrecorder

import android.graphics.Canvas
import java.util.concurrent.locks.ReentrantLock

class CanvasRecorderLocked(private val delegate: CanvasRecorder) :
    CanvasRecorder by delegate {

    private val lock = ReentrantLock()

    override fun beginRecording(width: Int, height: Int): Canvas {
        lock.lock()
        return try {
            delegate.beginRecording(width, height)
        } catch (t: Throwable) {
            if (lock.isHeldByCurrentThread) {
                lock.unlock()
            }
            throw t
        }
    }

    override fun endRecording() {
        try {
            delegate.endRecording()
        } finally {
            if (lock.isHeldByCurrentThread) {
                lock.unlock()
            }
        }
    }

    override fun draw(canvas: Canvas) {
        lock.lock()
        try {
            delegate.draw(canvas)
        } finally {
            lock.unlock()
        }
    }

    override fun isLocked(): Boolean {
        return lock.isLocked
    }

    override fun recycle() {
        lock.lock()
        try {
            delegate.recycle()
        } finally {
            lock.unlock()
        }
    }

}
