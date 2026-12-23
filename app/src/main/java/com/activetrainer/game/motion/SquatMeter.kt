package com.activetrainer.game.motion

import kotlin.math.abs
import kotlin.math.exp

/**
 * Tells a squat from standing by how far the hips and shoulders have come down from where this person stands.
 *
 * Fixed limits on thigh length against trunk length do not work from every side: facing the camera with the feet
 * apart, a person standing tall already reads like a half squat, and leaning toward the camera hides the depth of a
 * real one. So the person's own standing height is learned and followed, and only the way down from it counts.
 * Bending forward brings the shoulders down but not the hips, and walking to or from the camera moves the feet as
 * well, so neither reads as a squat.
 */
internal class SquatMeter(
    /** How far down counts, as a share of standing height (hips over their height above the feet, shoulders likewise). */
    private val depth: Float,
) {
    enum class Level {
        STANDING, BETWEEN, LOW,

        /** The standing height was learned again from here, so what was seen before no longer says anything. */
        RELEARNED,
    }

    /** Where things are in the picture, top down; the two feet as the one higher up in it and the one lower down. */
    private class Heights(val shoulder: Float, val hip: Float, val farFoot: Float, val nearFoot: Float) {
        val ankle: Float get() = (farFoot + nearFoot) / 2f

        fun toward(o: Heights, share: Float) = Heights(
            shoulder + (o.shoulder - shoulder) * share, hip + (o.hip - hip) * share,
            farFoot + (o.farFoot - farFoot) * share, nearFoot + (o.nearFoot - nearFoot) * share,
        )
    }

    private var standing: Heights? = null
    private var stillAt: Heights? = null
    private var stillMs = 0L

    /** The furthest down since last standing. */
    private var deepest = 0f

    fun reset() {
        standing = null
        stillAt = null
        stillMs = 0L
        deepest = 0f
    }

    fun update(dtMs: Long, pose: MotionPose): Level {
        val now = heights(pose)
        val from = standing ?: now.also { standing = it }

        val hips = drop(from.hip, now.hip, from.ankle, now.ankle, pose.torsoHeight)
        val shoulders = drop(from.shoulder, now.shoulder, from.ankle, now.ankle, pose.torsoHeight)
        val still = heldStill(dtMs, now, from)
        val more = maxOf(hips, shoulders)
        deepest = maxOf(deepest, more)
        // Quick squats rarely come all the way up, so after a deep one most of the way will do.
        val up = maxOf(depth * STAND_SHARE, minOf(deepest * RISEN_SHARE, depth * NOT_LOW_SHARE))
        if (more <= up) {
            deepest = 0f
            // Taller than before is the better measure of standing; small dips only follow a person who shifts about.
            val pace = if (hips < 0f || shoulders < 0f) RISE_MS else FOLLOW_MS
            standing = from.toward(now, 1f - exp(-dtMs / pace))
            return Level.STANDING
        }
        if (still) {
            standing = now
            deepest = 0f
            return Level.RELEARNED
        }
        return if (more >= depth && minOf(hips, shoulders) >= depth * BOTH_SHARE) Level.LOW else Level.BETWEEN
    }

    /**
     * How far a point has come down, as a share of its standing height above the feet. It must have come down both in
     * the picture and toward the feet as they are now; stepping back or forward does only one of the two. A height is
     * never under one trunk, so someone still lying down reads as neither.
     */
    private fun drop(stood: Float, now: Float, stoodAnkle: Float, ankle: Float, torso: Float): Float {
        val height = (stoodAnkle - stood).coerceAtLeast(torso.coerceAtLeast(1f))
        return minOf((now - stood) / height, (height - (ankle - now)) / height)
    }

    /** Staying put for long. Below standing height, that means the height was learned wrong, as when the person moved. */
    private fun heldStill(dtMs: Long, now: Heights, from: Heights): Boolean {
        val at = stillAt
        val room = (from.ankle - from.hip) * STILL_SHARE
        if (at == null || abs(now.hip - at.hip) > room || abs(now.shoulder - at.shoulder) > room) {
            stillAt = now
            stillMs = 0L
            return false
        }
        stillMs += dtMs
        return stillMs >= if (moved(now, from)) MOVED_MS else RELEARN_MS
    }

    /** Both feet are higher up in the picture than before, or both lower: the person walked. In a lunge one stays. */
    private fun moved(now: Heights, from: Heights): Boolean {
        val far = now.farFoot - from.farFoot
        val near = now.nearFoot - from.nearFoot
        return far * near > 0f && minOf(abs(far), abs(near)) > (from.ankle - from.shoulder) * STEP_SHARE
    }

    private fun heights(pose: MotionPose): Heights {
        val left = pose.leftLeg?.ankle?.y
        val right = pose.rightLeg?.ankle?.y
        val shoulder = pose.shoulderCenter.y
        val hip = pose.hipCenter.y
        if (left != null && right != null) return Heights(shoulder, hip, minOf(left, right), maxOf(left, right))
        // One foot alone says little, as in a lunge: the feet are taken to be where they were.
        val known = standing
        return Heights(shoulder, hip, known?.farFoot ?: feetBelow(pose), known?.nearFoot ?: feetBelow(pose))
    }

    /** Where the feet should be when they are out of view: a shin is about as long as a thigh. */
    private fun feetBelow(pose: MotionPose): Float {
        val hip = pose.hipCenter.y
        val knees = listOfNotNull(pose.leftLeg?.knee?.y, pose.rightLeg?.knee?.y)
        val leg = if (knees.isEmpty()) 0f else 2f * (knees.average().toFloat() - hip)
        return hip + maxOf(leg, pose.torsoHeight * MIN_LEG)
    }

    private companion object {
        /** Up again once less than this share of the counted depth remains. */
        const val STAND_SHARE = 0.55f

        /** Or once no more than this share of the squat just done remains, still clearly short of the counted depth. */
        const val RISEN_SHARE = 0.4f
        const val NOT_LOW_SHARE = 0.9f

        /** The smaller of the two drops must reach this share, so a bow does not count. */
        const val BOTH_SHARE = 0.5f

        const val RISE_MS = 200f
        const val FOLLOW_MS = 2_500f
        const val STILL_SHARE = 0.05f
        const val RELEARN_MS = 6_000L
        const val MOVED_MS = 600L
        const val STEP_SHARE = 0.04f

        /** Legs are never shorter than this many trunk lengths. */
        const val MIN_LEG = 1.4f
    }
}
