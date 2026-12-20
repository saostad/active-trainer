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
) {
    fun draw(
        canvas: Canvas, shapes: PartyCanvas, x: Float, y: Float, scale: Float, phase: Float,
        status: LimbMatchStatus? = null, color: Int = Studio.FIGURE,
    ) {
        from.drawBlend(canvas, shapes, to, blend, x, y, scale, color, status, phase, clip, clipCycles, muscles)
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
            if (hands != null && DemoFigure.showsHands) {
                from.lerp(to, blend).drawHands(this, hands, blend, left, top, right, bottom, color, pulsePhase = phase, muscles = muscles)
            } else {
                val standing = DemoFigure.standingHeight
                val drop = DemoFigure.floorDrop
                val floor = bottom - height * SessionHud.STAGE_FLOOR_INSET
                val scale = if (standing != null) {
                    (floor - top - height * SessionHud.STAGE_TOP_INSET) / (standing * SessionHud.OVERHEAD_REACH)
                } else height / 4.5f
                val cy = if (drop == null) top + height / 2f else floor - drop * scale
                draw(this, shapes, cx, cy, scale, phase, color = color)
            }
        }
    }
}

internal fun MorningExercise.demoAt(ms: Long, holdMs: Long): MoveDemo {
    val (from, to, t) = if (trackingKind == ExerciseTrackingKind.HOLD_STRETCH || guideA == guideB) {
        Triple(guideA, guideA, 0f)
    } else {
        DemoCycle.at(ms, tempoMs, holdMs).along(guideA, guideB)
    }
    return MoveDemo(title, from, to, t, ExerciseMusclesLibrary.forWorkout(this), demoClip, ms / (tempoMs * 2f))
}

internal fun DeskExercise.demoAt(ms: Long): MoveDemo {
    val frame = if (guideA == guideB) DemoFrame(0f) else DemoCycle.at(ms, tempoMs)
    // Keep the original direction for the close-up's yaw and the solved finger contacts.
    val (from, to, t) = if (closeUp != null) Triple(guideA, guideB, frame.blend) else frame.along(guideA, guideB)
    return MoveDemo(title, from, to, t, ExerciseMusclesLibrary.forDesk(this), hands = closeUp)
}

internal fun CircuitMove.demoAt(ms: Long): MoveDemo {
    val frame = KeyCycle.at(this, ms)
    return MoveDemo(
        title, keys[frame.from].guide, keys[frame.to].guide, frame.blend,
        ExerciseMusclesLibrary.forCircuit(this), demoClip, ms / cycleMs.toFloat(),
    )
}

// A yoga hold breathes in the target pose. Showing another pose here would cue the wrong movement.
internal fun YogaPose.demo() = MoveDemo(title, guide, guide, 0f, ExerciseMusclesLibrary.forYoga(this))
