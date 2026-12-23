package com.activetrainer.game.motion

import android.graphics.Canvas
import androidx.core.graphics.withClip
import com.activetrainer.game.Studio
import com.activetrainer.game.figure.DemoFigure
import com.activetrainer.game.figure.ExerciseMuscles
import com.activetrainer.game.figure.HandCloseUp

/** One frame of a named movement, independent of tracking, player feedback and session state. */
internal data class MoveDemo(
    val title: String,
    val from: PoseGuide,
    val to: PoseGuide,
    val blend: Float,
    val muscles: ExerciseMuscles,
    val clip: String? = null,
    val clipCycles: Float = 0f,
    val hands: HandCloseUp? = null,
    val yaw: Float? = null,
    /** The close-up demonstration of a hand move, and its moment, in place of the guides. */
    val handDemo: HandDemo? = null,
    val handFrame: HandFrame? = null,
) {
    fun draw(
        canvas: Canvas, shapes: PartyCanvas, x: Float, y: Float, scale: Float, phase: Float,
        status: LimbMatchStatus? = null, color: Int = Studio.FIGURE, arrows: Boolean = true,
    ) {
        from.drawBlend(canvas, shapes, to, blend, x, y, scale, color, status, phase, clip, clipCycles, muscles, yaw, arrows)
    }

    /** A separate stage with its own bounds. Never tint the upcoming move with the current player's errors. */
    fun preview(
        canvas: Canvas, shapes: PartyCanvas, cx: Float, top: Float, width: Float, height: Float,
        phase: Float, color: Int = Studio.FIGURE,
    ) {
        val left = cx - width / 2f
        val right = cx + width / 2f
        val bottom = top + height
        canvas.withClip(left, top, right, bottom) {
            if (handDemo != null && handFrame != null && DemoFigure.showsHands) {
                DemoFigure.drawHandDemo(this, handDemo, handFrame.guide, left, top, right, bottom)
            } else if (hands != null && DemoFigure.showsHands) {
                from.lerp(to, blend).drawHands(this, hands, blend, left, top, right, bottom, color, pulsePhase = phase, muscles = muscles)
            } else {
                val standing = DemoFigure.standingHeight
                val drop = DemoFigure.floorDrop
                val floor = bottom - height * SessionHud.STAGE_FLOOR_INSET
                val scale = if (standing != null) {
                    (floor - top - height * SessionHud.STAGE_TOP_INSET) / (standing * SessionHud.OVERHEAD_REACH)
                } else height / 4.5f
                val cy = if (drop == null) top + height / 2f else floor - drop * scale
                draw(this, shapes, cx, cy, scale, phase, color = color, arrows = false)
            }
        }
    }
}

/** Transfer weight through two feet before lifting the other leg. Keep scoring keys unchanged. */
private fun MoveDemo.through(stance: PoseGuide): MoveDemo {
    val t = if (blend < 0.5f) blend * 2f else (1f - blend) * 2f
    val progress = t * (2f - t)
    return if (blend < 0.5f) copy(to = stance, blend = progress)
    else copy(from = stance, blend = 1f - progress)
}

internal fun PoseGuide.withSupport(support: BodyMotion) = copy(
    leftLeg = support.left.project(leftLeg.start), rightLeg = support.right.project(rightLeg.start), motion = support,
)

private fun MoveDemo.sampled(guide: PoseGuide): MoveDemo {
    val frame = guide.withSupport(requireNotNull(guide.motion))
    return copy(from = frame, to = frame, blend = 0f)
}

// Centre the original pause on the knee peak, keeping the alternating captions in sync.
private fun phase(ms: Long, duration: Long, hold: Long) = (ms - hold / 2).mod(duration) / duration.toFloat()

internal fun MorningExercise.demoAt(ms: Long, holdMs: Long): MoveDemo {
    val (from, to, t) = if (trackingKind == ExerciseTrackingKind.HOLD_STRETCH || guideA == guideB) {
        Triple(guideA, guideA, 0f)
    } else {
        DemoCycle.at(ms, tempoMs, holdMs).along(guideA, guideB)
    }
    val demo = MoveDemo(title, from, to, t, ExerciseMusclesLibrary.forWorkout(this), demoClip, ms / (tempoMs * 2f))
    val cycle = phase(ms, 2 * (tempoMs + holdMs), holdMs)
    return when (this) {
        MorningExercise.WARMUP_MARCH -> demo.sampled(Stride.MARCH.pose(guideA, cycle))
        MorningExercise.HIGH_KNEES -> demo.sampled(Stride.HIGH_KNEES.pose(guideA, cycle))
        MorningExercise.LUNGES -> {
            val support = splitSquat(if (from === guideA) t else 1f - t)
            demo.copy(from = from.withSupport(support), to = to.withSupport(support), yaw = -32f)
        }
        MorningExercise.SIDE_KICKS -> demo.through(CircuitPoses.GUARD)
        MorningExercise.CROSS_CRUNCH -> demo.through(CircuitPoses.STAND_HANDS_HEAD)
        MorningExercise.SHADOW_BOXING -> demo.through(CircuitPoses.GUARD.copy(leftLeg = guideA.leftLeg, rightLeg = guideA.rightLeg))
        else -> demo
    }
}

/** [handHoldMs] is how long a hand move's pushes and pulls are held. */
internal fun DeskExercise.demoAt(ms: Long, handHoldMs: Long): MoveDemo {
    HandDemos.of(this, handHoldMs)?.let { demo ->
        val frame = demo.loopAt(ms)
        return MoveDemo(title, frame.guide, frame.guide, 0f, ExerciseMusclesLibrary.forDesk(this), hands = closeUp, handDemo = demo, handFrame = frame)
    }
    val frame = if (guideA == guideB) DemoFrame(0f) else DemoCycle.at(ms, tempoMs)
    // Keep the original direction for the close-up's yaw and the solved finger contacts.
    val (from, to, t) = if (closeUp != null) Triple(guideA, guideB, frame.blend) else frame.along(guideA, guideB)
    val demo = MoveDemo(title, from, to, t, ExerciseMusclesLibrary.forDesk(this), hands = closeUp)
    if (this != DeskExercise.HIP_FLEXOR_MARCH) return demo
    val hold = DemoCycle.POSE_HOLD_MS
    return demo.sampled(Stride.MARCH.pose(guideA, phase(ms, 2 * (tempoMs + hold), hold)))
}

internal fun CircuitMove.demoAt(ms: Long): MoveDemo {
    val frame = KeyCycle.at(this, ms)
    val demo = MoveDemo(
        title, keys[frame.from].guide, keys[frame.to].guide, frame.blend,
        ExerciseMusclesLibrary.forCircuit(this), demoClip, ms / cycleMs.toFloat(),
    )
    val cycle = phase(ms, cycleMs, holdMsAt(0))
    val start = keys.first().guide
    return when (this) {
        CircuitMove.BURPEE, CircuitMove.SLOW_BURPEE -> demo.burpee()
        CircuitMove.JUMP_ROPE -> demo.sampled(ropePose(cycle))
        CircuitMove.JOG -> demo.sampled(Stride.JOG.pose(start, cycle))
        CircuitMove.RUN -> demo.sampled(Stride.RUN.pose(start, cycle))
        CircuitMove.MARCH -> demo.sampled(Stride.MARCH.pose(start, cycle))
        CircuitMove.A_SKIP -> demo.sampled(Stride.SKIP.pose(start, cycle))
        CircuitMove.ARM_WALK -> demo.armWalk()
        CircuitMove.HAMSTRING_CURLS, CircuitMove.HAMSTRING_PUNCHES -> demo.heelCurl(cycle, this == CircuitMove.HAMSTRING_PUNCHES)
        CircuitMove.FRONT_KICK_TOE_TOUCH,
        CircuitMove.STRAIGHT_PUNCHES, CircuitMove.POWER_PUNCHES -> demo.through(CircuitPoses.GUARD)
        else -> demo
    }
}

// A yoga hold breathes in the target pose. Showing another pose here would cue the wrong movement.
internal fun YogaPose.demo() = MoveDemo(title, guide, guide, 0f, ExerciseMusclesLibrary.forYoga(this))
