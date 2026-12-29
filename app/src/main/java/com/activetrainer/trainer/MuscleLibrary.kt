package com.activetrainer.trainer

import com.activetrainer.game.GameKind
import com.activetrainer.game.figure.ExerciseMuscles
import com.activetrainer.game.figure.MuscleGroup
import com.activetrainer.game.motion.*
import com.activetrainer.i18n.tr
import com.activetrainer.settings.AppSettings
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

internal enum class FocusFilter(private val en: String, private val fa: String) {
    ALL("All", "همه"), WARM("Warm-up", "گرم‌کردن"), STRENGTH("Strength", "قدرتی"),
    STRETCH("Stretch", "کشش"), DESK("Desk", "پشت میز"), YOGA("Yoga", "یوگا"), CARDIO("Cardio", "هوازی");
    val title get() = tr(en, fa)
}

/** A reference to a real detector and its own demonstration. No guessed matches by translated name. */
internal class GuidedMove(
    val key: String,
    val kind: GameKind,
    val muscles: ExerciseMuscles,
    val filters: Set<FocusFilter>,
    val floor: Boolean,
    val cue: () -> String,
    val frame: (Long, AppSettings) -> MoveDemo,
) {
    val title get() = requireNotNull(MoveKeys.title(key))
    val groups = (muscles.primary + muscles.secondary).map { it.group }.toSet()
    val catalog = ExerciseCatalog.all.find { it.move.moveKey == key }

    fun available(profile: UserProfile?, sessions: List<GameKind>): Boolean {
        if (profile == null) return true
        if (floor && PhysicalLimitation.NO_FLOOR in profile.limitations) return false
        if (catalog?.isSafeFor(profile.limitations) == false) return false
        if (kind in sessions) return true
        // A personal trainer movement has its own restrictions independent of its source circuit.
        return catalog != null && !profile.heartCare
    }
}

internal object MuscleLibrary {
    val reliefKinds = mapOf(
        ReliefProgram.DESK to GameKind.DESK_RELIEF, ReliefProgram.HAND to GameKind.HAND_CARE,
        ReliefProgram.BARBER to GameKind.BARBER_HANDS, ReliefProgram.KNEE to GameKind.KNEE_CARE,
        ReliefProgram.NECK to GameKind.NECK_CARE, ReliefProgram.DISC to GameKind.DISC_CARE,
        ReliefProgram.VEINS to GameKind.VEIN_CARE, ReliefProgram.STRETCH to GameKind.BODY_STRETCH,
        ReliefProgram.ADVANCED_YOGA to GameKind.ADVANCED_YOGA,
    )
    val circuitKinds = mapOf(
        CircuitProgram.LOW_IMPACT_CARDIO to GameKind.LOW_IMPACT_CARDIO,
        CircuitProgram.HEART_HEALTH to GameKind.HEART_HEALTH,
        CircuitProgram.BACK_CORE to GameKind.BACK_CORE,
        CircuitProgram.FULL_BODY_BURN to GameKind.FULL_BODY_BURN,
    )
    val guided: List<GuidedMove> by lazy {
        buildList {
            for (m in DeskExercise.entries) {
                val p = if (m in HandRoutine.CARE.moves) ReliefProgram.HAND else m.phase.program
                val filters = when (p) {
                    ReliefProgram.DESK, ReliefProgram.HAND, ReliefProgram.BARBER -> setOf(FocusFilter.DESK)
                    ReliefProgram.ADVANCED_YOGA -> setOf(FocusFilter.YOGA)
                    ReliefProgram.STRETCH -> setOf(FocusFilter.STRETCH)
                    ReliefProgram.KNEE -> setOf(FocusFilter.STRENGTH)
                    else -> emptySet()
                }
                add(GuidedMove(m.moveKey, reliefKinds.getValue(p), ExerciseMusclesLibrary.forDesk(m),
                    filters, m.guideA.onFloor || m.guideB.onFloor, { m.cue }) { ms, s -> m.demoAt(ms, HandCareSession.holdMs(s)) })
            }
            for (m in MorningExercise.entries) {
                val filter = when (m.phase) {
                    WorkoutPhase.WARM_UP -> FocusFilter.WARM
                    WorkoutPhase.STRENGTH -> FocusFilter.STRENGTH
                    WorkoutPhase.CARDIO -> FocusFilter.CARDIO
                    WorkoutPhase.COOLDOWN -> FocusFilter.STRETCH
                }
                add(GuidedMove(m.moveKey, GameKind.MORNING_WORKOUT, ExerciseMusclesLibrary.forWorkout(m),
                    setOf(filter), m.seated, { m.cue }) { ms, s -> m.demoAt(ms, s.workoutDemoHoldMs.toLong()) })
            }
            for (m in YogaPose.entries) {
                val phase = when (m.phase) {
                    YogaPhase.WARM_UP -> FocusFilter.WARM
                    YogaPhase.COOLDOWN -> FocusFilter.STRETCH
                    YogaPhase.STRENGTH -> FocusFilter.STRENGTH
                    YogaPhase.BALANCE -> FocusFilter.YOGA
                }
                add(GuidedMove(m.moveKey, GameKind.YOGA_TRAINER, ExerciseMusclesLibrary.forYoga(m),
                    setOf(FocusFilter.YOGA, phase), m.guide.onFloor, { m.cue }) { _, _ -> m.demo() })
            }
            val programs = circuitKinds.mapValues { (p, _) -> CircuitPlanner.build(p, AppSettings()).map { it.move }.toSet() }
            for (m in CircuitMove.entries) {
                val role = ExerciseCatalog.all.find { it.move == m }?.role
                val program = programs.entries.firstOrNull { m in it.value }?.key ?: CircuitProgram.FULL_BODY_BURN
                val filters = buildSet {
                    if (m in CircuitPlanner.lowImpactWarmUp || role == ExerciseRole.WARM_UP) add(FocusFilter.WARM)
                    if (m in CircuitPlanner.lowImpactCoolDown || role == ExerciseRole.COOL_DOWN) add(FocusFilter.STRETCH)
                    if (role == ExerciseRole.CARDIO || m in CircuitPlanner.lowImpactCircuits.flatten() || m in CircuitPlanner.heartMoves) add(FocusFilter.CARDIO)
                    if (isEmpty() || role == ExerciseRole.PRIMARY_STRENGTH || role == ExerciseRole.CORE) add(FocusFilter.STRENGTH)
                }
                add(GuidedMove(m.moveKey, circuitKinds.getValue(program), ExerciseMusclesLibrary.forCircuit(m),
                    filters, m.onFloor, { m.cue }) { ms, _ -> m.demoAt(ms) })
            }
        }
    }
    val byKey by lazy { guided.associateBy { it.key } }
    fun forLog(id: String) = byKey[ExerciseCatalog.get(id)?.move?.moveKey ?: id]
}

internal enum class ActivityWindow(private val en: String, private val fa: String) {
    TODAY("Today", "امروز"), WEEK("This week", "این هفته"), MONTH("This month", "این ماه");
    val title get() = tr(en, fa)

    /** One set per distinct group per logged interval. Time in a camera frame alone is not evidence of exercise. */
    fun counts(history: List<WorkoutSessionRecord>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Map<MuscleGroup, Int> {
        val start = when (this) {
            TODAY -> today
            WEEK -> today.with(TemporalAdjusters.previousOrSame(TrainingProgress.firstDayOfWeek()))
            MONTH -> today.withDayOfMonth(1)
        }
        val from = start.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return history.asSequence().filter { session ->
            session.completedAtMs in from until end
        }.flatMap { it.exercises.asSequence() }
            .filter { it.completedReps > 0 || it.completedHoldSeconds > 0 }
            .flatMap { entry -> (MuscleLibrary.forLog(entry.exerciseId)?.groups ?: EnumSetCodec.decode<MuscleGroup>(entry.referenceMuscles)).asSequence() }
            .groupingBy { it }.eachCount()
    }
}
