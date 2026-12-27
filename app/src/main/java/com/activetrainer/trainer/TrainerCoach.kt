package com.activetrainer.trainer

import com.activetrainer.audio.MusicMood
import com.activetrainer.game.motion.CircuitSection
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.settings.AppSettings
import java.time.Year
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** How one step inside a personal trainer session completes. */
internal sealed interface PlannedStepMode {
    /** Complete [targetReps] clean reps to advance to rest/next step (with [maxSeconds] safety cap). */
    data class RepTarget(
        val targetReps: Int,
        val setNumber: Int,
        val totalSets: Int,
        val maxSeconds: Int = 90,
    ) : PlannedStepMode

    /** Hold good alignment for [targetSeconds] to complete the set. */
    data class HoldTarget(
        val targetSeconds: Int,
        val setNumber: Int,
        val totalSets: Int,
        val maxSeconds: Int = targetSeconds + 30,
    ) : PlannedStepMode

    /** Timed interval (warm-up, cardio conditioning, or cool-down stretch). */
    data class TimedWork(val workSeconds: Int) : PlannedStepMode

    /** Open camera baseline: perform as many clean reps as comfortable within [maxSeconds]. */
    data class BaselineReps(val maxSeconds: Int = 45) : PlannedStepMode

    /** Open camera baseline: hold steady alignment as long as comfortable within [maxSeconds]. */
    data class BaselineHold(val maxSeconds: Int = 60) : PlannedStepMode
}

internal data class PlannedStep(
    val index: Int,
    val exercise: CatalogExercise,
    val section: CircuitSection,
    val mode: PlannedStepMode,
    val restBeforeSeconds: Int,
    val goalTrack: GoalTrack? = null,
    val ladderStep: Int? = null,
) {
    val estimatedSeconds: Int
        get() = restBeforeSeconds + when (mode) {
            is PlannedStepMode.RepTarget -> (mode.targetReps * 3).coerceIn(15, mode.maxSeconds)
            is PlannedStepMode.HoldTarget -> mode.targetSeconds
            is PlannedStepMode.TimedWork -> mode.workSeconds
            is PlannedStepMode.BaselineReps -> mode.maxSeconds
            is PlannedStepMode.BaselineHold -> mode.maxSeconds
        }
}

/** A complete executable workout plan generated for one user profile. */
internal data class PlannedWorkout(
    val id: String = UUID.randomUUID().toString(),
    val profileId: String,
    val profileName: String,
    val mode: TrainerSessionMode,
    val titleEn: String,
    val titleFa: String,
    val focusSummaryEn: String,
    val focusSummaryFa: String,
    val steps: List<PlannedStep>,
    val substitutions: List<SafetySubstitution> = emptyList(),
    val coachNotesEn: List<String> = emptyList(),
    val coachNotesFa: List<String> = emptyList(),
    val provenance: PlanProvenance = PlanProvenance(),
) {
    /** The gentle programme for a heart patient. */
    val heart: Boolean get() = provenance.engineId == HeartPlan.ENGINE
    val title: String get() = tr(titleEn, titleFa)
    val focusSummary: String get() = tr(focusSummaryEn, focusSummaryFa)
    val coachNotes: List<String> get() = if (AppLocale.isPersian) coachNotesFa else coachNotesEn
    val estimatedMinutes: Int get() = ((steps.sumOf { it.estimatedSeconds } + 30) / 60).coerceAtLeast(1)
}

/** Result of evaluating a completed session against the profile's goals and history. */
data class AdaptationOutcome(
    val updatedProfile: UserProfile,
    val adaptationNoteEn: String,
    val adaptationNoteFa: String,
    val suggestedLimitations: Set<PhysicalLimitation> = emptySet(),
) {
    val adaptationNote: String get() = tr(adaptationNoteEn, adaptationNoteFa)
}

/**
 * Deterministic, sports-science-grounded offline personal trainer.
 *
 * Calibrates starting levels from age/sex/fitness/limitations (or real camera baseline measurements),
 * strictly filters contraindicated exercises with transparent safety substitutions,
 * respects recovery windows and deloads, and applies form-gated progressive overload.
 */
internal object TrainerCoach {
    private val SEC_WARMUP = CircuitSection("Warm-Up", "گرم‌کردن", 0xFFFBBF24.toInt(), MusicMood.ENERGY)
    private val SEC_GOAL = CircuitSection("Goal Focus", "تمرین هدف", 0xFFC8F04B.toInt(), MusicMood.POWER)
    private val SEC_SUPPORT = CircuitSection("Full-Body Support", "تمرین مکمل", 0xFF38BDF8.toInt(), MusicMood.ENERGY)
    private val SEC_COOLDOWN = CircuitSection("Cool-Down", "سردکردن", 0xFF60A5FA.toInt(), MusicMood.CALM)
    private val SEC_BASELINE = CircuitSection("Baseline Check", "ارزیابی سطح", 0xFF34D399.toInt(), MusicMood.ENERGY)

    /** Calibrates a brand-new or reset goal's starting ladder rung and working capacity safely. */
    fun calibrateInitialGoal(
        goal: PersonalGoal,
        profile: UserProfile,
        currentYear: Int = Year.now().value,
    ): PersonalGoal {
        if (!goal.track.isNumeric) return goal
        val age = profile.age(currentYear)
        val older = age != null && age >= 55
        val senior = age != null && age >= 65
        val lim = profile.limitations
        val highestSafe = ExerciseCatalog.highestSafeTier(goal.track, lim) ?: 0

        val (rawTier, rawCap) = when (goal.track) {
            GoalTrack.PUSH_UPS -> when {
                PhysicalLimitation.NO_FLOOR in lim || PhysicalLimitation.WRIST_PAIN in lim -> 0 to when (profile.fitnessLevel) {
                    FitnessLevel.BEGINNER -> if (senior) 5 else 6
                    FitnessLevel.INTERMEDIATE -> 8
                    FitnessLevel.ADVANCED -> 10
                }
                profile.fitnessLevel == FitnessLevel.BEGINNER || older -> when {
                    senior -> 0 to 5
                    PhysicalLimitation.KNEE_PAIN in lim -> 1 to 4
                    else -> 2 to if (profile.sex == BiologicalSex.FEMALE || older) 3 else 4
                }
                profile.fitnessLevel == FitnessLevel.INTERMEDIATE -> when {
                    PhysicalLimitation.SHOULDER_PAIN in lim -> 2 to 6
                    else -> 3 to if (profile.sex == BiologicalSex.FEMALE) 3 else 5
                }
                else -> 3 to if (profile.sex == BiologicalSex.FEMALE) 7 else 10
            }

            GoalTrack.SQUATS -> when {
                PhysicalLimitation.KNEE_PAIN in lim -> 0 to if (older) 6 else 8
                profile.fitnessLevel == FitnessLevel.BEGINNER || older -> (if (senior) 0 else 1) to if (older) 6 else 8
                profile.fitnessLevel == FitnessLevel.INTERMEDIATE -> 1 to 12
                else -> 1 to 16
            }

            GoalTrack.PLANK -> when {
                PhysicalLimitation.NO_FLOOR in lim -> 0 to 15
                PhysicalLimitation.KNEE_PAIN in lim -> 1 to if (profile.fitnessLevel == FitnessLevel.BEGINNER || older) 15 else 25
                profile.fitnessLevel == FitnessLevel.BEGINNER || PhysicalLimitation.LOWER_BACK_PAIN in lim || older -> 0 to 15
                profile.fitnessLevel == FitnessLevel.INTERMEDIATE -> 1 to 25
                else -> 1 to 40
            }

            else -> 0 to 0
        }

        val safeTier = rawTier.coerceIn(0, highestSafe)
        val safeCap = rawCap.coerceAtLeast(if (goal.track.isHoldSeconds) 10 else 1)
            .let { if (safeTier == ExerciseCatalog.ladder(goal.track).lastIndex) minOf(it, goal.targetValue) else it }

        return goal.copy(
            currentLadderStep = safeTier,
            currentCapacity = safeCap,
        )
    }

    /** Calibrates all goals on a newly created profile when not yet baselined. */
    fun calibrateProfile(profile: UserProfile, currentYear: Int = Year.now().value): UserProfile {
        val calibratedGoals = profile.goals.map { g ->
            if (g.baselineCompleted || g.bestAchieved > 0) g else calibrateInitialGoal(g, profile, currentYear)
        }
        return profile.copy(goals = calibratedGoals)
    }

    /** Builds a short, safe camera baseline test (1–3 benchmark exercises) tailored to the user's goals and limitations. */
    fun buildBaselinePlan(
        profile: UserProfile,
        settings: AppSettings,
        nowMs: Long = System.currentTimeMillis(),
    ): PlannedWorkout {
        require(!profile.heartCare) { "A heart patient is never tested to the limit" }
        val steps = ArrayList<PlannedStep>()
        val subs = ArrayList<SafetySubstitution>()
        val restSec = settings.trainerExerciseRestSeconds.coerceIn(10, 40)

        // Include numeric goals first; if the user only chose holistic goals, check squats + push-ups + plank safely.
        val numericTracks = profile.goals.filter { it.track.isNumeric }
        val targets = if (numericTracks.isNotEmpty()) {
            numericTracks
        } else {
            listOf(
                calibrateInitialGoal(PersonalGoal(track = GoalTrack.SQUATS), profile),
                calibrateInitialGoal(PersonalGoal(track = GoalTrack.PUSH_UPS), profile),
            )
        }

        // Quick 15-second warm-up march so joints aren't tested cold.
        val (warmEx, warmSub) = ExerciseCatalog.resolveSafe(ExerciseCatalog.get("march")!!, profile.limitations)
        warmSub?.let(subs::add)
        steps += PlannedStep(
            index = steps.size,
            exercise = warmEx,
            section = SEC_WARMUP,
            mode = PlannedStepMode.TimedWork(15),
            restBeforeSeconds = 0,
        )

        for (goal in targets.take(3)) {
            val resolved = ExerciseCatalog.resolveLadderExercise(goal.track, goal.currentLadderStep, profile.limitations) ?: continue
            val (ex, sub) = resolved
            sub?.let(subs::add)
            val mode = if (ex.isHold) PlannedStepMode.BaselineHold(45) else PlannedStepMode.BaselineReps(45)
            steps += PlannedStep(
                index = steps.size,
                exercise = ex,
                section = SEC_BASELINE,
                mode = mode,
                restBeforeSeconds = restSec,
                goalTrack = goal.track,
                ladderStep = ex.ladderTier ?: goal.currentLadderStep,
            )
        }

        return PlannedWorkout(
            profileId = profile.id,
            profileName = profile.name,
            mode = TrainerSessionMode.BASELINE,
            titleEn = "Fitness Baseline · ${profile.name}",
            titleFa = "ارزیابی سطح بدنی · ${profile.name}",
            focusSummaryEn = "Quick camera check to measure your real starting level",
            focusSummaryFa = "تست کوتاه با دوربین برای سنجش دقیق توان شروع شما",
            steps = steps,
            substitutions = subs.distinctBy { it.originalId to it.replacementId },
            coachNotesEn = listOf("Do as many clean reps as feel comfortable, then tap Next if you tire early."),
            coachNotesFa = listOf("تا جایی که با فرم درست و راحت می‌توانی انجام بده؛ هر وقت خسته شدی دکمه مرحله بعد را بزن."),
            provenance = PlanProvenance(PlanSource.OFFLINE_COACH, PlanProvenance.DEFAULT_ENGINE_ID, nowMs),
        )
    }

    /** Generates a personalized, safety-filtered, recovery-aware daily workout for [profile]. */
    fun buildDailyPlan(
        profile: UserProfile,
        history: List<WorkoutSessionRecord>,
        settings: AppSettings,
        nowMs: Long = System.currentTimeMillis(),
        currentYear: Int = Year.now().value,
    ): PlannedWorkout {
        if (profile.heartCare) return HeartPlan.build(profile, history, settings, nowMs)
        val lim = profile.limitations
        val steps = ArrayList<PlannedStep>()
        val subs = ArrayList<SafetySubstitution>()
        val notesEn = ArrayList<String>()
        val notesFa = ArrayList<String>()

        val setRest = settings.trainerSetRestSeconds.coerceIn(15, 120)
        val exRest = settings.trainerExerciseRestSeconds.coerceIn(10, 60)

        // Check days since last completed session for gentle comeback deload.
        val lastSession = history.maxByOrNull { it.completedAtMs }
        val daysSinceLast = lastSession?.let { ((nowMs - it.completedAtMs).coerceAtLeast(0L) / DAY_MS).toInt() }
        val deloadActive = daysSinceLast != null && daysSinceLast >= settings.trainerDeloadAfterDays
        if (deloadActive) {
            notesEn += "Welcome back after $daysSinceLast days — easing volume slightly today."
            notesFa += "خوش برگشتی پس از ${AppLocale.num(daysSinceLast)} روز — فشار تمرین امروز کمی ملایم‌تر تنظیم شد."
        }

        // Check which muscle groups were trained heavily within the last 20 hours for smart recovery.
        val recentGroups = history
            .filter { nowMs - it.completedAtMs in 0L..RECOVERY_WINDOW_MS && it.mode != TrainerSessionMode.BASELINE }
            .flatMap { rec -> rec.exercises.mapNotNull { ExerciseCatalog.get(it.exerciseId)?.recoveryGroup } }
            .toSet()

        // Check recent pain areas from last 2 sessions to proactively protect those joints.
        val recentPain = history.take(2).flatMap { it.painAreas }.toSet()
        val effectiveLimitations = lim + recentPain
        if (recentPain.isNotEmpty()) {
            val painTextEn = recentPain.joinToString(", ") { it.shortLabel }
            notesEn += "Protecting recently reported sensitive area ($painTextEn)."
            notesFa += "به‌دلیل گزارش درد اخیر ($painTextEn)، حرکات پرفشار آن ناحیه حذف شدند."
        }

        val age = profile.age(currentYear)
        val warmSeconds = if (profile.preferredMinutes <= 10) 20 else 25
        val restScale = if (age != null && age >= 55) 1.15f else 1f
        val effectiveSetRest = (setRest * restScale).roundToInt().coerceIn(15, 120)

        // 1) Warm-Up (2 dynamic safe moves)
        val warmCandidates = listOf("march", "arms_open", "side_steps", "knees_to_hands")
        val chosenWarm = ArrayList<CatalogExercise>()
        for (id in warmCandidates) {
            if (chosenWarm.size >= 2) break
            val raw = ExerciseCatalog.get(id) ?: continue
            val (safe, sub) = ExerciseCatalog.resolveSafe(raw, effectiveLimitations)
            if (chosenWarm.none { it.id == safe.id }) {
                chosenWarm += safe
                sub?.let(subs::add)
            }
        }
        chosenWarm.forEachIndexed { i, ex ->
            steps += PlannedStep(
                index = steps.size,
                exercise = ex,
                section = SEC_WARMUP,
                mode = PlannedStepMode.TimedWork(warmSeconds),
                restBeforeSeconds = if (i == 0) 0 else 10,
            )
        }

        // 2) Main Goal Blocks (progressive set-and-rep / hold targets!)
        val baseSets = when {
            deloadActive -> 2
            profile.preferredMinutes <= 10 -> 2
            profile.preferredMinutes >= 30 -> 4
            else -> 3
        }
        val usedExerciseIds = chosenWarm.mapTo(HashSet()) { it.id }

        val numericGoals = profile.goals.filter { it.track.isNumeric }
        for (goal in numericGoals) {
            val resolved = ExerciseCatalog.resolveLadderExercise(goal.track, goal.currentLadderStep, effectiveLimitations) ?: continue
            val (ex, sub) = resolved
            sub?.let(subs::add)
            usedExerciseIds += ex.id

            val recovering = ex.recoveryGroup in recentGroups
            val setsCount = if (recovering) max(2, baseSets - 1) else baseSets
            if (recovering) {
                notesEn += "${ex.title} trained recently — lighter technique volume today for recovery."
                notesFa += "حرکت ${ex.title} اخیراً انجام شده — امروز با حجم سبک‌تر و تمرکز روی فرم اجرا می‌شود."
            }

            val baseCap = goal.currentCapacity.coerceAtLeast(if (ex.isHold) 10 else 1)
            val multiplier = when {
                deloadActive && recovering -> 0.70f
                deloadActive -> 0.80f
                recovering -> 0.75f
                else -> 1.0f
            }
            val workingTarget = if (ex.isHold) {
                ((baseCap * multiplier) / 5f).roundToInt().coerceAtLeast(2) * 5
            } else if (goal.track.isHoldSeconds) {
                // Hold goal safely substituted with a standing rep exercise (e.g. NO_FLOOR): map hold seconds to clean reps.
                ((baseCap / 2f) * multiplier).roundToInt().coerceIn(6, 15)
            } else {
                max(1, (baseCap * multiplier).roundToInt())
            }

            repeat(setsCount) { setIdx ->
                val mode = if (ex.isHold) {
                    PlannedStepMode.HoldTarget(
                        targetSeconds = workingTarget,
                        setNumber = setIdx + 1,
                        totalSets = setsCount,
                        maxSeconds = workingTarget + 35,
                    )
                } else {
                    PlannedStepMode.RepTarget(
                        targetReps = workingTarget,
                        setNumber = setIdx + 1,
                        totalSets = setsCount,
                        maxSeconds = (workingTarget * 5 + 30).coerceIn(45, 180),
                    )
                }
                steps += PlannedStep(
                    index = steps.size,
                    exercise = ex,
                    section = SEC_GOAL,
                    mode = mode,
                    restBeforeSeconds = if (setIdx == 0) exRest else effectiveSetRest,
                    goalTrack = goal.track,
                    ladderStep = ex.ladderTier ?: goal.currentLadderStep,
                )
            }
        }

        // 3) Complementary / Holistic Goal Support Block
        val supportCandidates = supportExercisesFor(profile.goals, effectiveLimitations, recentGroups)
        val budgetSeconds = profile.preferredMinutes * 60
        val coolDownReserve = 60
        val supportWorkSec = if (profile.preferredMinutes <= 10) 25 else 35

        for (candidateId in supportCandidates) {
            if (steps.sumOf { it.estimatedSeconds } + coolDownReserve + supportWorkSec + exRest > budgetSeconds && steps.size >= 5) {
                break
            }
            val raw = ExerciseCatalog.get(candidateId) ?: continue
            val (safe, sub) = ExerciseCatalog.resolveSafe(raw, effectiveLimitations)
            if (safe.id in usedExerciseIds) continue
            sub?.let(subs::add)
            usedExerciseIds += safe.id

            val mode = when {
                safe.isHold -> PlannedStepMode.HoldTarget(
                    targetSeconds = if (profile.fitnessLevel == FitnessLevel.BEGINNER) 20 else 30,
                    setNumber = 1,
                    totalSets = 1,
                )
                safe.role == ExerciseRole.PRIMARY_STRENGTH || safe.role == ExerciseRole.CORE -> {
                    val reps = when (profile.fitnessLevel) {
                        FitnessLevel.BEGINNER -> (safe.defaultReps * 0.75f).roundToInt().coerceAtLeast(5)
                        FitnessLevel.INTERMEDIATE -> safe.defaultReps
                        FitnessLevel.ADVANCED -> (safe.defaultReps * 1.25f).roundToInt()
                    }
                    PlannedStepMode.RepTarget(targetReps = reps, setNumber = 1, totalSets = 1)
                }
                else -> PlannedStepMode.TimedWork(supportWorkSec)
            }
            steps += PlannedStep(
                index = steps.size,
                exercise = safe,
                section = SEC_SUPPORT,
                mode = mode,
                restBeforeSeconds = exRest,
            )
        }

        // More rounds of the same moves, up to the time the person chose; someone who was away for long gets just one.
        val round = steps.filter { it.section == SEC_SUPPORT }
        if (!deloadActive) for (step in generateSequence(round) { it }.takeWhile { it.isNotEmpty() }.flatten()) {
            if (steps.sumOf { it.estimatedSeconds } + coolDownReserve + step.estimatedSeconds > budgetSeconds) break
            steps += step.copy(index = steps.size)
        }

        // 4) Cool-Down (2 gentle safe stretches)
        val coolCandidates = listOf("open_arms", "lift_up", "forward_fold")
        var coolAdded = 0
        for (id in coolCandidates) {
            if (coolAdded >= 2) break
            val raw = ExerciseCatalog.get(id) ?: continue
            val (safe, sub) = ExerciseCatalog.resolveSafe(raw, effectiveLimitations)
            if (steps.any { it.section == SEC_COOLDOWN && it.exercise.id == safe.id }) continue
            sub?.let(subs::add)
            steps += PlannedStep(
                index = steps.size,
                exercise = safe,
                section = SEC_COOLDOWN,
                mode = PlannedStepMode.TimedWork(20),
                restBeforeSeconds = 10,
            )
            coolAdded++
        }

        val primaryTitleEn = numericGoals.firstOrNull()?.let { g ->
            val rung = ExerciseCatalog.resolveLadderExercise(g.track, g.currentLadderStep, effectiveLimitations)?.first
            if (rung != null) "${rung.title} & Full-Body" else g.track.title
        } ?: profile.primaryGoal?.track?.title ?: "Personal Workout"

        val focusEn = buildFocusSummary(profile, steps, persian = false)
        val focusFa = buildFocusSummary(profile, steps, persian = true)

        return PlannedWorkout(
            profileId = profile.id,
            profileName = profile.name,
            mode = TrainerSessionMode.DAILY_PLAN,
            titleEn = "Today's Plan · ${profile.name}",
            titleFa = "برنامهٔ امروز · ${profile.name}",
            focusSummaryEn = if (focusEn.isNotBlank()) focusEn else primaryTitleEn,
            focusSummaryFa = if (focusFa.isNotBlank()) focusFa else "تمرین شخصی‌سازی‌شده",
            steps = steps,
            substitutions = subs.distinctBy { it.originalId to it.replacementId },
            coachNotesEn = notesEn,
            coachNotesFa = notesFa,
            provenance = PlanProvenance(PlanSource.OFFLINE_COACH, PlanProvenance.DEFAULT_ENGINE_ID, nowMs),
        )
    }

    /**
     * Evaluates a completed session + optional post-session RPE/pain feedback, returning the updated
     * profile (with adapted ladder steps & capacities) and a clear bilingual explanation of why.
     */
    fun evaluateCompletedSession(
        profile: UserProfile,
        record: WorkoutSessionRecord,
        rpe: SessionRpe?,
        painAreas: Set<PhysicalLimitation>,
        settings: AppSettings,
        nowMs: Long = System.currentTimeMillis(),
        history: List<WorkoutSessionRecord> = emptyList(),
    ): AdaptationOutcome {
        if (record.provenance.engineId == HeartPlan.ENGINE) return HeartPlan.evaluate(profile, record, rpe, painAreas, settings, nowMs, history)
        val formBar = settings.trainerGoodFormThresholdPercent / 100f
        val stepPct = settings.trainerProgressionStepPercent / 100f
        val updatedGoals = ArrayList<PersonalGoal>(profile.goals.size)
        val notesEn = ArrayList<String>()
        val notesFa = ArrayList<String>()

        for (goal in profile.goals) {
            if (!goal.track.isNumeric) {
                updatedGoals += goal
                continue
            }
            val logs = record.exercises.filter { it.goalTrack == goal.track }
            if (logs.isEmpty()) {
                updatedGoals += goal
                continue
            }
            val ladder = ExerciseCatalog.ladder(goal.track)
            val maxTier = ExerciseCatalog.highestSafeTier(goal.track, profile.limitations + painAreas) ?: 0
            val performedTier = (logs.last().ladderStep ?: goal.currentLadderStep).coerceIn(0, ladder.lastIndex.coerceAtLeast(0))
            val performedEx = ladder.getOrNull(performedTier)
            val isHold = goal.track.isHoldSeconds

            if (record.mode == TrainerSessionMode.BASELINE) {
                val measured = if (isHold) {
                    logs.maxOf { it.completedHoldSeconds }
                } else {
                    logs.maxOf { it.completedReps }
                }
                val (newTier, newCap, noteEn, noteFa) = when {
                    measured <= 0 && performedTier > 0 -> {
                        val downTier = (performedTier - 1).coerceAtLeast(0)
                        val downEx = ladder[downTier]
                        val cap = if (isHold) 15 else 4
                        Quad(
                            downTier,
                            cap,
                            "${goal.track.title}: starting with ${downEx.title} ($cap/set) to build clean strength.",
                            "${goal.track.title}: شروع با ${downEx.title} (${AppLocale.num(cap)} در هر ست) برای ساخت پایهٔ قوی.",
                        )
                    }
                    performedEx != null && measured >= performedEx.graduationThreshold && performedTier < maxTier -> {
                        val upTier = performedTier + 1
                        val upEx = ladder[upTier]
                        val cap = if (isHold) 20 else 4
                        Quad(
                            upTier,
                            cap,
                            "${goal.track.title}: strong baseline ($measured)! Starting on ${upEx.title} at $cap/set.",
                            "${goal.track.title}: ارزیابی عالی (${AppLocale.num(measured)})! شروع از ${upEx.title} با ${AppLocale.num(cap)} در هر ست.",
                        )
                    }
                    else -> {
                        val working = if (isHold) {
                            ((measured * 0.75f) / 5f).roundToInt().coerceAtLeast(2) * 5
                        } else {
                            max(1, (measured * 0.75f).roundToInt())
                        }
                        Quad(
                            performedTier,
                            working,
                            "${goal.track.title}: measured $measured — starting working sets at $working/set.",
                            "${goal.track.title}: رکورد ثبت‌شده ${AppLocale.num(measured)} — شروع ست‌های تمرینی از ${AppLocale.num(working)}.",
                        )
                    }
                }
                val isTop = performedTier >= ladder.lastIndex
                updatedGoals += goal.copy(
                    currentLadderStep = newTier,
                    currentCapacity = newCap,
                    bestAchieved = max(goal.bestAchieved, measured),
                    bestStandardAchieved = if (isTop) max(goal.bestStandardAchieved, measured) else goal.bestStandardAchieved,
                    baselineCompleted = true,
                    updatedAtMs = nowMs,
                )
                notesEn += noteEn
                notesFa += noteFa
                continue
            }

            // Regular progressive daily session
            val totalTarget = if (isHold) logs.sumOf { it.targetHoldSeconds } else logs.sumOf { it.targetReps }
            val totalDone = if (isHold) logs.sumOf { it.completedHoldSeconds } else logs.sumOf { it.completedReps }
            val maxSetDone = if (isHold) logs.maxOf { it.completedHoldSeconds } else logs.maxOf { it.completedReps }
            val judged = logs.sumOf { it.judgedReps }
            val good = logs.sumOf { it.goodFormReps }
            val formShare = if (judged > 0) good.toFloat() / judged.toFloat() else 1f
            val formPct = (formShare * 100f).roundToInt()
            val completionRatio = if (totalTarget > 0) totalDone.toFloat() / totalTarget.toFloat() else 1f
            val allCleanSets = logs.none { it.stoppedEarly } && completionRatio >= 0.95f
            val isTop = performedTier >= ladder.lastIndex

            val painBlocksThis = rpe == SessionRpe.PAIN &&
                (painAreas.isEmpty() || (performedEx != null && (performedEx.contraindications.any { it in painAreas } || performedEx.cautions.any { it in painAreas })))

            var nextTier = performedTier
            var nextCap = goal.currentCapacity

            when {
                painBlocksThis -> {
                    if (performedTier > 0) {
                        nextTier = performedTier - 1
                        nextCap = if (isHold) 15 else max(3, (goal.currentCapacity * 0.8f).roundToInt())
                        val safer = ladder[nextTier]
                        notesEn += "${goal.track.title}: stepping back to ${safer.title} to keep joints safe."
                        notesFa += "${goal.track.title}: برای حفظ سلامت مفاصل، به حرکت سبک‌تر ${safer.title} برمی‌گردیم."
                    } else {
                        nextCap = if (isHold) max(10, goal.currentCapacity - 5) else max(1, (goal.currentCapacity * 0.75f).roundToInt())
                        notesEn += "${goal.track.title}: easing target to $nextCap next time after pain feedback."
                        notesFa += "${goal.track.title}: پس از گزارش درد، هدف بعدی به ${AppLocale.num(nextCap)} کاهش یافت."
                    }
                }

                allCleanSets && formShare >= formBar && (rpe == null || rpe == SessionRpe.TOO_EASY || rpe == SessionRpe.JUST_RIGHT) -> {
                    val increment = if (isHold) {
                        val baseInc = ((goal.currentCapacity * stepPct) / 5f).roundToInt().coerceAtLeast(1) * 5
                        if (rpe == SessionRpe.TOO_EASY) baseInc + 5 else baseInc
                    } else {
                        val baseInc = max(1, (goal.currentCapacity * stepPct).roundToInt())
                        if (rpe == SessionRpe.TOO_EASY) baseInc + 1 else baseInc
                    }
                    val bumped = goal.currentCapacity + increment
                    val canPromote = performedEx != null && bumped >= performedEx.graduationThreshold && performedTier < maxTier
                    if (canPromote) {
                        nextTier = performedTier + 1
                        val nextEx = ladder[nextTier]
                        nextCap = if (isHold) 20 else 3
                        notesEn += "Level up! ${performedEx.title} mastered ($formPct% form) → next: ${nextEx.title} ($nextCap/set)."
                        notesFa += "ارتقای سطح! تسلط بر ${performedEx.title} (فرم ${AppLocale.num(formPct)}٪) ← حرکت بعدی: ${nextEx.title} (${AppLocale.num(nextCap)} در هر ست)."
                    } else {
                        val capLimit = if (isTop) max(goal.targetValue, bumped) else bumped
                        nextCap = bumped.coerceAtMost(capLimit)
                        notesEn += "${goal.track.title}: $formPct% form — next session increases from ${goal.currentCapacity} to $nextCap/set."
                        notesFa += "${goal.track.title}: فرم ${AppLocale.num(formPct)}٪ — جلسهٔ بعدی از ${AppLocale.num(goal.currentCapacity)} به ${AppLocale.num(nextCap)} در هر ست افزایش می‌یابد."
                    }
                }

                completionRatio >= 0.80f -> {
                    // Completed most of it, either felt hard or form was below bar -> consolidate!
                    nextCap = goal.currentCapacity
                    if (formShare < formBar) {
                        notesEn += "${goal.track.title}: holding at $nextCap/set until form reaches ${settings.trainerGoodFormThresholdPercent}% (today: $formPct%)."
                        notesFa += "${goal.track.title}: تثبیت روی ${AppLocale.num(nextCap)} تا فرم به ${AppLocale.num(settings.trainerGoodFormThresholdPercent)}٪ برسد (امروز: ${AppLocale.num(formPct)}٪)."
                    } else {
                        notesEn += "${goal.track.title}: strong effort — repeating $nextCap/set next time to lock in strength."
                        notesFa += "${goal.track.title}: تلاش عالی — تکرار ${AppLocale.num(nextCap)} در جلسهٔ بعد برای تثبیت قدرت."
                    }
                }

                else -> {
                    // Auto-adjust down to real observed capacity so next session is achievable.
                    val avgDone = (totalDone.toFloat() / logs.size.coerceAtLeast(1)).roundToInt()
                    nextCap = if (isHold) {
                        ((avgDone / 5f).roundToInt().coerceAtLeast(2) * 5).coerceAtMost(goal.currentCapacity)
                    } else {
                        max(1, avgDone).coerceAtMost(max(1, goal.currentCapacity - 1))
                    }
                    notesEn += "${goal.track.title}: adjusted next target to $nextCap/set to match today's capacity."
                    notesFa += "${goal.track.title}: هدف جلسهٔ بعد متناسب با توان امروز روی ${AppLocale.num(nextCap)} تنظیم شد."
                }
            }

            val cleanBest = if (judged == 0 || formShare >= 0.5f) maxSetDone else 0
            updatedGoals += goal.copy(
                currentLadderStep = nextTier,
                currentCapacity = nextCap,
                bestAchieved = max(goal.bestAchieved, cleanBest),
                bestStandardAchieved = if (isTop) max(goal.bestStandardAchieved, cleanBest) else goal.bestStandardAchieved,
                updatedAtMs = nowMs,
            )
        }

        val finalNoteEn = notesEn.joinToString(" ").ifBlank {
            when (rpe) {
                SessionRpe.TOO_EASY -> "Session felt easy — next plan will turn up the pace slightly."
                SessionRpe.HARD -> "Great grit! Keeping the next session steady while you build stamina."
                SessionRpe.PAIN -> "Noted your discomfort — the next plan will avoid stress on sensitive joints."
                else -> "Session logged! Keep up the consistency."
            }
        }
        val finalNoteFa = notesFa.joinToString(" ").ifBlank {
            when (rpe) {
                SessionRpe.TOO_EASY -> "تمرین راحت بود — جلسهٔ بعدی کمی چالشی‌تر تنظیم می‌شود."
                SessionRpe.HARD -> "عالی جنگیدی! جلسهٔ بعدی با همین شدت حفظ می‌شود تا استقامت تثبیت شود."
                SessionRpe.PAIN -> "گزارش درد ثبت شد — برنامهٔ بعدی فشار روی ناحیهٔ حساس را حذف می‌کند."
                else -> "تمرین با موفقیت ثبت شد! تداوم رمز پیشرفت است."
            }
        }

        val updatedProfile = profile.copy(
            goals = updatedGoals,
            baselineDone = profile.baselineDone || record.mode == TrainerSessionMode.BASELINE,
            lastActiveAtMs = nowMs,
        )
        return AdaptationOutcome(
            updatedProfile = updatedProfile,
            adaptationNoteEn = finalNoteEn,
            adaptationNoteFa = finalNoteFa,
            suggestedLimitations = if (rpe == SessionRpe.PAIN) painAreas - profile.limitations else emptySet(),
        )
    }

    private fun supportExercisesFor(
        goals: List<PersonalGoal>,
        limitations: Set<PhysicalLimitation>,
        recentGroups: Set<RecoveryGroup>,
    ): List<String> {
        val list = LinkedHashSet<String>()
        for (g in goals) {
            when (g.track) {
                GoalTrack.BACK_CORE_CARE -> list += listOf("hip_bridge", "bird_dog", "tabletop_toe_tap", "knee_plank")
                GoalTrack.KNEE_STRENGTH -> list += listOf("hip_bridge", "half_squat", "hamstring_curls", "donkey_kick")
                GoalTrack.DESK_MOBILITY -> list += listOf("arms_open", "dip_and_reach", "standing_knee_to_elbow", "back_extension_pull")
                GoalTrack.FAT_BURN_CARDIO -> list += listOf("jumping_jack", "straight_punches", "stars", "hamstring_curls", "slow_burpee")
                GoalTrack.GENERAL_FITNESS -> list += listOf("bodyweight_squat", "standing_knee_to_elbow", "straight_punches", "hip_bridge", "stars")
                GoalTrack.PUSH_UPS -> list += listOf("bodyweight_squat", "hip_bridge", "standing_knee_to_elbow", "arms_open")
                GoalTrack.SQUATS -> list += listOf("incline_push_up", "hip_bridge", "standing_knee_to_elbow", "hamstring_curls")
                GoalTrack.PLANK -> list += listOf("hip_bridge", "bodyweight_squat", "bird_dog", "straight_punches")
            }
        }
        // Always include balanced backup candidates in case limitations filter out earlier choices.
        list += listOf("stars", "straight_punches", "hamstring_curls", "standing_knee_to_elbow", "hip_bridge", "dip_and_reach")
        // De-prioritize muscle groups heavily trained in the last 20h so daily sessions stay fresh.
        return list.sortedBy { id ->
            val ex = ExerciseCatalog.get(id)
            val recentlyWorked = if (ex != null && ex.recoveryGroup in recentGroups) 1 else 0
            val unsafe = if (ex != null && !ex.isSafeFor(limitations)) 2 else 0
            unsafe + recentlyWorked
        }
    }

    private fun buildFocusSummary(profile: UserProfile, steps: List<PlannedStep>, persian: Boolean): String {
        val goalSteps = steps.filter { it.section == SEC_GOAL }
        if (goalSteps.isEmpty()) {
            return profile.goals.joinToString(if (persian) " · " else " · ") { it.track.title }
        }
        val grouped = goalSteps.groupBy { it.exercise.id }
        return grouped.values.take(2).joinToString(" · ") { setList ->
            val first = setList.first()
            val sets = setList.size
            val exName = first.exercise.title
            when (val m = first.mode) {
                is PlannedStepMode.RepTarget -> if (persian) {
                    "$exName (${AppLocale.num(sets)}×${AppLocale.num(m.targetReps)})"
                } else {
                    "$exName (${sets}×${m.targetReps})"
                }
                is PlannedStepMode.HoldTarget -> if (persian) {
                    "$exName (${AppLocale.num(sets)}×${AppLocale.num(m.targetSeconds)} ث)"
                } else {
                    "$exName (${sets}×${m.targetSeconds}s)"
                }
                else -> exName
            }
        }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    private const val DAY_MS = 24L * 60L * 60L * 1000L
    private const val RECOVERY_WINDOW_MS = 20L * 60L * 60L * 1000L
}
