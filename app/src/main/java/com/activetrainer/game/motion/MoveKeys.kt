package com.activetrainer.game.motion

import com.activetrainer.trainer.ExerciseLogEntry

/** A move's library and name, such as `desk:QUAD_SET`: how the coach's lines and the training history name it. */
internal val DeskExercise.moveKey: String get() = "desk:$name"
internal val CircuitMove.moveKey: String get() = "circuit:$name"
internal val MorningExercise.moveKey: String get() = "morning:$name"
internal val YogaPose.moveKey: String get() = "yoga:$name"

internal object MoveKeys {
    /** The move's name on the screen, or null when this version no longer has it. */
    fun title(key: String): String? {
        val name = key.substringAfter(':')
        return when (key.substringBefore(':')) {
            "desk" -> DeskExercise.entries.firstOrNull { it.name == name }?.title
            "circuit" -> CircuitMove.entries.firstOrNull { it.name == name }?.title
            "morning" -> MorningExercise.entries.firstOrNull { it.name == name }?.title
            "yoga" -> YogaPose.entries.firstOrNull { it.name == name }?.title
            else -> null
        }
    }
}

/** Keeps what each person did in each move of a session, for the training history. */
internal class StepLog(people: Int) {
    private val done = List(people.coerceAtLeast(1)) { mutableListOf<ExerciseLogEntry>() }
    private val rounds = HashMap<String, Int>()

    /** What one person did in the move that just ended, or that is still running. */
    class Result(val reps: Int, val heldSeconds: Int, val goodReps: Int, val judgedReps: Int)

    fun finish(moveKey: String, durationMs: Long, results: (slot: Int) -> Result) {
        val round = rounds[moveKey] ?: 0
        rounds[moveKey] = round + 1
        done.forEachIndexed { slot, entries -> entries += entry(moveKey, round, durationMs, results(slot), early = false) }
    }

    /** The finished moves of [slot], and the [running] one if they stopped partway through it. */
    fun entries(slot: Int, moveKey: String, runningMs: Long, running: Result?): List<ExerciseLogEntry> {
        val finished = done.getOrNull(slot) ?: return emptyList()
        if (running == null || runningMs < MIN_LOGGED_MS) return finished.toList()
        return finished + entry(moveKey, rounds[moveKey] ?: 0, runningMs, running, early = true)
    }

    private fun entry(moveKey: String, round: Int, durationMs: Long, r: Result, early: Boolean) = ExerciseLogEntry(
        exerciseId = moveKey, setIndex = round, completedReps = r.reps, completedHoldSeconds = r.heldSeconds,
        goodFormReps = r.goodReps, judgedReps = r.judgedReps, durationMs = durationMs, stoppedEarly = early,
    )

    private companion object {
        /** A move barely begun is not worth a line in the history. */
        const val MIN_LOGGED_MS = 3_000L
    }
}
