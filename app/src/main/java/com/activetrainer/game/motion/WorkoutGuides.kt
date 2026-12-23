package com.activetrainer.game.motion

import com.activetrainer.game.figure.Vec3

internal object WorkoutGuides {
    private val shoulder = Point(-0.38f, -1f)
    private val hip = Point(-0.22f, 0f)
    private val stand = GuideLimb(hip, Point(-0.25f, 0.85f), Point(-0.28f, 1.70f))
    private val seatedButterflyLeg = GuideLimb(hip, Point(-0.92f, 0.02f), Point(-0.22f, 0.07f), lowerForward = true)
    private val seatedStraddleLeg = GuideLimb(hip, Point(-0.88f, 0.06f), Point(-1.54f, 0.11f), lowerForward = true)
    private val seatedCrossLeg = GuideLimb(hip, Point(-0.86f, 0.04f), Point(-0.05f, 0.07f), lowerForward = true)
    private val naturalOverheadArm = GuideLimb(shoulder, Point(-0.40f, -1.46f), Point(-0.36f, -1.92f))

    val OVERHEAD_LOW = PoseGuide.REST
    val OVERHEAD_HIGH = PoseGuide.HIGH
    val OVERHEAD_PRESS_FISTS = PoseGuide.HIGH.withHands(GuideHand.FIST_FRONT)

    val STAR_WIDE_HIGH = PoseGuide(
        GuideLimb(shoulder, Point(-0.80f, -1.32f), Point(-1.16f, -1.66f)),
        GuideLimb(shoulder.mirrored(), Point(0.80f, -1.32f), Point(1.16f, -1.66f)),
        stand,
        stand.mirrored(),
    ).withHands(GuideHand.OPEN.copy(spread = 0.2f, palm = GuideHand.FRONT))

    val SIDE_REACH_LEFT = PoseGuide(
        GuideLimb(Point(-0.46f, -0.94f), Point(-0.58f, -0.50f), Point(-0.62f, -0.08f)),
        GuideLimb(Point(0.28f, -1.04f), Point(0.19f, -1.52f), Point(-0.10f, -1.91f)),
        stand,
        stand.mirrored(),
        leftHand = GuideHand.RELAXED_IN,
        rightHand = GuideHand.OPEN.copy(palm = GuideHand.SCREEN_LEFT),
        headTilt = -12f,
    ).leaning(-10f)

    val KNEE_UP_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.64f, -0.62f), Point(-0.44f, -0.22f)),
        GuideLimb(shoulder.mirrored(), Point(0.68f, -0.82f), Point(0.44f, -1.24f)),
        GuideLimb(hip, Point(-0.30f, -0.10f), Point(-0.30f, 0.64f)),
        stand.mirrored(),
        leftFoot = FootPose.POINTED,
    ).withHands(GuideHand.FIST_IN)

    val HIGH_KNEE_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.68f, -0.64f), Point(-0.46f, -0.28f)),
        GuideLimb(shoulder.mirrored(), Point(0.72f, -0.86f), Point(0.38f, -1.30f)),
        GuideLimb(hip, Point(-0.32f, -0.22f), Point(-0.30f, 0.52f)),
        stand.mirrored(),
        leftFoot = FootPose.POINTED,
    ).withHands(GuideHand.FIST_IN)

    val CROSS_CRUNCH_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.76f, -1.08f), Point(-0.50f, -1.40f)),
        GuideLimb(shoulder.mirrored(), Point(0.18f, -0.52f), Point(-0.12f, -0.92f)),
        GuideLimb(hip, Point(-0.28f, -0.20f), Point(-0.26f, 0.56f)),
        stand.mirrored(),
        torsoYaw = -20f,
        leftFoot = FootPose.POINTED,
    ).withHands(GuideHand.FIST_IN)

    val PUNCH_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.84f, -0.98f), Point(-1.28f, -0.98f), aim = ArmAim.Along(Vec3(0.75f, 0f, 0.66f), Vec3(0.75f, 0f, 0.66f))),
        GuideLimb(shoulder.mirrored(), Point(0.56f, -0.78f), Point(0.20f, -1.10f)),
        GuideLimb(hip, Point(-0.42f, 0.78f), Point(-0.56f, 1.56f)),
        GuideLimb(hip.mirrored(), Point(0.42f, 0.78f), Point(0.56f, 1.56f)),
        leftHand = GuideHand.FIST_DOWN,
        rightHand = GuideHand.FIST_FRONT,
        torsoYaw = -16f,
        headYaw = -18f,
    )

    /** Standing tall, fists held in front of the chest a little apart. */
    val SQUAT_READY = PoseGuide(
        GuideLimb(shoulder, Point(-0.54f, -0.64f), Point(-0.37f, -0.78f)),
        GuideLimb(shoulder.mirrored(), Point(0.54f, -0.64f), Point(0.37f, -0.78f)),
        GuideLimb(hip, Point(-0.40f, 0.78f), Point(-0.48f, 1.58f)),
        GuideLimb(hip.mirrored(), Point(0.40f, 0.78f), Point(0.48f, 1.58f)),
    ).withHands(GuideHand.FIST_IN)

    val SQUAT_DOWN = PoseGuide(
        GuideLimb(shoulder, Point(-0.44f, -0.88f), Point(-0.40f, -0.82f)),
        GuideLimb(shoulder.mirrored(), Point(0.44f, -0.88f), Point(0.40f, -0.82f)),
        GuideLimb(hip, Point(-0.56f, 0.42f), Point(-0.36f, 1.18f)),
        GuideLimb(hip.mirrored(), Point(0.56f, 0.42f), Point(0.36f, 1.18f)),
        torsoPitch = 18f,
    ).withHands(GuideHand.OPEN.copy(palm = GuideHand.DOWN))

    val PRESS_RACK = PoseGuide(
        GuideLimb(shoulder, Point(-0.70f, -0.66f), Point(-0.58f, -1.10f)),
        GuideLimb(shoulder.mirrored(), Point(0.70f, -0.66f), Point(0.58f, -1.10f)),
        stand,
        stand.mirrored(),
    ).withHands(GuideHand.FIST_FRONT)

    /** The hands stay on the hips through a lunge, whatever the flat drawing says. */
    private val handOnHip = ArmAim.Holding(Hold.HIPS, Vec3(0.20f, 0.12f, 0.03f), Vec3(1f, 0f, -0.45f))

    val LUNGE_STANCE = PoseGuide(
        GuideLimb(shoulder, Point(-0.54f, -0.58f), Point(-0.24f, -0.68f), aim = handOnHip),
        GuideLimb(shoulder.mirrored(), Point(0.54f, -0.58f), Point(0.24f, -0.68f), aim = handOnHip),
        GuideLimb(hip, Point(-0.38f, 0.78f), Point(-0.44f, 1.56f)),
        GuideLimb(hip.mirrored(), Point(0.38f, 0.78f), Point(0.44f, 1.56f)),
    ).withHands(GuideHand.FIST_IN)

    val LUNGE_DOWN = PoseGuide(
        GuideLimb(shoulder, Point(-0.56f, -0.52f), Point(-0.26f, -0.02f), aim = handOnHip),
        GuideLimb(shoulder.mirrored(), Point(0.56f, -0.52f), Point(0.26f, -0.02f), aim = handOnHip),
        GuideLimb(hip, Point(-0.46f, 0.38f), Point(-0.48f, 1.12f)),
        GuideLimb(hip.mirrored(), Point(0.46f, 0.46f), Point(0.50f, 1.18f)),
        torsoPitch = 10f,
    ).withHands(GuideHand.FIST_IN)

    val SIDE_KICK_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.62f, -0.72f), Point(-0.26f, -0.96f)),
        GuideLimb(shoulder.mirrored(), Point(0.62f, -0.72f), Point(0.26f, -0.96f)),
        GuideLimb(hip, Point(-0.78f, 0.36f), Point(-1.28f, 0.56f)),
        stand.mirrored(),
        headYaw = -24f,
        leftFoot = FootPose.POINTED,
    ).withHands(GuideHand.FIST_FRONT)

    val SUMO_STAND = PoseGuide(
        GuideLimb(shoulder, Point(-0.52f, -0.64f), Point(-0.12f, -0.72f)),
        GuideLimb(shoulder.mirrored(), Point(0.52f, -0.64f), Point(0.12f, -0.72f)),
        GuideLimb(hip, Point(-0.56f, 0.74f), Point(-0.86f, 1.48f)),
        GuideLimb(hip.mirrored(), Point(0.56f, 0.74f), Point(0.86f, 1.48f)),
    ).withHands(GuideHand.FIST_IN).withFeet(FootPose.TURNED_OUT)

    val SUMO_DOWN = PoseGuide(
        GuideLimb(shoulder, Point(-0.52f, -0.66f), Point(-0.10f, -0.70f)),
        GuideLimb(shoulder.mirrored(), Point(0.52f, -0.66f), Point(0.10f, -0.70f)),
        GuideLimb(hip, Point(-0.86f, 0.44f), Point(-0.92f, 1.22f)),
        GuideLimb(hip.mirrored(), Point(0.86f, 0.44f), Point(0.92f, 1.22f)),
        torsoPitch = 14f,
    ).withHands(GuideHand.FIST_IN).withFeet(FootPose.TURNED_OUT)

    val WOODCHOP_LEFT = PoseGuide(
        // Both hands together, low beside the hip, the arms long.
        GuideLimb(shoulder, Point(-0.68f, -0.56f), Point(-0.92f, -0.16f), aim = ArmAim.Holding(Hold.HIPS, Vec3(0.31f, 0.08f, 0.25f), Vec3(1f, -0.3f, 0f))),
        GuideLimb(shoulder.mirrored(), Point(-0.34f, -0.58f), Point(-0.84f, -0.14f), aim = ArmAim.Holding(Hold.HIPS, Vec3(-0.25f, 0.10f, 0.28f), Vec3(1f, -0.3f, 0f))),
        GuideLimb(hip, Point(-0.44f, 0.76f), Point(-0.60f, 1.52f)),
        GuideLimb(hip.mirrored(), Point(0.44f, 0.76f), Point(0.60f, 1.52f)),
        torsoYaw = -38f,
        torsoPitch = 12f,
        headYaw = -10f,
    ).withHands(GuideHand.FIST_IN)

    val CHEST_OPEN = PoseGuide(
        GuideLimb(shoulder, Point(-0.86f, -0.88f), Point(-1.28f, -0.82f)),
        GuideLimb(shoulder.mirrored(), Point(0.86f, -0.88f), Point(1.28f, -0.82f)),
        stand,
        stand.mirrored(),
    ).withHands(GuideHand.OPEN.copy(palm = GuideHand.FRONT))

    val GOALPOST_STRETCH = PoseGuide(
        GuideLimb(shoulder, Point(-0.84f, -0.98f), Point(-0.88f, -1.46f)),
        GuideLimb(shoulder.mirrored(), Point(0.84f, -0.98f), Point(0.88f, -1.46f)),
        stand,
        stand.mirrored(),
    ).withHands(GuideHand.OPEN.copy(palm = GuideHand.FRONT))

    val SEATED_BUTTERFLY = PoseGuide(
        GuideLimb(shoulder, Point(-0.58f, -0.66f), Point(-0.34f, -0.46f)),
        GuideLimb(shoulder.mirrored(), Point(0.58f, -0.66f), Point(0.34f, -0.46f)),
        seatedButterflyLeg,
        seatedButterflyLeg.mirrored(),
    ).withHands(GuideHand.RELAXED.copy(palm = GuideHand.DOWN))

    val SEATED_STRADDLE = PoseGuide(
        GuideLimb(shoulder, Point(-0.76f, -0.62f), Point(-1.12f, -0.14f)),
        GuideLimb(shoulder.mirrored(), Point(0.76f, -0.62f), Point(1.12f, -0.14f)),
        seatedStraddleLeg,
        seatedStraddleLeg.mirrored(),
    ).withHands(GuideHand.RELAXED.copy(palm = GuideHand.DOWN))

    val SEATED_SIDE_LEFT = PoseGuide(
        GuideLimb(Point(-0.44f, -0.94f), Point(-0.78f, -0.58f), Point(-1.14f, -0.34f)),
        GuideLimb(Point(0.30f, -1.04f), Point(0.19f, -1.52f), Point(-0.10f, -1.91f)),
        seatedCrossLeg,
        seatedCrossLeg.mirrored(),
        leftHand = GuideHand.OPEN.copy(palm = GuideHand.DOWN),
        rightHand = GuideHand.OPEN.copy(palm = GuideHand.SCREEN_LEFT),
        headTilt = -12f,
    ).leaning(-10f)

    val SEATED_SUNRISE = PoseGuide(
        naturalOverheadArm,
        naturalOverheadArm.mirrored(),
        seatedCrossLeg,
        seatedCrossLeg.mirrored(),
    ).withHands(GuideHand.OPEN.copy(palm = GuideHand.SCREEN_RIGHT))

    val BREATHE_EXHALE = PoseGuide(
        GuideLimb(Point(-0.37f, -0.98f), Point(-0.52f, -0.52f), Point(-0.46f, -0.06f)),
        GuideLimb(Point(0.37f, -0.98f), Point(0.52f, -0.52f), Point(0.46f, -0.06f)),
        stand,
        stand.mirrored(),
    ).withHands(GuideHand.RELAXED.copy(palm = GuideHand.FRONT))

    val BREATHE_INHALE = PoseGuide(
        GuideLimb(Point(-0.41f, -1.04f), Point(-0.84f, -0.84f), Point(-1.08f, -1.24f)),
        GuideLimb(Point(0.41f, -1.04f), Point(0.84f, -0.84f), Point(1.08f, -1.24f)),
        stand,
        stand.mirrored(),
    ).withHands(GuideHand.OPEN.copy(palm = GuideHand.FRONT))

    val BREATHE_SEATED_EXHALE = PoseGuide(
        GuideLimb(Point(-0.37f, -0.98f), Point(-0.54f, -0.52f), Point(-0.44f, -0.02f)),
        GuideLimb(Point(0.37f, -0.98f), Point(0.54f, -0.52f), Point(0.44f, -0.02f)),
        seatedCrossLeg,
        seatedCrossLeg.mirrored(),
    ).withHands(GuideHand.RELAXED.copy(palm = GuideHand.FRONT))

    val BREATHE_SEATED_INHALE = PoseGuide(
        GuideLimb(Point(-0.41f, -1.04f), Point(-0.84f, -0.84f), Point(-1.08f, -1.24f)),
        GuideLimb(Point(0.41f, -1.04f), Point(0.84f, -0.84f), Point(1.08f, -1.24f)),
        seatedCrossLeg,
        seatedCrossLeg.mirrored(),
    ).withHands(GuideHand.OPEN.copy(palm = GuideHand.FRONT))

    private fun Point.mirrored() = copy(x = -x)
}
