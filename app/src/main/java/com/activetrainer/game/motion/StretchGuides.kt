package com.activetrainer.game.motion

import com.activetrainer.game.figure.FigureRenderer
import com.activetrainer.game.figure.Vec3
import com.activetrainer.game.motion.CareGuides.LYING
import com.activetrainer.game.motion.CareGuides.body
import com.activetrainer.game.motion.CareGuides.flatHand
import com.activetrainer.game.motion.CareGuides.leg
import com.activetrainer.game.motion.CareGuides.legsBehind
import com.activetrainer.game.motion.CareGuides.lerp
import com.activetrainer.game.motion.CareGuides.reach

/**
 * The moves of the full-body stretch, worked out in metres as in [CareGuides]. Each goes from the position it starts in
 * to the stretch, and is drawn for the right side; the left side is its mirror image.
 */
internal object StretchGuides {
    private const val THIGH = 0.446f
    private const val SHIN = 0.466f

    /** From the body's middle to a hip joint. */
    private const val HIP = 0.09f

    private fun mix(a: Vec3, b: Vec3, t: Float) = (a + (b - a) * t).normalized()

    /** A leg lying straight on the mat, the toes up. */
    private val long = LegMotion.stride(90f, 90f, -78f)

    // A hand round the back of a thigh.
    private val GRASP_RIGHT = GuideHand(knuckles = 0.45f, joints = 0.40f, palm = GuideHand.SCREEN_RIGHT)
    private val GRASP_LEFT = GuideHand(knuckles = 0.45f, joints = 0.40f, palm = GuideHand.SCREEN_LEFT)

    /** The front foot of a kneeling stretch, ahead of the knee on the mat. */
    private val frontAnkle = At(0.56f, 0.0765f)

    /** A leg folded in front, sitting cross-legged. */
    private val crossed = GuideLimb(Point(-0.22f, 0f), Point(-0.86f, 0.04f), Point(-0.05f, 0.07f), lowerForward = true)

    // ---- On the back ---------------------------------------------------------------------------------------------

    /** The bent right knee goes over to the left, and the left hand helps it down while both shoulders stay on the mat. */
    val LYING_TWIST = CareMove { t ->
        val up = CareGuides.kneesBent()
        val near = LegMotion(mix(up.thigh, Vec3(0.92f, 0.32f, -0.12f), t), mix(up.shin, Vec3(0.10f, -0.30f, 0.95f), t), 0f, loose = true)
        body(
            lerp(180f, 184f, t), near, long,
            arm = ArmAim.Along(Vec3(1f, -0.22f, -0.05f), Vec3(1f, -0.22f, 0.02f)), hand = GuideHand.OPEN.copy(palm = GuideHand.UP),
            farArm = ArmAim.Holding(Hold.OTHER_KNEE, Vec3(-0.02f, 0.045f, -0.08f), Vec3(1f, 0.1f, 0.6f)), farHand = GuideHand.RELAXED.copy(palm = GuideHand.DOWN),
            pelvis = 180f, shift = 0.12f, above = 34f,
        ).copy(hipTurn = 54f * t, headYaw = -34f * t)
    }

    /** Both hands behind the right thigh, whose knee straightens toward the ceiling. */
    val LYING_HAMSTRING = CareMove { t ->
        val shin = lerp(92f, 166f, t)
        body(
            180f, LegMotion.stride(192f, shin, 12f - shin), long,
            arm = behindThigh(Hold.SAME_KNEE, 0.07f, 0.07f), hand = GRASP_RIGHT, farArm = behindThigh(Hold.OTHER_KNEE, 0.06f, 0.15f), farHand = GRASP_LEFT,
            shift = 0.12f, head = 6f,
        )
    }

    /** One hand holds nearer the knee than the other, [below] it, so the fingers do not meet. */
    private fun behindThigh(on: Hold, aside: Float, below: Float) = ArmAim.Holding(on, Vec3(aside, -below, 0.04f), Vec3(0.8f, -0.4f, 0.5f))

    /** The right ankle across the left thigh, and both hands draw that thigh toward the chest. */
    val FIGURE_FOUR = CareMove { t ->
        val lift = lerp(160f, 197f, t)
        val far = LegMotion.stride(lift, lift - 96f, 100f - lift)
        // From the right hip to the ankle resting on the front of the left thigh, just over its knee.
        val ankle = Vec3(2f * HIP + 0.05f, 0f, 0f) + far.thigh * (THIGH - 0.09f) + Vec3(0f, 0.02f, -0.085f)
        val (thigh, shin) = bent(ankle, THIGH, SHIN, Vec3(-1f, 0.15f, 0.25f))
        body(
            180f, LegMotion(thigh, shin, 0f, loose = true), far,
            arm = behindThigh(Hold.OTHER_KNEE, 0.065f, 0.07f), hand = GRASP_RIGHT, farArm = behindThigh(Hold.SAME_KNEE, 0.085f, 0.17f), farHand = GRASP_LEFT,
            shift = -0.25f, head = 6f, above = 12f,
        )
    }

    // ---- Kneeling ------------------------------------------------------------------------------------------------

    private const val KNEE = 0.062f

    /** The right knee on the mat, the hips glide forward over it while the back stays tall. */
    val KNEELING_LUNGE = CareMove { t ->
        val back = lerp(4f, 34f, t)
        val hips = At(0f, KNEE) + toward(90f - back, THIGH)
        body(
            lerp(90f, 88f, t), LegMotion.stride(-back, -93f, 163f), leg(hips, frontAnkle, 0f),
            arm = onKnee(Hold.OTHER_KNEE), farArm = onKnee(Hold.SAME_KNEE), hand = GuideHand.RELAXED.copy(palm = GuideHand.DOWN),
            depth = hips.z, shift = 0.15f,
        )
    }

    private fun onKnee(on: Hold) = ArmAim.Holding(on, Vec3(0.085f, 0.075f, -0.06f), Vec3(0.8f, -0.4f, -0.4f))

    /** Sitting back over the left knee, the right leg out straight on its heel, the straight back leans over it. */
    val KNEELING_HAMSTRING = CareMove { t ->
        val hips = At(0f, KNEE) + toward(lerp(90f, 97f, t), THIGH)
        val ankle = At(0.76f, 0.075f)
        body(
            lerp(90f, 50f, t), leg(hips, ankle, -24f), LegMotion.stride(lerp(0f, 7f, t), -93f, 163f),
            arm = overKnee(Hold.SAME_KNEE, t), farArm = overKnee(Hold.OTHER_KNEE, t),
            hand = GuideHand.RELAXED.copy(palm = Vec3(0f, -1f, lerp(-0.2f, -0.55f, t)), bend = lerp(0f, 36f, t)),
            depth = hips.z, shift = 0.35f, head = -8f * t,
        )
    }

    /** From just above the knee the hands slide down the shin as the body leans. */
    private fun overKnee(on: Hold, t: Float) = ArmAim.Holding(on, Vec3(0.065f, lerp(0.09f, -0.055f, t), lerp(-0.06f, 0.14f, t)), Vec3(0.7f, -0.2f, -0.6f))

    /** From hands and knees the hips sit back onto the heels, over hands and knees that stay where they are. */
    val CHILDS_POSE = CareMove { t ->
        val bend = lerp(0f, 63f, CareGuides.ease(t))
        val hips = At(0f, KNEE) + toward(90f + bend, THIGH)
        val shoulder = hips + toward(lerp(5f, -7f, t), TRUNK)
        val hand = At(0.53f, WRIST)
        val arm = reach(shoulder, hand, 0.03f, Vec3(0.8f, 0.2f, -0.6f))
        val leg = LegMotion.stride(bend, -93f, 163f, lateral = 0f)
        body(
            lerp(5f, -7f, t), leg, arm = arm, hand = arm.flatHand(), pelvis = lerp(5f, 14f, t), depth = hips.z, shift = 0.25f, head = lerp(-8f, 14f, t),
        ).planting(ArmAim.Holding(Hold.HIPS, Vec3(0.22f, hand.y - hips.y + lerp(0.01f, 0.04f, t), hand.z - hips.z), Vec3(0.8f, -0.6f, -0.2f)))
    }

    /** The arms drawn as they are, and the hands staying on their place on the mat however the shoulders turn over them. */
    private fun PoseGuide.planting(hand: ArmAim.Holding) = copy(leftArm = leftArm.copy(aim = hand), rightArm = rightArm.copy(aim = hand))

    // ---- Sitting -------------------------------------------------------------------------------------------------

    /** The hips' height over the mat when sitting on it. */
    private const val SITTING = 0.11f

    /** The right leg long, the left foot over it, the chest turns to the left with the right arm round the left knee. */
    val SEATED_TURN_LEFT = CareMove { t ->
        val hips = At(0f, SITTING)
        val foot = Vec3(-2f * HIP - 0.11f, 0.0765f - hips.y, 0.36f)
        val (thigh, shin) = bent(foot, THIGH, SHIN, Vec3(0.25f, 1f, 0f))
        val behind = ArmAim.Holding(Hold.HIPS, Vec3(0.21f, 0.12f - hips.y, -0.18f), Vec3(0.3f, 0f, -1f))
        body(
            92f, long, LegMotion(thigh, shin, 0f),
            arm = ArmAim.Holding(Hold.OTHER_KNEE, Vec3(-0.09f, 0.02f, 0.02f), Vec3(0.2f, -0.6f, 0.8f)), hand = GuideHand.OPEN.copy(palm = GuideHand.SCREEN_LEFT),
            farArm = behind, farHand = GuideHand.PROP_PALM.copy(bend = lerp(64f, 75f, t)), shift = 0.35f,
        ).copy(torsoYaw = lerp(6f, 48f, t), headYaw = 30f * t)
    }

    /** The fingertips behind the head: folded forward with the elbows together, then open to the ceiling. */
    val CHEST_OPENER = CareMove { t ->
        val hips = At(0f, SITTING)
        // The fingertips stay on the back of the head while the wrists move out with the elbows.
        val hand = GuideHand(0.37f, 0.43f, bend = 2f, tilt = 3f, thumb = 0.5f, palm = Vec3(-0.25f, -0.96f, 0.15f))
            .lerp(GuideHand(0.08f, 0.04f, bend = 12f, tilt = 22f, thumb = 0.5f, palm = Vec3(0.28f, 0.56f, 0.78f)), t)
        body(
            lerp(64f, 101f, t), leg(hips, At(0.80f, 0.065f), -62f),
            arm = ArmAim.Holding(Hold.HEAD, Vec3(lerp(0.122f, 0.199f, t), lerp(0.098f, 0.081f, t), lerp(-0.017f, -0.103f, t)), Vec3(lerp(0.15f, 1f, t), lerp(-0.35f, 0.15f, t), lerp(1f, -0.15f, t))),
            hand = hand, farHand = hand.mirrored(), pelvis = lerp(88f, 95f, t), shift = 0.35f, head = lerp(34f, -26f, t),
        )
    }

    /** Sitting, the left hand over the head draws the left ear toward the left shoulder, which opens the right side. */
    val NECK_PULL = CareMove { t ->
        PoseGuide(
            GuideLimb(Point(-0.38f, -1f), Point(-0.60f, -0.56f), Point(-0.72f, -0.10f), aim = ArmAim.Holding(Hold.SAME_KNEE, Vec3(-0.03f, 0.10f, 0.02f), Vec3(1f, -0.3f, -0.3f))),
            GuideLimb(Point(0.38f, -1f), Point(0.72f, -1.42f), Point(0.20f, -1.84f), aim = ArmAim.Holding(Hold.HEAD, Vec3(0.015f, lerp(0.20f, 0.215f, t), 0.03f), Vec3(1f, 0.6f, 0.1f))),
            crossed, crossed.mirrored(),
            leftHand = GuideHand.RELAXED.copy(palm = GuideHand.DOWN), rightHand = GuideHand.OPEN.copy(palm = Vec3(-0.6f * t, -1f, 0f), bend = lerp(-48f, -30f, t), knuckles = 0.25f, thumb = 0f),
            headTilt = lerp(0f, 32f, t),
        )
    }

    // ---- The other side ------------------------------------------------------------------------------------------

    val LYING_TWIST_LEFT = LYING_TWIST.mirrored()
    val LYING_HAMSTRING_LEFT = LYING_HAMSTRING.mirrored()
    val FIGURE_FOUR_LEFT = FIGURE_FOUR.mirrored()
    val KNEELING_LUNGE_LEFT = KNEELING_LUNGE.mirrored()
    val KNEELING_HAMSTRING_LEFT = KNEELING_HAMSTRING.mirrored()
    val SEATED_TURN_RIGHT = SEATED_TURN_LEFT.mirrored()
    val NECK_PULL_LEFT = NECK_PULL.mirrored()

    // ---- Common mistakes -----------------------------------------------------------------------------------------

    private val ARMS = setOf(FigureRenderer.LEFT_ARM, FigureRenderer.RIGHT_ARM)
    private val TRUNK_ONLY = setOf(FigureRenderer.TORSO)

    /** By the coach's name for the move, drawn for the same side as the move. */
    val MISTAKES: Map<String, CareGuides.Mistake> by lazy {
        fun PoseGuide.leaned(trunk: Float, pelvis: Float = trunk): PoseGuide {
            val shoulder = toward(trunk, 1f).let { Point(it.z, -it.y) }
            fun GuideLimb.from(p: Point) = copy(start = p, joint = Point(joint.x + p.x - start.x, joint.y + p.y - start.y), end = Point(end.x + p.x - start.x, end.y + p.y - start.y))
            return copy(leftArm = leftArm.from(shoulder), rightArm = rightArm.from(shoulder), pelvisPitch = 90f - pelvis)
        }
        // The chest is up, but the hands still hold the head the way they did folded forward.
        fun PoseGuide.elbowsClosed(): PoseGuide {
            val folded = CHEST_OPENER.start
            val hand = folded.leftHand!!.copy(palm = Vec3(-0.25f, 0.50f, 0.83f))
            fun GuideLimb.closed() = copy(aim = (folded.leftArm.aim as ArmAim.Holding).copy(elbow = Vec3(0.15f, 0.45f, 1f)))
            return copy(leftArm = leftArm.closed(), rightArm = rightArm.closed(), leftHand = hand, rightHand = hand.mirrored())
        }
        val twist = LYING_TWIST.end
        val lunge = KNEELING_LUNGE.end
        val reach = KNEELING_HAMSTRING.end
        val turn = SEATED_TURN_LEFT.end
        val open = CHEST_OPENER.end
        val child = CHILDS_POSE.end
        val four = FIGURE_FOUR.end
        val raised = LYING_HAMSTRING.end
        mapOf(
            // The far shoulder comes along instead of staying on the mat.
            "lying_twist" to CareGuides.Mistake(twist, twist.copy(torsoYaw = 40f), TRUNK_ONLY),
            "lying_hamstring" to CareGuides.Mistake(raised, raised.leaned(155f, 172f).copy(headPitch = 30f), TRUNK_ONLY),
            "figure_four" to CareGuides.Mistake(four, four.leaned(155f, 172f).copy(headPitch = 30f), TRUNK_ONLY),
            "kneeling_lunge" to CareGuides.Mistake(lunge, lunge.leaned(52f), TRUNK_ONLY),
            "kneeling_hamstring" to CareGuides.Mistake(reach, reach.leaned(38f, 92f).copy(headPitch = 34f), TRUNK_ONLY),
            "childs_pose" to CareGuides.Mistake(child, CHILDS_POSE.at(0.5f), TRUNK_ONLY),
            "seated_turn" to CareGuides.Mistake(turn, turn.leaned(108f, 122f).copy(headPitch = 30f), TRUNK_ONLY),
            "chest_opener" to CareGuides.Mistake(open, open.elbowsClosed(), ARMS),
        )
    }
}
