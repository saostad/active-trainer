package com.activetrainer.trainer

import com.activetrainer.game.GameKind
import com.activetrainer.game.motion.CoachMemory
import com.activetrainer.i18n.tr
import com.activetrainer.settings.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.DayOfWeek
import java.time.Instant
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.roundToInt

/** Pending post-session check-in awaiting the user's 1-tap RPE / pain response. */
data class PendingCheckIn(
    val profileId: String,
    val record: WorkoutSessionRecord,
    val preliminaryOutcome: AdaptationOutcome,
)

/**
 * Unified Personal Trainer service shared by UI, offline coach, and any future external AI/MCP client.
 *
 * Owns profile calibration, daily plan generation, session persistence, and adaptive progression
 * so screens and tools hold no business logic.
 */
class TrainerService(
    val repository: TrainerRepository,
    private val clock: () -> Long = System::currentTimeMillis,
    private val currentYear: () -> Int = { Year.now().value },
) {
    /** Which moves the active person, or the guests together, already had explained in full. */
    val coachMemory: CoachMemory = object : CoachMemory {
        override fun timesExplained(family: String): Int = repository.timesExplained(family)
        override fun markExplained(family: String) = repository.markExplained(family)
    }

    private val _pendingCheckIn = MutableStateFlow<PendingCheckIn?>(null)
    val pendingCheckIn: StateFlow<PendingCheckIn?> = _pendingCheckIn.asStateFlow()

    private val _lastAdaptation = MutableStateFlow<AdaptationOutcome?>(null)
    val lastAdaptation: StateFlow<AdaptationOutcome?> = _lastAdaptation.asStateFlow()

    /**
     * Creates or updates a profile, calibrating new numeric goals safely before saving. [storePhoto] stores a newly
     * picked picture and returns its name; it is only called for a profile that can be saved.
     */
    fun saveProfile(profile: UserProfile, selectAfterSave: Boolean = true, storePhoto: (() -> String?)? = null): String? {
        val calibrated = TrainerCoach.calibrateProfile(profile, currentYear())
        if (storePhoto == null) return repository.saveProfile(calibrated, selectAfterSave = selectAfterSave)
        ProfileValidator.validate(calibrated, currentYear())?.let { return it }
        val photo = storePhoto() ?: return tr("The photo could not be saved.", "ذخیرهٔ عکس ممکن نشد.")
        return repository.saveProfile(calibrated.copy(photo = photo), selectAfterSave = selectAfterSave)
            ?.also { repository.onPhotoUnused(photo) }
    }

    /** The free sessions [profile] can choose from. */
    fun suitableSessions(profile: UserProfile, settings: AppSettings): List<GameKind> =
        SuitableSessions.of(profile, settings, YearMonth.from(Instant.ofEpochMilli(clock()).atZone(ZoneId.systemDefault())))

    internal fun saveChoices(personId: String, choices: WorkoutChoices): String? {
        val person = repository.activeProfile?.takeIf { it.id == personId && !it.heartCare }
            ?: return tr("Select your profile again.", "دوباره پروفایل را انتخاب کن.")
        if (choices.days.isEmpty() || choices.minutes !in ProfileValidator.ALLOWED_DURATIONS ||
            choices.swaps.values.any { ExerciseCatalog.get(it) == null } ||
            choices.manual.values.flatten().any { it.isBlank() || '\n' in it || '|' in it }) {
            return tr("Check your workout choices.", "انتخاب‌های تمرین را بررسی کن.")
        }
        return repository.saveProfile(person.copy(
            workoutPreferences = choices.encode(),
            daysPerWeek = if (choices.scheduled) choices.days.size else person.daysPerWeek,
        ))
    }

    internal fun buildWorkout(person: UserProfile, choices: WorkoutChoices, day: DayOfWeek, settings: AppSettings) =
        WorkoutBuilder.build(person, choices, day, historyFor(person), settings, clock())

    private fun historyFor(person: UserProfile) = if (repository.activeProfile?.id == person.id)
        repository.activeSessions.value else repository.sessionsFor(person.id)

    internal fun logReferenceSet(personId: String, move: ReferenceExercise, reps: Int, kg: Float?, comfortable: Boolean): Boolean {
        val person = repository.activeProfile?.takeIf { it.id == personId && !it.heartCare } ?: return false
        if (reps <= 0 || kg != null && (!kg.isFinite() || kg <= 0f) || move.gear == "dumbbell" && kg == null) return false
        val now = clock()
        return repository.recordSession(WorkoutSessionRecord(
            profileId = person.id, startedAtMs = now, completedAtMs = now, sessionTitle = move.name,
            mode = TrainerSessionMode.FREE_SESSION, totalReps = reps, goodFormPercent = null, durationMs = 0,
            provenance = PlanProvenance(PlanSource.HUMAN, "manual-set", now),
            rpe = if (comfortable) SessionRpe.JUST_RIGHT else SessionRpe.HARD,
            exercises = listOf(ExerciseLogEntry(move.key, completedReps = reps, loadKg = kg,
                referenceMuscles = EnumSetCodec.encode(move.groups))),
        ))
    }

    internal fun buildTodayPlan(profile: UserProfile, settings: AppSettings): PlannedWorkout {
        val history = historyFor(profile)
        if (!profile.heartCare && profile.workoutPreferences["scheduled"] == "true") {
            val day = Instant.ofEpochMilli(clock()).atZone(ZoneId.systemDefault()).dayOfWeek
            val choices = WorkoutChoices.of(profile)
            val rest = day !in choices.days
            if (!rest) buildWorkout(profile, choices, day, settings)?.let { return it.workout }
            return PlannedWorkout(
                profileId = profile.id, profileName = profile.name, mode = TrainerSessionMode.DAILY_PLAN,
                titleEn = "My week", titleFa = "هفتهٔ من",
                focusSummaryEn = if (rest) "Rest day" else "No compatible workout. Review your choices.",
                focusSummaryFa = if (rest) "روز استراحت" else "تمرین سازگار نیست. انتخاب‌ها را بررسی کن.",
                steps = emptyList(), provenance = PlanProvenance(PlanSource.HUMAN, "review-week", clock()),
            )
        }
        return TrainerCoach.buildDailyPlan(profile, history, settings, nowMs = clock(), currentYear = currentYear())
    }

    internal fun buildBaselinePlan(profile: UserProfile, settings: AppSettings): PlannedWorkout =
        TrainerCoach.buildBaselinePlan(profile, settings, nowMs = clock())

    /**
     * Records a completed personal workout immediately (so progress is never lost if the app closes),
     * and opens the 1-tap check-in for RPE/pain refinement.
     */
    fun onPersonalSessionCompleted(
        record: WorkoutSessionRecord,
        settings: AppSettings,
    ): PendingCheckIn? {
        val profile = repository.profiles.value.firstOrNull { it.id == record.profileId } ?: return null
        val preliminary = TrainerCoach.evaluateCompletedSession(
            profile = profile,
            record = record,
            rpe = null,
            painAreas = emptySet(),
            settings = settings,
            nowMs = clock(),
            history = repository.sessionsFor(profile.id),
        )
        val initialSaved = record.copy(
            adaptationNoteEn = preliminary.adaptationNoteEn,
            adaptationNoteFa = preliminary.adaptationNoteFa,
        )
        repository.recordSession(initialSaved)
        // Baseline sessions commit their calibrated profile immediately; daily sessions wait for RPE or commit on dismiss.
        if (record.mode == TrainerSessionMode.BASELINE) {
            repository.saveProfile(preliminary.updatedProfile, selectAfterSave = false)
            _lastAdaptation.value = preliminary
        }
        val checkIn = PendingCheckIn(profile.id, initialSaved, preliminary)
        _pendingCheckIn.value = checkIn
        return checkIn
    }

    /** Applies the user's 1-tap RPE/pain feedback, updates goals & history, and clears the check-in modal. */
    fun submitCheckIn(
        rpe: SessionRpe,
        painAreas: Set<PhysicalLimitation>,
        addPainToProfileLimitations: Boolean,
        settings: AppSettings,
    ): AdaptationOutcome? {
        val pending = _pendingCheckIn.value ?: return null
        val baseProfile = repository.profiles.value.firstOrNull { it.id == pending.profileId } ?: return null
        val outcome = TrainerCoach.evaluateCompletedSession(
            profile = baseProfile,
            record = pending.record,
            rpe = rpe,
            painAreas = painAreas,
            settings = settings,
            nowMs = clock(),
            history = repository.sessionsFor(pending.profileId),
        )
        val finalProfile = if (addPainToProfileLimitations && painAreas.isNotEmpty()) {
            outcome.updatedProfile.copy(limitations = outcome.updatedProfile.limitations + painAreas)
        } else {
            outcome.updatedProfile
        }
        repository.saveProfile(finalProfile, selectAfterSave = false)
        repository.updateSessionFeedback(
            profileId = pending.profileId,
            sessionId = pending.record.id,
            rpe = rpe,
            painAreas = painAreas,
            adaptationNoteEn = outcome.adaptationNoteEn,
            adaptationNoteFa = outcome.adaptationNoteFa,
        )
        _lastAdaptation.value = outcome
        _pendingCheckIn.value = null
        return outcome
    }

    /** Commits the default objective adaptation when the user skips/closes the check-in without tapping an RPE. */
    fun dismissCheckIn() {
        val pending = _pendingCheckIn.value ?: return
        if (pending.record.mode != TrainerSessionMode.BASELINE) {
            val adapted = pending.preliminaryOutcome.updatedProfile
            // The profile may have been edited since the session ended.
            repository.profiles.value.firstOrNull { it.id == pending.profileId }?.let {
                repository.saveProfile(it.copy(goals = adapted.goals, heartLevel = adapted.heartLevel), selectAfterSave = false)
            }
            _lastAdaptation.value = pending.preliminaryOutcome
        }
        _pendingCheckIn.value = null
    }

    /**
     * Logs a classic free session (e.g. Yoga Flow, Knee Care) under the active profile's history, with what was done
     * in each of its moves. Returns the record, or null when nobody is signed in or it was too short to keep.
     */
    fun recordFreeSession(
        kind: GameKind,
        startedAtMs: Long,
        durationMs: Long,
        totalReps: Int = 0,
        exercises: List<ExerciseLogEntry> = emptyList(),
        painBefore: Int? = null,
    ): WorkoutSessionRecord? {
        val active = repository.activeProfile ?: return null
        if (durationMs < 5_000L) return null
        require(painBefore == null || painBefore in PainScale.RANGE) { "Pain must be ${PainScale.RANGE}, was $painBefore" }
        val now = clock()
        val judged = exercises.sumOf { it.judgedReps }
        val record = WorkoutSessionRecord(
            profileId = active.id,
            startedAtMs = startedAtMs,
            completedAtMs = now,
            sessionTitle = kind.title,
            mode = TrainerSessionMode.FREE_SESSION,
            totalReps = totalReps,
            goodFormPercent = if (judged > 0) (exercises.sumOf { it.goodFormReps } * 100f / judged).roundToInt().coerceIn(0, 100) else null,
            durationMs = durationMs,
            provenance = PlanProvenance(PlanSource.HUMAN, "free-session", now),
            exercises = exercises,
            painBefore = painBefore,
            gameKind = kind,
        )
        return record.takeIf { repository.recordSession(it) }
    }

    /** Stores how much it hurts after [session]. */
    fun recordPainAfter(session: WorkoutSessionRecord, after: Int): Boolean {
        require(after in PainScale.RANGE) { "Pain must be ${PainScale.RANGE}, was $after" }
        return repository.updateSessionPain(session.profileId, session.id, session.painBefore, after)
    }

    fun clearLastAdaptation() {
        _lastAdaptation.value = null
    }
}
