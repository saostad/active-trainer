package com.activetrainer.game.motion

import com.activetrainer.game.figure.FigureRenderer
import com.activetrainer.game.figure.Vec3
import com.activetrainer.game.motion.CareGuides.LYING
import com.activetrainer.game.motion.CareGuides.body
import com.activetrainer.game.motion.CareGuides.ease
import com.activetrainer.game.motion.CareGuides.flatHand
import com.activetrainer.game.motion.CareGuides.leg
import com.activetrainer.game.motion.CareGuides.legsBehind
import com.activetrainer.game.motion.CareGuides.lerp
import com.activetrainer.game.motion.CareGuides.reach
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The moves of the 20-minute Advanced Yoga Flow, solved in metres so planted hands, knees and feet stay grounded
 * through every transition. Sided poses are authored for the right side; the left side is its mirror image.
 */
internal object AdvancedYogaGuides {
    private const val THIGH = 0.446f
    private const val SHIN = 0.466f
    private const val KNEE = 0.062f
    private const val HIP = 0.09f

    private fun mix(a: Vec3, b: Vec3, t: Float) = (a + (b - a) * t).normalized()

    private fun PoseGuide.planting(hand: ArmAim.Holding) =
        copy(leftArm = leftArm.copy(aim = hand), rightArm = rightArm.copy(aim = hand))

    // ---- Phase 1: Warm-Up & Spine --------------------------------------------------------------------------------

    /** Kneeling upright, opening the chest slightly toward camel as one arm sweeps high overhead. */
    val KNEELING_SIDE_SWEEP = CareMove { t ->
        val u = ease(t)
        val hips = At(0f, KNEE + THIGH)
        val sweep = mix(Vec3(0.24f, -0.95f, 0.16f), Vec3(0.22f, 0.94f, -0.24f), u)
        val far = ArmAim.Holding(Hold.HIPS, Vec3(-0.18f, -0.06f, -0.10f), Vec3(-0.6f, -0.4f, -0.7f))
        body(
            trunk = lerp(90f, 106f, u),
            near = LegMotion.stride(0f, -93f, 163f),
            arm = ArmAim.Along(sweep, sweep),
            hand = GuideHand.OPEN.copy(palm = GuideHand.SCREEN_LEFT),
            farArm = far,
            farHand = GuideHand.RELAXED.copy(palm = GuideHand.DOWN),
            pelvis = lerp(90f, 98f, u),
            depth = hips.z,
            shift = 0.12f,
            head = lerp(0f, -14f, u),
        ).copy(torsoYaw = 18f * u)
    }

    /** On hands and knees, rounding into cat and arching into cow while hands and knees stay planted. */
    val CAT_COW_FLOW = CareMove { t ->
        val u = ease(t)
        val hips = At(0f, 0.485f)
        val trunk = lerp(-14f, 6f, u)
        val shoulder = hips + toward(trunk, TRUNK)
        val hand = At(0.46f, WRIST)
        val arm = reach(shoulder, hand, 0.04f, Vec3(0.4f, 0f, -1f))
        body(
            trunk = trunk,
            near = LegMotion.stride(12f, -93f, 163f),
            arm = arm,
            hand = arm.flatHand(),
            pelvis = lerp(-20f, 16f, u),
            depth = hips.z,
            shift = 0.15f,
            head = lerp(26f, -22f, u),
        ).planting(ArmAim.Holding(Hold.HIPS, Vec3(0.24f, hand.y - hips.y, hand.z - hips.z), Vec3(0.3f, 0f, -1f)))
    }

    /** Rippling between High Plank (t = 0) and Downward-Facing Dog (t = 1) with hands and toes locked to the mat. */
    val DOWN_DOG_PLANK = CareMove { t ->
        val u = ease(t)
        val toes = At(-0.74f, 0.0135f)
        val hand = At(0.48f, WRIST)
        val hips = At(lerp(0.05f, -0.16f, u), lerp(0.39f, 0.72f, u))
        val trunk = lerp(16f, -40f, u)
        val shoulder = hips + toward(trunk, TRUNK)
        val heel = lerp(55f, 22f, u)
        val arm = reach(shoulder, hand, 0.04f, Vec3(0.4f, 0f, -1f))
        val legs = leg(hips, ankleOver(toes, heel), heel)
        body(
            trunk = trunk,
            near = legs,
            arm = arm,
            hand = arm.flatHand(),
            pelvis = lerp(16f, -34f, u),
            depth = hips.z,
            shift = 0.08f,
            head = lerp(-6f, 14f, u),
        ).withFeet(FootPose.TUCKED_TOES)
            .planting(ArmAim.Holding(Hold.HIPS, Vec3(0.24f, hand.y - hips.y, hand.z - hips.z), Vec3(0.3f, 0.1f, -1f)))
    }

    // ---- Phase 2: Standing Balance & Lunge Flow ------------------------------------------------------------------

    /** High lunge with both feet grounded, sinking into the front knee as the arms lift overhead to open the chest. */
    val HIGH_LUNGE_OPEN = CareMove { t ->
        val u = ease(t)
        val hips = At(lerp(0.02f, 0.08f, u), lerp(0.84f, 0.67f, u))
        val front = leg(hips, At(0.38f, 0.0765f), 0f)
        val back = leg(hips, ankleOver(At(-0.46f, 0.0135f), 54f), 54f)
        val armDir = mix(Vec3(0.24f, -0.95f, 0.16f), Vec3(0.20f, 0.95f, -0.18f), u)
        body(
            trunk = lerp(88f, 96f, u),
            near = front,
            far = back,
            arm = ArmAim.Along(armDir, armDir),
            hand = GuideHand.OPEN.copy(palm = GuideHand.SCREEN_LEFT),
            pelvis = lerp(88f, 92f, u),
            depth = hips.z,
            shift = 0.05f,
            head = lerp(0f, -10f, u),
        ).copy(rightFoot = FootPose.TUCKED_TOES, upright = true)
    }

    /** Balancing on one standing leg: starting with the knee lifted to the chest, then extending the leg straight forward. */
    val STANDING_LEG_EXT = CareMove { t ->
        val u = ease(t)
        val hips = At(0f, 0.905f)
        val stand = leg(hips, At(0f, 0.0765f), 0f)
        val lifted = LegMotion.stride(lerp(72f, 88f, u), lerp(-12f, 84f, u), lerp(10f, -68f, u))
        val armDir = mix(Vec3(0.22f, -0.58f, 0.78f), Vec3(0.20f, -0.08f, 0.96f), u)
        body(
            trunk = lerp(90f, 86f, u),
            near = lifted,
            far = stand,
            arm = ArmAim.Along(armDir, armDir),
            hand = GuideHand.OPEN.copy(palm = GuideHand.SCREEN_LEFT),
            depth = hips.z,
            shift = 0.05f,
        ).copy(upright = true)
    }

    /** Warrior Three: hinging horizontal over the standing leg as the lifted back leg and arms form one straight line. */
    val WARRIOR_THREE = CareMove { t ->
        val u = ease(t)
        val hips = At(0f, 0.905f)
        val stand = leg(hips, At(0f, 0.0765f), 0f)
        val back = LegMotion.stride(lerp(-36f, -86f, u), lerp(-68f, -86f, u), lerp(30f, 55f, u))
        val armDir = mix(Vec3(0.20f, -0.96f, 0.14f), Vec3(0.18f, 0.06f, 0.98f), u)
        body(
            trunk = lerp(84f, 6f, u),
            near = back,
            far = stand,
            arm = ArmAim.Along(armDir, armDir),
            hand = GuideHand.OPEN.copy(palm = GuideHand.SCREEN_LEFT),
            pelvis = lerp(84f, 8f, u),
            depth = hips.z,
            shift = 0.04f,
            head = lerp(0f, -8f, u),
        )
    }

    // ---- Phase 3: Side Plank, Revolved Half Moon & Skandasana ----------------------------------------------------

    /**
     * Full side plank on a straight bottom arm (screen-right), bottom hand and bottom foot stationary while the top
     * arm sweeps to the ceiling and the top leg lifts high.
     */
    val SIDE_PLANK_LIFT = CareMove { t ->
        val u = ease(t)
        val tilt = 72f
        val rad = Math.toRadians(tilt.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val lShoulder = Point(-0.38f, -1f)
        val rShoulder = Point(0.38f, -1f)
        // Bottom (screen-right) arm points straight down in world (+s, +c in pre-rotated guide space).
        val rElbow = Point(rShoulder.x + 0.50f * s, rShoulder.y + 0.50f * c)
        val rWrist = Point(rElbow.x + 0.48f * s, rElbow.y + 0.48f * c)
        val bottomArm = GuideLimb(rShoulder, rElbow, rWrist)
        // Top (screen-left) arm sweeps from hip to straight up (-s, -c in pre-rotated space).
        val topUp = GuideLimb(
            lShoulder,
            Point(lShoulder.x - 0.48f * s, lShoulder.y - 0.48f * c),
            Point(lShoulder.x - 0.94f * s, lShoulder.y - 0.94f * c),
        )
        val topHip = GuideLimb(lShoulder, Point(-0.74f, -0.58f), Point(-0.28f, -0.14f))
        fun lerpPt(a: Point, b: Point) = Point(lerp(a.x, b.x, u), lerp(a.y, b.y, u))
        val topArm = GuideLimb(lShoulder, lerpPt(topHip.joint, topUp.joint), lerpPt(topHip.end, topUp.end))

        // Bottom leg straight along body axis; top leg lifts up (-x in pre-rotated coords = upward in world).
        val bottomLeg = GuideLimb(Point(0.20f, 0f), Point(0.20f, 0.86f), Point(0.20f, 1.72f))
        val topLegDown = GuideLimb(Point(-0.20f, 0f), Point(-0.20f, 0.86f), Point(-0.20f, 1.72f))
        val topLegUp = GuideLimb(Point(-0.20f, 0f), Point(-0.68f, 0.72f), Point(-1.16f, 1.44f))
        val topLeg = GuideLimb(topLegDown.start, lerpPt(topLegDown.joint, topLegUp.joint), lerpPt(topLegDown.end, topLegUp.end))

        PoseGuide(
            topArm, bottomArm, topLeg, bottomLeg,
            leftHand = GuideHand.OPEN.copy(palm = GuideHand.FRONT),
            rightHand = GuideHand.FLOOR_PALM.copy(palm = GuideHand.DOWN, bend = 72f),
            leftFoot = FootPose.POINTED,
            rightFoot = FootPose.POINTED,
        ).rotated(tilt)
    }

    /** Revolved Half Moon: hinged forward on the standing leg, torso twisted open, top arm reaching skyward. */
    val REVOLVED_HALF_MOON = CareMove { t ->
        val u = ease(t)
        val hips = At(0f, 0.90f)
        val stand = leg(hips, At(0f, 0.0765f), 0f)
        val back = LegMotion.stride(lerp(-38f, -84f, u), lerp(-68f, -84f, u), lerp(30f, 45f, u))
        val topArm = mix(Vec3(0.24f, -0.94f, 0.16f), Vec3(0.28f, 0.95f, 0.08f), u)
        val lowArm = mix(Vec3(-0.22f, -0.96f, 0.16f), Vec3(-0.14f, -0.97f, 0.18f), u)
        body(
            trunk = lerp(84f, 8f, u),
            near = back,
            far = stand,
            arm = ArmAim.Along(topArm, topArm),
            hand = GuideHand.OPEN.copy(palm = GuideHand.FRONT),
            farArm = ArmAim.Along(lowArm, lowArm),
            farHand = GuideHand.OPEN.copy(palm = GuideHand.DOWN),
            pelvis = lerp(84f, 12f, u),
            depth = hips.z,
            shift = 0.05f,
        ).copy(torsoYaw = 46f * u, headYaw = 32f * u)
    }

    /** Skandasana (deep side lunge): both feet fixed wide on the mat, hips sinking over the bent leg, palms in prayer. */
    val SKANDASANA = CareMove { t ->
        val u = ease(t)
        val hipX = lerp(0f, -0.30f, u)
        val hipY = lerp(0.74f, 0.46f, u)
        fun frontLeg(side: Float, footX: Float): LegMotion {
            val dx = footX - (hipX + side * HIP)
            val dy = 0.0765f - hipY
            val dist = kotlin.math.hypot(dx, dy).coerceIn(SHIN - THIGH + 0.02f, (THIGH + SHIN) * 0.995f)
            // Bend knee forward (+Z) and slightly outward along side.
            val mid = Vec3(dx * 0.5f, dy * 0.5f, 0f)
            val bend = sqrt((THIGH * THIGH - (dist * 0.5f) * (dist * 0.5f)).coerceAtLeast(0.0001f))
            val knee = mid + Vec3(side * 0.18f, 0.05f, 1f).normalized() * bend
            val thigh = knee.normalized()
            val shin = (Vec3(dx, dy, 0f) - knee).normalized()
            return LegMotion(thigh, shin, ankle = 0f)
        }
        val leftLeg = frontLeg(-1f, -0.52f)
        val rightLeg = frontLeg(1f, 0.52f)
        PoseGuide(
            PoseGuide.PRAYER_LEFT_ARM, PoseGuide.PRAYER_RIGHT_ARM,
            leftLeg.project(Point(-0.19f, 0f)),
            rightLeg.project(Point(0.19f, 0f)),
            leftHand = PoseGuide.PRAYER_LEFT_HAND,
            rightHand = PoseGuide.PRAYER_RIGHT_HAND,
            torsoPitch = 10f * u,
            motion = BodyMotion(leftLeg, rightLeg, shift = hipX),
            upright = true,
        )
    }

    // ---- Phase 4: Fallen Star, Twisted Pigeon & Flying Splits ----------------------------------------------------

    /** Fallen Star: bottom hand and back foot grounded while the tucked knee extends forward and the top arm opens high. */
    val FALLEN_STAR = CareMove { t ->
        val u = ease(t)
        val hips = At(0.02f, 0.44f)
        val trunk = 18f
        val shoulder = hips + toward(trunk, TRUNK)
        val hand = At(0.46f, WRIST)
        val planted = reach(shoulder, hand, -0.04f, Vec3(-0.3f, 0f, -1f))
        val back = leg(hips, ankleOver(At(-0.74f, 0.0135f), 46f), 46f)
        val swept = LegMotion.stride(lerp(96f, 88f, u), lerp(68f, 86f, u), lerp(-20f, -35f, u), lateral = 0.25f * u)
        val topArm = mix(Vec3(0.24f, -0.82f, 0.48f), Vec3(0.32f, 0.94f, -0.10f), u)
        body(
            trunk = trunk,
            near = swept,
            far = back,
            arm = ArmAim.Along(topArm, topArm),
            hand = GuideHand.OPEN.copy(palm = GuideHand.FRONT),
            farArm = planted,
            farHand = planted.flatHand(),
            pelvis = 18f,
            depth = hips.z,
            shift = 0.08f,
        ).copy(torsoYaw = 46f * u, headYaw = 30f * u, rightFoot = FootPose.TUCKED_TOES)
    }

    /** Twisted Pigeon: hips settled on mat, front shin folded flat across in front, back leg long behind, torso twisting open. */
    val TWISTED_PIGEON = CareMove { t ->
        val u = ease(t)
        val front = LegMotion(
            Vec3(0.34f, -0.08f, 0.94f).normalized(),
            Vec3(-0.78f, -0.06f, -0.62f).normalized(),
            0f,
            loose = true,
        )
        val armL = mix(Vec3(0.22f, -0.88f, 0.40f), Vec3(0.38f, -0.52f, 0.76f), u)
        val armR = mix(Vec3(-0.22f, -0.88f, 0.40f), Vec3(-0.18f, -0.66f, 0.72f), u)
        body(
            trunk = lerp(74f, 22f, u),
            near = front,
            far = legsBehind,
            arm = ArmAim.Along(armL, armL),
            hand = GuideHand.OPEN.copy(palm = GuideHand.DOWN),
            farArm = ArmAim.Along(armR, armR),
            farHand = GuideHand.OPEN.copy(palm = GuideHand.DOWN),
            pelvis = lerp(62f, 28f, u),
            shift = 0.08f,
        ).copy(torsoYaw = 40f * u, headYaw = 26f * u)
    }

    /** Revolved Flying Splits (Eka Pada Koundinyasana I): hands locked on mat, elbows bent, legs scissoring aloft. */
    val FLYING_SPLITS = CareMove { t ->
        val u = ease(t)
        val hand = At(0.32f, WRIST)
        val shoulder = At(0.32f, 0.36f)
        val trunk = lerp(14f, 4f, u)
        val hips = shoulder - toward(trunk, TRUNK)
        val arm = reach(shoulder, hand, 0.14f, Vec3(0.45f, 0.15f, -1f))
        val front = LegMotion.stride(lerp(72f, 88f, u), lerp(48f, 86f, u), lerp(-20f, -45f, u), lateral = 0.18f * u)
        val back = LegMotion.stride(lerp(-74f, -86f, u), lerp(-82f, -86f, u), lerp(30f, 52f, u))
        body(
            trunk = trunk,
            near = front,
            far = back,
            arm = arm,
            hand = arm.flatHand(),
            pelvis = trunk,
            depth = hips.z,
            shift = 0.06f,
            head = -12f,
        ).copy(torsoYaw = 26f * u)
            .planting(ArmAim.Holding(Hold.HIPS, Vec3(0.22f, hand.y - hips.y, hand.z - hips.z), Vec3(0.4f, 0.1f, -1f)))
    }

    // ---- Phase 5: Backbends, Inversion & Final Rest --------------------------------------------------------------

    /** Cobra Pose: lying face down, gently pressing the chest up with soft elbows and hips heavy on the mat. */
    val COBRA_FLOW = CareMove { t ->
        val u = ease(t)
        val lift = 38f * u
        val shoulder = At(TRUNK * cos(lift * 0.85f * PI.toFloat() / 180f), LYING + 0.01f + TRUNK * sin(lift * 0.71f * PI.toFloat() / 180f))
        val hand = At(TRUNK + 0.08f, WRIST - 0.035f)
        val arm = reach(shoulder, hand, 0.10f, Vec3(0.7f, 0f, -1f))
        body(
            trunk = lift,
            near = legsBehind,
            arm = arm,
            hand = arm.flatHand(),
            pelvis = lift * 0.12f,
            shift = -0.30f,
            head = lerp(4f, -16f, u),
        )
    }

    /** Locust Pose (with Bow option): lying face down, lifting chest, arms and straight legs together off the mat. */
    val LOCUST_BOW = CareMove { t ->
        val u = ease(t)
        val armDir = mix(Vec3(0.32f, -0.25f, -0.90f), Vec3(0.28f, 0.24f, -0.92f), u)
        val legUp = LegMotion.stride(lerp(-86f, -108f, u), lerp(-90f, -112f, u), 160f)
        body(
            trunk = lerp(2f, 28f, u),
            near = legUp,
            arm = ArmAim.Along(armDir, armDir),
            hand = GuideHand.OPEN.copy(palm = GuideHand.SCREEN_LEFT),
            pelvis = lerp(0f, 6f, u),
            shift = -0.22f,
            head = lerp(0f, -16f, u),
        )
    }

    /** Extended Puppy Pose: hips stacked over planted knees while hands stay forward and the chest melts toward the mat. */
    val EXTENDED_PUPPY = CareMove { t ->
        val u = ease(t)
        val hips = At(0f, KNEE + THIGH)
        val trunk = lerp(-12f, -36f, u)
        val shoulder = hips + toward(trunk, TRUNK)
        val hand = At(0.76f, WRIST)
        val arm = reach(shoulder, hand, 0.04f, Vec3(0.4f, -0.2f, -1f))
        body(
            trunk = trunk,
            near = LegMotion.stride(0f, -93f, 163f),
            arm = arm,
            hand = arm.flatHand(),
            pelvis = lerp(-4f, -14f, u),
            depth = hips.z,
            shift = 0.20f,
            head = lerp(6f, 18f, u),
        ).planting(ArmAim.Holding(Hold.HIPS, Vec3(0.20f, hand.y - hips.y, hand.z - hips.z), Vec3(0.4f, -0.2f, -1f)))
    }

    /** Dolphin to Forearm Stand: forearms and standing toes planted on mat, hips high, lifting one leg toward the ceiling. */
    val DOLPHIN_INVERSION = CareMove { t ->
        val u = ease(t)
        val hips = At(-0.14f, 0.62f)
        val trunk = -42f
        val shoulder = hips + toward(trunk, TRUNK)
        val elbow = At(0.25f, 0.055f)
        val hand = At(0.515f, 0.04f)
        val upper = Vec3(0.03f, elbow.y - shoulder.y, elbow.z - shoulder.z).normalized()
        val lower = Vec3(0f, hand.y - elbow.y, hand.z - elbow.z).normalized()
        val arm = ArmAim.Along(upper, lower)
        val stand = leg(hips, ankleOver(At(-0.64f, 0.0135f), 28f), 28f)
        val lifted = LegMotion.stride(lerp(-92f, -158f, u), lerp(-112f, -162f, u), lerp(35f, 40f, u))
        body(
            trunk = trunk,
            near = lifted,
            far = stand,
            arm = arm,
            hand = GuideHand.MAT_DOWN,
            pelvis = -36f,
            depth = hips.z,
            shift = 0.08f,
            head = 10f,
        ).copy(rightFoot = FootPose.TUCKED_TOES)
    }

    /** Final Savasana: lying flat on the back, legs relaxed and arms resting open with palms facing up. */
    val SAVASANA_REST = CareMove {
        body(
            trunk = 180f,
            near = LegMotion.stride(90f, 90f, -72f),
            arm = ArmAim.Along(Vec3(0.45f, -0.15f, 0.88f), Vec3(0.42f, -0.15f, 0.90f)),
            hand = GuideHand.OPEN.copy(palm = GuideHand.UP),
            pelvis = 180f,
            shift = 0.08f,
            above = 24f,
        )
    }

    // ---- The other side (exact mirror images) --------------------------------------------------------------------

    val HIGH_LUNGE_OPEN_LEFT = HIGH_LUNGE_OPEN.mirrored()
    val STANDING_LEG_EXT_LEFT = STANDING_LEG_EXT.mirrored()
    val WARRIOR_THREE_LEFT = WARRIOR_THREE.mirrored()
    val SIDE_PLANK_LIFT_LEFT = SIDE_PLANK_LIFT.mirrored()
    val REVOLVED_HALF_MOON_LEFT = REVOLVED_HALF_MOON.mirrored()
    val SKANDASANA_LEFT = SKANDASANA.mirrored()
    val FALLEN_STAR_LEFT = FALLEN_STAR.mirrored()
    val TWISTED_PIGEON_LEFT = TWISTED_PIGEON.mirrored()
    val FLYING_SPLITS_LEFT = FLYING_SPLITS.mirrored()

    // ---- Common mistakes -----------------------------------------------------------------------------------------

    private val ARMS = setOf(FigureRenderer.LEFT_ARM, FigureRenderer.RIGHT_ARM)
    private val TRUNK_ONLY = setOf(FigureRenderer.TORSO)
    private val LEGS = setOf(FigureRenderer.LEFT_LEG, FigureRenderer.RIGHT_LEG)
    private val NEAR_LEG = setOf(FigureRenderer.LEFT_LEG)

    val MISTAKES: Map<String, CareGuides.Mistake> by lazy {
        fun PoseGuide.leaned(trunk: Float, pelvis: Float = trunk): PoseGuide {
            val shoulder = toward(trunk, 1f).let { Point(it.z, -it.y) }
            fun GuideLimb.from(p: Point) = copy(start = p, joint = Point(joint.x + p.x - start.x, joint.y + p.y - start.y), end = Point(end.x + p.x - start.x, end.y + p.y - start.y))
            return copy(leftArm = leftArm.from(shoulder), rightArm = rightArm.from(shoulder), pelvisPitch = 90f - pelvis)
        }
        fun PoseGuide.near(leg: LegMotion) = copy(motion = requireNotNull(motion).copy(left = leg))
        mapOf(
            "kneeling_sweep" to CareGuides.Mistake(KNEELING_SIDE_SWEEP.end, KNEELING_SIDE_SWEEP.end.leaned(62f), TRUNK_ONLY),
            "cat_cow" to CareGuides.Mistake(CAT_COW_FLOW.end, CAT_COW_FLOW.at(0.5f), TRUNK_ONLY),
            "down_dog_plank" to CareGuides.Mistake(DOWN_DOG_PLANK.start, DOWN_DOG_PLANK.start.leaned(-6f), TRUNK_ONLY),
            "high_lunge_open" to CareGuides.Mistake(HIGH_LUNGE_OPEN.end, HIGH_LUNGE_OPEN.end.leaned(64f), TRUNK_ONLY),
            "standing_leg_ext" to CareGuides.Mistake(STANDING_LEG_EXT.end, STANDING_LEG_EXT.end.near(LegMotion.stride(68f, 18f, -15f)), NEAR_LEG),
            "warrior_three" to CareGuides.Mistake(WARRIOR_THREE.end, WARRIOR_THREE.end.leaned(42f), TRUNK_ONLY),
            "side_plank_lift" to CareGuides.Mistake(SIDE_PLANK_LIFT.end, SIDE_PLANK_LIFT.start, LEGS),
            "revolved_half_moon" to CareGuides.Mistake(REVOLVED_HALF_MOON.end, REVOLVED_HALF_MOON.end.copy(torsoYaw = 0f), TRUNK_ONLY),
            "skandasana" to CareGuides.Mistake(SKANDASANA.end, SKANDASANA.end.copy(torsoPitch = 46f), TRUNK_ONLY),
            "fallen_star" to CareGuides.Mistake(FALLEN_STAR.end, FALLEN_STAR.end.leaned(-4f), TRUNK_ONLY),
            "twisted_pigeon" to CareGuides.Mistake(TWISTED_PIGEON.end, TWISTED_PIGEON.end.copy(torsoYaw = 0f), TRUNK_ONLY),
            "flying_splits" to CareGuides.Mistake(FLYING_SPLITS.end, FLYING_SPLITS.start, LEGS),
            "cobra_flow" to CareGuides.Mistake(COBRA_FLOW.end, CareGuides.MISTAKES.getValue("half_press_up").wrong, TRUNK_ONLY),
            "locust_bow" to CareGuides.Mistake(LOCUST_BOW.end, LOCUST_BOW.start, TRUNK_ONLY),
            "extended_puppy" to CareGuides.Mistake(EXTENDED_PUPPY.end, EXTENDED_PUPPY.start, ARMS),
            "dolphin_inversion" to CareGuides.Mistake(DOLPHIN_INVERSION.end, DOLPHIN_INVERSION.start, NEAR_LEG),
            "savasana_rest" to CareGuides.Mistake(SAVASANA_REST.end, SAVASANA_REST.end.copy(headPitch = 28f), TRUNK_ONLY),
        )
    }
}
