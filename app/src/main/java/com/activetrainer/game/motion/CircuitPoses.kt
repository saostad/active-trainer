package com.activetrainer.game.motion

import com.activetrainer.game.figure.Vec3
import kotlin.math.cos
import kotlin.math.sin

/**
 * Demo poses for the circuit sessions, in body units around the hip centre (y down), like every [PoseGuide].
 *
 * Standing moves face the viewer like a mirror, as in every other session: the screen-left limbs are the viewer's left,
 * so a "left" move works them and its "right" twin is the mirror image. Floor moves are seen side-on ([GuideView.FACING_RIGHT]):
 * lying on the back with the head to the screen's left, or face down and on all fours with the head to its right.
 * The side plank is seen from the front, lying on its side.
 */
internal object CircuitPoses {
    // Full segment lengths of the figure, trunk (hip centre to shoulder centre) = 1.
    private const val UPPER_ARM = 0.5f
    private const val FOREARM = 0.48f
    private const val THIGH = 0.86f
    private const val SHIN = 0.86f

    private val shoulder = Point(-0.38f, -1f)
    private val hip = Point(-0.22f, 0f)
    private val centre = Point(0f, 0f)

    /** The point [length] from [from] toward [degrees]: 0 straight down, 90 to the screen's right, 180 straight up. */
    private fun toward(from: Point, degrees: Float, length: Float): Point {
        val rad = Math.toRadians(degrees.toDouble())
        return Point(from.x + length * sin(rad).toFloat(), from.y + length * cos(rad).toFloat())
    }

    private fun limb(start: Point, upperDegrees: Float, upper: Float, lowerDegrees: Float, lower: Float): GuideLimb {
        val joint = toward(start, upperDegrees, upper)
        return GuideLimb(start, joint, toward(joint, lowerDegrees, lower))
    }

    private fun front(leftArm: GuideLimb, rightArm: GuideLimb, leftLeg: GuideLimb, rightLeg: GuideLimb) =
        PoseGuide(leftArm, rightArm, leftLeg, rightLeg)

    // ---- Standing, facing the viewer: screen-left limbs; .mirrored() gives the screen-right one. ----

    private val armDown = GuideLimb(shoulder, Point(-0.50f, -0.52f), Point(-0.55f, -0.04f))
    private val armOverheadV = GuideLimb(shoulder, Point(-0.80f, -1.32f), Point(-1.16f, -1.66f))
    private val armOverhead = GuideLimb(shoulder, Point(-0.44f, -1.48f), Point(-0.40f, -1.94f))
    private val armWide = limb(shoulder, -90f, UPPER_ARM, -90f, FOREARM)

    /** Elbow out wide and a little back, hand resting cleanly behind the head/ear. */
    private val armBehindHead = GuideLimb(shoulder, Point(-0.74f, -1.24f), Point(-0.28f, -1.32f), upperBack = true, lowerBack = true)

    /** The elbow brought down toward the knee on the same side, hand still behind the head. */
    private val armElbowDown = GuideLimb(shoulder, Point(-0.66f, -0.66f), Point(-0.32f, -1.08f), lowerBack = true)

    /** The elbow brought down and across toward the other knee, hand still behind the head. */
    private val armElbowAcross = GuideLimb(shoulder, Point(0.06f, -0.58f), Point(-0.18f, -1.04f), lowerBack = true)

    /** Fists up by the chin, elbows tucked in. */
    private val armGuard = GuideLimb(shoulder, Point(-0.56f, -0.70f), Point(-0.22f, -1.06f))

    /** A straight cross punch, thrown forward and across the centre line with a closed fist. */
    private val armPunch = GuideLimb(shoulder, Point(-0.16f, -0.96f), Point(0.18f, -0.98f), aim = ArmAim.Along(Vec3(-0.20f, -0.04f, 1f), Vec3(-0.26f, 0f, 1f)))

    /** A hook: the elbow up at shoulder height, the fist swinging across in front of the chin. */
    private val armHook = GuideLimb(shoulder, Point(-0.70f, -1.00f), Point(-0.24f, -1.04f))

    /** The fist pulled down to meet the knee lifted on the same side. */
    private val armPullDown = GuideLimb(shoulder, Point(-0.56f, -0.62f), Point(-0.38f, -0.30f))

    /** Both arms held straight out in front at chest height, shoulder-width apart, pointing at the viewer. */
    private val armForward = GuideLimb(shoulder, Point(-0.39f, -0.95f), Point(-0.40f, -0.91f))

    /** Hands at the shoulders, elbows down, ready to press overhead. */
    private val armRack = GuideLimb(shoulder, Point(-0.70f, -0.66f), Point(-0.58f, -1.10f))

    /** Hands clasped together in front of the chest. */
    private val armChest = GuideLimb(shoulder, Point(-0.54f, -0.62f), Point(-0.14f, -0.70f))

    /** A running arm, bent, swinging forward; and swinging back. */
    private val armRunForward = GuideLimb(shoulder, Point(-0.48f, -0.60f), Point(-0.36f, -0.86f))
    private val armRunBack = GuideLimb(shoulder, Point(-0.50f, -0.56f), Point(-0.56f, -0.18f), upperBack = true)

    /** Elbows pulled back by the ribs, as the heels kick up. */
    private val armRowBack = GuideLimb(shoulder, Point(-0.54f, -0.58f), Point(-0.52f, -0.84f), upperBack = true)

    /** Hands low beside the hips, gripping a skipping rope with elbows tucked in. */
    private val armRope = GuideLimb(shoulder, Point(-0.50f, -0.54f), Point(-0.68f, -0.44f))

    /** Hands reaching down toward the shins, as the trunk tips forward. */
    private val armReachLow = GuideLimb(Point(-0.36f, -0.74f), Point(-0.40f, -0.28f), Point(-0.36f, 0.20f))

    /** Holding the foot of a leg bent up behind, for a standing quad stretch. */
    private val armHoldFoot = GuideLimb(shoulder, Point(-0.58f, -0.54f), Point(-0.42f, -0.08f), lowerBack = true)

    /** Lying down: the head resting in both hands, or the hands beside it, the elbows wide. */
    private val headCradled = ArmAim.Holding(Hold.HEAD, Vec3(0.12f, 0.05f, -0.07f), Vec3(1f, 0.1f, 0.15f))
    private val handsAtTemples = ArmAim.Holding(Hold.HEAD, Vec3(0.17f, 0.06f, 0.03f), Vec3(1f, 0f, -0.2f))

    /** Both hands meeting the knee that comes up on the screen's left. */
    private val armToOwnKnee = armPullDown.copy(aim = ArmAim.Holding(Hold.SAME_KNEE, Vec3(0.08f, 0.10f, 0.02f), Vec3(1f, -0.4f, 0f)))
    private val armToOtherKnee = armPullDown.copy(aim = ArmAim.Holding(Hold.OTHER_KNEE, Vec3(0f, 0.10f, 0.02f), Vec3(1f, -0.4f, 0f)))

    private val legStand = GuideLimb(hip, Point(-0.25f, 0.85f), Point(-0.28f, 1.70f))
    private val legWide = GuideLimb(hip, Point(-0.52f, 0.72f), Point(-0.82f, 1.44f))
    private val legHipWidth = GuideLimb(hip, Point(-0.34f, 0.84f), Point(-0.44f, 1.68f))

    /** Knee driven up in front to hip height, shin hanging down. */
    private val legKneeUp = GuideLimb(hip, Point(-0.28f, -0.16f), Point(-0.27f, 0.66f))

    /** A jogging knee, lifted about halfway. */
    private val legKneeJog = GuideLimb(hip, Point(-0.27f, 0.34f), Point(-0.29f, 1.14f))

    /** Knee lifted up and out to the side, for a standing side crunch. */
    private val legKneeSide = GuideLimb(hip, Point(-0.70f, -0.28f), Point(-0.80f, 0.52f))

    /** Knee lifted across the body toward the other elbow. */
    private val legKneeAcross = GuideLimb(hip, Point(-0.10f, -0.18f), Point(-0.20f, 0.64f))
    private val legSquat = GuideLimb(hip, Point(-0.56f, 0.42f), Point(-0.36f, 1.18f))
    private val legHalfSquat = GuideLimb(hip, Point(-0.46f, 0.62f), Point(-0.40f, 1.44f))

    /** Heel kicked up behind toward the seat, thigh still pointing down. */
    private val legHeelUp = GuideLimb(hip, Point(-0.24f, 0.85f), Point(-0.26f, 0.44f), lowerBack = true)

    /** The knee folded right up, for a hand to hold the foot behind the seat. */
    private val armOnFoot = armHoldFoot.copy(aim = ArmAim.Holding(Hold.SAME_ANKLE, Vec3(0.02f, 0.07f, -0.02f), Vec3(0.5f, 0f, -1f)))

    /** The bent leg of a standing quad stretch: the heel pulled right up to the seat. */
    private val legQuadStretch = GuideLimb(hip, Point(-0.24f, 0.85f), Point(-0.25f, 0.20f), lowerBack = true)

    /** The front leg of a lunge, knee bent over the foot; and the back leg, knee dropping toward the floor. */
    private val legLungeFront = GuideLimb(hip, Point(-0.34f, 0.40f), Point(-0.36f, 1.22f))
    private val legLungeBack = GuideLimb(hip, Point(-0.30f, 0.66f), Point(-0.32f, 1.02f), upperBack = true, lowerBack = true)

    /** A straight leg kicked up in front toward hip height, pointing at the viewer. */
    private val legKickForward = GuideLimb(hip, Point(-0.24f, 0.30f), Point(-0.25f, 0.60f), lowerForward = true)

    /** A leg stepped out wide to the side, toe touching the floor. */
    private val legStepOut = GuideLimb(hip, Point(-0.62f, 0.78f), Point(-0.98f, 1.52f))

    /** A leg reaching back and out on a diagonal behind the body. */
    private val legReachBack = GuideLimb(hip, Point(-0.56f, 0.64f), Point(-0.94f, 1.22f), upperBack = true, lowerBack = true)

    /** Side-to-side squat: the bent leg the hips sink over, and the straight leg reaching out to the other side. */
    private val legLateralBent = GuideLimb(hip, Point(-0.66f, 0.42f), Point(-0.44f, 1.12f))
    private val legLateralStraight = GuideLimb(hip.mirrored(), Point(0.82f, 0.52f), Point(1.42f, 1.04f))

    /** A wide squat with one foot stepped out: the planted leg and the stepping one. */
    private val legStepSquatPlanted = GuideLimb(hip, Point(-0.52f, 0.46f), Point(-0.40f, 1.24f))
    private val legStepSquatOut = GuideLimb(hip.mirrored(), Point(0.74f, 0.44f), Point(0.98f, 1.20f))

    private fun GuideLimb.m() = mirrored()

    private val behindHeadHand = GuideHand(knuckles = 0.25f, joints = 0.28f, palm = GuideHand.FRONT)

    val STAND = PoseGuide.REST
    val CALF_RAISE_TOP = PoseGuide.REST.withFeet(FootPose.TIPTOE)
    val STAR = PoseGuide.VICTORY_STAR
    val REACH_HIGH = PoseGuide.HIGH
    val STAND_HANDS_HEAD = front(armBehindHead, armBehindHead.m(), legStand, legStand.m()).withHands(behindHeadHand)
    val OPEN_HANDS_HEAD = front(armBehindHead, armBehindHead.m(), legHipWidth, legHipWidth.m()).withHands(behindHeadHand)
    val SQUAT_HANDS_HEAD = front(armBehindHead, armBehindHead.m(), legSquat, legSquat.m()).withHands(behindHeadHand).copy(torsoPitch = 18f)
    val SQUAT_CHEST = front(armChest, armChest.m(), legSquat, legSquat.m()).withHands(GuideHand.FIST_IN).copy(torsoPitch = 18f)
    val HALF_SQUAT_CHEST = front(armChest, armChest.m(), legHalfSquat, legHalfSquat.m()).withHands(GuideHand.FIST_IN).copy(torsoPitch = 12f)

    /** Knee up and out to the elbow on the same side (the screen-left side), the trunk bending toward it. */
    val SIDE_CRUNCH = front(armElbowDown, armBehindHead.m(), legKneeSide, legStand.m())
        .withHands(behindHeadHand)
        .copy(headTilt = -12f, leftFoot = FootPose.POINTED)
        .leaning(-12f)

    /** The same crunch as it is shown: the knee out to the side, and the elbow come down to touch it. */
    val SIDE_CRUNCH_SHOWN = front(
        armElbowDown.copy(aim = ArmAim.Holding(Hold.HEAD, Vec3(0.12f, -0.03f, 0.05f), Vec3(0.35f, -1f, 0.35f))), armBehindHead.m(),
        GuideLimb(hip, Point(-0.78f, -0.50f), Point(-0.92f, 0.28f)), legStand.m(),
    ).withHands(behindHeadHand).copy(torsoPitch = 8f, headTilt = -10f, leftFoot = FootPose.POINTED).leaning(-31f)

    /** The screen-left knee lifted across to the screen-right elbow, the trunk turning toward it. */
    val CROSS_CRUNCH = front(armBehindHead, armElbowAcross.m(), legKneeAcross, legStand.m())
        .withHands(behindHeadHand)
        .copy(torsoYaw = -22f, leftFoot = FootPose.POINTED)
        .leaning(-6f)

    /** The same crunch as it is shown: the elbow brought forward and down to the knee. */
    val CROSS_CRUNCH_SHOWN = front(
        armBehindHead, armElbowAcross.m().copy(aim = ArmAim.Holding(Hold.HEAD, Vec3(0.12f, -0.03f, 0.05f), Vec3(-0.1f, -1f, 0.6f))),
        GuideLimb(hip, Point(-0.12f, -0.42f), Point(-0.18f, 0.36f)), legStand.m(),
    ).withHands(behindHeadHand).copy(torsoYaw = -36f, torsoPitch = 32f, leftFoot = FootPose.POINTED).leaning(-6f)

    val SQUAT_TOES = front(armForward, armForward.m(), legStand, legStand.m()).withHands(GuideHand.OPEN.copy(palm = GuideHand.DOWN))

    /** A-skip: the screen-left knee driven high, the opposite arm swinging forward. */
    val A_SKIP = front(armRunBack, armRunForward.m(), legKneeUp, legStand.m())
        .withHands(GuideHand.FIST_IN)
        .copy(leftFoot = FootPose.POINTED)

    /** Jogging on the spot: the screen-left knee lifted, arms swinging opposite. */
    val JOG = front(armRunBack, armRunForward.m(), legKneeJog, legStand.m())
        .withHands(GuideHand.FIST_IN)
        .copy(leftFoot = FootPose.POINTED)

    /** Marching: the screen-left knee up, the arms swinging. */
    val MARCH = WorkoutGuides.KNEE_UP_LEFT

    /** The screen-left leg kicked straight up in front, the other hand reaching for its toes. */
    val FRONT_KICK = front(armWide, GuideLimb(shoulder.mirrored(), Point(0.12f, -0.66f), Point(-0.12f, -0.34f)), legKickForward, legStand.m())
        .withHands(GuideHand.OPEN.copy(palm = GuideHand.DOWN))
        .copy(torsoYaw = -16f, leftFoot = FootPose.POINTED)

    /** The same kick as it is shown: the leg up to the hand, the shoulder turned toward the toes. */
    val FRONT_KICK_SHOWN = front(
        armWide,
        GuideLimb(shoulder.mirrored(), Point(0.12f, -0.66f), Point(-0.12f, -0.34f), aim = ArmAim.Holding(Hold.OTHER_FOOT, Vec3(0f, 0.08f, -0.08f), Vec3(1f, 0f, 0f))),
        GuideLimb(hip, Point(-0.22f, -0.04f), Point(-0.21f, -0.08f), lowerForward = true),
        legStand.m(),
    ).withHands(GuideHand.OPEN.copy(palm = GuideHand.DOWN))
        .copy(torsoYaw = -28f, torsoPitch = 28f, headPitch = -8f, leftFoot = FootPose.FLAT)

    val ROPE_DOWN = front(armRope, armRope.m(), legStand, legStand.m()).withHands(GuideHand.FIST_IN)
    val ROPE_UP = front(
        GuideLimb(shoulder, Point(-0.52f, -0.56f), Point(-0.72f, -0.52f)),
        GuideLimb(shoulder.mirrored(), Point(0.52f, -0.56f), Point(0.72f, -0.52f)),
        GuideLimb(hip, Point(-0.26f, 0.80f), Point(-0.28f, 1.62f)),
        GuideLimb(hip.mirrored(), Point(0.26f, 0.80f), Point(0.28f, 1.62f)),
    ).withHands(GuideHand.FIST_IN).withFeet(FootPose.TIPTOE)

    /**
     * Reverse lunge and toe touch: the screen-right leg reaching back, the trunk tipped forward, the screen-right hand
     * reaching down across to the front foot and the other arm swinging back.
     */
    val LUNGE_TOE_TOUCH = PoseGuide(
        GuideLimb(Point(-0.36f, -0.74f), Point(-0.58f, -0.34f), Point(-0.66f, 0.10f), upperBack = true),
        GuideLimb(Point(0.36f, -0.74f), Point(0.12f, -0.36f), Point(-0.16f, 0.02f)),
        legHalfSquat,
        legReachBack.m(),
        torsoYaw = -16f,
    ).withHands(GuideHand.OPEN.copy(palm = GuideHand.DOWN))

    /**
     * The same lunge as it is shown: one long step straight back, the chest over the front thigh and the hand on the
     * front toes. Seen from the front most of it points at the viewer, so the form check keeps the flat pose above.
     */
    val LUNGE_TOE_TOUCH_SHOWN = front(
        GuideLimb(shoulder, Point(-0.46f, -0.62f), Point(-0.50f, -0.22f), upperBack = true, lowerBack = true),
        GuideLimb(shoulder.mirrored(), Point(0.22f, -0.54f), Point(0.02f, -0.10f), aim = ArmAim.Holding(Hold.OTHER_FOOT, Vec3(0.02f, 0.13f, -0.06f), Vec3(1f, 0f, 0f))),
        GuideLimb(hip, Point(-0.34f, 0.26f), Point(-0.36f, 1.08f)),
        legLungeBack.m(),
    ).withHands(GuideHand.OPEN.copy(palm = GuideHand.BACK))
        .copy(torsoPitch = 98f, headPitch = -16f, rightFoot = FootPose.TUCKED_TOES)

    val SIDE_SQUAT_WIDE = front(armChest, armChest.m(), legWide, legWide.m()).withHands(GuideHand.FIST_IN).withFeet(FootPose.TURNED_OUT).copy(torsoPitch = 14f)

    /** The hips sunk over the bent screen-left knee, the screen-right leg straight out to the side. */
    val SIDE_SQUAT = front(armChest, armChest.m(), legLateralBent, legLateralStraight).withHands(GuideHand.FIST_IN).withFeet(FootPose.TURNED_OUT).copy(torsoPitch = 14f)

    // Low-impact cardio.

    /** Arms reaching up, ready to pull down to the rising knee. */
    val KNEE_TO_HANDS = front(armToOwnKnee, armToOtherKnee.m(), legKneeUp, legStand.m())
        .withHands(GuideHand.FIST_IN)
        .copy(leftFoot = FootPose.POINTED, torsoPitch = 12f)
    val HEEL_UP = front(armRowBack, armRowBack.m(), legHeelUp, legStand.m())
        .withHands(GuideHand.FIST_IN)
        .copy(leftFoot = FootPose.POINTED)
    val ARMS_FORWARD = front(armForward, armForward.m(), legStand, legStand.m()).withHands(GuideHand.OPEN.copy(palm = GuideHand.DOWN))
    val ARMS_WIDE = front(armWide, armWide.m(), legStand, legStand.m()).withHands(GuideHand.OPEN.copy(palm = GuideHand.FRONT))
    val DIP = front(armChest, armChest.m(), legHalfSquat, legHalfSquat.m()).withHands(GuideHand.FIST_IN)

    val GUARD = front(armGuard, armGuard.m(), legHipWidth, legHipWidth.m()).withHands(GuideHand.FIST_FRONT)

    /** The screen-left fist hooking across at shoulder height. */
    val HOOK = front(armHook, armGuard.m(), legHipWidth, legHipWidth.m())
        .copy(leftHand = GuideHand.FIST_DOWN, rightHand = GuideHand.FIST_FRONT, torsoYaw = 22f, headYaw = 8f)
        .leaning(4f)

    /** The screen-left knee driven up as that fist pulls down to meet it. */
    val HOOK_KNEE = front(armToOwnKnee, armGuard.m(), legKneeUp, legStand.m())
        .copy(torsoPitch = 10f, leftHand = GuideHand.FIST_IN, rightHand = GuideHand.FIST_FRONT, leftFoot = FootPose.POINTED)

    /** A straight punch with the screen-left fist, the other at the chin. */
    val PUNCH = front(armPunch, armGuard.m(), legHipWidth, legHipWidth.m())
        .copy(leftHand = GuideHand.FIST_DOWN, rightHand = GuideHand.FIST_FRONT, torsoYaw = 20f, headYaw = 6f)

    val RACK_STAND = front(armRack, armRack.m(), legStand, legStand.m()).withHands(GuideHand.FIST_FRONT)

    /** Reverse lunge with the screen-right leg stepping back, both arms pressed overhead with fists. */
    val LUNGE_PRESS = front(armOverhead, armOverhead.m(), legLungeFront, legLungeBack.m())
        .withHands(GuideHand.FIST_FRONT)
        .copy(rightFoot = FootPose.TUCKED_TOES)

    /** Sitting back with the trunk tipped forward, hands reaching toward the shins. */
    val LOW_TOUCH = PoseGuide(armReachLow, armReachLow.m(), legHalfSquat, legHalfSquat.m())
        .withHands(GuideHand.OPEN.copy(palm = GuideHand.SCREEN_RIGHT))

    /** Standing on the screen-right leg, the screen-left knee driven up, arms pulling down past the hips. */
    val TOUCH_KNEE = front(armRunBack, armRunBack.m(), legKneeUp, legStand.m())
        .withHands(GuideHand.FIST_IN)
        .copy(leftFoot = FootPose.POINTED)

    /** Wide squat, the screen-right foot stepped out, fists up in guard. */
    val STEP_SQUAT = front(armGuard, armGuard.m(), legStepSquatPlanted, legStepSquatOut)
        .withHands(GuideHand.FIST_FRONT)
        .withFeet(FootPose.TURNED_OUT)
        .copy(torsoPitch = 16f)

    /** The screen-left heel kicked up behind as the screen-right fist punches across. */
    val HAMSTRING_PUNCH = front(armGuard, armPunch.m(), legHeelUp, legHipWidth.m())
        .copy(leftHand = GuideHand.FIST_FRONT, rightHand = GuideHand.FIST_DOWN, torsoYaw = -20f, headYaw = -6f, leftFoot = FootPose.POINTED)

    // Heart health.

    private val legPlantedWide = GuideLimb(hip, Point(-0.48f, 0.76f), Point(-0.74f, 1.52f))
    private val legClose = GuideLimb(hip, Point(-0.30f, 0.80f), Point(-0.24f, 1.60f))
    private val legSteppedWide = GuideLimb(hip, Point(-0.46f, 0.761f), Point(-0.68f, 1.533f))
    private val armRunForwardLow = GuideLimb(shoulder, Point(-0.50f, -0.58f), Point(-0.30f, -0.78f))

    /** Feet wide, the chest turned as the screen-left hand sweeps across at shoulder height and the other arm goes back. */
    val REACH_ACROSS = front(
        GuideLimb(shoulder, Point(0.06f, -0.94f), Point(0.52f, -0.98f), aim = ArmAim.Along(Vec3(-0.62f, 0f, 0.78f), Vec3(-0.92f, 0.04f, 0.40f))),
        GuideLimb(shoulder.mirrored(), Point(0.68f, -0.62f), Point(0.92f, -0.24f), upperBack = true, lowerBack = true),
        legPlantedWide, legPlantedWide.m(),
    ).withHands(GuideHand.OPEN.copy(palm = GuideHand.DOWN)).copy(torsoYaw = 34f, headYaw = 10f)
    val WIDE_STANCE = front(armDown, armDown.m(), legPlantedWide, legPlantedWide.m())

    /** Both hands clasped, up over the screen-right shoulder. */
    val CHOP_HIGH = front(
        GuideLimb(shoulder, Point(0.00f, -1.30f), Point(0.34f, -1.58f), aim = ArmAim.Along(Vec3(-0.70f, 0.50f, 0.52f), Vec3(-0.66f, 0.72f, 0.16f))),
        GuideLimb(shoulder.mirrored(), Point(0.62f, -1.40f), Point(0.44f, -1.62f), aim = ArmAim.Along(Vec3(0.42f, 0.72f, 0.50f), Vec3(-0.50f, 0.76f, 0.10f))),
        legStand, legStand.m(),
    ).withHands(GuideHand.FIST_IN).copy(torsoYaw = 16f, headYaw = 6f)

    /** The clasped hands chopped down past the screen-left knee as it comes up. */
    val CHOP_KNEE = front(
        armPullDown.copy(aim = ArmAim.Holding(Hold.SAME_KNEE, Vec3(0.17f, 0.05f, 0.04f), Vec3(1f, -0.2f, -0.2f))),
        GuideLimb(shoulder.mirrored(), Point(0.10f, -0.66f), Point(-0.30f, -0.34f), aim = ArmAim.Holding(Hold.OTHER_KNEE, Vec3(-0.10f, 0.12f, 0.05f), Vec3(1f, -0.4f, 0f))),
        legKneeUp, legStand.m(),
    ).withHands(GuideHand.FIST_IN).copy(leftFoot = FootPose.POINTED, torsoPitch = 12f, torsoYaw = -18f)

    /** The hips sent back over soft knees, the trunk tipped forward and both arms swung back. */
    val SWING_LOW = front(
        GuideLimb(shoulder, Point(-0.46f, -0.62f), Point(-0.50f, -0.22f), upperBack = true, lowerBack = true, aim = ArmAim.Along(Vec3(0.16f, -0.42f, -0.90f), Vec3(0.10f, -0.20f, -0.98f))),
        GuideLimb(shoulder.mirrored(), Point(0.46f, -0.62f), Point(0.50f, -0.22f), upperBack = true, lowerBack = true, aim = ArmAim.Along(Vec3(0.16f, -0.42f, -0.90f), Vec3(0.10f, -0.20f, -0.98f))),
        legHalfSquat, legHalfSquat.m(),
    ).withHands(GuideHand.RELAXED_IN).copy(torsoPitch = 52f, headPitch = -20f)

    /** Swung up tall onto the toes, the arms overhead. */
    val SWING_HIGH = front(armOverhead, armOverhead.m(), legHipWidth, legHipWidth.m()).withHands(GuideHand.OPEN.copy(palm = GuideHand.SCREEN_RIGHT)).withFeet(FootPose.TIPTOE)

    /** Running arms over feet stepped close, one wide, both wide. */
    val STEPS_IN = front(armRunBack, armRunForwardLow.m(), legClose, legClose.m()).withHands(GuideHand.FIST_IN).copy(torsoPitch = 8f)
    val STEP_ONE_WIDE = front(armRunForwardLow, armRunForwardLow.m(), legSteppedWide, legClose.m()).withHands(GuideHand.FIST_IN).copy(torsoPitch = 8f)
    val STEPS_WIDE = front(armRunForwardLow, armRunBack.m(), legSteppedWide, legSteppedWide.m()).withHands(GuideHand.FIST_IN).copy(torsoPitch = 8f)
    val STEP_ONE_IN = front(armRunForwardLow, armRunForwardLow.m(), legClose, legSteppedWide.m()).withHands(GuideHand.FIST_IN).copy(torsoPitch = 8f)

    private val armPunchSide = limb(shoulder, -92f, UPPER_ARM, -90f, FOREARM)

    /** Punches from a wide stance: the screen-left fist straight ahead, and out to its own side. */
    val PUNCH_AHEAD = PUNCH.copy(leftLeg = legPlantedWide, rightLeg = legPlantedWide.m())
    val PUNCH_SIDE = front(armPunchSide, armGuard.m(), legPlantedWide, legPlantedWide.m())
        .copy(leftHand = GuideHand.FIST_DOWN, rightHand = GuideHand.FIST_FRONT, torsoYaw = -10f, headYaw = -26f)
    val WIDE_GUARD = GUARD.copy(leftLeg = legPlantedWide, rightLeg = legPlantedWide.m())

    /** A squat with the screen-right foot stepped out, both hands low between the knees as if holding a ball. */
    val HOOP_LOW = front(
        GuideLimb(shoulder, Point(-0.46f, -0.54f), Point(-0.20f, -0.16f)), GuideLimb(shoulder.mirrored(), Point(0.46f, -0.54f), Point(0.20f, -0.16f)),
        legStepSquatPlanted, legStepSquatOut,
    ).withHands(GuideHand.OPEN.copy(palm = GuideHand.SCREEN_RIGHT)).withFeet(FootPose.TURNED_OUT).copy(torsoPitch = 26f, headPitch = -10f)

    /** The shot: feet together, up on the toes, hands high. */
    val HOOP_HIGH = front(armOverhead, armOverhead.m(), legStand, legStand.m())
        .withHands(GuideHand.OPEN.copy(palm = GuideHand.FRONT, bend = 30f)).withFeet(FootPose.TIPTOE)

    /** The screen-left foot stepped across in front of the other, both knees soft. */
    val CROSS_STEP = front(
        armRunBack, armRunForwardLow.m(),
        GuideLimb(hip, Point(-0.02f, 0.74f), Point(0.20f, 1.50f)), GuideLimb(hip.mirrored(), Point(0.15f, 0.82f), Point(0.02f, 1.62f)),
    ).withHands(GuideHand.FIST_IN).copy(torsoPitch = 10f)

    /** Standing on the leg that stepped across, the screen-right knee driven up. */
    val CROSS_KNEE = front(armRunForward, armRunBack.m(), legStand, legKneeUp.m())
        .withHands(GuideHand.FIST_IN).copy(rightFoot = FootPose.POINTED)

    /** Marching with the arms thrown up in a V, and gathered at the shoulders between. */
    val VICTORY_UP = front(armOverheadV, armOverheadV.m(), legKneeJog, legStand.m())
        .withHands(GuideHand.OPEN.copy(spread = 0.25f, palm = GuideHand.FRONT)).copy(leftFoot = FootPose.POINTED)
    val VICTORY_DOWN = front(armRack, armRack.m(), legStand, legStand.m()).withHands(GuideHand.FIST_FRONT)

    /** The screen-left leg stepped out to the side, arms up in a V. */
    val STAR_STEP = front(armOverheadV, armOverheadV.m(), legStepOut, legStand.m())
        .withHands(GuideHand.OPEN.copy(spread = 0.25f, palm = GuideHand.FRONT))

    /** A side step: the screen-left foot out, the other closing in to tap it. */
    val STEP_TOUCH = front(
        GuideLimb(shoulder, Point(-0.62f, -0.62f), Point(-0.70f, -0.16f)),
        GuideLimb(shoulder.mirrored(), Point(0.40f, -0.52f), Point(0.30f, -0.06f)),
        GuideLimb(hip, Point(-0.42f, 0.84f), Point(-0.60f, 1.68f)),
        GuideLimb(hip.mirrored(), Point(0.10f, 0.84f), Point(-0.06f, 1.66f)),
    ).withHands(GuideHand.RELAXED_IN)

    /** The side step as it is shown: the body stands over the foot that stepped, the other one taps beside it. */
    val STEP_TOUCH_SHOWN = STEP_TOUCH.copy(
        leftLeg = legStand, rightLeg = GuideLimb(hip.mirrored(), Point(0.16f, 0.83f), Point(0f, 1.64f)), rightFoot = FootPose.TIPTOE,
    )

    /** Between two side steps: both feet down, wide apart. */
    val STEP_TOUCH_WIDE = STEP_TOUCH.lerp(STEP_TOUCH.mirrored(), 0.5f)
        .copy(leftLeg = STEP_TOUCH.leftLeg, rightLeg = STEP_TOUCH.leftLeg.m())

    /** Standing quad stretch: the screen-left heel held up behind, the other arm out for balance. */
    val QUAD_STRETCH = front(armOnFoot, armWide.m(), legQuadStretch, legStand.m())
        .copy(leftHand = GuideHand.FIST_IN, rightHand = GuideHand.OPEN.copy(palm = GuideHand.DOWN), leftFoot = FootPose.POINTED)

    /** A forward fold, hanging: the trunk folded down toward the viewer, arms hanging to the floor, knees soft. */
    val FORWARD_HANG = PoseGuide(
        GuideLimb(Point(-0.34f, 0.18f), Point(-0.34f, 0.66f), Point(-0.32f, 1.12f)),
        GuideLimb(Point(0.34f, 0.18f), Point(0.34f, 0.66f), Point(0.32f, 1.12f)),
        GuideLimb(hip, Point(-0.26f, 0.84f), Point(-0.30f, 1.68f)),
        GuideLimb(hip.mirrored(), Point(0.26f, 0.84f), Point(0.30f, 1.68f)),
    ).withHands(GuideHand.RELAXED_IN)

    // ---- Side-on, facing the screen's right. Both arms start at the shoulder point, both legs at the hip. ----

    /** The shoulder point for a trunk pointing [degrees] from the hips (180 upright, 90 face down, -90 on the back). */
    private fun trunk(degrees: Float) = toward(centre, degrees, 1f)

    private fun side(nearArm: GuideLimb, farArm: GuideLimb, nearLeg: GuideLimb, farLeg: GuideLimb) =
        PoseGuide(nearArm, farArm, nearLeg, farLeg, view = GuideView.FACING_RIGHT)

    private fun sideArm(shoulder: Point, upperDegrees: Float, lowerDegrees: Float) =
        limb(shoulder, upperDegrees, UPPER_ARM, lowerDegrees, FOREARM)

    private fun sideLeg(upperDegrees: Float, lowerDegrees: Float) = limb(centre, upperDegrees, THIGH, lowerDegrees, SHIN)

    private fun legTo(knee: Point, ankle: Point) = GuideLimb(centre, knee, ankle)

    private val standShoulder = trunk(180f)
    private val sideStandArm = sideArm(standShoulder, 4f, 4f)
    private val sideStandLeg = sideLeg(1f, -1f)
    val SIDE_STAND = side(sideStandArm, sideStandArm, sideStandLeg, sideStandLeg)
        .withHands(GuideHand.RELAXED_IN)

    /** A deep crouch, trunk tipped well forward, palms flat on the floor in front of the feet. */
    private val crouchShoulder = trunk(110f)
    private val crouchArm = GuideLimb(crouchShoulder, Point(0.98f, 0.14f), Point(1.00f, 0.62f))
    private val crouchLeg = legTo(Point(0.82f, -0.24f), Point(0.52f, 0.56f))
    val CROUCH = side(crouchArm, crouchArm, crouchLeg, crouchLeg)
        .withSameHands(GuideHand.FLOOR_PALM)
        .withFeet(FootPose.TUCKED_TOES)
        .copy(headPitch = -14f)

    /** High plank: palms flat under the shoulders, toes tucked under, body in one line. */
    private val plankShoulder = trunk(104f)
    private val plankArm = GuideLimb(plankShoulder, Point(0.97f, 0.25f), Point(0.97f, 0.74f))
    private val plankLeg = legTo(Point(-0.82f, 0.25f), Point(-1.64f, 0.50f))
    val PLANK = side(plankArm, plankArm, plankLeg, plankLeg)
        .withSameHands(GuideHand.FLOOR_PALM)
        .withFeet(FootPose.TUCKED_TOES)
        .copy(headPitch = -14f)

    /** Standard push-up bottom: rigid plank line close to floor, elbows bent ~80° tucked behind shoulders. */
    private val pushUpBotShoulder = trunk(96f)
    private val pushUpBotArm = GuideLimb(pushUpBotShoulder, Point(0.505f, -0.180f), Point(0.525f, 0.300f))
    private val pushUpBotLeg = legTo(Point(-0.855f, 0.090f), Point(-1.710f, 0.180f))
    val PUSH_UP_BOTTOM = side(pushUpBotArm, pushUpBotArm, pushUpBotLeg, pushUpBotLeg)
        .withSameHands(GuideHand.FLOOR_PALM)
        .withFeet(FootPose.TUCKED_TOES)
        .copy(headPitch = -14f)

    /** Knee push-up top: knees on mat, ankles raised behind, straight line from knees to shoulders, arms locked. */
    private val kneePushTopShoulder = trunk(118f)
    private val kneePushTopArm = GuideLimb(kneePushTopShoulder, Point(0.883f, 0.031f), Point(0.883f, 0.511f))
    private val kneePushTopLeg = legTo(Point(-0.759f, 0.404f), Point(-1.42f, -0.14f))
    val KNEE_PUSH_UP_TOP = side(kneePushTopArm, kneePushTopArm, kneePushTopLeg, kneePushTopLeg)
        .withSameHands(GuideHand.FLOOR_PALM)
        .withFeet(FootPose.POINTED)
        .copy(headPitch = -14f)

    /** Knee push-up bottom: chest lowered toward mat with straight hips and elbows tucked back. */
    private val kneePushBotShoulder = trunk(100f)
    private val kneePushBotArm = GuideLimb(kneePushBotShoulder, Point(0.500f, -0.260f), Point(0.520f, 0.220f))
    private val kneePushBotLeg = legTo(Point(-0.847f, 0.149f), Point(-1.46f, -0.46f))
    val KNEE_PUSH_UP_BOTTOM = side(kneePushBotArm, kneePushBotArm, kneePushBotLeg, kneePushBotLeg)
        .withSameHands(GuideHand.FLOOR_PALM)
        .withFeet(FootPose.POINTED)
        .copy(headPitch = -14f)

    /** Incline push-up top: body straight at ~45°, hands pressing into a sturdy bench or counter. */
    private val inclineTopShoulder = trunk(134f)
    private val inclineTopArm = sideArm(inclineTopShoulder, 44f, 44f)
    private val inclineTopLeg = sideLeg(-46f, -46f)
    val INCLINE_PUSH_UP_TOP = side(inclineTopArm, inclineTopArm, inclineTopLeg, inclineTopLeg)
        .withSameHands(GuideHand.FLOOR_PALM)
        .withFeet(FootPose.TUCKED_TOES)
        .copy(headPitch = -10f)

    /** Incline push-up bottom: chest lowers toward bench, elbows bent back ~80°. */
    private val inclineBotShoulder = trunk(118f)
    private val inclineBotArm = sideArm(inclineBotShoulder, -58f, 36f)
    private val inclineBotLeg = sideLeg(-62f, -62f)
    val INCLINE_PUSH_UP_BOTTOM = side(inclineBotArm, inclineBotArm, inclineBotLeg, inclineBotLeg)
        .withSameHands(GuideHand.FLOOR_PALM)
        .withFeet(FootPose.TUCKED_TOES)
        .copy(headPitch = -10f)

    /** Wall push-up top: standing leaned gently toward a wall, arms straight at chest height. */
    private val wallPushHand = GuideHand(knuckles = 0.04f, joints = 0.05f, spread = 0.18f, bend = 72f, palm = GuideHand.DOWN)
    private val wallTopShoulder = trunk(162f)
    private val wallTopArm = sideArm(wallTopShoulder, 88f, 88f)
    private val wallTopLeg = sideLeg(-16f, -16f)
    val WALL_PUSH_UP_TOP = side(wallTopArm, wallTopArm, wallTopLeg, wallTopLeg)
        .withSameHands(wallPushHand)
        .withFeet(FootPose.FLAT)

    /** Wall push-up bottom: body leans closer to wall as elbows bend down and back ~76°. */
    private val wallBotShoulder = trunk(144f)
    private val wallBotArm = sideArm(wallBotShoulder, -18f, 86f)
    private val wallBotLeg = sideLeg(-34f, -34f)
    val WALL_PUSH_UP_BOTTOM = side(wallBotArm, wallBotArm, wallBotLeg, wallBotLeg)
        .withSameHands(wallPushHand)
        .withFeet(FootPose.FLAT)

    /** Forearm plank on knees: gentler core hold before full forearm plank. */
    private val kneePlankShoulder = Point(0.996f, -0.087f)
    private val kneePlankArm = GuideLimb(kneePlankShoulder, Point(0.996f, 0.413f), Point(1.476f, 0.413f))
    private val kneePlankLeg = legTo(Point(-0.82f, 0.26f), Point(-1.48f, -0.28f))
    val KNEE_PLANK = side(kneePlankArm, kneePlankArm, kneePlankLeg, kneePlankLeg)
        .withHands(GuideHand.FIST_IN)
        .withFeet(FootPose.POINTED)
        .copy(headPitch = -12f)

    /** Halfway into a slow burpee: the near leg stepped back, the far knee still bent under the body. */
    val CROUCH_STEP_BACK = side(crouchArm, crouchArm, legTo(Point(-0.80f, 0.30f), Point(-1.58f, 0.62f)), crouchLeg)
        .withSameHands(GuideHand.FLOOR_PALM)
        .withFeet(FootPose.TUCKED_TOES)
        .copy(headPitch = -14f)

    /** High plank with the feet walked in toward the hands, knees bent near the floor. */
    private val plankInShoulder = trunk(108f)
    private val plankInArm = GuideLimb(plankInShoulder, Point(0.96f, 0.17f), Point(0.97f, 0.66f))
    private val plankInLeg = legTo(Point(-0.52f, 0.68f), Point(-1.34f, 0.43f))
    val PLANK_FEET_IN = side(plankInArm, plankInArm, plankInLeg, plankInLeg)
        .withSameHands(GuideHand.FLOOR_PALM)
        .withFeet(FootPose.TUCKED_TOES)
        .copy(headPitch = -12f)

    /** High plank with the near hand lifted, stepping sideways. */
    val PLANK_HAND_STEP = side(GuideLimb(plankShoulder, Point(1.05f, 0.18f), Point(1.10f, 0.62f)), plankArm, plankLeg, plankLeg)
        .withSameHands(GuideHand.FLOOR_PALM)
        .withFeet(FootPose.TUCKED_TOES)
        .copy(headPitch = -14f)

    /** Forearm plank: elbows under the shoulders, forearms and fists on the floor, toes tucked under. */
    private val forearmShoulder = Point(0.996f, -0.087f)
    private val forearmArm = GuideLimb(forearmShoulder, Point(0.996f, 0.413f), Point(1.476f, 0.413f))
    private val forearmLeg = legTo(Point(-0.86f, 0.044f), Point(-1.72f, 0.088f))
    val FOREARM_PLANK = side(forearmArm, forearmArm, forearmLeg, forearmLeg)
        .withHands(GuideHand.FIST_IN)
        .withFeet(FootPose.TUCKED_TOES)
        .copy(headPitch = -12f)

    /** A standing forward fold, hinged cleanly at the hips over straight legs, palms reaching the floor. */
    private val foldShoulder = trunk(32f)
    private val foldArm = GuideLimb(foldShoulder, Point(0.54f, 1.34f), Point(0.55f, 1.82f))
    private val foldLeg = sideLeg(20f, -22f)
    val FOLD = side(foldArm, foldArm, foldLeg, foldLeg)
        .withSameHands(GuideHand.FLOOR_PALM)
        .withFeet(FootPose.FLAT)
        .copy(pelvisPitch = 104f, headPitch = 14f)

    /** On hands and knees: palms flat under the shoulders, knees under the hips, tops of feet on the mat. */
    private val tableShoulder = Point(0.998f, -0.035f)
    private val tableArm = GuideLimb(tableShoulder, Point(1.0f, 0.455f), Point(1.0f, 0.935f))
    private val kneelLeg = legTo(Point(0f, 0.86f), Point(-0.84f, 0.80f))
    val TABLETOP = side(tableArm, tableArm, kneelLeg, kneelLeg)
        .withSameHands(GuideHand.FLOOR_PALM)
        .withFeet(FootPose.POINTED)
        .copy(headPitch = -12f)

    /** Donkey kick: the near leg lifted behind, knee bent, sole pushing straight up to the ceiling. */
    val DONKEY_KICK = side(tableArm, tableArm, legTo(Point(-0.84f, -0.18f), Point(-0.90f, -1.03f)), kneelLeg)
        .withSameHands(GuideHand.FLOOR_PALM)
        .copy(leftFoot = FootPose.FLAT, rightFoot = FootPose.POINTED, headPitch = -12f)

    /** Bird dog: the near arm reaching forward (thumb up) and the far leg back, supporting palm flat on mat. */
    val BIRD_DOG = side(
        GuideLimb(tableShoulder, Point(1.50f, -0.10f), Point(1.98f, -0.14f)),
        tableArm,
        kneelLeg,
        legTo(Point(-0.86f, -0.06f), Point(-1.72f, -0.10f)),
    ).copy(
        leftHand = GuideHand.OPEN.copy(palm = GuideHand.SCREEN_RIGHT),
        rightHand = GuideHand.FLOOR_PALM,
        leftFoot = FootPose.POINTED,
        rightFoot = FootPose.POINTED,
        headPitch = -14f,
        centreShift = 0.08f,
    )

    // Face down, head to the right.

    private fun proneShoulder(chestLiftDegrees: Float) = trunk(90f + chestLiftDegrees)
    private val proneLeg = legTo(Point(-0.86f, 0.03f), Point(-1.72f, 0.06f))
    private val proneLegLifted = sideLeg(-110f, -110f)

    /** Lying face down, arms stretched out overhead along the floor, toes softly pointed. */
    private val proneFlatShoulder = proneShoulder(0f)
    private val proneReachArm = GuideLimb(proneFlatShoulder, Point(1.50f, 0.02f), Point(1.98f, 0.04f), aim = ArmAim.Along(Vec3(0.02f, -0.16f, 1f), Vec3(0f, -0.16f, 1f)))
    val PRONE_REACH = side(proneReachArm, proneReachArm, proneLeg, proneLeg)
        .withSameHands(GuideHand.MAT_DOWN)
        .withFeet(FootPose.POINTED)
        .copy(pelvisPitch = 90f)

    /** Swimmer: the near arm and the far leg lifted off the floor, each about 20 degrees. */
    val SWIMMER = side(sideArm(proneFlatShoulder, 110f, 110f), proneReachArm, proneLeg, proneLegLifted)
        .withSameHands(GuideHand.MAT_DOWN)
        .withFeet(FootPose.POINTED)
        .copy(pelvisPitch = 90f, headPitch = -10f)

    /** Back extension pull-up: pelvis grounded, chest slightly lifted, arms reaching forward. */
    private val pullReachShoulder = proneShoulder(12f)
    private val pullReachArm = GuideLimb(pullReachShoulder, Point(1.47f, -0.31f), Point(1.93f, -0.44f))
    val PRONE_Y = side(pullReachArm, pullReachArm, proneLeg, proneLeg)
        .withSameHands(GuideHand.MAT_DOWN)
        .withFeet(FootPose.POINTED)
        .copy(pelvisPitch = 90f, headPitch = -14f)

    /** ...then the chest lifted higher as fists pull elbows firmly back to the ribs. */
    private val pullShoulder = proneShoulder(24f)
    private val pullArm = GuideLimb(pullShoulder, Point(0.70f, 0.06f), Point(1.14f, -0.12f))
    val PRONE_PULL = side(pullArm, pullArm, proneLeg, proneLeg)
        .withHands(GuideHand.FIST_IN)
        .withFeet(FootPose.POINTED)
        .copy(pelvisPitch = 90f, headPitch = -18f)

    /** Back extension: face down, elbows bent out by the sides, hands cupped neatly beside the temples. */
    private fun templesArm(shoulder: Point, chestLiftDegrees: Float): GuideLimb {
        val rad = Math.toRadians(chestLiftDegrees.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        fun turn(dx: Float, dy: Float) = Point(shoulder.x + dx * c + dy * s, shoulder.y - dx * s + dy * c)
        // Elbows sit wide beside the shoulders (short in profile), wrists fold right to the ears/temples.
        return GuideLimb(shoulder, turn(-0.02f, 0.08f), turn(0.22f, 0.03f), aim = handsAtTemples)
    }

    private val backExtFlat = proneShoulder(0f)
    val PRONE_HANDS_HEAD = side(templesArm(backExtFlat, 0f), templesArm(backExtFlat, 0f), proneLeg, proneLeg)
        .withSameHands(GuideHand.OPEN.copy(palm = GuideHand.DOWN))
        .withFeet(FootPose.POINTED)
        .copy(pelvisPitch = 90f)
    private val backExtUp = proneShoulder(36f)
    val PRONE_CHEST_UP = side(templesArm(backExtUp, 34f), templesArm(backExtUp, 34f), proneLeg, proneLeg)
        .withSameHands(GuideHand.OPEN.copy(palm = GuideHand.DOWN))
        .withFeet(FootPose.POINTED)
        .copy(pelvisPitch = 90f, headPitch = -18f)

    // On the back, head to the left.

    private val supineArm = GuideLimb(Point(-1f, 0f), Point(-0.52f, 0.03f), Point(-0.06f, 0.05f), aim = KneeCareGuides.SUPINE_ARM)
    private val kneesBentLeg = GuideLimb(centre, Point(0.553f, -0.659f), Point(1.01f, 0.07f))
    private val legFlat = legTo(Point(0.86f, 0.01f), Point(1.72f, 0.03f))

    /** The upper spine curled [degrees] off the floor with pelvis grounded, hands cradled behind the head. */
    private fun crunchArms(degrees: Float): GuideLimb {
        val s = trunk(-90f - degrees)
        val ux = s.x
        val uy = s.y
        // Toward the chest's front (ceiling).
        val nx = -uy
        val ny = ux
        return GuideLimb(
            s,
            Point(s.x + 0.14f * ux + 0.36f * nx, s.y + 0.14f * uy + 0.36f * ny),
            Point(s.x + 0.36f * ux + 0.06f * nx, s.y + 0.36f * uy + 0.06f * ny),
            aim = headCradled,
        )
    }

    val SUPINE_HANDS_HEAD = side(crunchArms(0f), crunchArms(0f), kneesBentLeg, kneesBentLeg)
        .withSameHands(GuideHand.OPEN.copy(palm = GuideHand.UP))
        .withFeet(FootPose.FLAT)
        .copy(pelvisPitch = -90f)
    val CRUNCH_UP = side(crunchArms(28f), crunchArms(28f), kneesBentLeg, kneesBentLeg)
        .withSameHands(GuideHand.OPEN.copy(palm = GuideHand.UP))
        .withFeet(FootPose.FLAT)
        .copy(pelvisPitch = -90f, headPitch = 20f)

    /** Heel touch crunch: pelvis & feet planted flat on floor, shoulders curled up reaching toward the heel. */
    private val heelTouchShoulder = trunk(-90f - 24f)
    private fun heelReach(length: Float): GuideLimb {
        val dx = 0.96f
        val dy = 0.28f
        return GuideLimb(
            heelTouchShoulder,
            Point(heelTouchShoulder.x + dx * UPPER_ARM, heelTouchShoulder.y + dy * UPPER_ARM),
            Point(heelTouchShoulder.x + dx * length, heelTouchShoulder.y + dy * length),
        )
    }
    val HEEL_TOUCH = side(heelReach(0.98f), heelReach(0.72f), kneesBentLeg, kneesBentLeg)
        .withSameHands(GuideHand.OPEN.copy(palm = GuideHand.SCREEN_RIGHT))
        .withFeet(FootPose.FLAT)
        .copy(pelvisPitch = -90f, headPitch = 18f)

    /**
     * The same crunch as it is shown: the shoulders held up and the waist bent toward the near heel, that hand reaching
     * for it and the other one resting beside the hip.
     */
    val HEEL_TOUCH_SHOWN = HEEL_TOUCH.copy(
        leftArm = HEEL_TOUCH.leftArm.copy(aim = ArmAim.Holding(Hold.SAME_ANKLE, Vec3(0.06f, 0.05f, -0.06f), Vec3(1f, 0f, 0f))),
        rightArm = HEEL_TOUCH.rightArm.copy(aim = ArmAim.Along(Vec3(0.22f, -0.25f, 1f), Vec3(0.1f, -0.2f, 1f))),
        leftLeg = legTo(Point(0.45f, -0.73f), Point(0.78f, 0.06f)), rightLeg = legTo(Point(0.45f, -0.73f), Point(0.78f, 0.06f)),
        sideBend = -22f,
    )

    /** Lying on the back, legs long on the floor, palms resting flat by hips. */
    val SUPINE_FLAT = side(supineArm, supineArm, legFlat, legFlat)
        .withSameHands(GuideHand.MAT_FLAT)
        .copy(pelvisPitch = -90f)

    /** Heel bridge: heels on the floor, legs straight, hips lifted, palms flat on floor for support. */
    private fun heelBridge(trunk: Float, arm: Float, leg: Float): PoseGuide {
        val limb = sideArm(trunk(trunk), arm, arm).copy(aim = KneeCareGuides.SUPINE_ARM)
        return side(limb, limb, sideLeg(leg, leg), sideLeg(leg, leg)).withSameHands(GuideHand.MAT_FLAT).copy(headPitch = 16f)
    }

    /** Drawn higher than it goes, so the camera can tell it from lying flat. */
    val HEEL_BRIDGE = heelBridge(-60f, 88f, 73f)

    /** The same bridge as it is shown: one straight line from the shoulders to the heels. */
    val HEEL_BRIDGE_SHOWN = heelBridge(-74f, 84f, 80f)

    /** Hip bridge (reuses Knee Care's grounded bridge with flat palms & flat feet). */
    val BRIDGE_DOWN = KneeCareGuides.BRIDGE_DOWN
    val BRIDGE_UP = KneeCareGuides.BRIDGE_UP

    /** Legs in tabletop: thighs straight up, knees bent at a right angle, shins level, palms flat on mat. */
    private val tabletopLeg = legTo(Point(0.02f, -0.86f), Point(0.88f, -0.84f))
    val SUPINE_TABLETOP = side(supineArm, supineArm, tabletopLeg, tabletopLeg)
        .withSameHands(GuideHand.MAT_FLAT)
        .withFeet(FootPose.POINTED)
        .copy(pelvisPitch = -90f)

    /** Tabletop toe tap: the near leg lowered from the hip, knee still bent, toes tapping the floor. */
    val TOE_TAP = side(supineArm, supineArm, legTo(Point(0.60f, -0.63f), Point(1.22f, 0.02f)), tabletopLeg)
        .withSameHands(GuideHand.MAT_FLAT)
        .withFeet(FootPose.POINTED)
        .copy(pelvisPitch = -90f)

    /** Reverse crunch: the tailbone curled up off the floor, knees drawn toward the chest, palms flat on floor. */
    private val curlShoulder = Point(-0.966f, 0.259f)
    private val curlArm = GuideLimb(curlShoulder, Point(-0.50f, 0.27f), Point(-0.06f, 0.28f), aim = KneeCareGuides.SUPINE_ARM)
    private val curlLeg = legTo(Point(-0.34f, -0.79f), Point(0.50f, -0.98f))
    val TAILBONE_LIFT = side(curlArm, curlArm, curlLeg, curlLeg)
        .withSameHands(GuideHand.MAT_FLAT)
        .withFeet(FootPose.POINTED)
        .copy(headPitch = 15f)

    // ---- Side plank, seen from the front: built standing, then laid on its left side with the head to the right. ----

    /**
     * A side plank propped on the bottom (screen-right) forearm and the knees, the trunk [tilt] degrees from upright;
     * the bottom forearm runs forward along the floor to support the body, and the top hand rests on the hip.
     */
    private fun sidePlank(tilt: Float, topKneeOpen: Boolean): PoseGuide {
        val rad = Math.toRadians(tilt.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        // Before rotating by +tilt: downward in world is (+sin, +cos) in standing-guide coords;
        // along the floor toward the head (+x in world) is (+cos, -sin) in standing-guide coords.
        val rShoulder = shoulder.mirrored()
        val elbow = Point(rShoulder.x + 0.50f * s, rShoulder.y + 0.50f * c)
        // Forearm points forward toward the viewer (short 2D length in standing coords) & slightly forward along mat.
        val wrist = Point(elbow.x + 0.14f * c, elbow.y - 0.14f * s)
        val bottomArm = GuideLimb(rShoulder, elbow, wrist, lowerBack = false)
        // Top hand resting cleanly on the top hip.
        val topArm = GuideLimb(shoulder, Point(-0.74f, -0.58f), Point(-0.28f, -0.14f))
        // The forearm fixes the shoulder height. Bend at the waist on the way down
        // so the supporting knee stays on the mat while the pelvis moves.
        val base = PoseGuide(topArm, bottomArm, legStand, legStand.m()).rotated(tilt)
        fun bentLeg(start: Point, drop: Float, ankleDrop: Float): GuideLimb {
            val knee = Point(start.x - kotlin.math.sqrt(THIGH * THIGH - drop * drop), start.y + drop)
            return GuideLimb(start, knee, Point(knee.x - 0.25f, knee.y + ankleDrop), lowerBack = true)
        }
        return base.copy(
            leftLeg = bentLeg(base.leftLeg.start, if (topKneeOpen) -0.20f else 0.16f, if (topKneeOpen) 0.45f else -0.06f),
            rightLeg = bentLeg(base.rightLeg.start, if (topKneeOpen) 0.31f else 0.14f, -0.02f),
            leftHand = GuideHand.RELAXED.copy(palm = GuideHand.DOWN),
            rightHand = GuideHand.FIST_IN,
            leftFoot = FootPose.POINTED,
            rightFoot = FootPose.POINTED,
        )
    }

    /** Hips resting on the floor, propped on the bottom forearm. */
    val SIDE_PLANK_DOWN = sidePlank(61f, topKneeOpen = false)

    /** Hips lifted into the side plank, the top knee opening away from the bottom one. */
    val SIDE_PLANK_UP = sidePlank(75f, topKneeOpen = true)

    // ---- The other side of a side-on move: the near and far limbs trade places. ----

    /** The same side-on pose with the near and far limbs (and hands/feet) swapped. */
    fun PoseGuide.otherSide() = copy(
        leftArm = rightArm, rightArm = leftArm,
        leftLeg = rightLeg, rightLeg = leftLeg,
        leftHand = rightHand, rightHand = leftHand,
        leftFoot = rightFoot, rightFoot = leftFoot,
        sideBend = -sideBend,
    )

    val BIRD_DOG_OTHER = BIRD_DOG.otherSide()
    val SWIMMER_OTHER = SWIMMER.otherSide()
    val TOE_TAP_OTHER = TOE_TAP.otherSide()

    /** Single-leg bridge: one foot planted, the other leg straight in line with that thigh; then the hips lifted. */
    val SINGLE_BRIDGE_DOWN = KneeCareGuides.SINGLE_BRIDGE_DOWN
    val SINGLE_BRIDGE_UP = KneeCareGuides.SINGLE_BRIDGE_UP

    private fun Point.mirrored() = copy(x = -x)

    /** Every demo pose here, by name, for the debug pose gallery. */
    val ALL: List<Pair<String, PoseGuide>> by lazy {
        listOf(
            "STAND" to STAND, "STAR" to STAR, "REACH_HIGH" to REACH_HIGH, "STAND_HANDS_HEAD" to STAND_HANDS_HEAD,
            "OPEN_HANDS_HEAD" to OPEN_HANDS_HEAD, "SQUAT_HANDS_HEAD" to SQUAT_HANDS_HEAD, "SQUAT_CHEST" to SQUAT_CHEST,
            "HALF_SQUAT_CHEST" to HALF_SQUAT_CHEST, "SIDE_CRUNCH" to SIDE_CRUNCH, "CROSS_CRUNCH" to CROSS_CRUNCH,
            "SQUAT_TOES" to SQUAT_TOES, "A_SKIP" to A_SKIP, "JOG" to JOG, "MARCH" to MARCH, "FRONT_KICK" to FRONT_KICK,
            "ROPE_DOWN" to ROPE_DOWN, "ROPE_UP" to ROPE_UP, "LUNGE_TOE_TOUCH" to LUNGE_TOE_TOUCH,
            "SIDE_SQUAT_WIDE" to SIDE_SQUAT_WIDE, "SIDE_SQUAT" to SIDE_SQUAT, "KNEE_TO_HANDS" to KNEE_TO_HANDS,
            "HEEL_UP" to HEEL_UP, "ARMS_FORWARD" to ARMS_FORWARD, "ARMS_WIDE" to ARMS_WIDE, "DIP" to DIP, "GUARD" to GUARD,
            "HOOK" to HOOK, "HOOK_KNEE" to HOOK_KNEE, "PUNCH" to PUNCH, "RACK_STAND" to RACK_STAND, "LUNGE_PRESS" to LUNGE_PRESS,
            "LOW_TOUCH" to LOW_TOUCH, "TOUCH_KNEE" to TOUCH_KNEE, "STEP_SQUAT" to STEP_SQUAT, "HAMSTRING_PUNCH" to HAMSTRING_PUNCH,
            "STAR_STEP" to STAR_STEP, "STEP_TOUCH" to STEP_TOUCH, "QUAD_STRETCH" to QUAD_STRETCH, "FORWARD_HANG" to FORWARD_HANG,
            "SIDE_STAND" to SIDE_STAND, "CROUCH" to CROUCH, "PLANK" to PLANK,
            "PUSH_UP_BOTTOM" to PUSH_UP_BOTTOM, "KNEE_PUSH_UP_TOP" to KNEE_PUSH_UP_TOP, "KNEE_PUSH_UP_BOTTOM" to KNEE_PUSH_UP_BOTTOM,
            "INCLINE_PUSH_UP_TOP" to INCLINE_PUSH_UP_TOP, "INCLINE_PUSH_UP_BOTTOM" to INCLINE_PUSH_UP_BOTTOM,
            "WALL_PUSH_UP_TOP" to WALL_PUSH_UP_TOP, "WALL_PUSH_UP_BOTTOM" to WALL_PUSH_UP_BOTTOM,
            "KNEE_PLANK" to KNEE_PLANK, "CROUCH_STEP_BACK" to CROUCH_STEP_BACK,
            "PLANK_FEET_IN" to PLANK_FEET_IN, "PLANK_HAND_STEP" to PLANK_HAND_STEP, "FOREARM_PLANK" to FOREARM_PLANK,
            "FOLD" to FOLD, "TABLETOP" to TABLETOP, "DONKEY_KICK" to DONKEY_KICK, "BIRD_DOG" to BIRD_DOG,
            "PRONE_REACH" to PRONE_REACH, "SWIMMER" to SWIMMER, "PRONE_Y" to PRONE_Y, "PRONE_PULL" to PRONE_PULL,
            "PRONE_HANDS_HEAD" to PRONE_HANDS_HEAD, "PRONE_CHEST_UP" to PRONE_CHEST_UP, "SUPINE_HANDS_HEAD" to SUPINE_HANDS_HEAD,
            "CRUNCH_UP" to CRUNCH_UP, "HEEL_TOUCH" to HEEL_TOUCH, "SUPINE_FLAT" to SUPINE_FLAT, "HEEL_BRIDGE" to HEEL_BRIDGE,
            "BRIDGE_DOWN" to BRIDGE_DOWN, "BRIDGE_UP" to BRIDGE_UP, "SUPINE_TABLETOP" to SUPINE_TABLETOP, "TOE_TAP" to TOE_TAP,
            "TAILBONE_LIFT" to TAILBONE_LIFT, "SIDE_PLANK_DOWN" to SIDE_PLANK_DOWN, "SIDE_PLANK_UP" to SIDE_PLANK_UP,
            "BIRD_DOG_OTHER" to BIRD_DOG_OTHER, "SWIMMER_OTHER" to SWIMMER_OTHER, "TOE_TAP_OTHER" to TOE_TAP_OTHER,
            "SINGLE_BRIDGE_DOWN" to SINGLE_BRIDGE_DOWN, "SINGLE_BRIDGE_UP" to SINGLE_BRIDGE_UP,
        )
    }
}
