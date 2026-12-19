package com.activetrainer.game.motion

import com.activetrainer.i18n.tr
import kotlin.math.PI
import kotlin.math.cos

/** Where a two-pose demonstration is: [blend] from the first pose (0) to the second (1). */
internal data class DemoFrame(val blend: Float) {
    /** The step to caption: the pose the figure is nearer to, so the words always match what it shows. */
    val secondStep: Boolean get() = blend >= 0.5f
}

/**
 * The demonstration's rhythm: it rests on the first pose, moves smoothly to the second, rests there, then moves back.
 * The rests let each end position read clearly before the next move starts.
 */
internal object DemoCycle {
    /** How long the demonstration rests on each end pose. */
    const val POSE_HOLD_MS = 600L
    private const val MIN_MOVE_MS = 250L

    /** The frame [elapsedMs] into the exercise, when one move between the poses takes [moveMs]. */
    fun at(elapsedMs: Long, moveMs: Long, holdMs: Long = POSE_HOLD_MS): DemoFrame {
        val move = moveMs.coerceAtLeast(MIN_MOVE_MS)
        val t = elapsedMs.mod(2L * (move + holdMs))
        return DemoFrame(
            when {
                t < holdMs -> 0f
                t < holdMs + move -> ease((t - holdMs).toFloat() / move)
                t < 2L * holdMs + move -> 1f
                else -> 1f - ease((t - 2L * holdMs - move).toFloat() / move)
            },
        )
    }

    private fun ease(x: Float) = ((1f - cos(x * PI.toFloat())) / 2f).coerceIn(0f, 1f)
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
