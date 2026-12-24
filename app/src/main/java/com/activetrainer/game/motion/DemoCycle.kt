package com.activetrainer.game.motion

import com.activetrainer.i18n.tr
import kotlin.math.PI
import kotlin.math.cos

/**
 * Where a two-pose demonstration is: [blend] from the first pose (0) to the second (1), and whether it is
 * [returning] from the second to the first.
 */
internal data class DemoFrame(val blend: Float, val returning: Boolean = false) {
    /** The step to caption: the pose the figure is nearer to, so the words always match what it shows. */
    val secondStep: Boolean get() = blend >= 0.5f

    /**
     * The poses in the order the figure is moving between them, and how far along that move it is. The 3D figure
     * lets its hands and feet trail its trunk, so it needs to know which pose it is leaving.
     */
    fun <T> along(first: T, second: T): Triple<T, T, Float> =
        if (returning) Triple(second, first, 1f - blend) else Triple(first, second, blend)
}

/**
 * The demonstration's rhythm: it rests on the first pose, moves smoothly to the second, rests there, then moves back.
 * The rests let each end position read clearly before the next move starts.
 */
internal object DemoCycle {
    /** How long the demonstration rests on each end pose. */
    const val POSE_HOLD_MS = 600L
    private const val MIN_MOVE_MS = 250L

    /** The frame [elapsedMs] into the exercise, when one move between the poses takes [moveMs]; it rests [endHoldMs] on the second. */
    fun at(elapsedMs: Long, moveMs: Long, holdMs: Long = POSE_HOLD_MS, endHoldMs: Long = holdMs): DemoFrame {
        val move = moveMs.coerceAtLeast(MIN_MOVE_MS)
        val t = elapsedMs.mod(2L * move + holdMs + endHoldMs)
        return when {
            t < holdMs -> DemoFrame(0f)
            t < holdMs + move -> DemoFrame(ease((t - holdMs).toFloat() / move))
            t < holdMs + move + endHoldMs -> DemoFrame(1f)
            else -> DemoFrame(1f - ease((t - holdMs - move - endHoldMs).toFloat() / move), returning = true)
        }
    }

    // Smooth quintic athletic S-curve (zero jerk at start/peak for fluid, non-robotic movement).
    private fun ease(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return (t * t * t * (t * (t * 6f - 15f) + 10f)).coerceIn(0f, 1f)
    }
}

/**
 * What to do in each pose of a move, in a few words, shown under the demonstration in step with it. A still hold has
 * only a first step.
 */
internal class MoveSteps(
    private val enFirst: String,
    private val faFirst: String,
    private val enSecond: String? = null,
    private val faSecond: String? = null,
) {
    val count: Int get() = if (enSecond == null) 1 else 2

    /** The caption for the step the demonstration shows. */
    fun caption(secondStep: Boolean): String =
        if (secondStep && enSecond != null) tr(enSecond, faSecond ?: enSecond) else tr(enFirst, faFirst)
}
