package com.trackin.app

import android.util.Range
import android.util.Size
import androidx.activity.ComponentActivity
import android.hardware.camera2.CameraCharacteristics
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.DisplayOrientedMeteringPointFactory
import androidx.camera.core.FocusMeteringAction
import java.util.concurrent.TimeUnit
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

    private var bound: Camera? = null
    private var size = Size(9, 16)

    /** Processing that adds delay or bends the picture under the tracker is turned down. */
    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    private fun quick(b: Preview.Builder) {
        runCatching {
            Camera2Interop.Extender(b)
                .setCaptureRequestOption(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
                .setCaptureRequestOption(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_FAST)
                .setCaptureRequestOption(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_FAST)
        }
    }

    /**
     * Focuses on a point of the upright picture (0..1). A tap also sets the brightness and holds for 5 s; following the hand
     * only focuses. Afterwards the camera goes back to continuous autofocus by itself.
     */
    fun focus(u: Float, v: Float, tap: Boolean, done: (Boolean) -> Unit = {}) {
        val cam = bound ?: return
        runCatching {
            @Suppress("DEPRECATION") val f = DisplayOrientedMeteringPointFactory(act.windowManager.defaultDisplay, cam.cameraInfo, size.width.toFloat(), size.height.toFloat())
            val p = f.createPoint(u.coerceIn(.02f, .98f) * size.width, v.coerceIn(.02f, .98f) * size.height, if (tap) .15f else .2f)
            val a = FocusMeteringAction.Builder(p, if (tap) FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE else FocusMeteringAction.FLAG_AF)
                .setAutoCancelDuration(if (tap) 5 else 3, TimeUnit.SECONDS).build()
            if (!cam.cameraInfo.isFocusMeteringSupported(a)) { done(false); return }
            val r = cam.cameraControl.startFocusAndMetering(a)
            r.addListener({ done(runCatching { r.get().isFocusSuccessful }.getOrDefault(false)) }, ContextCompat.getMainExecutor(act))
        }
    }

    /** Tangent of half the view angle along the long side of the picture. */
    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    private fun halfFov(info: CameraInfo): Float = runCatching {
        val c = Camera2CameraInfo.from(info)
        val f = c.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)!!.first()
        val s = c.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)!!
        maxOf(s.width, s.height) / (2 * f)
    }.getOrDefault(.66f).takeIf { it in .3f..1.4f } ?: .66f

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
                renderer.camTan = halfFov(info)
                val swap = (info.sensorRotationDegrees + settings.rotate * 90) % 180 != 0
                val preview = Preview.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_16_9, AspectRatioStrategy.FALLBACK_RULE_AUTO))
                        .setResolutionStrategy(ResolutionStrategy(Size(q.camW, q.camH), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
                    .apply { fps?.let { setTargetFrameRate(it) }; quick(this) }
                    .build()
                preview.setSurfaceProvider(exec) { req ->
                    val s = req.resolution
                    queue {
                        val inp = renderer.open(s.width, s.height, if (swap) s.height else s.width, if (swap) s.width else s.height, q, front)
                        req.provideSurface(inp.surface, exec) { queue { renderer.close(inp) } }
                    }
                }
                provider.unbindAll()
                size = if (swap) Size(q.camH, q.camW) else Size(q.camW, q.camH)
                bound = provider.bindToLifecycle(act, sel, preview)
            } catch (e: Exception) { onError(e.message ?: e.javaClass.simpleName) }
        }, exec)
    }
}
