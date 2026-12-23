package com.activetrainer.game.motion

import com.activetrainer.audio.HandCoachLine
import com.activetrainer.audio.HandCoachLine.*
import com.activetrainer.i18n.AppLanguage

/** What the coach says for one hand move. */
internal class HandCoachScript(
    /** What the move is for, then how to do it, in order; their cues move the demonstration along. */
    val explain: List<HandCoachLine>,
    /** The word spoken as the hands set off for each stop of the demonstration. */
    val beats: Map<Int, HandCoachLine>,
    /** Encouragement and adjustments, each said once while the person works. */
    val tips: List<HandCoachLine>,
    /** Beats the person cannot do without, such as changing arms: always said, and never talked over. */
    val always: Set<HandCoachLine> = emptySet(),
    /** Stops in one round of the move, when the demonstration goes through more than one. */
    val roundStops: Int? = null,
)

internal object HandCoachScripts {
    fun of(exercise: DeskExercise): HandCoachScript? = when (exercise) {
        DeskExercise.SPIDER_FINGER_PRESS -> HandCoachScript(
            listOf(SPIDER_WHY, SPIDER_START, SPIDER_MOVE, SPIDER_FEEL),
            mapOf(0 to SPIDER_OUT, 1 to SPIDER_IN),
            listOf(SPIDER_TIP_FEEL, SPIDER_TIP_WARM, SPIDER_TIP_PACE, SPIDER_TIP_PAIN),
        )
        DeskExercise.HOOK_FIST_GLIDE -> HandCoachScript(
            listOf(GLIDE_WHY, GLIDE_START, GLIDE_MOVE),
            mapOf(0 to GLIDE_HOOK, 1 to GLIDE_FIST),
            listOf(GLIDE_TIP_SLOW, GLIDE_TIP_LIGHT, GLIDE_TIP_RANGE, GLIDE_TIP_ARMS),
        )
        DeskExercise.TABLE_HOOK_PRESS -> HandCoachScript(
            listOf(TABLE_WHY, TABLE_START, TABLE_MOVE, TABLE_BACK),
            mapOf(0 to TABLE_FLAT, 1 to TABLE_PRESS),
            listOf(TABLE_TIP_FEEL, TABLE_TIP_COMFORT, TABLE_TIP_THUMB, TABLE_TIP_LAP),
        )
        DeskExercise.HOOK_GRIP_PULL -> HandCoachScript(
            listOf(GRIP_WHY, GRIP_START, GRIP_MOVE, GRIP_SWAP),
            mapOf(0 to GRIP_SWITCH, 1 to GRIP_PULL, 2 to GRIP_SWITCH, 3 to GRIP_PULL),
            listOf(GRIP_TIP_EFFORT, GRIP_TIP_BREATHE, GRIP_TIP_ADJUST),
        )
        DeskExercise.SPREAD_AND_CLASP -> HandCoachScript(
            listOf(CLASP_WHY, CLASP_START, CLASP_MOVE, CLASP_BACK),
            mapOf(0 to CLASP_OPEN, 1 to CLASP_CLOSE),
            listOf(CLASP_TIP_SINK, CLASP_TIP_WIDE, CLASP_TIP_SOFT, CLASP_TIP_REST),
        )
        DeskExercise.WRIST_CIRCLES -> HandCoachScript(
            listOf(SWING_WHY, SWING_START, SWING_MOVE, SWING_FEEL),
            mapOf(0 to SWING_UP, 1 to SWING_DOWN),
            listOf(SWING_TIP_SLOW, SWING_TIP_SHOULDERS, SWING_TIP_SIZE, SWING_TIP_ARMS),
        )
        DeskExercise.HAND_ROCK -> HandCoachScript(
            listOf(ROCK_WHY, ROCK_START, ROCK_MOVE),
            mapOf(0 to ROCK_UP, 1 to ROCK_DOWN),
            listOf(ROCK_TIP_ELBOWS, ROCK_TIP_LOOSE, ROCK_TIP_SMALL, ROCK_TIP_BREATHE),
        )
        DeskExercise.HAND_SWAY -> HandCoachScript(
            listOf(SWAY_WHY, SWAY_START, SWAY_MOVE),
            mapOf(0 to SWAY_IN, 1 to SWAY_OUT),
            listOf(SWAY_TIP_ARMS, SWAY_TIP_FEEL, SWAY_TIP_EVEN, SWAY_TIP_REST),
        )
        DeskExercise.FINGER_PLUCK -> HandCoachScript(
            listOf(PLUCK_WHY, PLUCK_START, PLUCK_MOVE),
            mapOf(0 to PLUCK_OPEN, 1 to PLUCK_PINCH),
            listOf(PLUCK_TIP_ALL, PLUCK_TIP_LIGHT, PLUCK_TIP_WIDE, PLUCK_TIP_PACE),
        )
        DeskExercise.CHAIR_GLIDE -> HandCoachScript(
            listOf(REACH_WHY, REACH_START, REACH_MOVE, REACH_SWAP),
            mapOf(
                0 to REACH_CHANGE, 1 to REACH_BACK, 2 to REACH_OUT, 3 to REACH_BACK,
                4 to REACH_CHANGE, 5 to REACH_BACK, 6 to REACH_OUT, 7 to REACH_BACK,
            ),
            listOf(REACH_TIP_SHOULDER, REACH_TIP_LOOSE, REACH_TIP_SMOOTH, REACH_TIP_TINGLE),
            always = setOf(REACH_CHANGE), roundStops = 4,
        )
        else -> null
    }
}

/** A line and when it starts. A [beat] keeps time with the move and never shows as a caption. */
internal data class CoachedLine(val atMs: Long, val line: HandCoachLine, val durationMs: Long, val beat: Boolean = false) {
    val endMs: Long get() = atMs + durationMs
}

/**
 * One hand move from the coach's first word to the last: what is said when, and what the hands do meanwhile. While the
 * coach explains, the demonstration waits at each stop until the words reach the next; from [introMs] it loops.
 * All times count from the start of the explanation.
 */
internal class HandCoachPlan private constructor(
    val demo: HandDemo,
    val lines: List<CoachedLine>,
    private val hops: List<Hop>,
    val introMs: Long,
    val totalMs: Long,
    /** The last line of a full explanation; null when the move is only named. */
    val lastExplained: HandCoachLine?,
) {
    /** The way to running stop [stop], which begins [atMs] in. Stop 0 is the way in from the demonstration's entry pose. */
    internal data class Hop(val atMs: Long, val stop: Int, val moveMs: Long) {
        val endMs: Long get() = atMs + moveMs
    }

    private val loopStop = hops.lastOrNull()?.stop ?: 0

    fun frameAt(ms: Long): HandFrame {
        if (ms >= introMs) return demo.loopAt(ms - introMs + holdStart(demo, loopStop))
        val hop = hops.lastOrNull { it.atMs <= ms }
        return when {
            hop == null -> if (hops.firstOrNull()?.stop == 0) demo.entering(0f) else demo.holding(0)
            ms >= hop.endMs -> demo.holding(hop.stop)
            hop.stop == 0 -> demo.entering((ms - hop.atMs).toFloat() / hop.moveMs)
            else -> demo.moving(hop.stop, (ms - hop.atMs).toFloat() / hop.moveMs)
        }
    }

    /** The words to show [ms] in: the last full sentence, while it is spoken and a moment after. */
    fun captionAt(ms: Long): HandCoachLine? =
        lines.lastOrNull { !it.beat && it.atMs <= ms }?.takeIf { ms < it.endMs + CAPTION_LINGER_MS }?.line

    /** Lines that start after [fromMs], up to and including [toMs]. */
    fun starting(fromMs: Long, toMs: Long): List<CoachedLine> = lines.filter { it.atMs in (fromMs + 1)..toMs }

    companion object {
        /** A breath before the first word and between sentences. */
        private const val LEAD_MS = 700L
        private const val GAP_MS = 450L
        private const val CAPTION_LINGER_MS = 1_200L

        /** Whole rounds of the move the coach counts along with, at the start and then after every tip or pause. */
        private const val FIRST_ROUNDS = 2
        private const val ROUNDS_AFTER_TIP = 1

        /** Moves shorter than this are over before a halfway point is worth calling. */
        private const val HALFWAY_FROM_MS = 40_000L

        /** The least time between "a few more seconds" and the end. */
        private const val SOON_MS = 6_000L

        /** The most of a session's own time an explanation may take when it has no time set aside for it. */
        private const val MAX_INTRO_SHARE = 0.55f

        private fun holdStart(demo: HandDemo, n: Int) = demo.moveStart(n) + demo.stop(n).moveMs

        /**
         * A move with time set aside for the explanation: [opening] and the explanation come first, [start] sets the
         * person off, then comes [workMs] of the move itself. Without [explain], the coach only names the move and
         * what it is for.
         */
        fun coached(
            demo: HandDemo, script: HandCoachScript, language: AppLanguage, opening: List<HandCoachLine>,
            start: HandCoachLine, explain: Boolean, workMs: Long, tipGapMs: Long,
        ): HandCoachPlan {
            val said = if (explain) script.explain else script.explain.take(1)
            val intro = explained(demo, opening + said + start, language)
            return complete(demo, script, language, intro, intro.endMs + GAP_MS, intro.endMs + GAP_MS + workMs, tipGapMs, callHalfway = workMs >= HALFWAY_FROM_MS)
        }

        /** The same coaching inside a move's own [totalMs], so the explanation shortens to leave time to do the move. */
        fun within(
            demo: HandDemo, script: HandCoachScript, language: AppLanguage, explain: Boolean, totalMs: Long, tipGapMs: Long,
        ): HandCoachPlan {
            // Showing the move comes before saying what it is for, and the hands can only set off from where they wait.
            val said = script.explain
            val choices = if (!explain) emptyList() else said.indices.flatMap { from -> (from + 1..said.size).map { said.subList(from, it) } }
            val intro = choices.map { explained(demo, it, language) }
                .filter { it.endMs <= totalMs * MAX_INTRO_SHARE && (it.hops.firstOrNull()?.stop ?: 0) <= 1 }
                .maxWithOrNull(compareBy({ it.hops.size }, { it.lines.size })) ?: Intro(emptyList(), emptyList(), 0L)
            return complete(demo, script, language, intro, intro.endMs, totalMs, tipGapMs, callHalfway = false)
        }

        private class Intro(val lines: List<CoachedLine>, val hops: List<Hop>, val endMs: Long)

        private fun explained(demo: HandDemo, said: List<HandCoachLine>, language: AppLanguage): Intro {
            val lines = mutableListOf<CoachedLine>()
            val hops = mutableListOf<Hop>()
            var t = LEAD_MS
            for (line in said) {
                val spoken = line.spoken(language)
                lines += CoachedLine(t, line, spoken.durationMs)
                for ((stop, at) in spoken.cues) {
                    val previous = hops.lastOrNull()
                    val ready = previous?.let { it.endMs + demo.stop(it.stop).holdMs } ?: 0L
                    val moveMs = if (stop == 0) demo.entryMs else demo.stop(stop).moveMs
                    hops += Hop(maxOf(t + (spoken.durationMs * at).toLong(), ready), stop, moveMs)
                }
                // The next sentence waits for the hands to finish showing this one.
                t = maxOf(t + spoken.durationMs + GAP_MS, hops.lastOrNull()?.endMs ?: 0L)
            }
            return Intro(lines, hops, maxOf(lines.last().endMs, hops.lastOrNull()?.endMs ?: 0L))
        }

        private fun complete(
            demo: HandDemo, script: HandCoachScript, language: AppLanguage, intro: Intro, introMs: Long, totalMs: Long,
            tipGapMs: Long, callHalfway: Boolean,
        ): HandCoachPlan {
            val lines = intro.lines.toMutableList()
            fun say(line: HandCoachLine, at: Long, beat: Boolean = false) =
                CoachedLine(at, line, line.spoken(language).durationMs, beat).also { lines += it }

            val soonAt = totalMs - HAND_SOON.spoken(language).durationMs - maxOf(demo.cycleMs, SOON_MS)
            val start = intro.hops.lastOrNull()?.stop ?: 0
            val offset = introMs - holdStart(demo, start)
            val half = if (callHalfway) introMs + (totalMs - introMs) / 2 else Long.MAX_VALUE
            val roundStops = script.roundStops ?: demo.stops.size
            val round = ROUNDS_AFTER_TIP * roundStops
            fun beatAt(n: Int) = script.beats[n.mod(demo.stops.size)]
            val tips = ArrayDeque(script.tips)
            var halfwaySaid = false
            var free = introMs
            var quietUntil = introMs
            var counting = FIRST_ROUNDS * roundStops
            var n = start + 1
            while (true) {
                val at = offset + demo.moveStart(n)
                if (at >= soonAt) break
                val needed = beatAt(n) in script.always
                val before = (n + 1..n + demo.stops.size).firstOrNull { beatAt(it) in script.always }?.let { offset + demo.moveStart(it) } ?: Long.MAX_VALUE
                fun fits(line: HandCoachLine) = at >= free && at + line.spoken(language).durationMs + GAP_MS <= minOf(soonAt, before)
                val sentence = when {
                    needed -> null
                    at >= half && !halfwaySaid -> HAND_HALFWAY
                    counting <= 0 && at >= quietUntil -> tips.firstOrNull()
                    else -> null
                }
                if (sentence != null && fits(sentence)) {
                    free = say(sentence, at).endMs + GAP_MS
                    quietUntil = free + tipGapMs
                    counting = round
                    if (sentence == HAND_HALFWAY) halfwaySaid = true else tips.removeFirst()
                } else {
                    // With the tips used up, the coach counts another round after each pause, so it never goes quiet for long.
                    if (counting <= 0 && tips.isEmpty() && at >= quietUntil) {
                        counting = round
                        quietUntil = at + round * demo.cycleMs / demo.stops.size + tipGapMs
                    }
                    if (counting > 0 || needed) {
                        if (counting > 0) counting--
                        beatAt(n)?.takeIf(::fits)?.let { free = say(it, at, beat = true).endMs }
                    }
                }
                n++
            }
            if (soonAt >= introMs) say(HAND_SOON, soonAt)
            return HandCoachPlan(
                demo, lines.sortedBy { it.atMs }, intro.hops, introMs, totalMs,
                lastExplained = intro.lines.lastOrNull { it.line in script.explain.drop(1) }?.line,
            )
        }
    }
}
