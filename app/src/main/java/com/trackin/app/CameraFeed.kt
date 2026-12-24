package com.trackin.app

import android.util.Range
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.trackin.app.gl.StageRenderer

/** A single camera stream straight to the GPU. No second analysis stream: less work for the phone, nothing to align. */
class CameraFeed(private val act: ComponentActivity, private val settings: Settings, private val renderer: StageRenderer, private val queue: (() -> Unit) -> Unit) {
    var supports60 = false; private set
    var onError: (String) -> Unit = {}

    fun bind() {
        val exec = ContextCompat.getMainExecutor(act)
        val future = ProcessCameraProvider.getInstance(act)
        future.addListener({
            if (act.isDestroyed) return@addListener
            try {
                val provider = future.get()
                var sel = if (settings.front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                if (!provider.hasCamera(sel)) sel = provider.availableCameraInfos.first().cameraSelector
                val info = provider.getCameraInfo(sel)
                val ranges = info.supportedFrameRateRanges
                supports60 = Range(60, 60) in ranges
                val fps = if (settings.fps60 && supports60) Range(60, 60) else ranges.filter { it.upper == 30 }.maxByOrNull { it.lower }
                val q = settings.quality
                val front = settings.front
                val swap = (info.sensorRotationDegrees + settings.rotate * 90) % 180 != 0
                val preview = Preview.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_16_9, AspectRatioStrategy.FALLBACK_RULE_AUTO))
                        .setResolutionStrategy(ResolutionStrategy(Size(q.camW, q.camH), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
                    .apply { fps?.let { setTargetFrameRate(it) } }
                    .build()
                preview.setSurfaceProvider(exec) { req ->
                    val s = req.resolution
                    queue {
                        val inp = renderer.open(s.width, s.height, if (swap) s.height else s.width, if (swap) s.width else s.height, q, front)
                        req.provideSurface(inp.surface, exec) { queue { renderer.close(inp) } }
                    }
                }
                provider.unbindAll()
                provider.bindToLifecycle(act, sel, preview)
            } catch (e: Exception) { onError(e.message ?: e.javaClass.simpleName) }
        }, exec)
    }
}
