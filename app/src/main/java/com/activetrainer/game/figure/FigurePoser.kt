package com.activetrainer.game.figure

import com.activetrainer.game.motion.ArmAim
import com.activetrainer.game.motion.FootPose
import com.activetrainer.game.motion.GuideHand
import com.activetrainer.game.motion.GuideLimb
import com.activetrainer.game.motion.GuideView
import com.activetrainer.game.motion.Hold
import com.activetrainer.game.motion.Point
import com.activetrainer.game.motion.PoseGuide
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sqrt

/** Local bone rotations plus the pelvis position: everything needed to skin the figure once. */
internal class FigurePose(boneCount: Int) {
    val rotations: Array<Quat> = Array(boneCount) { Quat.IDENTITY }
    var pelvis: Vec3 = Vec3.ZERO
    var clearance: Float = 0f

    fun set(o: FigurePose) {
        o.rotations.copyInto(rotations)
        pelvis = o.pelvis
        clearance = o.clearance
    }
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
    val head = asset.bone("head")

    /** Index 0 is the screen-left side (the figure's right, since it faces the viewer), 1 the screen-right side. */
    val clavicle = intArrayOf(asset.bone("clavicle_r"), asset.bone("clavicle_l"))
    val upperArm = intArrayOf(asset.bone("upperarm_r"), asset.bone("upperarm_l"))
    val lowerArm = intArrayOf(asset.bone("lowerarm_r"), asset.bone("lowerarm_l"))
    val forearmChain = Array(2) { side ->
        val suffix = if (side == 0) "r" else "l"
        intArrayOf(lowerArm[side], asset.bone("lowerarm_twist1_$suffix"), asset.bone("lowerarm_twist2_$suffix"))
    }
    val hand = intArrayOf(asset.bone("hand_r"), asset.bone("hand_l"))
    val thigh = intArrayOf(asset.bone("thigh_r"), asset.bone("thigh_l"))
    val calf = intArrayOf(asset.bone("calf_r"), asset.bone("calf_l"))
    val foot = intArrayOf(asset.bone("foot_r"), asset.bone("foot_l"))
    val ball = intArrayOf(asset.bone("ball_r"), asset.bone("ball_l"))

    /** Per side, every bone from the upper arm to the fingertips. */
    val armBones = Array(2) { side ->
        order.filter { bone -> generateSequence(bone) { asset.bones[it].parent.takeIf { parent -> parent >= 0 } }.any { it == upperArm[side] } }.toIntArray()
    }

    /**
     * How far each bone trails the trunk when the figure moves from one pose to another, 0 (hips and lower back) to
     * 1 (fingers and toes): a limb's far end finishes its move a beat after the joint it hangs from.
     */
    val followLag: FloatArray = FloatArray(boneCount) { i ->
        val name = asset.bones[i].name
        when {
            name == "root" || name == "pelvis" || name == "spine_01" -> 0f
            name.startsWith("spine") || name.startsWith("thigh") || name.startsWith("clavicle") -> 0.25f
            name.startsWith("neck") || name.startsWith("upperarm") || name.startsWith("calf") -> 0.5f
            name == "head" || name.startsWith("lowerarm") || name.startsWith("foot") -> 0.75f
            else -> 1f
        }
    }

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

    /** Progressive share of spine bending across spine_01, spine_02, spine_03 (sums to 1). */
    private val SPINE_WEIGHTS = floatArrayOf(0.22f, 0.36f, 0.42f)

    /** Degrees each finger bone folds when fully bent, knuckle first. */
    private val FINGER_CURL = floatArrayOf(GuideHand.KNUCKLE_DEGREES, GuideHand.JOINT_DEGREES[0], GuideHand.JOINT_DEGREES[1])
    private val THUMB_CURL = floatArrayOf(30f, 36f, 50f)

    /** How much the folding thumb heads into the palm as well as across it. */
    private const val THUMB_TO_PALM = 0.25f

    /** Degrees each finger swings toward the thumb (negative: away) when spread wide: index, middle, ring, little. */
    private val FINGER_SPREAD = floatArrayOf(13f, 2f, -9f, -19f)
    private const val THUMB_SPREAD = 24f

    /** [guide] on the figure's bones, standing on its feet when it has a [PoseGuide.stance]. */
    fun fromGuide(skeleton: FigureSkeleton, guide: PoseGuide, out: FigurePose) {
        if (guide.stance != null) return out.set(Footing.stand(skeleton, guide).pose)
        solve(skeleton, guide, out)
        holdArms(skeleton, guide, out)
    }

    /** Brings each hand of [pose] that holds a part of the body to it, now that the rest of the body is in place. */
    fun holdArms(skeleton: FigureSkeleton, guide: PoseGuide, pose: FigurePose) {
        val holds = arrayOf(guide.leftArm.aim, guide.rightArm.aim).map { it as? ArmAim.Holding }
        if (holds.all { it == null }) return
        val g = FloatArray(skeleton.boneCount * 16)
        skeleton.globals(pose, g)
        fun at(bone: Int) = Mat4.translation(g, bone * 16)
        fun turned(bone: Int, v: Vec3): Vec3 {
            val l = skeleton.restRotation[bone].conjugate().rotate(v)
            val o = bone * 16
            return Vec3(
                g[o] * l.x + g[o + 4] * l.y + g[o + 8] * l.z,
                g[o + 1] * l.x + g[o + 5] * l.y + g[o + 9] * l.z,
                g[o + 2] * l.x + g[o + 6] * l.y + g[o + 10] * l.z,
            )
        }
        val ways = Array(2) { s ->
            val hold = holds[s] ?: return@Array null
            val outward = if (s == 0) -1f else 1f
            val offset = Vec3(hold.offset.x * outward, hold.offset.y, hold.offset.z)
            val hand = when (hold.on) {
                Hold.HEAD -> at(skeleton.head) + turned(skeleton.head, offset)
                Hold.SAME_KNEE -> at(skeleton.calf[s]) + offset
                Hold.OTHER_KNEE -> at(skeleton.calf[1 - s]) + offset
                Hold.SAME_ANKLE -> at(skeleton.foot[s]) + offset
                Hold.OTHER_FOOT -> at(skeleton.ball[1 - s]) + offset
                Hold.HIPS -> at(skeleton.pelvis) + offset
            }
            val shoulder = at(skeleton.upperArm[s])
            val upper = (at(skeleton.lowerArm[s]) - shoulder).length
            val lower = (at(skeleton.hand[s]) - at(skeleton.lowerArm[s])).length
            val axis = (hand - shoulder).normalized()
            val d = (hand - shoulder).length.coerceIn(kotlin.math.abs(upper - lower) + 0.02f, (upper + lower) * 0.998f)
            val pole = turned(skeleton.spine.last(), Vec3(hold.elbow.x * outward, hold.elbow.y, hold.elbow.z))
            val aside = (pole - axis * pole.dot(axis)).normalized()
            val along = (upper * upper + d * d - lower * lower) / (2f * d)
            val way = (axis * along + aside * sqrt((upper * upper - along * along).coerceAtLeast(0f))).normalized()
            ArmAim.Along(way, (axis * d - way * upper).normalized())
        }
        val held = FigurePose(skeleton.boneCount)
        solve(skeleton, guide, held, ways)
        for (s in 0..1) if (ways[s] != null) for (bone in skeleton.armBones[s]) pose.rotations[bone] = held.rotations[bone]
    }

    /** The pose [t] of the way from [from] to [to]; [a] and [b] are scratch. */
    fun between(skeleton: FigureSkeleton, from: PoseGuide, to: PoseGuide, t: Float, a: FigurePose, b: FigurePose, out: FigurePose) {
        fromGuide(skeleton, from, a)
        fromGuide(skeleton, to, b)
        slerp(a, b, t, out, skeleton.followLag)
        for (s in 0..1) foldArm(skeleton, s, if (s == 0) from.leftArm else from.rightArm, if (s == 0) to.leftArm else to.rightArm, t, a, b, out)
        if (from.stance != null && to.stance != null) {
            Footing.between(skeleton, Footing.stand(skeleton, from), Footing.stand(skeleton, to), t, out)
        }
    }

    /** An arm coming up from the side to the chest bends at the elbow first and only then turns in, and goes back the same way. */
    private fun foldArm(skeleton: FigureSkeleton, s: Int, from: GuideLimb, to: GuideLimb, t: Float, a: FigurePose, b: FigurePose, out: FigurePose) {
        val up = when {
            from.hangs && to.foldedIn -> t
            to.hangs && from.foldedIn -> 1f - t
            else -> return
        }
        val bend = 1f - (1f - up) * (1f - up)
        val turn = up * up
        fun along(bone: Int, share: Float) {
            out.rotations[bone] = Quat.slerp(a.rotations[bone], b.rotations[bone], if (from.hangs) share else 1f - share)
        }
        along(skeleton.upperArm[s], turn)
        along(skeleton.lowerArm[s], bend)
    }

    private val GuideLimb.hangs get() = joint.y - start.y > 0.35f && end.y - joint.y > 0.35f

    /** The forearm across the front of the body. */
    private val GuideLimb.foldedIn get() = joint.y > start.y && end.y - joint.y < 0.12f && kotlin.math.abs(end.x) < kotlin.math.abs(joint.x)

    /** The limbs of [guide] around its hips, as drawn. */
    fun solve(skeleton: FigureSkeleton, guide: PoseGuide, out: FigurePose) = solve(skeleton, guide, out, null)

    /** [ways] gives an arm's true directions in the figure's own space, by side. */
    private fun solve(skeleton: FigureSkeleton, guide: PoseGuide, out: FigurePose, ways: Array<ArmAim.Along?>?) {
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
        val pelvisTurn: Quat
        val spineSteps: Array<Quat>
        if (view != GuideView.FRONT || guide.pelvisPitch != null) {
            // In side views (or whenever pelvisPitch is explicit), pitch around the figure's true left-right X axis
            // so deep forward folds (>120 deg) never flip sideways and crunches/back-extensions keep the pelvis grounded.
            val restPitch = atan2(restTrunk.z, restTrunk.y)
            val totalPitch = atan2(trunk.z, trunk.y)
            val deltaPitch = wrapRadians(totalPitch - restPitch)
            val pitchAxis = Vec3(1f, 0f, 0f)
            if (guide.pelvisPitch != null) {
                val pDelta = wrapRadians(radians(guide.pelvisPitch) - restPitch)
                val sDelta = wrapRadians(deltaPitch - pDelta)
                pelvisTurn = Quat.axisAngle(pitchAxis, pDelta)
                spineSteps = Array(skeleton.spine.size) { i -> Quat.axisAngle(pitchAxis, sDelta * SPINE_WEIGHTS[i]) }
            } else {
                val tiltDeg = Math.toDegrees(kotlin.math.abs(deltaPitch).toDouble()).toFloat()
                val pelvisShare = ((tiltDeg - PELVIS_TILT_FROM) / (PELVIS_TILT_FULL - PELVIS_TILT_FROM)).coerceIn(0f, 1f)
                pelvisTurn = Quat.axisAngle(pitchAxis, deltaPitch * pelvisShare)
                val sDelta = deltaPitch * (1f - pelvisShare)
                spineSteps = Array(skeleton.spine.size) { i -> Quat.axisAngle(pitchAxis, sDelta * SPINE_WEIGHTS[i]) }
            }
        } else {
            // Front view: a trunk tipped well over (e.g. side-lying) takes the pelvis with it.
            // An explicit torsoPitch adds realistic athletic forward hip-hinge (squats, chair, lunges) in 3D.
            val tip = Quat.fromTo(restTrunk, trunk)
            val tilt = Math.toDegrees(acos(restTrunk.normalized().dot(trunk.normalized()).coerceIn(-1f, 1f).toDouble())).toFloat()
            val pelvisShare = ((tilt - PELVIS_TILT_FROM) / (PELVIS_TILT_FULL - PELVIS_TILT_FROM)).coerceIn(0f, 1f)
            val pitchPelvis = if (guide.torsoPitch != 0f) Quat.axisAngle(Vec3(1f, 0f, 0f), radians(guide.torsoPitch * 0.55f)) else Quat.IDENTITY
            val pitchSpine = if (guide.torsoPitch != 0f) radians(guide.torsoPitch * 0.45f) else 0f
            pelvisTurn = (pitchPelvis * tip.fraction(pelvisShare)).normalized()
            val step = tip.fraction((1f - pelvisShare) / skeleton.spine.size)
            spineSteps = Array(skeleton.spine.size) { i ->
                if (pitchSpine != 0f) (Quat.axisAngle(Vec3(1f, 0f, 0f), pitchSpine * SPINE_WEIGHTS[i]) * step).normalized() else step
            }
        }

        val targets = HashMap<Int, Vec3>(8)
        val arms = arrayOf(guide.leftArm, guide.rightArm)
        val legs = arrayOf(guide.leftLeg, guide.rightLeg)
        val footFlat = FloatArray(2)
        val motion = guide.motion
        fun legMotion(side: Int) = if (side == 0) motion?.left else motion?.right
        for (side in 0..1) {
            val arm = arms[side]
            val outward = if (side == 0) -1f else 1f
            fun Vec3.placed() = Vec3(x * outward, y, z).normalized()
            val along = arm.aim as? ArmAim.Along
            targets[skeleton.upperArm[side]] = ways?.get(side)?.upper ?: along?.upper?.placed() ?: arm.upper(UPPER_ARM * ARM_FLAT, 1f)
            targets[skeleton.lowerArm[side]] = ways?.get(side)?.lower ?: along?.lower?.placed() ?: arm.lower(FOREARM * ARM_FLAT, 1f)
            val leg = legs[side]
            val thigh = legMotion(side)?.thigh ?: leg.upper(THIGH * LEG_FLAT, 1f)
            targets[skeleton.thigh[side]] = thigh
            // The shin angles back toward the body when the knee has come forward, as in a squat.
            val shin = legMotion(side)?.shin ?: leg.lower(SHIN * LEG_FLAT, if (!leg.lowerForward && thigh.z > 0.05f) -1f else 1f)
            targets[skeleton.calf[side]] = shin
            footFlat[side] = ((-shin.y - 0.5f) / 0.3f).coerceIn(0f, 1f)
        }

        val hands = arrayOf(guide.leftHand, guide.rightHand)
        val feet = arrayOf(guide.leftFoot, guide.rightFoot)
        val curlAxes = Array(2) { arrayOfNulls<Vec3>(5) }
        val global = arrayOfNulls<Quat>(bones.size)
        val trunkAxis = trunk.normalized()
        for (b in skeleton.order) {
            val parent = bones[b].parent
            val parentRotation = if (parent < 0) Quat.IDENTITY else global[parent]!!
            val base = (parentRotation * bones[b].restRotation).normalized()
            val target = targets[b]
            val role = skeleton.fingerRole[b]
            val spineIdx = skeleton.spine.indexOf(b)
            val rotation = when {
                b == skeleton.pelvis -> (pelvisTurn * base).normalized()
                spineIdx >= 0 -> {
                    var r = (spineSteps[spineIdx] * base).normalized()
                    if (guide.torsoYaw != 0f) {
                        r = (Quat.axisAngle(trunkAxis, radians(guide.torsoYaw * SPINE_WEIGHTS[spineIdx])) * r).normalized()
                    }
                    if (guide.sideBend != 0f) {
                        r = (Quat.axisAngle(Vec3(1f, 0f, 0f).cross(trunkAxis).normalized(), radians(-guide.sideBend * SPINE_WEIGHTS[spineIdx])) * r).normalized()
                    }
                    r
                }
                b == skeleton.neck || b == skeleton.head -> {
                    val share = if (b == skeleton.neck) 0.42f else 0.58f
                    poseHeadBone(base, global[skeleton.spine.last()]!!, skeleton, guide, share)
                }
                b == skeleton.clavicle[0] || b == skeleton.clavicle[1] -> {
                    val side = if (b == skeleton.clavicle[0]) 0 else 1
                    poseClavicle(base, global[skeleton.spine.last()]!!, skeleton, side, guide.shoulderLift)
                }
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
                b == skeleton.foot[0] || b == skeleton.foot[1] -> {
                    val side = skeleton.foot.indexOf(b)
                    val leg = legMotion(side)
                    if (leg == null) poseFoot(base, skeleton, side, feet[side], footFlat[side])
                    else {
                        val pitched = Quat.axisAngle(Vec3(1f, 0f, 0f), radians(leg.ankle)) * skeleton.restRotation[b]
                        if (leg.swing == 0f) pitched else (Quat.axisAngle(leg.shin.normalized(), radians(-leg.swing)) * pitched).normalized()
                    }
                }
                b == skeleton.ball[0] || b == skeleton.ball[1] -> {
                    val side = skeleton.ball.indexOf(b)
                    // Toes tucked under a solved leg lie level on the floor.
                    if (legMotion(side) != null && feet[side] == FootPose.TUCKED_TOES) skeleton.restRotation[b]
                    else poseBall(base, global[skeleton.foot[side]]!!, skeleton, side, feet[side])
                }
                else -> base
            }
            global[b] = rotation
            out.rotations[b] = (parentRotation.conjugate() * rotation).normalized()
        }
        // The solve above needs the full palm orientation at the wrist. Split off
        // only the axial twist afterwards. All three offsets lie on the same
        // axis, so wrist position, palm orientation and finger contacts stay put.
        for (chain in skeleton.forearmChain) {
            val turn = out.rotations[chain[0]]
            val axis = bones[chain[1]].restTranslation.normalized()
            val projection = axis * (turn.x * axis.x + turn.y * axis.y + turn.z * axis.z)
            val twist = Quat(projection.x, projection.y, projection.z, turn.w).normalized()
            val share = twist.fraction(1f / chain.size)
            out.rotations[chain[0]] = (turn * twist.conjugate() * share).normalized()
            for (i in 1 until chain.size) out.rotations[chain[i]] = share
        }
        out.pelvis = bones[skeleton.pelvis].restTranslation
        if (motion != null) out.pelvis += Vec3(motion.shift, 0f, motion.depth)
        out.clearance = motion?.clearance ?: 0f
    }

    /**
     * Smoothly interpolates every bone between [from] and [to] in 3D quaternion space (SLERP). With [lag] (one 0..1
     * value per bone), a bone's progress is t^(1 + lag * [FOLLOW_THROUGH]): it sets off after the trunk and catches up
     * by the end, never stopping on the way.
     */
    fun slerp(from: FigurePose, to: FigurePose, t: Float, out: FigurePose, lag: FloatArray? = null) {
        val f = t.coerceIn(0f, 1f)
        out.clearance = from.clearance + (to.clearance - from.clearance) * f
        out.pelvis = Vec3(
            from.pelvis.x + (to.pelvis.x - from.pelvis.x) * f,
            from.pelvis.y + (to.pelvis.y - from.pelvis.y) * f,
            from.pelvis.z + (to.pelvis.z - from.pelvis.z) * f,
        )
        for (i in out.rotations.indices) {
            val progress = if (lag == null || lag[i] == 0f) f else f.pow(1f + lag[i] * FOLLOW_THROUGH)
            out.rotations[i] = Quat.slerp(from.rotations[i], to.rotations[i], progress)
        }
    }

    /** How much the fingers and toes trail the hips: at half way through a move they are 0.5^1.6 = 33% along. */
    const val FOLLOW_THROUGH = 0.6f

    /**
     * Adds subtle, lifelike thoracic breathing and clavicle rise so holds and pauses feel alive rather than
     * frozen plastic (about +/-1.4 degrees chest expansion and +/-1.1 degrees shoulder breath).
     */
    fun addVitality(skeleton: FigureSkeleton, pose: FigurePose, phase: Float) {
        addBreath(skeleton, pose, kotlin.math.sin(phase * 0.42f))
    }

    fun addBreath(skeleton: FigureSkeleton, pose: FigurePose, breath: Float) {
        if (kotlin.math.abs(breath) < 1e-4f) return
        val chestExpand = Quat.axisAngle(Vec3(1f, 0f, 0f), radians(-1.1f * breath))
        val s2 = skeleton.spine[1]
        val s3 = skeleton.spine[2]
        pose.rotations[s2] = (pose.rotations[s2] * chestExpand).normalized()
        pose.rotations[s3] = (pose.rotations[s3] * chestExpand).normalized()
        val cl0 = skeleton.clavicle[0]
        val cl1 = skeleton.clavicle[1]
        pose.rotations[cl0] = (pose.rotations[cl0] * Quat.axisAngle(Vec3(0f, 0f, 1f), radians(-1.1f * breath))).normalized()
        pose.rotations[cl1] = (pose.rotations[cl1] * Quat.axisAngle(Vec3(0f, 0f, 1f), radians(1.1f * breath))).normalized()
    }

    /** Applies head tilt, yaw, and pitch in the upper chest's current orientation frame. */
    private fun poseHeadBone(base: Quat, chestRot: Quat, skeleton: FigureSkeleton, guide: PoseGuide, share: Float): Quat {
        if (guide.headTilt == 0f && guide.headYaw == 0f && guide.headPitch == 0f) return base
        val chestDelta = (chestRot * skeleton.restRotation[skeleton.spine.last()].conjugate()).normalized()
        val right = chestDelta.rotate(Vec3(1f, 0f, 0f))
        val up = chestDelta.rotate(Vec3(0f, 1f, 0f))
        val forward = chestDelta.rotate(Vec3(0f, 0f, 1f))
        var r = base
        if (guide.headYaw != 0f) r = (Quat.axisAngle(up, radians(guide.headYaw * share)) * r).normalized()
        if (guide.headPitch != 0f) r = (Quat.axisAngle(right, radians(guide.headPitch * share)) * r).normalized()
        if (guide.headTilt != 0f) r = (Quat.axisAngle(forward, radians(-guide.headTilt * share)) * r).normalized()
        return r
    }

    /** Lifts (positive) or depresses (negative) a clavicle around the chest's front-back axis. */
    private fun poseClavicle(base: Quat, chestRot: Quat, skeleton: FigureSkeleton, side: Int, liftDegrees: Float): Quat {
        if (liftDegrees == 0f) return base
        val chestDelta = (chestRot * skeleton.restRotation[skeleton.spine.last()].conjugate()).normalized()
        val forward = chestDelta.rotate(Vec3(0f, 0f, 1f))
        // side 0 is screen-left (-X): rotating around +Z by -angle lifts -X toward +Y.
        val sign = if (side == 0) -1f else 1f
        return (Quat.axisAngle(forward, radians(liftDegrees * sign)) * base).normalized()
    }

    /** Poses one foot (ankle pitch and turnout) for [mode]. */
    private fun poseFoot(base: Quat, skeleton: FigureSkeleton, side: Int, mode: FootPose, flat: Float): Quat {
        val rest = skeleton.restRotation[skeleton.foot[side]]
        val footDelta = (base * rest.conjugate()).normalized()
        val footRight = footDelta.rotate(Vec3(1f, 0f, 0f))
        return when (mode) {
            FootPose.AUTO -> {
                if (flat > 0.01f) {
                    Quat.slerp(base, rest, flat)
                } else {
                    // Horizontal or lifted leg: relax the ankle slightly (~18 deg plantarflexion) instead of a rigid 90-deg boot.
                    (Quat.axisAngle(footRight, radians(18f)) * base).normalized()
                }
            }
            FootPose.FLAT -> rest
            FootPose.POINTED -> (Quat.axisAngle(footRight, radians(42f)) * base).normalized()
            FootPose.TUCKED_TOES -> (Quat.axisAngle(footRight, radians(-28f)) * base).normalized()
            FootPose.TIPTOE -> (Quat.axisAngle(Vec3(1f, 0f, 0f), radians(40f)) * rest).normalized()
            FootPose.TURNED_OUT -> {
                val levelled = Quat.slerp(base, rest, flat.coerceAtLeast(0.85f))
                val sign = if (side == 0) -1f else 1f
                (Quat.axisAngle(Vec3(0f, 1f, 0f), radians(28f * sign)) * levelled).normalized()
            }
        }
    }

    /** Bends the toe/ball joint so planks balance on tucked toes and calf raises stand on the balls of the feet. */
    private fun poseBall(base: Quat, footRot: Quat, skeleton: FigureSkeleton, side: Int, mode: FootPose): Quat {
        val angle = when (mode) {
            FootPose.TUCKED_TOES -> -38f
            FootPose.TIPTOE -> -40f
            else -> return base
        }
        val footDelta = (footRot * skeleton.restRotation[skeleton.foot[side]].conjugate()).normalized()
        val footRight = footDelta.rotate(Vec3(1f, 0f, 0f))
        return (Quat.axisAngle(footRight, radians(angle)) * base).normalized()
    }

    private fun wrapRadians(rad: Float): Float {
        var r = rad
        while (r > PI) r -= (2.0 * PI).toFloat()
        while (r < -PI) r += (2.0 * PI).toFloat()
        return r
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
            if (finger == FigureSkeleton.THUMB && hand.thumbLift != 0f) {
                val out = rotation.rotate(childOffset).normalized().cross(palm)
                rotation = (Quat.axisAngle(out, radians(hand.thumbLift)) * rotation).normalized()
            }
            val pointing = rotation.rotate(childOffset).normalized()
            // The thumb folds across the front of the bent fingers toward the little finger; the fingers fold into the palm.
            val toward = if (finger == FigureSkeleton.THUMB) (palm * THUMB_TO_PALM - thumbSide).normalized() else palm
            curlAxes[finger] = pointing.cross(toward).normalized()
        }
        val bend = when {
            finger == FigureSkeleton.THUMB -> hand.thumbFold
            segment == 0 -> hand.knuckles + hand.each[finger]
            // The middle and end joints straighten but do not bend back.
            else -> (hand.joints + hand.each[finger]).coerceAtLeast(minOf(hand.joints, 0f))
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
        out.clearance = 0f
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
