package com.activetrainer.game

import com.activetrainer.game.motion.CareCheck
import com.activetrainer.game.motion.CareGuides
import com.activetrainer.game.motion.CareMove
import com.activetrainer.game.motion.DeskExercise
import com.activetrainer.game.motion.DeskExerciseDetector
import com.activetrainer.game.motion.DeskReliefPhase
import com.activetrainer.game.motion.DeskReliefPlanner
import com.activetrainer.game.motion.DeskTrackingKind
import com.activetrainer.game.motion.MotionPose
import com.activetrainer.game.motion.Point
import com.activetrainer.game.motion.PoseGuide
import com.activetrainer.game.motion.ReliefProgram
import com.activetrainer.game.motion.StretchGuides
import com.activetrainer.game.motion.toTestPose
import com.activetrainer.settings.AppSettings
import com.activetrainer.settings.DiscLean
import com.activetrainer.settings.DiscRelease
import com.activetrainer.settings.SettingSpecs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CareSessionsTest {
    private val programs = listOf(ReliefProgram.NECK, ReliefProgram.DISC, ReliefProgram.VEINS, ReliefProgram.STRETCH, ReliefProgram.ADVANCED_YOGA)
    private val careMoves = DeskExercise.entries.filter { it.phase.program in programs }
    private val standing = PoseGuide.REST.toTestPose()

    /** The body [up] pixels higher, as when the heels leave the floor. */
    private fun MotionPose.raised(up: Float): MotionPose {
        fun Point.lift() = Point(x, y - up)
        return copy(
            left = left.copy(shoulder = left.shoulder.lift(), hand = left.hand?.lift(), elbow = left.elbow?.lift()),
            right = right.copy(shoulder = right.shoulder.lift(), hand = right.hand?.lift(), elbow = right.elbow?.lift()),
            hipCenter = hipCenter.lift(),
        )
    }

    private fun reps(exercise: DeskExercise, poses: List<MotionPose>, dtMs: Long = 400L): Int {
        val detector = DeskExerciseDetector(exercise)
        return poses.count { detector.update(dtMs, it, 0.30f).repAdded }
    }

    @Test
    fun eachSessionRunsItsMovesInOrderForTheChosenRounds() {
        val neck = DeskReliefPlanner.careMoves(ReliefProgram.NECK, AppSettings(neckCareRounds = 2))
        assertEquals(10, neck.size)
        assertEquals(neck.take(5), neck.drop(5))
        assertEquals(DeskExercise.NERVE_FLOSS_LEFT, neck.first())
        assertEquals(DeskExercise.CHIN_TUCK_HOLD, neck[4])

        val disc = DeskReliefPlanner.careMoves(ReliefProgram.DISC, AppSettings())
        assertEquals(
            listOf(
                DeskExercise.BED_RELEASE, DeskExercise.PRONE_PILLOW, DeskExercise.PRONE_REST,
                DeskExercise.PRONE_ELBOWS, DeskExercise.HALF_PRESS_UP, DeskExercise.FULL_PRESS_UP,
            ),
            disc,
        )

        // The legs go up the wall once, after the last round.
        val veins = DeskReliefPlanner.careMoves(ReliefProgram.VEINS, AppSettings(veinCareRounds = 2))
        assertEquals(21, veins.size)
        assertEquals(1, veins.count { it == DeskExercise.LEGS_UP_WALL })
        assertEquals(DeskExercise.LEGS_UP_WALL, veins.last())

        // Lying, then kneeling, then sitting; each side has its turn.
        val stretch = DeskReliefPlanner.careMoves(ReliefProgram.STRETCH, AppSettings())
        assertEquals(16, stretch.size)
        assertEquals(stretch.size, stretch.toSet().size)
        assertEquals(DeskExercise.LYING_TWIST_RIGHT, stretch.first())
        assertEquals(DeskExercise.NECK_PULL_LEFT, stretch.last())
        assertEquals(stretch + stretch, DeskReliefPlanner.careMoves(ReliefProgram.STRETCH, AppSettings(stretchRounds = 2)))

        // Advanced Yoga Flow: 27 moves from Child's Pose through inversions to Savasana.
        val advYoga = DeskReliefPlanner.careMoves(ReliefProgram.ADVANCED_YOGA, AppSettings())
        assertEquals(27, advYoga.size)
        assertEquals(advYoga.size, advYoga.toSet().size)
        assertEquals(DeskExercise.ADV_CHILDS_POSE, advYoga.first())
        assertEquals(DeskExercise.SAVASANA_REST, advYoga.last())
        assertEquals(20, DeskReliefPlanner.careMinutes(ReliefProgram.ADVANCED_YOGA, AppSettings()))
    }

    @Test
    fun theStretchesHaveTheirOwnTimes() {
        val settings = AppSettings(stretchHoldSeconds = 45, stretchReadySeconds = 15, careWorkSeconds = 20, careRestSeconds = 40)
        val steps = DeskReliefPlanner.careSchedule(ReliefProgram.STRETCH, settings)
        assertTrue(steps.all { it.workMs == 45_000L })
        assertTrue(steps.drop(1).all { it.restMs == 15_000L })
    }

    @Test
    fun theOtherSideIsTheMirrorImage() {
        val sides = DeskExercise.entries.filter { it.phase.program == ReliefProgram.STRETCH }.associateBy { it.name }
        val pairs = sides.values.mapNotNull { right -> sides[right.name.replace("_RIGHT", "_LEFT")]?.takeIf { it != right }?.let { right to it } }
        assertEquals(7, pairs.size)
        for ((right, left) in pairs) for ((a, b) in listOf(right.guideA to left.guideA, right.guideB to left.guideB)) assertEquals(right.name, a.toTestPose(), b.mirrored().toTestPose())

        val advSides = DeskExercise.entries.filter { it.phase.program == ReliefProgram.ADVANCED_YOGA }.associateBy { it.name }
        val advPairs = advSides.values.mapNotNull { right -> advSides[right.name.replace("_RIGHT", "_LEFT")]?.takeIf { it != right }?.let { right to it } }
        assertEquals(9, advPairs.size)
        for ((right, left) in advPairs) for ((a, b) in listOf(right.guideA to left.guideA, right.guideB to left.guideB)) assertEquals(right.name, a.toTestPose(), b.mirrored().toTestPose())
    }

    @Test
    fun aStretchDoneTheUsualWrongWayIsNotHeld() {
        // Leaning over the front leg in the lunge, stopping halfway in child's pose, standing upright over a straight leg.
        val wrong = mapOf(
            DeskExercise.KNEELING_LUNGE_RIGHT to StretchGuides.MISTAKES.getValue("kneeling_lunge").wrong,
            DeskExercise.CHILDS_POSE to StretchGuides.CHILDS_POSE.start,
            DeskExercise.KNEELING_HAMSTRING_RIGHT to StretchGuides.KNEELING_HAMSTRING.start,
            DeskExercise.LYING_HAMSTRING_RIGHT to StretchGuides.LYING_TWIST.start,
            DeskExercise.LYING_TWIST_RIGHT to StretchGuides.LYING_TWIST.start,
            DeskExercise.FIGURE_FOUR_RIGHT to StretchGuides.LYING_TWIST.start,
        )
        for ((exercise, pose) in wrong) {
            assertFalse(exercise.name, DeskExerciseDetector(exercise).update(400L, pose.toTestPose(), 0.30f).stretchAligned)
        }
    }

    @Test
    fun theDiscSessionUsesWhatThePersonHasAndCorrectsTheirLean() {
        fun moves(release: DiscRelease, lean: DiscLean) =
            DeskReliefPlanner.careMoves(ReliefProgram.DISC, AppSettings(discRelease = release, discLean = lean))
        assertEquals(DeskExercise.CHAIR_RELEASE, moves(DiscRelease.CHAIRS, DiscLean.NONE).first())
        assertEquals(DeskExercise.BAR_HANG, moves(DiscRelease.BAR, DiscLean.NONE).first())
        assertEquals(DeskExercise.SIDE_SHIFT_LEFT, moves(DiscRelease.BED, DiscLean.LEFT)[1])
        assertEquals(DeskExercise.SIDE_SHIFT_RIGHT, moves(DiscRelease.BED, DiscLean.RIGHT)[1])
    }

    @Test
    fun everyMoveGetsItsWorkAndEveryMoveButTheFirstItsPause() {
        val settings = AppSettings(careWorkSeconds = 60, careRestSeconds = 20)
        for (program in programs - ReliefProgram.STRETCH - ReliefProgram.ADVANCED_YOGA) {
            val steps = DeskReliefPlanner.careSchedule(program, settings)
            assertEquals(steps.indices.toList(), steps.map { it.index })
            assertEquals(0L, steps.first().restMs)
            assertTrue(steps.drop(1).all { it.restMs == 20_000L })
            assertTrue(program.name, steps.all { it.workMs in 20_000L..180_000L })
            assertTrue(steps.all { it.exercise.phase.program == program })
            val shorter = DeskReliefPlanner.careSchedule(program, settings.copy(careWorkSeconds = 30))
            assertTrue(program.name, shorter.sumOf { it.workMs } < steps.sumOf { it.workMs })
        }
        val desk = DeskReliefPlanner.buildSchedule(com.activetrainer.settings.DeskReliefDuration.entries.last(), 40, 5, 10)
        assertTrue(desk.none { it.exercise.phase.program in programs })
    }

    @Test
    fun everyCareMoveIsPlannedBySomeChoiceOfSettings() {
        val planned = programs.flatMap { program ->
            DiscRelease.entries.flatMap { release -> DiscLean.entries.flatMap { DeskReliefPlanner.careMoves(program, AppSettings(discRelease = release, discLean = it)) } }
        }.toSet()
        assertEquals(careMoves.toSet(), planned)
        assertEquals(DeskReliefPhase.entries.filter { it.program in programs }.toSet(), planned.map { it.phase }.toSet())
    }

    @Test
    fun aHoldCountsInItsPoseAndNotWhileStandingAboutOrSittingUp() {
        val sitting = CareGuides.SEATED_MARCH.at(0.5f).toTestPose()
        for (exercise in careMoves.filter { it.trackingKind == DeskTrackingKind.CARE_HOLD }) {
            val held = DeskExerciseDetector(exercise).update(400L, exercise.guideB.toTestPose(), 0.30f)
            assertTrue(exercise.name, held.stretchAligned)
            assertFalse("${exercise.name} standing", DeskExerciseDetector(exercise).update(400L, standing, 0.30f).stretchAligned)
            // Sitting on a chair and on the air bend the same.
            if (exercise.care != CareCheck.SITTING_ON_AIR) {
                assertFalse("${exercise.name} sitting", DeskExerciseDetector(exercise).update(400L, sitting, 0.30f).stretchAligned)
            }
        }
    }

    @Test
    fun repetitionsCountOnlyThroughTheWholeMovement() {
        for (exercise in careMoves.filter { it.trackingKind == DeskTrackingKind.CARE_REPS && it.care != CareCheck.HEELS_RISE }) {
            val start = exercise.guideA.toTestPose()
            val end = exercise.guideB.toTestPose()
            assertEquals(exercise.name, 3, reps(exercise, List(6) { if (it % 2 == 0) start else end }))
            assertEquals("${exercise.name} at rest", 0, reps(exercise, List(6) { start }))
            assertEquals("${exercise.name} held up", 0, reps(exercise, List(6) { end }))
        }
    }

    @Test
    fun legsThatTakeTurnsCountEachLeg() {
        for (exercise in careMoves.filter { it.trackingKind == DeskTrackingKind.CARE_TURNS }) {
            val one = exercise.guideA.toTestPose()
            val other = exercise.guideB.toTestPose()
            assertEquals(exercise.name, 6, reps(exercise, List(6) { if (it % 2 == 0) one else other }))
            assertEquals("${exercise.name}, one leg only", 1, reps(exercise, List(6) { one }))
        }
    }

    @Test
    fun heelRaisesCountFromHowFarTheBodyRisesAtAnyDistance() {
        for (scale in listOf(120f, 280f)) {
            val flat = CareGuides.CALF_RAISE.start.toTestPose(scale)
            val up = flat.raised(CareCheck.HEELS_RISE.shown(CareGuides.CALF_RAISE.end) * scale)
            // One second down and one up, seen thirty times a second.
            val poses = List(5) { turn -> List(30) { if (turn % 2 == 0) flat else up } }.flatten()
            assertEquals("scale $scale", 2, reps(DeskExercise.CALF_RAISE, poses, 33L))
            assertEquals(0, reps(DeskExercise.CALF_RAISE, List(150) { flat }, 33L))
            // Swaying a little on flat feet is not a raise.
            assertEquals(0, reps(DeskExercise.CALF_RAISE, List(150) { flat.raised(if (it / 30 % 2 == 0) 0f else 0.02f * scale) }, 33L))
        }
    }

    @Test
    fun movesTooSmallToSeeAreFollowedAndSaySo() {
        val followed = careMoves.filter { it.trackingKind == DeskTrackingKind.FOLLOW }
        assertTrue(DeskExercise.CHIN_TUCK_HOLD in followed)
        for (exercise in followed) {
            assertNull(exercise.name, exercise.care)
            assertEquals(0, reps(exercise, List(4) { if (it % 2 == 0) exercise.guideA.toTestPose() else exercise.guideB.toTestPose() }))
        }
        val byCareCheck = setOf(DeskTrackingKind.CARE_HOLD, DeskTrackingKind.CARE_REPS, DeskTrackingKind.CARE_TURNS)
        for (exercise in careMoves) assertEquals(exercise.name, exercise.trackingKind in byCareCheck, exercise.care != null)
    }

    @Test
    fun aChairAWallAndABarStayWhereTheyAreWhileTheBodyMoves() {
        val still = mapOf(
            "bar" to CareGuides.BAR_HANG, "chairs" to CareGuides.CHAIR_RELEASE, "wall" to CareGuides.WALL_SIT, "seat" to CareGuides.SEATED_MARCH,
            "calf chair" to CareGuides.CALF_RAISE, "side wall" to CareGuides.SIDE_SHIFT,
        )
        for ((name, move: CareMove) in still) {
            val first = requireNotNull(move.start.prop)
            for (i in 0..10) assertEquals("$name at $i", first, move.at(i / 10f).prop)
        }
    }

    @Test
    fun theCareSettingsReadBackWhatTheyWrite() {
        for (spec in SettingSpecs.care + SettingSpecs.stretch + SettingSpecs.advancedYoga) {
            val written = spec.write(AppSettings(), spec.max)
            assertEquals(spec.key, spec.max, spec.read(written), 0.01f)
            assertTrue(spec.key, spec.read(AppSettings()) in spec.min..spec.max)
        }
    }
}
