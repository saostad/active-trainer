package com.activetrainer.debug

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.activetrainer.game.Game
import com.activetrainer.game.GameEngine
import com.activetrainer.game.GameSpace
import com.activetrainer.game.motion.CircuitGame
import com.activetrainer.game.motion.DeskExercise
import com.activetrainer.game.motion.DeskReliefGame
import com.activetrainer.game.motion.MorningWorkoutGame
import com.activetrainer.game.motion.Point
import com.activetrainer.game.motion.PoseGuide
import com.activetrainer.game.motion.YogaFlowGame
import com.activetrainer.game.motion.YogaTrainerGame
import com.activetrainer.trainer.PersonalTrainerGame
import com.activetrainer.pose.HandFrame
import com.activetrainer.pose.Landmark
import com.activetrainer.pose.PoseFrame
import com.activetrainer.pose.PoseLandmarks
import com.activetrainer.pose.SyntheticHands
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.sin

/**
 * Debug-only virtual participant generator producing smooth 30 FPS articulated BlazePose frames
 * that follow Yoga Trainer, Yoga Flow, and Morning Workout guides for emulator verification.
 */
class VirtualPoseDriver(private val engine: GameEngine) {
    private val handler = Handler(Looper.getMainLooper())
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running

    private var playerCount = 1
    private var simulateExitGesture = false
    private var startMs = 0L

    private val backdrop: Bitmap by lazy { createStudioBackdrop() }

    private val tick = object : Runnable {
        override fun run() {
            if (!_running.value) return
            emitFrame()
            handler.postDelayed(this, FRAME_INTERVAL_MS)
        }
    }

    fun start(players: Int = 1, testRoster: Boolean = false) {
        playerCount = players.coerceIn(1, 2)
        engine.simulatedInputActive = true
        engine.simulatedRosterActive = testRoster
        if (!_running.value) {
            startMs = SystemClock.uptimeMillis()
            _running.value = true
            handler.post(tick)
        }
    }

    fun stop() {
        _running.value = false
        simulateExitGesture = false
        handler.removeCallbacks(tick)
        engine.simulatedInputActive = false
        engine.simulatedRosterActive = false
    }

    /** Hands of this shape at every wrist, to show finger checks; null for no hands. */
    internal var handShape: SyntheticHands.Shape? = null

    /** Swings the screen-left shin around the knee by this many degrees, to show form feedback on a bent knee. */
    var leftKneeOffsetDegrees = 0f

    /** Which player slot receives [leftKneeOffsetDegrees]; null applies it to every simulated player. */
    var kneeOffsetSlot: Int? = null

    /** Where the first player's right hand points in the menu, out and down from its shoulder in trunk heights; null lets it hang. */
    internal var pointing: Point? = null

    /** [pointing] with the left hand instead, measured outward from the left shoulder. */
    internal var pointingLeft = false

    fun setPlayerCount(count: Int) {
        // Zero lets the debug session exercise the real lost-tracking pause.
        playerCount = count.coerceIn(0, 2)
    }

    fun setExitGesture(enabled: Boolean) {
        simulateExitGesture = enabled
    }

    private fun emitFrame() {
        val now = SystemClock.uptimeMillis()
        val elapsedSec = (now - startMs) / 1000f
        val mirror = engine.settings.mirrorView
        val session = engine.game
        val drivingGame = if (session?.roundFinished == true) null else session

        val poses = (0 until playerCount).map { slot ->
            buildPlayerPose(slot, playerCount, elapsedSec, mirror, drivingGame)
        }
        engine.submitSimulatedFrame(PoseFrame(backdrop, poses, now, 8L))
        handShape?.let { shape -> engine.submitSimulatedHands(HandFrame(now, poses.flatMap { handsFor(it, shape) })) }
    }

    private fun handsFor(pose: List<Landmark>, shape: SyntheticHands.Shape) = listOf(
        PoseLandmarks.LEFT_WRIST to PoseLandmarks.LEFT_ELBOW,
        PoseLandmarks.RIGHT_WRIST to PoseLandmarks.RIGHT_ELBOW,
    ).map { (wristIndex, elbowIndex) ->
        val w = pose[wristIndex]
        val e = pose[elbowIndex]
        val dx = (w.x - e.x) * GameSpace.WIDTH
        val dy = (w.y - e.y) * GameSpace.HEIGHT
        SyntheticHands.hand(
            w.x * GameSpace.WIDTH, w.y * GameSpace.HEIGHT, dx, dy, kotlin.math.hypot(dx, dy),
            GameSpace.WIDTH, GameSpace.HEIGHT, shape,
        )
    }

    private fun buildPlayerPose(
        slot: Int,
        totalPlayers: Int,
        t: Float,
        mirror: Boolean,
        game: Game?,
    ): List<Landmark> {
        val baseCx = if (totalPlayers == 1) GameSpace.WIDTH * 0.5f else if (slot == 0) GameSpace.WIDTH * 0.30f else GameSpace.WIDTH * 0.70f
        val baseHipY = 660f
        val torso = 220f

        if (simulateExitGesture && slot == 0) {
            val leftHand = Point(baseCx + torso * 0.30f, baseHipY - torso * 0.72f)
            val rightHand = Point(baseCx - torso * 0.30f, baseHipY - torso * 0.72f)
            return buildStandingPose(baseCx, baseHipY, torso, leftHand, rightHand, mirror)
        }

        val bendKnee = kneeOffsetSlot == null || kneeOffsetSlot == slot
        return when (game) {
            is YogaTrainerGame -> buildPoseFromGuide(baseCx, baseHipY, torso, game.currentYogaPose.guide, mirror, bendKnee)
            is YogaFlowGame -> buildPoseFromGuide(baseCx, baseHipY, torso, game.currentYogaPose.guide, mirror, bendKnee)
            is MorningWorkoutGame -> buildPoseFromGuide(baseCx, baseHipY, torso, game.activeGuide, mirror, bendKnee)
            // Joining takes an upright body, so a session that opens lying down is waited for sitting on the mat, as the coach asks.
            is DeskReliefGame -> buildPoseFromGuide(baseCx, baseHipY, torso, if (game.waitingForPlayer) SITTING else game.activeGuide, mirror, bendKnee)
            is CircuitGame -> buildPoseFromGuide(baseCx, baseHipY, torso, if (game.waitingForPlayer) SITTING else game.activeGuide, mirror, bendKnee)
            is PersonalTrainerGame -> buildPoseFromGuide(baseCx, baseHipY, torso, game.activeGuide, mirror, bendKnee)
            else -> {
                val breathe = sin(t * 2f) * 8f
                val aim = pointing.takeIf { slot == 0 }
                fun hand(side: Float, aim: Point?) = if (aim == null) Point(baseCx + side * torso * 0.56f, baseHipY - torso * 0.05f + breathe)
                else Point(baseCx + side * torso * (0.36f + aim.x), baseHipY - torso * (1f - aim.y))
                val lh = hand(-1f, aim.takeIf { pointingLeft })
                val rh = hand(1f, aim.takeUnless { pointingLeft })
                buildStandingPose(baseCx, baseHipY, torso, lh, rh, mirror)
            }
        }
    }

    private fun buildStandingPose(
        cx: Float,
        hipY: Float,
        torso: Float,
        leftHand: Point,
        rightHand: Point,
        mirror: Boolean,
        shoulderShiftX: Float = 0f,
    ): List<Landmark> {
        val ls = Point(cx + shoulderShiftX - torso * 0.36f, hipY - torso)
        val rs = Point(cx + shoulderShiftX + torso * 0.36f, hipY - torso)
        val le = Point((ls.x + leftHand.x) / 2f - 18f, (ls.y + leftHand.y) / 2f + 18f)
        val re = Point((rs.x + rightHand.x) / 2f + 18f, (rs.y + rightHand.y) / 2f + 18f)
        val lHip = Point(cx - torso * 0.22f, hipY)
        val rHip = Point(cx + torso * 0.22f, hipY)
        val lAnkle = Point(cx - torso * 0.28f, hipY + torso * 1.28f)
        val rAnkle = Point(cx + torso * 0.28f, hipY + torso * 1.28f)
        val lKnee = Point(cx - torso * 0.25f, hipY + torso * 0.65f)
        val rKnee = Point(cx + torso * 0.25f, hipY + torso * 0.65f)
        val nose = Point(cx + shoulderShiftX, hipY - torso - torso * 0.35f)
        return packLandmarks(nose, ls, rs, le, re, leftHand, rightHand, lHip, rHip, lKnee, rKnee, lAnkle, rAnkle, mirror)
    }

    private fun buildPoseFromGuide(
        cx: Float,
        hipY: Float,
        torso: Float,
        guide: PoseGuide,
        mirror: Boolean,
        applyKneeOffset: Boolean = true,
    ): List<Landmark> {
        // The feet stay where they stand and the hips come down in a squat; a guide keeps the hips still instead.
        val feet = (guide.leftLeg.end.y + guide.rightLeg.end.y) / 2f
        val rise = if (feet in SQUATTING_FEET) (STANDING_FEET - feet) * torso else 0f
        fun place(p: Point) = Point(cx + p.x * torso, hipY + rise + p.y * torso)
        val ls = place(guide.leftArm.start)
        val le = place(guide.leftArm.joint)
        val lw = place(guide.leftArm.end)
        val rs = place(guide.rightArm.start)
        val re = place(guide.rightArm.joint)
        val rw = place(guide.rightArm.end)
        val lHip = place(guide.leftLeg.start)
        val lKnee = place(guide.leftLeg.joint)
        val lAnkle = place(guide.leftLeg.end).let { ankle ->
            if (!applyKneeOffset || leftKneeOffsetDegrees == 0f) return@let ankle
            val rad = Math.toRadians(leftKneeOffsetDegrees.toDouble())
            val dx = ankle.x - lKnee.x
            val dy = ankle.y - lKnee.y
            Point(
                lKnee.x + (dx * kotlin.math.cos(rad) - dy * kotlin.math.sin(rad)).toFloat(),
                lKnee.y + (dx * kotlin.math.sin(rad) + dy * kotlin.math.cos(rad)).toFloat(),
            )
        }
        val rHip = place(guide.rightLeg.start)
        val rKnee = place(guide.rightLeg.joint)
        val rAnkle = place(guide.rightLeg.end)
        val neckX = (ls.x + rs.x) / 2f
        val neckY = (ls.y + rs.y) / 2f
        val nose = Point(neckX, neckY - torso * 0.35f)
        return packLandmarks(nose, ls, rs, le, re, lw, rw, lHip, rHip, lKnee, rKnee, lAnkle, rAnkle, mirror)
    }

    private fun packLandmarks(
        nose: Point,
        ls: Point, rs: Point,
        le: Point, re: Point,
        lw: Point, rw: Point,
        lh: Point, rh: Point,
        lk: Point, rk: Point,
        la: Point, ra: Point,
        mirror: Boolean,
    ): List<Landmark> {
        fun lm(p: Point): Landmark {
            val px = if (mirror) GameSpace.WIDTH - p.x else p.x
            return Landmark((px / GameSpace.WIDTH).coerceIn(0.01f, 0.99f), (p.y / GameSpace.HEIGHT).coerceIn(0.01f, 0.99f), 0.99f)
        }
        return MutableList(33) { Landmark(0.5f, 0.5f, 0f) }.apply {
            set(PoseLandmarks.NOSE, lm(nose))
            set(PoseLandmarks.LEFT_SHOULDER, lm(ls))
            set(PoseLandmarks.RIGHT_SHOULDER, lm(rs))
            set(PoseLandmarks.LEFT_ELBOW, lm(le))
            set(PoseLandmarks.RIGHT_ELBOW, lm(re))
            set(PoseLandmarks.LEFT_WRIST, lm(lw))
            set(PoseLandmarks.RIGHT_WRIST, lm(rw))
            set(PoseLandmarks.LEFT_INDEX, lm(lw))
            set(PoseLandmarks.RIGHT_INDEX, lm(rw))
            set(PoseLandmarks.LEFT_HIP, lm(lh))
            set(PoseLandmarks.RIGHT_HIP, lm(rh))
            set(PoseLandmarks.LEFT_KNEE, lm(lk))
            set(PoseLandmarks.RIGHT_KNEE, lm(rk))
            set(PoseLandmarks.LEFT_ANKLE, lm(la))
            set(PoseLandmarks.RIGHT_ANKLE, lm(ra))
            set(PoseLandmarks.LEFT_FOOT_INDEX, lm(Point(la.x - 18f, la.y + 12f)))
            set(PoseLandmarks.RIGHT_FOOT_INDEX, lm(Point(ra.x + 18f, ra.y + 12f)))
        }
    }

    private fun createStudioBackdrop(): Bitmap {
        val bmp = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, 520f, 0xFF1F2B42.toInt(), 0xFF2D3F5E.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 1280f, 520f, p)
        p.shader = null
        p.color = 0xFF473328.toInt()
        c.drawRect(0f, 520f, 1280f, 720f, p)
        p.color = 0xFF5A4132.toInt()
        c.drawRect(0f, 520f, 1280f, 535f, p)
        p.color = 0xFF29435C.toInt()
        c.drawRoundRect(RectF(260f, 560f, 1020f, 695f), 28f, 28f, p)
        return bmp
    }

    private companion object {
        const val FRAME_INTERVAL_MS = 33L

        /** Sitting on the mat, side-on to the camera. */
        val SITTING = DeskExercise.QUAD_SET.guideA

        /** Feet below the hips, in trunk lengths, when standing, and anywhere from there to a deep squat. */
        const val STANDING_FEET = 1.70f
        val SQUATTING_FEET = 1.0f..STANDING_FEET
    }
}
