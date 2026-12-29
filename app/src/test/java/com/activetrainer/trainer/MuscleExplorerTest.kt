package com.activetrainer.trainer

import com.activetrainer.game.GameKind
import com.activetrainer.game.figure.MuscleGroup
import com.activetrainer.game.motion.*
import com.activetrainer.settings.AppSettings
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class MuscleExplorerTest {
    private val settings = AppSettings()
    private val user = UserProfile(name = "Test", fitnessLevel = FitnessLevel.INTERMEDIATE)
    private val choices = WorkoutChoices.of(user)
    private val today = LocalDate.of(2026, 12, 28)
    private val zone = ZoneId.systemDefault()
    private val now = today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    private val day = today.dayOfWeek

    private fun build(config: WorkoutChoices = choices, person: UserProfile = user,
                      history: List<WorkoutSessionRecord> = emptyList(), date: DayOfWeek = day) =
        WorkoutBuilder.build(person, config, date, history, settings, now)

    private fun log(key: String, time: Long = now, reps: Int = 4, held: Int = 0) = WorkoutSessionRecord(
        profileId = user.id, startedAtMs = time, completedAtMs = time, sessionTitle = "Test",
        mode = TrainerSessionMode.FREE_SESSION, totalReps = reps, goodFormPercent = null, durationMs = 35_000,
        exercises = listOf(ExerciseLogEntry(key, completedReps = reps, completedHoldSeconds = held)),
    )

    @Test fun everyGuidedMoveHasADetectorKeyMusclesAndPreview() {
        val all = DeskExercise.entries.map { it.moveKey } + CircuitMove.entries.map { it.moveKey } +
            MorningExercise.entries.map { it.moveKey } + YogaPose.entries.map { it.moveKey }
        assertEquals(all.toSet(), MuscleLibrary.byKey.keys)
        assertEquals(all.size, MuscleLibrary.guided.size)
        for (m in MuscleLibrary.guided) {
            assertTrue(m.key, m.title.isNotBlank() && m.cue().isNotBlank())
            assertTrue(m.key, m.groups.isNotEmpty())
            assertTrue(m.key, m.frame(100, settings).title.isNotBlank())
        }
        assertEquals(MuscleGroup.entries.toSet(), MuscleLibrary.guided.flatMap { it.groups }.toSet())
    }

    @Test fun practiceCannotBypassProfileRestrictions() {
        val heart = user.copy(limitations = setOf(PhysicalLimitation.HEART))
        val sessions = SuitableSessions.of(heart, settings)
        val moves = MuscleLibrary.guided.filter { it.available(heart, sessions) }
        assertTrue(moves.isNotEmpty())
        assertTrue(moves.all { it.kind in setOf(GameKind.HAND_CARE, GameKind.BARBER_HANDS) })
        val standing = user.copy(limitations = setOf(PhysicalLimitation.NO_FLOOR))
        assertFalse(MuscleLibrary.guided.any { it.floor && it.available(standing, SuitableSessions.of(standing, settings)) })
        assertNull(build(person = heart))
    }

    @Test fun durationAndConstraintsSurviveEverySwap() {
        for (minutes in ProfileValidator.ALLOWED_DURATIONS) {
            val config = choices.copy(minutes = minutes, position = Position.STANDING)
            val plan = requireNotNull(build(config, user.copy(limitations = setOf(PhysicalLimitation.NO_JUMPING))))
            val steps = plan.workout.steps
            assertEquals(minutes * 60, steps.sumOf { it.estimatedSeconds })
            assertEquals(ExerciseRole.WARM_UP, steps.first().exercise.role)
            assertEquals(ExerciseRole.COOL_DOWN, steps.last().exercise.role)
            val available = steps.map { it.exercise } + plan.alternatives.values.flatten()
            assertTrue(available.none { it.isJumping || it.isFloor || it.move.onFloor })
            assertTrue(available.none { it.id.contains("wall") || it.id.contains("incline") })
        }
        assertNull(build(choices.copy(position = Position.FLOOR), user.copy(limitations = setOf(PhysicalLimitation.NO_FLOOR))))
    }

    @Test fun planChangesWithDayGoalFocusAndHistory() {
        val base = requireNotNull(build()).workout
        val tomorrow = requireNotNull(build(date = day.plus(1))).workout
        assertNotEquals(base.steps, tomorrow.steps)
        val focus = choices.copy(focus = setOf(MuscleGroup.QUADS), goal = WorkoutGoal.STRENGTH)
        val plan = requireNotNull(build(focus)).workout
        assertTrue(plan.steps.drop(1).dropLast(1).all { MuscleGroup.QUADS in MuscleLibrary.forLog(it.exercise.id)!!.groups })
        val hard = log("bodyweight_squat").copy(goodFormPercent = 15, painAreas = setOf(PhysicalLimitation.KNEE_PAIN))
        val easy = log("bodyweight_squat").copy(goodFormPercent = 99, rpe = SessionRpe.TOO_EASY)
        val lighter = requireNotNull(build(history = listOf(hard))).workout
        assertTrue(lighter.steps.none { PhysicalLimitation.KNEE_PAIN in it.exercise.contraindications })
        assertTrue(lighter.steps.size > requireNotNull(build(history = listOf(easy))).workout.steps.size)
        assertEquals(base.steps, requireNotNull(build(history = listOf(hard.copy(profileId = "another")))).workout.steps)
    }

    @Test fun scheduleAndDaySpecificSwapSurviveReloadAndRestDaysStayEmpty() {
        val storage = InMemoryTrainerPersistence()
        val repo = TrainerRepository(storage)
        assertNull(repo.saveProfile(user, true))
        val service = TrainerService(repo, { now })
        val replacement = requireNotNull(build()).alternatives.getValue(1).first()
        val custom = choices.copy(days = setOf(day), scheduled = true,
            swaps = mapOf(choices.slot(day, 1) to replacement.id), manual = mapOf(day to listOf("Hammer_Curls")))
        assertNull(service.saveChoices(user.id, custom))
        val loaded = TrainerRepository(storage)
        loaded.selectProfile(user.id)
        val profile = loaded.activeProfile!!
        assertEquals(custom, WorkoutChoices.of(profile.copy(workoutPreferences =
            StyleCodec.decode(StyleCodec.encode(profile.workoutPreferences)))))
        assertEquals(replacement.id, service.buildTodayPlan(profile, settings).steps[1].exercise.id)
        val rest = TrainerService(loaded, { today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() })
        assertTrue(rest.buildTodayPlan(profile, settings).steps.isEmpty())
        assertNotNull(service.saveChoices(user.id, custom.copy(days = emptySet())))
        assertNotNull(service.saveChoices("someone-else", custom))
    }

    @Test fun countEachMuscleOnlyOncePerActiveSetAcrossLibraries() {
        val rows = listOf(log("bodyweight_squat"), log("circuit:BODYWEIGHT_SQUAT", reps = 0, held = 4),
            log("bodyweight_squat", reps = 0), log("removed"), log("bodyweight_squat", now + 86_400_000),
            log("bodyweight_squat", today.minusDays(10).atStartOfDay(zone).toInstant().toEpochMilli()))
        assertEquals(2, ActivityWindow.TODAY.counts(rows, today, zone)[MuscleGroup.QUADS])
        assertEquals(2, ActivityWindow.WEEK.counts(rows, today, zone)[MuscleGroup.QUADS])
        assertEquals(3, ActivityWindow.MONTH.counts(rows, today, zone)[MuscleGroup.QUADS])
    }

    @Test fun referenceUsesOnlyTextWithIndependentManualRecords() {
        val rows = ReferenceExercise.read(File("src/main/assets/exercise-reference.tsv").bufferedReader())
        assertEquals(897, rows.size)
        assertEquals(123, rows.count { it.matches(Gear.DUMBBELLS) })
        assertTrue(rows.all { it.primary.isNotEmpty() && MuscleLibrary.forLog(it.key) == null })
        val row = rows.first { it.gear == "dumbbell" }
        val repo = TrainerRepository()
        val service = TrainerService(repo, { now })
        assertNull(repo.saveProfile(user, true))
        assertFalse(service.logReferenceSet(user.id, row, 10, Float.NaN, true))
        assertFalse(service.logReferenceSet(user.id, row, 0, 4f, true))
        assertTrue(service.logReferenceSet(user.id, row, 10, 4f, true))
        val sessions = repo.activeSessions.value
        assertEquals(4f, sessions.single().exercises.single().loadKg)
        assertTrue(row.suggestion(sessions, user)!!.contains("4.0"))
        assertEquals(row.groups, ActivityWindow.TODAY.counts(sessions, today, zone).keys)
        assertFalse(service.logReferenceSet("other", row, 12, 4f, true))
    }

    @Test fun replacingOneIntervalDoesNotReshuffleOtherIntervals() {
        val original = requireNotNull(build()).workout
        val swap = choices.copy(swaps = mapOf(choices.slot(day, 1) to original.steps[2].exercise.id))
        val changed = requireNotNull(build(swap)).workout
        assertEquals(original.steps[2].exercise, changed.steps[1].exercise)
        assertEquals(original.steps.drop(2).map { it.exercise.id }, changed.steps.drop(2).map { it.exercise.id })
    }

    @Test fun highEffortNeverExpandsTheWorkBudget() {
        val hard = log("hip_bridge").copy(rpe = SessionRpe.HARD)
        val normal = requireNotNull(build()).workout
        val reduced = requireNotNull(build(history = listOf(hard))).workout
        fun work(w: PlannedWorkout) = w.steps.sumOf { (it.mode as PlannedStepMode.TimedWork).workSeconds }
        assertTrue(work(reduced) < work(normal))
    }

    @Test fun migrationAddsOnlyNewColumns() {
        val statements = mutableListOf<String>()
        TrainerSchema.upgrade(3, 4, statements::add)
        assertEquals(3, statements.size)
        assertTrue(statements.all { it.startsWith("ALTER TABLE") && it.contains("ADD COLUMN") })
    }
}
