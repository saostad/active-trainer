package com.activetrainer.game.figure

import com.activetrainer.game.motion.GuideHand
import com.activetrainer.game.motion.GuideLimb
import com.activetrainer.game.motion.GuideView
import com.activetrainer.game.motion.Point
import com.activetrainer.game.motion.PoseGuide
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sqrt

/** Local bone rotations plus the pelvis position: everything needed to skin the figure once. */
internal class FigurePose(boneCount: Int) {
    val rotations: Array<Quat> = Array(boneCount) { Quat.IDENTITY }
    var pelvis: Vec3 = Vec3.ZERO
}

/** The figure's bone hierarchy with its rest pose, and the bones the poser drives. */
internal class FigureSkeleton(val asset: FigureAsset) {
    val boneCount = asset.bones.size

    /** Bone indices ordered so every parent comes before its children. */
    val order: IntArray = run {
        val done = BooleanArray(boneCount)
        val out = ArrayList<Int>(boneCount)
        while (out.size < boneCount) {
            var progressed = false
            for (i in 0 until boneCount) {
                val parent = asset.bones[i].parent
                if (!done[i] && (parent < 0 || done[parent])) {
                    done[i] = true
                    out += i
                    progressed = true
                }
            }
            require(progressed) { "figure bones form a loop" }
        }
        out.toIntArray()
    }

    val pelvis = asset.bone("pelvis")
    val spine = intArrayOf(asset.bone("spine_01"), asset.bone("spine_02"), asset.bone("spine_03"))
    val neck = asset.bone("neck_01")

    /** Index 0 is the screen-left side (the figure's right, since it faces the viewer), 1 the screen-right side. */
    val upperArm = intArrayOf(asset.bone("upperarm_r"), asset.bone("upperarm_l"))
    val lowerArm = intArrayOf(asset.bone("lowerarm_r"), asset.bone("lowerarm_l"))
    val hand = intArrayOf(asset.bone("hand_r"), asset.bone("hand_l"))
    val thigh = intArrayOf(asset.bone("thigh_r"), asset.bone("thigh_l"))
    val calf = intArrayOf(asset.bone("calf_r"), asset.bone("calf_l"))
    val foot = intArrayOf(asset.bone("foot_r"), asset.bone("foot_l"))

    val restPose = FigurePose(boneCount).also { pose ->
        asset.bones.forEachIndexed { i, bone -> pose.rotations[i] = bone.restRotation }
        pose.pelvis = asset.bones[pelvis].restTranslation
    }

    /** Rest-pose global rotations and joint positions. */
    val restRotation: Array<Quat>
    val restPosition: Array<Vec3>

    init {
        val g = FloatArray(boneCount * 16)
        globals(restPose, g)
        restPosition = Array(boneCount) { Mat4.translation(g, it * 16) }
        val rotations = Array(boneCount) { Quat.IDENTITY }
        for (b in order) {
            val parent = asset.bones[b].parent
            val parentRotation = if (parent < 0) Quat.IDENTITY else rotations[parent]
            rotations[b] = (parentRotation * asset.bones[b].restRotation).normalized()
        }
        restRotation = rotations
    }

    private fun mid(a: Vec3, b: Vec3) = (a + b) * 0.5f

    /** The hip joints' midpoint in the rest pose: the point drawn at the guide's hip centre. */
    val restHipCentre: Vec3 = mid(restPosition[thigh[0]], restPosition[thigh[1]])

    /** Hip centre to shoulder centre, in model units: one guide unit. */
    val torsoLength: Float = (mid(restPosition[upperArm[0]], restPosition[upperArm[1]]) - restHipCentre).length

    /** Writes each bone's global matrix (column-major, 16 floats per bone) for [pose] into [out]. */
    fun globals(pose: FigurePose, out: FloatArray) {
        val local = FloatArray(16)
        for (b in order) {
            val bone = asset.bones[b]
            val t = if (b == pelvis) pose.pelvis else bone.restTranslation
            if (bone.parent < 0) {
                Mat4.compose(out, b * 16, t, pose.rotations[b], bone.restScale)
            } else {
                Mat4.compose(local, 0, t, pose.rotations[b], bone.restScale)
                Mat4.multiply(out, b * 16, out, bone.parent * 16, local, 0)
            }
        }
    }

    /** The first child of [bone]: its rest offset gives the direction the bone points. */
    fun childOf(bone: Int): Int = asset.bones.indexOfFirst { it.parent == bone }

    /**
     * Per side, the index, middle, ring and little fingers and then the thumb: each its three bones from the hand
     * out, then the tip.
     */
    val fingers: Array<Array<IntArray>> = arrayOf("_r", "_l").map { suffix ->
        FINGER_NAMES.map { finger -> IntArray(4) { asset.bone(if (it < 3) "${finger}_0${it + 1}$suffix" else "${finger}_04_leaf$suffix") } }
            .toTypedArray()
    }.toTypedArray()

    /** For each bone, side * 100 + finger * 10 + segment when it is one of a finger's three bones, otherwise -1. */
    val fingerRole: IntArray = IntArray(boneCount) { -1 }.also { roles ->
        for (side in 0..1) for (finger in 0 until 5) for (segment in 0 until 3) {
            roles[fingers[side][finger][segment]] = side * 100 + finger * 10 + segment
        }
    }

    /** The way each hand's fingers point in the rest pose, in the hand bone's own frame. */
    val handFingers: Array<Vec3>

    /** The way each hand's thumb side faces (from the little finger toward the index), in the hand bone's frame. */
    val handThumbSide: Array<Vec3>

    /** The way each palm faces, in the hand bone's frame. */
    val handPalm: Array<Vec3>

    /** The way each palm faces, in the forearm bone's frame. */
    val forearmPalm: Array<Vec3>

    init {
        val f = Array(2) { side -> (restPosition[fingers[side][MIDDLE][0]] - restPosition[hand[side]]).normalized() }
        val thumbSide = Array(2) { side ->
            val across = restPosition[fingers[side][INDEX][0]] - restPosition[fingers[side][PINKY][0]]
            (across - f[side] * across.dot(f[side])).normalized()
        }
        // The two hands are mirror images, so the same cross product points out of the palm on one and the back on the other.
        val palm = Array(2) { side -> f[side].cross(thumbSide[side]).normalized() * (if (side == 1) 1f else -1f) }
        fun local(bone: Int, v: Vec3) = restRotation[bone].conjugate().rotate(v)
        handFingers = Array(2) { local(hand[it], f[it]) }
        handThumbSide = Array(2) { local(hand[it], thumbSide[it]) }
        handPalm = Array(2) { local(hand[it], palm[it]) }
        forearmPalm = Array(2) { local(lowerArm[it], palm[it]) }
    }

    companion object {
        val FINGER_NAMES = listOf("index", "middle", "ring", "pinky", "thumb")
        const val INDEX = 0
        const val MIDDLE = 1
        const val PINKY = 3
        const val THUMB = 4
    }
}

/**
 * Turns poses into bone rotations: a flat [PoseGuide] (the 2D demo pose the form checks use) or a
 * frame of a motion clip.
 *
 * A guide only says where each joint is on screen. A limb drawn shorter than its full length is
 * read as pointing toward the viewer, so a knee lift drawn as a short thigh becomes a thigh raised
 * forward, and a squat's short thighs come forward with the shins angled back under the body.
 */
internal object FigurePoser {
    // Full limb lengths in guide units (the trunk, hip centre to shoulder centre, is one unit).
    private const val TRUNK = 1f
    private const val UPPER_ARM = 0.5f
    private const val FOREARM = 0.48f
    private const val THIGH = 0.86f
    private const val SHIN = 0.86f

    /**
     * Segments drawn at least this fraction of their full length are flat to the screen. Arms get
     * more slack because the guides draw them at varied lengths even when they are flat.
     */
    private const val ARM_FLAT = 0.85f
    private const val LEG_FLAT = 0.97f

    /** Degrees the trunk tips from upright before the pelvis starts turning with it, and where it turns fully. */
    private const val PELVIS_TILT_FROM = 45f
    private const val PELVIS_TILT_FULL = 90f

    /** Degrees each finger bone folds when fully bent, knuckle first. */
    private val FINGER_CURL = floatArrayOf(GuideHand.KNUCKLE_DEGREES, GuideHand.JOINT_DEGREES[0], GuideHand.JOINT_DEGREES[1])
    private val THUMB_CURL = floatArrayOf(30f, 36f, 50f)

    /** How much the folding thumb heads into the palm as well as across it. */
    private const val THUMB_TO_PALM = 0.25f

    /** Degrees each finger swings toward the thumb (negative: away) when spread wide: index, middle, ring, little. */
    private val FINGER_SPREAD = floatArrayOf(13f, 2f, -9f, -19f)
    private const val THUMB_SPREAD = 24f

    fun fromGuide(skeleton: FigureSkeleton, guide: PoseGuide, out: FigurePose) {
        val bones = skeleton.asset.bones
        val view = guide.view
        fun aim(dx: Float, dy: Float, flatLength: Float, forward: Float) = when (view) {
            GuideView.FRONT -> direction(dx, dy, flatLength, forward)
            GuideView.FACING_RIGHT -> profile(dx, dy, 1f)
            GuideView.FACING_LEFT -> profile(dx, dy, -1f)
        }
        fun GuideLimb.upper(full: Float, forward: Float) =
            aim(joint.x - start.x, joint.y - start.y, full, if (upperBack) -1f else forward)
        fun GuideLimb.lower(full: Float, forward: Float) =
            aim(end.x - joint.x, end.y - joint.y, full, if (lowerBack) -1f else forward)

        val hipCentre = mid(guide.leftLeg.start, guide.rightLeg.start)
        val shoulderCentre = mid(guide.leftArm.start, guide.rightArm.start)
        val trunk = aim(shoulderCentre.x - hipCentre.x, shoulderCentre.y - hipCentre.y, TRUNK * ARM_FLAT, 1f)
        val restTrunk = mid(skeleton.restPosition[skeleton.upperArm[0]], skeleton.restPosition[skeleton.upperArm[1]]) -
            skeleton.restHipCentre
        // A trunk tipped well over takes the pelvis with it, so a figure lying down lies flat instead of folding at the waist.
        val tip = Quat.fromTo(restTrunk, trunk)
        val tilt = Math.toDegrees(acos(restTrunk.normalized().dot(trunk.normalized()).coerceIn(-1f, 1f).toDouble())).toFloat()
        val pelvisShare = ((tilt - PELVIS_TILT_FROM) / (PELVIS_TILT_FULL - PELVIS_TILT_FROM)).coerceIn(0f, 1f)
        val pelvisTurn = tip.fraction(pelvisShare)
        val spineStep = tip.fraction((1f - pelvisShare) / skeleton.spine.size)

        val targets = HashMap<Int, Vec3>(8)
        val arms = arrayOf(guide.leftArm, guide.rightArm)
        val legs = arrayOf(guide.leftLeg, guide.rightLeg)
        val footFlat = FloatArray(2)
        for (side in 0..1) {
            val arm = arms[side]
            targets[skeleton.upperArm[side]] = arm.upper(UPPER_ARM * ARM_FLAT, 1f)
            targets[skeleton.lowerArm[side]] = arm.lower(FOREARM * ARM_FLAT, 1f)
            val leg = legs[side]
            val thigh = leg.upper(THIGH * LEG_FLAT, 1f)
            targets[skeleton.thigh[side]] = thigh
            // The shin angles back toward the body when the knee has come forward, as in a squat.
            val shin = leg.lower(SHIN * LEG_FLAT, if (thigh.z > 0.05f) -1f else 1f)
            targets[skeleton.calf[side]] = shin
            footFlat[side] = ((-shin.y - 0.5f) / 0.3f).coerceIn(0f, 1f)
        }

        val hands = arrayOf(guide.leftHand, guide.rightHand)
        val curlAxes = Array(2) { arrayOfNulls<Vec3>(5) }
        val global = arrayOfNulls<Quat>(bones.size)
        for (b in skeleton.order) {
            val parent = bones[b].parent
            val parentRotation = if (parent < 0) Quat.IDENTITY else global[parent]!!
            val base = (parentRotation * bones[b].restRotation).normalized()
            val target = targets[b]
            val role = skeleton.fingerRole[b]
            val rotation = when {
                b == skeleton.pelvis -> (pelvisTurn * base).normalized()
                b in skeleton.spine -> (spineStep * base).normalized()
                target != null -> {
                    val pointing = base.rotate(bones[skeleton.childOf(b)].restTranslation)
                    val aimed = (Quat.fromTo(pointing, target) * base).normalized()
                    val side = skeleton.lowerArm.indexOf(b)
                    val palm = if (side >= 0) hands[side]?.palm else null
                    if (palm == null) aimed else twist(aimed, skeleton.forearmPalm[side], target.normalized(), palm.normalized())
                }
                b == skeleton.hand[0] && hands[0] != null -> bendWrist(base, skeleton, 0, hands[0]!!)
                b == skeleton.hand[1] && hands[1] != null -> bendWrist(base, skeleton, 1, hands[1]!!)
                role >= 0 && hands[role / 100] != null -> {
                    val side = role / 100
                    shapeFinger(base, bones[skeleton.childOf(b)].restTranslation, global[skeleton.hand[side]]!!, skeleton, side,
                        (role / 10) % 10, role % 10, hands[side]!!, curlAxes[side])
                }
                b == skeleton.foot[0] -> Quat.slerp(base, skeleton.restRotation[b], footFlat[0])
                b == skeleton.foot[1] -> Quat.slerp(base, skeleton.restRotation[b], footFlat[1])
                else -> base
            }
            global[b] = rotation
            out.rotations[b] = (parentRotation.conjugate() * rotation).normalized()
        }
        out.pelvis = bones[skeleton.pelvis].restTranslation
    }

    /**
     * Turns the forearm [rotation] about its own [axis] so the palm (in the forearm's frame, [palmLocal]) faces as
     * close to [palm] as the forearm allows. A palm facing along the forearm leaves the turn as it is.
     */
    private fun twist(rotation: Quat, palmLocal: Vec3, axis: Vec3, palm: Vec3): Quat {
        val current = rotation.rotate(palmLocal)
        val from = current - axis * current.dot(axis)
        val to = palm - axis * palm.dot(axis)
        if (from.length < 0.2f || to.length < 0.2f) return rotation
        val angle = atan2(axis.dot(from.cross(to)), from.dot(to))
        return (Quat.axisAngle(axis, angle) * rotation).normalized()
    }

    /**
     * Tilts the hand sideways in the palm's plane (toward the thumb when positive), then bends it back (positive) or
     * toward the palm about the axis across the wrist.
     */
    private fun bendWrist(base: Quat, skeleton: FigureSkeleton, side: Int, hand: GuideHand): Quat {
        if (hand.bend == 0f && hand.tilt == 0f) return base
        val palm = base.rotate(skeleton.handPalm[side])
        var rotation = base
        if (hand.tilt != 0f) {
            // Turning about fingers x thumb side carries the fingers toward the thumb.
            val axis = base.rotate(skeleton.handFingers[side]).cross(base.rotate(skeleton.handThumbSide[side])).normalized()
            rotation = (Quat.axisAngle(axis, radians(hand.tilt)) * rotation).normalized()
        }
        if (hand.bend == 0f) return rotation
        val fingers = rotation.rotate(skeleton.handFingers[side])
        // Turning about palm x fingers carries the fingers toward the back of the hand.
        return (Quat.axisAngle(palm.cross(fingers).normalized(), radians(hand.bend)) * rotation).normalized()
    }

    /**
     * Curls and spreads one finger bone. The knuckle bone picks the curl axis (across the finger, along the palm)
     * and keeps it in [curlAxes], so the finger's three bones all fold the same way.
     */
    private fun shapeFinger(
        base: Quat,
        childOffset: Vec3,
        handRotation: Quat,
        skeleton: FigureSkeleton,
        side: Int,
        finger: Int,
        segment: Int,
        hand: GuideHand,
        curlAxes: Array<Vec3?>,
    ): Quat {
        val fingers = handRotation.rotate(skeleton.handFingers[side])
        val thumbSide = handRotation.rotate(skeleton.handThumbSide[side])
        val palm = handRotation.rotate(skeleton.handPalm[side])
        var rotation = base
        if (segment == 0) {
            // Turning about fingers x thumb side swings a finger toward the thumb.
            val spread = (if (finger == FigureSkeleton.THUMB) THUMB_SPREAD else FINGER_SPREAD[finger]) * hand.spread
            if (spread != 0f) rotation = (Quat.axisAngle(fingers.cross(thumbSide).normalized(), radians(spread)) * rotation).normalized()
            val pointing = rotation.rotate(childOffset).normalized()
            // The thumb folds across the front of the bent fingers toward the little finger; the fingers fold into the palm.
            val toward = if (finger == FigureSkeleton.THUMB) (palm * THUMB_TO_PALM - thumbSide).normalized() else palm
            curlAxes[finger] = pointing.cross(toward).normalized()
        }
        val bend = when {
            finger == FigureSkeleton.THUMB -> hand.thumbFold
            segment == 0 -> hand.knuckles
            else -> hand.joints
        }
        val angle = (if (finger == FigureSkeleton.THUMB) THUMB_CURL[segment] else FINGER_CURL[segment]) * bend
        val axis = curlAxes[finger] ?: return rotation
        if (angle == 0f || axis.length < 0.5f) return rotation
        return (Quat.axisAngle(axis, radians(angle)) * rotation).normalized()
    }

    private fun radians(degrees: Float) = Math.toRadians(degrees.toDouble()).toFloat()

    /** The pose [timeMs] into [clip], looping, with frames blended. */
    fun fromClip(skeleton: FigureSkeleton, clip: FigureClip, timeMs: Float, out: FigurePose) {
        val span = (clip.frameCount - 1).toFloat()
        val position = ((timeMs / 1000f * clip.fps) % span + span) % span
        val f0 = floor(position).toInt().coerceIn(0, clip.frameCount - 2)
        val t = position - f0
        val n = skeleton.boneCount
        for (b in 0 until n) {
            val a = clip.rotation(f0, b, n)
            val c = clip.rotation(f0 + 1, b, n)
            out.rotations[b] = Quat.slerp(a, c, t)
        }
        val p0 = f0 * 3
        val p1 = (f0 + 1) * 3
        out.pelvis = Vec3(
            clip.pelvis[p0] + (clip.pelvis[p1] - clip.pelvis[p0]) * t,
            clip.pelvis[p0 + 1] + (clip.pelvis[p1 + 1] - clip.pelvis[p0 + 1]) * t,
            clip.pelvis[p0 + 2] + (clip.pelvis[p1 + 2] - clip.pelvis[p0 + 2]) * t,
        )
    }

    private fun FigureClip.rotation(frame: Int, bone: Int, boneCount: Int): Quat {
        val o = (frame * boneCount + bone) * 4
        return Quat(rotations[o], rotations[o + 1], rotations[o + 2], rotations[o + 3])
    }

    private fun mid(a: Point, b: Point) = Point((a.x + b.x) / 2f, (a.y + b.y) / 2f)
    private fun mid(a: Vec3, b: Vec3) = (a + b) * 0.5f

    /**
     * The model-space direction of a segment drawn as (dx, dy) on screen (y down). A segment
     * shorter than [flatLength] tilts out of the screen, toward the viewer if [forward] > 0.
     */
    internal fun direction(dx: Float, dy: Float, flatLength: Float, forward: Float): Vec3 {
        val length = hypot(dx, dy)
        if (length < 1e-5f) return Vec3(0f, 0f, forward)
        val r = (length / flatLength).coerceAtMost(1f)
        val depth = sqrt(1f - r * r) * forward
        return Vec3(dx / length * r, -dy / length * r, depth)
    }

    /**
     * The model-space direction of a segment drawn as (dx, dy) on screen (y down) in a side view: it lies in the
     * figure's own front-back plane, whose front is the screen's right when [facing] is 1 and its left when -1.
     */
    internal fun profile(dx: Float, dy: Float, facing: Float): Vec3 {
        val length = hypot(dx, dy)
        if (length < 1e-5f) return Vec3(0f, 0f, facing)
        return Vec3(0f, -dy / length, dx / length * facing)
    }
}
