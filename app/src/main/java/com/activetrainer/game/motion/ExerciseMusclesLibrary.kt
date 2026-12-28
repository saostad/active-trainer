package com.activetrainer.game.motion

import com.activetrainer.game.figure.ExerciseMuscles
import com.activetrainer.game.figure.MuscleGroup
import com.activetrainer.game.figure.MuscleGroup.ABS
import com.activetrainer.game.figure.MuscleGroup.BICEPS
import com.activetrainer.game.figure.MuscleGroup.CALVES
import com.activetrainer.game.figure.MuscleGroup.CHEST
import com.activetrainer.game.figure.MuscleGroup.FOREARMS
import com.activetrainer.game.figure.MuscleGroup.GLUTES
import com.activetrainer.game.figure.MuscleGroup.HAMSTRINGS
import com.activetrainer.game.figure.MuscleGroup.HANDS_WRISTS
import com.activetrainer.game.figure.MuscleGroup.HIP_FLEXORS
import com.activetrainer.game.figure.MuscleGroup.INNER_THIGHS
import com.activetrainer.game.figure.MuscleGroup.LATS
import com.activetrainer.game.figure.MuscleGroup.LOWER_BACK
import com.activetrainer.game.figure.MuscleGroup.NECK_TRAPS
import com.activetrainer.game.figure.MuscleGroup.OBLIQUES
import com.activetrainer.game.figure.MuscleGroup.OUTER_HIPS
import com.activetrainer.game.figure.MuscleGroup.QUADS
import com.activetrainer.game.figure.MuscleGroup.SHOULDERS
import com.activetrainer.game.figure.MuscleGroup.TRICEPS
import com.activetrainer.game.figure.MuscleGroup.UPPER_BACK
import com.activetrainer.game.figure.MuscleSide
import com.activetrainer.game.figure.MuscleTarget

/**
 * Medically accurate primary and secondary muscle mappings for every exercise across all eight sessions.
 *
 * Side convention matches [PoseGuide]: [NEAR_OR_LEFT] targets the guide's screen-left / near side
 * (figure's anatomical right, x <= 0), and [FAR_OR_RIGHT] targets the screen-right / far side (x >= 0).
 */
internal object ExerciseMusclesLibrary {
    private val NEAR_OR_LEFT = MuscleSide.RIGHT
    private val FAR_OR_RIGHT = MuscleSide.LEFT

    private fun m(vararg primary: MuscleGroup, secondary: List<MuscleGroup> = emptyList()) =
        ExerciseMuscles.of(*primary, secondary = secondary)

    private fun sided(
        side: MuscleSide,
        primary: List<MuscleGroup>,
        secondary: List<MuscleGroup> = emptyList(),
        bothSecondary: List<MuscleGroup> = emptyList(),
    ) = ExerciseMuscles(
        primary = primary.map { MuscleTarget(it, side) },
        secondary = secondary.map { MuscleTarget(it, side) } + bothSecondary.map { MuscleTarget(it) },
    )

    /** Moves whose muscles work by drawing the arms back out of their first pose, rather than by lifting them. */
    private val PULLS = setOf<Enum<*>>(
        DeskExercise.SCAPULAR_ROWS, DeskExercise.DOORWAY_CHEST_OPENER, DeskExercise.SHOULDER_BLADE_DROP,
        MorningExercise.CHEST_OPENER, MorningExercise.ARM_OPENER,
        CircuitMove.ARMS_OPEN, CircuitMove.OPEN_ARMS, CircuitMove.HAMSTRING_CURLS,
    )

    fun pulls(move: Enum<*>): Boolean = move in PULLS

    /** Whether a side-to-side move stretches the side of the waist it bends away from, rather than crunching the other. */
    fun stretches(move: Enum<*>): Boolean = move == MorningExercise.SIDE_REACH

    fun forDesk(exercise: DeskExercise): ExerciseMuscles = when (exercise) {
        DeskExercise.MEDIAN_NERVE_GLIDE -> m(FOREARMS, HANDS_WRISTS, secondary = listOf(SHOULDERS, BICEPS))
        DeskExercise.WRIST_PRAYER_PRESS -> m(FOREARMS, HANDS_WRISTS, secondary = listOf(CHEST, SHOULDERS))
        DeskExercise.OVERHEAD_FINGER_DECOMPRESS -> m(HANDS_WRISTS, FOREARMS, LATS, secondary = listOf(SHOULDERS))
        DeskExercise.HOOK_FIST_GLIDE -> m(HANDS_WRISTS, FOREARMS)
        DeskExercise.SPREAD_AND_CLASP -> m(HANDS_WRISTS, FOREARMS)
        DeskExercise.SPIDER_FINGER_PRESS -> m(HANDS_WRISTS, FOREARMS)
        DeskExercise.HOOK_GRIP_PULL -> m(HANDS_WRISTS, FOREARMS, secondary = listOf(BICEPS, UPPER_BACK))
        DeskExercise.TABLE_HOOK_PRESS -> m(HANDS_WRISTS, FOREARMS)
        DeskExercise.WRIST_CIRCLES, DeskExercise.HAND_ROCK, DeskExercise.HAND_SWAY -> m(FOREARMS, HANDS_WRISTS, secondary = listOf(SHOULDERS))
        DeskExercise.FINGER_PLUCK -> m(HANDS_WRISTS, FOREARMS, secondary = listOf(SHOULDERS))
        DeskExercise.CHAIR_GLIDE -> m(FOREARMS, SHOULDERS, secondary = listOf(HANDS_WRISTS, TRICEPS))
        DeskExercise.SHOULDER_BLADE_DROP -> m(NECK_TRAPS, UPPER_BACK, secondary = listOf(SHOULDERS, LATS))
        DeskExercise.UPPER_TRAP_RELEASE_LEFT -> sided(NEAR_OR_LEFT, listOf(NECK_TRAPS), secondary = listOf(SHOULDERS))
        DeskExercise.UPPER_TRAP_RELEASE_RIGHT -> sided(FAR_OR_RIGHT, listOf(NECK_TRAPS), secondary = listOf(SHOULDERS))
        DeskExercise.DOORWAY_CHEST_OPENER -> m(CHEST, SHOULDERS, secondary = listOf(UPPER_BACK))
        DeskExercise.SCAPULAR_ROWS -> m(UPPER_BACK, LATS, secondary = listOf(SHOULDERS, BICEPS))
        DeskExercise.WALL_ANGELS -> m(UPPER_BACK, SHOULDERS, secondary = listOf(NECK_TRAPS, LATS))
        DeskExercise.THORACIC_OPEN_BOOK -> m(UPPER_BACK, CHEST, secondary = listOf(OBLIQUES, SHOULDERS))
        DeskExercise.DESK_CHAIR_SQUATS -> m(QUADS, GLUTES, secondary = listOf(HAMSTRINGS, ABS))
        DeskExercise.HIP_FLEXOR_MARCH -> m(HIP_FLEXORS, ABS, secondary = listOf(QUADS, GLUTES))
        DeskExercise.SIDE_RIB_DECOMPRESS_LEFT -> sided(FAR_OR_RIGHT, listOf(OBLIQUES, LATS), bothSecondary = listOf(LOWER_BACK))
        DeskExercise.SIDE_RIB_DECOMPRESS_RIGHT -> sided(NEAR_OR_LEFT, listOf(OBLIQUES, LATS), bothSecondary = listOf(LOWER_BACK))
        DeskExercise.POSTURE_BREATH_RESET -> m(UPPER_BACK, ABS, secondary = listOf(NECK_TRAPS, CHEST))
        // Knee Care
        DeskExercise.QUAD_SET -> m(QUADS, secondary = listOf(HIP_FLEXORS))
        DeskExercise.STRAIGHT_LEG_RAISE_RIGHT -> sided(NEAR_OR_LEFT, listOf(QUADS, HIP_FLEXORS), bothSecondary = listOf(ABS))
        DeskExercise.STRAIGHT_LEG_RAISE_LEFT -> sided(FAR_OR_RIGHT, listOf(QUADS, HIP_FLEXORS), bothSecondary = listOf(ABS))
        DeskExercise.SHORT_ARC_QUAD_RIGHT -> sided(NEAR_OR_LEFT, listOf(QUADS))
        DeskExercise.SHORT_ARC_QUAD_LEFT -> sided(FAR_OR_RIGHT, listOf(QUADS))
        DeskExercise.BRIDGE -> m(GLUTES, HAMSTRINGS, secondary = listOf(LOWER_BACK, ABS))
        DeskExercise.SINGLE_LEG_BRIDGE_RIGHT -> sided(NEAR_OR_LEFT, listOf(GLUTES, HAMSTRINGS), bothSecondary = listOf(ABS, LOWER_BACK))
        DeskExercise.SINGLE_LEG_BRIDGE_LEFT -> sided(FAR_OR_RIGHT, listOf(GLUTES, HAMSTRINGS), bothSecondary = listOf(ABS, LOWER_BACK))
        DeskExercise.SIDE_LYING_ABDUCTION_RIGHT -> sided(NEAR_OR_LEFT, listOf(OUTER_HIPS, GLUTES), bothSecondary = listOf(OBLIQUES))
        DeskExercise.SIDE_LYING_ABDUCTION_LEFT -> sided(FAR_OR_RIGHT, listOf(OUTER_HIPS, GLUTES), bothSecondary = listOf(OBLIQUES))
        // Neck Disc Care
        DeskExercise.NERVE_FLOSS_LEFT -> sided(NEAR_OR_LEFT, listOf(FOREARMS, HANDS_WRISTS), secondary = listOf(NECK_TRAPS))
        DeskExercise.NERVE_FLOSS_RIGHT -> sided(FAR_OR_RIGHT, listOf(FOREARMS, HANDS_WRISTS), secondary = listOf(NECK_TRAPS))
        DeskExercise.BACK_ANGELS -> m(CHEST, SHOULDERS, secondary = listOf(UPPER_BACK, LATS))
        DeskExercise.MID_BACK_ROLL -> m(UPPER_BACK, secondary = listOf(GLUTES, ABS))
        DeskExercise.CHIN_TUCK_HOLD -> m(NECK_TRAPS)
        // Lower-Back Disc Care
        DeskExercise.BED_RELEASE, DeskExercise.PRONE_PILLOW, DeskExercise.PRONE_REST -> m(LOWER_BACK)
        DeskExercise.CHAIR_RELEASE -> m(LOWER_BACK, secondary = listOf(TRICEPS, SHOULDERS))
        DeskExercise.BAR_HANG -> m(LOWER_BACK, LATS, secondary = listOf(FOREARMS, SHOULDERS))
        DeskExercise.SIDE_SHIFT_LEFT, DeskExercise.SIDE_SHIFT_RIGHT -> m(LOWER_BACK, secondary = listOf(OBLIQUES, OUTER_HIPS))
        DeskExercise.PRONE_ELBOWS -> m(LOWER_BACK, secondary = listOf(ABS, UPPER_BACK))
        DeskExercise.HALF_PRESS_UP, DeskExercise.FULL_PRESS_UP -> m(LOWER_BACK, TRICEPS, secondary = listOf(ABS, SHOULDERS))
        // Leg Vein Care
        DeskExercise.ANKLE_PUMP_RIGHT, DeskExercise.ANKLE_CIRCLE_RIGHT -> sided(NEAR_OR_LEFT, listOf(CALVES), secondary = listOf(QUADS))
        DeskExercise.ANKLE_PUMP_LEFT, DeskExercise.ANKLE_CIRCLE_LEFT -> sided(FAR_OR_RIGHT, listOf(CALVES), secondary = listOf(QUADS))
        DeskExercise.SEATED_MARCH -> m(HIP_FLEXORS, QUADS, secondary = listOf(ABS))
        DeskExercise.CALF_RAISE -> m(CALVES)
        DeskExercise.WALL_SIT -> m(QUADS, GLUTES, secondary = listOf(HAMSTRINGS, CALVES))
        DeskExercise.LYING_LEG_RAISE_RIGHT -> sided(NEAR_OR_LEFT, listOf(QUADS, HIP_FLEXORS), bothSecondary = listOf(ABS))
        DeskExercise.LYING_LEG_RAISE_LEFT -> sided(FAR_OR_RIGHT, listOf(QUADS, HIP_FLEXORS), bothSecondary = listOf(ABS))
        DeskExercise.BICYCLE_LEGS -> m(HIP_FLEXORS, QUADS, ABS, secondary = listOf(HAMSTRINGS))
        DeskExercise.LEGS_UP_WALL -> m(CALVES, HAMSTRINGS)
        // Full-Body Stretch: what each one stretches
        DeskExercise.LYING_TWIST_RIGHT -> sided(NEAR_OR_LEFT, listOf(LOWER_BACK, GLUTES), secondary = listOf(OBLIQUES, OUTER_HIPS))
        DeskExercise.LYING_TWIST_LEFT -> sided(FAR_OR_RIGHT, listOf(LOWER_BACK, GLUTES), secondary = listOf(OBLIQUES, OUTER_HIPS))
        DeskExercise.LYING_HAMSTRING_RIGHT, DeskExercise.KNEELING_HAMSTRING_RIGHT -> sided(NEAR_OR_LEFT, listOf(HAMSTRINGS), secondary = listOf(CALVES))
        DeskExercise.LYING_HAMSTRING_LEFT, DeskExercise.KNEELING_HAMSTRING_LEFT -> sided(FAR_OR_RIGHT, listOf(HAMSTRINGS), secondary = listOf(CALVES))
        DeskExercise.FIGURE_FOUR_RIGHT -> sided(NEAR_OR_LEFT, listOf(GLUTES, OUTER_HIPS))
        DeskExercise.FIGURE_FOUR_LEFT -> sided(FAR_OR_RIGHT, listOf(GLUTES, OUTER_HIPS))
        DeskExercise.KNEELING_LUNGE_RIGHT -> sided(NEAR_OR_LEFT, listOf(HIP_FLEXORS), secondary = listOf(QUADS))
        DeskExercise.KNEELING_LUNGE_LEFT -> sided(FAR_OR_RIGHT, listOf(HIP_FLEXORS), secondary = listOf(QUADS))
        DeskExercise.SEATED_TURN_LEFT -> sided(FAR_OR_RIGHT, listOf(OUTER_HIPS), bothSecondary = listOf(OBLIQUES, UPPER_BACK, LOWER_BACK))
        DeskExercise.SEATED_TURN_RIGHT -> sided(NEAR_OR_LEFT, listOf(OUTER_HIPS), bothSecondary = listOf(OBLIQUES, UPPER_BACK, LOWER_BACK))
        DeskExercise.CHILDS_POSE -> m(LOWER_BACK, LATS, secondary = listOf(GLUTES, SHOULDERS))
        DeskExercise.CHEST_OPENER -> m(UPPER_BACK, CHEST, secondary = listOf(SHOULDERS))
        DeskExercise.NECK_PULL_RIGHT -> sided(NEAR_OR_LEFT, listOf(NECK_TRAPS), secondary = listOf(SHOULDERS))
        DeskExercise.NECK_PULL_LEFT -> sided(FAR_OR_RIGHT, listOf(NECK_TRAPS), secondary = listOf(SHOULDERS))
        // Advanced Yoga Flow
        DeskExercise.ADV_CHILDS_POSE -> m(LOWER_BACK, LATS, secondary = listOf(GLUTES, SHOULDERS))
        DeskExercise.KNEELING_SIDE_SWEEP -> m(CHEST, OBLIQUES, SHOULDERS, secondary = listOf(LATS, UPPER_BACK))
        DeskExercise.CAT_COW_FLOW -> m(UPPER_BACK, LOWER_BACK, ABS, secondary = listOf(SHOULDERS))
        DeskExercise.DOWN_DOG_PLANK -> m(SHOULDERS, ABS, HAMSTRINGS, secondary = listOf(CHEST, LATS))
        DeskExercise.HIGH_LUNGE_OPEN_RIGHT -> sided(NEAR_OR_LEFT, listOf(QUADS, HIP_FLEXORS), bothSecondary = listOf(SHOULDERS, CHEST))
        DeskExercise.HIGH_LUNGE_OPEN_LEFT -> sided(FAR_OR_RIGHT, listOf(QUADS, HIP_FLEXORS), bothSecondary = listOf(SHOULDERS, CHEST))
        DeskExercise.STANDING_LEG_EXT_RIGHT -> sided(NEAR_OR_LEFT, listOf(HIP_FLEXORS), bothSecondary = listOf(QUADS, HAMSTRINGS, ABS))
        DeskExercise.STANDING_LEG_EXT_LEFT -> sided(FAR_OR_RIGHT, listOf(HIP_FLEXORS), bothSecondary = listOf(QUADS, HAMSTRINGS, ABS))
        DeskExercise.WARRIOR_THREE_RIGHT -> sided(FAR_OR_RIGHT, listOf(GLUTES, HAMSTRINGS), bothSecondary = listOf(LOWER_BACK, SHOULDERS))
        DeskExercise.WARRIOR_THREE_LEFT -> sided(NEAR_OR_LEFT, listOf(GLUTES, HAMSTRINGS), bothSecondary = listOf(LOWER_BACK, SHOULDERS))
        DeskExercise.SIDE_PLANK_LIFT_RIGHT -> m(OBLIQUES, SHOULDERS, OUTER_HIPS, secondary = listOf(ABS, GLUTES))
        DeskExercise.SIDE_PLANK_LIFT_LEFT -> m(OBLIQUES, SHOULDERS, OUTER_HIPS, secondary = listOf(ABS, GLUTES))
        DeskExercise.REVOLVED_HALF_MOON_RIGHT -> m(OBLIQUES, HAMSTRINGS, LOWER_BACK, secondary = listOf(GLUTES, SHOULDERS))
        DeskExercise.REVOLVED_HALF_MOON_LEFT -> m(OBLIQUES, HAMSTRINGS, LOWER_BACK, secondary = listOf(GLUTES, SHOULDERS))
        DeskExercise.SKANDASANA_RIGHT -> m(QUADS, OUTER_HIPS, HAMSTRINGS, secondary = listOf(GLUTES, CALVES))
        DeskExercise.SKANDASANA_LEFT -> m(QUADS, OUTER_HIPS, HAMSTRINGS, secondary = listOf(GLUTES, CALVES))
        DeskExercise.FALLEN_STAR_RIGHT -> m(OBLIQUES, SHOULDERS, CHEST, secondary = listOf(ABS, OUTER_HIPS))
        DeskExercise.FALLEN_STAR_LEFT -> m(OBLIQUES, SHOULDERS, CHEST, secondary = listOf(ABS, OUTER_HIPS))
        DeskExercise.TWISTED_PIGEON_RIGHT -> sided(NEAR_OR_LEFT, listOf(OUTER_HIPS, GLUTES), bothSecondary = listOf(OBLIQUES, LOWER_BACK))
        DeskExercise.TWISTED_PIGEON_LEFT -> sided(FAR_OR_RIGHT, listOf(OUTER_HIPS, GLUTES), bothSecondary = listOf(OBLIQUES, LOWER_BACK))
        DeskExercise.FLYING_SPLITS_RIGHT -> m(SHOULDERS, TRICEPS, ABS, secondary = listOf(OBLIQUES, HIP_FLEXORS))
        DeskExercise.FLYING_SPLITS_LEFT -> m(SHOULDERS, TRICEPS, ABS, secondary = listOf(OBLIQUES, HIP_FLEXORS))
        DeskExercise.COBRA_FLOW -> m(LOWER_BACK, CHEST, UPPER_BACK, secondary = listOf(SHOULDERS, TRICEPS))
        DeskExercise.LOCUST_BOW -> m(LOWER_BACK, GLUTES, UPPER_BACK, secondary = listOf(HAMSTRINGS, SHOULDERS))
        DeskExercise.EXTENDED_PUPPY -> m(SHOULDERS, LATS, UPPER_BACK, secondary = listOf(CHEST, LOWER_BACK))
        DeskExercise.DOLPHIN_INVERSION -> m(SHOULDERS, ABS, UPPER_BACK, secondary = listOf(TRICEPS, HAMSTRINGS))
        DeskExercise.SAVASANA_REST -> m(LOWER_BACK, SHOULDERS, secondary = listOf(UPPER_BACK))
    }

    fun forWorkout(exercise: MorningExercise): ExerciseMuscles = when (exercise) {
        MorningExercise.OVERHEAD_REACH -> m(SHOULDERS, LATS, secondary = listOf(UPPER_BACK, ABS))
        MorningExercise.SIDE_REACH -> m(OBLIQUES, LATS, secondary = listOf(SHOULDERS, LOWER_BACK))
        MorningExercise.WARMUP_MARCH -> m(HIP_FLEXORS, QUADS, secondary = listOf(CALVES, ABS))
        MorningExercise.ARM_OPENER -> m(SHOULDERS, CHEST, secondary = listOf(UPPER_BACK))
        MorningExercise.JUMPING_JACKS -> m(SHOULDERS, CALVES, QUADS, secondary = listOf(OUTER_HIPS, ABS))
        MorningExercise.HIGH_KNEES -> m(HIP_FLEXORS, QUADS, CALVES, secondary = listOf(ABS, GLUTES))
        MorningExercise.CROSS_CRUNCH -> m(OBLIQUES, ABS, secondary = listOf(HIP_FLEXORS, SHOULDERS))
        MorningExercise.SHADOW_BOXING -> m(SHOULDERS, TRICEPS, OBLIQUES, secondary = listOf(CHEST, ABS, UPPER_BACK))
        MorningExercise.SQUATS -> m(QUADS, GLUTES, secondary = listOf(HAMSTRINGS, ABS, LOWER_BACK))
        MorningExercise.SKY_PRESS -> m(SHOULDERS, TRICEPS, secondary = listOf(UPPER_BACK, ABS))
        MorningExercise.SQUAT_REACH -> m(QUADS, GLUTES, SHOULDERS, secondary = listOf(HAMSTRINGS, ABS, CALVES))
        MorningExercise.LUNGES -> m(QUADS, GLUTES, secondary = listOf(HAMSTRINGS, CALVES, ABS))
        MorningExercise.SIDE_KICKS -> m(OUTER_HIPS, GLUTES, secondary = listOf(QUADS, OBLIQUES))
        MorningExercise.SUMO_SQUATS -> m(INNER_THIGHS, GLUTES, QUADS, secondary = listOf(HAMSTRINGS, ABS))
        MorningExercise.CORE_WOODCHOPS -> m(OBLIQUES, ABS, secondary = listOf(SHOULDERS, GLUTES, LOWER_BACK))
        MorningExercise.CHEST_OPENER -> m(CHEST, SHOULDERS, secondary = listOf(UPPER_BACK, BICEPS))
        MorningExercise.STRETCH_LEFT -> sided(FAR_OR_RIGHT, listOf(OBLIQUES, LATS), bothSecondary = listOf(SHOULDERS))
        MorningExercise.STRETCH_RIGHT -> sided(NEAR_OR_LEFT, listOf(OBLIQUES, LATS), bothSecondary = listOf(SHOULDERS))
        MorningExercise.SHOULDER_GOALPOST -> m(CHEST, SHOULDERS, secondary = listOf(UPPER_BACK))
        MorningExercise.SEATED_BUTTERFLY -> m(INNER_THIGHS, HIP_FLEXORS, secondary = listOf(LOWER_BACK))
        MorningExercise.SEATED_STRADDLE -> m(HAMSTRINGS, INNER_THIGHS, secondary = listOf(LOWER_BACK))
        MorningExercise.SEATED_SIDE_LEFT -> sided(FAR_OR_RIGHT, listOf(OBLIQUES, LATS), bothSecondary = listOf(LOWER_BACK))
        MorningExercise.SEATED_SIDE_RIGHT -> sided(NEAR_OR_LEFT, listOf(OBLIQUES, LATS), bothSecondary = listOf(LOWER_BACK))
        MorningExercise.SUNRISE_STRETCH -> m(LATS, SHOULDERS, secondary = listOf(ABS, UPPER_BACK))
    }

    fun forYoga(pose: YogaPose): ExerciseMuscles = when (pose) {
        YogaPose.MOUNTAIN -> m(ABS, UPPER_BACK, secondary = listOf(QUADS, GLUTES))
        YogaPose.UPWARD_SALUTE -> m(SHOULDERS, LATS, secondary = listOf(ABS, UPPER_BACK))
        YogaPose.STAR_STRETCH, YogaPose.VICTORY_STAR -> m(SHOULDERS, CHEST, INNER_THIGHS, secondary = listOf(UPPER_BACK, ABS))
        YogaPose.SIDE_BEND_LEFT -> sided(FAR_OR_RIGHT, listOf(OBLIQUES, LATS), bothSecondary = listOf(SHOULDERS))
        YogaPose.SIDE_BEND_RIGHT -> sided(NEAR_OR_LEFT, listOf(OBLIQUES, LATS), bothSecondary = listOf(SHOULDERS))
        YogaPose.CHAIR -> m(QUADS, GLUTES, secondary = listOf(SHOULDERS, ABS, LOWER_BACK))
        YogaPose.WARRIOR_ONE_LEFT -> ExerciseMuscles(
            primary = listOf(MuscleTarget(QUADS, NEAR_OR_LEFT), MuscleTarget(HIP_FLEXORS, FAR_OR_RIGHT), MuscleTarget(SHOULDERS)),
            secondary = listOf(MuscleTarget(GLUTES), MuscleTarget(ABS), MuscleTarget(CALVES, FAR_OR_RIGHT)),
        )
        YogaPose.WARRIOR_ONE_RIGHT -> forYoga(YogaPose.WARRIOR_ONE_LEFT).mirrored()
        YogaPose.WARRIOR_TWO_LEFT -> ExerciseMuscles(
            primary = listOf(MuscleTarget(QUADS, NEAR_OR_LEFT), MuscleTarget(INNER_THIGHS), MuscleTarget(SHOULDERS)),
            secondary = listOf(MuscleTarget(GLUTES), MuscleTarget(ABS)),
        )
        YogaPose.WARRIOR_TWO_RIGHT -> forYoga(YogaPose.WARRIOR_TWO_LEFT).mirrored()
        YogaPose.PEACEFUL_WARRIOR_LEFT -> ExerciseMuscles(
            primary = listOf(MuscleTarget(OBLIQUES, NEAR_OR_LEFT), MuscleTarget(LATS, NEAR_OR_LEFT), MuscleTarget(QUADS, NEAR_OR_LEFT)),
            secondary = listOf(MuscleTarget(SHOULDERS), MuscleTarget(GLUTES)),
        )
        YogaPose.PEACEFUL_WARRIOR_RIGHT -> forYoga(YogaPose.PEACEFUL_WARRIOR_LEFT).mirrored()
        YogaPose.GODDESS -> m(INNER_THIGHS, QUADS, GLUTES, secondary = listOf(SHOULDERS, UPPER_BACK))
        YogaPose.TRIANGLE_LEFT -> ExerciseMuscles(
            primary = listOf(MuscleTarget(HAMSTRINGS, NEAR_OR_LEFT), MuscleTarget(OBLIQUES, FAR_OR_RIGHT)),
            secondary = listOf(MuscleTarget(INNER_THIGHS), MuscleTarget(SHOULDERS), MuscleTarget(ABS)),
        )
        YogaPose.TRIANGLE_RIGHT -> forYoga(YogaPose.TRIANGLE_LEFT).mirrored()
        YogaPose.TREE_LEFT -> ExerciseMuscles(
            primary = listOf(MuscleTarget(OUTER_HIPS, FAR_OR_RIGHT), MuscleTarget(GLUTES, FAR_OR_RIGHT), MuscleTarget(ABS)),
            secondary = listOf(MuscleTarget(CALVES, FAR_OR_RIGHT), MuscleTarget(INNER_THIGHS, NEAR_OR_LEFT)),
        )
        YogaPose.TREE_RIGHT -> forYoga(YogaPose.TREE_LEFT).mirrored()
        YogaPose.STORK_LEFT -> ExerciseMuscles(
            primary = listOf(MuscleTarget(HIP_FLEXORS, NEAR_OR_LEFT), MuscleTarget(GLUTES, FAR_OR_RIGHT), MuscleTarget(ABS)),
            secondary = listOf(MuscleTarget(QUADS, NEAR_OR_LEFT), MuscleTarget(SHOULDERS), MuscleTarget(CALVES, FAR_OR_RIGHT)),
        )
        YogaPose.STORK_RIGHT -> forYoga(YogaPose.STORK_LEFT).mirrored()
        YogaPose.PRAYER_MOUNTAIN -> m(ABS, UPPER_BACK, secondary = listOf(CHEST, HANDS_WRISTS))
    }

    fun forCircuit(move: CircuitMove): ExerciseMuscles = when (move) {
        // Full-Body Burn
        CircuitMove.JUMPING_JACK -> m(SHOULDERS, CALVES, QUADS, secondary = listOf(OUTER_HIPS, ABS))
        CircuitMove.SQUAT_KNEE_TO_ELBOW -> m(QUADS, GLUTES, OBLIQUES, secondary = listOf(ABS, HIP_FLEXORS))
        CircuitMove.BURPEE -> m(QUADS, CHEST, ABS, secondary = listOf(SHOULDERS, TRICEPS, GLUTES, CALVES))
        CircuitMove.CROSS_KNEE_TO_ELBOW -> m(OBLIQUES, ABS, secondary = listOf(HIP_FLEXORS))
        CircuitMove.BACK_EXTENSION_PULL -> m(LOWER_BACK, UPPER_BACK, LATS, secondary = listOf(GLUTES, SHOULDERS))
        CircuitMove.HIP_BRIDGE -> m(GLUTES, HAMSTRINGS, secondary = listOf(LOWER_BACK, ABS))
        CircuitMove.A_SKIP -> m(HIP_FLEXORS, CALVES, QUADS, secondary = listOf(ABS, HAMSTRINGS))
        CircuitMove.SQUAT_CALF_RAISE -> m(QUADS, GLUTES, CALVES, secondary = listOf(HAMSTRINGS, ABS))
        CircuitMove.SLOW_BURPEE -> m(QUADS, ABS, SHOULDERS, secondary = listOf(CHEST, GLUTES, HAMSTRINGS))
        CircuitMove.FRONT_KICK_TOE_TOUCH -> m(HAMSTRINGS, HIP_FLEXORS, ABS, secondary = listOf(QUADS, OBLIQUES))
        CircuitMove.HEEL_TOUCH_CRUNCH -> m(OBLIQUES, ABS)
        CircuitMove.JUMP_ROPE -> m(CALVES, QUADS, secondary = listOf(FOREARMS, SHOULDERS, ABS))
        CircuitMove.REVERSE_LUNGE_TOE_TOUCH -> m(GLUTES, QUADS, HAMSTRINGS, secondary = listOf(LOWER_BACK, ABS))
        CircuitMove.ARM_WALK -> m(SHOULDERS, ABS, HAMSTRINGS, secondary = listOf(CHEST, TRICEPS, LOWER_BACK))
        CircuitMove.STANDING_KNEE_TO_ELBOW -> m(OBLIQUES, HIP_FLEXORS, secondary = listOf(ABS))
        CircuitMove.DONKEY_KICK -> m(GLUTES, HAMSTRINGS, secondary = listOf(ABS, LOWER_BACK))
        CircuitMove.PLANK_TOE_IN_OUT -> m(ABS, SHOULDERS, secondary = listOf(HIP_FLEXORS, QUADS, CHEST))
        CircuitMove.JOG -> m(CALVES, QUADS, secondary = listOf(HAMSTRINGS, HIP_FLEXORS, ABS))
        CircuitMove.BOUNCE_SQUAT -> m(QUADS, GLUTES, secondary = listOf(HAMSTRINGS, CALVES))
        CircuitMove.PLANK_ARM_WALK -> m(ABS, SHOULDERS, CHEST, secondary = listOf(TRICEPS, OBLIQUES, GLUTES))
        CircuitMove.BACK_EXTENSION -> m(LOWER_BACK, GLUTES, secondary = listOf(UPPER_BACK, HAMSTRINGS))
        CircuitMove.SIDE_TO_SIDE_SQUAT -> m(QUADS, GLUTES, INNER_THIGHS, secondary = listOf(OUTER_HIPS, HAMSTRINGS))
        CircuitMove.PLANK -> m(ABS, LOWER_BACK, secondary = listOf(SHOULDERS, GLUTES, QUADS))
        CircuitMove.HEEL_BRIDGE -> m(HAMSTRINGS, GLUTES, secondary = listOf(LOWER_BACK, CALVES))
        // Low-Impact Cardio
        CircuitMove.KNEES_TO_HANDS -> m(HIP_FLEXORS, ABS, secondary = listOf(SHOULDERS, LATS, QUADS))
        CircuitMove.HAMSTRING_CURLS -> m(HAMSTRINGS, UPPER_BACK, secondary = listOf(GLUTES, BICEPS))
        CircuitMove.ARMS_OPEN -> m(UPPER_BACK, CHEST, SHOULDERS)
        CircuitMove.DIP_AND_REACH -> m(QUADS, GLUTES, SHOULDERS, secondary = listOf(LATS, ABS))
        CircuitMove.MARCH -> m(HIP_FLEXORS, QUADS, secondary = listOf(CALVES, ABS))
        CircuitMove.HOOK_KNEE_RIGHT -> m(OBLIQUES, SHOULDERS, HIP_FLEXORS, secondary = listOf(ABS, BICEPS))
        CircuitMove.HOOK_KNEE_LEFT -> m(OBLIQUES, SHOULDERS, HIP_FLEXORS, secondary = listOf(ABS, BICEPS))
        CircuitMove.SHOULDER_RAISE_LUNGE -> m(QUADS, GLUTES, SHOULDERS, secondary = listOf(TRICEPS, HAMSTRINGS, ABS))
        CircuitMove.TOUCH_KNEE_RAISE_RIGHT -> m(GLUTES, HIP_FLEXORS, QUADS, secondary = listOf(ABS, HAMSTRINGS))
        CircuitMove.TOUCH_KNEE_RAISE_LEFT -> m(GLUTES, HIP_FLEXORS, QUADS, secondary = listOf(ABS, HAMSTRINGS))
        CircuitMove.STRAIGHT_PUNCHES -> m(SHOULDERS, TRICEPS, OBLIQUES, secondary = listOf(CHEST, ABS))
        CircuitMove.POWER_PUNCHES -> m(SHOULDERS, TRICEPS, OBLIQUES, secondary = listOf(CHEST, ABS, UPPER_BACK))
        CircuitMove.SIDE_STEP_SQUAT_RIGHT -> m(QUADS, GLUTES, OUTER_HIPS, secondary = listOf(INNER_THIGHS, ABS))
        CircuitMove.SIDE_STEP_SQUAT_LEFT -> m(QUADS, GLUTES, OUTER_HIPS, secondary = listOf(INNER_THIGHS, ABS))
        CircuitMove.HAMSTRING_PUNCHES -> m(HAMSTRINGS, SHOULDERS, secondary = listOf(TRICEPS, GLUTES, OBLIQUES))
        CircuitMove.OBLIQUE_CRUNCH -> m(OBLIQUES, HIP_FLEXORS, secondary = listOf(ABS))
        CircuitMove.RUN -> m(CALVES, QUADS, HIP_FLEXORS, secondary = listOf(HAMSTRINGS, ABS))
        CircuitMove.STARS -> m(SHOULDERS, OUTER_HIPS, secondary = listOf(QUADS, CALVES, ABS))
        // Heart Health Cardio
        CircuitMove.CROSS_REACH -> m(OBLIQUES, SHOULDERS, secondary = listOf(CHEST, OUTER_HIPS))
        CircuitMove.KNEE_CHOP -> m(ABS, OBLIQUES, HIP_FLEXORS, secondary = listOf(SHOULDERS, GLUTES))
        CircuitMove.SWING_UP -> m(GLUTES, SHOULDERS, secondary = listOf(HAMSTRINGS, CALVES, QUADS))
        CircuitMove.WIDE_NARROW -> m(QUADS, OUTER_HIPS, secondary = listOf(CALVES, SHOULDERS))
        CircuitMove.FRONT_SIDE_PUNCHES -> m(SHOULDERS, TRICEPS, secondary = listOf(OBLIQUES, CHEST, QUADS))
        CircuitMove.HOOP_SHOT -> m(QUADS, GLUTES, SHOULDERS, secondary = listOf(CALVES, TRICEPS))
        CircuitMove.CROSS_STEP_KNEE -> m(HIP_FLEXORS, QUADS, secondary = listOf(GLUTES, CALVES, ABS))
        CircuitMove.VICTORY_MARCH -> m(SHOULDERS, HIP_FLEXORS, secondary = listOf(QUADS, UPPER_BACK))
        CircuitMove.SIDE_STEPS -> m(OUTER_HIPS, CALVES, secondary = listOf(QUADS, GLUTES))
        CircuitMove.OPEN_ARMS -> m(CHEST, UPPER_BACK, secondary = listOf(SHOULDERS))
        CircuitMove.QUAD_STRETCH_RIGHT -> sided(FAR_OR_RIGHT, listOf(QUADS, HIP_FLEXORS))
        CircuitMove.QUAD_STRETCH_LEFT -> sided(NEAR_OR_LEFT, listOf(QUADS, HIP_FLEXORS))
        CircuitMove.LIFT_UP -> m(LATS, SHOULDERS, secondary = listOf(ABS))
        CircuitMove.FORWARD_FOLD -> m(HAMSTRINGS, LOWER_BACK, secondary = listOf(CALVES, GLUTES))
        // Back Pain Core
        CircuitMove.SINGLE_LEG_BRIDGE_LEFT -> sided(FAR_OR_RIGHT, listOf(GLUTES, HAMSTRINGS), bothSecondary = listOf(ABS, LOWER_BACK))
        CircuitMove.SINGLE_LEG_BRIDGE_RIGHT -> sided(NEAR_OR_LEFT, listOf(GLUTES, HAMSTRINGS), bothSecondary = listOf(ABS, LOWER_BACK))
        CircuitMove.SIDE_PLANK_HIP_LIFT_LEFT -> sided(FAR_OR_RIGHT, listOf(OBLIQUES, OUTER_HIPS), secondary = listOf(SHOULDERS), bothSecondary = listOf(ABS, GLUTES))
        CircuitMove.SIDE_PLANK_HIP_LIFT_RIGHT -> sided(NEAR_OR_LEFT, listOf(OBLIQUES, OUTER_HIPS), secondary = listOf(SHOULDERS), bothSecondary = listOf(ABS, GLUTES))
        CircuitMove.BIRD_DOG -> m(LOWER_BACK, GLUTES, ABS, secondary = listOf(SHOULDERS, HAMSTRINGS))
        CircuitMove.CORE_PLANK -> m(ABS, LOWER_BACK, secondary = listOf(SHOULDERS, GLUTES, QUADS))
        CircuitMove.UPPER_CIRCLE_CRUNCH -> m(ABS, OBLIQUES)
        CircuitMove.REVERSE_CRUNCH -> m(ABS, HIP_FLEXORS)
        CircuitMove.TABLETOP_TOE_TAP -> m(ABS, HIP_FLEXORS, secondary = listOf(QUADS))
        CircuitMove.SWIMMER -> m(LOWER_BACK, GLUTES, secondary = listOf(SHOULDERS, UPPER_BACK, HAMSTRINGS))
        // Personal Trainer Progressions
        CircuitMove.WALL_PUSH_UP -> m(CHEST, SHOULDERS, TRICEPS, secondary = listOf(ABS))
        CircuitMove.INCLINE_PUSH_UP -> m(CHEST, TRICEPS, SHOULDERS, secondary = listOf(ABS))
        CircuitMove.KNEE_PUSH_UP -> m(CHEST, TRICEPS, SHOULDERS, secondary = listOf(ABS, LOWER_BACK))
        CircuitMove.PUSH_UP -> m(CHEST, TRICEPS, SHOULDERS, secondary = listOf(ABS, LOWER_BACK))
        CircuitMove.HALF_SQUAT -> m(QUADS, GLUTES, secondary = listOf(HAMSTRINGS, ABS))
        CircuitMove.BODYWEIGHT_SQUAT -> m(QUADS, GLUTES, secondary = listOf(HAMSTRINGS, ABS, LOWER_BACK))
        CircuitMove.KNEE_PLANK -> m(ABS, LOWER_BACK, secondary = listOf(SHOULDERS, GLUTES))
    }
}
