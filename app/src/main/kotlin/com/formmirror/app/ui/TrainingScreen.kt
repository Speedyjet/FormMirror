package com.formmirror.app.ui

import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.formmirror.app.session.HudState
import com.formmirror.core.pose.Landmark
import com.formmirror.core.pose.Landmark.*

/** Кости скелета для отрисовки (лицо не рисуем, кроме носа). */
private val BONES = listOf(
    LEFT_SHOULDER to RIGHT_SHOULDER, LEFT_HIP to RIGHT_HIP,
    LEFT_SHOULDER to LEFT_HIP, RIGHT_SHOULDER to RIGHT_HIP,
    LEFT_SHOULDER to LEFT_ELBOW, LEFT_ELBOW to LEFT_WRIST,
    RIGHT_SHOULDER to RIGHT_ELBOW, RIGHT_ELBOW to RIGHT_WRIST,
    LEFT_HIP to LEFT_KNEE, LEFT_KNEE to LEFT_ANKLE, LEFT_ANKLE to LEFT_HEEL, LEFT_HEEL to LEFT_FOOT_INDEX, LEFT_ANKLE to LEFT_FOOT_INDEX,
    RIGHT_HIP to RIGHT_KNEE, RIGHT_KNEE to RIGHT_ANKLE, RIGHT_ANKLE to RIGHT_HEEL, RIGHT_HEEL to RIGHT_FOOT_INDEX, RIGHT_ANKLE to RIGHT_FOOT_INDEX,
)
private val JOINTS = BONES.flatMap { listOf(it.first, it.second) }.toSet() + NOSE

/**
 * Экран тренировки в ландшафте: видео (или «зеркало» без видео), скелет, крупный счётчик и подсказки.
 * Размеры текста считаются от высоты экрана, а не в dp, чтобы потом так же читаться на ТВ с 3 м.
 */
@Composable
fun TrainingScreen(
    hud: HudState,
    previewView: PreviewView,
    frameWidth: Int,
    frameHeight: Int,
    mirrored: Boolean,
    showVideo: Boolean,
    onSwitchCamera: () -> Unit,
    onToggleVideo: () -> Unit,
    onRecalibrate: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val density = LocalDensity.current
        val h = maxHeight
        val big = with(density) { (h * 0.16f).toSp() }
        val mid = with(density) { (h * 0.06f).toSp() }
        val small = with(density) { (h * 0.035f).toSp() }

        if (showVideo) AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

        Canvas(Modifier.fillMaxSize()) {
            val img = hud.image ?: return@Canvas
            val vis = hud.visibility ?: return@Canvas
            // Кадр анализа вписан в экран так же, как PreviewView (FIT_CENTER).
            val scale = minOf(size.width / frameWidth, size.height / frameHeight)
            val ox = (size.width - frameWidth * scale) / 2
            val oy = (size.height - frameHeight * scale) / 2
            fun p(lm: Landmark): Offset {
                val x = img[lm.index * 3]; val y = img[lm.index * 3 + 1]
                val px = if (mirrored) 1f - x else x
                return Offset(ox + px * frameWidth * scale, oy + y * frameHeight * scale)
            }
            fun ok(lm: Landmark) = vis[lm.index] > 0.5f
            val stroke = size.height * 0.012f
            for ((a, b) in BONES) if (ok(a) && ok(b)) {
                val bad = a in hud.redJoints && b in hud.redJoints
                drawLine(if (bad) Color.Red else Color(0xFF7CF5C4), p(a), p(b), stroke, StrokeCap.Round)
            }
            for (j in JOINTS) if (ok(j)) {
                drawCircle(if (j in hud.redJoints) Color.Red else Color.White, radius = stroke * 1.1f, center = p(j))
            }
        }

        // Счётчик и угол колена
        Column(Modifier.align(Alignment.TopStart).padding(24.dp)) {
            Text("${hud.reps}", color = Color.White, fontSize = big, fontWeight = FontWeight.Bold)
            Text("чистых: ${hud.cleanReps}", color = Color(0xFF7CF5C4), fontSize = small)
        }
        Column(Modifier.align(Alignment.TopEnd).padding(24.dp), horizontalAlignment = Alignment.End) {
            val angle = if (hud.kneeAngle.isNaN()) "—" else "${hud.kneeAngle.toInt()}°"
            Text(angle, color = Color.White, fontSize = mid, fontWeight = FontWeight.Bold)
            Text("колено", color = Color.LightGray, fontSize = small)
            Text(
                "${hud.fps} FPS · ${hud.inferenceMs} мс · ${hud.engineInfo}" + (hud.view?.let { " · ${it.name.lowercase()}" } ?: ""),
                color = Color.LightGray, fontSize = small,
            )
        }

        // Статус калибровки или последняя подсказка
        Column(Modifier.align(Alignment.BottomCenter).padding(24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            val text = hud.status.ifEmpty { hud.lastMessage ?: "" }
            if (text.isNotEmpty()) {
                Text(
                    text, color = Color.White, fontSize = mid, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.background(Color(0x99000000), RoundedCornerShape(16.dp)).padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
            if (!hud.calibrated && hud.calibrationProgress > 0f) {
                LinearProgressIndicator(progress = { hud.calibrationProgress }, modifier = Modifier.padding(top = 12.dp).fillMaxWidth(0.4f))
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onSwitchCamera) { Text("Камера") }
                Button(onClick = onToggleVideo) { Text(if (showVideo) "Только скелет" else "Видео") }
                Button(onClick = onRecalibrate) { Text("Заново") }
            }
        }
    }
}
