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

    /** Hands raised beside the shoulders, elbows low, palms to the viewer: the hook, fist and spread moves. */
    private val handsUp = GuideLimb(shoulder, Point(-0.66f, -0.55f), Point(-0.72f, -1.04f))

    val HOOK_HANDS = PoseGuide(handsUp, handsUp.mirrored(), stand, stand.mirrored())
        .withHands(GuideHand.HOOK.copy(palm = GuideHand.FRONT))
    val FIST_HANDS = PoseGuide(handsUp, handsUp.mirrored(), stand, stand.mirrored())
        .withHands(GuideHand.FIST.copy(palm = GuideHand.FRONT))
    val SPREAD_HANDS = PoseGuide(handsUp, handsUp.mirrored(), stand, stand.mirrored())
        .withHands(GuideHand(spread = 1f, palm = GuideHand.FRONT))

    /**
     * Fingers laced in front of the chest, palms facing each other and cupped a little apart. The screen-left hand sits
     * half a finger nearer the viewer so each hand's fingers pass between the other's, and its thumb crosses over.
     */
    val CLASPED = PoseGuide(
        GuideLimb(shoulder, Point(-0.548f, -0.712f), Point(-0.197f, -0.699f)),
        GuideLimb(shoulder.mirrored(), Point(0.555f, -0.703f), Point(0.196f, -0.699f)),
        stand,
        stand.mirrored(),
        GuideHand(knuckles = 0.5f, joints = 0.4f, spread = 1f, bend = 91.6f, palm = Vec3(-0.034f, -0.999f, 0f), tilt = 19.3f, thumb = 0.3f),
        GuideHand(knuckles = 0.5f, joints = 0.4f, spread = 1f, bend = 90.2f, palm = GuideHand.DOWN, tilt = 17.1f, thumb = -0.3f),
    )

    /**
     * Fingertips touching in a tent in front of the chest: palms a hand's width apart, fingers spread and leaning in,
     * the little-finger edges turned in a little so the middle, ring and little fingertips all meet.
     */
    val SPIDER_TENT = PoseGuide(
        GuideLimb(shoulder, Point(-0.614f, -0.739f), Point(-0.277f, -0.698f)),
        GuideLimb(shoulder.mirrored(), Point(0.614f, -0.739f), Point(0.277f, -0.698f)),
        stand,
        stand.mirrored(),
    ).withHands(
        GuideHand(knuckles = 0.15f, joints = 0.15f, spread = 0.8f, bend = 68.3f, palm = Vec3(-0.069f, -0.995f, -0.075f), tilt = 37.3f, thumb = 0.2f),
    )

    /** The tent pressed: palms closer, fingers bent back at the knuckles with the tips still touching. */
    val SPIDER_PRESS = PoseGuide(
        GuideLimb(shoulder, Point(-0.591f, -0.729f), Point(-0.245f, -0.698f)),
        GuideLimb(shoulder.mirrored(), Point(0.591f, -0.729f), Point(0.245f, -0.698f)),
        stand,
        stand.mirrored(),
    ).withHands(
        GuideHand(knuckles = -0.09f, joints = 0.15f, spread = 1f, bend = 66.1f, palm = Vec3(-0.032f, -0.996f, -0.086f), tilt = 34.6f, thumb = 0f),
    )

    /**
     * Fingers hooked into each other in front of the chest, elbows wide: the screen-left palm faces up with its fingers
     * curled up, and the screen-right hand, a little higher, faces down with its fingers curled down into them.
     */
    val HOOK_GRIP = PoseGuide(
        GuideLimb(shoulder, Point(-0.556f, -0.750f), Point(-0.228f, -0.732f)),
        GuideLimb(shoulder.mirrored(), Point(0.596f, -0.825f), Point(0.228f, -0.875f)),
        stand,
        stand.mirrored(),
        GuideHand(knuckles = 0.25f, joints = 0.65f, bend = -12f, palm = Vec3(0.245f, 0.969f, 0f), tilt = -22f, thumb = -0.35f),
        GuideHand(knuckles = 0.25f, joints = 0.65f, bend = 6f, palm = Vec3(0.081f, -0.997f, 0f), tilt = 12f, thumb = -0.35f),
    )

    /** The hook grip pulled: the hands draw apart until the hooked fingers press against each other. */
    val HOOK_GRIP_PULLED = PoseGuide(
        GuideLimb(shoulder, Point(-0.562f, -0.750f), Point(-0.236f, -0.732f)),
        GuideLimb(shoulder.mirrored(), Point(0.602f, -0.825f), Point(0.236f, -0.875f)),
        stand,
        stand.mirrored(),
        GuideHand(knuckles = 0.25f, joints = 0.65f, bend = -12f, palm = Vec3(0.253f, 0.967f, 0f), tilt = -22f, thumb = -0.35f),
        GuideHand(knuckles = 0.25f, joints = 0.65f, bend = 6f, palm = Vec3(0.085f, -0.996f, 0f), tilt = 12f, thumb = -0.35f),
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
        GuideLimb(Point(0.36f, -1.04f), Point(0.72f, -1.42f), Point(0.36f, -1.84f)),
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
