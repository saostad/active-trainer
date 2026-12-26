package com.activetrainer.game.motion

import kotlin.math.abs
import kotlin.math.hypot

/** Mistakes the coach has a sentence for beyond the ones a joint's own angle names. */
internal object FormFault {
    const val BODY_LINE = "body_line"
    const val HIPS_UP = "hips_up"
    const val CHEST_UP = "chest_up"
    const val CURL_UP = "curl_up"
    const val KNEES_OUT = "knees_out"
    const val TRUNK_FOLD = "trunk_fold"
    const val NECK = "neck_long"

    /** Not doing the move at all, doing another one, or rushing it. */
    const val KEEP_MOVING = "keep_moving"
    const val WATCH_ME = "watch_me"
    const val OTHER_SIDE = "other_side"
    const val SLOWER = "slower"

    /** Half the move is missing: the arms, or the legs, are not taking part. */
    const val USE_ARMS = "use_arms"
    const val USE_LEGS = "use_legs"
}

/** How fast the demonstration repeats a move, and whether the camera can tell doing it from standing by. */
internal data class RepPace(
    /** One counted rep of the demonstration. */
    val repMs: Long,
    /** The body changes shape enough for the camera to see it move. */
    val visible: Boolean,
    /** Rushing spoils it, as it does a squat but not a jog. */
    val controlled: Boolean,
    /** How far the arms and the legs travel over a rep, 1 being the length of a segment; 0 where they need not take part. */
    val arms: Float,
    val legs: Float,
    /** The legs do some of it, so they have to be in view before anything is said about a rep that did not count. */
    val usesLegs: Boolean,
    /** Too small for the camera to follow limb by limb, but the whole body bobs up and down. */
    val bobs: Boolean = false,
) {
    companion object {
        /** A demonstration quicker than this per rep is meant to be fast. */
        private const val CONTROLLED_FROM_MS = 1_400L

        /** Limbs that travel less than this in the demonstration are not missed. */
        private const val TRAVELS = 0.25f

        fun of(keys: List<PoseGuide>, repMs: Long, floor: Boolean = false, arms: Boolean = true, legs: Boolean = true, timed: Boolean = false): RepPace {
            val shapes = keys.map { BodyShape.of(it) }
            val travel = LimbTravel().apply { shapes.forEach(::add) }
            fun far(limbs: IntRange) = travel.of(limbs).takeIf { it >= TRAVELS } ?: 0f
            val visible = !CircuitDetector.closeKeys(shapes, floor)
            return RepPace(
                repMs, visible, controlled = repMs >= CONTROLLED_FROM_MS,
                arms = if (arms) far(BodyShape.ARMS) else 0f, legs = if (legs) far(BodyShape.LEGS) else 0f, usesLegs = far(BodyShape.LEGS) > 0f,
                bobs = timed && !visible && !floor && keys.all { it.view == GuideView.FRONT },
            )
        }
    }
}

/** How far each limb has travelled in the picture, by the furthest apart its segments have been. */
internal class LimbTravel {
    private val low = FloatArray(BodyShape.DIMS) { Float.POSITIVE_INFINITY }
    private val high = FloatArray(BodyShape.DIMS) { Float.NEGATIVE_INFINITY }

    fun reset() {
        low.fill(Float.POSITIVE_INFINITY)
        high.fill(Float.NEGATIVE_INFINITY)
    }

    fun add(shape: BodyShape) {
        for (segment in 0 until BodyShape.SEGMENTS) if (shape.present(segment)) {
            note(2 * segment, shape.x(segment))
            note(2 * segment + 1, shape.y(segment))
        }
    }

    private fun note(i: Int, value: Float) {
        low[i] = minOf(low[i], value)
        high[i] = maxOf(high[i], value)
    }

    fun of(limbs: IntRange): Float = limbs.maxOf { s -> hypot((high[2 * s] - low[2 * s]).coerceAtLeast(0f), (high[2 * s + 1] - low[2 * s + 1]).coerceAtLeast(0f)) }
}

/**
 * Reads the checks of a move off its own demonstration, so that every joint the camera can see is watched, not only the
 * ones someone wrote a rule for. A joint that stays put in the demonstration has to stay put; one that moves has to get
 * as far as the demonstration does, both ways. Joints that point at the camera, and those it cannot tell left from
 * right, are left out rather than guessed at.
 */
internal object DemoForms {
    /** These angles come from a drawing, so people get more room than with the ones written by hand. */
    private const val ROOM = 1.7f

    /** Quick moves blur, and nobody reaches the very end of them. */
    private const val QUICK_ROOM = 2.2f

    /** A leg read a little short already looks well bent toward the camera, so standing up is only asked for roughly. */
    private const val STAND_ROOM = 3.2f

    /** A joint that changes by less than this over the move is one that stays put. */
    private const val STEADY = 20f

    /** As near to the furthest it goes in the whole move as this counts as going there. */
    private const val EXTREME = 10f
    private const val STRAIGHT = 160f
    private const val STRAIGHTER = 10f

    /** A segment drawn shorter than this share of its length points at the camera. */
    private const val FLAT_ARM = 0.66f
    private const val FLAT_THIGH = 0.8f

    /** Folded tighter than this, how tight says more about the camera than about the move. */
    private const val TIGHTEST = 60f

    private const val LOW_KNEE = 125f
    private const val LIFTED_THIGH = 60f
    private const val LIFTED_TARGET = 80f

    /** The figure's own standing leg. */
    private val figureLegs = FixedLegLengths(0.86f, 0.86f)

    private val elbows = listOf(BodyAngle.LEFT_ELBOW, BodyAngle.RIGHT_ELBOW)
    private val shoulders = listOf(BodyAngle.LEFT_SHOULDER, BodyAngle.RIGHT_SHOULDER)
    private val knees = listOf(BodyAngle.LEFT_KNEE, BodyAngle.RIGHT_KNEE)
    private val hips = listOf(BodyAngle.LEFT_HIP, BodyAngle.RIGHT_HIP)

    /** What a still pose asks for, next to [known]. */
    fun held(guide: PoseGuide, known: List<AngleTarget> = emptyList(), arms: Boolean = true, legs: Boolean = true): List<AngleTarget> =
        known.seenFrom(guide) + steady(listOf(guide), arms, legs, ROOM).filterNot { new -> known.any { it.sameJoint(new) } }.map { it.copy(quiet = true) }.seenFrom(guide)

    /** What has to hold throughout a move that is timed rather than counted. */
    fun kept(keys: List<PoseGuide>, known: List<AngleTarget> = emptyList(), arms: Boolean = true, legs: Boolean = true): List<AngleTarget> =
        known.seenFrom(keys.first()) + steady(keys, arms, legs, QUICK_ROOM).filterNot { new -> known.any { it.sameJoint(new) } }.map { it.copy(quiet = true) }.seenFrom(keys.first())

    private fun List<AngleTarget>.seenFrom(guide: PoseGuide) = if (guide.view == GuideView.FRONT) this else map { it.copy(eitherSide = true) }

    /**
     * What a repeated move asks for. [counted] tells for each rep, by its side as the counter reports it, which of [keys]
     * the body passes since the rep before, ending on the one that counts. [known] holds the checks written by hand,
     * which come before those read off the drawing.
     */
    fun repeated(
        keys: List<PoseGuide>,
        counted: Map<Int, List<Int>>,
        known: List<RepCheck> = emptyList(),
        quick: Boolean = false,
        arms: Boolean = true,
        legs: Boolean = true,
    ): List<RepCheck> {
        val room = if (quick) QUICK_ROOM else ROOM
        val always = steady(keys, arms, legs, room).map { RepCheck(it, RepMoment.THROUGHOUT) }
        val reached = counted.flatMap { (side, path) ->
            val all = if (keys.size > 1) moving(keys, arms, legs, room) else emptyMap()
            path.flatMapIndexed { i, k -> all[k].orEmpty().map { RepCheck(it, RepMoment.PEAK, side, before = i < path.lastIndex) } }
                // Passing the same position twice asks for it once.
                .distinctBy { it.target }
        }
        // A quick move is only asked to arrive, not to go all the way back in between.
        val asked = always + if (quick) reached.filterNot { it.before } else reached
        val all = known + asked.filterNot { new ->
            known.any { it.target.sameJoint(new.target) && (it.target.rule == new.target.rule || it.moment == RepMoment.THROUGHOUT || new.moment == RepMoment.THROUGHOUT) }
        }.map { it.copy(target = it.target.copy(quiet = true)) }
        return if (keys.all { it.view == GuideView.FRONT }) all else all.map { it.copy(target = it.target.copy(eitherSide = true)) }
    }

    /** Whether the two judge the same joint, however they read it. */
    private fun AngleTarget.sameJoint(other: AngleTarget): Boolean = angle.joint == other.angle.joint

    private val BodyAngle.joint: BodyAngle
        get() = when (this) {
            BodyAngle.LEFT_KNEE_BEND -> BodyAngle.LEFT_KNEE
            BodyAngle.RIGHT_KNEE_BEND -> BodyAngle.RIGHT_KNEE
            else -> this
        }

    // ---- Joints that stay put -----------------------------------------------------------------------------------------

    private fun steady(keys: List<PoseGuide>, arms: Boolean, legs: Boolean, room: Float): List<AngleTarget> = buildList {
        val front = keys.all { it.view == GuideView.FRONT }
        // Somebody lying down in front of the camera shows it a different side of every joint.
        if (front && keys.any { it.lies() }) return@buildList
        for (angle in joints(front, keys, arms, legs)) {
            val seen = keys.map { read(it, angle) ?: return@map null }
            if (seen.any { it == null }) continue
            val values = seen.filterNotNull()
            if (values.max() - values.min() > STEADY) continue
            add(steadyTarget(angle, values.average().toFloat(), values.min(), room) ?: continue)
        }
        if (front) addAll(posture(keys, legs)) else if (legs && keys.any { it.planks() } && keys.neverSags()) {
            add(AngleTarget(BodyAngle.SAG, 0f, AngleRule.AT_MOST, toleranceScale = 0.7f, say = FormFault.BODY_LINE))
        }
    }

    private fun steadyTarget(angle: BodyAngle, value: Float, least: Float, room: Float): AngleTarget? = when {
        angle in hips -> if (value >= STRAIGHT) AngleTarget(angle, 180f, AngleRule.AT_LEAST, room, say = FormFault.BODY_LINE) else null
        angle in shoulders && value <= 35f -> AngleTarget(angle, value, AngleRule.AT_MOST, room)
        angle in shoulders && value >= STRAIGHT -> AngleTarget(angle, value, AngleRule.AT_LEAST, room)
        angle in shoulders -> AngleTarget(angle, value, AngleRule.NEAR, room)
        // Hardly anyone is straighter than the figure.
        value >= STRAIGHT -> AngleTarget(angle, minOf(180f, least + STRAIGHTER), AngleRule.AT_LEAST, room)
        value <= TIGHTEST -> AngleTarget(angle, TIGHTEST, AngleRule.AT_MOST, room)
        else -> AngleTarget(angle, value, AngleRule.NEAR, room)
    }

    /** How the trunk, the neck and squatting knees are carried in a move facing the camera. */
    private fun posture(keys: List<PoseGuide>, legs: Boolean): List<AngleTarget> = buildList {
        if (keys.all { abs(lean(it)) <= 4f }) add(AngleTarget(BodyAngle.TRUNK, 0f, toleranceScale = 1.2f, facingOnly = true))
        // Raised arms take the shoulders with them toward the ears, so the neck is only read with the arms low.
        val armsLow = keys.all { key -> shoulders.all { (it.measure(key) ?: 180f) <= 105f } }
        val fold = keys.maxOf { it.torsoPitch }
        if (fold <= 40f) {
            val leeway = if (keys.any { it.squats() }) 15f else 5f
            add(AngleTarget(BodyAngle.TRUNK_FOLD, fold + 15f + leeway, AngleRule.AT_MOST, facingOnly = true, say = FormFault.TRUNK_FOLD))
        }
        if (armsLow && keys.none { it.torsoPitch > 0f || abs(it.headPitch) > 5f }) {
            add(AngleTarget(BodyAngle.NECK, 30f, AngleRule.AT_MOST, facingOnly = true, say = FormFault.NECK))
        }
        if (legs && keys.any { it.squats() }) for (angle in listOf(BodyAngle.LEFT_KNEE_IN, BodyAngle.RIGHT_KNEE_IN)) {
            if (keys.all { (angle.measure(it) ?: 0f) <= 0f }) add(AngleTarget(angle, 0f, AngleRule.AT_MOST, toleranceScale = 0.7f, facingOnly = true, say = FormFault.KNEES_OUT))
        }
    }

    // ---- Joints that move ---------------------------------------------------------------------------------------------

    /** For each key, the joints that go as far there as anywhere in the move. */
    private fun moving(keys: List<PoseGuide>, arms: Boolean, legs: Boolean, room: Float): Map<Int, List<AngleTarget>> {
        val front = keys.all { it.view == GuideView.FRONT }
        if (front && keys.any { it.lies() }) return emptyMap()
        val out = keys.indices.associateWith { mutableListOf<AngleTarget>() }
        for (angle in joints(front, keys, arms, legs)) {
            val values = keys.map { read(it, angle) }
            val known = values.filterNotNull()
            if (known.size < 2 || known.max() - known.min() <= STEADY) continue
            for ((k, value) in values.withIndex()) {
                if (value == null) continue
                if (value >= known.max() - EXTREME) reaching(angle, value, keys[k], room)?.let { out.getValue(k) += it }
                if (value <= known.min() + EXTREME) closing(angle, value, keys[k], room)?.let { out.getValue(k) += it }
            }
        }
        if (front && legs) for ((k, key) in keys.withIndex()) out.getValue(k) += depth(key, keys, room)
        return out
    }

    private fun reaching(angle: BodyAngle, value: Float, key: PoseGuide, room: Float): AngleTarget? = when {
        angle in hips -> when {
            value < STRAIGHT || abs(lean(key)) < 30f -> null
            key.faceDown() -> AngleTarget(angle, 180f, AngleRule.AT_LEAST, room, say = FormFault.BODY_LINE)
            else -> AngleTarget(angle, 180f, AngleRule.AT_LEAST, room, say = FormFault.HIPS_UP)
        }
        angle in shoulders -> AngleTarget(angle, value, AngleRule.AT_LEAST, room)
        else -> AngleTarget(angle, if (value >= STRAIGHT) 180f else value, AngleRule.AT_LEAST, room)
    }

    private fun closing(angle: BodyAngle, value: Float, key: PoseGuide, room: Float): AngleTarget? = when {
        // Lying on the front, the trunk rises from the hips; on the back, the shoulders curl up.
        angle in hips -> if (value < 95f || abs(lean(key)) !in 30f..80f) null
        else AngleTarget(angle, value, AngleRule.AT_MOST, 1f, say = if (key.faceDown()) FormFault.CHEST_UP else FormFault.CURL_UP)
        angle in shoulders -> AngleTarget(angle, maxOf(value, 20f), AngleRule.AT_MOST, room)
        else -> AngleTarget(angle, maxOf(value, TIGHTEST), AngleRule.AT_MOST, room)
    }

    /** Legs that bend toward the camera: how low a squat goes, how high a knee comes, and standing up again. */
    private fun depth(key: PoseGuide, all: List<PoseGuide>, room: Float): List<AngleTarget> = buildList {
        val bends = listOf(BodyAngle.LEFT_KNEE_BEND, BodyAngle.RIGHT_KNEE_BEND)
        val raises = listOf(BodyAngle.LEFT_THIGH_RAISE, BodyAngle.RIGHT_THIGH_RAISE)
        if (key.squats()) {
            for (bend in bends) bend.measure(key, figureLegs)?.let { add(AngleTarget(bend, maxOf(it, 95f), AngleRule.AT_MOST, room)) }
        } else if (all.any { it.squats() } && key.stands()) {
            for (bend in bends) add(AngleTarget(bend, 180f, AngleRule.AT_LEAST, STAND_ROOM))
        }
        val lifts = raises.map { it.measure(key, figureLegs) ?: 0f }
        for (side in 0..1) if (lifts[side] >= LIFTED_THIGH && lifts[1 - side] < 30f) {
            add(AngleTarget(raises[side], minOf(lifts[side], LIFTED_TARGET), AngleRule.AT_LEAST, 1.2f))
        }
    }

    // ---- Reading the drawing --------------------------------------------------------------------------------------------

    private fun joints(front: Boolean, keys: List<PoseGuide>, arms: Boolean, legs: Boolean): List<BodyAngle> = buildList {
        // Seen from the front the picture hides the hips' bend; lying on the back the arms only rest.
        if (arms && (front || keys.none { it.lies() && !it.faceDown() })) addAll(elbows + shoulders)
        if (legs) addAll(if (front) knees else knees + hips)
    }

    /** The angle in this drawing, or null where the drawing cannot say. */
    private fun read(guide: PoseGuide, angle: BodyAngle): Float? {
        val shape = BodyShape.of(guide)
        fun flat(segment: Int, share: Float) = shape.length(segment) >= share
        val left = angle.screenLeft == true
        val usable = when (angle) {
            in elbows -> (if (left) 1..2 else 3..4).all { flat(it, FLAT_ARM) }
            in shoulders -> flat(BodyShape.TRUNK, FLAT_THIGH) && flat(if (left) 1 else 3, FLAT_ARM)
            in knees -> flat(if (left) 5 else 7, FLAT_THIGH) && flat(if (left) 6 else 8, FLAT_ARM)
            else -> true
        }
        val value = (if (usable) angle.measure(guide) else null) ?: return null
        // Seen from the side the camera mixes up left and right, so only what both sides do alike is judged.
        if (guide.view != GuideView.FRONT && abs((angle.mirror.measure(guide) ?: return null) - value) > 8f) return null
        return value
    }

    private fun lean(guide: PoseGuide) = BodyAngle.TRUNK.measure(guide) ?: 0f
    private fun PoseGuide.lies() = abs(lean(this)) >= 45f

    private fun PoseGuide.faceDown() = lean(this).let { if (view == GuideView.FACING_LEFT) it < 0f else it > 0f }

    private fun PoseGuide.kneeBends() = listOf(BodyAngle.LEFT_KNEE_BEND, BodyAngle.RIGHT_KNEE_BEND).map { it.measure(this, figureLegs) ?: 180f }

    /** Face down with the body in one line, held up off the floor or lying on it. */
    private fun PoseGuide.planks() = view != GuideView.FRONT && lies() && faceDown() && hips.any { (it.measure(this) ?: 0f) >= STRAIGHT }

    /** Also between two keys, as a chest pushed up off the floor soon leaves the hips below. */
    private fun List<PoseGuide>.neverSags() = indices.all { i ->
        val next = this[(i + 1) % size]
        listOf(0f, 0.25f, 0.5f, 0.75f).all { (BodyAngle.SAG.measure(this[i].lerp(next, it)) ?: 0f) <= 3f }
    }

    /** Both feet down and both thighs drawn short because they come forward. */
    private fun PoseGuide.squats(): Boolean {
        val shape = BodyShape.of(this)
        return view == GuideView.FRONT && kneeBends().all { it <= LOW_KNEE } && shape.length(5) < FLAT_THIGH && shape.length(7) < FLAT_THIGH &&
            abs(leftLeg.end.y - rightLeg.end.y) < 0.35f
    }

    private fun PoseGuide.stands() = knees.all { (it.measure(this) ?: 0f) >= STRAIGHT } && kneeBends().all { it >= 150f }
}
