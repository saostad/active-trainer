package com.activetrainer.trainer

import com.activetrainer.audio.VoiceCue
import com.activetrainer.game.GameKind
import com.activetrainer.settings.AppSettings
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The programme for a heart patient stays gentle, builds up slowly and stops at the first sign from the heart. */
class HeartPlanTest {
    private val settings = AppSettings()
    private val now = Instant.parse("2026-12-15T09:00:00Z").toEpochMilli()
    private val month = YearMonth.from(Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()))
    private val day = 86_400_000L
    private val patient = UserProfile(
        id = "p", name = "Test", limitations = setOf(PhysicalLimitation.HEART), preferredMinutes = 20,
        heartSurgery = month.minusMonths(6), doctorApproved = true,
    )
    private val arms = setOf("arms_open", "open_arms", "cross_reach", "knees_to_hands", "wall_push_up")

    private fun plan(profile: UserProfile = patient, history: List<WorkoutSessionRecord> = emptyList()) =
        TrainerCoach.buildDailyPlan(profile, history, settings, nowMs = now)

    private fun work(plan: PlannedWorkout) = plan.steps.maxOf { (it.mode as PlannedStepMode.TimedWork).workSeconds.takeIf { _ -> it.restBeforeSeconds > 0 } ?: 0 }

    private fun session(id: String, daysAgo: Int = 0, minutes: Int = 20, rpe: SessionRpe? = null) = WorkoutSessionRecord(
        id = id, profileId = "p", startedAtMs = 0L, completedAtMs = now - daysAgo * day, sessionTitle = "", mode = TrainerSessionMode.DAILY_PLAN,
        totalReps = 0, goodFormPercent = null, durationMs = minutes * 60_000L, rpe = rpe, provenance = PlanProvenance(engineId = HeartPlan.ENGINE),
    )

    private fun after(level: Int, rpe: SessionRpe?, pain: Set<PhysicalLimitation> = emptySet(), minutes: Int = 20, history: List<WorkoutSessionRecord> = emptyList()) =
        TrainerCoach.evaluateCompletedSession(patient.copy(heartLevel = level), session("now", minutes = minutes), rpe, pain, settings, now, history).updatedProfile

    @Test
    fun `whatever else is wrong, every session only has gentle standing moves and lasts as long as asked`() {
        val others = PhysicalLimitation.entries - PhysicalLimitation.HEART
        for (bits in 0 until (1 shl others.size)) for (minutes in ProfileValidator.ALLOWED_DURATIONS) for (level in listOf(1, 3, 99)) {
            val limits = others.filterIndexedTo(HashSet()) { i, _ -> bits shr i and 1 == 1 } + PhysicalLimitation.HEART
            val plan = plan(patient.copy(limitations = limits, preferredMinutes = minutes, heartLevel = level))
            for (step in plan.steps) {
                assertTrue("${step.exercise.id} for $limits", step.exercise.id in ExerciseCatalog.heartSafe && step.exercise.isSafeFor(limits))
                assertFalse(step.exercise.isFloor || step.exercise.isJumping)
                assertTrue((step.mode as PlannedStepMode.TimedWork).workSeconds <= settings.heartMaxWorkSeconds)
            }
            assertEquals("$limits", minutes * 60f, plan.steps.sumOf { it.estimatedSeconds }.toFloat(), 75f)
        }
    }

    @Test
    fun `it warms up and cools down for as long as the settings say`() {
        val steps = plan().steps
        val parts = steps.groupBy { it.section.title }.mapValues { (_, s) -> s.sumOf { it.estimatedSeconds } }
        assertEquals(listOf("Warm-Up", "Heart Work", "Cool-Down"), steps.map { it.section.title }.distinct())
        assertEquals(360, parts["Warm-Up"])
        assertEquals(300, parts["Cool-Down"])
    }

    @Test
    fun `arm moves wait for the breastbone, also when nobody said when the surgery was`() {
        for (surgery in listOf(month, month.minusMonths(2), null)) {
            val plan = plan(patient.copy(heartSurgery = surgery, heartLevel = 5))
            assertTrue("$surgery", plan.steps.none { it.exercise.id in arms })
        }
        assertTrue(plan(patient.copy(heartSurgery = month.minusMonths(3), heartLevel = 5)).steps.any { it.exercise.id in arms })
    }

    @Test
    fun `it builds up with comfortable sessions and never past the longest effort`() {
        assertEquals(30, work(plan()))
        assertEquals(40, work(plan(patient.copy(heartLevel = 2))))
        assertEquals(90, work(plan(patient.copy(heartLevel = 50))))
        assertEquals("Once is not enough", 1, after(1, SessionRpe.JUST_RIGHT).heartLevel)
        assertEquals(2, after(1, SessionRpe.JUST_RIGHT, history = listOf(session("a", 1, rpe = SessionRpe.JUST_RIGHT))).heartLevel)
        assertEquals(2, after(1, SessionRpe.TOO_EASY).heartLevel)
        assertEquals("Half a session says nothing", 1, after(1, SessionRpe.TOO_EASY, minutes = 10).heartLevel)
        assertEquals("Without an answer nothing changes", 3, after(3, null).heartLevel)
        assertEquals(7, after(7, SessionRpe.TOO_EASY).heartLevel)
    }

    @Test
    fun `a hard session makes the next one gentler, and so do days away`() {
        assertEquals(2, after(3, SessionRpe.HARD).heartLevel)
        assertEquals(1, after(1, SessionRpe.PAIN).heartLevel)
        val back = plan(patient.copy(heartLevel = 5), listOf(session("a", daysAgo = 2 * settings.trainerDeloadAfterDays)))
        assertEquals(HeartPlan.workSeconds(3, settings), work(back))
    }

    @Test
    fun `a sign from the heart ends the programme until a doctor allows it again`() {
        val next = after(4, SessionRpe.PAIN, setOf(PhysicalLimitation.HEART))
        assertTrue(next.needsDoctor)
        assertEquals(1, next.heartLevel)
        assertFalse("A sore knee does not", after(4, SessionRpe.PAIN, setOf(PhysicalLimitation.KNEE_PAIN)).needsDoctor)
    }

    @Test
    fun `nobody with a heart condition is tested to the limit`() {
        assertThrows(IllegalArgumentException::class.java) { TrainerCoach.buildBaselinePlan(patient, settings, now) }
    }

    @Test
    fun `the coach asks about talking, reminds of breathing, and explains the cool-down once`() {
        val steps = plan().steps
        val said = steps.indices.map { HeartPlan.opener(steps, it) }
        assertNull(said.first())
        assertEquals(listOf(VoiceCue.HEART_TALK, VoiceCue.HEART_BREATHE), said.filterNotNull().take(2))
        val coolDown = steps.indexOfFirst { it.section.title == "Cool-Down" }
        assertEquals(VoiceCue.HEART_COOL_DOWN, said[coolDown])
        assertEquals(1, said.count { it == VoiceCue.HEART_COOL_DOWN })
        assertTrue("The easy steps are left in peace", steps.indices.none { steps[it].restBeforeSeconds == 0 && it != coolDown && said[it] != null })
    }

    @Test
    fun `other sessions are left out when they do not suit someone`() {
        fun of(vararg limits: PhysicalLimitation, change: (UserProfile) -> UserProfile = { it }) =
            SuitableSessions.of(change(patient.copy(limitations = limits.toSet())), settings, month)
        assertEquals(GameKind.entries, of())
        assertEquals(listOf(GameKind.DESK_RELIEF, GameKind.HAND_CARE, GameKind.BARBER_HANDS).toSet(), of(PhysicalLimitation.HEART).toSet())
        assertEquals(setOf(GameKind.HAND_CARE, GameKind.BARBER_HANDS), of(PhysicalLimitation.HEART) { it.copy(doctorApproved = false) }.toSet())
        assertEquals(setOf(GameKind.HAND_CARE, GameKind.BARBER_HANDS), of(PhysicalLimitation.HEART) { it.copy(heartSurgery = null) }.toSet())
        val standing = of(PhysicalLimitation.NO_FLOOR)
        assertTrue(GameKind.KNEE_CARE !in standing && GameKind.HEART_HEALTH in standing)
        val steady = of(PhysicalLimitation.POOR_BALANCE)
        assertTrue(GameKind.YOGA_FLOW !in steady && GameKind.KNEE_CARE in steady)
    }
}
