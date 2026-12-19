package com.activetrainer.game.figure

import com.activetrainer.game.motion.GuideLimb
import com.activetrainer.game.motion.Point
import com.activetrainer.game.motion.PoseGuide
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

    fun fromGuide(skeleton: FigureSkeleton, guide: PoseGuide, out: FigurePose) {
        val bones = skeleton.asset.bones
        val hipCentre = mid(guide.leftLeg.start, guide.rightLeg.start)
        val shoulderCentre = mid(guide.leftArm.start, guide.rightArm.start)
        val trunk = direction(shoulderCentre.x - hipCentre.x, shoulderCentre.y - hipCentre.y, TRUNK * ARM_FLAT, 1f)
        val restTrunk = mid(skeleton.restPosition[skeleton.upperArm[0]], skeleton.restPosition[skeleton.upperArm[1]]) -
            skeleton.restHipCentre
        val spineStep = Quat.fromTo(restTrunk, trunk).fraction(1f / skeleton.spine.size)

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

        val global = arrayOfNulls<Quat>(bones.size)
        for (b in skeleton.order) {
            val parent = bones[b].parent
            val parentRotation = if (parent < 0) Quat.IDENTITY else global[parent]!!
            val base = (parentRotation * bones[b].restRotation).normalized()
            val target = targets[b]
            val rotation = when {
                b in skeleton.spine -> (spineStep * base).normalized()
                target != null -> {
                    val pointing = base.rotate(bones[skeleton.childOf(b)].restTranslation)
                    (Quat.fromTo(pointing, target) * base).normalized()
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

    private fun GuideLimb.upper(full: Float, forward: Float) = direction(joint.x - start.x, joint.y - start.y, full, forward)
    private fun GuideLimb.lower(full: Float, forward: Float) = direction(end.x - joint.x, end.y - joint.y, full, forward)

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
}
