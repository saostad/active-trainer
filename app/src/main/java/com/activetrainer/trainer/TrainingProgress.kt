package com.activetrainer.trainer

import com.activetrainer.game.GameKind
import com.activetrainer.game.motion.MoveKeys
import com.activetrainer.game.motion.moveKey
import com.activetrainer.i18n.AppLocale
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** One calendar week of training. */
internal data class WeekTotals(val start: LocalDate, val minutes: Int, val sessions: Int, val days: Int)

/** How much it hurt before and after one therapy session; one of the two can be missing. */
internal data class PainPoint(val sessionId: String, val date: LocalDate, val before: Int?, val after: Int?)

/** The pain answers of one kind of therapy session, oldest first. */
internal data class PainTrend(val kind: GameKind, val points: List<PainPoint>) {
    /** How much a session changes the pain on average (negative = less pain), or null without a before and an after. */
    val averageChange: Float?
        get() = points.mapNotNull { p -> if (p.before != null && p.after != null) p.after - p.before else null }
            .takeIf { it.isNotEmpty() }?.average()?.toFloat()
}

/** What a move is measured in. */
internal enum class MoveMeasure { REPS, HOLD_SECONDS, TIME_SECONDS }

/** The best set of a move in one session. */
internal data class MovePoint(val date: LocalDate, val best: Int, val formPercent: Int?)

/** Everything one move was trained, oldest first. */
internal data class MoveHistory(val key: String, val measure: MoveMeasure, val points: List<MovePoint>) {
    val title: String get() = MoveKeys.title(key) ?: key.substringAfter(':').lowercase().replace('_', ' ')
    val last: MovePoint get() = points.last()
    val best: Int get() = points.maxOf { it.best }
}

/** Turns the saved sessions into what the progress charts show. */
internal object TrainingProgress {
    fun firstDayOfWeek(): DayOfWeek =
        if (AppLocale.isPersian) DayOfWeek.SATURDAY else WeekFields.of(Locale.getDefault()).firstDayOfWeek

    /** The last [count] weeks up to today, oldest first, with the empty ones in between. */
    fun weeks(
        history: List<WorkoutSessionRecord>,
        count: Int,
        today: LocalDate,
        firstDay: DayOfWeek,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<WeekTotals> {
        val thisWeek = today.with(TemporalAdjusters.previousOrSame(firstDay))
        val byWeek = history.groupBy { it.date(zone).with(TemporalAdjusters.previousOrSame(firstDay)) }
        return (count - 1 downTo 0).map { back ->
            val start = thisWeek.minusWeeks(back.toLong())
            val sessions = byWeek[start].orEmpty()
            WeekTotals(
                start = start,
                minutes = (sessions.sumOf { it.durationMs } / 60_000f).roundToInt(),
                sessions = sessions.size,
                days = sessions.distinctBy { it.date(zone) }.size,
            )
        }
    }

    /** One trend per kind of therapy session that has an answer, the latest trained first, with its last [count] sessions. */
    fun pain(history: List<WorkoutSessionRecord>, count: Int, zone: ZoneId = ZoneId.systemDefault()): List<PainTrend> =
        history.filter { it.painBefore != null || it.painAfter != null }
            .sortedByDescending { it.completedAtMs }
            .groupBy { it.gameKind }
            .mapNotNull { (kind, sessions) ->
                kind?.let {
                    PainTrend(it, sessions.take(count).asReversed().map { s -> PainPoint(s.id, s.date(zone), s.painBefore, s.painAfter) })
                }
            }

    /** Every move that was trained, the latest first, each with the best set of its last [count] sessions. */
    fun moves(history: List<WorkoutSessionRecord>, count: Int, zone: ZoneId = ZoneId.systemDefault()): List<MoveHistory> {
        val sets = history.sortedByDescending { it.completedAtMs }
            .flatMap { session -> session.exercises.map { session to it } }
            .groupBy({ (_, set) -> keyOf(set) })
        return sets.map { (key, all) ->
            val logged = all.map { it.second }
            val measure = when {
                logged.any { it.completedReps > 0 } -> MoveMeasure.REPS
                logged.any { it.completedHoldSeconds > 0 } -> MoveMeasure.HOLD_SECONDS
                else -> MoveMeasure.TIME_SECONDS
            }
            val points = all.groupBy({ it.first }, { it.second }).entries.take(count).map { (session, own) ->
                val judged = own.sumOf { it.judgedReps }
                MovePoint(
                    date = session.date(zone),
                    best = own.maxOf { set -> set.valueIn(measure) },
                    formPercent = if (judged > 0) (own.sumOf { it.goodFormReps } * 100f / judged).roundToInt().coerceIn(0, 100) else null,
                )
            }
            MoveHistory(key, measure, points.asReversed())
        }
    }

    /** The plans of the personal trainer name moves by catalogue id; they share the history of the same move elsewhere. */
    private fun keyOf(set: ExerciseLogEntry): String = ExerciseCatalog.get(set.exerciseId)?.move?.moveKey ?: set.exerciseId

    private fun ExerciseLogEntry.valueIn(measure: MoveMeasure): Int = when (measure) {
        MoveMeasure.REPS -> completedReps
        MoveMeasure.HOLD_SECONDS -> completedHoldSeconds
        MoveMeasure.TIME_SECONDS -> (durationMs / 1000f).roundToInt()
    }

    private fun WorkoutSessionRecord.date(zone: ZoneId): LocalDate = Instant.ofEpochMilli(completedAtMs).atZone(zone).toLocalDate()
}

/** Search that forgives one wrong, missing, extra or swapped letter in each word. */
internal object ForgivingSearch {
    fun matches(text: String, query: String): Boolean {
        val wanted = words(query)
        if (wanted.isEmpty()) return true
        val present = words(text)
        return wanted.all { w -> present.any { it.contains(w) || (w.length >= MIN_FUZZY && nearPrefix(it, w)) } }
    }

    private fun words(text: String): List<String> =
        text.lowercase().replace('ي', 'ی').replace('ك', 'ک').replace('‌', ' ')
            .split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    /** Whether [query] is within one slip of a beginning of [word], so it matches while it is still being typed. */
    private fun nearPrefix(word: String, query: String): Boolean =
        (query.length - 1..query.length + 1).any { n -> n in 1..word.length && oneSlip(word.substring(0, n), query) }

    private fun oneSlip(a: String, b: String): Boolean {
        if (a == b) return true
        if (abs(a.length - b.length) > 1) return false
        val start = a.commonPrefixWith(b).length
        val restA = a.substring(start)
        val restB = b.substring(start)
        if (restA.length != restB.length) {
            return if (restA.length > restB.length) restA.drop(1) == restB else restB.drop(1) == restA
        }
        if (restA.drop(1) == restB.drop(1)) return true
        return restA.length >= 2 && restA[0] == restB[1] && restA[1] == restB[0] && restA.drop(2) == restB.drop(2)
    }

    /** Shorter words must match exactly: one slip in two letters is another word. */
    private const val MIN_FUZZY = 3
}
