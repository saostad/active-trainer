package com.activetrainer.trainer

import com.activetrainer.game.GameKind
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import java.time.Year
import java.time.YearMonth
import java.util.UUID

/** Optional biological sex used only for gentle baseline calibration when a camera test has not been run yet. */
enum class BiologicalSex(private val enLabel: String, private val faLabel: String) {
    UNSPECIFIED("Prefer not to say", "ترجیح می‌دهم نگویم"),
    FEMALE("Female", "زن"),
    MALE("Male", "مرد");

    val label: String get() = tr(enLabel, faLabel)
}

/** Self-reported starting fitness level before a camera baseline refines exact numbers. */
enum class FitnessLevel(private val enLabel: String, private val faLabel: String) {
    BEGINNER("Beginner", "مبتدی"),
    INTERMEDIATE("Intermediate", "متوسط"),
    ADVANCED("Active / Fit", "پیشرفته / آماده");

    val label: String get() = tr(enLabel, faLabel)
}

/** Physical limitations or sensitive joints used as strict safety filters when selecting exercises. */
enum class PhysicalLimitation(
    private val enLabel: String,
    private val faLabel: String,
    private val enShort: String,
    private val faShort: String,
) {
    KNEE_PAIN("Knee sensitivity", "حساسیت یا درد زانو", "Knees", "زانو"),
    LOWER_BACK_PAIN("Lower back sensitivity", "حساسیت یا کمردرد", "Back", "کمر"),
    SHOULDER_PAIN("Shoulder sensitivity", "حساسیت یا درد شانه", "Shoulders", "شانه"),
    NECK_PAIN("Neck tension", "گرفتگی یا گردن‌درد", "Neck", "گردن"),
    WRIST_PAIN("Wrist sensitivity", "حساسیت یا درد مچ دست", "Wrists", "مچ دست"),
    NO_FLOOR("Standing only (no floor)", "فقط ایستاده (بدون زمین)", "No floor", "بدون زمین"),
    NO_JUMPING("No jumping (low impact)", "بدون پرش (کم‌فشار)", "No jumping", "بدون پرش"),

    /** After heart surgery or with a heart condition: the person gets the heart programme of [HeartPlan] instead of the usual plan. */
    HEART("Heart surgery or condition", "عمل یا بیماری قلب", "Heart", "قلب"),
    HIGH_BLOOD_PRESSURE("High blood pressure", "فشار خون بالا", "Blood pressure", "فشار خون"),
    POOR_BALANCE("Unsteady balance", "تعادل ضعیف", "Balance", "تعادل");

    val label: String get() = tr(enLabel, faLabel)
    val shortLabel: String get() = tr(enShort, faShort)
}

/** Structured personal goals: milestone rep/hold ladders plus holistic focus tracks. */
enum class GoalTrack(
    private val enTitle: String,
    private val faTitle: String,
    val isNumeric: Boolean,
    val isHoldSeconds: Boolean,
    val defaultTarget: Int,
    val presetTargets: List<Int>,
    val minTarget: Int,
    val maxTarget: Int,
) {
    PUSH_UPS(
        "Push-Ups", "پوش‌آپ (شنا سوئدی)",
        isNumeric = true, isHoldSeconds = false,
        defaultTarget = 20, presetTargets = listOf(10, 20, 50, 100), minTarget = 5, maxTarget = 150,
    ),
    SQUATS(
        "Squats", "اسکوات",
        isNumeric = true, isHoldSeconds = false,
        defaultTarget = 30, presetTargets = listOf(20, 30, 50, 100), minTarget = 10, maxTarget = 200,
    ),
    PLANK(
        "Plank Hold", "نگه‌داشتن پلانک",
        isNumeric = true, isHoldSeconds = true,
        defaultTarget = 60, presetTargets = listOf(30, 60, 90, 120), minTarget = 15, maxTarget = 300,
    ),
    GENERAL_FITNESS(
        "Full-Body Fitness", "تناسب اندام کل بدن",
        isNumeric = false, isHoldSeconds = false,
        defaultTarget = 0, presetTargets = emptyList(), minTarget = 0, maxTarget = 0,
    ),
    FAT_BURN_CARDIO(
        "Cardio & Stamina", "هوازی و استقامت",
        isNumeric = false, isHoldSeconds = false,
        defaultTarget = 0, presetTargets = emptyList(), minTarget = 0, maxTarget = 0,
    ),
    BACK_CORE_CARE(
        "Back Care & Core", "تقویت کمر و مرکز بدن",
        isNumeric = false, isHoldSeconds = false,
        defaultTarget = 0, presetTargets = emptyList(), minTarget = 0, maxTarget = 0,
    ),
    KNEE_STRENGTH(
        "Knee Stability", "تقویت و پایداری زانو",
        isNumeric = false, isHoldSeconds = false,
        defaultTarget = 0, presetTargets = emptyList(), minTarget = 0, maxTarget = 0,
    ),
    DESK_MOBILITY(
        "Posture & Mobility", "اصلاح فرم و تحرک",
        isNumeric = false, isHoldSeconds = false,
        defaultTarget = 0, presetTargets = emptyList(), minTarget = 0, maxTarget = 0,
    );

    val title: String get() = tr(enTitle, faTitle)

    fun formatValue(value: Int): String = when {
        !isNumeric -> ""
        isHoldSeconds -> tr("${value}s", "${AppLocale.num(value)} ثانیه")
        else -> tr("$value reps", "${AppLocale.num(value)} تکرار")
    }
}

/** One active goal inside a user profile, tracking current rung and progressive capacity. */
data class PersonalGoal(
    val id: String = UUID.randomUUID().toString(),
    val track: GoalTrack,
    val targetValue: Int = track.defaultTarget,
    /** 0-based progression ladder index (e.g. 0=Wall, 1=Incline, 2=Knee, 3=Standard Push-Up). */
    val currentLadderStep: Int = 0,
    /** Current working target per set (reps or hold seconds). */
    val currentCapacity: Int = if (track.isHoldSeconds) 15 else if (track.isNumeric) 3 else 0,
    /** Highest clean single-set value achieved on any rung. */
    val bestAchieved: Int = 0,
    /** Highest clean single-set value achieved on the final target rung (e.g. full Push-Ups). */
    val bestStandardAchieved: Int = 0,
    val baselineCompleted: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = createdAtMs,
) {
    /** Progress toward the user's numeric milestone (0..1), accounting for ladder progression. */
    fun progressFraction(totalLadderSteps: Int): Float {
        if (!track.isNumeric || targetValue <= 0) return 0f
        val maxStep = (totalLadderSteps - 1).coerceAtLeast(0)
        if (maxStep == 0 || currentLadderStep >= maxStep) {
            val achieved = maxOf(bestStandardAchieved, if (currentLadderStep >= maxStep) currentCapacity else 0)
            return (achieved.toFloat() / targetValue.toFloat()).coerceIn(0f, 1f)
        }
        // Earlier ladder rungs contribute up to 25% of the milestone bar so users clearly see climb toward full reps.
        val rungBase = (currentLadderStep.toFloat() / totalLadderSteps.toFloat()) * 0.25f
        val withinRung = (currentCapacity.toFloat() / 15f).coerceIn(0f, 1f) * (0.25f / totalLadderSteps.toFloat())
        return (rungBase + withinRung).coerceIn(0f, 0.35f)
    }
}

/** One household member's personal trainer profile stored locally on the device. */
data class UserProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val avatarColor: Int = AvatarPalette.defaultFor(name),
    val birthYear: Int? = null,
    val sex: BiologicalSex = BiologicalSex.UNSPECIFIED,
    val heightCm: Int? = null,
    val weightKg: Float? = null,
    val fitnessLevel: FitnessLevel = FitnessLevel.BEGINNER,
    val limitations: Set<PhysicalLimitation> = emptySet(),
    val goals: List<PersonalGoal> = listOf(PersonalGoal(track = GoalTrack.GENERAL_FITNESS)),
    val preferredMinutes: Int = 15,
    val daysPerWeek: Int = 3,
    val baselineDone: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
    val lastActiveAtMs: Long = createdAtMs,
    /** The picture's file name among the [ProfilePhotos]; null shows the initials. */
    val photo: String? = null,
    /** The settings this person chose for themselves, by the key of their [com.activetrainer.settings.PersonalSetting]. */
    val style: Map<String, String> = emptyMap(),
    /** The month of the heart surgery; null when there was none or it was not said. */
    val heartSurgery: YearMonth? = null,
    /** A doctor or rehabilitation team allowed exercise at home. */
    val doctorApproved: Boolean = false,
    /** How far the heart programme has built up, from 1. */
    val heartLevel: Int = 1,
    /** Whom to call when something is wrong during exercise. */
    val emergencyPhone: String? = null,
    val workoutPreferences: Map<String, String> = emptyMap(),
) {
    val heartCare: Boolean get() = PhysicalLimitation.HEART in limitations

    /** The heart programme waits for the doctor. */
    val needsDoctor: Boolean get() = heartCare && !doctorApproved

    fun age(currentYear: Int = Year.now().value): Int? =
        birthYear?.let { (currentYear - it).coerceIn(5, 110) }

    val initials: String
        get() = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }.ifEmpty { "?" }

    val primaryGoal: PersonalGoal? get() = goals.firstOrNull()
}

/** 1-tap post-session effort / pain rating that guides the next session's progression. */
enum class SessionRpe(private val enLabel: String, private val faLabel: String) {
    TOO_EASY("Too easy", "خیلی راحت بود"),
    JUST_RIGHT("Just right", "مناسب بود"),
    HARD("Hard", "سخت بود"),
    PAIN("Felt pain", "درد داشتم");

    val label: String get() = tr(enLabel, faLabel)
}

enum class TrainerSessionMode { DAILY_PLAN, BASELINE, FREE_SESSION }

/** Provenance tracking for every generated plan / session so offline rules, in-app AI, or external agents stay transparent. */
enum class PlanSource(private val enLabel: String, private val faLabel: String) {
    OFFLINE_COACH("Offline Coach", "مربی هوشمند آفلاین"),
    IN_APP_AI("In-App AI", "هوش مصنوعی داخلی"),
    EXTERNAL_AGENT("External Agent", "ایجنت خارجی"),
    HUMAN("Custom", "دستی");

    val label: String get() = tr(enLabel, faLabel)
}

data class PlanProvenance(
    val source: PlanSource = PlanSource.OFFLINE_COACH,
    val engineId: String = DEFAULT_ENGINE_ID,
    val generatedAtMs: Long = System.currentTimeMillis(),
) {
    companion object {
        const val DEFAULT_ENGINE_ID = "active-trainer-coach-v1"
    }
}

/** Per-set / per-exercise record captured by the camera during a session. */
data class ExerciseLogEntry(
    val exerciseId: String,
    val goalTrack: GoalTrack? = null,
    val ladderStep: Int? = null,
    val setIndex: Int = 0,
    val targetReps: Int = 0,
    val completedReps: Int = 0,
    val targetHoldSeconds: Int = 0,
    val completedHoldSeconds: Int = 0,
    val goodFormReps: Int = 0,
    val judgedReps: Int = 0,
    val durationMs: Long = 0L,
    val stoppedEarly: Boolean = false,
    val loadKg: Float? = null,
    val referenceMuscles: String? = null,
) {
    val formShare: Float?
        get() = if (judgedReps > 0) (goodFormReps.toFloat() / judgedReps.toFloat()).coerceIn(0f, 1f) else null
}

/** Durable completed workout log tied to a specific profile. */
data class WorkoutSessionRecord(
    val id: String = UUID.randomUUID().toString(),
    val profileId: String,
    val startedAtMs: Long,
    val completedAtMs: Long,
    val sessionTitle: String,
    val mode: TrainerSessionMode,
    val totalReps: Int,
    val goodFormPercent: Int?,
    val durationMs: Long,
    val rpe: SessionRpe? = null,
    val painAreas: Set<PhysicalLimitation> = emptySet(),
    val adaptationNoteEn: String = "",
    val adaptationNoteFa: String = "",
    val provenance: PlanProvenance = PlanProvenance(),
    val exercises: List<ExerciseLogEntry> = emptyList(),
    /** How much it hurt before and after a therapy session, 0 (none) to 10 (worst); null when not asked or not answered. */
    val painBefore: Int? = null,
    val painAfter: Int? = null,
    /** The free session's [GameKind]; null for the personal trainer's own workouts. */
    val gameKind: GameKind? = null,
) {
    /** The session's name in the language of the app now, not of the day it was trained. */
    val title: String get() = gameKind?.title ?: sessionTitle
    val adaptationNote: String get() = tr(adaptationNoteEn, adaptationNoteFa)
}

/** Curated high-contrast avatar colors that sit cleanly on the dark studio theme. */
object AvatarPalette {
    val COLORS: List<Int> = listOf(
        0xFFC8F04B.toInt(), // Studio lime
        0xFF38BDF8.toInt(), // Sky
        0xFF34D399.toInt(), // Emerald
        0xFFFB923C.toInt(), // Tangerine
        0xFFA78BFA.toInt(), // Violet
        0xFFF472B6.toInt(), // Rose
        0xFFFBBF24.toInt(), // Amber
        0xFF2DD4BF.toInt(), // Teal
    )

    fun defaultFor(name: String): Int {
        val hash = name.trim().lowercase().hashCode()
        val idx = ((hash % COLORS.size) + COLORS.size) % COLORS.size
        return COLORS[idx]
    }
}

object PainScale {
    val RANGE = 0..10
}

/** Validation shared by UI and service layers so invalid profiles cannot be persisted. */
object ProfileValidator {
    const val MIN_NAME_LENGTH = 1
    const val MAX_NAME_LENGTH = 36
    const val MIN_BIRTH_YEAR = 1920
    const val MIN_HEIGHT_CM = 90
    const val MAX_HEIGHT_CM = 230
    const val MIN_WEIGHT_KG = 20f
    const val MAX_WEIGHT_KG = 250f
    val ALLOWED_DURATIONS = listOf(10, 15, 20, 30)
    private val PHONE = Regex("\\+?[0-9*#]{3,20}")

    fun validate(profile: UserProfile, currentYear: Int = Year.now().value, currentMonth: YearMonth = YearMonth.now()): String? {
        val trimmed = profile.name.trim()
        if (trimmed.length < MIN_NAME_LENGTH) {
            return tr("Please enter a profile name.", "لطفاً نام پروفایل را وارد کنید.")
        }
        if (trimmed.length > MAX_NAME_LENGTH) {
            return tr(
                "Name must be at most $MAX_NAME_LENGTH characters.",
                "نام حداکثر می‌تواند ${AppLocale.num(MAX_NAME_LENGTH)} کاراکتر باشد.",
            )
        }
        profile.birthYear?.let { by ->
            val maxYear = currentYear - 5
            if (by !in MIN_BIRTH_YEAR..maxYear) {
                return tr(
                    "Birth year must be between $MIN_BIRTH_YEAR and $maxYear.",
                    "سال تولد باید بین ${AppLocale.num(MIN_BIRTH_YEAR)} تا ${AppLocale.num(maxYear)} باشد.",
                )
            }
        }
        profile.heightCm?.let { h ->
            if (h !in MIN_HEIGHT_CM..MAX_HEIGHT_CM) {
                return tr(
                    "Height must be between $MIN_HEIGHT_CM and $MAX_HEIGHT_CM cm.",
                    "قد باید بین ${AppLocale.num(MIN_HEIGHT_CM)} تا ${AppLocale.num(MAX_HEIGHT_CM)} سانتی‌متر باشد.",
                )
            }
        }
        profile.weightKg?.let { w ->
            if (w.isNaN() || w < MIN_WEIGHT_KG || w > MAX_WEIGHT_KG) {
                return tr(
                    "Weight must be between ${MIN_WEIGHT_KG.toInt()} and ${MAX_WEIGHT_KG.toInt()} kg.",
                    "وزن باید بین ${AppLocale.num(MIN_WEIGHT_KG.toInt())} تا ${AppLocale.num(MAX_WEIGHT_KG.toInt())} کیلوگرم باشد.",
                )
            }
        }
        if (profile.goals.isEmpty()) {
            return tr("Choose at least one training goal.", "حداقل یک هدف تمرینی انتخاب کنید.")
        }
        for (g in profile.goals) {
            if (g.track.isNumeric && g.targetValue !in g.track.minTarget..g.track.maxTarget) {
                return tr(
                    "${g.track.title} target must be between ${g.track.minTarget} and ${g.track.maxTarget}.",
                    "هدف ${g.track.title} باید بین ${AppLocale.num(g.track.minTarget)} تا ${AppLocale.num(g.track.maxTarget)} باشد.",
                )
            }
        }
        if (profile.preferredMinutes !in ALLOWED_DURATIONS) {
            return tr("Preferred session length must be 10, 15, 20, or 30 minutes.", "مدت جلسه باید ۱۰، ۱۵، ۲۰ یا ۳۰ دقیقه باشد.")
        }
        if (profile.heartSurgery?.isAfter(currentMonth) == true) {
            return tr("The month of surgery cannot be in the future.", "ماه عمل نمی‌تواند در آینده باشد.")
        }
        if (profile.emergencyPhone?.matches(PHONE) == false) {
            return tr("Enter a valid emergency phone number.", "شمارهٔ تماس اضطراری معتبر نیست.")
        }
        if (profile.daysPerWeek !in 1..7) {
            return tr("Training days per week must be between 1 and 7.", "تعداد روز تمرین در هفته باید بین ۱ تا ۷ باشد.")
        }
        return null
    }
}
