package com.activetrainer.game.motion

import com.activetrainer.audio.HandCoachLine
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import com.activetrainer.settings.AppSettings
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** A hand routine the coach talks through: its [moves], and what opens and closes it. */
internal enum class HandRoutine(val moves: List<DeskExercise>, val opening: List<HandCoachLine>, val outro: HandCoachLine) {
    CARE(DeskReliefPlanner.handSet, listOf(HandCoachLine.HAND_WELCOME, HandCoachLine.HAND_SETUP), HandCoachLine.HAND_OUTRO),
    BARBER(DeskReliefPlanner.barberSet, listOf(HandCoachLine.BARBER_WELCOME, HandCoachLine.BARBER_SETUP), HandCoachLine.BARBER_OUTRO);

    companion object {
        /** The hand routine of [program], or null for a session of whole-body moves. */
        fun of(program: ReliefProgram): HandRoutine? = when (program) {
            ReliefProgram.HAND -> CARE
            ReliefProgram.BARBER -> BARBER
            ReliefProgram.DESK, ReliefProgram.KNEE, ReliefProgram.NECK, ReliefProgram.DISC, ReliefProgram.VEINS, ReliefProgram.STRETCH, ReliefProgram.ADVANCED_YOGA -> null
        }
    }
}

/** Lays out the coaching of the hand moves from the settings: the hand routines, and a hand move in a desk break. */
internal object HandCareSession {
    fun holdMs(settings: AppSettings): Long = (settings.handCoachHoldSeconds * 1000f).roundToLong()

    /** What [exercise]'s explanations are counted under. */
    fun family(exercise: DeskExercise) = "hand_${exercise.name.lowercase()}"

    private fun explains(exercise: DeskExercise, settings: AppSettings, memory: CoachMemory) =
        memory.timesExplained(family(exercise)) < settings.coachFullExplanations

    /** The [routine]'s moves in order, each with its explanation and its work time. */
    fun plans(routine: HandRoutine, settings: AppSettings, memory: CoachMemory, language: AppLanguage = AppLocale.current,
              moves: List<DeskExercise> = routine.moves): List<HandCoachPlan> =
        moves.mapIndexed { i, exercise ->
            HandCoachPlan.coached(
                demo = requireNotNull(HandDemos.of(exercise, holdMs(settings))) { "$exercise has no demonstration" },
                script = requireNotNull(HandCoachScripts.of(exercise)) { "$exercise has no script" },
                language = language,
                opening = when (i) {
                    0 -> routine.opening
                    moves.lastIndex -> listOf(HandCoachLine.HAND_RELAX_LAST)
                    else -> listOf(HandCoachLine.HAND_RELAX)
                },
                start = if (i == 0) HandCoachLine.HAND_FIRST else HandCoachLine.HAND_READY,
                explain = explains(exercise, settings, memory),
                workMs = settings.handCareWorkSeconds * 1000L,
                tipGapMs = settings.handCoachTipGapSeconds * 1000L,
            )
        }

    /** The coaching of [exercise] inside its [workMs] of a desk break, or null for a move of the whole body. */
    fun deskPlan(exercise: DeskExercise, workMs: Long, settings: AppSettings, memory: CoachMemory, language: AppLanguage = AppLocale.current): HandCoachPlan? {
        val demo = HandDemos.of(exercise, holdMs(settings)) ?: return null
        val script = HandCoachScripts.of(exercise) ?: return null
        return HandCoachPlan.within(demo, script, language, explains(exercise, settings, memory), workMs, settings.handCoachTipGapSeconds * 1000L)
    }

    fun minutes(plans: List<HandCoachPlan>): Int = (plans.sumOf { it.totalMs } / 60_000f).roundToInt().coerceAtLeast(1)

    /** Each routine's last length, and what it was worked out from. */
    private val lengths = HashMap<HandRoutine, Pair<List<Any>, Int>>()

    /** The [routine]'s length for the menu, which asks on every frame. */
    fun minutes(routine: HandRoutine, settings: AppSettings, memory: CoachMemory): Int {
        val key = listOf(settings, AppLocale.current, routine.moves.map { explains(it, settings, memory) })
        lengths[routine]?.let { (madeFrom, minutes) -> if (madeFrom == key) return minutes }
        return minutes(plans(routine, settings, memory)).also { lengths[routine] = key to it }
    }
}
