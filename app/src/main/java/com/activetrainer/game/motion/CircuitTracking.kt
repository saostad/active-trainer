package com.activetrainer.game.motion

import com.activetrainer.i18n.tr
import com.activetrainer.pose.FrameTransform
import com.activetrainer.pose.TrackedPlayer
import com.activetrainer.settings.AppSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sqrt

/** Where a move's demonstration is: [blend] of the way from key [from] to key [to]; resting on a key, both are it. */
internal data class KeyFrame(val from: Int, val to: Int, val blend: Float) {
    /** The key the demonstration is nearer to, whose caption it shows. */
    val shownKey: Int get() = if (blend < 0.5f) from else to
}

/** The demonstration's timeline: it rests on each key, then moves smoothly to the next, and from the last back to the first. */
internal object KeyCycle {
    private const val MIN_MOVE_MS = 120L

    fun at(move: CircuitMove, elapsedMs: Long): KeyFrame {
        val n = move.keys.size
        if (n <= 1) return KeyFrame(0, 0, 0f)
        val moveMs = move.moveMs.coerceAtLeast(MIN_MOVE_MS)
        val cycle = move.keys.indices.sumOf { move.holdMsAt(it) + moveMs }
        var t = elapsedMs.mod(cycle)
        for (i in 0 until n) {
            val hold = move.holdMsAt(i)
            if (t < hold) return KeyFrame(i, i, 0f)
            t -= hold
            if (t < moveMs) return KeyFrame(i, (i + 1) % n, ease(t.toFloat() / moveMs))
            t -= moveMs
        }
        return KeyFrame(0, 0, 0f)
    }

    fun guide(move: CircuitMove, frame: KeyFrame): PoseGuide {
        val from = move.keys[frame.from].guide
        return if (frame.from == frame.to) from else from.lerp(move.keys[frame.to].guide, frame.blend)
    }

    private fun ease(x: Float) = ((1f - cos(x * PI.toFloat())) / 2f).coerceIn(0f, 1f)
}

/**
 * A body's shape as nine segments: the trunk (hip centre to shoulder centre), then each upper arm, forearm, thigh and
 * shin. Each is a 2D vector over its full length in the demonstration figure, so a segment matching the figure's
 * direction and length reads (about) the same, and one pointing at the camera reads short in both. NaN marks a
 * segment the camera did not see.
 */
internal class BodyShape(private val v: FloatArray) {
    fun present(segment: Int) = !v[2 * segment].isNaN()

    val presentCount: Int get() = (0 until SEGMENTS).count(::present)

    fun x(segment: Int) = v[2 * segment]
    fun y(segment: Int) = v[2 * segment + 1]

    /** How much of its full length a segment shows: 1 flat to the camera, 0 pointing at it. */
    fun length(segment: Int) = hypot(x(segment), y(segment))

    /** The mirror image: x flipped and the two sides traded, as when the other side does the move. */
    fun mirrored() = BodyShape(FloatArray(DIMS) { i -> val src = MIRROR[i / 2]; if (i % 2 == 0) -v[2 * src] else v[2 * src + 1] })

    /** The same body with the arm labels, the leg labels, or both, traded: a side-on camera often cannot tell them apart. */
    fun swapped(arms: Boolean, legs: Boolean): BodyShape {
        if (!arms && !legs) return this
        return BodyShape(
            FloatArray(DIMS) { i ->
                val seg = i / 2
                val src = when {
                    arms && seg in ARMS -> SWAP_ARMS[seg]
                    legs && seg in LEGS -> SWAP_LEGS[seg]
                    else -> seg
                }
                v[2 * src + i % 2]
            },
        )
    }

    companion object {
        const val SEGMENTS = 9
        const val DIMS = SEGMENTS * 2
        const val TRUNK = 0
        val ARMS = 1..4
        val LEGS = 5..8

        /** Full lengths of the figure's segments, trunk = 1, in the order above. */
        private val NOMINAL = floatArrayOf(1f, 0.5f, 0.48f, 0.5f, 0.48f, 0.86f, 0.86f, 0.86f, 0.86f)
        private val MIRROR = intArrayOf(0, 3, 4, 1, 2, 7, 8, 5, 6)
        private val SWAP_ARMS = intArrayOf(0, 3, 4, 1, 2, 5, 6, 7, 8)
        private val SWAP_LEGS = intArrayOf(0, 1, 2, 3, 4, 7, 8, 5, 6)

        private fun build(segments: List<Pair<Point, Point>?>, scale: Float) = BodyShape(
            FloatArray(DIMS) { i ->
                val seg = i / 2
                val ends = segments[seg] ?: return@FloatArray Float.NaN
                val d = if (i % 2 == 0) ends.second.x - ends.first.x else ends.second.y - ends.first.y
                d / scale / NOMINAL[seg]
            },
        )

        fun of(guide: PoseGuide): BodyShape {
            val shoulders = Point((guide.leftArm.start.x + guide.rightArm.start.x) / 2f, (guide.leftArm.start.y + guide.rightArm.start.y) / 2f)
            val hips = Point((guide.leftLeg.start.x + guide.rightLeg.start.x) / 2f, (guide.leftLeg.start.y + guide.rightLeg.start.y) / 2f)
            fun limb(l: GuideLimb) = listOf(l.start to l.joint, l.joint to l.end)
            return build(listOf(hips to shoulders) + limb(guide.leftArm) + limb(guide.rightArm) + limb(guide.leftLeg) + limb(guide.rightLeg), 1f)
        }

        /** The shape of a tracked body, with [scale] canvas pixels to one trunk length. */
        fun of(pose: MotionPose, scale: Float): BodyShape {
            fun pair(a: Point?, b: Point?) = if (a != null && b != null) a to b else null
            return build(
                listOf(
                    pose.hipCenter to pose.shoulderCenter,
                    pair(pose.left.shoulder, pose.left.elbow), pair(pose.left.elbow, pose.left.hand),
                    pair(pose.right.shoulder, pose.right.elbow), pair(pose.right.elbow, pose.right.hand),
                    pair(pose.leftLeg?.hip, pose.leftLeg?.knee), pair(pose.leftLeg?.knee, pose.leftLeg?.ankle),
                    pair(pose.rightLeg?.hip, pose.rightLeg?.knee), pair(pose.rightLeg?.knee, pose.rightLeg?.ankle),
                ),
                scale.coerceAtLeast(1f),
            )
        }

        /** Squared distance between two shapes over [segments] the first one has, and how many it has. */
        fun squared(live: BodyShape, key: BodyShape, segments: IntRange = 0 until SEGMENTS): Pair<Float, Int> {
            var sum = 0f
            var n = 0
            for (s in segments) {
                if (!live.present(s) || !key.present(s)) continue
                val dx = live.x(s) - key.x(s)
                val dy = live.y(s) - key.y(s)
                sum += dx * dx + dy * dy
                n++
            }
            return sum to n
        }

        /** Root-mean-square distance per segment, over the segments seen; infinite when too few were seen. */
        fun rms(live: BodyShape, key: BodyShape): Float {
            val (sum, n) = squared(live, key)
            return if (n < MIN_SEGMENTS) Float.POSITIVE_INFINITY else sqrt(sum / n)
        }

        /** Distance between two complete shapes, over all segments: how far apart two demonstration keys are. */
        fun gap(a: BodyShape, b: BodyShape): Float = sqrt(squared(a, b).first)

        /** At least the trunk and four limb segments must be seen to judge a shape. */
        const val MIN_SEGMENTS = 5
    }
}

/** Reads a tracked body for [move]: floor moves keep the tracker's own side labels, standing ones sort them by screen side. */
internal fun TrackedPlayer.circuitPose(move: CircuitMove, transform: FrameTransform, visibility: Float): MotionPose? =
    if (move.onFloor) floorMotionPose(transform, visibility) else resilientMotionPose(transform, visibility) ?: floorMotionPose(transform, visibility)

/**
 * Counts one person's reps of a circuit move, or times a hold, by matching the body's shape against the move's keys.
 *
 * Once the body is near one key, the detector waits for it to travel to the next: it projects the body's shape onto
 * the line from the key it left to the key it heads for, and the key is reached once the body is most of the way
 * there (the rep band, wider with a more forgiving tolerance) without straying far from that line. Reaching a counted
 * key scores a rep. Either side may lead (the mirror image is tried too), and on the floor the arm and leg labels
 * may each be traded, since a side-on camera cannot tell near from far.
 *
 * A plain squat is counted by its depth instead ([SquatMeter]): people hold their arms every which way in one.
 */
internal class CircuitDetector(
    private var move: CircuitMove,
    squatDepth: Float = AppSettings().squatDepthPercent / 100f,
    /** The picture is a mirror, so a move for the right side has to be done on the picture's right. */
    private val strictSides: Boolean = false,
) {
    private val squat = SquatMeter(squatDepth)
    private var stood = false

    /** How far apart the feet were when standing, and the trunk's length then. */
    private var stance: Float? = null
    private var stoodTrunk = 1f
    private var keys: List<List<BodyShape>> = shapesOf(move)
    private var keysClose = closeKeys(keys[0], move.onFloor)
    /**
     * Where the body may be in the move: each a variant (0 as shown, 1 mirrored) and the key it last reached. Several
     * stay possible while the moves so far fit them all, as when a move starts from a position both sides share.
     */
    private var candidates: List<Pair<Int, Int>> = emptyList()
    private val primed: Boolean get() = candidates.isNotEmpty()
    private var sinceAdvanceMs = 0L

    /** Since the body last reached a key: a timed move runs while this stays short. */
    private var sinceReachMs = Long.MAX_VALUE / 2
    private var cooldownMs = 0L

    /** Since a rep on the wrong side, how much longer to say so. */
    private var wrongSideMs = 0L
    private val oneSided: Boolean get() = strictSides && move.oneSided

    /** Canvas pixels per trunk length, held while the trunk turns toward the camera (folding forward reads it short). */
    private var scale = 0f

    fun reset(next: CircuitMove) {
        move = next
        keys = shapesOf(next)
        keysClose = closeKeys(keys[0], next.onFloor)
        candidates = emptyList()
        sinceAdvanceMs = 0L
        sinceReachMs = Long.MAX_VALUE / 2
        cooldownMs = 0L
        wrongSideMs = 0L
        squat.reset()
        stood = false
        stance = null
    }

    fun update(dtMs: Long, pose: MotionPose?, tolerance: Float): TrackUpdate {
        if (cooldownMs > 0L) cooldownMs = (cooldownMs - dtMs).coerceAtLeast(0L)
        sinceAdvanceMs += dtMs
        sinceReachMs += dtMs
        wrongSideMs = (wrongSideMs - dtMs).coerceAtLeast(0L)
        if (pose != null && move.squatKey != null) return squat(dtMs, pose)
        val shape = pose?.let { liveShape(it, dtMs) }
        if (shape == null || shape.presentCount < BodyShape.MIN_SEGMENTS) return TrackUpdate(false, false, viewCue())
        val limit = reachLimit(tolerance)
        return when (move.count) {
            CircuitCount.HOLD -> hold(shape, tolerance)
            CircuitCount.TIMED -> {
                val active = if (keysClose) {
                    nearest(shape).third <= limit
                } else {
                    follow(shape, tolerance)
                    sinceReachMs <= activeWindowMs
                }
                TrackUpdate(false, active, if (active) move.cue else tr("Keep moving with the guide", "همراه با راهنما حرکت کن"))
            }
            CircuitCount.REPS -> {
                val side = follow(shape, tolerance)
                TrackUpdate(side > 0, false, if (primed) move.cue else tr("Start in the position shown", "در وضعیت نشان‌داده‌شده قرار بگیر"),
                    repSide = side.coerceAtLeast(0), fault = SpokenFault(FormFault.OTHER_SIDE).takeIf { wrongSideMs > 0L })
            }
        }
    }

    /** Counts on reaching the bottom, once the person has stood up since the last one. */
    private fun squat(dtMs: Long, pose: MotionPose): TrackUpdate {
        var rep = false
        when (squat.update(dtMs, pose)) {
            SquatMeter.Level.STANDING -> {
                stood = true
                footSpread(pose)?.let {
                    // A wider stance is taken up slowly, so the start of a jump does not pass for one.
                    val from = stance ?: it
                    stance = if (it < from) it else from + (it - from) * (1f - exp(-dtMs / STANCE_MEMORY_MS))
                    stoodTrunk = pose.torsoHeight
                }
            }
            SquatMeter.Level.RELEARNED -> stood = false
            SquatMeter.Level.LOW -> if (stood && cooldownMs == 0L && !jumpedApart(pose)) {
                rep = true
                stood = false
                cooldownMs = MIN_REP_GAP_MS
            }
            SquatMeter.Level.BETWEEN -> Unit
        }
        return TrackUpdate(rep, false, move.cue, repSide = if (rep) MoveForms.circuitSide(move.repKeys.first(), mirrored = false) else 0)
    }

    /** Jumping the feet wide brings the hips down as well, but the feet stay put in a squat. */
    private fun jumpedApart(pose: MotionPose) = footSpread(pose)?.let { it - (stance ?: it) > stoodTrunk * STANCE_ROOM } == true

    private fun footSpread(pose: MotionPose): Float? {
        val left = pose.leftLeg?.ankle ?: return null
        val right = pose.rightLeg?.ankle ?: return null
        return abs(right.x - left.x)
    }

    /**
     * Moves the body along the keys; returns the side of the counted key it just reached, as in [MoveForms.circuitSide],
     * or 0. A move for one side is not counted on the other.
     */
    private fun follow(shape: BodyShape, tolerance: Float): Int {
        val n = move.keys.size
        if (n < 2) return 0
        if (primed && sinceAdvanceMs > stallMs) candidates = emptyList()
        if (!primed) {
            val fits = keys.indices.flatMap { v -> keys[v].indices.map { k -> Triple(v, k, fit(shape, keys[v][k], tolerance)) } }
                .filter { it.third != null }
            val best = fits.minOfOrNull { it.third!! } ?: return 0
            candidates = fits.filter { it.third!! <= best + PRIME_MARGIN }.map { it.first to it.second }
            sinceAdvanceMs = 0L
            return 0
        }
        if (cooldownMs > 0L) return 0
        val reached = candidates.filter { (v, k) -> arrives(shape, keys[v][k], keys[v][(k + 1) % n], tolerance) }
        if (reached.isEmpty()) return 0
        candidates = reached.map { (v, k) -> v to (k + 1) % n }
        sinceAdvanceMs = 0L
        sinceReachMs = 0L
        cooldownMs = MIN_REP_GAP_MS
        val (variant, key) = candidates.firstOrNull { it.second in move.repKeys } ?: return 0
        if (variant == 1 && oneSided) {
            wrongSideMs = WRONG_SIDE_MS
            return 0
        }
        wrongSideMs = 0L
        return MoveForms.circuitSide(key, mirrored = variant == 1)
    }

    /** How far the body is from [key], per segment, or null when it is too far, overall or in any one limb. */
    private fun fit(shape: BodyShape, key: BodyShape, tolerance: Float): Float? {
        val live = aligned(shape, key)
        val d = BodyShape.rms(live, key)
        if (d > reachLimit(tolerance) || worstLimb(live, key, key, 1f) > limbLimit(tolerance)) return null
        return d
    }

    /**
     * The body has travelled from [from] most of the way to [to]: past the rep band along the line between them, close
     * to that line overall, and with no limb far off it. On the floor the limb labels are read whichever way puts the
     * body nearest the path between the keys.
     */
    private fun arrives(shape: BodyShape, from: BodyShape, to: BodyShape, tolerance: Float): Boolean {
        val readings = if (move.onFloor) SWAPS.map { (arms, legs) -> shape.swapped(arms, legs) } else listOf(shape)
        val live = readings.minBy { project(it, from, to).second }
        val (t, residual) = project(live, from, to)
        if (t < 1f - repBand(tolerance) || residual > reachLimit(tolerance)) return false
        return worstLimb(live, from, to, t.coerceIn(0f, MAX_OVERSHOOT)) <= limbLimit(tolerance)
    }

    private fun hold(shape: BodyShape, tolerance: Float): TrackUpdate {
        val (v, k, d) = nearest(shape)
        val key = keys[v][k]
        val live = aligned(shape, key)
        val segmentLimit = segmentLimit(tolerance)
        fun ok(vararg segments: Int) = segments.all { s ->
            !live.present(s) || BodyShape.squared(live, key, s..s).first <= segmentLimit * segmentLimit
        }
        // Each limb is judged against its place in the key; a mirrored key's screen-left limb is the guide's screen-right.
        val left = ok(1, 2)
        val right = ok(3, 4)
        val leftLeg = ok(5, 6)
        val rightLeg = ok(7, 8)
        val mirrored = v == 1
        val status = LimbMatchStatus(
            leftArm = if (mirrored) right else left,
            rightArm = if (mirrored) left else right,
            leftLeg = if (mirrored) rightLeg else leftLeg,
            rightLeg = if (mirrored) leftLeg else rightLeg,
            torso = ok(BodyShape.TRUNK),
        )
        val otherSide = mirrored && oneSided && status.matchedCount == 5
        val aligned = d <= holdLimit(tolerance) && !(mirrored && oneSided)
        val cue = when {
            aligned -> tr("Good, hold it there", "عالی، همین‌جا نگه دار")
            !status.torso -> tr("Line your body up with the guide", "بدنت را با راهنما هم‌راستا کن")
            !(status.leftLeg && status.rightLeg) -> tr("Match the guide's legs", "پاها را مثل راهنما قرار بده")
            else -> tr("Match the guide's arms", "دست‌ها را مثل راهنما قرار بده")
        }
        return TrackUpdate(false, aligned, cue, status, fault = SpokenFault(FormFault.OTHER_SIDE).takeIf { otherSide })
    }

    /** The variant, key and distance of the key nearest the body. */
    private fun nearest(shape: BodyShape): Triple<Int, Int, Float> {
        var best = Triple(0, 0, Float.POSITIVE_INFINITY)
        for (v in keys.indices) {
            for (k in keys[v].indices) {
                val d = BodyShape.rms(aligned(shape, keys[v][k]), keys[v][k])
                if (d < best.third) best = Triple(v, k, d)
            }
        }
        return best
    }

    /** On the floor, the arm and the leg labels each traded if that matches [key] better. */
    private fun aligned(shape: BodyShape, key: BodyShape): BodyShape {
        if (!move.onFloor) return shape
        val swapArms = BodyShape.squared(shape.swapped(arms = true, legs = false), key, BodyShape.ARMS).first <
            BodyShape.squared(shape, key, BodyShape.ARMS).first
        val swapLegs = BodyShape.squared(shape.swapped(arms = false, legs = true), key, BodyShape.LEGS).first <
            BodyShape.squared(shape, key, BodyShape.LEGS).first
        return shape.swapped(swapArms, swapLegs)
    }

    private fun liveShape(pose: MotionPose, dtMs: Long): BodyShape {
        val trunk = pose.shoulderCenter.distanceTo(pose.hipCenter)
        val shoulders = hypot(pose.right.shoulder.x - pose.left.shoulder.x, pose.right.shoulder.y - pose.left.shoulder.y)
        // Shoulder width stands in for a trunk folded toward the camera; a held scale covers a body seen side-on.
        val current = maxOf(trunk, shoulders * SHOULDER_TO_TRUNK)
        scale = maxOf(current, scale * exp(-dtMs / SCALE_MEMORY_MS).toFloat())
        return BodyShape.of(pose, scale)
    }

    private fun viewCue(): String = when {
        move.sideOn -> tr("Turn side-on to the camera with your whole body in view", "به پهلو نسبت به دوربین قرار بگیر تا تمام بدنت دیده شود")
        move.onFloor -> tr("Lie facing the camera with your whole body in view", "رو به دوربین دراز بکش تا تمام بدنت دیده شود")
        else -> tr("Step back so your whole body is in view", "عقب‌تر برو تا تمام بدنت دیده شود")
    }

    private val stallMs: Long get() = maxOf(MIN_STALL_MS, move.cycleMs * STALL_CYCLES)
    private val activeWindowMs: Long get() = maxOf(MIN_ACTIVE_WINDOW_MS, move.cycleMs * 2)

    internal companion object {
        private const val MIN_REP_GAP_MS = 250L
        private const val MIN_STALL_MS = 6_000L
        private const val WRONG_SIDE_MS = 2_500L
        private const val STANCE_ROOM = 0.5f
        private const val STANCE_MEMORY_MS = 2_500f
        private const val STALL_CYCLES = 3L
        private const val MIN_ACTIVE_WINDOW_MS = 1_500L
        private const val SCALE_MEMORY_MS = 60_000.0
        private const val SHOULDER_TO_TRUNK = 1.2f

        /** Two keys closer than this cannot be told apart by the camera, so a move made of them is timed while near any key. */
        const val MIN_KEY_GAP = 0.6f

        /** How far, per segment, the body may stray from the line between keys and still be on its way. */
        fun reachLimit(tolerance: Float) = 0.3f + tolerance

        /** How far any one limb (both its segments together), or the trunk, may be off while the rest fits. */
        fun limbLimit(tolerance: Float) = 0.7f + tolerance
        fun holdLimit(tolerance: Float) = 0.2f + tolerance * 0.8f
        fun segmentLimit(tolerance: Float) = 0.35f + tolerance
        fun repBand(tolerance: Float) = (0.25f + tolerance / 2f).coerceIn(0.25f, 0.45f)

        fun shapesOf(move: CircuitMove): List<List<BodyShape>> {
            val plain = move.keys.map { BodyShape.of(it.guide) }
            return listOf(plain, plain.map { it.mirrored() })
        }

        /**
         * Every pair of neighbouring keys of [shapes] is closer than the camera can tell apart; on the [floor], where
         * near and far limbs may read either way round, keys that differ only in which side moves are alike.
         */
        fun closeKeys(shapes: List<BodyShape>, floor: Boolean): Boolean =
            shapes.size < 2 || shapes.indices.all { keyGap(shapes[it], shapes[(it + 1) % shapes.size], floor) < MIN_KEY_GAP }

        fun keyGap(a: BodyShape, b: BodyShape, floor: Boolean): Float {
            if (!floor) return BodyShape.gap(a, b)
            return listOf(false, true).minOf { arms -> listOf(false, true).minOf { legs -> BodyShape.gap(a.swapped(arms, legs), b) } }
        }

        /** How far along from [from] to [to] the body is (0 at [from], 1 at [to]), and how far off that line, per segment. */
        fun project(live: BodyShape, from: BodyShape, to: BodyShape): Pair<Float, Float> {
            var dot = 0f
            var len = 0f
            var n = 0
            for (s in 0 until BodyShape.SEGMENTS) {
                if (!live.present(s)) continue
                val dx = to.x(s) - from.x(s)
                val dy = to.y(s) - from.y(s)
                dot += (live.x(s) - from.x(s)) * dx + (live.y(s) - from.y(s)) * dy
                len += dx * dx + dy * dy
                n++
            }
            if (n < BodyShape.MIN_SEGMENTS) return 0f to Float.POSITIVE_INFINITY
            // Keys that look alike in the segments seen: judge by nearness to the target alone.
            if (len < 1e-4f) return 1f to BodyShape.rms(live, to)
            val t = dot / len
            val along = t.coerceIn(0f, MAX_OVERSHOOT)
            var residual = 0f
            for (s in 0 until BodyShape.SEGMENTS) {
                if (!live.present(s)) continue
                val px = from.x(s) + along * (to.x(s) - from.x(s))
                val py = from.y(s) + along * (to.y(s) - from.y(s))
                residual += (live.x(s) - px) * (live.x(s) - px) + (live.y(s) - py) * (live.y(s) - py)
            }
            return t to sqrt(residual / n)
        }

        /** A body may go a little past the key (a deeper squat) without counting as off the line. */
        private const val MAX_OVERSHOOT = 1.5f

        /** Keys this much further than the nearest still count as where the body may be. */
        private const val PRIME_MARGIN = 0.05f

        private val SWAPS = listOf(false to false, true to false, false to true, true to true)

        /** The largest distance of one limb (or the trunk) from the point [along] the way from [from] to [to]. */
        fun worstLimb(live: BodyShape, from: BodyShape, to: BodyShape, along: Float): Float {
            var worst = 0f
            for (group in LIMB_GROUPS) {
                var sum = 0f
                for (s in group) {
                    if (!live.present(s)) continue
                    val px = from.x(s) + along * (to.x(s) - from.x(s))
                    val py = from.y(s) + along * (to.y(s) - from.y(s))
                    sum += (live.x(s) - px) * (live.x(s) - px) + (live.y(s) - py) * (live.y(s) - py)
                }
                worst = maxOf(worst, sqrt(sum))
            }
            return worst
        }

        private val LIMB_GROUPS = listOf(0..0, 1..2, 3..4, 5..6, 7..8)
    }
}
