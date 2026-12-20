package com.formmirror.app.pose

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Анализатор CameraX: копирует RGBA-кадр в переиспользуемый Bitmap и отдаёт его в MediaPipe.
 * Если предыдущий кадр ещё в модели, текущий выбрасывается (задержка не копится при троттлинге).
 */
class PoseAnalyzer(
    private val engine: () -> PoseEngine?,
    private val onFrameSize: (width: Int, height: Int) -> Unit,
) : ImageAnalysis.Analyzer {

    private val inFlight = AtomicBoolean(false)
    private var bitmap: Bitmap? = null
    private var lastTs = 0L

    /** Вызывается PoseEngine после каждого результата. */
    fun done() = inFlight.set(false)

    override fun analyze(image: ImageProxy) {
        val e = engine()
        if (e == null || !inFlight.compareAndSet(false, true)) { image.close(); return }
        try {
            val rotation = image.imageInfo.rotationDegrees
            val bmp = copy(image)
            if (rotation % 180 == 0) onFrameSize(image.width, image.height) else onFrameSize(image.height, image.width)
            var ts = SystemClock.uptimeMillis()
            if (ts <= lastTs) ts = lastTs + 1
            lastTs = ts
            e.detectAsync(bmp, rotation, ts)
        } catch (t: Throwable) {
            Log.e("PoseAnalyzer", "analyze failed", t)
            inFlight.set(false)
        } finally {
            image.close()
        }
    }

    private fun copy(image: ImageProxy): Bitmap {
        val plane = image.planes[0]
        if (plane.rowStride != image.width * plane.pixelStride) {
            // Выравнивание строк: построчное копирование делает CameraX (с аллокацией, редкий случай).
            return image.toBitmap()
        }
        val bmp = bitmap?.takeIf { it.width == image.width && it.height == image.height }
            ?: Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888).also { bitmap = it }
        plane.buffer.rewind()
        bmp.copyPixelsFromBuffer(plane.buffer)
        return bmp
    }
}
