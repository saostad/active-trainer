package com.activetrainer.game.motion

import com.activetrainer.audio.MusicMood
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.settings.AppSettings
import kotlin.math.roundToLong

/** The follow-along sessions built on the circuit engine. */
internal enum class CircuitProgram { FULL_BODY_BURN, LOW_IMPACT_CARDIO, BACK_CORE, HEART_HEALTH }

/** What happens in the pause before a move. */
internal enum class CircuitRest {
    /** No pause: the move follows straight on. */
    NONE,

    /** Rest, with the next move's starting position shown. */
    GET_READY,

    /** Keep marching on the spot between moves. */
    MARCH,

    /** A longer break to drink some water and breathe. */
    WATER_BREAK,
}

/** A part of a session (a round, the warm-up, a circuit), shown in the header and its progress bar. */
internal data class CircuitSection(
    private val enTitle: String,
    private val faTitle: String,
    val accentColor: Int,
    val mood: MusicMood,
    /** One of the low-impact circuits, listed together on the start screen. */
    val circuit: Boolean = false,
) {
    val title: String get() = tr(enTitle, faTitle)
}

internal data class CircuitStep(
    val index: Int,
    val move: CircuitMove,
    val workMs: Long,
    val rest: CircuitRest,
    /** The pause before the move; none for the first move, which the countdown leads into. */
    val restMs: Long,
    val section: CircuitSection,
) {
    val totalMs: Long get() = workMs + restMs
}

internal object CircuitPlanner {
    private val ACCENTS = intArrayOf(
        0xFFFB923C.toInt(), 0xFFF472B6.toInt(), 0xFFA78BFA.toInt(), 0xFF38BDF8.toInt(), 0xFF34D399.toInt(),
    )

    private fun round(number: Int, mood: MusicMood) =
        CircuitSection("Round $number", "دور ${AppLocale.num(number)}", ACCENTS[(number - 1) % ACCENTS.size], mood)

    private fun circuit(number: Int) =
        CircuitSection("Circuit $number", "مدار ${AppLocale.num(number)}", ACCENTS[(number - 1) % ACCENTS.size], MusicMood.POWER, circuit = true)

    private val warmUp = CircuitSection("Warm-up", "گرم‌کردن", 0xFFFBBF24.toInt(), MusicMood.ENERGY)
    private val burnout = CircuitSection("Burnout", "بخش پایانی پرفشار", 0xFFF87171.toInt(), MusicMood.POWER)
    private val heart = CircuitSection("Cardio", "هوازی", 0xFFF43F5E.toInt(), MusicMood.POWER)
    private val coolDown = CircuitSection("Cool-down", "سردکردن", 0xFF60A5FA.toInt(), MusicMood.CALM)

    /** Five rounds of five moves, as the routine runs them. */
    val fullBodyRounds: List<List<CircuitMove>> = listOf(
        listOf(CircuitMove.JUMPING_JACK, CircuitMove.SQUAT_KNEE_TO_ELBOW, CircuitMove.BURPEE, CircuitMove.CROSS_KNEE_TO_ELBOW, CircuitMove.BACK_EXTENSION_PULL),
        listOf(CircuitMove.HIP_BRIDGE, CircuitMove.A_SKIP, CircuitMove.SQUAT_CALF_RAISE, CircuitMove.SLOW_BURPEE, CircuitMove.FRONT_KICK_TOE_TOUCH),
        listOf(CircuitMove.HEEL_TOUCH_CRUNCH, CircuitMove.JUMP_ROPE, CircuitMove.REVERSE_LUNGE_TOE_TOUCH, CircuitMove.ARM_WALK, CircuitMove.STANDING_KNEE_TO_ELBOW),
        listOf(CircuitMove.DONKEY_KICK, CircuitMove.PLANK_TOE_IN_OUT, CircuitMove.JOG, CircuitMove.BOUNCE_SQUAT, CircuitMove.PLANK_ARM_WALK),
        listOf(CircuitMove.JUMPING_JACK, CircuitMove.BACK_EXTENSION, CircuitMove.SIDE_TO_SIDE_SQUAT, CircuitMove.PLANK, CircuitMove.HEEL_BRIDGE),
    )

    val lowImpactWarmUp = listOf(
        CircuitMove.KNEES_TO_HANDS, CircuitMove.HAMSTRING_CURLS, CircuitMove.ARMS_OPEN, CircuitMove.DIP_AND_REACH, CircuitMove.MARCH,
    )

    val lowImpactCircuits: List<List<CircuitMove>> = listOf(
        listOf(CircuitMove.HOOK_KNEE_LEFT, CircuitMove.HOOK_KNEE_RIGHT),
        listOf(CircuitMove.SHOULDER_RAISE_LUNGE, CircuitMove.TOUCH_KNEE_RAISE_RIGHT, CircuitMove.STRAIGHT_PUNCHES, CircuitMove.TOUCH_KNEE_RAISE_LEFT),
        listOf(CircuitMove.SIDE_STEP_SQUAT_RIGHT, CircuitMove.SIDE_STEP_SQUAT_LEFT, CircuitMove.HAMSTRING_PUNCHES, CircuitMove.OBLIQUE_CRUNCH),
        listOf(
            CircuitMove.HOOK_KNEE_LEFT, CircuitMove.HOOK_KNEE_RIGHT, CircuitMove.TOUCH_KNEE_RAISE_RIGHT, CircuitMove.POWER_PUNCHES,
            CircuitMove.TOUCH_KNEE_RAISE_LEFT,
        ),
        listOf(CircuitMove.SIDE_STEP_SQUAT_RIGHT, CircuitMove.SIDE_STEP_SQUAT_LEFT, CircuitMove.HAMSTRING_PUNCHES),
    )

    /** Run, punch, star, a march, then run, star, punch: short and all-out. */
    val lowImpactBurnout = listOf(
        CircuitMove.RUN, CircuitMove.STRAIGHT_PUNCHES, CircuitMove.STARS, CircuitMove.MARCH,
        CircuitMove.RUN, CircuitMove.STARS, CircuitMove.STRAIGHT_PUNCHES,
    )

    val lowImpactCoolDown = listOf(
        CircuitMove.SIDE_STEPS, CircuitMove.OPEN_ARMS, CircuitMove.QUAD_STRETCH_RIGHT, CircuitMove.QUAD_STRETCH_LEFT,
        CircuitMove.LIFT_UP, CircuitMove.FORWARD_FOLD,
    )

    val backCoreMoves = listOf(
        CircuitMove.SINGLE_LEG_BRIDGE_LEFT, CircuitMove.SINGLE_LEG_BRIDGE_RIGHT,
        CircuitMove.SIDE_PLANK_HIP_LIFT_LEFT, CircuitMove.SIDE_PLANK_HIP_LIFT_RIGHT,
        CircuitMove.BIRD_DOG, CircuitMove.CORE_PLANK, CircuitMove.UPPER_CIRCLE_CRUNCH, CircuitMove.REVERSE_CRUNCH,
        CircuitMove.TABLETOP_TOE_TAP, CircuitMove.SWIMMER,
    )

    /** Ten low-impact moves that keep the heart rate up, each for its own minute. */
    val heartMoves = listOf(
        CircuitMove.STARS, CircuitMove.HAMSTRING_CURLS, CircuitMove.CROSS_REACH, CircuitMove.KNEE_CHOP, CircuitMove.SWING_UP,
        CircuitMove.WIDE_NARROW, CircuitMove.FRONT_SIDE_PUNCHES, CircuitMove.HOOP_SHOT, CircuitMove.CROSS_STEP_KNEE, CircuitMove.VICTORY_MARCH,
    )

    val heartCoolDown = listOf(CircuitMove.SIDE_STEPS, CircuitMove.OPEN_ARMS)

    fun build(program: CircuitProgram, settings: AppSettings): List<CircuitStep> = when (program) {
        CircuitProgram.FULL_BODY_BURN ->
            fullBodyBurn(settings.fullBodyBurnRounds, settings.fullBodyBurnWorkSeconds, settings.fullBodyBurnRestSeconds)
        CircuitProgram.LOW_IMPACT_CARDIO -> lowImpactCardio(
            settings.lowImpactCircuits, settings.lowImpactWorkSeconds, settings.lowImpactMarchSeconds, settings.lowImpactBreakSeconds,
        )
        CircuitProgram.BACK_CORE -> backCore(settings.backCoreRounds, settings.backCoreWorkSeconds, settings.backCoreRestSeconds)
        CircuitProgram.HEART_HEALTH -> heartHealth(settings.heartHealthWorkSeconds, settings.heartHealthMarchSeconds)
    }

    /** The session's length in whole minutes, rounded, for the menu and the start screen. */
    fun minutes(program: CircuitProgram, settings: AppSettings): Int {
        val key = listOf(
            program.ordinal,
            settings.fullBodyBurnRounds, settings.fullBodyBurnWorkSeconds, settings.fullBodyBurnRestSeconds,
            settings.lowImpactCircuits, settings.lowImpactWorkSeconds, settings.lowImpactMarchSeconds, settings.lowImpactBreakSeconds,
            settings.backCoreRounds, settings.backCoreWorkSeconds, settings.backCoreRestSeconds,
            settings.heartHealthWorkSeconds, settings.heartHealthMarchSeconds,
        )
        // The menu asks every frame; the plan only changes with these settings.
        return minutesCache.getOrPut(key) {
            ((build(program, settings).sumOf { it.totalMs } + 30_000L) / 60_000L).toInt().coerceAtLeast(1)
        }
    }

    private val minutesCache = java.util.concurrent.ConcurrentHashMap<List<Int>, Int>()

    fun fullBodyBurn(rounds: Int, workSeconds: Int, restSeconds: Int): List<CircuitStep> {
        val plan = Plan()
        val workMs = workSeconds.coerceIn(MIN_WORK_SECONDS, MAX_WORK_SECONDS) * 1000L
        val restMs = restSeconds.coerceIn(MIN_REST_SECONDS, MAX_REST_SECONDS) * 1000L
        fullBodyRounds.take(rounds.coerceIn(1, fullBodyRounds.size)).forEachIndexed { r, moves ->
            val section = round(r + 1, MusicMood.POWER)
            moves.forEach { plan.add(it, workMs, CircuitRest.GET_READY, restMs, section) }
        }
        return plan.steps
    }

    /**
     * Warm-up, then the circuits with a march between moves and a water break halfway, then a burnout of short moves at
     * half the work time and a cool-down that flows from move to move. The warm-up and cool-down moves take three quarters
     * of the work time.
     */
    fun lowImpactCardio(circuits: Int, workSeconds: Int, marchSeconds: Int, breakSeconds: Int): List<CircuitStep> {
        val plan = Plan()
        val workMs = workSeconds.coerceIn(MIN_WORK_SECONDS, MAX_WORK_SECONDS) * 1000L
        val easyMs = scaled(workMs, EASY_SHARE)
        val burstMs = scaled(workMs, BURNOUT_SHARE)
        val marchMs = marchSeconds.coerceIn(MIN_REST_SECONDS, MAX_REST_SECONDS) * 1000L
        val breakMs = if (breakSeconds <= 0) 0L else breakSeconds.coerceIn(MIN_BREAK_SECONDS, MAX_BREAK_SECONDS) * 1000L
        val count = circuits.coerceIn(1, lowImpactCircuits.size)
        // The water break comes halfway, after the middle circuit, as the class takes it after its third of five.
        val breakBefore = if (count >= 3 && breakMs > 0L) (count + 1) / 2 else -1

        lowImpactWarmUp.forEach { plan.add(it, easyMs, CircuitRest.NONE, 0L, warmUp) }
        lowImpactCircuits.take(count).forEachIndexed { c, moves ->
            val section = circuit(c + 1)
            moves.forEachIndexed { m, move ->
                val water = m == 0 && c == breakBefore
                plan.add(move, workMs, if (water) CircuitRest.WATER_BREAK else CircuitRest.MARCH, if (water) breakMs else marchMs, section)
            }
        }
        lowImpactBurnout.forEachIndexed { i, move ->
            plan.add(move, burstMs, if (i == 0) CircuitRest.MARCH else CircuitRest.NONE, if (i == 0) marchMs else 0L, burnout)
        }
        lowImpactCoolDown.forEach { plan.add(it, easyMs, CircuitRest.NONE, 0L, coolDown) }
        return plan.steps
    }

    fun backCore(rounds: Int, workSeconds: Int, restSeconds: Int): List<CircuitStep> {
        val plan = Plan()
        val workMs = workSeconds.coerceIn(MIN_WORK_SECONDS, MAX_WORK_SECONDS) * 1000L
        val restMs = restSeconds.coerceIn(MIN_REST_SECONDS, MAX_REST_SECONDS) * 1000L
        repeat(rounds.coerceIn(1, MAX_CORE_ROUNDS)) { r ->
            val section = round(r + 1, MusicMood.ENERGY)
            backCoreMoves.forEach { plan.add(it, workMs, CircuitRest.GET_READY, restMs, section) }
        }
        return plan.steps
    }

    /** The ten moves with a march between them, so the heart never drops to rest, then an easy cool-down. */
    fun heartHealth(workSeconds: Int, marchSeconds: Int): List<CircuitStep> {
        val plan = Plan()
        val workMs = workSeconds.coerceIn(MIN_WORK_SECONDS, MAX_WORK_SECONDS) * 1000L
        val marchMs = marchSeconds.coerceIn(MIN_REST_SECONDS, MAX_REST_SECONDS) * 1000L
        heartMoves.forEach { plan.add(it, workMs, CircuitRest.MARCH, marchMs, heart) }
        heartCoolDown.forEach { plan.add(it, scaled(workMs, BURNOUT_SHARE), CircuitRest.NONE, 0L, coolDown) }
        return plan.steps
    }

    private fun scaled(ms: Long, share: Float): Long = ((ms * share) / 1000f).roundToLong().coerceAtLeast(MIN_SCALED_SECONDS) * 1000L

    /** Collects steps; the first has no pause, since the countdown leads into it. */
    private class Plan {
        val steps = mutableListOf<CircuitStep>()

        fun add(move: CircuitMove, workMs: Long, rest: CircuitRest, restMs: Long, section: CircuitSection) {
            val first = steps.isEmpty()
            steps += CircuitStep(
                index = steps.size,
                move = move,
                workMs = workMs,
                rest = if (first || restMs <= 0L) CircuitRest.NONE else rest,
                restMs = if (first) 0L else restMs,
                section = section,
            )
        }
    }

    private const val MIN_WORK_SECONDS = 20
    private const val MAX_WORK_SECONDS = 60
    private const val MIN_REST_SECONDS = 10
    private const val MAX_REST_SECONDS = 40
    private const val MIN_BREAK_SECONDS = 10
    private const val MAX_BREAK_SECONDS = 90
    private const val MAX_CORE_ROUNDS = 3
    private const val MIN_SCALED_SECONDS = 10L

    /** Warm-up and cool-down moves run three quarters of the work time; burnout moves and the heart session's cool-down half. */
    private const val EASY_SHARE = 0.75f
    private const val BURNOUT_SHARE = 0.5f
}
