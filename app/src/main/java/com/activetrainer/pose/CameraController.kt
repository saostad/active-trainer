package com.activetrainer.pose

import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.os.Looper
import android.util.Range
import android.util.Size
import android.view.Surface
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraControl
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import com.activetrainer.core.NoticeCenter
import com.activetrainer.i18n.LocalizedText
import com.activetrainer.settings.AnalysisResolution
import com.activetrainer.settings.CameraChoice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.nio.ByteBuffer
import java.util.concurrent.Executor

/** A front camera selected because there is no rear lens must keep its own zoom. */
internal fun CameraChoice.usesRearZoom(boundFacing: Int): Boolean =
    this == CameraChoice.REAR_WIDEST && boundFacing == CameraSelector.LENS_FACING_BACK

internal val CameraChoice.unavailableMessage: LocalizedText
    get() = if (this == CameraChoice.FRONT) {
        LocalizedText("Front camera unavailable. Using the rear camera.", "دوربین جلو در دسترس نیست؛ از دوربین پشت استفاده می‌شود.")
    } else {
        LocalizedText("Rear camera unavailable. Using the front camera.", "دوربین پشت در دسترس نیست؛ از دوربین جلو استفاده می‌شود.")
    }

/** Opens the chosen camera with CameraX and hands RGBA bitmaps + rotationDegrees to [onBitmap] on [analysisExecutor]. */
class CameraController(
    private val activity: ComponentActivity,
    private val notices: NoticeCenter,
    private val analysisExecutor: Executor,
    private val shouldProcess: () -> Boolean = { true },
    private val onBitmap: (Bitmap, Int) -> Unit,
) {
    data class Status(
        val active: Boolean = false,
        private val labelText: LocalizedText = LocalizedText("Camera not started", "دوربین هنوز روشن نشده است"),
        val zoomRatio: Float? = null,
        val resolution: String? = null,
    ) {
        val label: String get() = labelText.value
    }

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    private var bound: Pair<CameraChoice, AnalysisResolution>? = null
    private var frameErrorReported = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private var boundCamera: Camera? = null
    private var boundCameraStateObserver: Observer<CameraState>? = null
    private var pendingUltrawideZoom = false
    private var zoomRetryCount = 0
    private var zoomRetryRunnable: Runnable? = null
    // Ring of reusable RGBA bitmaps touched strictly on analysisExecutor to avoid 3.7 MB LOS allocations per frame.
    private val bitmapRing = arrayOfNulls<Bitmap>(BITMAP_RING_SIZE)
    private var ringIndex = 0
    private var tightRowBuffer: ByteBuffer? = null
    private var rowScratch = ByteArray(0)

    fun bind(choice: CameraChoice, resolution: AnalysisResolution) {
        if (bound == choice to resolution) return
        bound = choice to resolution
        _status.value = Status(labelText = LocalizedText("Starting camera…", "در حال روشن کردن دوربین…"))
        val future = ProcessCameraProvider.getInstance(activity)
        future.addListener({
            try {
                bindWith(future.get(), choice, resolution)
                notices.clear(KEY_START)
            } catch (e: Exception) {
                bound = null
                _status.value = Status(labelText = LocalizedText("Camera failed to start", "خطا در روشن شدن دوربین"))
                notices.error(
                    KEY_START,
                    LocalizedText(
                        "The camera could not start. Close other camera apps and reopen Active Trainer.",
                        "دوربین روشن نشد. برنامه‌های دیگر دوربین را ببندید و اکتیو ترینر را دوباره باز کنید.",
                    ),
                    "camera",
                    "bindToLifecycle failed",
                    e,
                    mapOf("choice" to choice.name, "resolution" to resolution.name),
                )
            }
        }, ContextCompat.getMainExecutor(activity))
    }

    fun unbind() {
        if (bound == null) return
        bound = null
        clearZoomTracking()
        _status.value = Status(active = false, labelText = LocalizedText("Camera stopped", "دوربین متوقف شد"))
        val future = ProcessCameraProvider.getInstance(activity)
        future.addListener({
            try {
                future.get().unbindAll()
                notices.clear("camera-stop")
            } catch (e: Exception) {
                notices.error("camera-stop", LocalizedText("Camera could not stop. Close Active Trainer and reopen it.",
                    "دوربین متوقف نشد. برنامه را ببندید و دوباره باز کنید."), "camera", "unbindAll failed", e)
            }
        }, ContextCompat.getMainExecutor(activity))
    }

    private fun clearZoomTracking() {
        zoomRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        zoomRetryRunnable = null
        boundCameraStateObserver?.let { obs -> boundCamera?.cameraInfo?.cameraState?.removeObserver(obs) }
        boundCameraStateObserver = null
        boundCamera = null
        pendingUltrawideZoom = false
        zoomRetryCount = 0
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun bindWith(provider: ProcessCameraProvider, choice: CameraChoice, resolution: AnalysisResolution) {
        val (selector, label, chosenInfo) = chooseCamera(provider, choice)

        val analysisBuilder = ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(resolution.width, resolution.height),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                        ),
                    )
                    .build(),
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .setTargetRotation(activity.display?.rotation ?: Surface.ROTATION_90)
        // Prefer a steady 30 fps AE range so indoor evening lighting doesn't drop body tracking to 15 fps.
        preferredFpsRange(chosenInfo)?.let { range ->
            @Suppress("DEPRECATION")
            Camera2Interop.Extender(analysisBuilder)
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, range)
        }
        val analysis = analysisBuilder.build()
        analysis.setAnalyzer(analysisExecutor) { proxy ->
            followDisplay(analysis)
            analyze(proxy)
        }

        clearZoomTracking()
        provider.unbindAll()
        val camera = provider.bindToLifecycle(activity, selector, analysis)
        boundCamera = camera
        val actual = analysis.resolutionInfo?.resolution?.let { "${it.width}×${it.height}" }
        _status.value = Status(active = true, labelText = label, resolution = actual)
        if (choice.usesRearZoom(camera.cameraInfo.lensFacing)) {
            pendingUltrawideZoom = true
            zoomRetryCount = 0
            val observer = Observer<CameraState> { state ->
                if (state.type == CameraState.Type.OPEN && pendingUltrawideZoom && boundCamera === camera) {
                    zoomOutFully(camera, label, actual)
                }
            }
            boundCameraStateObserver = observer
            camera.cameraInfo.cameraState.observe(activity, observer)
            if (camera.cameraInfo.cameraState.value?.type == CameraState.Type.OPEN) {
                zoomOutFully(camera, label, actual)
            }
        } else {
            notices.clear(KEY_ZOOM)
        }
    }

    /** Picks a fixed 30 fps (or high-floor 24–30 fps) AE range supported by [info] for snappy pose tracking. */
    private fun preferredFpsRange(info: CameraInfo?): Range<Int>? {
        val ranges = info?.let {
            runCatching {
                Camera2Interop.getCameraCharacteristics(it)
                    .get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            }.getOrNull()
        } ?: return null
        return ranges.firstOrNull { it.lower == 30 && it.upper == 30 }
            ?: ranges.firstOrNull { it.lower >= 24 && it.upper == 30 }
    }

    /** Picks the camera; for "widest", the rear camera with the shortest focal length. */
    private fun chooseCamera(provider: ProcessCameraProvider, choice: CameraChoice): Triple<CameraSelector, LocalizedText, CameraInfo?> {
        val wantFront = choice == CameraChoice.FRONT
        val primary = if (wantFront) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        if (!provider.hasCamera(primary)) {
            val other = if (wantFront) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
            val otherFacing = if (wantFront) CameraSelector.LENS_FACING_BACK else CameraSelector.LENS_FACING_FRONT
            notices.fallback(
                KEY_CHOICE,
                choice.unavailableMessage,
                "camera", "open ${choice.name}", "no such camera", "opposite camera",
            )
            val fallbackInfo = provider.availableCameraInfos.firstOrNull { it.lensFacing == otherFacing }
            return Triple(other, if (wantFront) LocalizedText("Rear camera", "دوربین پشت") else LocalizedText("Front camera", "دوربین جلو"), fallbackInfo)
        }
        notices.clear(KEY_CHOICE)
        val primaryFacing = if (wantFront) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
        if (choice != CameraChoice.REAR_WIDEST) {
            val info = provider.availableCameraInfos.firstOrNull { it.lensFacing == primaryFacing }
            return Triple(primary, choice.localizedLabel, info)
        }

        val backCameras = provider.availableCameraInfos.filter { it.lensFacing == CameraSelector.LENS_FACING_BACK }
        val widest: CameraInfo? = backCameras.minByOrNull { info ->
            Camera2Interop.getCameraCharacteristics(info)
                .get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                ?.minOrNull() ?: Float.MAX_VALUE
        }
        if (widest == null) return Triple(primary, LocalizedText("Rear camera", "دوربین پشت"), backCameras.firstOrNull())
        val selector = CameraSelector.Builder().addCameraFilter { infos -> infos.filter { it == widest } }.build()
        return Triple(selector, LocalizedText("Rear camera (widest lens)", "دوربین پشت (عریض‌ترین لنز)"), widest)
    }

    /** On Pixels the ultrawide is reached through zoom below 1×. Wait for the camera to become active before giving up. */
    private fun zoomOutFully(camera: Camera, label: LocalizedText, resolution: String?) {
        if (boundCamera !== camera || !pendingUltrawideZoom) return
        val minZoom = camera.cameraInfo.zoomState.value?.minZoomRatio ?: 1f
        if (minZoom >= 0.99f) {
            pendingUltrawideZoom = false
            notices.fallback(
                KEY_ZOOM,
                LocalizedText(
                    "This camera doesn't offer an ultrawide view to apps, so the normal rear view is used. Stand further back.",
                    "این دوربین نمای فوق‌عریض در اختیار برنامه‌ها نمی‌گذارد؛ از نمای عادی استفاده می‌شود. کمی عقب‌تر بایستید.",
                ),
                "camera", "zoom below 1x", "minZoomRatio=$minZoom", "zoom 1x",
            )
            _status.value = Status(active = true, labelText = label, zoomRatio = 1f, resolution = resolution)
            return
        }
        val zoomFuture = camera.cameraControl.setZoomRatio(minZoom)
        zoomFuture.addListener({
            if (boundCamera !== camera) return@addListener
            try {
                zoomFuture.get()
                pendingUltrawideZoom = false
                notices.clear(KEY_ZOOM)
                _status.value = Status(active = true, labelText = label, zoomRatio = minZoom, resolution = resolution)
            } catch (e: Exception) {
                val canceled = e is CameraControl.OperationCanceledException ||
                    e.cause is CameraControl.OperationCanceledException ||
                    e.message?.contains("Camera is not active", ignoreCase = true) == true
                if (canceled && zoomRetryCount < MAX_ZOOM_RETRIES) {
                    zoomRetryCount++
                    zoomRetryRunnable?.let { mainHandler.removeCallbacks(it) }
                    val retry = Runnable { zoomOutFully(camera, label, resolution) }
                    zoomRetryRunnable = retry
                    mainHandler.postDelayed(retry, ZOOM_RETRY_DELAY_MS)
                    return@addListener
                }
                pendingUltrawideZoom = false
                notices.fallback(
                    KEY_ZOOM,
                    LocalizedText(
                        "Couldn't switch to the ultrawide view, so the normal rear view is used.",
                        "تغییر به نمای فوق‌عریض ممکن نشد؛ از نمای عادی دوربین پشت استفاده می‌شود.",
                    ),
                    "camera", "setZoomRatio($minZoom)", e.javaClass.simpleName + ": " + e.message, "zoom 1x",
                )
                _status.value = Status(active = true, labelText = label, zoomRatio = 1f, resolution = resolution)
            }
        }, ContextCompat.getMainExecutor(activity))
    }

    /** Keeps the picture upright when the phone is turned around to the other landscape side. */
    private fun followDisplay(analysis: ImageAnalysis) {
        val rotation = activity.display?.rotation ?: return
        if (rotation != analysis.targetRotation) ContextCompat.getMainExecutor(activity).execute { analysis.targetRotation = rotation }
    }

    private fun analyze(proxy: ImageProxy) {
        try {
            if (!shouldProcess()) return
            val raw = copyToReusableBitmap(proxy)
            val degrees = proxy.imageInfo.rotationDegrees
            frameErrorReported = false
            onBitmap(raw, degrees)
        } catch (e: Exception) {
            if (!frameErrorReported) {
                frameErrorReported = true
                notices.error(
                    KEY_FRAME,
                    LocalizedText("Some camera frames could not be read.", "برخی فریم‌های دوربین قابل خواندن نبودند."),
                    "camera", "analyze frame failed", e,
                )
            }
        } finally {
            proxy.close()
        }
    }

    private fun copyToReusableBitmap(proxy: ImageProxy): Bitmap {
        val plane = proxy.planes.firstOrNull()
        val w = proxy.width
        val h = proxy.height
        if (plane == null || plane.pixelStride != 4 || w <= 0 || h <= 0) {
            return proxy.toBitmap()
        }
        return try {
            var bmp = bitmapRing[ringIndex]
            if (bmp == null || bmp.isRecycled || bmp.width != w || bmp.height != h) {
                bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bitmapRing[ringIndex] = bmp
            }
            ringIndex = (ringIndex + 1) % BITMAP_RING_SIZE

            val src = plane.buffer.duplicate()
            src.clear()
            val tightRowBytes = w * 4
            val neededBytes = tightRowBytes * h
            val rowStride = plane.rowStride

            if (rowStride == tightRowBytes && src.remaining() >= neededBytes) {
                bmp.copyPixelsFromBuffer(src)
                return bmp
            }
            if (rowStride > tightRowBytes && src.remaining() >= (h - 1) * rowStride + tightRowBytes) {
                val tight = tightRowBuffer?.takeIf { it.capacity() >= neededBytes }
                    ?: ByteBuffer.allocateDirect(neededBytes).also { tightRowBuffer = it }
                if (rowScratch.size != tightRowBytes) rowScratch = ByteArray(tightRowBytes)
                tight.clear()
                for (row in 0 until h) {
                    src.position(row * rowStride)
                    src.get(rowScratch, 0, tightRowBytes)
                    tight.put(rowScratch)
                }
                tight.flip()
                bmp.copyPixelsFromBuffer(tight)
                return bmp
            }
            proxy.toBitmap()
        } catch (_: RuntimeException) {
            proxy.toBitmap()
        }
    }

    companion object {
        const val KEY_START = "camera-start"
        private const val KEY_CHOICE = "camera-choice"
        private const val KEY_ZOOM = "camera-zoom"
        private const val KEY_FRAME = "camera-frame"
        private const val BITMAP_RING_SIZE = 5
        private const val MAX_ZOOM_RETRIES = 6
        private const val ZOOM_RETRY_DELAY_MS = 250L
    }
}
