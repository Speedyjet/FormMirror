package com.formmirror.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.util.Size
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import com.formmirror.app.audio.Speaker
import com.formmirror.app.pose.PoseAnalyzer
import com.formmirror.app.pose.PoseEngine
import com.formmirror.app.session.WorkoutSession
import com.formmirror.app.ui.TrainingScreen
import com.formmirror.core.exercise.spec.ExerciseSpecParser
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {

    private lateinit var analysisExecutor: ExecutorService
    private lateinit var speaker: Speaker
    private lateinit var session: WorkoutSession
    private lateinit var analyzer: PoseAnalyzer
    @Volatile private var poseEngine: PoseEngine? = null

    private val frameW = mutableIntStateOf(640)
    private val frameH = mutableIntStateOf(480)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        analysisExecutor = Executors.newSingleThreadExecutor()
        speaker = Speaker(this)
        val spec = ExerciseSpecParser.loadResource("exercises/squat.json")
        session = WorkoutSession(spec, clock = { SystemClock.uptimeMillis() }, speak = speaker::speak, repSound = speaker::repSound)
        analyzer = PoseAnalyzer(engine = { poseEngine }) { w, h ->
            if (frameW.intValue != w) frameW.intValue = w
            if (frameH.intValue != h) frameH.intValue = h
        }

        val previewView = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }

        setContent {
            var granted by remember {
                mutableStateOf(ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
            }
            val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
            var front by remember { mutableStateOf(true) }
            var showVideo by remember { mutableStateOf(true) }

            if (!granted) {
                LaunchedEffect(Unit) { launcher.launch(Manifest.permission.CAMERA) }
                Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                    Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text("Разрешить камеру") }
                }
                return@setContent
            }

            LaunchedEffect(front) { bindCamera(previewView, front) }
            val hud by session.hud.collectAsState()
            TrainingScreen(
                hud = hud,
                previewView = previewView,
                frameWidth = frameW.intValue,
                frameHeight = frameH.intValue,
                mirrored = front,
                showVideo = showVideo,
                onSwitchCamera = { front = !front; session.requestReset() },
                onToggleVideo = { showVideo = !showVideo },
                onRecalibrate = { session.requestReset() },
            )
        }

        analysisExecutor.execute {
            poseEngine = PoseEngine.create(
                context = this,
                modelAsset = "pose_landmarker_full.task",
                onFrame = session::onFrame,
                onNoPose = session::onNoPose,
                onDone = analyzer::done,
            ).also { session.setEngineInfo("full/${it.info.delegate}") }
        }
    }

    private fun bindCamera(previewView: PreviewView, front: Boolean) {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val aspect = AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
            val preview = Preview.Builder()
                .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(aspect).build())
                .build()
                .also { it.surfaceProvider = previewView.surfaceProvider }
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setAspectRatioStrategy(aspect)
                        .setResolutionStrategy(ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                        .build(),
                )
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
                .also { it.setAnalyzer(analysisExecutor, analyzer) }
            val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            provider.unbindAll()
            provider.bindToLifecycle(this, selector, preview, analysis)
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onDestroy() {
        super.onDestroy()
        analysisExecutor.execute { poseEngine?.close(); poseEngine = null }
        analysisExecutor.shutdown()
        speaker.close()
    }
}
