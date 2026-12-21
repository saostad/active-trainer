package com.activetrainer.game.motion

internal object YogaGuides {
    private val shoulder = Point(-0.38f, -1f)
    private val hip = Point(-0.22f, 0f)
    private val stand = GuideLimb(hip, Point(-0.25f, 0.85f), Point(-0.28f, 1.70f))
    private val wideLeg = GuideLimb(hip, Point(-0.62f, 0.72f), Point(-0.96f, 1.44f))

    val MOUNTAIN = PoseGuide(
        GuideLimb(shoulder, Point(-0.49f, -0.52f), Point(-0.54f, -0.05f)),
        GuideLimb(shoulder.copy(x = -shoulder.x), Point(0.49f, -0.52f), Point(0.54f, -0.05f)),
        stand,
        stand.mirrored(),
    ).withHands(GuideHand.OPEN.copy(palm = GuideHand.FRONT))

    val UPWARD_SALUTE = PoseGuide.HIGH

    val STAR_STRETCH = PoseGuide.VICTORY_STAR

    val SIDE_BEND_LEFT = PoseGuide(
        GuideLimb(Point(-0.46f, -0.94f), Point(-0.58f, -0.50f), Point(-0.62f, -0.08f)),
        GuideLimb(Point(0.28f, -1.04f), Point(0.19f, -1.52f), Point(-0.10f, -1.91f)),
        stand,
        stand.mirrored(),
        leftHand = GuideHand.RELAXED_IN,
        rightHand = GuideHand.OPEN.copy(palm = GuideHand.SCREEN_LEFT),
        headTilt = -12f,
    ).leaning(-10f)

    val CHAIR = PoseGuide.CHAIR

    val WARRIOR_ONE_LEFT = PoseGuide.CRESCENT

    val WARRIOR_TWO_LEFT = PoseGuide.WARRIOR

    val PEACEFUL_WARRIOR_LEFT = PoseGuide(
        GuideLimb(Point(-0.34f, -1.04f), Point(-0.24f, -1.52f), Point(-0.10f, -1.94f)),
        GuideLimb(Point(0.40f, -0.92f), Point(0.66f, -0.54f), Point(0.92f, -0.16f)),
        GuideLimb(hip, Point(-1.02f, 0.28f), Point(-1.05f, 1.22f)),
        GuideLimb(hip.copy(x = -hip.x), Point(0.74f, 0.62f), Point(1.26f, 1.22f)),
        leftHand = GuideHand.OPEN.copy(palm = GuideHand.SCREEN_RIGHT),
        rightHand = GuideHand.RELAXED.copy(palm = GuideHand.SCREEN_LEFT),
        headPitch = -12f,
        headYaw = -16f,
        leftFoot = FootPose.TURNED_OUT,
        rightFoot = FootPose.TURNED_OUT,
    )

    val GODDESS = PoseGuide.GODDESS

    val TRIANGLE_LEFT = PoseGuide.TRIANGLE

    val TREE_LEFT = PoseGuide.TREE

    val STORK_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.82f, -1.02f), Point(-1.20f, -1.04f)),
        GuideLimb(shoulder.copy(x = -shoulder.x), Point(0.82f, -1.02f), Point(1.20f, -1.04f)),
        GuideLimb(hip, Point(-0.26f, -0.18f), Point(-0.26f, 0.56f)),
        stand.mirrored(),
        leftFoot = FootPose.POINTED,
    ).withHands(GuideHand.OPEN.copy(palm = GuideHand.DOWN))

    val PRAYER_MOUNTAIN = PoseGuide(
        PoseGuide.PRAYER_LEFT_ARM,
        PoseGuide.PRAYER_RIGHT_ARM,
        stand,
        stand.mirrored(),
        leftHand = PoseGuide.PRAYER_LEFT_HAND,
        rightHand = PoseGuide.PRAYER_RIGHT_HAND,
    )

    // Keep wideLeg referenced cleanly if needed in future expansions
    @Suppress("unused")
    val WIDE_STANCE_PREVIEW = wideLeg
}
