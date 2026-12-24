package com.activetrainer.game.motion

import android.graphics.Canvas
import androidx.core.graphics.withClip
import com.activetrainer.game.Studio
import com.activetrainer.game.figure.DemoFigure
import com.activetrainer.game.figure.ExerciseMuscles
import com.activetrainer.game.figure.FigurePose
import com.activetrainer.game.figure.FigurePoser
import com.activetrainer.game.figure.FigureSkeleton
import com.activetrainer.game.figure.HandCloseUp
import kotlin.math.abs

/** Where a solved move is heading, and how much of the way is [done]. */
internal data class MovePath(val from: PoseGuide, val to: PoseGuide, val done: Float)

/** One frame of a named movement, independent of tracking, player feedback and session state. */
internal data class MoveDemo(
    val title: String,
    val from: PoseGuide,
    val to: PoseGuide,
    val blend: Float,
    val muscles: ExerciseMuscles,
    val clip: String? = null,
    val clipCycles: Float = 0f,
    val hands: HandCloseUp? = null,
    val yaw: Float? = null,
    /** The close-up demonstration of a hand move, and its moment, in place of the guides. */
    val handDemo: HandDemo? = null,
    val handFrame: HandFrame? = null,
    /** The move an arrow points along, when [from] and [to] are one solved moment of it. */
    val path: MovePath? = null,
) {
    fun draw(
        canvas: Canvas, shapes: PartyCanvas, x: Float, y: Float, scale: Float, phase: Float,
        status: LimbMatchStatus? = null, color: Int = Studio.FIGURE, arrows: Boolean = true,
    ) {
        from.drawBlend(canvas, shapes, to, blend, x, y, scale, color, status, phase, clip, clipCycles, muscles, yaw, arrows)
        if (arrows && path != null) path.from.drawArrows(canvas, path.to, path.done, x, y, scale, yaw)
    }

    /** A separate stage with its own bounds. Never tint the upcoming move with the current player's errors. */
    fun preview(
        canvas: Canvas, shapes: PartyCanvas, cx: Float, top: Float, width: Float, height: Float,
        phase: Float, color: Int = Studio.FIGURE,
    ) {
        val left = cx - width / 2f
        val right = cx + width / 2f
        val bottom = top + height
        canvas.withClip(left, top, right, bottom) {
            if (handDemo != null && handFrame != null && DemoFigure.showsHands) {
                DemoFigure.drawHandDemo(this, handDemo, handFrame, left, top, right, bottom)
            } else if (hands != null && DemoFigure.showsHands) {
                from.lerp(to, blend).drawHands(this, hands, blend, left, top, right, bottom, color, pulsePhase = phase, muscles = muscles)
            } else {
                val standing = DemoFigure.standingHeight
                val drop = DemoFigure.floorDrop
                val floor = bottom - height * SessionHud.STAGE_FLOOR_INSET
                val scale = if (standing != null) {
                    (floor - top - height * SessionHud.STAGE_TOP_INSET) / (standing * SessionHud.OVERHEAD_REACH)
                } else height / 4.5f
                val cy = if (drop == null) top + height / 2f else floor - drop * scale
                draw(this, shapes, cx, cy, scale, phase, color = color, arrows = false)
            }
        }
    }
}

/** This frame on the 3D figure's bones; [a] and [b] are scratch. */
internal fun MoveDemo.poseOn(skeleton: FigureSkeleton, a: FigurePose, b: FigurePose, out: FigurePose) {
    val played = clip?.let(skeleton.asset.clips::getValue)
    when {
        played != null -> FigurePoser.fromClip(skeleton, played, clipCycles * played.durationMs, out)
        hands != null || from === to || blend <= 0f -> FigurePoser.fromGuide(skeleton, if (hands != null) from.lerp(to, blend) else from, out)
        else -> FigurePoser.between(skeleton, from, to, blend, a, b, out)
    }
}

/**
 * This frame with each muscle as red as it is working now. A standing move's muscles rest with the arms and legs hanging
 * straight; one on the floor, or one that pulls out of a stretch, rests in its [start].
 */
private fun MoveDemo.lit(key: Enum<*>, start: PoseGuide, pulls: Boolean, lengthMs: Long, frame: (Long) -> MoveDemo): MoveDemo {
    val rest = if (pulls || start.onFloor) start else PoseGuide.REST
    return copy(muscles = DemoFigure.litMuscles(this, key, rest, ExerciseMusclesLibrary.stretches(key)) { frame((lengthMs * it).toLong()) })
}

/** Transfer weight through two feet before lifting the other leg. Keep scoring keys unchanged. */
private fun MoveDemo.through(stance: PoseGuide): MoveDemo {
    val t = if (blend < 0.5f) blend * 2f else (1f - blend) * 2f
    val progress = t * (2f - t)
    return if (blend < 0.5f) copy(to = stance, blend = progress)
    else copy(from = stance, blend = 1f - progress)
}

internal fun PoseGuide.withSupport(support: BodyMotion) = copy(
    leftLeg = support.left.project(leftLeg.start), rightLeg = support.right.project(rightLeg.start), motion = support,
)

/** Keeps the feet of [home] on the floor through the move, and the weight over them. */
private fun MoveDemo.standing(home: PoseGuide): MoveDemo {
    if (clip != null || hands != null) return this
    val first = from.standing(home)
    return copy(from = first, to = if (to === from) first else to.standing(home))
}

internal fun PoseGuide.standing(home: PoseGuide) = if (onFloor || motion != null) this else copy(stance = home)

/** A pose shown on its own: on both feet where it draws them, or balanced on the one that carries it. */
internal fun PoseGuide.shownStanding() = standing(if (onBothFeet) this else PoseGuide.REST)

/** Whether both feet carry this pose, drawn at about the same height. */
private val PoseGuide.onBothFeet: Boolean get() = abs(leftLeg.end.y - rightLeg.end.y) < 0.34f

/** Moves that go from one leg to the other pass through [home] with both feet down. */
private fun MoveDemo.throughStance(home: PoseGuide) = through(home).standing(home)

/** One foot steps across to [across], the body goes over it to lift the other knee, and both feet come back the way they went. */
private fun MoveDemo.crossStep(across: PoseGuide, frame: KeyFrame): MoveDemo {
    val crossed = across.standing(CircuitPoses.STAND)
    val path = if (frame.from % 3 == 1 && frame.to != frame.from) through(across) else this
    fun PoseGuide.placed() = standing(if (onBothFeet) CircuitPoses.STAND else crossed)
    return path.copy(from = path.from.placed(), to = path.to.placed())
}

/** Poses whose flat drawing serves the form check but does not say how the move really looks, with the pose shown instead. */
private val SHOWN: Map<PoseGuide, PoseGuide> = buildMap {
    fun pair(scored: PoseGuide, shown: PoseGuide) {
        put(scored, shown)
        put(scored.mirrored(), shown.mirrored())
    }
    with(CircuitPoses) {
        pair(STEP_TOUCH, STEP_TOUCH_SHOWN)
        pair(LUNGE_TOE_TOUCH, LUNGE_TOE_TOUCH_SHOWN)
        pair(FRONT_KICK, FRONT_KICK_SHOWN)
        pair(SIDE_CRUNCH, SIDE_CRUNCH_SHOWN)
        pair(CROSS_CRUNCH, CROSS_CRUNCH_SHOWN)
        put(HEEL_TOUCH, HEEL_TOUCH_SHOWN)
        put(HEEL_BRIDGE, HEEL_BRIDGE_SHOWN)
        put(HEEL_TOUCH.otherSide(), HEEL_TOUCH_SHOWN.otherSide())
    }
}

/** This pose the way the figure takes it up. */
internal fun PoseGuide.asShown(): PoseGuide = SHOWN[this] ?: this

private fun MoveDemo.asShown(): MoveDemo {
    val first = from.asShown()
    return copy(from = first, to = if (to === from) first else to.asShown())
}

/** A two-pose move solved afresh at each moment: [pose] takes how far it is from the first pose to the second. */
internal fun MoveDemo.posed(start: Float, end: Float, pose: (Float) -> PoseGuide): MoveDemo {
    val now = pose(start + (end - start) * blend)
    return copy(from = now, to = now, blend = 0f, path = if (start == end) null else MovePath(pose(start), pose(end), blend))
}

private fun MoveDemo.posed(frame: KeyFrame, pose: (Float) -> PoseGuide) = posed(frame.from.toFloat(), frame.to.toFloat(), pose)

/** How steeply the trunk rises at the top of a bridge on the feet, and of one on the heels. */
private const val BRIDGE_SLOPE = 25f
private const val HEEL_BRIDGE_SLOPE = 17f

private fun MoveDemo.sampled(guide: PoseGuide): MoveDemo {
    val frame = guide.withSupport(requireNotNull(guide.motion))
    return copy(from = frame, to = frame, blend = 0f)
}

// Centre the original pause on the knee peak, keeping the alternating captions in sync.
private fun phase(ms: Long, duration: Long, hold: Long) = (ms - hold / 2).mod(duration) / duration.toFloat()

internal fun MorningExercise.demoAt(ms: Long, holdMs: Long): MoveDemo =
    if (guideA == guideB && demoClip == null) frameAt(ms, holdMs)
    else frameAt(ms, holdMs).lit(this, guideA, ExerciseMusclesLibrary.pulls(this), DemoReel.lengthOf(this, holdMs)) { frameAt(it, holdMs) }

private fun MorningExercise.frameAt(ms: Long, holdMs: Long): MoveDemo {
    val (from, to, t) = if (trackingKind == ExerciseTrackingKind.HOLD_STRETCH || guideA == guideB) {
        Triple(guideA, guideA, 0f)
    } else {
        DemoCycle.at(ms, tempoMs, holdMs).along(guideA, guideB)
    }
    val demo = MoveDemo(title, from, to, t, ExerciseMusclesLibrary.forWorkout(this), demoClip, ms / (tempoMs * 2f), yaw = SEEN_FROM[this])
    val cycle = phase(ms, 2 * (tempoMs + holdMs), holdMs)
    return when (this) {
        MorningExercise.WARMUP_MARCH -> demo.sampled(Stride.MARCH.pose(guideA, cycle))
        MorningExercise.HIGH_KNEES -> demo.sampled(Stride.HIGH_KNEES.pose(guideA, cycle))
        MorningExercise.LUNGES -> {
            val support = splitSquat(if (from === guideA) t else 1f - t)
            demo.copy(from = from.withSupport(support), to = to.withSupport(support))
        }
        MorningExercise.SIDE_KICKS -> demo.throughStance(CircuitPoses.GUARD)
        MorningExercise.CROSS_CRUNCH -> demo.throughStance(CircuitPoses.STAND_HANDS_HEAD)
        MorningExercise.SHADOW_BOXING -> demo.throughStance(CircuitPoses.GUARD.copy(leftLeg = guideA.leftLeg, rightLeg = guideA.rightLeg))
        else -> demo.standing(guideA)
    }
}

/** [handHoldMs] is how long a hand move's pushes and pulls are held. */
internal fun DeskExercise.demoAt(ms: Long, handHoldMs: Long): MoveDemo {
    val frame = frameAt(ms, handHoldMs)
    if (guideA == guideB && frame.handDemo == null) return frame
    return frame.lit(this, guideA, ExerciseMusclesLibrary.pulls(this), DemoReel.lengthOf(this, handHoldMs)) { frameAt(it, handHoldMs) }
}

private val BRIDGES = setOf(DeskExercise.BRIDGE, DeskExercise.SINGLE_LEG_BRIDGE_LEFT, DeskExercise.SINGLE_LEG_BRIDGE_RIGHT)

private fun DeskExercise.frameAt(ms: Long, handHoldMs: Long): MoveDemo {
    HandDemos.of(this, handHoldMs)?.let { demo ->
        val frame = demo.loopAt(ms)
        return MoveDemo(title, frame.guide, frame.guide, 0f, ExerciseMusclesLibrary.forDesk(this), hands = closeUp, handDemo = demo, handFrame = frame)
    }
    val frame = cycleAt(ms)
    // Keep the original direction for the close-up's yaw and the solved finger contacts.
    val (from, to, t) = if (closeUp != null) Triple(guideA, guideB, frame.blend) else frame.along(guideA, guideB)
    val demo = MoveDemo(title, from, to, t, ExerciseMusclesLibrary.forDesk(this), hands = closeUp, yaw = SEEN_FROM[this])
    if (solved != null) {
        return if (guideA == guideB) demo else demo.posed(if (from === guideA) 0f else 1f, if (to === guideA) 0f else 1f, solved.at)
    }
    if (this in BRIDGES) {
        return demo.posed(if (from === guideA) 0f else 1f, if (to === guideA) 0f else 1f) { bridge(guideA, it, BRIDGE_SLOPE) }
    }
    if (this != DeskExercise.HIP_FLEXOR_MARCH) return demo.standing(guideA)
    val hold = DemoCycle.POSE_HOLD_MS
    return demo.sampled(Stride.MARCH.pose(guideA, phase(ms, 2 * (tempoMs + hold), hold)))
}

/** Far enough round that a step straight back and a deep reach can be seen. */
private const val FROM_THE_SIDE = -48f

/** Side-on, turned just past level so the wall is seen from the figure's side of it. */
private const val FACING_THE_WALL = 102f

/** Side-on, from behind, and between the two: where the backs of the legs and the shoulder blades can be seen at work. */
private const val SIDE_ON = 78f
private const val FROM_BEHIND = 152f
private const val HALF_BEHIND = 122f

/** Half to the side, for legs that go back between two things on either side of the body. */
private const val HALF_ROUND = 48f

/** Turned enough for an arm or a leg going straight ahead to be seen going there. */
private const val HALF_TURNED = -38f

/** The moves that read best from somewhere other than the front, or from the side for the ones on the floor. */
private val SEEN_FROM: Map<Enum<*>, Float> = mapOf(
    CircuitMove.REVERSE_LUNGE_TOE_TOUCH to FROM_THE_SIDE,
    CircuitMove.WALL_PUSH_UP to FACING_THE_WALL,
    CircuitMove.FRONT_KICK_TOE_TOUCH to FROM_THE_SIDE,
    CircuitMove.STRAIGHT_PUNCHES to HALF_TURNED,
    CircuitMove.POWER_PUNCHES to HALF_TURNED,
    CircuitMove.SHOULDER_RAISE_LUNGE to HALF_TURNED,
    CircuitMove.KNEES_TO_HANDS to HALF_TURNED,
    CircuitMove.KNEE_CHOP to HALF_TURNED,
    CircuitMove.SWING_UP to FROM_THE_SIDE,
    CircuitMove.SQUAT_CALF_RAISE to 48f,
    CircuitMove.PLANK_ARM_WALK to 42f,
    CircuitMove.HAMSTRING_CURLS to HALF_BEHIND,
    CircuitMove.HAMSTRING_PUNCHES to HALF_BEHIND,
    CircuitMove.FORWARD_FOLD to SIDE_ON,
    CircuitMove.QUAD_STRETCH_LEFT to 40f,
    CircuitMove.QUAD_STRETCH_RIGHT to -40f,
    DeskExercise.SCAPULAR_ROWS to FROM_BEHIND,
    DeskExercise.SHOULDER_BLADE_DROP to FROM_BEHIND,
    MorningExercise.LUNGES to -32f,
    DeskExercise.BAR_HANG to HALF_ROUND,
    DeskExercise.CHAIR_RELEASE to HALF_ROUND,
    DeskExercise.CALF_RAISE to HALF_BEHIND,
)

internal fun CircuitMove.demoAt(ms: Long): MoveDemo =
    if (keys.size == 1) frameAt(ms)
    else frameAt(ms).lit(this, if (this == CircuitMove.HAMSTRING_CURLS) CircuitPoses.ARMS_FORWARD else keys.first().guide, ExerciseMusclesLibrary.pulls(this), cycleMs, ::frameAt)

private fun CircuitMove.frameAt(ms: Long): MoveDemo {
    val frame = KeyCycle.at(this, ms)
    val demo = MoveDemo(
        title, keys[frame.from].guide, keys[frame.to].guide, frame.blend,
        ExerciseMusclesLibrary.forCircuit(this), demoClip, ms / cycleMs.toFloat(), yaw = SEEN_FROM[this],
    ).asShown()
    val cycle = phase(ms, cycleMs, holdMsAt(0))
    val start = keys.first().guide
    return when (this) {
        CircuitMove.BURPEE, CircuitMove.SLOW_BURPEE -> demo.burpee()
        CircuitMove.JUMP_ROPE -> demo.sampled(ropePose(cycle))
        CircuitMove.JOG -> demo.sampled(Stride.JOG.pose(start, cycle))
        CircuitMove.RUN -> demo.sampled(Stride.RUN.pose(start, cycle))
        CircuitMove.MARCH -> demo.sampled(Stride.MARCH.pose(start, cycle))
        CircuitMove.A_SKIP -> demo.sampled(Stride.SKIP.pose(start, cycle))
        CircuitMove.ARM_WALK -> demo.armWalk()
        CircuitMove.HAMSTRING_CURLS, CircuitMove.HAMSTRING_PUNCHES -> demo.heelCurl(cycle, this == CircuitMove.HAMSTRING_PUNCHES)
        CircuitMove.FRONT_KICK_TOE_TOUCH,
        CircuitMove.STRAIGHT_PUNCHES, CircuitMove.POWER_PUNCHES -> demo.throughStance(CircuitPoses.GUARD)
        CircuitMove.WIDE_NARROW -> demo.through(if (frame.to == 0) CircuitPoses.STEP_ONE_IN else CircuitPoses.STEP_ONE_WIDE).standing(CircuitPoses.STEPS_IN)
        CircuitMove.HOOP_SHOT -> demo.standing(CircuitPoses.HOOP_HIGH)
        CircuitMove.CROSS_STEP_KNEE -> demo.crossStep(if (frame.from < 3) CircuitPoses.CROSS_STEP else CircuitPoses.CROSS_STEP.mirrored(), frame)
        CircuitMove.CROSS_REACH -> demo.throughStance(CircuitPoses.WIDE_STANCE)
        CircuitMove.FRONT_SIDE_PUNCHES -> demo.throughStance(CircuitPoses.WIDE_GUARD)
        CircuitMove.SIDE_STEPS -> demo.throughStance(CircuitPoses.STEP_TOUCH_WIDE)
        CircuitMove.SIDE_TO_SIDE_SQUAT -> demo.standing(CircuitPoses.SIDE_SQUAT_WIDE)
        CircuitMove.REVERSE_LUNGE_TOE_TOUCH -> demo.standing(start)
        CircuitMove.PLANK_ARM_WALK -> demo.posed(frame) { plankWalkAside(start, it) }
        CircuitMove.HIP_BRIDGE, CircuitMove.SINGLE_LEG_BRIDGE_LEFT, CircuitMove.SINGLE_LEG_BRIDGE_RIGHT ->
            demo.posed(frame) { bridge(start, it, BRIDGE_SLOPE) }
        CircuitMove.HEEL_BRIDGE -> demo.posed(frame) { bridge(start, it, HEEL_BRIDGE_SLOPE, heels = true) }
        CircuitMove.BACK_EXTENSION_PULL -> demo.posed(frame) { pronePull(start, keys[1].guide, it) }
        CircuitMove.PLANK_TOE_IN_OUT -> demo.posed(frame) { plankWalkIn(start, it) }
        CircuitMove.PUSH_UP -> demo.posed(frame) { PushUp.FLOOR.pose(start, it) }
        CircuitMove.KNEE_PUSH_UP -> demo.posed(frame) { PushUp.KNEES.pose(start, it) }
        CircuitMove.INCLINE_PUSH_UP -> demo.posed(frame) { PushUp.BENCH.pose(start, it) }
        CircuitMove.WALL_PUSH_UP -> demo.posed(frame) { PushUp.WALL.pose(start, it) }
        else -> demo.standing(keys.firstOrNull { it.guide.onBothFeet }?.guide ?: CircuitPoses.STAND)
    }
}

// A yoga hold breathes in the target pose. Showing another pose here would cue the wrong movement.
internal fun YogaPose.demo() = shown.let { MoveDemo(title, it, it, 0f, ExerciseMusclesLibrary.forYoga(this)) }

/** The pose standing on its feet; [YogaPose.guide] is the drawing the form is checked against. */
internal val YogaPose.shown: PoseGuide get() = guide.shownStanding()

/** The position a move waits in, with every muscle it is about to use lit. */
internal fun CircuitMove.opening(): MoveDemo = frameAt(0L).copy(muscles = ExerciseMusclesLibrary.forCircuit(this))

internal fun DeskExercise.opening(): MoveDemo = frameAt(0L, 0L).copy(muscles = ExerciseMusclesLibrary.forDesk(this))

internal fun MorningExercise.opening(): MoveDemo = frameAt(0L, 0L).copy(muscles = ExerciseMusclesLibrary.forWorkout(this))
