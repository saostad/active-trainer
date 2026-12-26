package com.activetrainer.game.motion

import com.activetrainer.game.figure.FigureRenderer
import com.activetrainer.game.figure.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A care move solved at every moment: [at] 0 is the position it starts from, at 1 where it goes. */
internal class CareMove(val at: (Float) -> PoseGuide) {
    val start: PoseGuide = at(0f)
    val end: PoseGuide = at(1f)

    fun mirrored() = CareMove { at(it).mirrored() }
}

/**
 * The moves of the neck, lower-back and leg-vein sessions, worked out in metres on the figure's own limb lengths so
 * that whatever carries the body, a chair, a bar, a wall or the floor, stays where it is while the rest moves.
 *
 * Side-on they face the screen's right, the figure's right side nearest the viewer. Angles of the legs are from
 * hanging straight down, positive forward, as in [LegMotion.stride]; those of the trunk are from level ahead, so a
 * body on its back lies at 180 and one face down at 0.
 */
internal object CareGuides {
    private const val UPPER_ARM = 0.2535f
    private const val FOREARM = 0.2656f

    /** Where the hip and shoulder joints are over the mat when the body lies on it. */
    const val LYING = 0.12f

    fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    fun ease(t: Float) = t.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

    /** A body side-on, its trunk [trunk] degrees from level ahead over a pelvis tipped [pelvis] degrees the same way. */
    fun body(
        trunk: Float, near: LegMotion, far: LegMotion = near, arm: ArmAim, hand: GuideHand = GuideHand.RELAXED,
        pelvis: Float = trunk, depth: Float = 0f, shift: Float = 0f, head: Float = 0f, prop: StageProp? = null, above: Float = 0f,
        farArm: ArmAim = arm, farHand: GuideHand = hand,
    ): PoseGuide {
        val rad = trunk * PI.toFloat() / 180f
        val shoulder = Point(cos(rad), -sin(rad))
        // The flat figure has no depth: it shows an aimed arm's outline, and a hand on the head beside it.
        fun limb(arm: ArmAim, same: LegMotion, other: LegMotion) = when (arm) {
            is ArmAim.Along -> {
                val elbow = Point(shoulder.x + arm.upper.normalized().z * 0.5f, shoulder.y - arm.upper.normalized().y * 0.5f)
                GuideLimb(shoulder, elbow, Point(elbow.x + arm.lower.normalized().z * 0.48f, elbow.y - arm.lower.normalized().y * 0.48f), aim = arm)
            }
            is ArmAim.Holding -> if (arm.on == Hold.HEAD) {
                GuideLimb(shoulder, Point(shoulder.x * 1.1f, shoulder.y * 1.1f - 0.36f), Point(shoulder.x * 1.36f, shoulder.y * 1.36f - 0.06f), aim = arm)
            } else {
                val knee = (if (arm.on == Hold.OTHER_KNEE) other else same).profile().joint
                fun along(t: Float) = Point(shoulder.x + (knee.x - shoulder.x) * t, shoulder.y + (knee.y - shoulder.y) * t)
                val reach = (0.98f / shoulder.distanceTo(knee)).coerceAtMost(1f)
                GuideLimb(shoulder, along(reach / 2f), along(reach), aim = arm)
            }
        }
        return PoseGuide(
            limb(arm, near, far), limb(farArm, far, near), near.profile(), far.profile(), hand, farHand,
            view = GuideView.FACING_RIGHT, centreShift = shift, pelvisPitch = 90f - pelvis, headPitch = head,
            motion = BodyMotion(near, far, depth = depth), prop = prop, above = above,
        )
    }

    /** An arm from a shoulder at [from] to a hand at [to], both side-on, the elbow bending toward [elbow]. */
    fun reach(from: At, to: At, out: Float, elbow: Vec3): ArmAim.Along {
        val way = to - from
        val (upper, lower) = bent(Vec3(out, way.y, way.z), UPPER_ARM, FOREARM, elbow)
        return ArmAim.Along(upper, lower)
    }

    fun leg(hips: At, ankle: At, pitch: Float): LegMotion = (ankle - hips).let { LegMotion.reach(it.z, -it.y, pitch) }

    // ---- Neck ----------------------------------------------------------------------------------------------------

    private val seatedLeg = GuideLimb(Point(-0.22f, 0f), Point(-0.86f, 0.04f), Point(-0.05f, 0.07f), lowerForward = true)

    /**
     * The median nerve floss, the arm on the screen's left out to the side with its palm up: the hand drops back as the
     * head comes toward it, then the fingers lift as the head leans away.
     */
    val NERVE_FLOSS = CareMove { t ->
        val shoulder = Point(-0.38f, -1f)
        PoseGuide(
            GuideLimb(shoulder, Point(-0.87f, -0.99f), Point(-1.35f, -0.97f)),
            GuideLimb(Point(0.38f, -1f), Point(0.60f, -0.56f), Point(0.72f, -0.10f), aim = ArmAim.Holding(Hold.SAME_KNEE, Vec3(-0.03f, 0.10f, 0.02f), Vec3(1f, -0.3f, -0.3f))),
            seatedLeg, seatedLeg.mirrored(),
            leftHand = GuideHand.OPEN.copy(palm = GuideHand.UP, bend = lerp(66f, -42f, t)),
            rightHand = GuideHand.RELAXED.copy(palm = GuideHand.DOWN),
            headTilt = lerp(-22f, 24f, t),
        )
    }

    /** On the back with the knees bent, the feet [out] metres from the hips. */
    fun kneesBent(out: Float = 0.50f) = LegMotion.reach(out, LYING - 0.0765f, 0f)

    /** Lying on the back, the arms sweep along the mat from beside the hips to over the head. */
    val BACK_ANGELS = CareMove { t ->
        val turn = lerp(22f, 158f, t) * PI.toFloat() / 180f
        val fold = lerp(4f, 22f, sin(PI.toFloat() * t)) * PI.toFloat() / 180f
        fun way(a: Float) = Vec3(sin(a), -0.17f, cos(a))
        val arm = ArmAim.Along(way(turn - fold), way(turn + fold))
        body(180f, kneesBent(), arm = arm, hand = GuideHand.OPEN.copy(palm = GuideHand.UP), shift = 0.05f, above = 30f)
    }

    private val cradling = ArmAim.Holding(Hold.HEAD, Vec3(0.14f, 0.02f, -0.05f), Vec3(0.4f, -1f, 0.6f))
    private const val ROLLER = 0.15f

    /** The hips just off the mat and the head in the hands, the feet walk the back over a roller from its middle to the base of the neck. */
    val MID_BACK_ROLL = CareMove { t ->
        val gone = 0.26f * t
        val hips = At(gone, 0.215f)
        // The body rides on top of the roller, which itself rolls half as far.
        val roll = StageProp(StageProp.Kind.ROLL, z = -0.25f + gone / 2f, top = ROLLER, across = -0.30f to 0.30f)
        body(
            177f, leg(hips, At(0.60f, 0.0765f), 0f), arm = cradling, hand = GuideHand.OPEN.copy(palm = GuideHand.UP),
            depth = hips.z, shift = 0.05f, head = 16f, prop = roll,
        )
    }

    /** Knees bent on the back, the chin tucks and the head comes just off the mat. */
    val CHIN_TUCK_HOLD = CareMove { t ->
        body(180f, kneesBent(), arm = KneeCareGuides.SUPINE_ARM, hand = GuideHand.MAT_FLAT, shift = 0.05f, head = lerp(-4f, 20f, t))
    }

    // ---- Lower back ----------------------------------------------------------------------------------------------

    private const val BED = 0.52f

    /** The chest on a pillow over the edge of a bed, the hips off it, the knees soft and the toes on the floor. */
    val BED_RELEASE = CareMove {
        val hips = At(0f, 0.745f)
        val toes = At(-0.36f, 0.0135f)
        val leg = leg(hips, ankleOver(toes, 42f), 42f)
        val bed = StageProp(
            StageProp.Kind.BLOCKS, 0f, BED,
            blocks = listOf(
                StageBlock(-0.50f, 0.50f, 0f, BED - 0.16f, 0.06f, 1.42f),
                StageBlock(-0.50f, 0.50f, BED - 0.16f, BED, 0.04f, 1.42f, soft = true),
                StageBlock(-0.30f, 0.30f, BED, BED + 0.09f, 0.05f, 0.42f, soft = true),
            ),
        )
        body(
            -3f, leg, arm = ArmAim.Along(Vec3(0.75f, -0.42f, 0.55f), Vec3(-0.72f, -0.08f, 0.68f)), hand = GuideHand.MAT_DOWN,
            shift = 0.45f, head = -6f, prop = bed,
        ).withFeet(FootPose.TUCKED_TOES)
    }

    /** The toes stay on the floor behind while the knees soften and the body hangs from the hands. */
    private fun hanging(hips: At, toes: At, heel: Float) = leg(hips, ankleOver(toes, heel), heel)

    private const val BAR = 1.96f

    /** Hands on a bar overhead, the knees soften until the arms carry the body and only the toes touch the floor. */
    val BAR_HANG = CareMove { t ->
        val hips = At(0f, lerp(0.975f, 0.885f, t))
        val shoulder = hips + toward(90f, TRUNK)
        val posts = listOf(-0.62f to -0.57f, 0.57f to 0.62f).map { (l, r) -> StageBlock(l, r, 0f, BAR + 0.03f, -0.03f, 0.03f) }
        body(
            90f, hanging(hips, At(lerp(0.02f, -0.36f, ease(t)), 0.0135f), lerp(8f, 66f, t)),
            arm = reach(shoulder, At(0.02f, BAR - 0.075f), 0.05f, Vec3(1f, -0.2f, 0.5f)), hand = GuideHand.FIST.copy(palm = GuideHand.FRONT),
            prop = StageProp(StageProp.Kind.BLOCKS, 0f, BAR, blocks = posts + StageBlock(-0.62f, 0.62f, BAR - 0.015f, BAR + 0.02f, -0.018f, 0.018f)),
        ).withFeet(FootPose.TUCKED_TOES).copy(upright = true)
    }

    private const val CHAIR_BACK = 0.87f
    private const val SEAT = 0.45f

    /** A chair turned away from the body on each side, its back beside the hip. */
    private fun chairBeside(side: Int): List<StageBlock> {
        fun block(near: Float, far: Float, bottom: Float, top: Float, back: Float, front: Float) =
            if (side < 0) StageBlock(-far, -near, bottom, top, back, front) else StageBlock(near, far, bottom, top, back, front)
        return listOf(
            block(0.62f, 0.66f, 0f, SEAT, -0.20f, -0.16f), block(0.62f, 0.66f, 0f, SEAT, 0.16f, 0.20f),
            block(0.24f, 0.66f, SEAT - 0.05f, SEAT, -0.20f, 0.20f),
            block(0.24f, 0.28f, 0f, CHAIR_BACK, -0.20f, -0.16f), block(0.24f, 0.28f, 0f, CHAIR_BACK, 0.16f, 0.20f),
            block(0.24f, 0.28f, SEAT + 0.16f, CHAIR_BACK, -0.20f, 0.20f),
        )
    }

    /** Between two chairs, the straight arms press on their backs and take the weight off the spine. */
    val CHAIR_RELEASE = CareMove { t ->
        val hips = At(0f, lerp(0.985f, 0.965f, t))
        val shoulder = hips + toward(90f, TRUNK)
        body(
            90f, hanging(hips, At(lerp(0.08f, -0.34f, ease(t)), 0.0135f), lerp(0f, 62f, t)),
            arm = reach(shoulder, At(0f, CHAIR_BACK + 0.07f), 0.075f, Vec3(0.4f, 0f, -1f)),
            hand = GuideHand(knuckles = 0.35f, joints = 0.35f, bend = 62f, palm = GuideHand.BACK),
            prop = StageProp(StageProp.Kind.BLOCKS, 0f, CHAIR_BACK, blocks = chairBeside(-1) + chairBeside(1)),
        ).withFeet(FootPose.TUCKED_TOES).copy(upright = true)
    }

    /** The forearm and shoulder on a wall at the screen's left, the other hand pushes the hips toward it. */
    val SIDE_SHIFT = CareMove { t ->
        val hips = lerp(0.075f, -0.105f, ease(t))
        val shoulders = -0.05f
        fun leg(side: Float): LegMotion {
            // The feet stay where they are, a little out from the wall, while the hips glide over them.
            val way = Vec3(side * 0.12f + 0.02f - (hips + side * 0.09f), -0.90f, 0f).normalized()
            return LegMotion(way, way, 0f)
        }
        val lean = (shoulders - hips) / TRUNK
        fun at(x: Float, y: Float) = Point(lean + x, y)
        val left = leg(-1f)
        val right = leg(1f)
        PoseGuide(
            GuideLimb(at(-0.38f, -0.99f), at(-0.86f, -1.02f), at(-0.90f, -1.50f)),
            GuideLimb(at(0.38f, -0.99f), at(0.72f, -0.62f), at(0.34f, -0.20f), aim = ArmAim.Holding(Hold.HIPS, Vec3(0.19f, 0.02f, 0.02f), Vec3(1f, 0f, -0.2f))),
            left.project(Point(-0.19f, 0f)), right.project(Point(0.19f, 0f)),
            leftHand = GuideHand.OPEN.copy(palm = GuideHand.SCREEN_LEFT), rightHand = GuideHand.OPEN.copy(palm = GuideHand.SCREEN_LEFT, bend = 40f),
            motion = BodyMotion(left, right, shift = hips),
            prop = StageProp(StageProp.Kind.BLOCKS, 0f, 1.95f, blocks = listOf(StageBlock(-0.64f, -0.52f, 0f, 1.95f, -0.45f, 0.45f))),
        )
    }

    val legsBehind = LegMotion.stride(-85f, -92f, 163f)

    /** The forehead resting on the backs of the hands. */
    private val underForehead = ArmAim.Along(Vec3(0.90f, -0.14f, 0.42f), Vec3(-0.86f, -0.115f, 0.50f))

    val PRONE_REST = CareMove { body(0f, legsBehind, arm = underForehead, hand = GuideHand.MAT_DOWN, shift = -0.35f) }

    /** Face down over a pillow, which rounds the lower back a little. */
    val PRONE_PILLOW = CareMove {
        val pillow = StageProp(StageProp.Kind.BLOCKS, 0f, 0.09f, blocks = listOf(StageBlock(-0.32f, 0.32f, 0f, 0.09f, -0.02f, 0.30f, soft = true)))
        body(-7f, LegMotion.stride(-84f, -86f, 160f), arm = underForehead, hand = GuideHand.MAT_DOWN, shift = -0.35f, pelvis = -2f, head = -15f, prop = pillow)
    }

    /**
     * The chest coming up off the mat to [top] degrees while the hips stay on it, the hands [ahead] metres in front of
     * the lying shoulders.
     */
    private fun chestUp(
        top: Float, ahead: Float, elbow: Vec3, out: Float, head: Float, onForearms: Boolean = false,
    ) = CareMove { t -> chestLifted(top * t, t, ahead, elbow, out, lerp(4f, head, t), onForearms) }

    private fun chestLifted(
        lift: Float, t: Float, ahead: Float, elbow: Vec3, out: Float, head: Float, onForearms: Boolean,
    ): PoseGuide {
        // The back curves up from the pelvis, so the shoulders come back and up less than a straight trunk would bring them.
        val shoulder = At(TRUNK * cos(lift * CURVE), LYING + 0.01f + TRUNK * sin(lift * CHEST_RISE))
        val hand = At(TRUNK + ahead, if (onForearms) lerp(0.06f, 0.02f, t) else WRIST - BELLY)
        // Lying flat, there is no room under the shoulders: the elbows start out to the sides.
        val arm = reach(shoulder, hand, out, if (onForearms) Vec3(lerp(1f, elbow.x, t), lerp(-0.05f, elbow.y, t), 0f) else elbow)
        return body(
            lift, legsBehind, arm = arm, hand = if (onForearms) GuideHand.MAT_DOWN else arm.flatHand(),
            pelvis = lift * 0.12f, shift = -0.35f, head = head,
        )
    }

    /** A hand flat on the mat however steeply its forearm comes down. */
    fun ArmAim.Along.flatHand(): GuideHand {
        val steep = Math.toDegrees(kotlin.math.atan2(lower.z, -lower.y).toDouble()).toFloat()
        return GuideHand.FLOOR_PALM.copy(palm = GuideHand.DOWN, bend = 86f - steep)
    }

    /** Lying on the front, the belly is this much lower under the hip joints than the back is lying on that. */
    private const val BELLY = 0.035f

    private const val CURVE = 0.85f * PI.toFloat() / 180f
    private const val CHEST_RISE = 0.71f * PI.toFloat() / 180f

    /** Propped on the elbows, right under the shoulders. */
    val PRONE_ELBOWS = chestUp(23f, 0.215f, Vec3(0.45f, -1f, 0f), 0.04f, -14f, onForearms = true)

    /** The hands press the chest halfway up. */
    val HALF_PRESS_UP = chestUp(33f, 0.10f, Vec3(0.7f, 0f, -1f), 0.10f, -14f)

    /** The elbows straight, the hips still heavy on the mat. */
    val FULL_PRESS_UP = chestUp(52f, 0.10f, Vec3(0.7f, 0f, -1f), 0.10f, -18f)

    // ---- Legs ----------------------------------------------------------------------------------------------------

    /** How high the hips are over the floor on the chair, the feet flat on it. */
    private const val SITTING = 0.555f

    /** A chair seen side-on under a sitting body, from its far legs to its near ones. */
    private val chair = StageProp(
        StageProp.Kind.BLOCKS, 0f, SEAT,
        blocks = listOf(
            StageBlock(0.17f, 0.21f, 0f, SEAT, -0.22f, -0.18f), StageBlock(0.17f, 0.21f, 0f, SEAT, 0.18f, 0.22f),
            StageBlock(-0.21f, 0.21f, SEAT - 0.05f, SEAT, -0.22f, 0.22f), StageBlock(-0.21f, 0.21f, SEAT + 0.12f, 0.92f, -0.25f, -0.21f),
            StageBlock(-0.21f, -0.17f, 0f, 0.92f, -0.25f, -0.21f), StageBlock(-0.21f, -0.17f, 0f, SEAT, 0.18f, 0.22f),
        ),
    )
    private val footDown = LegMotion.stride(88f, 0f, 0f)

    /** The hands on the sides of the seat. */
    private val onSeat = ArmAim.Along(Vec3(0.24f, -1f, -0.34f), Vec3(0.06f, -1f, 0.38f))

    private fun seated(near: LegMotion, far: LegMotion = footDown) =
        body(93f, near, far, arm = onSeat, hand = GuideHand.RELAXED.copy(palm = GuideHand.SCREEN_RIGHT), shift = 0.35f, prop = chair)

    private const val SHIN_OUT = 74f

    /** One leg held out straight from the chair, its foot pulled up and pushed down. */
    val ANKLE_PUMP = CareMove { t -> seated(LegMotion.stride(84f, SHIN_OUT, lerp(-SHIN_OUT - 18f, -SHIN_OUT + 40f, t))) }

    /** The foot circles one way and a half round, and back the other way. */
    val ANKLE_CIRCLE = CareMove { t ->
        val turn = 3f * PI.toFloat() * t
        seated(LegMotion.stride(84f, SHIN_OUT, -SHIN_OUT + 10f - 24f * cos(turn)).copy(swing = 26f * sin(turn)))
    }

    /** One knee up at each end, both feet down between. */
    val SEATED_MARCH = CareMove { t ->
        fun leg(up: Float) = ease(up).let { LegMotion.stride(88f + 30f * it, 8f * it, -8f * it) }
        seated(leg(1f - 2f * t), leg(2f * t - 1f))
    }

    private const val RISE = 38f

    /** Holding the back of a chair, up onto the toes and down again. */
    val CALF_RAISE = CareMove { t ->
        val ankle = ankleOver(At(0.13f, 0.0135f), RISE * t)
        val ankleFlat = ankleOver(At(0.13f, 0.0135f), 0f)
        val hips = ankle + At(0.01f, 0.905f)
        val shoulder = hips + toward(89f, TRUNK)
        val leg = leg(hips, ankle, RISE * t)
        val back = ankleFlat.z + 0.42f
        val chair = StageProp(
            StageProp.Kind.BLOCKS, 0f, 0.92f,
            blocks = listOf(
                StageBlock(0.17f, 0.21f, 0f, SEAT, back + 0.40f, back + 0.44f), StageBlock(0.17f, 0.21f, 0f, 0.92f, back, back + 0.04f),
                StageBlock(-0.21f, 0.21f, SEAT - 0.05f, SEAT, back, back + 0.44f), StageBlock(-0.21f, 0.21f, SEAT + 0.14f, 0.92f, back, back + 0.04f),
                StageBlock(-0.21f, -0.17f, 0f, SEAT, back + 0.40f, back + 0.44f), StageBlock(-0.21f, -0.17f, 0f, 0.92f, back, back + 0.04f),
            ),
        )
        body(
            89f, leg, arm = reach(shoulder, At(back + 0.01f, 0.955f), 0.01f, Vec3(0.25f, -1f, 0f)),
            hand = GuideHand(knuckles = 0.45f, joints = 0.35f, bend = 12f, palm = GuideHand.DOWN), depth = hips.z, prop = chair,
        ).withFeet(FootPose.TUCKED_TOES).copy(upright = true)
    }

    /** The back slides down a wall behind it until the thighs carry the body. */
    val WALL_SIT = CareMove { t ->
        val hips = At(0f, lerp(0.88f, 0.575f, t))
        val ankle = At(0.47f, 0.0765f)
        val wall = StageProp(StageProp.Kind.BLOCKS, 0f, 1.95f, blocks = listOf(StageBlock(-0.62f, 0.62f, 0f, 1.95f, -0.25f, -0.125f)))
        body(
            90f, leg(hips, ankle, 0f), arm = ArmAim.Along(Vec3(0.30f, -1f, 0.02f), Vec3(0.10f, -1f, lerp(0.05f, 0.30f, t))),
            hand = GuideHand.RELAXED.copy(palm = GuideHand.SCREEN_RIGHT), shift = 0.1f, prop = wall,
        )
    }

    /** On the back, one straight leg lifted while the other knee stays bent. */
    val LYING_LEG_RAISE = CareMove { t ->
        val up = 90f + 44f * t
        body(180f, LegMotion.stride(up, up, -78f - 44f * t), kneesBent(), arm = KneeCareGuides.SUPINE_ARM, hand = GuideHand.MAT_FLAT, shift = 0.2f)
    }

    /** On the back, both legs pedal one turn and a half, and back the other way. */
    val BICYCLE = CareMove { t ->
        fun leg(turn: Float): LegMotion {
            val thigh = 168f + 30f * cos(turn)
            val shin = thigh - 58f - 46f * cos(turn - 0.75f)
            return LegMotion.stride(thigh, shin, -shin + 28f)
        }
        val turn = 3f * PI.toFloat() * t
        body(180f, leg(turn), leg(turn + PI.toFloat()), arm = KneeCareGuides.SUPINE_ARM, hand = GuideHand.MAT_FLAT, shift = 0.05f)
    }

    /** The hips near a wall and the heels resting high on it, the knees soft. */
    val LEGS_UP_WALL = CareMove {
        val leg = LegMotion.stride(166f, 174f, -168f)
        val wall = StageProp(StageProp.Kind.WALL, z = 0.21f, top = 1.45f)
        body(180f, leg, arm = ArmAim.Along(Vec3(0.55f, -0.13f, 1f), Vec3(0.45f, -0.13f, 1f)), hand = GuideHand.OPEN.copy(palm = GuideHand.UP), shift = -0.1f, prop = wall)
    }

    // ---- The other side ------------------------------------------------------------------------------------------

    val NERVE_FLOSS_MIRRORED = NERVE_FLOSS.mirrored()
    val SIDE_SHIFT_MIRRORED = SIDE_SHIFT.mirrored()
    val ANKLE_PUMP_MIRRORED = ANKLE_PUMP.mirrored()
    val ANKLE_CIRCLE_MIRRORED = ANKLE_CIRCLE.mirrored()
    val LYING_LEG_RAISE_MIRRORED = LYING_LEG_RAISE.mirrored()

    // ---- Common mistakes -----------------------------------------------------------------------------------------

    /** The common mistake of a care move beside the right way, for the ones that need a pose of their own. */
    class Mistake(val right: PoseGuide, val wrong: PoseGuide, val parts: Set<Int>, val yaw: Float? = null)

    private val ARMS = setOf(FigureRenderer.LEFT_ARM, FigureRenderer.RIGHT_ARM)
    private val LEGS = setOf(FigureRenderer.LEFT_LEG, FigureRenderer.RIGHT_LEG)
    private val NEAR_LEG = setOf(FigureRenderer.LEFT_LEG)
    private val TRUNK_ONLY = setOf(FigureRenderer.TORSO)

    /** Pressed up with the hips coming off the mat too: the back stays straight and nothing opens. */
    private fun hipsLifted(right: PoseGuide, hand: At): PoseGuide {
        val hips = At(0f, 0.30f)
        val shoulder = hips + toward(24f, TRUNK)
        val arm = reach(shoulder, hand, 0.08f, Vec3(0.4f, -0.4f, -1f))
        val flat = arm.flatHand()
        val knees = Math.toDegrees(kotlin.math.asin((hips.y - 0.07f) / 0.446f).toDouble()).toFloat()
        return right.copy(
            leftArm = right.leftArm.copy(aim = arm), rightArm = right.rightArm.copy(aim = arm), leftHand = flat, rightHand = flat, pelvisPitch = 66f,
            motion = LegMotion.stride(-90f + knees, -92f, 163f).let { BodyMotion(it, it) },
        ).let { it.copy(leftArm = it.leftArm.copy(start = Point(0.914f, -0.407f)), rightArm = it.rightArm.copy(start = Point(0.914f, -0.407f))) }
    }

    /** By the coach's name for the move. */
    val MISTAKES: Map<String, Mistake> by lazy {
        fun PoseGuide.arms(aim: ArmAim) = copy(leftArm = leftArm.copy(aim = aim), rightArm = rightArm.copy(aim = aim))
        fun PoseGuide.near(leg: LegMotion) = copy(motion = requireNotNull(motion).copy(left = leg))
        fun PoseGuide.both(leg: LegMotion) = copy(motion = requireNotNull(motion).copy(left = leg, right = leg))
        val angels = BACK_ANGELS.at(0.75f)
        val wallFeetIn = leg(At(0f, 0.575f), At(0.20f, 0.0765f), 0f)
        val pump = ANKLE_PUMP.start
        val circle = ANKLE_CIRCLE.start
        val rise = CALF_RAISE.end
        val march = SEATED_MARCH.start
        fun PoseGuide.leaned(trunk: Float): PoseGuide {
            val rad = trunk * PI.toFloat() / 180f
            fun GuideLimb.from(p: Point) = copy(start = p, joint = Point(joint.x + p.x - start.x, joint.y + p.y - start.y), end = Point(end.x + p.x - start.x, end.y + p.y - start.y))
            val shoulder = Point(cos(rad), -sin(rad))
            return copy(leftArm = leftArm.from(shoulder), rightArm = rightArm.from(shoulder), pelvisPitch = 90f - trunk)
        }
        mapOf(
            "back_angels" to Mistake(angels, angels.arms(ArmAim.Along(Vec3(0.45f, 0.75f, -0.5f), Vec3(0.35f, 0.75f, -0.6f))), ARMS),
            "bed_release" to Mistake(BED_RELEASE.start, BED_RELEASE.start.both(LegMotion.stride(-53f, -53f, 60f)), LEGS),
            "bar_hang" to Mistake(
                BAR_HANG.end,
                BAR_HANG.end.let { hang ->
                    val hips = At(0f, 1.07f)
                    hang.arms(reach(hips + toward(90f, TRUNK), At(0.02f, BAR - 0.075f), 0.08f, Vec3(1f, -0.6f, 0.3f)))
                        .let { it.copy(motion = requireNotNull(it.motion).copy(clearance = 0.185f)) }
                },
                ARMS, yaw = 48f,
            ),
            "prone_elbows" to Mistake(PRONE_ELBOWS.end, hipsLifted(PRONE_ELBOWS.end, At(0.60f, WRIST)), TRUNK_ONLY),
            "half_press_up" to Mistake(HALF_PRESS_UP.end, hipsLifted(HALF_PRESS_UP.end, At(0.50f, WRIST)), TRUNK_ONLY),
            "full_press_up" to Mistake(FULL_PRESS_UP.end, hipsLifted(FULL_PRESS_UP.end, At(0.50f, WRIST)), TRUNK_ONLY),
            "ankle_pump" to Mistake(pump, pump.near(LegMotion.stride(84f, 28f, -30f)), NEAR_LEG),
            "ankle_circle" to Mistake(circle, circle.near(LegMotion.stride(100f, 96f, -100f)), NEAR_LEG),
            "seated_march" to Mistake(march, march.leaned(122f), TRUNK_ONLY),
            "calf_raise" to Mistake(rise, rise.leaned(58f), TRUNK_ONLY),
            "wall_sit" to Mistake(WALL_SIT.end, WALL_SIT.end.both(wallFeetIn), LEGS),
            "lying_leg_raise" to Mistake(LYING_LEG_RAISE.end, LYING_LEG_RAISE.end.near(LegMotion.stride(134f, 72f, -60f)), NEAR_LEG),
            "bicycle" to Mistake(
                BICYCLE.at(1f / 6f),
                BICYCLE.at(1f / 6f).let { it.copy(motion = BodyMotion(LegMotion.stride(98f, 96f, -60f), LegMotion.stride(150f, 62f, -34f))) }, LEGS,
            ),
            "legs_up_wall" to Mistake(LEGS_UP_WALL.start, LEGS_UP_WALL.start.leaned(203f).both(LegMotion.stride(178f, 180f, -170f)), TRUNK_ONLY),
        )
    }
}
