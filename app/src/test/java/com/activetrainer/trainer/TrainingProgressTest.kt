package com.activetrainer.trainer

import com.activetrainer.game.GameKind
import com.activetrainer.game.motion.CircuitMove
import com.activetrainer.game.motion.moveKey
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The charts add the saved sessions up rightly. */
class TrainingProgressTest {
    private val zone = ZoneOffset.UTC

    /** A Wednesday. */
    private val today = LocalDate.of(2026, 12, 23)

    @After
    fun restoreEnglish() = AppLocale.set(AppLanguage.ENGLISH)

    private fun session(
        daysAgo: Long, minutes: Float = 10f, kind: GameKind? = GameKind.KNEE_CARE, before: Int? = null, after: Int? = null,
        sets: List<ExerciseLogEntry> = emptyList(), hour: Long = 12L,
    ): WorkoutSessionRecord {
        val at = today.minusDays(daysAgo).atStartOfDay(zone).toInstant().toEpochMilli() + hour * 3_600_000L
        return WorkoutSessionRecord(
            profileId = "p", startedAtMs = at, completedAtMs = at, sessionTitle = "Old name", mode = TrainerSessionMode.FREE_SESSION,
            totalReps = 0, goodFormPercent = null, durationMs = (minutes * 60_000).toLong(), painBefore = before, painAfter = after,
            gameKind = kind, exercises = sets,
        )
    }

    private fun set(id: String, reps: Int = 0, hold: Int = 0, good: Int = 0, judged: Int = 0, ms: Long = 30_000L) =
        ExerciseLogEntry(id, completedReps = reps, completedHoldSeconds = hold, goodFormReps = good, judgedReps = judged, durationMs = ms)

    @Test
    fun `weeks start on the local first day, and empty ones stay in`() {
        // Sunday to Wednesday, and the Saturday before.
        val history = listOf(session(0, 10.4f), session(0, 10.3f), session(3), session(4, 7f), session(60))
        val monday = TrainingProgress.weeks(history, 3, today, DayOfWeek.MONDAY, zone)
        assertEquals(listOf(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 14), LocalDate.of(2026, 12, 21)), monday.map { it.start })
        assertEquals("Rounded once, not per session", listOf(0, 17, 21), monday.map { it.minutes })
        assertEquals(listOf(0, 2, 2), monday.map { it.sessions })
        assertEquals("Two sessions on one day are one day", listOf(0, 2, 1), monday.map { it.days })

        val saturday = TrainingProgress.weeks(history, 2, today, DayOfWeek.SATURDAY, zone)
        assertEquals(LocalDate.of(2026, 12, 19), saturday.last().start)
        assertEquals(4, saturday.last().sessions)
    }

    @Test
    fun `pain is kept apart per kind of session, oldest first`() {
        val history = listOf(
            session(1, before = 6, after = 4), session(2, kind = GameKind.HAND_CARE, before = 3, after = 3), session(3, before = 7),
            session(4, before = 8, after = 5), session(5), session(6, before = 9, after = 9),
        )
        val trends = TrainingProgress.pain(history, 3, zone)
        assertEquals(listOf(GameKind.KNEE_CARE, GameKind.HAND_CARE), trends.map { it.kind })
        assertEquals("The last three with an answer", listOf(8, 7, 6), trends[0].points.map { it.before })
        assertEquals("Only sessions with both answers count", -2.5f, trends[0].averageChange!!, 0.001f)
        assertNull(TrainingProgress.pain(listOf(session(0, before = 4)), 3, zone).single().averageChange)
    }

    @Test
    fun `each move keeps its own best sets over the sessions`() {
        val history = listOf(
            session(1, sets = listOf(set("circuit:SQUATS", reps = 8, good = 6, judged = 8), set("circuit:SQUATS", reps = 12, good = 12, judged = 12))),
            session(2, sets = listOf(set("desk:QUAD_SET", hold = 20), set("circuit:SQUATS", reps = 15))),
            session(3, sets = listOf(set("yoga:GONE", ms = 42_000L))),
        )
        val moves = TrainingProgress.moves(history, 10, zone)
        assertEquals("The latest trained first", listOf("circuit:SQUATS", "desk:QUAD_SET", "yoga:GONE"), moves.map { it.key })
        val (squats, quad, gone) = moves
        assertEquals(listOf(15, 12), squats.points.map { it.best })
        assertEquals(90, squats.last.formPercent)
        assertEquals(15, squats.best)
        assertEquals(MoveMeasure.HOLD_SECONDS to 20, quad.measure to quad.last.best)
        assertEquals(MoveMeasure.TIME_SECONDS to 42, gone.measure to gone.last.best)
        assertEquals("A move this version no longer has still has a name", "gone", gone.title)
        assertEquals(1, TrainingProgress.moves(history, 1, zone).first().points.size)
    }

    @Test
    fun `the personal trainer's sets join the same move's history`() {
        val catalog = requireNotNull(ExerciseCatalog.get("push_up"))
        val history = listOf(session(1, sets = listOf(set("push_up", reps = 5))), session(2, sets = listOf(set(catalog.move.moveKey, reps = 4))))
        assertEquals(listOf(4, 5), TrainingProgress.moves(history, 10, zone).single().points.map { it.best })
    }

    @Test
    fun `a session is named in today's language`() {
        AppLocale.set(AppLanguage.PERSIAN)
        assertEquals(GameKind.KNEE_CARE.title, session(0).title)
        assertEquals("Old name", session(0, kind = null).title)
    }

    @Test
    fun `search forgives one slip in a word`() {
        val name = "Single-Leg Bridge"
        for (q in listOf("", "bridge", "BRI", "brigde", "brdge", "briidge", "vridge", "leg bridge", "singel")) assertTrue(q, ForgivingSearch.matches(name, q))
        for (q in listOf("plank", "brxxge", "bridge squat", "xy")) assertFalse(q, ForgivingSearch.matches(name, q))
        assertTrue("Arabic letters", ForgivingSearch.matches("کشش پروانه‌ای", "كشش"))
        assertTrue(ForgivingSearch.matches("کشش پروانه‌ای", "پروانع"))
    }
}
