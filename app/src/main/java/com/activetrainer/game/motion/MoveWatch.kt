package com.activetrainer.game.motion

import kotlin.math.abs

/**
 * Watches one person for what the rep counter never says: standing still, moving without a single rep counting, and
 * rushing.
 */
internal class MoveWatch {
    private var shape: BodyShape? = null
    private var hips: Point? = null
    private var stillMs = 0L
    private var sinceRepMs = 0L
    private var sinceCountedMs = 0L
    private var counted = false
    private var hurried = 0
    private var fault: SpokenFault? = null
    private var faultMs = 0L

    /** How far the limbs have gone since the last rep, or in this stretch of a timed move. */
    private val travel = LimbTravel()
    private var travelMs = 0L
    private var lowHips = Float.POSITIVE_INFINITY
    private var highHips = Float.NEGATIVE_INFINITY

    /** The last rep, or stretch of a timed move, was done without the limbs that make it. */
    private var slack: SpokenFault? = null

    /** Where across the picture the person stands. */
    var x: Float? = null
        private set

    fun reset() {
        shape = null
        hips = null
        stillMs = 0L
        sinceRepMs = 0L
        sinceCountedMs = 0L
        counted = false
        hurried = 0
        fault = null
        faultMs = 0L
        slack = null
        startTravel()
    }

    private fun startTravel() {
        travel.reset()
        travelMs = 0L
        lowHips = Float.POSITIVE_INFINITY
        highHips = Float.NEGATIVE_INFINITY
    }

    fun see(pose: MotionPose?) {
        if (pose != null) x = pose.hipCenter.x
    }

    /**
     * One frame of a repeated move. [arrived] is true when the counter counted a rep, or a timed move is being done.
     * Returns true when the person has kept moving for too long without that.
     */
    fun observe(dtMs: Long, pose: MotionPose?, pace: RepPace, config: FormCheckConfig, arrived: Boolean): Boolean {
        faultMs = (faultMs - dtMs).coerceAtLeast(0L)
        if (faultMs == 0L) fault = null
        sinceCountedMs += dtMs
        if (pose == null || !inView(pose, pace)) {
            // What the camera missed is not held against anyone.
            stillMs = 0L
            sinceRepMs = 0L
            counted = false
            startTravel()
            return false
        }
        follow(dtMs, pose)
        travel.add(BodyShape.of(pose, pose.torsoHeight))
        travelMs += dtMs
        if (arrived) {
            sinceRepMs = 0L
            if (fault?.kind != FormFault.SLOWER) fault = null
            return false
        }
        sinceRepMs += dtMs
        if (!pace.visible) return false
        if (stillMs >= config.idleMs) {
            say(FormFault.KEEP_MOVING)
            return false
        }
        if (sinceRepMs < maxOf(config.missedRepMs, pace.repMs * SLOWEST) || stillMs > MOVING_MS) return false
        sinceRepMs = 0L
        return true
    }

    /**
     * One frame of a move that is timed rather than counted: whether the limbs that make the move, or the whole body in
     * a small one, keep going.
     */
    fun observeTimed(dtMs: Long, pose: MotionPose?, pace: RepPace, config: FormCheckConfig) {
        if (pose == null || travelMs == 0L) return
        val hips = pose.hipCenter.y / pose.torsoHeight
        lowHips = minOf(lowHips, hips)
        highHips = maxOf(highHips, hips)
        if (travelMs < maxOf(config.idleMs, pace.repMs * 2)) return
        slack = (if (pace.bobs && highHips - lowHips < BOB) FormFault.KEEP_MOVING else idleLimbs(pace))?.let(::SpokenFault)
        startTravel()
    }

    /** At the end of a rep, or of moving without one: true when the arms or the legs hardly took part in it. */
    fun lazy(pace: RepPace): Boolean {
        // Quick reps follow each other too closely to tell them apart, so a few are taken together.
        if (travelMs < maxOf(pace.repMs * MOST_OF_REP, SHORTEST_LOOK_MS)) return slack != null
        slack = idleLimbs(pace)?.let(::SpokenFault)
        startTravel()
        return slack != null
    }

    /** The time is not being spent on the move. */
    val slacking: Boolean get() = slack != null || fault?.kind == FormFault.KEEP_MOVING

    private fun idleLimbs(pace: RepPace): String? = when {
        travel.of(BodyShape.LEGS) < pace.legs * TAKES_PART -> FormFault.USE_LEGS
        travel.of(BodyShape.ARMS) < pace.arms * TAKES_PART -> FormFault.USE_ARMS
        else -> null
    }

    /** A rep counted: notes one that was rushed, though one alone may be a slip. */
    fun repCounted(pace: RepPace, config: FormCheckConfig) {
        val quick = counted && pace.controlled && sinceCountedMs < pace.repMs * config.fastestRep
        hurried = if (quick) hurried + 1 else 0
        counted = true
        sinceCountedMs = 0L
        if (hurried < HURRIED_REPS) return
        hurried = 0
        say(FormFault.SLOWER)
    }

    fun say(kind: String) {
        if (fault?.kind != kind) fault = SpokenFault(kind)
        faultMs = SAY_MS
    }

    /** What to tell the person now, if anything. */
    val saying: SpokenFault? get() = fault ?: slack

    private fun inView(pose: MotionPose, pace: RepPace): Boolean {
        val arms = pose.left.hand != null && pose.right.hand != null && pose.left.elbow != null && pose.right.elbow != null
        return arms && (!pace.usesLegs || pose.hasFullBody)
    }

    /** Time since the body last changed shape or place. */
    private fun follow(dtMs: Long, pose: MotionPose) {
        val now = BodyShape.of(pose, pose.torsoHeight)
        val from = shape
        val at = hips
        val room = pose.torsoHeight * MOVED_SHARE
        val moved = from == null || at == null || abs(pose.hipCenter.x - at.x) > room || abs(pose.hipCenter.y - at.y) > room ||
            (0 until BodyShape.SEGMENTS).any { BodyShape.squared(now, from, it..it).first > CHANGED * CHANGED }
        if (moved) {
            shape = now
            hips = pose.hipCenter
            stillMs = 0L
        } else {
            stillMs += dtMs
        }
    }

    private companion object {
        /** Even someone much slower than the demonstration has done a rep in this many of its reps' time. */
        const val SLOWEST = 3L

        const val MOVING_MS = 1_500L
        const val MOVED_SHARE = 0.10f
        const val CHANGED = 0.22f
        const val HURRIED_REPS = 2

        /** A limb that goes less than this share of the way it does in the demonstration is not taking part. */
        const val TAKES_PART = 0.45f

        const val MOST_OF_REP = 0.7f
        const val SHORTEST_LOOK_MS = 1_200f

        /** How far the hips go up and down in even the smallest bounce, in trunk lengths. */
        const val BOB = 0.04f

        /** How long a remark stays true after it was noticed. */
        const val SAY_MS = 2_500L
    }
}
