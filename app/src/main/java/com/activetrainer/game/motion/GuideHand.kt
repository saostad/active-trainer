package com.activetrainer.game.motion

import com.activetrainer.game.figure.Vec3
import kotlin.math.cos
import kotlin.math.sin

/** What each finger's bend adds to its hand's, in the units of [GuideHand.knuckles]. */
internal data class FingerCurls(val index: Float, val middle: Float, val ring: Float, val little: Float) {
    fun lerp(to: FingerCurls, t: Float) = if (this === to) this else FingerCurls(
        index + (to.index - index) * t,
        middle + (to.middle - middle) * t,
        ring + (to.ring - ring) * t,
        little + (to.little - little) * t,
    )

    operator fun plus(o: FingerCurls) = FingerCurls(index + o.index, middle + o.middle, ring + o.ring, little + o.little)

    operator fun times(s: Float) = FingerCurls(index * s, middle * s, ring * s, little * s)

    operator fun get(finger: Int) = when (finger) {
        0 -> index
        1 -> middle
        2 -> ring
        else -> little
    }

    companion object {
        val EVEN = FingerCurls(0f, 0f, 0f, 0f)
    }
}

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
 *
 * [each] bends single fingers a little more or less than the rest, so fingertips of different lengths can all meet the
 * other hand or a table, and fingers need not close in step. [thumbLift] swings the thumb
 * toward the way the palm faces, in degrees, so it can meet the other hand's thumb; negative swings it back, level with a
 * palm that lies flat.
 */
internal data class GuideHand(
    val knuckles: Float = 0f,
    val joints: Float = 0f,
    val spread: Float = 0f,
    val bend: Float = 0f,
    val palm: Vec3? = null,
    val tilt: Float = 0f,
    val thumb: Float? = null,
    val each: FingerCurls = FingerCurls.EVEN,
    val thumbLift: Float = 0f,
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
        each = each.lerp(to.each, t),
        thumbLift = thumbLift + (to.thumbLift - thumbLift) * t,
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

    /** The whole finger's bend in degrees, knuckle to tip. */
    val curlDegrees: Float get() = knuckleDegrees + joints * JOINT_DEGREES.sum()

    companion object {
        /** Degrees a finger folds at its knuckle when [knuckles] is 1. */
        const val KNUCKLE_DEGREES = 78f

        /** Degrees a finger folds at its middle and end joints when [joints] is 1: with the knuckle, past 180° in a fist. */
        val JOINT_DEGREES = floatArrayOf(96f, 62f)

        /** Palm facing away from the viewer (toward the back). */
        val BACK = Vec3(0f, 0f, -1f)

        /** Palm facing the floor, for a hand that continues the arm. */
        val DOWN = Vec3(0f, -1f, 0f)

        /** Palm facing the viewer. */
        val FRONT = Vec3(0f, 0f, 1f)

        /** Palm facing the screen's right, toward the body for the screen-left hand. */
        val SCREEN_RIGHT = Vec3(1f, 0f, 0f)

        /** Palm facing the screen's left, away from the body for the screen-left hand. */
        val SCREEN_LEFT = Vec3(-1f, 0f, 0f)

        /** Palm facing the ceiling. */
        val UP = Vec3(0f, 1f, 0f)

        /**
         * Fingers loose and a little curled, as a hand rests: the little finger the most and the index the least, as far
         * as the "Rest" motion of Handcraft (MIT, github.com/kevintngo/handcraft) bends them.
         */
        val RELAXED = GuideHand(knuckles = 0.21f, joints = 0.24f, spread = 0.1f, each = FingerCurls(-0.07f, -0.02f, 0.03f, 0.07f))

        /** Relaxed hanging hand with palm facing inward toward the body. */
        val RELAXED_IN = RELAXED.copy(palm = SCREEN_RIGHT)

        /** Gently open flat hand with fingers together, as in yoga poses and stretches. */
        val OPEN = GuideHand(knuckles = 0.06f, joints = 0.08f, spread = 0.08f, each = FingerCurls(-0.04f, -0.01f, 0.02f, 0.04f))

        val FIST = GuideHand(knuckles = 1f, joints = 1f)

        /** Closed fist with palm facing inward (running, jump rope, rows, overhead press rack). */
        val FIST_IN = FIST.copy(palm = SCREEN_RIGHT)

        /** Closed fist with knuckles up / palm facing down (horizontal boxing punch). */
        val FIST_DOWN = FIST.copy(palm = DOWN)

        /** Closed fist with palm facing the viewer (overhead press / front guard). */
        val FIST_FRONT = FIST.copy(palm = FRONT)

        /** Swings the thumb, which hangs below a loose hand's palm, up beside it, so the palm and not the thumb is on the floor. */
        private const val PLANTED_THUMB = -34f

        /** Hand planted flat on the floor beneath the shoulder (plank, tabletop, crouch), fingers pointing forward. */
        val FLOOR_PALM = GuideHand(knuckles = 0.04f, joints = 0.05f, spread = 0.22f, bend = 84f, palm = BACK, thumb = 0f, thumbLift = PLANTED_THUMB)

        /** Hand propped flat on the floor behind the hips (long sitting in Knee Care), fingers pointing back. */
        val PROP_PALM = GuideHand(knuckles = 0.05f, joints = 0.06f, spread = 0.18f, bend = 76f, palm = FRONT, thumb = 0f, thumbLift = PLANTED_THUMB)

        /** Hand resting flat on the floor beside the hips when lying on the back (bridges, crunches). */
        val MAT_DOWN = GuideHand(knuckles = 0.08f, joints = 0.10f, spread = 0.10f, palm = DOWN, thumb = 0f, thumbLift = PLANTED_THUMB)

        /** The same with the forearm sloping down to the mat from a shoulder resting on it. */
        val MAT_FLAT = MAT_DOWN.copy(bend = 11f)

        /** Knuckles straight, fingers folded down to touch the palm's top. */
        val HOOK = GuideHand(joints = 1f)
    }
}

/** How one foot and its toes are posed on the 3D figure. */
internal enum class FootPose {
    /** Flat on the floor when the shin is near vertical; softly relaxed (slightly pointed) otherwise. */
    AUTO,

    /** Foot flat against the floor. */
    FLAT,

    /** Ankle plantarflexed (toes softly pointed along the shin: prone floor moves, tabletop, kicks). */
    POINTED,

    /** Ankle flexed with toes tucked under to bear weight on the balls of the feet (planks, lunges). */
    TUCKED_TOES,

    /** Heel lifted high onto the ball of the foot (calf raises). */
    TIPTOE,

    /** Flat on the floor with toes turned naturally outward (sumo squat, goddess, warrior). */
    TURNED_OUT,
}
