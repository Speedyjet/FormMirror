package com.formmirror.app.pose

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.formmirror.core.pose.Landmark
import com.formmirror.core.pose.PoseFrame
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.ImageProcessingOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult

/** Какая модель и на чём реально работает (GPU может не подняться на части устройств). */
data class PoseEngineInfo(val model: String, val delegate: String)

/**
 * Обёртка MediaPipe Pose Landmarker в режиме LIVE_STREAM. Результат приходит асинхронно
 * в [onFrame] уже в виде платформенно-независимого [PoseFrame].
 */
class PoseEngine private constructor(
    private val landmarker: PoseLandmarker,
    val info: PoseEngineInfo,
) : AutoCloseable {

    fun detectAsync(bitmap: Bitmap, rotationDegrees: Int, timestampMs: Long) {
        val image = BitmapImageBuilder(bitmap).build()
        val opts = ImageProcessingOptions.builder().setRotationDegrees(rotationDegrees).build()
        landmarker.detectAsync(image, opts, timestampMs) // timestampMs строго возрастает
    }

    override fun close() = landmarker.close()

    companion object {
        private const val TAG = "PoseEngine"

        /**
         * @param onFrame вызывается на потоке MediaPipe с кадром позы и временем инференса (мс)
         * @param onNoPose человек не найден
         * @param onDone вызывается после каждого кадра (успех или ошибка): снимает флаг inFlight анализатора
         */
        fun create(
            context: Context,
            modelAsset: String,
            onFrame: (PoseFrame, inferenceMs: Long) -> Unit,
            onNoPose: (tNs: Long) -> Unit,
            onDone: () -> Unit,
        ): PoseEngine {
            fun build(delegate: Delegate): PoseLandmarker = PoseLandmarker.createFromOptions(
                context,
                PoseLandmarker.PoseLandmarkerOptions.builder()
                    .setBaseOptions(
                        BaseOptions.builder()
                            .setModelAssetPath(modelAsset)
                            .setDelegate(delegate)
                            .build(),
                    )
                    .setRunningMode(RunningMode.LIVE_STREAM)
                    .setNumPoses(1)
                    .setMinPoseDetectionConfidence(0.5f)
                    .setMinPosePresenceConfidence(0.5f)
                    .setMinTrackingConfidence(0.5f)
                    .setOutputSegmentationMasks(false)
                    .setResultListener { result, _ -> handle(result, onFrame, onNoPose); onDone() }
                    .setErrorListener { e -> Log.e(TAG, "MediaPipe error", e); onDone() }
                    .build(),
            )

            return try {
                PoseEngine(build(Delegate.GPU), PoseEngineInfo(modelAsset, "GPU"))
            } catch (e: Exception) {
                Log.w(TAG, "GPU delegate failed, falling back to CPU", e)
                PoseEngine(build(Delegate.CPU), PoseEngineInfo(modelAsset, "CPU"))
            }
        }

        private fun handle(
            r: PoseLandmarkerResult,
            onFrame: (PoseFrame, Long) -> Unit,
            onNoPose: (Long) -> Unit,
        ) {
            val tNs = r.timestampMs() * 1_000_000
            if (r.landmarks().isEmpty()) { onNoPose(tNs); return }
            val lm = r.landmarks()[0]
            val wl = r.worldLandmarks()[0]
            val n = Landmark.COUNT
            val image = FloatArray(n * 3); val world = FloatArray(n * 3)
            val vis = FloatArray(n); val pres = FloatArray(n)
            for (i in 0 until n) {
                image[i * 3] = lm[i].x(); image[i * 3 + 1] = lm[i].y(); image[i * 3 + 2] = lm[i].z()
                world[i * 3] = wl[i].x(); world[i * 3 + 1] = wl[i].y(); world[i * 3 + 2] = wl[i].z()
                vis[i] = lm[i].visibility().orElse(0f)
                pres[i] = lm[i].presence().orElse(0f)
            }
            val inferenceMs = SystemClock.uptimeMillis() - r.timestampMs()
            onFrame(PoseFrame(tNs, image, world, vis, pres), inferenceMs)
        }
    }
}
