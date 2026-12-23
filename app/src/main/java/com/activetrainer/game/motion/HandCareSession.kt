package com.activetrainer.game.motion

import com.activetrainer.audio.HandCoachLine
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import com.activetrainer.settings.AppSettings
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Lays out the coaching of the hand moves from the settings: the hand routine, and a hand move in a desk break. */
internal object HandCareSession {
    fun holdMs(settings: AppSettings): Long = (settings.handCoachHoldSeconds * 1000f).roundToLong()

    /** What [exercise]'s explanations are counted under. */
    fun family(exercise: DeskExercise) = "hand_${exercise.name.lowercase()}"

    private fun explains(exercise: DeskExercise, settings: AppSettings, memory: CoachMemory) =
        memory.timesExplained(family(exercise)) < settings.coachFullExplanations

    /** The routine's moves in order, each with its explanation and its work time. */
    fun plans(settings: AppSettings, memory: CoachMemory, language: AppLanguage = AppLocale.current): List<HandCoachPlan> =
        DeskReliefPlanner.handSet.mapIndexed { i, exercise ->
            HandCoachPlan.coached(
                demo = requireNotNull(HandDemos.of(exercise, holdMs(settings))) { "$exercise has no demonstration" },
                script = requireNotNull(HandCoachScripts.of(exercise)) { "$exercise has no script" },
                language = language,
                opening = when (i) {
                    0 -> listOf(HandCoachLine.HAND_WELCOME, HandCoachLine.HAND_SETUP)
                    DeskReliefPlanner.handSet.lastIndex -> listOf(HandCoachLine.HAND_RELAX_LAST)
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

    private var lengthFor: List<Any>? = null
    private var length = 0

    /** The routine's length for the menu, which asks on every frame. */
    fun minutes(settings: AppSettings, memory: CoachMemory): Int {
        val key = listOf(settings, AppLocale.current, DeskReliefPlanner.handSet.map { explains(it, settings, memory) })
        if (key != lengthFor) {
            length = minutes(plans(settings, memory))
            lengthFor = key
        }
        return length
    }
}
