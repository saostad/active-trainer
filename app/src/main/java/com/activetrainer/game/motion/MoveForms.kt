package com.activetrainer.game.motion

/**
 * Everything the coach watches in each move: the checks written by hand in [WorkoutForms], [DeskForms] and
 * [CircuitMove.form], and next to them those read off the move's demonstration by [DemoForms].
 */
internal object MoveForms {
    private val circuits = HashMap<Pair<CircuitMove, Boolean>, ExerciseForm>()
    private val workouts = HashMap<MorningExercise, ExerciseForm>()
    private val desks = HashMap<DeskExercise, ExerciseForm>()
    private val yoga = HashMap<YogaPose, List<AngleTarget>>()

    /** Reps quicker than this in the demonstration are quick ones. */
    private const val QUICK_MS = 1_200L

    /** The side a [CircuitDetector] reports for reaching key [key], as shown or as its mirror image. */
    fun circuitSide(key: Int, mirrored: Boolean): Int = 1 + key * 2 + if (mirrored) 1 else 0

    /**
     * [strictSides] as the move's [CircuitDetector] has it: a move for one side is then only counted on that side, and
     * the limb that rests in it is watched as well.
     */
    fun of(move: CircuitMove, strictSides: Boolean): ExerciseForm = circuits.getOrPut(move to strictSides) {
        val keys = move.keys.map { it.guide }
        when (move.count) {
            CircuitCount.HOLD -> ExerciseForm(hold = DemoForms.held(keys.first(), move.form.hold))
            CircuitCount.TIMED -> ExerciseForm(hold = DemoForms.kept(keys, move.form.hold), pace = RepPace.of(keys, move.cycleMs, move.onFloor, timed = true))
            CircuitCount.REPS -> {
                val repMs = move.cycleMs / move.repKeys.size
                val turning = keys.map { it.mirrored() }
                val counted = move.repKeys.associateWith { path(it, move.repKeys, keys.size) }
                fun side(mirrored: Boolean) = counted.mapKeys { (key, _) -> circuitSide(key, mirrored) }
                val quick = repMs < QUICK_MS
                val shown = DemoForms.repeated(keys, side(false), move.form.reps, quick)
                val other = DemoForms.repeated(turning, side(true), move.form.reps, quick)
                val reps = if (move.oneSided && strictSides) shown else {
                    // Either way round is fine, so only what both ways keep still has to stay still.
                    fun List<RepCheck>.fits(others: List<RepCheck>) = filter { it.side != 0 || it in others || it in move.form.reps }
                    (shown.fits(other) + other.fits(shown)).distinct()
                }
                ExerciseForm(reps = reps, pace = RepPace.of(keys, repMs, move.onFloor, arms = move.squatKey == null))
            }
        }
    }

    /** The keys passed since the counted one before [key], ending on it. */
    private fun path(key: Int, counted: Set<Int>, size: Int): List<Int> {
        val path = ArrayDeque(listOf(key))
        var k = (key - 1 + size) % size
        while (k !in counted && path.size < size) {
            path.addFirst(k)
            k = (k - 1 + size) % size
        }
        return path
    }

    fun of(exercise: MorningExercise): ExerciseForm = workouts.getOrPut(exercise) {
        val known = WorkoutForms.forExercise(exercise)
        val keys = listOf(exercise.guideA, exercise.guideB)
        val alternates = when (exercise.trackingKind) {
            ExerciseTrackingKind.HOLD_STRETCH ->
                return@getOrPut known.copy(hold = DemoForms.held(exercise.guideA, known.hold, arms = !exercise.seated, legs = !exercise.seated))
            ExerciseTrackingKind.ALT_KNEE, ExerciseTrackingKind.ALT_PUNCH, ExerciseTrackingKind.ALT_SIDE_REACH, ExerciseTrackingKind.ALT_KICK -> true
            ExerciseTrackingKind.ARMS_OVERHEAD, ExerciseTrackingKind.SQUAT, ExerciseTrackingKind.SQUAT_REACH -> false
        }
        // A squat counts on standing up again, everything else on arriving.
        val counted = if (alternates) TURNS else mapOf(0 to if (exercise.trackingKind == ExerciseTrackingKind.SQUAT) listOf(1, 0) else listOf(0, 1))
        val repMs = if (alternates) exercise.tempoMs else exercise.tempoMs * 2
        known.copy(reps = DemoForms.repeated(keys, counted, known.reps, quick = exercise.tempoMs < QUICK_MS), pace = RepPace.of(keys, repMs, arms = exercise.trackingKind != ExerciseTrackingKind.SQUAT))
    }

    fun of(exercise: DeskExercise): ExerciseForm = desks.getOrPut(exercise) {
        val known = DeskForms.forExercise(exercise)
        // The hands have counters of their own, and hide the arms behind them.
        if (known.usesHands && exercise.phase.program != ReliefProgram.DESK || exercise in DeskReliefPlanner.handSet + DeskReliefPlanner.barberSet) return@getOrPut known
        val keys = listOf(exercise.guideA, exercise.guideB)
        val (arms, legs) = when (exercise.phase.program) {
            // At a desk people sit or stand as they like.
            ReliefProgram.DESK -> true to (exercise.trackingKind == DeskTrackingKind.SQUAT_ACTIVATE)
            else -> (exercise in ARMS_MATTER) to (exercise in LEGS_MATTER)
        }
        val repMs = exercise.tempoMs * 2 + exercise.demoHoldMs
        fun reps(counted: Map<Int, List<Int>>, repMs: Long) =
            known.copy(reps = DemoForms.repeated(keys, counted, known.reps, arms = arms, legs = legs), pace = RepPace.of(keys, repMs, keys[0].view != GuideView.FRONT, arms && exercise.trackingKind != DeskTrackingKind.SQUAT_ACTIVATE, legs))
        when (exercise.trackingKind) {
            DeskTrackingKind.HOLD_RELEASE, DeskTrackingKind.LEGS_LONG -> known.copy(hold = DemoForms.held(exercise.guideA, known.hold, arms, legs))
            DeskTrackingKind.CARE_HOLD -> known.copy(hold = DemoForms.held(exercise.guideB, known.hold, arms, legs))
            DeskTrackingKind.THORACIC_OPEN, DeskTrackingKind.HIP_MARCH, DeskTrackingKind.CARE_TURNS -> reps(TURNS, exercise.tempoMs)
            DeskTrackingKind.SQUAT_ACTIVATE -> reps(mapOf(0 to listOf(1, 0)), repMs)
            // Counted as the hands come down.
            DeskTrackingKind.SHOULDER_DROP ->
                reps(mapOf(0 to if (exercise.guideA.leftArm.end.y > exercise.guideB.leftArm.end.y) listOf(1, 0) else listOf(0, 1)), repMs)
            else -> reps(mapOf(0 to listOf(0, 1)), repMs)
        }
    }

    fun of(pose: YogaPose): List<AngleTarget> = yoga.getOrPut(pose) { DemoForms.held(pose.guide, YogaFormTargets.forPose(pose)) }

    /** The first pose is the rep on the screen's left, the second the one on its right. */
    private val TURNS = mapOf(-1 to listOf(0), 1 to listOf(1))

    /** The lying, sitting and leaning moves where the arms, or the legs, do what the demonstration's do. */
    private val ARMS_MATTER = setOf(DeskExercise.NERVE_FLOSS_LEFT, DeskExercise.NERVE_FLOSS_RIGHT, DeskExercise.PRONE_ELBOWS)
    private val LEGS_MATTER = setOf(
        DeskExercise.QUAD_SET, DeskExercise.BRIDGE, DeskExercise.SINGLE_LEG_BRIDGE_RIGHT, DeskExercise.SINGLE_LEG_BRIDGE_LEFT,
        DeskExercise.HALF_PRESS_UP, DeskExercise.FULL_PRESS_UP, DeskExercise.CALF_RAISE, DeskExercise.WALL_SIT, DeskExercise.LEGS_UP_WALL,
    )
}
