package com.activetrainer.trainer

import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainerProfileAndCatalogTest {
    @After
    fun restoreLocale() {
        AppLocale.set(AppLanguage.ENGLISH)
    }

    @Test
    fun profileValidatorRejectsInvalidInputsAndAcceptsValidProfile() {
        val valid = UserProfile(
            name = "Saeid",
            birthYear = 1990,
            sex = BiologicalSex.MALE,
            heightCm = 178,
            weightKg = 76f,
            fitnessLevel = FitnessLevel.BEGINNER,
            limitations = setOf(PhysicalLimitation.KNEE_PAIN),
            goals = listOf(PersonalGoal(track = GoalTrack.PUSH_UPS, targetValue = 20)),
            preferredMinutes = 15,
            daysPerWeek = 4,
        )
        assertNull(ProfileValidator.validate(valid, currentYear = 2026))

        assertNotNull(ProfileValidator.validate(valid.copy(name = "   "), 2026))
        assertNotNull(ProfileValidator.validate(valid.copy(birthYear = 1800), 2026))
        assertNotNull(ProfileValidator.validate(valid.copy(birthYear = 2025), 2026))
        assertNotNull(ProfileValidator.validate(valid.copy(heightCm = 40), 2026))
        assertNotNull(ProfileValidator.validate(valid.copy(weightKg = 5f), 2026))
        assertNotNull(ProfileValidator.validate(valid.copy(goals = emptyList()), 2026))
        assertNotNull(ProfileValidator.validate(valid.copy(preferredMinutes = 7), 2026))
        assertNotNull(ProfileValidator.validate(valid.copy(daysPerWeek = 9), 2026))
        assertNotNull(
            ProfileValidator.validate(
                valid.copy(goals = listOf(PersonalGoal(track = GoalTrack.PUSH_UPS, targetValue = 999))),
                2026,
            ),
        )
    }

    @Test
    fun repositoryIsolatesMultipleProfilesAndTheirSessionHistories() {
        var now = 1_000L
        val repo = TrainerRepository(InMemoryTrainerPersistence(), clock = { now })

        val p1 = UserProfile(id = "u1", name = "Saeid", goals = listOf(PersonalGoal(track = GoalTrack.PUSH_UPS, targetValue = 20)))
        val p2 = UserProfile(id = "u2", name = "Sara", goals = listOf(PersonalGoal(track = GoalTrack.SQUATS, targetValue = 50)))

        assertNull(repo.saveProfile(p1, selectAfterSave = true))
        now += 100L
        assertNull(repo.saveProfile(p2, selectAfterSave = false))
        assertEquals(2, repo.profiles.value.size)
        assertEquals("u1", repo.activeProfile?.id)

        assertTrue(
            repo.recordSession(
                WorkoutSessionRecord(
                    id = "s1",
                    profileId = "u1",
                    startedAtMs = 100L,
                    completedAtMs = 200L,
                    sessionTitle = "Plan 1",
                    mode = TrainerSessionMode.DAILY_PLAN,
                    totalReps = 12,
                    goodFormPercent = 90,
                    durationMs = 60_000L,
                ),
            ),
        )
        assertEquals(1, repo.activeSessions.value.size)

        // Switching to Sara loads Sara's empty history, never Saeid's.
        assertTrue(repo.selectProfile("u2"))
        assertEquals("u2", repo.activeProfile?.id)
        assertTrue(repo.activeSessions.value.isEmpty())

        // Deleting Sara returns to profile chooser and keeps Saeid intact.
        assertTrue(repo.deleteProfile("u2"))
        assertEquals(ProfileSessionState.Choosing, repo.sessionState.value)
        assertEquals(1, repo.profiles.value.size)
        assertEquals(1, repo.sessionsFor("u1").size)
    }

    @Test
    fun enumSetCodecRoundTripsAndReportsUnknownTokens() {
        val original = setOf(PhysicalLimitation.KNEE_PAIN, PhysicalLimitation.NO_FLOOR, PhysicalLimitation.WRIST_PAIN)
        val encoded = EnumSetCodec.encode(original)
        val decoded = EnumSetCodec.decode<PhysicalLimitation>(encoded)
        assertEquals(original, decoded)

        val unknown = mutableListOf<String>()
        val partial = EnumSetCodec.decode<PhysicalLimitation>("KNEE_PAIN,FUTURE_LIMIT,WRIST_PAIN") { unknown += it }
        assertEquals(setOf(PhysicalLimitation.KNEE_PAIN, PhysicalLimitation.WRIST_PAIN), partial)
        assertEquals(listOf("FUTURE_LIMIT"), unknown)
    }

    @Test
    fun catalogProgressionsAndSafetySubstitutionsAlwaysYieldSafeExercises() {
        val pushLadder = ExerciseCatalog.ladder(GoalTrack.PUSH_UPS)
        assertEquals(listOf("wall_push_up", "incline_push_up", "knee_push_up", "push_up"), pushLadder.map { it.id })

        val squatLadder = ExerciseCatalog.ladder(GoalTrack.SQUATS)
        assertEquals(listOf("half_squat", "bodyweight_squat", "squat_calf_raise", "squat_knee_to_elbow"), squatLadder.map { it.id })

        val plankLadder = ExerciseCatalog.ladder(GoalTrack.PLANK)
        assertEquals(listOf("knee_plank", "core_plank", "plank_toe_in_out"), plankLadder.map { it.id })

        // Every single exercise in the catalog must resolve to a safe move under every possible limitation set.
        // Specifically verify Knee Pain on Plank climbs safely to Forearm Plank (no knee contact) rather than dropping off-ladder.
        val plankForKneePain = ExerciseCatalog.resolveLadderExercise(GoalTrack.PLANK, 0, setOf(PhysicalLimitation.KNEE_PAIN))
        assertNotNull(plankForKneePain)
        assertEquals("core_plank", plankForKneePain!!.first.id)

        val testSets = listOf(
            setOf(PhysicalLimitation.KNEE_PAIN),
            setOf(PhysicalLimitation.LOWER_BACK_PAIN),
            setOf(PhysicalLimitation.NO_FLOOR),
            setOf(PhysicalLimitation.WRIST_PAIN, PhysicalLimitation.SHOULDER_PAIN),
            PhysicalLimitation.entries.toSet(),
        )
        for (limits in testSets) {
            for (ex in ExerciseCatalog.all) {
                val (resolved, sub) = ExerciseCatalog.resolveSafe(ex, limits)
                assertTrue("${ex.id} under $limits resolved to unsafe ${resolved.id}", resolved.isSafeFor(limits))
                if (ex.isSafeFor(limits)) {
                    assertNull(sub)
                    assertEquals(ex.id, resolved.id)
                } else {
                    assertNotNull("Expected transparent substitution for ${ex.id} under $limits", sub)
                    assertFalse(sub!!.reasons.isEmpty())
                }
            }
        }
    }
}
