package com.activetrainer.game.motion

import com.activetrainer.settings.AppSettings

/** One full cycle of a move's demonstration, sampled at any moment, whichever session it belongs to. */
internal class DemoReel(val name: String, val durationMs: Long, val at: (Long) -> MoveDemo) {
    companion object {
        /** The moves of one library ("workout", "relief", "circuit" or "yoga"), or of all of them. */
        fun of(library: String = ""): List<DemoReel> = all.filter { library.isEmpty() || it.name.startsWith("$library.", ignoreCase = true) }

        fun lengthOf(move: MorningExercise, holdMs: Long): Long = 2 * (move.tempoMs + if (move.demoClip == null) holdMs else 0)

        fun lengthOf(move: DeskExercise, handHoldMs: Long): Long =
            HandDemos.of(move, handHoldMs)?.cycleMs ?: (2 * move.tempoMs + DemoCycle.POSE_HOLD_MS + move.demoHoldMs)

        val all: List<DemoReel> by lazy {
            val settings = AppSettings()
            val hold = settings.workoutDemoHoldMs.toLong()
            val handHold = (settings.handCoachHoldSeconds * 1000).toLong()
            val still = (settings.yogaTrainerHoldSeconds * 1000).toLong()
            MorningExercise.entries.map { m ->
                DemoReel("workout.${m.name}", lengthOf(m, hold)) { m.demoAt(it, hold) }
            } + DeskExercise.entries.map { m ->
                DemoReel("relief.${m.name}", lengthOf(m, handHold)) { m.demoAt(it, handHold) }
            } + CircuitMove.entries.map { m ->
                DemoReel("circuit.${m.name}", if (m.keys.size == 1) still else m.cycleMs) { m.demoAt(it) }
            } + YogaPose.entries.map { m -> DemoReel("yoga.${m.name}", still) { m.demo() } }
        }
    }
}
