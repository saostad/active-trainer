package com.activetrainer.game.motion

import com.activetrainer.settings.AppSettings

/** How much the coach says, read from Settings. */
internal data class SpokenCoachConfig(
    /** The voice is on and can be heard. Without it no time is set aside for explanations. */
    val enabled: Boolean,
    /** How many sessions explain a move in full before the coach only names it; 0 never explains. */
    val fullExplanations: Int,
    val corrections: Boolean,
    /** The least time between two corrections. */
    val correctionGapMs: Long,
    /** The most often one mistake is mentioned within a move; 0 for as often as it is made. */
    val correctionRepeats: Int,
    /** A mistake is mentioned after this many wrong reps in a row, or this long in a held move. */
    val correctionReps: Int,
    val correctionHoldMs: Long,
    val praiseReps: Int,
    val praiseHoldMs: Long,
    /** How often the coach repeats how to get into view, and how long nobody may be seen before saying so. */
    val waitRepeatMs: Long,
    val unseenMs: Long,
    val captions: Boolean,
    val soundOn: Boolean,
    /** The picture is mirrored, so the person's left is on its left. */
    val mirrored: Boolean,
    /** How long the clock of one move may wait, all told, for mistakes to be put right; 0 never waits. */
    val fixWaitMs: Long,
) {
    companion object {
        fun from(s: AppSettings): SpokenCoachConfig {
            val heard = s.voiceCoachOn && s.voiceVolumePercent > 0f
            return SpokenCoachConfig(
                enabled = heard,
                fullExplanations = s.coachFullExplanations,
                corrections = s.spokenCorrections,
                correctionGapMs = s.correctionGapSeconds * 1000L,
                correctionRepeats = s.correctionRepeats,
                correctionReps = s.correctionReps,
                correctionHoldMs = (s.correctionHoldSeconds * 1000f).toLong(),
                praiseReps = s.praiseReps,
                praiseHoldMs = s.praiseHoldSeconds * 1000L,
                waitRepeatMs = s.coachWaitRepeatSeconds * 1000L,
                unseenMs = s.playerLossToleranceMs,
                captions = s.handCoachCaptions || !heard,
                soundOn = s.soundOn,
                mirrored = s.mirrorView,
                fixWaitMs = if (heard && s.strictCoach && s.spokenCorrections) s.fixWaitSeconds * 1000L else 0L,
            )
        }
    }
}

/** Remembers which moves the person already had explained in full, by family of moves. */
interface CoachMemory {
    fun timesExplained(family: String): Int
    fun markExplained(family: String)

    /** Remembers for as long as the app runs. */
    class Session : CoachMemory {
        private val times = HashMap<String, Int>()
        override fun timesExplained(family: String): Int = times[family] ?: 0
        override fun markExplained(family: String) {
            times[family] = timesExplained(family) + 1
        }
    }
}
