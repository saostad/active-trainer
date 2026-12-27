package com.activetrainer.trainer

import com.activetrainer.game.motion.Arm
import com.activetrainer.game.motion.KeyCycle
import com.activetrainer.game.motion.Leg
import com.activetrainer.game.motion.MotionPose
import com.activetrainer.game.motion.Point
import com.activetrainer.game.motion.PoseGuide
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import com.activetrainer.settings.AppSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainerCoachAndSessionTest {
    @After
    fun restoreLocale() {
        AppLocale.set(AppLanguage.ENGLISH)
    }

    private fun seen(guide: PoseGuide): MotionPose {
        fun p(q: Point) = Point(900f + q.x * 200f, 600f + q.y * 200f)
        val leftArm = Arm(p(guide.leftArm.start), p(guide.leftArm.end), p(guide.leftArm.joint))
        val rightArm = Arm(p(guide.rightArm.start), p(guide.rightArm.end), p(guide.rightArm.joint))
        val leftLeg = Leg(p(guide.leftLeg.start), p(guide.leftLeg.joint), p(guide.leftLeg.end))
        val rightLeg = Leg(p(guide.rightLeg.start), p(guide.rightLeg.joint), p(guide.rightLeg.end))
        val hips = Point((leftLeg.hip.x + rightLeg.hip.x) / 2f, (leftLeg.hip.y + rightLeg.hip.y) / 2f)
        return MotionPose(leftArm, rightArm, hips, 200f, leftLeg, rightLeg)
    }

    @Test
    fun initialCalibrationAdaptsToAgeLevelAndLimitations() {
        val seniorNoFloor = UserProfile(
            name = "Grandpa",
            birthYear = 1958,
            sex = BiologicalSex.MALE,
            fitnessLevel = FitnessLevel.BEGINNER,
            limitations = setOf(PhysicalLimitation.NO_FLOOR, PhysicalLimitation.KNEE_PAIN),
            goals = listOf(
                PersonalGoal(track = GoalTrack.PUSH_UPS, targetValue = 20),
                PersonalGoal(track = GoalTrack.SQUATS, targetValue = 20),
            ),
        )
        val calibrated = TrainerCoach.calibrateProfile(seniorNoFloor, currentYear = 2026)
        val pushGoal = calibrated.goals.first { it.track == GoalTrack.PUSH_UPS }
        val squatGoal = calibrated.goals.first { it.track == GoalTrack.SQUATS }

        // Standing-only limitation forces Wall Push-Up (tier 0) and Knee Pain forces Half Squat (tier 0).
        assertEquals(0, pushGoal.currentLadderStep)
        assertEquals(0, squatGoal.currentLadderStep)

        val plan = TrainerCoach.buildDailyPlan(calibrated, emptyList(), AppSettings(), currentYear = 2026)
        assertTrue(plan.steps.all { !it.exercise.isFloor })
        assertTrue(plan.steps.all { it.exercise.isSafeFor(seniorNoFloor.limitations) })
    }

    @Test
    fun pushUpProgressionClimbsWithGoodFormAndHoldsWhenFormIsPoor() {
        val settings = AppSettings(trainerGoodFormThresholdPercent = 75, trainerProgressionStepPercent = 15)
        val baseProfile = UserProfile(
            id = "p1",
            name = "Ali",
            fitnessLevel = FitnessLevel.INTERMEDIATE,
            goals = listOf(
                PersonalGoal(
                    track = GoalTrack.PUSH_UPS,
                    targetValue = 20,
                    currentLadderStep = 3, // Standard push-up
                    currentCapacity = 3,
                ),
            ),
        )

        // 1) Clean 3x3 with 100% form + JUST_RIGHT -> climbs from 3 to 4!
        val cleanSession = WorkoutSessionRecord(
            profileId = "p1",
            startedAtMs = 1_000L,
            completedAtMs = 2_000L,
            sessionTitle = "Day 1",
            mode = TrainerSessionMode.DAILY_PLAN,
            totalReps = 9,
            goodFormPercent = 100,
            durationMs = 300_000L,
            exercises = (0..2).map { set ->
                ExerciseLogEntry(
                    exerciseId = "push_up",
                    goalTrack = GoalTrack.PUSH_UPS,
                    ladderStep = 3,
                    setIndex = set,
                    targetReps = 3,
                    completedReps = 3,
                    goodFormReps = 3,
                    judgedReps = 3,
                )
            },
        )
        val afterDay1 = TrainerCoach.evaluateCompletedSession(baseProfile, cleanSession, SessionRpe.JUST_RIGHT, emptySet(), settings)
        val day1Push = afterDay1.updatedProfile.goals.single()
        assertEquals(4, day1Push.currentCapacity)
        assertEquals(3, day1Push.bestStandardAchieved)

        // 2) Next session hits 3x4 reps, BUT only 50% good form (< 75% bar) -> must consolidate at 4!
        val sloppySession = cleanSession.copy(
            id = "s2",
            exercises = (0..2).map { set ->
                ExerciseLogEntry(
                    exerciseId = "push_up",
                    goalTrack = GoalTrack.PUSH_UPS,
                    ladderStep = 3,
                    setIndex = set,
                    targetReps = 4,
                    completedReps = 4,
                    goodFormReps = 2,
                    judgedReps = 4,
                )
            },
        )
        val afterSloppy = TrainerCoach.evaluateCompletedSession(afterDay1.updatedProfile, sloppySession, SessionRpe.JUST_RIGHT, emptySet(), settings)
        assertEquals(4, afterSloppy.updatedProfile.goals.single().currentCapacity)

        // 3) Next session stops early at 2 reps/set -> auto-regresses down to 2 so it stays achievable!
        val failedSession = cleanSession.copy(
            id = "s3",
            exercises = (0..2).map { set ->
                ExerciseLogEntry(
                    exerciseId = "push_up",
                    goalTrack = GoalTrack.PUSH_UPS,
                    ladderStep = 3,
                    setIndex = set,
                    targetReps = 4,
                    completedReps = 2,
                    goodFormReps = 2,
                    judgedReps = 2,
                    stoppedEarly = true,
                )
            },
        )
        val afterFail = TrainerCoach.evaluateCompletedSession(afterSloppy.updatedProfile, failedSession, SessionRpe.HARD, emptySet(), settings)
        assertEquals(2, afterFail.updatedProfile.goals.single().currentCapacity)
    }

    @Test
    fun masteringKneePushUpsGraduatesUserToStandardPushUps() {
        val settings = AppSettings()
        val profile = UserProfile(
            id = "p2",
            name = "Mina",
            goals = listOf(
                PersonalGoal(
                    track = GoalTrack.PUSH_UPS,
                    targetValue = 20,
                    currentLadderStep = 2, // Knee Push-Up (graduation threshold = 12)
                    currentCapacity = 11,
                ),
            ),
        )
        val session = WorkoutSessionRecord(
            profileId = "p2",
            startedAtMs = 1_000L,
            completedAtMs = 2_000L,
            sessionTitle = "Graduation Day",
            mode = TrainerSessionMode.DAILY_PLAN,
            totalReps = 33,
            goodFormPercent = 95,
            durationMs = 400_000L,
            exercises = (0..2).map { set ->
                ExerciseLogEntry(
                    exerciseId = "knee_push_up",
                    goalTrack = GoalTrack.PUSH_UPS,
                    ladderStep = 2,
                    setIndex = set,
                    targetReps = 11,
                    completedReps = 11,
                    goodFormReps = 11,
                    judgedReps = 11,
                )
            },
        )
        val outcome = TrainerCoach.evaluateCompletedSession(profile, session, SessionRpe.JUST_RIGHT, emptySet(), settings)
        val upgraded = outcome.updatedProfile.goals.single()
        assertEquals(3, upgraded.currentLadderStep) // Promoted to full Push-Up!
        assertEquals(3, upgraded.currentCapacity) // Safe starting entry reps on harder rung!
        assertTrue(outcome.adaptationNoteEn.contains("Level up", ignoreCase = true))
    }

    @Test
    fun painReportStepsDownAndProtectsSensitiveAreaInNextDailyPlan() {
        val settings = AppSettings()
        val profile = UserProfile(
            id = "p3",
            name = "Reza",
            goals = listOf(
                PersonalGoal(track = GoalTrack.PUSH_UPS, targetValue = 30, currentLadderStep = 3, currentCapacity = 8),
            ),
        )
        val session = WorkoutSessionRecord(
            profileId = "p3",
            startedAtMs = 1_000L,
            completedAtMs = 2_000L,
            sessionTitle = "Tough Day",
            mode = TrainerSessionMode.DAILY_PLAN,
            totalReps = 16,
            goodFormPercent = 85,
            durationMs = 300_000L,
            exercises = listOf(
                ExerciseLogEntry(
                    exerciseId = "push_up",
                    goalTrack = GoalTrack.PUSH_UPS,
                    ladderStep = 3,
                    setIndex = 0,
                    targetReps = 8,
                    completedReps = 8,
                    goodFormReps = 7,
                    judgedReps = 8,
                ),
            ),
        )
        val outcome = TrainerCoach.evaluateCompletedSession(
            profile, session, SessionRpe.PAIN, setOf(PhysicalLimitation.WRIST_PAIN), settings,
        )
        // Stepped down from standard push-up (3) to knee push-up (2), and suggested adding WRIST_PAIN.
        assertEquals(2, outcome.updatedProfile.goals.single().currentLadderStep)
        assertTrue(PhysicalLimitation.WRIST_PAIN in outcome.suggestedLimitations)

        // Next daily plan sees the pain record in history and avoids wrist-loading floor push-ups!
        val painHistory = listOf(session.copy(rpe = SessionRpe.PAIN, painAreas = setOf(PhysicalLimitation.WRIST_PAIN)))
        val nextPlan = TrainerCoach.buildDailyPlan(outcome.updatedProfile, painHistory, settings, nowMs = 3_000L + 48L * 3600_000L)
        assertTrue(nextPlan.steps.none { PhysicalLimitation.WRIST_PAIN in it.exercise.contraindications })
        assertTrue(nextPlan.substitutions.isNotEmpty())
    }

    @Test
    fun deloadActivatesAfterConfiguredBreakDays() {
        val settings = AppSettings(trainerDeloadAfterDays = 7)
        val profile = UserProfile(
            id = "p4",
            name = "Nima",
            goals = listOf(PersonalGoal(track = GoalTrack.PUSH_UPS, targetValue = 50, currentLadderStep = 3, currentCapacity = 10)),
        )
        val tenDaysAgo = 1_000_000_000L
        val now = tenDaysAgo + 10L * 24L * 3600L * 1000L
        val history = listOf(
            WorkoutSessionRecord(
                profileId = "p4",
                startedAtMs = tenDaysAgo - 600_000L,
                completedAtMs = tenDaysAgo,
                sessionTitle = "Earlier",
                mode = TrainerSessionMode.DAILY_PLAN,
                totalReps = 30,
                goodFormPercent = 90,
                durationMs = 600_000L,
            ),
        )
        val plan = TrainerCoach.buildDailyPlan(profile, history, settings, nowMs = now)
        val pushStep = plan.steps.first { it.goalTrack == GoalTrack.PUSH_UPS }
        val targetReps = (pushStep.mode as PlannedStepMode.RepTarget).targetReps
        assertTrue("Expected comeback deload reps < 10, got $targetReps", targetReps < 10)
        assertTrue(plan.coachNotesEn.any { it.contains("10 days") })
    }

    @Test
    fun personalTrainerLogicCountsRealPushUpRepsAndCompletesRepTargetSet() {
        val pushEx = ExerciseCatalog.get("push_up")!!
        val squatEx = ExerciseCatalog.get("bodyweight_squat")!!
        val sec = com.activetrainer.game.motion.CircuitSection("Goal", "هدف", 0xFFC8F04B.toInt(), com.activetrainer.audio.MusicMood.POWER)
        val plan = PlannedWorkout(
            profileId = "p1",
            profileName = "Saeid",
            mode = TrainerSessionMode.DAILY_PLAN,
            titleEn = "Test Plan",
            titleFa = "تست",
            focusSummaryEn = "Push-Ups",
            focusSummaryFa = "پوش‌آپ",
            steps = listOf(
                PlannedStep(0, pushEx, sec, PlannedStepMode.RepTarget(targetReps = 3, setNumber = 1, totalSets = 2), restBeforeSeconds = 0, goalTrack = GoalTrack.PUSH_UPS, ladderStep = 3),
                PlannedStep(1, pushEx, sec, PlannedStepMode.RepTarget(targetReps = 3, setNumber = 2, totalSets = 2), restBeforeSeconds = 15, goalTrack = GoalTrack.PUSH_UPS, ladderStep = 3),
                PlannedStep(2, squatEx, sec, PlannedStepMode.RepTarget(targetReps = 2, setNumber = 1, totalSets = 1), restBeforeSeconds = 10, goalTrack = GoalTrack.SQUATS, ladderStep = 1),
            ),
        )

        val logic = PersonalTrainerLogic(plan, tolerance = 0.30f)
        assertEquals(TrainerStage.WORK, logic.stage)

        // Follow the Push-Up demo poses until Set 1 hits 3 reps and transitions to REST!
        var t = 0L
        var sawGoalHit = false
        while (logic.stepIndex == 0 && logic.stage == TrainerStage.WORK && t < 30_000L) {
            val guide = KeyCycle.guide(pushEx.move, KeyCycle.at(pushEx.move, t))
            logic.advance(33L, seen(guide))
            if (logic.consumeEvents().any { it is TrainerEvent.SET_GOAL_HIT }) sawGoalHit = true
            t += 33L
        }
        assertTrue("Set 1 should hit its 3-rep goal automatically", sawGoalHit)
        assertEquals(1, logic.stepIndex)
        assertEquals(TrainerStage.REST, logic.stage)
        assertEquals(3, logic.logs.single().completedReps)
        assertFalse(logic.logs.single().stoppedEarly)

        // Skip rest and finish Set 2 early after 1 rep -> logs stoppedEarly = true
        logic.finishCurrentStageEarly()
        assertEquals(TrainerStage.WORK, logic.stage)
        t = 0L
        while (logic.stepReps < 1 && t < 15_000L) {
            val guide = KeyCycle.guide(pushEx.move, KeyCycle.at(pushEx.move, t))
            logic.advance(33L, seen(guide))
            t += 33L
        }
        logic.finishCurrentStageEarly()
        assertEquals(2, logic.stepIndex)
        assertTrue(logic.logs[1].stoppedEarly)
        assertEquals(1, logic.logs[1].completedReps)
    }

    @Test
    fun trainerServiceBaselineAndCheckInPersistProgressEndToEnd() {
        val repo = TrainerRepository(InMemoryTrainerPersistence())
        val service = TrainerService(repo)
        val settings = AppSettings()

        val created = UserProfile(
            id = "u1",
            name = "Kaveh",
            fitnessLevel = FitnessLevel.BEGINNER,
            goals = listOf(PersonalGoal(track = GoalTrack.PUSH_UPS, targetValue = 20)),
        )
        assertNull(service.saveProfile(created, selectAfterSave = true))
        val saved = repo.activeProfile!!
        assertFalse(saved.baselineDone)

        // Simulate baseline where Kaveh achieves 0 knee push-ups -> drops safely to Incline Push-Up
        val baselineRec = WorkoutSessionRecord(
            profileId = "u1",
            startedAtMs = 1_000L,
            completedAtMs = 50_000L,
            sessionTitle = "Baseline",
            mode = TrainerSessionMode.BASELINE,
            totalReps = 0,
            goodFormPercent = null,
            durationMs = 49_000L,
            exercises = listOf(
                ExerciseLogEntry(
                    exerciseId = "knee_push_up",
                    goalTrack = GoalTrack.PUSH_UPS,
                    ladderStep = 2,
                    completedReps = 0,
                ),
            ),
        )
        val pending = service.onPersonalSessionCompleted(baselineRec, settings)
        assertNotNull(pending)
        assertTrue(repo.activeProfile!!.baselineDone)
        assertEquals(1, repo.activeProfile!!.goals.single().currentLadderStep) // Incline Push-Up!

        // Submit RPE check-in -> clears pending check-in and stores RPE on session history
        service.submitCheckIn(SessionRpe.JUST_RIGHT, emptySet(), false, settings)
        assertEquals(null, service.pendingCheckIn.value)
        assertEquals(SessionRpe.JUST_RIGHT, repo.activeSessions.value.first().rpe)
    }

    @Test
    fun `a session takes about as long as the person chose, whatever the goal`() {
        for (goal in GoalTrack.entries) for (minutes in ProfileValidator.ALLOWED_DURATIONS) {
            val person = TrainerCoach.calibrateProfile(ProfileSetup(name = "Test", age = "40", goal = goal, minutes = minutes).profile())
            val plan = TrainerCoach.buildDailyPlan(person, emptyList(), AppSettings())
            assertTrue("$goal for $minutes min takes ${plan.estimatedMinutes}", plan.estimatedMinutes in minutes - 3..minutes)
        }
    }
}
