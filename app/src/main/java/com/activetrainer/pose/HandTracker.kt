package com.activetrainer.pose

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import com.activetrainer.core.NoticeCenter
import com.activetrainer.i18n.tr
import com.activetrainer.settings.AppSettings
import com.activetrainer.settings.SettingSpecs
import com.activetrainer.settings.Processor
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.hypot

/** What the session wants hands for: where the people being coached stand, and how to look. */
data class HandRequest(val config: HandTracker.Config, val bodyCentres: List<Pair<Float, Float>>)

/**
 * Finds hands and fingers from across the room. A hand far from the camera is a few dozen pixels, too small for a
 * whole-frame hand detector, so each coached person's wrists are cut out of the full camera picture, scaled up and
 * read by MediaPipe's hand landmarker on its own thread. A frame that arrives while the previous one is still
 * being read is skipped, so hands never slow body tracking down.
 */
class HandTracker(
    private val context: Context,
    private val notices: NoticeCenter,
    private val onHands: (HandFrame) -> Unit,
) {
    data class Config(
        val processor: Processor,
        val confidence: Float,
        val cropScale: Float,
        val minVisibility: Float,
    ) {
        companion object {
            fun from(s: AppSettings) = Config(s.processor, s.handConfidence, s.handCropScale, s.landmarkVisibility)
        }
    }

    private class Job(
        val crop: HandCrop, val bitmap: Bitmap, val frameWidth: Int, val frameHeight: Int, val wristU: Float, val wristV: Float,
    )

    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "hand-tracking") }
    private val busy = AtomicBoolean(false)
    private val cropBitmaps = arrayOfNulls<Bitmap>(MAX_CROPS)
    private val matrix = Matrix()
    private val cropPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val src = FloatArray(6)
    private val dst = floatArrayOf(0f, 0f, CROP_PX.toFloat(), 0f, 0f, CROP_PX.toFloat())

    // Hand-tracking thread only.
    private var landmarker: HandLandmarker? = null
    private var landmarkerKey: Pair<Processor, Float>? = null
    private var failedKey: Pair<Processor, Float>? = null
    private var detectErrorReported = false

    /** Called with each body frame on the body-tracking thread. Does nothing unless [request] asks for hands. */
    fun submit(frame: PoseFrame, request: HandRequest?) {
        if (request == null || request.bodyCentres.isEmpty()) return
        if (!busy.compareAndSet(false, true)) return
        val jobs = try {
            cutCrops(frame, request)
        } catch (e: RuntimeException) {
            busy.set(false)
            notices.error(KEY_DETECT, ERROR_MESSAGE, "hands", "could not cut wrist crops", e)
            return
        }
        try {
            executor.execute {
                try {
                    read(jobs, frame.timestampMs, request.config)
                } finally {
                    busy.set(false)
                }
            }
        } catch (_: RejectedExecutionException) {
            busy.set(false) // Closed while the app shuts down.
        }
    }

    fun close() {
        try {
            executor.execute {
                closeLandmarker()
                landmarkerKey = null
                failedKey = null
            }
        } catch (_: RejectedExecutionException) {
            return
        }
        executor.shutdown()
    }

    /** Cuts a square around each coached person's wrists out of the frame, upright and scaled to [CROP_PX]. */
    private fun cutCrops(frame: PoseFrame, request: HandRequest): List<Job> {
        val w = frame.width
        val h = frame.height
        val bodies = request.bodyCentres.mapNotNull { (cx, cy) ->
            frame.poses.minByOrNull { pose -> shoulderDistance(pose, cx, cy) }
                ?.takeIf { shoulderDistance(it, cx, cy) < MAX_BODY_SHIFT }
        }.distinct()
        val jobs = ArrayList<Job>()
        for (pose in bodies) {
            for ((wrist, elbow) in ARMS) {
                if (jobs.size >= MAX_CROPS) break
                val crop = HandCrop.around(pose, wrist, elbow, w, h, request.config.cropScale, request.config.minVisibility) ?: continue
                val bitmap = drawCrop(frame, crop, jobs.size)
                val lm = pose[wrist]
                jobs += Job(crop, bitmap, w, h, (lm.x * w - crop.left) / crop.side, (lm.y * h - crop.top) / crop.side)
            }
        }
        return jobs
    }

    private fun drawCrop(frame: PoseFrame, crop: HandCrop, index: Int): Bitmap {
        val bitmap = cropBitmaps[index]?.takeIf { !it.isRecycled }
            ?: createBitmap(CROP_PX, CROP_PX).also { cropBitmaps[index] = it }
        // Three crop corners, from upright frame pixels to the raw (unrotated) camera bitmap.
        val corners = floatArrayOf(crop.left, crop.top, crop.left + crop.side, crop.top, crop.left, crop.top + crop.side)
        for (i in 0 until 3) {
            val (rx, ry) = Yolo26PoseDecoder.rotateNormalized(
                corners[i * 2] / frame.width, corners[i * 2 + 1] / frame.height, -frame.rotationDegrees,
            )
            src[i * 2] = rx * frame.bitmap.width
            src[i * 2 + 1] = ry * frame.bitmap.height
        }
        check(matrix.setPolyToPoly(src, 0, dst, 0, 3)) { "Wrist crop could not be mapped" }
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        canvas.drawBitmap(frame.bitmap, matrix, cropPaint)
        return bitmap
    }

    private fun read(jobs: List<Job>, timestampMs: Long, config: Config) {
        val lm = landmarkerFor(config) ?: return
        val hands = ArrayList<HandObservation>(jobs.size)
        try {
            for (job in jobs) {
                val result = lm.detect(BitmapImageBuilder(job.bitmap).build())
                val found = result.landmarks()
                if (found.isEmpty()) continue
                // Each crop may show both hands; keep the one whose wrist is nearest the body's wrist.
                val best = found.indices.minBy { i ->
                    val p = found[i][HandLandmarks.WRIST]
                    hypot(p.x() - job.wristU, p.y() - job.wristV)
                }
                val score = result.handedness().getOrNull(best)?.firstOrNull()?.score() ?: 1f
                val points = found[best].map { p ->
                    val (x, y) = job.crop.toFrame(p.x(), p.y(), job.frameWidth, job.frameHeight)
                    Landmark(x, y, score)
                }
                val world = result.worldLandmarks().getOrNull(best)?.map { HandPoint3(it.x(), it.y(), it.z()) }.orEmpty()
                if (points.size == HandLandmarks.COUNT && world.size == HandLandmarks.COUNT) {
                    hands += HandObservation(points, world, score)
                }
            }
        } catch (e: RuntimeException) {
            if (!detectErrorReported) {
                detectErrorReported = true
                notices.error(KEY_DETECT, ERROR_MESSAGE, "hands", "HandLandmarker.detect failed", e)
            }
            return
        }
        if (detectErrorReported) {
            detectErrorReported = false
            notices.clear(KEY_DETECT)
        }
        onHands(HandFrame(timestampMs, hands))
    }

    private fun landmarkerFor(config: Config): HandLandmarker? {
        val key = config.processor to config.confidence
        if (key == landmarkerKey) return landmarker
        if (key == failedKey) return null
        closeLandmarker()
        val order = when (config.processor) {
            Processor.NPU -> listOf(Processor.NPU, Processor.GPU, Processor.CPU)
            Processor.GPU -> listOf(Processor.GPU, Processor.CPU)
            Processor.CPU -> listOf(Processor.CPU)
        }
        var lastError: Throwable? = null
        for ((i, processor) in order.withIndex()) {
            try {
                val built = build(config, processor)
                if (i == 0) {
                    notices.clear(KEY_PROCESSOR)
                } else {
                    notices.fallback(
                        KEY_PROCESSOR,
                        tr(
                            "Finger tracking could not start on ${config.processor.name}, so ${processor.name} is used.",
                            "ردیابی انگشت روی ${config.processor.name} شروع نشد؛ از ${processor.name} استفاده می‌شود.",
                        ),
                        "hands", "HandLandmarker on ${config.processor.name}",
                        lastError?.let { "${it.javaClass.simpleName}: ${it.message}" } ?: "unavailable",
                        "${processor.name} delegate",
                    )
                }
                notices.clear(KEY_START)
                landmarker = built
                landmarkerKey = key
                failedKey = null
                return built
            } catch (e: Throwable) {
                lastError = e
                if (e is UnsatisfiedLinkError) break
            }
        }
        failedKey = key
        notices.error(
            KEY_START,
            tr(
                "Finger tracking could not start, so only body angles are checked.",
                "ردیابی انگشت شروع نشد؛ فقط زاویه‌های بدن بررسی می‌شود.",
            ),
            "hands", "HandLandmarker creation failed", lastError,
            mapOf("processor" to config.processor.name),
        )
        return null
    }

    private fun build(config: Config, processor: Processor): HandLandmarker {
        val delegate = when (processor) {
            Processor.NPU -> Delegate.NPU
            Processor.GPU -> Delegate.GPU
            Processor.CPU -> Delegate.CPU
        }
        val options = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(MODEL_ASSET).setDelegate(delegate).build())
            .setRunningMode(RunningMode.IMAGE)
            .setNumHands(2)
            .setMinHandDetectionConfidence(config.confidence)
            .setMinHandPresenceConfidence(config.confidence)
            .build()
        return HandLandmarker.createFromOptions(context, options)
    }

    private fun closeLandmarker() {
        try {
            landmarker?.close()
        } catch (e: RuntimeException) {
            notices.error(
                "hands-close",
                tr("Finger tracking did not shut down cleanly.", "ردیابی انگشت به‌طور کامل بسته نشد."),
                "hands", "HandLandmarker.close failed", e,
            )
        }
        landmarker = null
    }

    private companion object {
        const val KEY_START = "hands-start"
        const val KEY_PROCESSOR = "hands-processor"
        const val KEY_DETECT = "hands-detect"
        const val MODEL_ASSET = "hand_landmarker.task"
        val ERROR_MESSAGE get() = tr("Finger tracking hit an error on some frames.", "ردیابی انگشت در برخی فریم‌ها با خطا روبه‌رو شد.")

        /** Side of the square each wrist crop is scaled to: near the hand model's own input size. */
        const val CROP_PX = 256

        /** Two hands for each person who can take part at once. */
        val MAX_CROPS = 2 * SettingSpecs.maxPlayers.max.toInt()

        /** A body this far (normalized) from where the session last saw a coached person is someone else. */
        const val MAX_BODY_SHIFT = 0.15f

        val ARMS = listOf(
            PoseLandmarks.LEFT_WRIST to PoseLandmarks.LEFT_ELBOW,
            PoseLandmarks.RIGHT_WRIST to PoseLandmarks.RIGHT_ELBOW,
        )

        fun shoulderDistance(pose: List<Landmark>, cx: Float, cy: Float): Float {
            val l = pose.getOrNull(PoseLandmarks.LEFT_SHOULDER) ?: return Float.MAX_VALUE
            val r = pose.getOrNull(PoseLandmarks.RIGHT_SHOULDER) ?: return Float.MAX_VALUE
            return hypot((l.x + r.x) / 2f - cx, (l.y + r.y) / 2f - cy)
        }
    }
}
