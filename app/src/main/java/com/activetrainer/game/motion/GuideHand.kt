package com.activetrainer.game.motion

import com.activetrainer.game.figure.Vec3
import kotlin.math.cos
import kotlin.math.sin

/**
 * How the demo figure holds one hand. Only the 3D figure shows it; the flat figure has no fingers.
 *
 * [knuckles] bends the fingers where they join the hand and [joints] bends them along their length, each from 0,
 * straight, to 1, fully bent: a fist bends both, a hook fist only the joints, a tabletop only the knuckles. The
 * thumb folds with the two unless [thumb] sets its own fold, from 0 at rest to 1 across the palm; below 0 it opens
 * away from the palm, out to the side of the hand. [spread] runs from 0, fingers together, to 1, spread wide.
 *
 * [bend] is the wrist bend in degrees: positive bends the hand back, fingers toward the back of the hand, as when
 * pushing a palm away; negative folds it toward the palm. [tilt] bends the wrist sideways in degrees, in the palm's
 * plane: positive swings the fingers toward the thumb side, negative toward the little finger. [palm] is the way the
 * palm faces before the wrist bends, in the figure's space (x to the screen's right, y up, z toward the viewer); the
 * forearm turns to match it. Null keeps the arm's own turn.
 */
internal data class GuideHand(
    val knuckles: Float = 0f,
    val joints: Float = 0f,
    val spread: Float = 0f,
    val bend: Float = 0f,
    val palm: Vec3? = null,
    val tilt: Float = 0f,
    val thumb: Float? = null,
) {
    fun mirrored() = copy(palm = palm?.let { Vec3(-it.x, it.y, it.z) })

    /** Blends toward [to]. A palm direction blends only when both hands have one. */
    fun lerp(to: GuideHand, t: Float) = GuideHand(
        knuckles = knuckles + (to.knuckles - knuckles) * t,
        joints = joints + (to.joints - joints) * t,
        spread = spread + (to.spread - spread) * t,
        bend = bend + (to.bend - bend) * t,
        palm = if (palm != null && to.palm != null) palm + (to.palm - palm) * t else if (t < 0.5f) palm else to.palm,
        tilt = tilt + (to.tilt - tilt) * t,
        thumb = if (thumb == null && to.thumb == null) null else thumbFold + (to.thumbFold - thumbFold) * t,
    )

    /** How far the thumb folds: its own setting, or with the fingers. */
    val thumbFold: Float get() = thumb ?: ((knuckles + joints) / 2f)

    /** Turns the palm direction with the trunk; [degrees] as in [PoseGuide.leaning] (positive leans to the screen's right). */
    fun leaning(degrees: Float): GuideHand {
        val p = palm ?: return this
        // The screen's y points down and the figure's up, so a clockwise lean on screen turns the figure the other way.
        val rad = Math.toRadians(-degrees.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        return copy(palm = Vec3(p.x * c - p.y * s, p.x * s + p.y * c, p.z))
    }

    /** The bend at the knuckles in degrees, as the 3D figure shows it and the finger check measures it. */
    val knuckleDegrees: Float get() = knuckles * KNUCKLE_DEGREES

    companion object {
        /** Degrees a finger folds at its knuckle when [knuckles] is 1. */
        const val KNUCKLE_DEGREES = 78f

        /** Degrees a finger folds at its middle and end joints when [joints] is 1: with the knuckle, past 180° in a fist. */
        val JOINT_DEGREES = floatArrayOf(96f, 62f)

        /** Palm facing the floor, for a hand that continues the arm. */
        val DOWN = Vec3(0f, -1f, 0f)

        /** Palm facing the viewer. */
        val FRONT = Vec3(0f, 0f, 1f)

        /** Palm facing the screen's right, toward the body for the screen-left hand. */
        val SCREEN_RIGHT = Vec3(1f, 0f, 0f)

        /** Palm facing the ceiling. */
        val UP = Vec3(0f, 1f, 0f)

        /** Fingers loose and a little curled, as a hand rests. */
        val RELAXED = GuideHand(knuckles = 0.2f, joints = 0.25f, spread = 0.1f)

        val FIST = GuideHand(knuckles = 1f, joints = 1f)

        /** Knuckles straight, fingers folded down to touch the palm's top. */
        val HOOK = GuideHand(joints = 1f)
    }
}
