package com.activetrainer.trainer

import com.activetrainer.game.GameKind
import com.activetrainer.game.motion.StepLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Free sessions are kept with their moves and pain, and the coach remembers whom it told what. */
class TherapyLogTest {
    private val storage = InMemoryTrainerPersistence()
    private val service = TrainerService(TrainerRepository(storage))

    private fun signIn(name: String): UserProfile {
        assertNull(service.saveProfile(UserProfile(id = name, name = name)))
        service.repository.selectProfile(name)
        return requireNotNull(service.repository.activeProfile)
    }

    private fun squats(good: Int, judged: Int) = ExerciseLogEntry("circuit:SQUATS", completedReps = judged, goodFormReps = good, judgedReps = judged)

    @Test
    fun `a therapy session keeps its moves, its form and the pain around it`() {
        signIn("Ali")
        val saved = requireNotNull(
            service.recordFreeSession(GameKind.KNEE_CARE, 0L, 600_000L, 20, listOf(squats(3, 4), squats(5, 8)), painBefore = 6),
        )
        assertTrue(service.recordPainAfter(saved, 3))
        val kept = service.repository.activeSessions.value.single()
        assertEquals(6 to 3, kept.painBefore to kept.painAfter)
        assertEquals(GameKind.KNEE_CARE, kept.gameKind)
        assertEquals(67, kept.goodFormPercent)
        assertEquals(2, kept.exercises.size)
    }

    @Test
    fun `nothing is kept for guests or for a session barely begun`() {
        assertNull(service.recordFreeSession(GameKind.KNEE_CARE, 0L, 600_000L))
        signIn("Ali")
        assertNull(service.recordFreeSession(GameKind.KNEE_CARE, 0L, 4_000L))
    }

    @Test
    fun `pain outside the scale is refused`() {
        signIn("Ali")
        assertThrows(IllegalArgumentException::class.java) { service.recordFreeSession(GameKind.KNEE_CARE, 0L, 600_000L, painBefore = 11) }
        val saved = requireNotNull(service.recordFreeSession(GameKind.KNEE_CARE, 0L, 600_000L))
        assertThrows(IllegalArgumentException::class.java) { service.recordPainAfter(saved, -1) }
    }

    @Test
    fun `what was explained is remembered per person and across restarts`() {
        signIn("Ali")
        repeat(2) { service.coachMemory.markExplained("squat") }
        signIn("Sara")
        assertEquals(0, service.coachMemory.timesExplained("squat"))
        val restarted = TrainerService(TrainerRepository(storage))
        restarted.repository.selectProfile("Ali")
        assertEquals(2, restarted.coachMemory.timesExplained("squat"))
    }

    @Test
    fun `an older database gets every new column once`() {
        val run = mutableListOf<String>()
        TrainerSchema.upgrade(1, 2) { run += it }
        for (name in listOf("pain_before", "pain_after", "game_kind", "coach_explained")) assertEquals(name, 1, run.count { name in it })
        run.clear()
        TrainerSchema.upgrade(2, 2) { run += it }
        assertTrue(run.isEmpty())
        TrainerSchema.upgrade(2, 3) { run += it }
        for (name in listOf("photo", "style", "heart_surgery", "doctor_approved", "heart_level", "emergency_phone")) assertEquals(name, 1, run.count { " $name " in it })
        assertEquals("Nothing from before comes again", 6, run.size)
    }

    @Test
    fun `each move of a session is logged for each person, the unfinished one too`() {
        val log = StepLog(people = 2)
        log.finish("desk:QUAD_SET", 30_000L) { slot -> StepLog.Result(10 + slot, 0, 8, 10) }
        log.finish("desk:QUAD_SET", 30_000L) { slot -> StepLog.Result(12 + slot, 0, 12, 12) }
        val second = log.entries(1, "desk:LEG_RAISE", 5_000L, StepLog.Result(2, 0, 0, 0))
        assertEquals(listOf(11, 13, 2), second.map { it.completedReps })
        assertEquals("Rounds of one move are counted", listOf(0, 1, 0), second.map { it.setIndex })
        assertEquals(listOf(false, false, true), second.map { it.stoppedEarly })
        assertEquals("Barely begun", 2, log.entries(0, "desk:LEG_RAISE", 1_000L, StepLog.Result(1, 0, 0, 0)).size)
    }
}
