package com.activetrainer.game.motion

import com.activetrainer.game.figure.Vec3
import kotlin.math.cos
import kotlin.math.sin

/**
 * The poses of the finger and hand moves. Each was solved on the 3D figure so that the parts of the hands that should
 * touch do (fingertips, hooked fingers, a hand on the table) and nothing passes through anything else;
 * `HandContactTest` checks it.
 */
internal object HandGuides {
    private val shoulder = Point(-0.38f, -1f)
    private val leg = GuideLimb(Point(-0.22f, 0f), Point(-0.25f, 0.85f), Point(-0.28f, 1.70f))

    /** The table's top, in the figure's metres above the floor: about elbow height, hands resting on it. */
    const val TABLE_HEIGHT = 1.10f

    private fun arm(elbowX: Float, elbowY: Float, wristX: Float, wristY: Float) =
        GuideLimb(shoulder, Point(elbowX, elbowY), Point(wristX, wristY))

    /** Both hands alike: [arm] and [hand] are the screen-left ones. */
    private fun both(arm: GuideLimb, hand: GuideHand) =
        PoseGuide(arm, arm.mirrored(), leg, leg.mirrored(), hand, hand.mirrored())

    // ---- Spider fingers: fingertips and thumbs stay together while the palms move apart and in ----------------------

    val SPIDER_WIDE = both(
        arm(-0.567f, -0.559f, -0.2384f, -0.4929f),
        GuideHand(
            knuckles = 0.0239f, joints = 0.1318f, spread = 0.615f, bend = 53.16f, palm = Vec3(0.2787f, -0.7453f, -0.6057f), tilt = 38f,
            thumb = 0.592f, each = FingerCurls(-0.0063f, -0.0437f, -0.0168f, 0.1083f), thumbLift = 60f,
        ),
    )
    val SPIDER_MID = both(
        arm(-0.5364f, -0.5953f, -0.2236f, -0.5195f),
        GuideHand(
            knuckles = -0.1072f, joints = 0.084f, spread = 0.608f, bend = 50.01f, palm = Vec3(0.1864f, -0.8516f, -0.49f), tilt = 38f,
            thumb = 0.582f, each = FingerCurls(-0.067f, -0.0676f, -0.0166f, 0.1183f), thumbLift = 60f,
        ),
    )
    val SPIDER_NEAR = both(
        arm(-0.5366f, -0.6073f, -0.2227f, -0.5167f),
        GuideHand(
            knuckles = -0.1881f, joints = 0.0831f, spread = 0.613f, bend = 54.93f, palm = Vec3(0.0299f, -0.9242f, -0.3809f), tilt = 38f,
            thumb = 0.577f, each = FingerCurls(-0.0831f, -0.0763f, -0.0208f, 0.1134f), thumbLift = 60f,
        ),
    )
    val SPIDER_CLOSED = both(
        arm(-0.5511f, -0.6258f, -0.2356f, -0.511f),
        GuideHand(
            knuckles = -0.3255f, joints = 0.0793f, spread = 0.629f, bend = 57.44f, palm = Vec3(-0.1571f, -0.9533f, -0.2581f), tilt = 38f,
            thumb = 0.495f, each = FingerCurls(-0.0915f, -0.0853f, -0.0297f, 0.1021f), thumbLift = 60f,
        ),
    )

    // ---- Hook to fist: hands up in front of the shoulders, palms half turned in so the bend shows ------------------

    private val handsUp = arm(-0.38f, -0.4937f, -0.2532f, -0.7806f)
    private val handUp = GuideHand(bend = 27.07f, palm = Vec3(0.7589f, -0.5887f, 0.2783f), tilt = 3.6f)
    val HOOK_HANDS = both(handsUp, handUp.copy(joints = 1f, spread = -0.6f, thumb = 0.1f))
    val FIST_HANDS = both(
        handsUp,
        handUp.copy(knuckles = 1f, joints = 1f, spread = -0.9f, thumb = 1f, each = FingerCurls(0.10f, 0.12f, 0.12f, 0.10f)),
    )

    // ---- Hook stretch on the table --------------------------------------------------------------------------------

    val TABLE_FLAT = both(
        arm(-0.4701f, -0.6124f, -0.322f, -0.4566f),
        GuideHand(
            knuckles = 0.0146f, joints = 0.0302f, spread = 0.308f, bend = 21.23f, palm = Vec3(0.067f, -0.8991f, -0.4326f), tilt = -9.69f,
            thumb = -0.099f, each = FingerCurls(0.0273f, 0.0013f, -0.0109f, -0.0393f), thumbLift = -15f,
        ),
    )
    val TABLE_HOOK = both(
        arm(-0.4781f, -0.6206f, -0.3201f, -0.4524f),
        GuideHand(
            knuckles = 0.0963f, joints = 0.7124f, spread = 0.148f, bend = 39.07f, palm = Vec3(0.0383f, -0.8865f, -0.4612f), tilt = -9.55f,
            thumb = -0.03f, each = FingerCurls(0.0403f, -0.0469f, -0.0782f, -0.0041f), thumbLift = -2.49f,
        ),
    )

    /** The hook pressed down: the heel of the hand sinks and the knuckles straighten over the bent fingers. */
    val TABLE_PRESS = both(
        arm(-0.4781f, -0.6231f, -0.3197f, -0.4451f),
        GuideHand(
            knuckles = 0.0012f, joints = 0.7144f, spread = 0.147f, bend = 41.3f, palm = Vec3(0.043f, -0.8714f, -0.4886f), tilt = -8.98f,
            thumb = -0.034f, each = FingerCurls(0.0604f, -0.011f, -0.0539f, -0.0351f), thumbLift = -4.04f,
        ),
    )

    // ---- Hook and pull: the screen-left hand on top, palm down, hooked into the other hand, palm up -----------------

    val GRIP_LINKED = PoseGuide(
        arm(-0.6407f, -0.7834f, -0.2566f, -0.7623f), arm(-0.611f, -0.7343f, -0.2521f, -0.6398f).mirrored(), leg, leg.mirrored(),
        GuideHand(
            knuckles = 0.2074f, joints = 0.7291f, spread = 0.023f, bend = 4.52f, palm = Vec3(-0.0768f, -0.9951f, 0.0624f), tilt = 11.96f,
            thumb = -0.3f, each = FingerCurls(0.0532f, 0.1002f, 0.0299f, -0.1253f), thumbLift = 1.12f,
        ),
        GuideHand(
            knuckles = 0.2207f, joints = 0.7128f, bend = -11.44f, palm = Vec3(-0.1985f, 0.9725f, 0.122f), tilt = -13.83f,
            thumb = -0.3f, each = FingerCurls(-0.0093f, -0.0041f, 0.0381f, -0.0118f), thumbLift = -0.16f,
        ),
    )
    val GRIP_PULLED = PoseGuide(
        arm(-0.653f, -0.8195f, -0.2712f, -0.7634f), arm(-0.6222f, -0.7681f, -0.2689f, -0.6415f).mirrored(), leg, leg.mirrored(),
        GuideHand(
            knuckles = 0.1746f, joints = 0.7135f, spread = 0.008f, bend = 9.99f, palm = Vec3(-0.16f, -0.9861f, 0.0436f), tilt = 15.54f,
            thumb = -0.302f, each = FingerCurls(-0.0699f, 0.0975f, 0.0692f, -0.1425f), thumbLift = -0.01f,
        ),
        GuideHand(
            knuckles = 0.2054f, joints = 0.7003f, bend = -16.73f, palm = Vec3(-0.2956f, 0.9502f, 0.0986f), tilt = -17.22f,
            thumb = -0.302f, each = FingerCurls(-0.0851f, -0.0011f, 0.068f, -0.0517f), thumbLift = -0.24f,
        ),
    )

    /** The grip let go: the hands have lifted clear of each other, fingers half open. */
    val GRIP_LOOSE = GRIP_LINKED.copy(
        leftArm = arm(-0.670f, -0.800f, -0.310f, -0.850f),
        rightArm = arm(-0.650f, -0.690f, -0.310f, -0.560f).mirrored(),
        leftHand = GRIP_LINKED.leftHand!!.copy(knuckles = 0.12f, joints = 0.42f),
        rightHand = GRIP_LINKED.rightHand!!.copy(knuckles = 0.12f, joints = 0.42f),
    )

    /** Hands apart, thumbs up and palms toward the chest: half way through turning over to swap places. */
    val GRIP_TURN = both(
        arm(-0.660f, -0.740f, -0.370f, -0.700f),
        GuideHand(knuckles = 0.15f, joints = 0.35f, spread = -0.4f, palm = GuideHand.BACK, thumb = -0.2f),
    )

    // The same grip with the other hand on top.
    val GRIP_LINKED_SWAPPED = GRIP_LINKED.mirrored()
    val GRIP_PULLED_SWAPPED = GRIP_PULLED.mirrored()
    val GRIP_LOOSE_SWAPPED = GRIP_LOOSE.mirrored()

    // ---- Spread and clasp -----------------------------------------------------------------------------------------

    val SPREAD_HANDS = both(
        arm(-0.38f, -0.507f, -0.26f, -0.676f),
        GuideHand(joints = 0.05f, spread = 1f, bend = 53.1f, palm = Vec3(0.2686f, -0.9021f, 0.3379f), tilt = 0.4f, thumb = -0.3f),
    )

    /** Fingers wide, each hand's sliding between the other's. The screen-left hand sits half a finger nearer the viewer. */
    val LACING = PoseGuide(
        arm(-0.4883f, -0.5929f, -0.1946f, -0.7311f), arm(-0.4788f, -0.5892f, -0.1898f, -0.7183f).mirrored(), leg, leg.mirrored(),
        GuideHand(
            knuckles = 0.6125f, joints = 0.2311f, spread = 1f, bend = 32.51f, palm = Vec3(0.6801f, -0.518f, -0.5188f), tilt = 16.43f,
            thumb = -0.346f, each = FingerCurls(0.1009f, 0.1426f, 0.1011f, 0.0265f), thumbLift = -8.29f,
        ),
        GuideHand(
            knuckles = 0.2911f, joints = 0.1028f, spread = 0.967f, bend = 33.69f, palm = Vec3(-0.6715f, -0.5777f, -0.464f), tilt = 24.99f,
            thumb = -0.159f, each = FingerCurls(0.0109f, 0.0135f, -0.0071f, 0.1213f), thumbLift = 4.53f,
        ),
    )
    val CLASPED = PoseGuide(
        arm(-0.4867f, -0.597f, -0.1719f, -0.7161f), arm(-0.496f, -0.6021f, -0.18f, -0.7364f).mirrored(), leg, leg.mirrored(),
        GuideHand(
            knuckles = 1f, joints = 0.345f, spread = 0.898f, bend = 36.87f, palm = Vec3(0.6024f, -0.621f, -0.5015f), tilt = 21.26f,
            thumb = 0.035f, each = FingerCurls(0.0009f, 0.0534f, 0.0115f, -0.2265f), thumbLift = 4.69f,
        ),
        GuideHand(
            knuckles = 0.5946f, joints = 0.4843f, spread = 0.677f, bend = 34.17f, palm = Vec3(-0.6247f, -0.5325f, -0.5711f), tilt = 20.12f,
            thumb = 0.348f, each = FingerCurls(-0.0404f, -0.0277f, -0.1033f, -0.1564f), thumbLift = 0.86f,
        ),
    )

    /** Between the two, the screen-left thumb opens to let the other one pass. */
    val CLASPING = LACING.lerp(CLASPED, 0.35f).let { it.copy(leftHand = it.leftHand?.copy(thumb = -0.54f)) }

    // ---- Arms straight out in front at shoulder height ------------------------------------------------------------

    private val armOut = arm(-0.372f, -0.975f, -0.360f, -0.955f)

    /** Wrist circles, palms down: the hands are up at 0 [degrees], out to the sides at 90, hanging at 180 and in at 270. */
    private fun swing(degrees: Int): PoseGuide {
        val turn = Math.toRadians(degrees.toDouble())
        val out = sin(turn).toFloat()
        return both(
            armOut,
            GuideHand(
                knuckles = 0.10f, joints = 0.12f, spread = 0.12f, bend = SWING_BEND * cos(turn).toFloat(), palm = GuideHand.DOWN,
                tilt = -out * if (out > 0f) SWING_OUT else SWING_IN, thumb = 0f,
            ),
        )
    }

    val SWING_UP = swing(0)
    val SWING_DOWN = swing(180)

    /** Round the outside from up to down, and round the inside back up. */
    val SWING_OUTSIDE = (30..150 step 30).map(::swing)
    val SWING_INSIDE = (210..330 step 30).map(::swing)

    /** Palms facing each other, fingers loosely curled as if round a handle. */
    private val loose = GuideHand(knuckles = 0.32f, joints = 0.30f, spread = 0.05f, palm = GuideHand.SCREEN_RIGHT, thumb = 0.15f)
    val ROCK_UP = both(armOut, loose.copy(tilt = 24f))
    val ROCK_DOWN = both(armOut, loose.copy(tilt = -32f))
    val SWAY_IN = both(armOut, loose.copy(bend = -42f))
    val SWAY_OUT = both(armOut, loose.copy(bend = 42f))

    // ---- Pluck: palms pushed away with every finger spread, then thumb and fingertips pinched together ------------

    val PLUCK_OPEN = both(
        armOut, GuideHand(joints = 0.05f, spread = 1f, bend = 58f, palm = GuideHand.DOWN, thumb = -0.3f),
    )
    val PLUCK_PINCH = both(
        arm(-0.385f, -0.955f, -0.360f, -0.965f),
        GuideHand(
            knuckles = 0.95f, joints = 0.15f, spread = 0.1f, bend = 34f, palm = GuideHand.DOWN,
            thumb = 0.528f, each = FingerCurls(0.1173f, 0.1026f, 0.1061f, 0.1123f), thumbLift = 17.65f,
        ),
    )

    // ---- Chair glide: one arm works while the other hand rests in the lap -----------------------------------------

    private val armInLap = arm(-0.445f, -0.54f, -0.30f, -0.30f)

    private fun glide(arm: GuideLimb, hand: GuideHand) =
        PoseGuide(arm, armInLap.mirrored(), leg, leg.mirrored(), hand, GuideHand.RELAXED.copy(bend = 22f, palm = GuideHand.DOWN).mirrored())

    val GLIDE_OUT = glide(
        arm(-0.372f, -1.02f, -0.360f, -1.06f),
        GuideHand(knuckles = 0.04f, joints = 0.06f, spread = 0.2f, bend = 62f, palm = GuideHand.DOWN, thumb = 0f),
    )
    val GLIDE_BACK = glide(
        arm(-0.43f, -0.75f, -0.385f, -0.86f),
        GuideHand(knuckles = 0.18f, joints = 0.18f, spread = 0.08f, bend = -58f, palm = GuideHand.DOWN, thumb = 0.1f),
    )
    val GLIDE_OUT_OTHER = GLIDE_OUT.mirrored()
    val GLIDE_BACK_OTHER = GLIDE_BACK.mirrored()

    /** How far the wrists bend in their circles, in degrees: up and down, toward the little finger, toward the thumb. */
    private const val SWING_BEND = 52f
    private const val SWING_OUT = 27f
    private const val SWING_IN = 18f
}
