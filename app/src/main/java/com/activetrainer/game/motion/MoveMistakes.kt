package com.activetrainer.game.motion

import com.activetrainer.audio.CoachLines
import com.activetrainer.game.figure.ExerciseMuscles
import com.activetrainer.game.figure.FigureRenderer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** The common mistake of a move beside the right way, as the coach's "wrong" sentence describes it. */
internal class MistakeDemo(
    val right: PoseGuide,
    val wrong: PoseGuide,
    /** The body parts it shows in, as the figure's colour groups. */
    val parts: Set<Int>,
    /** A mistake too small to see on the whole figure is shown close up. */
    val region: BodyRegion?,
    /** Turns a figure that faces the viewer, for a mistake seen from the side. */
    val yaw: Float?,
)

/** A part of the body to look at closely. */
internal enum class BodyRegion {
    /** The head and shoulders. */
    NECK,

    /** The shoulders, with the head and the chest. */
    SHOULDERS,

    /** From the head to the hips. */
    UPPER_BODY,
    HIPS,

    /** The knee and shin of the figure's side on the screen's left or right. */
    LEFT_KNEE,
    RIGHT_KNEE,

    /** The foot and ankle of one side. */
    LEFT_FOOT,
    RIGHT_FOOT,
    FEET,
}

/** A move as the coach demonstrates it while talking: the position it waits in, the move itself, and the mistake to avoid. */
internal class CoachDemo(
    val family: String?,
    val muscles: ExerciseMuscles,
    /** The moving part, for a move too small to follow on the whole figure. */
    val closeUp: BodyRegion?,
    /** Seen from behind or the side in the close-up. */
    val closeUpYaw: Float?,
    val mistake: MistakeDemo?,
    /** The position it waits in. */
    val opening: MoveDemo,
    private val frame: (ms: Long, holdMs: Long) -> MoveDemo,
) {
    /** The move [ms] after it was first shown, starting from its first pose and resting [holdMs] on each. */
    fun at(ms: Long, holdMs: Long = DemoCycle.POSE_HOLD_MS): MoveDemo = frame(ms, holdMs)
}

internal object CoachDemos {
    private val cache = HashMap<String, CoachDemo?>()

    /** The demonstration of the move with this key, or null when this version has no such move. */
    fun of(moveKey: String): CoachDemo? = cache.getOrPut(moveKey) {
        val name = moveKey.substringAfter(':')
        when (moveKey.substringBefore(':')) {
            "desk" -> DeskExercise.entries.firstOrNull { it.name == name }?.let { ex ->
                demo(moveKey, listOf(ex.guideA, ex.guideB), ExerciseMusclesLibrary.forDesk(ex), ex.opening()) { ms, _ -> ex.demoAt(ms, 0L) }
            }
            "circuit" -> CircuitMove.entries.firstOrNull { it.name == name }?.let { move ->
                demo(moveKey, move.keys.map { it.guide }, ExerciseMusclesLibrary.forCircuit(move), move.opening()) { ms, _ -> move.demoAt(ms) }
            }
            "morning" -> MorningExercise.entries.firstOrNull { it.name == name }?.let { ex ->
                demo(moveKey, listOf(ex.guideA, ex.guideB), ExerciseMusclesLibrary.forWorkout(ex), ex.opening()) { ms, hold -> ex.demoAt(ms, hold) }
            }
            "yoga" -> YogaPose.entries.firstOrNull { it.name == name }?.let { pose ->
                demo(moveKey, listOf(PoseGuide.REST, pose.guide), ExerciseMusclesLibrary.forYoga(pose), pose.demo()) { ms, hold ->
                    // Into the pose from standing, and then it is held.
                    val frame = if (ms < hold + YOGA_MOVE_MS) DemoCycle.at(ms, YOGA_MOVE_MS, hold) else DemoFrame(1f)
                    pose.demo().copy(from = PoseGuide.REST.standing(PoseGuide.REST), blend = frame.blend)
                }
            }
            else -> null
        }
    }

    private fun demo(key: String, poses: List<PoseGuide>, muscles: ExerciseMuscles, opening: MoveDemo, at: (Long, Long) -> MoveDemo): CoachDemo {
        val family = CoachLines.voiceOf(key)?.family
        val start = poses.first()
        val peak = poses.maxByOrNull { distance(start, it) } ?: start
        val near = if (start.workingLeg(peak) == 0) BodyRegion.LEFT_KNEE else BodyRegion.RIGHT_KNEE
        val closeUp = when (family) {
            "quad_set", "short_arc" -> near
            "shoulder_drop", "neck_release", "circle_crunch", "heel_touch", "posture_reset", "chin_tuck", "neck_pull" -> BodyRegion.NECK
            "ankle_pump", "ankle_circle" -> if (near == BodyRegion.LEFT_KNEE) BodyRegion.LEFT_FOOT else BodyRegion.RIGHT_FOOT
            "rows" -> BodyRegion.UPPER_BODY
            "reverse_crunch" -> BodyRegion.HIPS
            "squat_calf" -> BodyRegion.FEET
            else -> null
        }
        return CoachDemo(
            family, muscles, closeUp, closeUpYaw = if (family == "rows") BEHIND else null,
            mistake = family?.let { MoveMistakes.of(it, poses, peak) }, opening = opening, frame = at,
        )
    }

    private const val YOGA_MOVE_MS = 1_800L

    /** The shoulder blades show from behind. */
    private const val BEHIND = 160f
}

/** Turns a move's right pose into its common mistake. */
internal object MoveMistakes {
    /** The families whose mistake each of these shows. */
    private val kinds: Map<String, Kind> = buildMap {
        fun all(kind: Kind, vararg families: String) = families.forEach { put(it, kind) }
        all(Kind.PARTIAL, "bridge", "heel_bridge", "touch_knee", "warrior_one")
        all(Kind.SAG, "plank", "side_plank", "push_up", "knee_plank", "plank_toe", "plank_walk", "arm_walk", "burpee")
        all(Kind.LEG_TOO_HIGH, "quad_set", "short_arc", "side_leg", "bird_dog", "donkey_kick")
        all(Kind.LEG_DROPS, "single_bridge")
        all(Kind.KNEE_BENDS, "leg_raise")
        all(Kind.LEG_STRAIGHT, "toe_tap", "peaceful_warrior")
        all(Kind.FRONT_KNEE_BENDS, "triangle")
        all(Kind.LEGS_OVER_HEAD, "reverse_crunch")
        all(
            Kind.KNEES_IN, "squat", "chair", "goddess", "squat_calf", "side_step_squat", "squat_reach", "sumo_squat", "reverse_lunge", "hoop_shot",
        )
        all(
            Kind.FOLDS_FORWARD, "rows", "hip_march", "side_stretch", "crescent", "high_knees", "side_crunch", "run", "bounce_squat",
            "side_squat", "pull_knee", "hamstring_curl", "march", "lunge_press", "quad_stretch", "side_reach", "seated_side",
            "cross_reach", "knee_chop", "wide_narrow", "cross_step",
        )
        all(Kind.SLUMPS, "mountain", "front_kick", "side_steps", "woodchop", "butterfly")
        all(
            Kind.SHRUGS, "nerve_glide", "prayer_press", "shoulder_drop", "neck_release", "heart_center", "arms_open", "punches", "sunrise",
            "nerve_floss", "chair_release", "front_side_punches", "neck_pull",
        )
        all(Kind.ELBOWS_BENT, "overhead_unwind", "upward_salute", "dip_reach", "reach_up", "sky_press", "swing_up")
        all(Kind.ARMS_LOW, "goalpost", "open_book", "star", "warrior_two", "jumping_jack", "stars", "hook_knee", "victory_march")
        all(Kind.ARMS_WIDE, "jump_rope")
        all(Kind.HEAD_FORWARD, "wall_angels", "posture_reset")
        all(Kind.HEAD_DOWN, "circle_crunch", "squat_knee_elbow", "cross_crunch", "heel_touch", "straddle", "chin_tuck")
        all(Kind.HEAD_BACK, "swimmer", "back_extension", "forward_fold", "back_roll", "prone_pillow", "prone_rest")
        all(Kind.TIPS_SIDEWAYS, "crane", "side_kick", "side_shift")
        all(Kind.FOOT_ON_KNEE, "tree")
    }

    private enum class Kind(val region: BodyRegion? = null, val yaw: Float? = null) {
        PARTIAL, SAG, LEG_TOO_HIGH, LEG_DROPS, KNEE_BENDS, LEG_STRAIGHT, FRONT_KNEE_BENDS, LEGS_OVER_HEAD,
        KNEES_IN(yaw = 0f), FOLDS_FORWARD(yaw = SIDE_ON), SLUMPS(yaw = SIDE_ON), SHRUGS(BodyRegion.SHOULDERS, 0f),
        ELBOWS_BENT, ARMS_LOW, ARMS_WIDE, HEAD_FORWARD(BodyRegion.UPPER_BODY, SIDE_ON), HEAD_DOWN(yaw = 40f), HEAD_BACK(yaw = SIDE_ON), TIPS_SIDEWAYS, FOOT_ON_KNEE,
    }

    /** Far enough round to see the back bend, near enough to know the pose. */
    private const val SIDE_ON = 58f

    val families: Set<String> get() = kinds.keys + CareGuides.MISTAKES.keys + StretchGuides.MISTAKES.keys + AdvancedYogaGuides.MISTAKES.keys

    fun of(family: String, poses: List<PoseGuide>, peak: PoseGuide): MistakeDemo? {
        (CareGuides.MISTAKES[family] ?: StretchGuides.MISTAKES[family] ?: AdvancedYogaGuides.MISTAKES[family])?.let { care ->
            // The other side of a side-on move faces the other way.
            val turned = poses.first().view == GuideView.FACING_LEFT
            fun PoseGuide.sided() = if (turned) mirrored() else this
            return MistakeDemo(care.right.sided(), care.wrong.sided(), care.parts, region = null, yaw = care.yaw)
        }
        val kind = kinds[family] ?: return null
        val start = poses.first()
        val scored = when (kind) {
            // The mistake belongs to one moment of the move: the plank of a burpee, the bottom of a squat.
            Kind.SAG -> poses.maxByOrNull { it.trunkLevel() * 10f + it.legsLong() } ?: peak
            Kind.KNEES_IN -> poses.minByOrNull { it.hipHeight() } ?: peak
            // A neck stretch: where the head hangs over furthest.
            Kind.SHRUGS -> poses.maxByOrNull { abs(it.headTilt) }?.takeIf { it.headTilt != 0f } ?: peak
            else -> peak
        }
        val leg = start.workingLeg(scored)
        val right = scored.asShown()
        val legPart = if (leg == 0) FigureRenderer.LEFT_LEG else FigureRenderer.RIGHT_LEG
        val torso = setOf(FigureRenderer.TORSO)
        val arms = setOf(FigureRenderer.LEFT_ARM, FigureRenderer.RIGHT_ARM)
        val legs = setOf(FigureRenderer.LEFT_LEG, FigureRenderer.RIGHT_LEG)
        val (wrong, parts) = when (kind) {
            Kind.PARTIAL -> start.lerp(right, HALFWAY) to if (family == "bridge" || family == "heel_bridge") torso else setOf(legPart)
            Kind.SAG -> right.sagging() to torso
            Kind.LEG_TOO_HIGH -> right.withLeg(leg) { it.liftedBy(if (family == "quad_set") 16f else 32f) } to setOf(legPart)
            Kind.LEG_DROPS -> {
                val free = right.straighterLeg()
                right.withLeg(free) { it.liftedBy(-34f) } to setOf(if (free == 0) FigureRenderer.LEFT_LEG else FigureRenderer.RIGHT_LEG)
            }
            Kind.KNEE_BENDS -> right.withLeg(leg) { it.kneeDropped(55f) } to setOf(legPart)
            Kind.LEG_STRAIGHT -> {
                val bent = if (right.view == GuideView.FRONT) 1 - right.straighterLeg() else leg
                right.withLeg(bent) { if (right.view == GuideView.FRONT) it.straightened() else it.reachedOut(right) } to
                    setOf(if (bent == 0) FigureRenderer.LEFT_LEG else FigureRenderer.RIGHT_LEG)
            }
            Kind.FRONT_KNEE_BENDS -> {
                val front = if (right.shoulderX() < 0f) 0 else 1
                right.withLeg(front) { it.lunging() } to setOf(if (front == 0) FigureRenderer.LEFT_LEG else FigureRenderer.RIGHT_LEG)
            }
            Kind.LEGS_OVER_HEAD -> right.mapLegs { it.swungToward(right.shoulderX(), 48f) } to legs
            Kind.KNEES_IN -> right.kneesIn() to legs
            Kind.FOLDS_FORWARD -> right.copy(torsoPitch = right.torsoPitch + 38f, headPitch = right.headPitch + 12f) to torso
            Kind.SLUMPS -> right.copy(torsoPitch = right.torsoPitch + 20f, headPitch = right.headPitch + 34f) to torso
            Kind.SHRUGS -> right.copy(shoulderLift = SHRUG, headTilt = right.headTilt * 0.4f) to arms + torso
            Kind.ELBOWS_BENT -> right.mapArms { it.elbowBent() } to arms
            Kind.ARMS_LOW -> right.mapArms { it.sunk(if (family == "goalpost") 34f else 42f) } to arms
            Kind.ARMS_WIDE -> right.mapArms { it.heldOut() } to arms
            Kind.HEAD_FORWARD -> right.copy(torsoPitch = right.torsoPitch + 14f, headPitch = right.headPitch + 28f) to torso
            Kind.HEAD_DOWN -> right.copy(headPitch = right.headPitch + 44f) to torso
            Kind.HEAD_BACK -> right.copy(headPitch = right.headPitch - 46f) to torso
            Kind.TIPS_SIDEWAYS -> right.leaning(if (leg == 0) 26f else -26f) to torso
            Kind.FOOT_ON_KNEE -> right.footOnKnee() to legs
        }
        val sideView = right.view != GuideView.FRONT
        return MistakeDemo(right.shownStanding(), wrong.shownStanding(), parts, kind.region, kind.yaw.takeUnless { sideView })
    }

    private const val HALFWAY = 0.4f
    private const val SHRUG = 40f

    // ---- Reading a pose -------------------------------------------------------------------------------------------

    private fun PoseGuide.shoulderX() = (leftArm.start.x + rightArm.start.x) / 2f
    private fun PoseGuide.shoulderY() = (leftArm.start.y + rightArm.start.y) / 2f
    private fun PoseGuide.hipY() = (leftLeg.start.y + rightLeg.start.y) / 2f
    private fun PoseGuide.hipX() = (leftLeg.start.x + rightLeg.start.x) / 2f

    /** 1 for a trunk level with the floor, 0 for an upright one. */
    private fun PoseGuide.trunkLevel(): Float {
        val dx = abs(shoulderX() - hipX())
        val dy = abs(shoulderY() - hipY())
        return if (dx > dy) 1f else 0f
    }

    private fun GuideLimb.reach() = hypot(end.x - start.x, end.y - start.y)
    private fun PoseGuide.legsLong() = leftLeg.reach() + rightLeg.reach()

    /** How high the hips are over the lower foot. */
    private fun PoseGuide.hipHeight() = maxOf(leftLeg.end.y, rightLeg.end.y) - hipY()
    private fun PoseGuide.straighterLeg() = if (leftLeg.reach() >= rightLeg.reach()) 0 else 1

    // ---- Changing one ---------------------------------------------------------------------------------------------

    private fun PoseGuide.withLeg(side: Int, change: (GuideLimb) -> GuideLimb) =
        if (side == 0) copy(leftLeg = change(leftLeg)) else copy(rightLeg = change(rightLeg))

    private fun PoseGuide.mapLegs(change: (GuideLimb) -> GuideLimb) = copy(leftLeg = change(leftLeg), rightLeg = change(rightLeg))
    private fun PoseGuide.mapArms(change: (GuideLimb) -> GuideLimb) =
        copy(leftArm = change(leftArm).copy(aim = null), rightArm = change(rightArm).copy(aim = null))

    private fun Point.around(centre: Point, degrees: Float): Point {
        val rad = Math.toRadians(degrees.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        return Point(centre.x + (x - centre.x) * c - (y - centre.y) * s, centre.y + (x - centre.x) * s + (y - centre.y) * c)
    }

    private fun GuideLimb.turned(degrees: Float) = copy(joint = joint.around(start, degrees), end = end.around(start, degrees))

    /** The leg swung up from the hip, or down for a negative angle, whichever way it points. */
    private fun GuideLimb.liftedBy(degrees: Float): GuideLimb {
        val turn = if (end.x >= start.x) -degrees else degrees
        return turned(turn)
    }

    private fun GuideLimb.swungToward(x: Float, degrees: Float): GuideLimb =
        listOf(turned(degrees), turned(-degrees)).minBy { abs(it.end.x - x) }

    /** The shin hanging from a knee that should be straight. */
    private fun GuideLimb.kneeDropped(degrees: Float): GuideLimb =
        copy(end = listOf(end.around(joint, degrees), end.around(joint, -degrees)).maxBy { it.y })

    private fun GuideLimb.straightened(): GuideLimb = copy(joint = Point((start.x + end.x) / 2f, (start.y + end.y) / 2f))

    /** Straight and low over the floor, away from the body. */
    private fun GuideLimb.reachedOut(pose: PoseGuide): GuideLimb {
        val away = if (pose.shoulderX() < start.x) 1f else -1f
        val rise = Math.toRadians(12.0)
        fun along(length: Float) = Point(start.x + away * length * cos(rise).toFloat(), start.y - length * sin(rise).toFloat())
        return copy(joint = along(0.86f), end = along(1.72f))
    }

    private fun GuideLimb.lunging(): GuideLimb {
        val side = if (end.x < 0f) -1f else 1f
        return copy(joint = Point(side * 0.98f, 0.34f), end = Point(side * 1.0f, 1.18f))
    }

    /** The hips hanging below the line from the shoulders to the feet. */
    private fun PoseGuide.sagging(): PoseGuide {
        fun Point.lower(by: Float) = copy(y = y + by)
        fun GuideLimb.lower() = copy(start = start.lower(SAG), joint = joint.lower(SAG * 0.35f))
        return copy(leftLeg = leftLeg.lower(), rightLeg = rightLeg.lower(), pelvisPitch = null)
    }

    private const val SAG = 0.34f

    private fun PoseGuide.kneesIn() = mapLegs { leg ->
        val side = if (leg.start.x < 0f) -1f else 1f
        leg.copy(joint = leg.joint.copy(x = side * (abs(leg.end.x) * 0.34f).coerceAtMost(abs(leg.joint.x) * 0.5f)))
    }

    private fun GuideLimb.elbowBent(): GuideLimb {
        val side = if (start.x < 0f) -1f else 1f
        return copy(joint = Point(start.x + side * 0.40f, start.y - 0.18f), end = Point(start.x + side * 0.14f, start.y - 0.62f))
    }

    /** The arm fallen toward the side of the body. */
    private fun GuideLimb.sunk(degrees: Float): GuideLimb =
        listOf(turned(degrees), turned(-degrees)).maxBy { it.joint.y + it.end.y }

    private fun GuideLimb.heldOut(): GuideLimb {
        val side = if (start.x < 0f) -1f else 1f
        return copy(joint = Point(start.x + side * 0.45f, start.y + 0.20f), end = Point(start.x + side * 0.90f, start.y + 0.34f), upperBack = false)
    }

    private fun PoseGuide.footOnKnee(): PoseGuide {
        val lifted = 1 - straighterLeg()
        val standing = if (lifted == 0) rightLeg else leftLeg
        return withLeg(lifted) { leg ->
            val side = if (leg.start.x < 0f) -1f else 1f
            leg.copy(joint = Point(side * 0.82f, 0.50f), end = Point(standing.joint.x + side * 0.12f, standing.joint.y))
        }
    }
}

/** Which leg does the work from this pose to [peak]: 0 on the screen's left, 1 on its right. */
internal fun PoseGuide.workingLeg(peak: PoseGuide): Int {
    fun moved(a: GuideLimb, b: GuideLimb) = a.joint.distanceTo(b.joint) + a.end.distanceTo(b.end)
    val left = moved(leftLeg, peak.leftLeg)
    val right = moved(rightLeg, peak.rightLeg)
    // Both the same: the one nearer the viewer.
    return if (abs(left - right) < 1e-3f) (if (view == GuideView.FACING_LEFT) 1 else 0) else if (left > right) 0 else 1
}

private fun distance(a: PoseGuide, b: PoseGuide): Float {
    fun limb(x: GuideLimb, y: GuideLimb) = x.start.distanceTo(y.start) + x.joint.distanceTo(y.joint) + x.end.distanceTo(y.end)
    return limb(a.leftArm, b.leftArm) + limb(a.rightArm, b.rightArm) + limb(a.leftLeg, b.leftLeg) + limb(a.rightLeg, b.rightLeg)
}
