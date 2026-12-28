package com.activetrainer.game.motion

import com.activetrainer.game.motion.CommonTargets.armsDown
import com.activetrainer.game.motion.CommonTargets.armsOut
import com.activetrainer.game.motion.CommonTargets.armsOverhead
import com.activetrainer.game.motion.CommonTargets.bentElbows
import com.activetrainer.game.motion.CommonTargets.cactusElbows
import com.activetrainer.game.motion.CommonTargets.fists
import com.activetrainer.game.motion.CommonTargets.leftFist
import com.activetrainer.game.motion.CommonTargets.levelShoulders
import com.activetrainer.game.motion.CommonTargets.openHands
import com.activetrainer.game.motion.CommonTargets.sideBendLeft
import com.activetrainer.game.motion.CommonTargets.spreadFingers
import com.activetrainer.game.motion.CommonTargets.squatDepth
import com.activetrainer.game.motion.CommonTargets.straightElbows
import com.activetrainer.game.motion.CommonTargets.straightKnees
import com.activetrainer.game.motion.CommonTargets.upright
import com.activetrainer.game.motion.CommonTargets.wristsBentBack

/** The joint-angle checks of one exercise: [hold] for a held stretch, [reps] for a repeated movement. */
internal data class ExerciseForm(
    val hold: List<AngleTarget> = emptyList(),
    val reps: List<RepCheck> = emptyList(),
    /** For a move that repeats: how fast, so the coach notices standing still, not getting there and rushing. */
    val pace: RepPace? = null,
) {
    /** Some check reads the fingers or wrists, so the session needs finger tracking. */
    val usesHands: Boolean get() = hold.any { it.angle.handAngle } || reps.any { it.target.angle.handAngle }

    companion object {
        val NONE = ExerciseForm()
    }
}

private fun peak(targets: List<AngleTarget>, side: Int = 0) = targets.map { RepCheck(it, RepMoment.PEAK, side) }

private fun throughout(targets: List<AngleTarget>) = targets.map { RepCheck(it, RepMoment.THROUGHOUT) }

/** Checks for an alternating movement, written for its screen-left rep; the right rep mirrors them. */
private fun alternating(leftRep: List<AngleTarget>) = peak(leftRep, side = -1) + peak(leftRep.mirrored(), side = 1)

private fun thighRaise(degrees: Float) = AngleTarget(BodyAngle.LEFT_THIGH_RAISE, degrees, AngleRule.AT_LEAST)

private fun shoulders(degrees: Float, rule: AngleRule = AngleRule.NEAR) = listOf(
    AngleTarget(BodyAngle.LEFT_SHOULDER, degrees, rule),
    AngleTarget(BodyAngle.RIGHT_SHOULDER, degrees, rule),
)

/** A squat keeps the trunk over the hips all the way down and up, with a little more leeway than a held pose. */
private val squatUpright = listOf(AngleTarget(BodyAngle.TRUNK, 0f, toleranceScale = 0.8f, facingOnly = true))

private val punchArm = listOf(
    AngleTarget(BodyAngle.LEFT_ELBOW, CommonTargets.STRAIGHT, AngleRule.AT_LEAST, toleranceScale = 1.3f),
    AngleTarget(BodyAngle.LEFT_SHOULDER, 95f),
    leftFist,
)

internal object WorkoutForms {
    fun forExercise(exercise: MorningExercise): ExerciseForm = when (exercise) {
        MorningExercise.OVERHEAD_REACH, MorningExercise.SKY_PRESS -> ExerciseForm(reps = peak(armsOverhead + straightElbows))
        MorningExercise.SIDE_REACH -> ExerciseForm(reps = alternating(sideBendLeft()))
        MorningExercise.WARMUP_MARCH -> ExerciseForm(reps = alternating(listOf(thighRaise(80f))))
        MorningExercise.ARM_OPENER -> ExerciseForm(reps = peak(shoulders(135f, AngleRule.AT_LEAST) + straightElbows))
        MorningExercise.JUMPING_JACKS -> ExerciseForm(reps = peak(shoulders(135f, AngleRule.AT_LEAST)))
        MorningExercise.HIGH_KNEES -> ExerciseForm(reps = alternating(listOf(thighRaise(90f))))
        MorningExercise.CROSS_CRUNCH -> ExerciseForm(reps = alternating(listOf(thighRaise(80f))))
        MorningExercise.SHADOW_BOXING -> ExerciseForm(reps = alternating(punchArm))
        MorningExercise.SQUATS -> ExerciseForm(reps = peak(squatDepth) + throughout(squatUpright))
        MorningExercise.SQUAT_REACH -> ExerciseForm(reps = peak(squatDepth + armsOverhead))
        MorningExercise.LUNGES -> ExerciseForm(reps = peak(squatDepth) + throughout(squatUpright))
        MorningExercise.SIDE_KICKS -> ExerciseForm(
            reps = alternating(listOf(thighRaise(60f), AngleTarget(BodyAngle.LEFT_KNEE, CommonTargets.STRAIGHT, AngleRule.AT_LEAST))),
        )
        MorningExercise.SUMO_SQUATS -> ExerciseForm(
            reps = peak(
                listOf(
                    AngleTarget(BodyAngle.LEFT_KNEE_BEND, 110f, AngleRule.AT_MOST, toleranceScale = 1.2f),
                    AngleTarget(BodyAngle.RIGHT_KNEE_BEND, 110f, AngleRule.AT_MOST, toleranceScale = 1.2f),
                ),
            ) + throughout(squatUpright),
        )
        // A diagonal chop crosses the body; the picture cannot tell a good one from a short one by angle.
        MorningExercise.CORE_WOODCHOPS -> ExerciseForm.NONE
        MorningExercise.CHEST_OPENER -> ExerciseForm(hold = shoulders(90f) + straightElbows)
        MorningExercise.STRETCH_LEFT -> ExerciseForm(hold = sideBendLeft() + straightKnees)
        MorningExercise.STRETCH_RIGHT -> ExerciseForm(hold = (sideBendLeft() + straightKnees).mirrored())
        MorningExercise.SHOULDER_GOALPOST -> ExerciseForm(hold = shoulders(90f) + cactusElbows)
        MorningExercise.SEATED_BUTTERFLY, MorningExercise.SEATED_STRADDLE -> ExerciseForm(hold = upright)
        MorningExercise.SEATED_SIDE_LEFT -> ExerciseForm(hold = sideBendLeft())
        MorningExercise.SEATED_SIDE_RIGHT -> ExerciseForm(hold = sideBendLeft().mirrored())
        MorningExercise.SUNRISE_STRETCH -> ExerciseForm(hold = armsOverhead + straightElbows)
    }
}

internal object DeskForms {
    fun forExercise(exercise: DeskExercise): ExerciseForm = when (exercise) {
        // Judged on the wide phase: arms straight out at shoulder height, palms pushed away with fingers up.
        DeskExercise.MEDIAN_NERVE_GLIDE -> ExerciseForm(reps = peak(armsOut + straightElbows + openHands + wristsBentBack))
        DeskExercise.WRIST_PRAYER_PRESS -> ExerciseForm(hold = shoulders(60f) + openHands + wristsBentBack)
        DeskExercise.OVERHEAD_FINGER_DECOMPRESS -> ExerciseForm(reps = peak(armsOverhead + straightElbows + openHands + spreadFingers))
        DeskExercise.HOOK_FIST_GLIDE -> ExerciseForm(reps = peak(fists))
        // Judged on the spread phase; laced fingers hide each other from the camera.
        DeskExercise.SPREAD_AND_CLASP -> ExerciseForm(reps = peak(openHands + spreadFingers))
        DeskExercise.SPIDER_FINGER_PRESS -> ExerciseForm(hold = bentElbows + spreadFingers)
        // Hooked fingers hide each other, so only the arms are checked.
        DeskExercise.HOOK_GRIP_PULL -> ExerciseForm(hold = bentElbows)
        // Reps are counted from the fingers; on a table the camera's view of the arms says nothing about form.
        DeskExercise.TABLE_HOOK_PRESS -> ExerciseForm.NONE
        // The arms reach straight at the camera, which cannot judge their angles from there; the hands' own counters do.
        DeskExercise.WRIST_CIRCLES, DeskExercise.HAND_ROCK, DeskExercise.HAND_SWAY, DeskExercise.FINGER_PLUCK, DeskExercise.CHAIR_GLIDE,
        -> ExerciseForm.NONE
        DeskExercise.SHOULDER_BLADE_DROP -> ExerciseForm(reps = peak(armsDown))
        DeskExercise.UPPER_TRAP_RELEASE_LEFT -> ExerciseForm(hold = listOf(AngleTarget(BodyAngle.LEFT_SHOULDER, 15f, AngleRule.AT_MOST)))
        DeskExercise.UPPER_TRAP_RELEASE_RIGHT -> ExerciseForm(hold = listOf(AngleTarget(BodyAngle.RIGHT_SHOULDER, 15f, AngleRule.AT_MOST)))
        DeskExercise.DOORWAY_CHEST_OPENER -> ExerciseForm(hold = shoulders(90f) + cactusElbows)
        DeskExercise.SCAPULAR_ROWS -> ExerciseForm(reps = peak(shoulders(85f)))
        DeskExercise.WALL_ANGELS -> ExerciseForm(reps = peak(shoulders(160f, AngleRule.AT_LEAST)))
        DeskExercise.THORACIC_OPEN_BOOK -> ExerciseForm(
            reps = alternating(
                listOf(
                    AngleTarget(BodyAngle.LEFT_SHOULDER, 95f),
                    AngleTarget(BodyAngle.LEFT_ELBOW, CommonTargets.STRAIGHT, AngleRule.AT_LEAST, toleranceScale = 1.3f),
                ),
            ),
        )
        DeskExercise.DESK_CHAIR_SQUATS -> ExerciseForm(reps = peak(squatDepth) + throughout(squatUpright))
        DeskExercise.HIP_FLEXOR_MARCH -> ExerciseForm(reps = alternating(listOf(thighRaise(80f))) + throughout(squatUpright))
        DeskExercise.SIDE_RIB_DECOMPRESS_LEFT -> ExerciseForm(hold = sideBendLeft() + straightKnees)
        DeskExercise.SIDE_RIB_DECOMPRESS_RIGHT -> ExerciseForm(hold = (sideBendLeft() + straightKnees).mirrored())
        DeskExercise.POSTURE_BREATH_RESET -> ExerciseForm(hold = straightKnees + upright + levelShoulders)
        // Floor moves seen side-on: the joint checks are built for a body facing the camera, so the knee-care moves'
        // own counters check the straight knee and the lift instead.
        DeskExercise.QUAD_SET,
        DeskExercise.STRAIGHT_LEG_RAISE_RIGHT, DeskExercise.STRAIGHT_LEG_RAISE_LEFT,
        DeskExercise.SHORT_ARC_QUAD_RIGHT, DeskExercise.SHORT_ARC_QUAD_LEFT,
        DeskExercise.BRIDGE, DeskExercise.SINGLE_LEG_BRIDGE_RIGHT, DeskExercise.SINGLE_LEG_BRIDGE_LEFT,
        DeskExercise.SIDE_LYING_ABDUCTION_RIGHT, DeskExercise.SIDE_LYING_ABDUCTION_LEFT,
        -> ExerciseForm.NONE
        // The care sessions are lying, sitting and leaning moves; each has its own check of what matters.
        DeskExercise.NERVE_FLOSS_LEFT, DeskExercise.NERVE_FLOSS_RIGHT, DeskExercise.BACK_ANGELS, DeskExercise.MID_BACK_ROLL,
        DeskExercise.CHIN_TUCK_HOLD,
        DeskExercise.BED_RELEASE, DeskExercise.CHAIR_RELEASE, DeskExercise.BAR_HANG, DeskExercise.SIDE_SHIFT_LEFT, DeskExercise.SIDE_SHIFT_RIGHT,
        DeskExercise.PRONE_PILLOW, DeskExercise.PRONE_REST, DeskExercise.PRONE_ELBOWS, DeskExercise.HALF_PRESS_UP, DeskExercise.FULL_PRESS_UP,
        DeskExercise.ANKLE_PUMP_RIGHT, DeskExercise.ANKLE_PUMP_LEFT, DeskExercise.ANKLE_CIRCLE_RIGHT, DeskExercise.ANKLE_CIRCLE_LEFT,
        DeskExercise.SEATED_MARCH, DeskExercise.CALF_RAISE, DeskExercise.WALL_SIT,
        DeskExercise.LYING_LEG_RAISE_RIGHT, DeskExercise.LYING_LEG_RAISE_LEFT, DeskExercise.BICYCLE_LEGS, DeskExercise.LEGS_UP_WALL,
        DeskExercise.LYING_TWIST_RIGHT, DeskExercise.LYING_TWIST_LEFT, DeskExercise.LYING_HAMSTRING_RIGHT, DeskExercise.LYING_HAMSTRING_LEFT,
        DeskExercise.FIGURE_FOUR_RIGHT, DeskExercise.FIGURE_FOUR_LEFT, DeskExercise.KNEELING_LUNGE_RIGHT, DeskExercise.KNEELING_LUNGE_LEFT,
        DeskExercise.KNEELING_HAMSTRING_RIGHT, DeskExercise.KNEELING_HAMSTRING_LEFT, DeskExercise.SEATED_TURN_LEFT, DeskExercise.SEATED_TURN_RIGHT,
        DeskExercise.CHILDS_POSE, DeskExercise.CHEST_OPENER, DeskExercise.NECK_PULL_RIGHT, DeskExercise.NECK_PULL_LEFT,
        DeskExercise.ADV_CHILDS_POSE, DeskExercise.KNEELING_SIDE_SWEEP, DeskExercise.CAT_COW_FLOW, DeskExercise.DOWN_DOG_PLANK,
        DeskExercise.HIGH_LUNGE_OPEN_RIGHT, DeskExercise.HIGH_LUNGE_OPEN_LEFT,
        DeskExercise.STANDING_LEG_EXT_RIGHT, DeskExercise.STANDING_LEG_EXT_LEFT,
        DeskExercise.WARRIOR_THREE_RIGHT, DeskExercise.WARRIOR_THREE_LEFT,
        DeskExercise.SIDE_PLANK_LIFT_RIGHT, DeskExercise.SIDE_PLANK_LIFT_LEFT,
        DeskExercise.REVOLVED_HALF_MOON_RIGHT, DeskExercise.REVOLVED_HALF_MOON_LEFT,
        DeskExercise.SKANDASANA_RIGHT, DeskExercise.SKANDASANA_LEFT,
        DeskExercise.FALLEN_STAR_RIGHT, DeskExercise.FALLEN_STAR_LEFT,
        DeskExercise.TWISTED_PIGEON_RIGHT, DeskExercise.TWISTED_PIGEON_LEFT,
        DeskExercise.FLYING_SPLITS_RIGHT, DeskExercise.FLYING_SPLITS_LEFT,
        DeskExercise.COBRA_FLOW, DeskExercise.LOCUST_BOW, DeskExercise.EXTENDED_PUPPY, DeskExercise.DOLPHIN_INVERSION, DeskExercise.SAVASANA_REST,
        -> ExerciseForm.NONE
    }
}
