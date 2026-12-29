package com.activetrainer.trainer

import com.activetrainer.audio.MusicMood
import com.activetrainer.game.figure.MuscleGroup
import com.activetrainer.game.motion.CircuitSection
import com.activetrainer.game.motion.moveKey
import com.activetrainer.i18n.tr
import com.activetrainer.settings.AppSettings
import java.time.Duration
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

internal enum class WorkoutGoal(private val en: String, private val fa: String) {
    BALANCED("Balanced", "متنوع"), STRENGTH("Strength", "قدرتی"), CARDIO("Cardio", "هوازی"), CORE("Core", "مرکز بدن");
    val title get() = tr(en, fa)
}

internal enum class Gear(private val en: String, private val fa: String) {
    BODY("Bodyweight", "وزن بدن"), SUPPORT("Wall / bench", "دیوار یا نیمکت"),
    DUMBBELLS("Dumbbells", "دمبل"), GYM("Gym", "باشگاه");
    val title get() = tr(en, fa)
}

internal enum class Position(private val en: String, private val fa: String) {
    ANY("Any position", "همهٔ حالت‌ها"), STANDING("Standing", "ایستاده"), FLOOR("Floor work", "روی زمین");
    val title get() = tr(en, fa)
}

/** Stable IDs only. The actual workout is recreated against current limitations and history on every start. */
internal data class WorkoutChoices(
    val minutes: Int,
    val level: FitnessLevel,
    val days: Set<DayOfWeek>,
    val focus: Set<MuscleGroup> = emptySet(),
    val goal: WorkoutGoal = WorkoutGoal.BALANCED,
    val gear: Gear = Gear.BODY,
    val position: Position = Position.ANY,
    val swaps: Map<String, String> = emptyMap(),
    val manual: Map<DayOfWeek, List<String>> = emptyMap(),
    val scheduled: Boolean = false,
) {
    fun encode() = buildMap {
        put("minutes", minutes.toString())
        put("level", level.name)
        put("days", EnumSetCodec.encode(days))
        put("focus", EnumSetCodec.encode(focus))
        put("goal", goal.name)
        put("gear", gear.name)
        put("position", position.name)
        put("scheduled", scheduled.toString())
        swaps.forEach { (slot, id) -> put("swap.$slot", id) }
        manual.forEach { (day, ids) -> put("manual.${day.name}", ids.joinToString("|")) }
    }

    fun slot(day: DayOfWeek, index: Int) = "${day.name}.$index"

    companion object {
        fun of(person: UserProfile): WorkoutChoices {
            val data = person.workoutPreferences
            if (data.isEmpty()) {
                val count = person.daysPerWeek
                return WorkoutChoices(person.preferredMinutes, person.fitnessLevel,
                    (0 until count).map { DayOfWeek.MONDAY.plus((it * DayOfWeek.entries.size / count).toLong()) }.toSet())
            }
            fun values(key: String) = data.getValue(key).split(",").filter(String::isNotBlank)
            return WorkoutChoices(
                data.getValue("minutes").toInt(), FitnessLevel.valueOf(data.getValue("level")),
                values("days").map(DayOfWeek::valueOf).toSet(), values("focus").map(MuscleGroup::valueOf).toSet(),
                WorkoutGoal.valueOf(data.getValue("goal")), Gear.valueOf(data.getValue("gear")),
                Position.valueOf(data.getValue("position")),
                data.filterKeys { it.startsWith("swap.") }.mapKeys { it.key.substringAfter('.') },
                data.filterKeys { it.startsWith("manual.") }.mapKeys { DayOfWeek.valueOf(it.key.substringAfter('.')) }
                    .mapValues { it.value.split('|').filter(String::isNotBlank) },
                data.getValue("scheduled").toBooleanStrict(),
            ).also { require(it.minutes in ProfileValidator.ALLOWED_DURATIONS && it.days.isNotEmpty()) }
        }
    }
}

internal data class BuiltWorkout(val workout: PlannedWorkout, val alternatives: Map<Int, List<CatalogExercise>>)

internal object WorkoutBuilder {
    private val warm = CircuitSection("Warm-up", "گرم‌کردن", 0xFFFBBF24.toInt(), MusicMood.ENERGY)
    private val work = CircuitSection("Training", "تمرین", 0xFFC8F04B.toInt(), MusicMood.POWER)
    private val cool = CircuitSection("Cool-down", "سردکردن", 0xFF60A5FA.toInt(), MusicMood.CALM)

    private fun groups(ex: CatalogExercise) = MuscleLibrary.byKey.getValue(ex.move.moveKey).groups

    private fun guidedHistory(person: UserProfile, history: List<WorkoutSessionRecord>, now: Long) =
        history.filter { it.profileId == person.id && it.completedAtMs <= now && it.provenance.engineId != "manual-set" }
            .sortedByDescending { it.completedAtMs }

    private fun eligible(
        person: UserProfile, choices: WorkoutChoices, own: List<WorkoutSessionRecord>, settings: AppSettings,
    ): List<CatalogExercise> {
        val limits = person.limitations + own.take(settings.builderPainHistory).flatMap { it.painAreas }
        return ExerciseCatalog.all.filter { ex ->
            ex.isSafeFor(limits) && ex.cautions.none { it in limits } &&
                (!ex.move.onFloor || PhysicalLimitation.NO_FLOOR !in limits) &&
                (choices.position != Position.STANDING || !(ex.isFloor || ex.move.onFloor)) &&
                (ex.id !in setOf("incline_push_up", "wall_push_up") || choices.gear in setOf(Gear.SUPPORT, Gear.GYM))
        }
    }

    private fun mainExercises(safe: List<CatalogExercise>, choices: WorkoutChoices, settings: AppSettings) =
        safe.filter { ex ->
            ex.role != ExerciseRole.WARM_UP && ex.role != ExerciseRole.COOL_DOWN &&
                (choices.position != Position.FLOOR || ex.isFloor || ex.move.onFloor) &&
                ex.difficulty <= settings.builderBaseDifficulty + choices.level.ordinal
        }

    fun targets(
        person: UserProfile, choices: WorkoutChoices, history: List<WorkoutSessionRecord>, settings: AppSettings, now: Long,
    ): Set<MuscleGroup> {
        if (person.heartCare) return emptySet()
        val safe = eligible(person, choices, guidedHistory(person, history, now), settings)
        return mainExercises(safe, choices, settings).flatMap(::groups).toSet()
    }

    fun build(
        person: UserProfile, choices: WorkoutChoices, day: DayOfWeek, history: List<WorkoutSessionRecord>,
        settings: AppSettings, now: Long,
    ): BuiltWorkout? {
        if (person.heartCare || choices.minutes !in ProfileValidator.ALLOWED_DURATIONS) return null
        val own = guidedHistory(person, history, now)
        val safe = eligible(person, choices, own, settings)
        val first = safe.filter { it.role == ExerciseRole.WARM_UP }
        val last = safe.filter { it.role == ExerciseRole.COOL_DOWN }
        val allowed = mainExercises(safe, choices, settings)
        val pool = allowed.filter { ex -> choices.focus.isEmpty() || groups(ex).any { it in choices.focus } }
        if (pool.isEmpty() || first.isEmpty() || last.isEmpty() || !pool.flatMap(::groups).containsAll(choices.focus)) return null
        val previous = own.firstOrNull()
        val recent = own.takeWhile { now - it.completedAtMs <= Duration.ofHours(settings.builderRecoveryHours.toLong()).toMillis() }
            .flatMap { it.exercises }.filter { it.completedReps > 0 || it.completedHoldSeconds > 0 }
            .flatMap { MuscleLibrary.forLog(it.exerciseId)?.groups.orEmpty() }.toSet()
        val ease = previous != null && (previous.rpe in setOf(SessionRpe.HARD, SessionRpe.PAIN) ||
            (previous.goodFormPercent ?: settings.trainerGoodFormThresholdPercent) < settings.trainerGoodFormThresholdPercent ||
            now - previous.completedAtMs >= Duration.ofDays(settings.trainerDeloadAfterDays.toLong()).toMillis())
        val clean = previous != null && previous.rpe == SessionRpe.TOO_EASY &&
            previous.goodFormPercent != null && previous.goodFormPercent >= settings.trainerGoodFormThresholdPercent
        val adjustment = when {
            ease -> -settings.trainerProgressionStepPercent
            clean -> settings.trainerProgressionStepPercent
            else -> 0
        }
        val seconds = (settings.builderIntervalSeconds * (1 + adjustment / 100f)).roundToInt()
        val rest = settings.trainerExerciseRestSeconds
        val budget = choices.minutes * 60
        val count = ((budget + rest).toFloat() / (seconds + rest)).roundToInt().coerceAtLeast(3)
        val workTime = budget - rest * (count - 1)
        val target = when (choices.goal) {
            WorkoutGoal.CARDIO -> ExerciseRole.CARDIO
            WorkoutGoal.CORE -> ExerciseRole.CORE
            WorkoutGoal.STRENGTH -> ExerciseRole.PRIMARY_STRENGTH
            WorkoutGoal.BALANCED -> null
        }
        val support = allowed.filter { it !in pool }
        val frequency = mutableMapOf<String, Int>()
        val alternatives = mutableMapOf<Int, List<CatalogExercise>>()
        val focus = choices.focus.sortedBy { it.ordinal }
        val steps = List(count) { i ->
            val section = when (i) { 0 -> warm; count - 1 -> cool; else -> work }
            val candidates = when (section) {
                warm -> first
                cool -> last
                else -> if (pool.size == 1 && support.isNotEmpty() && i % 2 == 0) support else pool
            }
            val priority = focus.getOrNull((i + day.ordinal).mod(focus.size.coerceAtLeast(1)))
            val ranked = candidates.sortedWith(
                compareBy<CatalogExercise> { frequency[it.id] ?: 0 }
                    .thenByDescending { priority != null && priority in groups(it) }
                    .thenByDescending { it.role == target }
                    .thenBy { if (ease) it.difficulty else 0 }
                    .thenBy { ex -> groups(ex).count { it in recent } }
                    .thenBy { (candidates.indexOf(it) - day.ordinal).mod(candidates.size) },
            )
            // Rank the unedited week first so an override never changes the order of later intervals.
            val original = ranked.first()
            frequency[original.id] = frequency.getOrDefault(original.id, 0) + 1
            val replacement = choices.swaps[choices.slot(day, i)]
            val selected = ranked.find { it.id == replacement } ?: original
            alternatives[i] = candidates.filter { it != selected }
            PlannedStep(i, selected, section,
                PlannedStepMode.TimedWork(workTime / count + if (i < workTime % count) 1 else 0),
                restBeforeSeconds = if (i == 0) 0 else rest)
        }
        val date = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
        val title = day.name.lowercase().replaceFirstChar { it.uppercase() }
        return BuiltWorkout(PlannedWorkout(
            profileId = person.id, profileName = person.name, mode = TrainerSessionMode.DAILY_PLAN,
            titleEn = "My workout · $title", titleFa = "تمرین من · ${day.faTitle()}",
            focusSummaryEn = "My week · ${steps.size} intervals",
            focusSummaryFa = "هفتهٔ من · ${steps.size} نوبت", steps = steps,
            coachNotesEn = listOfNotNull(when { ease -> "Shorter work intervals today."; clean -> "Longer work intervals after good form."; else -> null }),
            coachNotesFa = listOfNotNull(when { ease -> "امروز نوبت‌های کوتاه‌تر."; clean -> "پس از اجرای درست، نوبت‌های طولانی‌تر."; else -> null }),
            provenance = PlanProvenance(PlanSource.OFFLINE_COACH, "weekly-${day.name}-$date", now),
        ), alternatives)
    }
}

internal fun DayOfWeek.faTitle() = listOf("دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه", "شنبه", "یکشنبه")[ordinal]
internal fun DayOfWeek.title() = tr(name.lowercase().replaceFirstChar { it.uppercase() }, faTitle())
