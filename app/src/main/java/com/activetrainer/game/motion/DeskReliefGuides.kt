package com.activetrainer.game.motion

import com.activetrainer.game.figure.Vec3

internal object DeskReliefGuides {
    private val shoulder = Point(-0.38f, -1f)
    private val hip = Point(-0.22f, 0f)
    private val stand = GuideLimb(hip, Point(-0.25f, 0.85f), Point(-0.28f, 1.70f))

    /** Median nerve glide: arms wide at shoulder height pushing palms outward. */
    val NERVE_WIDE = PoseGuide(
        GuideLimb(shoulder, Point(-0.92f, -0.96f), Point(-1.42f, -0.92f)),
        GuideLimb(shoulder.mirrored(), Point(0.92f, -0.96f), Point(1.42f, -0.92f)),
        stand,
        stand.mirrored(),
    ).withHands(GuideHand(bend = 85f, palm = GuideHand.DOWN))

    /**
     * Median nerve glide folded phase: elbows out at shoulder height, wrists folded so the fingertips rest on the front
     * of the shoulders.
     */
    val NERVE_FOLD = PoseGuide(
        GuideLimb(shoulder, Point(-0.788f, -0.947f), Point(-0.484f, -1.176f)),
        GuideLimb(shoulder.mirrored(), Point(0.788f, -0.947f), Point(0.484f, -1.176f)),
        stand,
        stand.mirrored(),
    ).withHands(GuideHand(knuckles = 0.3f, joints = 0.3f, bend = -93.6f, palm = Vec3(0.633f, -0.42f, -0.65f), tilt = 48.1f))

    /**
     * Wrist prayer release: elbows lifted out to the sides, forearms level, palms pressed together in front of the
     * breastbone, fingers up. The screen-left hand sits a thumb's width nearer the viewer so the two thumbs lie side by
     * side, pointing back toward the chest, instead of across each other's palm.
     */
    val WRIST_PRAYER = PoseGuide(
        GuideLimb(shoulder, Point(-0.566f, -0.857f), Point(-0.171f, -0.784f)),
        GuideLimb(shoulder.mirrored(), Point(0.572f, -0.847f), Point(0.171f, -0.784f)),
        stand,
        stand.mirrored(),
        GuideHand(bend = 100.2f, palm = Vec3(-0.184f, -0.983f, 0f), tilt = -0.6f, thumb = -0.3f),
        GuideHand(bend = 98.5f, palm = Vec3(0.155f, -0.988f, 0f), tilt = -4.9f, thumb = -0.3f),
    )

    /** Overhead finger & forearm decompression reach. */
    val OVERHEAD_DECOMPRESS = PoseGuide(
        GuideLimb(shoulder, Point(-0.46f, -1.48f), Point(-0.36f, -1.96f)),
        GuideLimb(shoulder.mirrored(), Point(0.46f, -1.48f), Point(0.36f, -1.96f)),
        stand,
        stand.mirrored(),
    ).withHands(GuideHand(spread = 1f, palm = GuideHand.FRONT))

    /** Arms pressed long and low by the sides to drop elevated mouse-shoulders. */
    val SHOULDERS_DROPPED = PoseGuide(
        GuideLimb(shoulder, Point(-0.52f, -0.46f), Point(-0.62f, 0.06f)),
        GuideLimb(shoulder.mirrored(), Point(0.52f, -0.46f), Point(0.62f, 0.06f)),
        stand,
        stand.mirrored(),
        shoulderLift = -8f,
    ).withHands(GuideHand.RELAXED.copy(palm = GuideHand.SCREEN_RIGHT))

    /** Elevated shrug/lift start position before pressing shoulders down. */
    val SHOULDERS_LIFTED = PoseGuide(
        GuideLimb(shoulder, Point(-0.66f, -1.14f), Point(-0.56f, -1.58f)),
        GuideLimb(shoulder.mirrored(), Point(0.66f, -1.14f), Point(0.56f, -1.58f)),
        stand,
        stand.mirrored(),
        shoulderLift = 12f,
    ).withHands(GuideHand.RELAXED.copy(palm = GuideHand.SCREEN_RIGHT))

    /** Left upper-trap release: left arm presses down heavy, head tilts gently right, right hand supports overhead. */
    val TRAP_RELEASE_LEFT = PoseGuide(
        GuideLimb(Point(-0.40f, -0.94f), Point(-0.50f, -0.42f), Point(-0.56f, 0.14f)),
        GuideLimb(Point(0.36f, -1.04f), Point(0.72f, -1.42f), Point(0.36f, -1.84f), aim = ArmAim.Holding(Hold.HEAD, Vec3(0.05f, 0.18f, 0.02f), Vec3(1f, 0.7f, 0.1f))),
        stand,
        stand.mirrored(),
        leftHand = GuideHand.OPEN.copy(palm = GuideHand.SCREEN_LEFT, bend = 55f),
        rightHand = GuideHand.RELAXED.copy(palm = GuideHand.DOWN),
        headTilt = 26f,
    )

    /** Goalpost / cactus chest opener for tight desk pectorals. */
    val GOALPOST_OPEN = WorkoutGuides.GOALPOST_STRETCH

    /** Scapular rows start: arms reached forward shoulder-width apart, palms down as if over a keyboard. */
    val ROW_FORWARD = PoseGuide(
        GuideLimb(shoulder, Point(-0.499f, -0.707f), Point(-0.314f, -0.670f)),
        GuideLimb(shoulder.mirrored(), Point(0.499f, -0.707f), Point(0.314f, -0.670f)),
        stand,
        stand.mirrored(),
    ).withHands(GuideHand.RELAXED.copy(bend = -8.6f, palm = Vec3(-0.003f, -0.995f, -0.101f), tilt = -38.3f))

    /** Scapular rows pull: elbows pulled wide and back with closed fists to squeeze shoulder blades. */
    val ROW_SQUEEZE = PoseGuide(
        GuideLimb(shoulder, Point(-0.92f, -0.82f), Point(-1.12f, -0.86f)),
        GuideLimb(shoulder.mirrored(), Point(0.92f, -0.82f), Point(1.12f, -0.86f)),
        stand,
        stand.mirrored(),
    ).withHands(GuideHand.FIST.copy(palm = GuideHand.DOWN))

    /** Wall angels W-position: elbows tucked low and back, forearms vertical, palms open forward. */
    val WALL_ANGEL_W = PoseGuide(
        GuideLimb(shoulder, Point(-0.74f, -0.62f), Point(-0.94f, -1.08f)),
        GuideLimb(shoulder.mirrored(), Point(0.74f, -0.62f), Point(0.94f, -1.08f)),
        stand,
        stand.mirrored(),
    ).withHands(GuideHand.OPEN.copy(palm = GuideHand.FRONT))

    /** Wall angels Y-position: arms gliding tall and slightly wide overhead, palms open forward. */
    val WALL_ANGEL_Y = PoseGuide(
        GuideLimb(shoulder, Point(-0.68f, -1.38f), Point(-0.96f, -1.84f)),
        GuideLimb(shoulder.mirrored(), Point(0.68f, -1.38f), Point(0.96f, -1.84f)),
        stand,
        stand.mirrored(),
    ).withHands(GuideHand.OPEN.copy(palm = GuideHand.FRONT))

    /** Thoracic open-book sweep left: chest and gaze rotate left as the left arm opens wide. */
    val OPEN_BOOK_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.92f, -0.96f), Point(-1.42f, -0.98f)),
        GuideLimb(shoulder.mirrored(), Point(0.24f, -0.78f), Point(-0.14f, -0.88f)),
        stand,
        stand.mirrored(),
        torsoYaw = -24f,
        headYaw = -26f,
    ).withHands(GuideHand.OPEN.copy(palm = GuideHand.FRONT))

    /** Neutral open-palm posture reset. */
    val POSTURE_RESET = PoseGuide(
        GuideLimb(shoulder, Point(-0.56f, -0.56f), Point(-0.72f, -0.14f)),
        GuideLimb(shoulder.mirrored(), Point(0.56f, -0.56f), Point(0.72f, -0.14f)),
        stand,
        stand.mirrored(),
    ).withHands(GuideHand.OPEN.copy(palm = GuideHand.FRONT))

    private fun Point.mirrored() = copy(x = -x)
}
