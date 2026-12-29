package com.activetrainer.settings

import com.activetrainer.audio.MusicMood
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.LocalizedText
import com.activetrainer.i18n.tr
import java.util.Locale
import kotlin.math.roundToInt

enum class CameraChoice(enLabel: String, faLabel: String) {
    REAR_WIDEST("Rear, widest (ultrawide)", "پشت، فوق‌عریض (اولتراواید)"),
    REAR("Rear, main", "پشت، اصلی"),
    FRONT("Front", "جلو");

    internal val localizedLabel = LocalizedText(enLabel, faLabel)
    val label: String get() = localizedLabel.value
}

enum class AnalysisResolution(private val enLabel: String, private val faLabel: String, val width: Int, val height: Int) {
    SD("640×480 (faster)", "۶۴۰×۴۸۰ (سریع‌تر)", 640, 480),
    HD("1280×720 (sharper on TV)", "۱۲۸۰×۷۲۰ (واضح‌تر روی تلویزیون)", 1280, 720);

    val label: String get() = tr(enLabel, faLabel)
}

enum class PoseBackend(private val enLabel: String, private val faLabel: String) {
    MEDIAPIPE("MediaPipe BlazePose (33-pt)", "MediaPipe BlazePose (۳۳ نقطه)"),
    YOLO26_LITERT("YOLO26-Pose LiteRT (Multi-player NPU)", "YOLO26-Pose LiteRT (چندنفره NPU)");

    val label: String get() = tr(enLabel, faLabel)
}

enum class PoseModel(private val enLabel: String, private val faLabel: String, val assetName: String) {
    LITE("Lite (fastest)", "سبک (سریع‌ترین)", "pose_landmarker_lite.task"),
    FULL("Full (more accurate)", "کامل (دقیق‌تر)", "pose_landmarker_full.task"),
    HEAVY("Heavy (highest accuracy)", "سنگین (بیشترین دقت)", "pose_landmarker_heavy.task");

    val label: String get() = tr(enLabel, faLabel)
}

enum class Processor(private val enLabel: String, private val faLabel: String) {
    NPU("NPU (Tensor / AI)", "NPU (تنسور / هوش مصنوعی)"),
    GPU("GPU", "GPU (پردازنده گرافیکی)"),
    CPU("CPU", "CPU (پردازنده مرکزی)");

    val label: String get() = tr(enLabel, faLabel)
}

enum class YogaDuration(private val enLabel: String, private val faLabel: String, val minutes: Int) {
    MIN_15("15 min", "۱۵ دقیقه", 15),
    MIN_20("20 min", "۲۰ دقیقه", 20),
    MIN_30("30 min", "۳۰ دقیقه", 30);

    val label: String get() = tr(enLabel, faLabel)
}

enum class WorkoutDuration(private val enLabel: String, private val faLabel: String, val minutes: Int) {
    MIN_10("10 min", "۱۰ دقیقه", 10),
    MIN_15("15 min", "۱۵ دقیقه", 15),
    MIN_20("20 min", "۲۰ دقیقه", 20),
    MIN_30("30 min", "۳۰ دقیقه", 30);

    val label: String get() = tr(enLabel, faLabel)
}

enum class DeskReliefDuration(private val enLabel: String, private val faLabel: String, val minutes: Int) {
    MIN_5("5 min (Quick Break)", "۵ دقیقه (استراحت کوتاه)", 5),
    MIN_10("10 min (Standard)", "۱۰ دقیقه (استاندارد)", 10),
    MIN_15("15 min (Deep Reset)", "۱۵ دقیقه (تنظیم عمیق)", 15),
    MIN_20("20 min (Full Rehab)", "۲۰ دقیقه (کامل)", 20);

    val label: String get() = tr(enLabel, faLabel)
}

enum class KneeCareDuration(private val enLabel: String, private val faLabel: String, val minutes: Int) {
    MIN_10("10 min (Light)", "۱۰ دقیقه (سبک)", 10),
    MIN_15("15 min (Standard)", "۱۵ دقیقه (استاندارد)", 15),
    MIN_20("20 min (Full)", "۲۰ دقیقه (کامل)", 20);

    val label: String get() = tr(enLabel, faLabel)
}

/** Where the lower back is relieved of the body's weight, by what is at hand. */
enum class DiscRelease(private val enLabel: String, private val faLabel: String) {
    BED("Bed", "تخت"),
    CHAIRS("Two chairs", "دو صندلی"),
    BAR("Pull-up bar", "بارفیکس"),
    ;

    val label: String get() = tr(enLabel, faLabel)
}

/** The side the shoulders lean to when a disc pushes the body out of line; only then does the hip glide help. */
enum class DiscLean(private val enLabel: String, private val faLabel: String) {
    NONE("Straight", "صاف"),
    LEFT("To the left", "به چپ"),
    RIGHT("To the right", "به راست"),
    ;

    val label: String get() = tr(enLabel, faLabel)
}

/** Which background music plays: each session's own choice, or one mood for every session. */
enum class MusicStyle(private val enLabel: String, private val faLabel: String) {
    MATCH_SESSION("Match session", "متناسب با تمرین"),
    ENERGETIC("Energetic", "پرانرژی"),
    CALM("Calm", "آرام"),
    ;

    val label: String get() = tr(enLabel, faLabel)

    /** The mood to play when the session asks for [session]. */
    fun resolve(session: MusicMood): MusicMood = when (this) {
        MATCH_SESSION -> session
        ENERGETIC -> if (session == MusicMood.CALM) MusicMood.ENERGY else session
        CALM -> MusicMood.CALM
    }
}

/** Who shows the moves. */
enum class DemoCoach(private val en: String, private val fa: String) {
    MAN("Man", "مرد"),
    WOMAN("Woman", "زن");

    val label: String get() = tr(en, fa)

    /** Where the coach's figure and pictures are, among the figure's assets. */
    val folder: String get() = name.lowercase(Locale.ROOT)
}

/** Who the coach sounds like. */
enum class CoachVoiceKind(private val en: String, private val fa: String) {
    WOMAN("Woman", "زن"),
    MAN("Man", "مرد");

    val label: String get() = tr(en, fa)
}

/** How the 3D figure shows the muscles an exercise works. */
enum class FigureAnatomyStyle(private val en: String, private val fa: String) {
    /** The dressed coach, with the working muscles in red. */
    STUDIO_PEARL("Studio (Active)", "استودیویی (عضلات فعال)"),
    /** Every muscle shown (écorché), with the working ones brighter. */
    FULL_ANATOMY("Full anatomy", "آناتومی کامل"),
    /** The coach without muscle highlights. */
    OFF("Off", "خاموش");

    val label: String get() = tr(en, fa)
}

/** Every tunable that changes how Active Trainer behaves. Defaults live here; the Settings screen edits them. */
data class AppSettings(
    val language: AppLanguage = AppLanguage.PERSIAN,
    val camera: CameraChoice = CameraChoice.REAR_WIDEST,
    val resolution: AnalysisResolution = AnalysisResolution.HD,
    val poseBackend: PoseBackend = PoseBackend.MEDIAPIPE,
    val model: PoseModel = PoseModel.FULL,
    val processor: Processor = Processor.GPU,
    val maxPlayers: Int = 3,
    val detectionDepthPercent: Int = 65,
    val closestDepthPercent: Int = 20,
    val playerJoinZonePercent: Int = 60,
    val pauseWhenTooClose: Boolean = true,
    val pauseWhenPlayerLeaves: Boolean = true,
    val prioritizeSmallerBodies: Boolean = true,
    val showPlayerDividerLines: Boolean = false,
    val showDepthZoneGuides: Boolean = false,
    val detectionConfidence: Float = 0.5f,
    val trackingConfidence: Float = 0.5f,
    val motionResponse: Float = 85f,
    val landmarkVisibility: Float = 0.5f,
    val playerLockPercent: Int = 75,
    val playerSignalGapSeconds: Float = 0.35f,
    val playerLossToleranceSeconds: Float = 2f,
    val roundSeconds: Int = 120,
    val countdownSeconds: Int = 3,
    val poseTolerancePercent: Float = 30f,
    val formAngleToleranceDegrees: Float = 15f,
    val squatDepthPercent: Float = 12f,
    val showJointAngles: Boolean = true,
    val figure3d: Boolean = true,
    val figurePulseMs: Int = 1200,
    /** Desk hand exercises show a close view of the 3D figure's hands beside it. */
    val handCloseUp: Boolean = true,
    /** Visual anatomy & active muscle display style on the 3D figure and body map. */
    val coach: DemoCoach = DemoCoach.MAN,
    val coachVoice: CoachVoiceKind = CoachVoiceKind.WOMAN,
    /** How fast the coach talks; the recordings themselves are at 100. */
    val voiceSpeedPercent: Int = 100,
    /** Bigger words on the phone, and a simpler start page for the person training. */
    val largeText: Boolean = false,
    val anatomyStyle: FigureAnatomyStyle = FigureAnatomyStyle.STUDIO_PEARL,
    val fingerTracking: Boolean = true,
    val handCropScale: Float = 2.4f,
    val handConfidence: Float = 0.5f,
    val handMaxAgeMs: Int = 400,
    val yogaSessionDuration: YogaDuration = YogaDuration.MIN_15,
    val yogaFlowHoldSeconds: Int = 25,
    val yogaFlowRestSeconds: Int = 6,
    val yogaTrainerHoldSeconds: Float = 6f,
    /** Yoga for Beginners: time to get into a pose, and the longest it waits for the pose to be held well. */
    val yogaTransitionSeconds: Int = 4,
    val yogaAttemptSeconds: Int = 25,
    val workoutDuration: WorkoutDuration = WorkoutDuration.MIN_15,
    val workoutWorkSeconds: Int = 35,
    val workoutRestSeconds: Int = 15,
    val workoutDemoHoldMs: Int = 320,
    val deskReliefDuration: DeskReliefDuration = DeskReliefDuration.MIN_10,
    val deskReliefWorkSeconds: Int = 30,
    /** The pause to get into each next desk move. */
    val deskReliefReadySeconds: Int = 5,
    /** The breathing break after each body area of the desk break; 0 turns it off. */
    val deskReliefBreakSeconds: Int = 15,
    /** How long each move of the hand routine is done for, after the coach has explained it. */
    val handCareWorkSeconds: Int = 60,
    /** Whether the coach's words are also written on the screen. */
    val handCoachCaptions: Boolean = false,
    /** How long the hand demonstration holds a press, a pull or a clasp. */
    val handCoachHoldSeconds: Float = 2f,
    /** The least time between two of the hand coach's tips. */
    val handCoachTipGapSeconds: Int = 6,
    val kneeCareDuration: KneeCareDuration = KneeCareDuration.MIN_10,
    val kneeCareWorkSeconds: Int = 40,
    val kneeCareRestSeconds: Int = 15,
    /** Rounds of the Full-Body Burn circuit, each five moves. */
    val fullBodyBurnRounds: Int = 5,
    val fullBodyBurnWorkSeconds: Int = 40,
    val fullBodyBurnRestSeconds: Int = 20,
    /** Circuits of the Low-Impact Cardio class, between its warm-up and its burnout and cool-down. */
    val lowImpactCircuits: Int = 5,
    val lowImpactWorkSeconds: Int = 40,
    /** The marching recovery between low-impact moves. */
    val lowImpactMarchSeconds: Int = 20,
    /** The water break halfway through the low-impact circuits; 0 turns it off. */
    val lowImpactBreakSeconds: Int = 40,
    /** Times through the ten Back Pain Core moves. */
    val backCoreRounds: Int = 1,
    val backCoreWorkSeconds: Int = 40,
    val backCoreRestSeconds: Int = 20,
    val heartHealthWorkSeconds: Int = 60,
    val heartHealthMarchSeconds: Int = 10,
    val neckCareRounds: Int = 2,
    val discCareRounds: Int = 1,
    val veinCareRounds: Int = 1,
    val careWorkSeconds: Int = 40,
    val careRestSeconds: Int = 15,
    val stretchRounds: Int = 1,
    val stretchHoldSeconds: Int = 30,
    val stretchReadySeconds: Int = 10,
    val advancedYogaRounds: Int = 1,
    val advancedYogaHoldSeconds: Int = 35,
    val advancedYogaReadySeconds: Int = 8,
    /** How Lower-Back Disc Care takes the weight off the spine. */
    val discRelease: DiscRelease = DiscRelease.BED,
    /** The side a sore back makes the person lean to. */
    val discLean: DiscLean = DiscLean.NONE,
    /** Minimum good-form rep share required before the personal trainer raises reps or steps up a progression. */
    val trainerGoodFormThresholdPercent: Int = 75,
    val muscleHighSets: Int = 6,
    val builderBaseDifficulty: Int = 2,
    val builderPainHistory: Int = 2,
    val builderRecoveryHours: Int = 20,
    val builderIntervalSeconds: Int = 35,
    /** Rest between sets of the same exercise in a personal trainer session. */
    val trainerSetRestSeconds: Int = 45,
    /** Rest when moving to a new exercise in a personal trainer session. */
    val trainerExerciseRestSeconds: Int = 20,
    /** Target progression step size when all sets are completed cleanly. */
    val trainerProgressionStepPercent: Int = 15,
    /** Days away before the personal trainer eases volume back gently on return. */
    val trainerDeloadAfterDays: Int = 7,
    /** From this age on, a person's own settings start out easier to see, hear and follow. */
    val easierFromAge: Int = 60,
    /** The heart programme: how much of it warms up and cools down, and the pause in which the next effort is shown. */
    val heartWarmUpPercent: Int = 30,
    val heartCoolDownPercent: Int = 25,
    val heartPauseSeconds: Int = 10,
    /** The efforts of the heart programme: how long the first are, what a level adds, the longest, and the easy stepping after each. */
    val heartStartWorkSeconds: Int = 30,
    val heartWorkStepSeconds: Int = 10,
    val heartMaxWorkSeconds: Int = 90,
    val heartEasySeconds: Int = 30,
    /** Months after heart surgery before arm moves come in. */
    val heartArmsAfterMonths: Int = 3,
    /** Weeks in the weekly chart. */
    val progressWeeks: Int = 8,
    /** Latest sessions in the pain chart and in each move's chart. */
    val progressSessions: Int = 10,
    /** Show a clear notice whenever an exercise is swapped for a joint limitation or reported pain. */
    val trainerShowSafetySubstitutions: Boolean = true,
    val goalRates: Map<String, Int> = emptyMap(),
    val menuHoldSeconds: Float = 0.8f,
    val menuReachPercent: Float = 45f,
    val menuLeftReachPercent: Float = menuReachPercent,
    val menuRightReachPercent: Float = menuReachPercent,
    val menuCenterWidthPercent: Float = 40f,
    val menuGridNeutralSeconds: Float = 0.22f,
    val menuGridHoldSeconds: Float = 1.2f,
    /** The coach greets whoever stands in front of the camera and explains every page of the menu. */
    val voiceGuide: Boolean = true,
    /** How long someone is in view before they are greeted, and gone before they are greeted again. */
    val guideNoticeSeconds: Float = 1.5f,
    val guideAwaySeconds: Int = 90,
    /** After how long, and how many times, a page is explained again to someone who does nothing. */
    val guideRepeatSeconds: Int = 20,
    val guideRepeats: Int = 3,
    /** Plays a song while someone is choosing. */
    val menuMusic: Boolean = true,
    val menuGridColumnPercent: Float = 38f,
    val menuGridRowPercent: Float = 28f,
    val menuGridRowSplitPercent: Float = 12f,
    val menuGridAimTolerancePercent: Float = 10f,
    val menuGridScrollReachPercent: Float = 74f,
    val menuGridScrollHoldSeconds: Float = 0.75f,
    val menuGridScrollCooldownSeconds: Float = 0.45f,
    val exitPoseTolerancePercent: Float = 12f,
    val menuRaiseGraceSeconds: Float = 0.65f,
    val menuTrackingGraceSeconds: Float = 0.45f,
    val cameraBrightnessPercent: Int = 45,
    val showCameraPicture: Boolean = true,
    val showSkeleton: Boolean = true,
    /** During active exercises, only show the skeleton for someone whose form needs adjustment, with the wrong limb in yellow. */
    val skeletonOnlyOnMistake: Boolean = true,
    val skeletonOpacityPercent: Int = 45,
    val sceneryOpacityPercent: Int = 65,
    val mirrorView: Boolean = true,
    val preferHdmiAudio: Boolean = true,
    val soundOn: Boolean = true,
    val musicOn: Boolean = true,
    val musicStyle: MusicStyle = MusicStyle.MATCH_SESSION,
    val voiceCoachOn: Boolean = true,
    /** In how many sessions the coach explains a move in full before it only names it; 0 never explains. */
    val coachFullExplanations: Int = 2,
    /** The coach says the most important mistake aloud. */
    val spokenCorrections: Boolean = true,
    /** The least time between two spoken corrections. */
    val correctionGapSeconds: Int = 4,
    /** How often one mistake may be mentioned within a move; 0 for as often as it is made. */
    val correctionRepeats: Int = 0,
    /** Wrong reps in a row, or seconds wrong in a held move, before the coach speaks up. */
    val correctionReps: Int = 1,
    val correctionHoldSeconds: Float = 1.5f,
    /** Only correct reps count, and a move's clock waits while a mistake it was told about is not put right. */
    val strictCoach: Boolean = true,
    /** The longest a move's clock waits, all told. */
    val fixWaitSeconds: Int = 20,
    /** Standing still, or moving without a rep that counts, for this long gets a word from the coach. */
    val coachIdleSeconds: Int = 5,
    val coachMissedRepSeconds: Int = 4,
    /** A rep in less than this share of the demonstration's time is too fast; 0 allows any speed. */
    val fastestRepPercent: Int = 45,
    /** Good reps in a row, or seconds of good form, that earn praise. */
    val praiseReps: Int = 3,
    val praiseHoldSeconds: Int = 6,
    /** How often the coach repeats how to get into view. */
    val coachWaitRepeatSeconds: Int = 20,
    /** The breathing pace of rests and holds, and of yoga. */
    val breathCycleSeconds: Float = 6f,
    val yogaBreathCycleSeconds: Float = 8f,
    /** The demonstration: arrows along the movement, a closer look at a small one, and the common mistake beside the right way. */
    val demoArrows: Boolean = true,
    val demoCloseUp: Boolean = true,
    val demoRightWrong: Boolean = true,
    /** Asks how much it hurts before and after the knee, back and hand sessions. */
    val painCheck: Boolean = true,
    /** How long the question waits for an answer before the session goes on without one. */
    val painCheckSeconds: Int = 20,
    val musicVolumePercent: Float = 45f,
    val effectsVolumePercent: Float = 90f,
    val voiceVolumePercent: Float = 95f,
    val exitGestureEnabled: Boolean = true,
    val exitHoldSeconds: Float = 2.5f,
    val idleAutoCloseMinutes: Int = 10,
) {
    val showMuscles: Boolean get() = anatomyStyle != FigureAnatomyStyle.OFF
    val playerLossToleranceMs: Long get() = (playerLossToleranceSeconds * 1000).toLong()

    /** Minimum apparent torso height (fraction of frame height) required to track a person; 0 means unlimited depth. */
    val minPlayerTorsoHeight: Float
        get() = if (detectionDepthPercent >= 100) 0f else ((100f - detectionDepthPercent) / 100f) * 0.34f

    /** Maximum apparent torso height before warning a person that they are too close to the camera; +Inf when Off (0). */
    val maxPlayerTorsoHeight: Float
        get() = if (closestDepthPercent <= 0) {
            Float.POSITIVE_INFINITY
        } else {
            val raw = 0.43f - (closestDepthPercent / 100f) * 0.45f
            maxOf(raw, minPlayerTorsoHeight + 0.06f)
        }
}

/** Describes one numeric setting: its label, allowed range and how to read/write it. */
class NumberSpec(
    val key: String,
    private val enLabel: String,
    private val enHelp: String,
    val min: Float,
    val max: Float,
    val step: Float,
    private val enUnit: String = "",
    val decimals: Int = 0,
    private val enZeroLabel: String? = null,
    private val faLabel: String = enLabel,
    private val faHelp: String = enHelp,
    val read: (AppSettings) -> Float,
    val write: (AppSettings, Float) -> AppSettings,
) {
    val label: String get() = tr(enLabel, faLabel)
    val help: String get() = tr(enHelp, faHelp)
    val unit: String get() = if (AppLocale.isPersian) translateUnit(enUnit) else enUnit
    val zeroLabel: String? get() = enZeroLabel?.let { if (AppLocale.isPersian && it == "Off") "خاموش" else it }

    val sliderSteps: Int get() = ((max - min) / step).roundToInt() - 1

    fun validate(value: Float): String? = when {
        value.isNaN() || value.isInfinite() ->
            tr("$label must be a number", "$label باید یک عدد باشد")
        value < min - EPSILON || value > max + EPSILON ->
            tr(
                "$label must be between ${format(min)} and ${format(max)}$unit",
                "$label باید بین ${AppLocale.digits(format(min))} تا ${AppLocale.digits(format(max))}$unit باشد",
            )
        else -> null
    }

    fun snap(value: Float): Float = (min + ((value - min) / step).roundToInt() * step).coerceIn(min, max)

    fun format(value: Float): String = if (decimals == 0) value.roundToInt().toString() else String.format(Locale.US, "%.${decimals}f", value)

    fun display(value: Float): String {
        val zl = zeroLabel
        return if (zl != null && value <= EPSILON) zl else AppLocale.digits(format(value)) + unit
    }

    private companion object {
        const val EPSILON = 1e-4f

        fun translateUnit(en: String): String = when (en) {
            " %" -> " ٪"
            " s" -> " ثانیه"
            " ms" -> " میلی‌ثانیه"
            " min" -> " دقیقه"
            " d" -> " روز"
            " mo" -> " ماه"
            else -> en
        }
    }
}

object SettingSpecs {
    private fun number(
        key: String,
        label: String,
        help: String,
        faLabel: String,
        faHelp: String,
        range: ClosedFloatingPointRange<Float>,
        step: Float,
        unit: String,
        read: (AppSettings) -> Float,
        write: (AppSettings, Float) -> AppSettings,
    ) = NumberSpec(
        key, label, help, range.start, range.endInclusive, step, unit,
        decimals = when {
            step >= 1f -> 0
            (step * 10f).roundToInt() / 10f == step -> 1
            else -> 2
        },
        faLabel = faLabel, faHelp = faHelp,
        read = read, write = write,
    )

    val maxPlayers = NumberSpec(
        "maxPlayers",
        "Participants at once",
        "How many people the camera tracks.",
        1f, 4f, 1f,
        faLabel = "تعداد افراد هم‌زمان",
        faHelp = "حداکثر تعداد افرادی که دوربین به‌صورت هم‌زمان ردیابی می‌کند.",
        read = { it.maxPlayers.toFloat() }, write = { s, v -> s.copy(maxPlayers = v.roundToInt()) },
    )
    val detectionDepthPercent = NumberSpec(
        "detectionDepthPercent",
        "Detection depth range",
        "How far from the camera people are detected (the back line). Lower this to ignore people in the background; 100% detects at any distance.",
        15f, 100f, 5f, enUnit = " %",
        faLabel = "محدوده عمق تشخیص",
        faHelp = "حداکثر فاصله تشخیص افراد از دوربین (خط عقب). با کاهش آن افراد در پس‌زمینه نادیده گرفته می‌شوند؛ ۱۰۰٪ همه فاصله‌ها را تشخیص می‌دهد.",
        read = { it.detectionDepthPercent.toFloat() },
        write = { s, v -> s.copy(detectionDepthPercent = v.roundToInt()) },
    )
    val closestDepthPercent = NumberSpec(
        "closestDepthPercent",
        "Closest distance limit",
        "How close to the TV/camera people can stand before the eye-safety warning and auto-pause trigger. Set to Off to disable.",
        0f, 50f, 5f, enUnit = " %", enZeroLabel = "Off",
        faLabel = "حداقل فاصله از تلویزیون",
        faHelp = "نزدیک‌ترین فاصله مجاز تا تلویزیون/دوربین پیش از فعال شدن هشدار ایمنی چشم و توقف خودکار. برای غیرفعال‌سازی روی خاموش بگذارید.",
        read = { it.closestDepthPercent.toFloat() },
        write = { s, v -> s.copy(closestDepthPercent = v.roundToInt()) },
    )
    val playerJoinZonePercent = NumberSpec(
        "playerJoinZonePercent",
        "New-participant zone",
        "Width of the middle of the camera view where new people are picked up. 100 % uses the whole view.",
        30f, 100f, 5f, enUnit = " %",
        faLabel = "ناحیه ورود فرد جدید",
        faHelp = "پهنای بخش میانی تصویر دوربین برای پذیرش افراد جدید. ۱۰۰٪ کل کادر را پوشش می‌دهد.",
        read = { it.playerJoinZonePercent.toFloat() },
        write = { s, v -> s.copy(playerJoinZonePercent = v.roundToInt()) },
    )
    val detectionConfidence = NumberSpec(
        "detectionConfidence",
        "Detection confidence",
        "Higher means fewer false people, but harder to detect.",
        0.1f, 0.9f, 0.05f, decimals = 2,
        faLabel = "اطمینان تشخیص فرد",
        faHelp = "مقدار بالاتر تشخیص اشتباه را کم می‌کند، اما تشخیص افراد را سخت‌تر می‌کند.",
        read = { it.detectionConfidence }, write = { s, v -> s.copy(detectionConfidence = v) },
    )
    val trackingConfidence = NumberSpec(
        "trackingConfidence",
        "Tracking confidence",
        "How sure tracking must be before re-detecting a person.",
        0.1f, 0.9f, 0.05f, decimals = 2,
        faLabel = "اطمینان ردیابی",
        faHelp = "میزان اطمینان لازم برای حفظ ردیابی پیش از تشخیص مجدد فرد.",
        read = { it.trackingConfidence }, write = { s, v -> s.copy(trackingConfidence = v) },
    )
    val motionResponse = NumberSpec(
        "motionResponse",
        "Motion response",
        "Higher values follow fast movements sooner. Lower values steady jittery tracking.",
        0f, 120f, 1f,
        faLabel = "سرعت واکنش به حرکت",
        faHelp = "مقدار بیشتر حرکت سریع را زودتر دنبال می‌کند. مقدار کمتر لرزش را کاهش می‌دهد.",
        read = { it.motionResponse }, write = { s, v -> s.copy(motionResponse = v) },
    )
    val landmarkVisibility = NumberSpec(
        "landmarkVisibility",
        "Body-point visibility",
        "Hide hands/joints the model is less sure about than this.",
        0.1f, 0.9f, 0.05f, decimals = 2,
        faLabel = "وضوح نقاط بدن",
        faHelp = "مفاصل و دست‌هایی را که اطمینان مدل از آن‌ها کمتر از این مقدار باشد پنهان می‌کند.",
        read = { it.landmarkVisibility }, write = { s, v -> s.copy(landmarkVisibility = v) },
    )
    val countdownSeconds = NumberSpec(
        "countdownSeconds",
        "Countdown",
        "3-2-1 before the session starts.",
        0f, 10f, 1f, enUnit = " s",
        faLabel = "شمارش معکوس",
        faHelp = "شمارش ۳-۲-۱ پیش از شروع تمرین.",
        read = { it.countdownSeconds.toFloat() }, write = { s, v -> s.copy(countdownSeconds = v.roundToInt()) },
    )
    val poseTolerancePercent = NumberSpec(
        "poseTolerancePercent",
        "Pose tolerance",
        "How closely your arms and legs need to match the guide. Bigger is more forgiving.",
        15f, 45f, 5f, enUnit = " %",
        faLabel = "محدوده انعطاف حالت بدن",
        faHelp = "میزان دقت لازم برای تطبیق دست و پا با راهنما. مقدار بیشتر بخشنده‌تر است.",
        read = { it.poseTolerancePercent }, write = { s, v -> s.copy(poseTolerancePercent = v) },
    )
    val cameraBrightnessPercent = NumberSpec(
        "cameraBrightnessPercent",
        "Camera brightness",
        "How visible the camera picture is behind the session.",
        0f, 100f, 5f, enUnit = " %",
        faLabel = "روشنایی تصویر دوربین",
        faHelp = "میزان وضوح تصویر دوربین در پس‌زمینه.",
        read = { it.cameraBrightnessPercent.toFloat() },
        write = { s, v -> s.copy(cameraBrightnessPercent = v.roundToInt()) },
    )
    val skeletonOpacityPercent = NumberSpec(
        "skeletonOpacityPercent",
        "Skeleton opacity",
        "How visible the body outlines are during a session.",
        15f, 85f, 5f, enUnit = " %",
        faLabel = "شفافیت اسکلت بدن",
        faHelp = "میزان نمایان بودن خطوط اسکلت هنگام تمرین.",
        read = { it.skeletonOpacityPercent.toFloat() },
        write = { s, v -> s.copy(skeletonOpacityPercent = v.roundToInt()) },
    )
    val sceneryOpacityPercent = NumberSpec(
        "sceneryOpacityPercent",
        "Scenery opacity",
        "How solid studio backgrounds look. Lower values let your camera picture show through.",
        40f, 100f, 5f, enUnit = " %",
        faLabel = "شفافیت پس‌زمینه",
        faHelp = "میزان غلظت پس‌زمینه. مقدار کمتر تصویر دوربین را نمایان می‌کند.",
        read = { it.sceneryOpacityPercent.toFloat() },
        write = { s, v -> s.copy(sceneryOpacityPercent = v.roundToInt()) },
    )
    val playerLossTolerance = NumberSpec(
        "playerLossToleranceSeconds",
        "Tracking loss tolerance",
        "How long everyone can be untracked before auto-pause asks for a raised hand.",
        0.5f, 5f, 0.5f, enUnit = " s", decimals = 1,
        faLabel = "مهلت قطع ردیابی",
        faHelp = "مدتی که افراد می‌توانند از کادر خارج باشند پیش از آن‌که تمرین متوقف شود.",
        read = { it.playerLossToleranceSeconds }, write = { s, v -> s.copy(playerLossToleranceSeconds = v) },
    )
    val playerLock = NumberSpec(
        "playerLockPercent",
        "Identity lock strength",
        "Higher values are more cautious when two people overlap.",
        50f, 100f, 5f, enUnit = " %",
        faLabel = "قدرت قفل هویت",
        faHelp = "مقدار بالاتر هنگام عبور دو نفر از جلوی هم محتاط‌تر عمل می‌کند.",
        read = { it.playerLockPercent.toFloat() }, write = { s, v -> s.copy(playerLockPercent = v.roundToInt()) },
    )
    val playerSignalGap = NumberSpec(
        "playerSignalGapSeconds",
        "Camera input grace",
        "How long a session uses the last confirmed pose while waiting for a camera frame.",
        0.15f, 0.6f, 0.05f, enUnit = " s", decimals = 2,
        faLabel = "مهلت فریم دوربین",
        faHelp = "مدتی که برنامه هنگام انتظار برای فریم جدید از آخرین حالت تأییدشده استفاده می‌کند.",
        read = { it.playerSignalGapSeconds }, write = { s, v -> s.copy(playerSignalGapSeconds = v) },
    )

    val playZone = listOf(detectionDepthPercent, closestDepthPercent, playerJoinZonePercent)
    val playerLossToleranceList = listOf(playerLossTolerance)
    val tracking = listOf(maxPlayers, motionResponse, detectionConfidence, trackingConfidence, landmarkVisibility, playerLock, playerSignalGap)
    val handCropScale = NumberSpec(
        "handCropScale",
        "Hand search area",
        "Size of the area searched around each wrist, in forearm lengths. Larger finds hands that bend away from the forearm; smaller sees fingers in more detail.",
        1.6f, 4f, 0.1f, enUnit = "×", decimals = 1,
        faLabel = "محدوده جست‌وجوی دست",
        faHelp = "اندازه ناحیه‌ای که دور هر مچ جست‌وجو می‌شود، برحسب طول ساعد. بزرگ‌تر دست خم‌شده را بهتر پیدا می‌کند؛ کوچک‌تر انگشت‌ها را با جزئیات بیشتر می‌بیند.",
        read = { it.handCropScale }, write = { s, v -> s.copy(handCropScale = v) },
    )
    val handConfidence = NumberSpec(
        "handConfidence",
        "Hand confidence",
        "How sure finger tracking must be that it sees a hand.",
        0.2f, 0.9f, 0.05f, decimals = 2,
        faLabel = "اطمینان تشخیص دست",
        faHelp = "میزان اطمینان لازم برای اینکه ردیابی انگشت دستی را تشخیص دهد.",
        read = { it.handConfidence }, write = { s, v -> s.copy(handConfidence = v) },
    )
    val handMaxAge = NumberSpec(
        "handMaxAgeMs",
        "Hand result age limit",
        "Finger readings older than this are dropped instead of being shown on a moving hand.",
        100f, 1500f, 50f, enUnit = " ms",
        faLabel = "حداکثر عمر نتیجه دست",
        faHelp = "خوانش انگشت قدیمی‌تر از این مقدار کنار گذاشته می‌شود تا روی دستِ در حال حرکت نمایش داده نشود.",
        read = { it.handMaxAgeMs.toFloat() }, write = { s, v -> s.copy(handMaxAgeMs = v.roundToInt()) },
    )
    val fingers = listOf(handCropScale, handConfidence, handMaxAge)
    val formAngleToleranceDegrees = NumberSpec(
        "formAngleToleranceDegrees",
        "Joint angle tolerance",
        "How far a knee, elbow, arm or trunk angle may be from its target and still count as good form, in every session.",
        5f, 30f, 1f, enUnit = "°",
        faLabel = "انعطاف زاویه مفاصل",
        faHelp = "میزان فاصله مجاز زاویه زانو، آرنج، دست یا بالاتنه از هدف که هنوز فرم درست حساب شود.",
        read = { it.formAngleToleranceDegrees }, write = { s, v -> s.copy(formAngleToleranceDegrees = v) },
    )
    val squatDepthPercent = NumberSpec(
        "squatDepthPercent",
        "Squat depth to count",
        "How far your hips must come down from standing for a squat or lunge to count. Smaller counts shallower ones.",
        8f, 35f, 1f, enUnit = " %",
        faLabel = "عمق لازم برای شمارش اسکات",
        faHelp = "لگن چقدر باید از حالت ایستاده پایین بیاید تا اسکات یا لانژ شمرده شود. عدد کمتر، اسکات‌های کم‌عمق‌تر را هم می‌شمارد.",
        read = { it.squatDepthPercent }, write = { s, v -> s.copy(squatDepthPercent = v) },
    )
    val round = listOf(countdownSeconds, formAngleToleranceDegrees, squatDepthPercent)
    val figurePulseMs = NumberSpec(
        "figurePulseMs", "Coach pulse interval", "Time between muscle highlights in circuits and relief sessions.",
        800f, 2400f, 100f, enUnit = " ms",
        faLabel = "فاصلهٔ ضربان مربی", faHelp = "فاصلهٔ بین روشن شدن عضله‌ها در تمرین‌های دوره‌ای و رفع خستگی.",
        read = { it.figurePulseMs.toFloat() }, write = { s, v -> s.copy(figurePulseMs = v.roundToInt()) },
    )
    val display = listOf(cameraBrightnessPercent, skeletonOpacityPercent, sceneryOpacityPercent, figurePulseMs)
    val musicVolume = number("musicVolumePercent", "Music volume", "Background music during yoga and workouts.",
        "صدای موسیقی", "میزان صدای موسیقی پس‌زمینه در یوگا و ورزش.",
        0f..100f, 5f, " %", { it.musicVolumePercent }, { s, v -> s.copy(musicVolumePercent = v) })
    val voiceVolume = number("voiceVolumePercent", "Voice coach volume", "Spoken Persian & English coaching for yoga breathing, workouts, countdowns, and safety alerts.",
        "صدای مربی و گوینده", "صدای فارسی و انگلیسی مربی برای تنفس یوگا، ورزش، شمارش معکوس و هشدارهای ایمنی.",
        0f..100f, 5f, " %", { it.voiceVolumePercent }, { s, v -> s.copy(voiceVolumePercent = v) })
    val voiceSpeed = number("voiceSpeedPercent", "Voice coach speed", "Lower is slower and easier to follow.",
        "سرعت حرف زدن مربی", "کمتر یعنی آهسته‌تر و واضح‌تر.",
        70f..110f, 5f, " %", { it.voiceSpeedPercent.toFloat() }, { s, v -> s.copy(voiceSpeedPercent = v.roundToInt()) })
    val audio = listOf(
        musicVolume,
        number("effectsVolumePercent", "Effects volume", "Countdown, rep chimes, and completion sounds.",
            "صدای افکت‌ها", "صدای شمارش معکوس، ثبت تکرار و پایان تمرین.",
            0f..100f, 5f, " %", { it.effectsVolumePercent }, { s, v -> s.copy(effectsVolumePercent = v) }),
        voiceVolume,
        voiceSpeed,
    )
    val menuLeftReach = number(
        "menuLeftReachPercent",
        "Left arm reach (back / previous)",
        "How far to hold your left arm out past your shoulder to go back or browse previous options, relative to torso height.",
        "گستره دست چپ (بازگشت / قبلی)",
        "میزان باز کردن دست چپ به کنار برای بازگشت یا گزینه قبلی نسبت به قد بالاتنه.",
        25f..75f, 5f, " %", { it.menuLeftReachPercent }, { s, v -> s.copy(menuLeftReachPercent = v) },
    )
    val menuRightReach = number(
        "menuRightReachPercent",
        "Right arm reach (next)",
        "How far to hold your right arm out past your shoulder to browse next options, relative to torso height.",
        "گستره دست راست (بعدی)",
        "میزان باز کردن دست راست به کنار برای گزینه بعدی نسبت به قد بالاتنه.",
        25f..75f, 5f, " %", { it.menuRightReachPercent }, { s, v -> s.copy(menuRightReachPercent = v) },
    )
    val gestureMenu = listOf(
        menuLeftReach,
        menuRightReach,
        number("menuCenterWidthPercent", "Menu control area", "Width of the area centered on the screen that can control the menu.",
            "ناحیه کنترل منو", "پهنای بخش میانی صفحه که می‌تواند منو را کنترل کند.",
            20f..60f, 5f, " %", { it.menuCenterWidthPercent }, { s, v -> s.copy(menuCenterWidthPercent = v) }),
        number("menuGridNeutralSeconds", "Hands-down time", "How long to rest your hands before pointing at a session card.",
            "زمان پایین بودن دست‌ها", "مدت پایین نگه داشتن دست‌ها پیش از اشاره به کارت تمرین.",
            0.1f..0.6f, 0.02f, " s", { it.menuGridNeutralSeconds }, { s, v -> s.copy(menuGridNeutralSeconds = v) }),
        number("menuGridHoldSeconds", "Point to open time", "How long to keep pointing at a card to open it.",
            "زمان اشاره برای باز کردن", "مدت اشاره به کارت برای باز کردن آن.",
            0.6f..3f, 0.1f, " s", { it.menuGridHoldSeconds }, { s, v -> s.copy(menuGridHoldSeconds = v) }),
        number("menuGridColumnPercent", "Low hand reach", "How far from the body a low hand still points at a card, relative to torso height.",
            "فاصله دست پایین", "دست پایین تا چه فاصله‌ای از بدن هنوز اشاره به حساب می‌آید، نسبت به قد بالاتنه.",
            20f..70f, 2f, " %", { it.menuGridColumnPercent }, { s, v -> s.copy(menuGridColumnPercent = v) }),
        number("menuGridRowPercent", "Menu row height", "Vertical tolerance relative to torso height.",
            "ارتفاع ردیف منو", "محدوده عمودی نسبت به قد بالاتنه.",
            14f..44f, 2f, " %", { it.menuGridRowPercent }, { s, v -> s.copy(menuGridRowPercent = v) }),
        number("menuGridRowSplitPercent", "Change of row", "How far below your shoulder the pointer goes from the top row to the bottom row, relative to torso height.",
            "جابه‌جایی بین ردیف‌ها", "فاصله زیر شانه که اشاره‌گر از ردیف بالا به ردیف پایین می‌رود، نسبت به قد بالاتنه.",
            0f..40f, 2f, " %", { it.menuGridRowSplitPercent }, { s, v -> s.copy(menuGridRowSplitPercent = v) }),
        number("menuGridAimTolerancePercent", "Pointing tolerance", "How far your hand can wobble at a card edge, as a percentage of torso height.",
            "تلورانس اشاره", "میزان لرزش مجاز دست در لبه کارت، به درصدی از قد بالاتنه.",
            0f..12f, 1f, " %", { it.menuGridAimTolerancePercent }, { s, v -> s.copy(menuGridAimTolerancePercent = v) }),
        number("exitPoseTolerancePercent", "Exit pose tolerance", "How much crossed wrists can overlap or vary in height during the X gesture.",
            "انعطاف حرکت خروج", "میزان اختلاف ارتفاع مجاز مچ دست‌ها هنگام حرکت ضربدر (X).",
            0f..15f, 1f, " %", { it.exitPoseTolerancePercent }, { s, v -> s.copy(exitPoseTolerancePercent = v) }),
        number("menuHoldSeconds", "Gesture hold time", "How long to hold a menu gesture to go back, start, or replay.",
            "زمان نگه داشتن حرکت منو", "مدت نگه داشتن حرکت دست برای بازگشت، شروع یا تکرار.",
            0.4f..2f, 0.1f, " s", { it.menuHoldSeconds }, { s, v -> s.copy(menuHoldSeconds = v) }),
        number("menuReachPercent", "Raise-hand reach", "How high to raise your hand to start or replay.",
            "ارتفاع بالا بردن دست", "ارتفاع لازم بالا بردن دست برای شروع یا تکرار.",
            25f..75f, 5f, " %", { it.menuReachPercent }, { s, v -> s.copy(menuReachPercent = v) }),
        number("menuRaiseGraceSeconds", "Raised hand tracking gap", "How long to keep a start or replay hold when the camera briefly loses the raised hand.",
            "مهلت قطع ردیابی دست بالا", "مدت حفظ پیشرفت شروع یا تکرار در صورت گم شدن لحظه‌ای دست بالا رفته.",
            0.15f..1.0f, 0.05f, " s", { it.menuRaiseGraceSeconds }, { s, v -> s.copy(menuRaiseGraceSeconds = v) }),
        number("menuTrackingGraceSeconds", "Gesture tracking gap", "How long the menu accepts a gap between camera poses before restarting the hold.",
            "مهلت وقفه ردیابی حرکت", "مدت پذیرش وقفه کوتاه در ردیابی پیش از ریست شدن حرکت منو.",
            0.15f..1.0f, 0.05f, " s", { it.menuTrackingGraceSeconds }, { s, v -> s.copy(menuTrackingGraceSeconds = v) }),
        number("exitHoldSeconds", "Exit hold time", "How long to hold crossed arms (X) over your chest to exit back to the menu.",
            "زمان نگه داشتن برای خروج", "مدت ضربدری نگه داشتن دست‌ها (X) روی سینه برای خروج به منو.",
            1.5f..5f, 0.5f, " s", { it.exitHoldSeconds }, { s, v -> s.copy(exitHoldSeconds = v) }),
    )
    val yogaSessions = listOf(
        poseTolerancePercent,
        NumberSpec(
            "yogaFlowHoldSeconds",
            "Intermediate pose hold",
            "How long you hold each pose during a 15, 20, or 30-minute Intermediate Yoga class.",
            15f, 45f, 5f, enUnit = " s",
            faLabel = "مدت نگه‌داشتن هر حرکت یوگا ساده",
            faHelp = "مدت ماندن در هر حرکت در کلاس‌های ۱۵، ۲۰ یا ۳۰ دقیقه‌ای یوگا ساده.",
            read = { it.yogaFlowHoldSeconds.toFloat() }, write = { s, v -> s.copy(yogaFlowHoldSeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "yogaFlowRestSeconds",
            "Transition breath time",
            "Time to step into the next pose between Intermediate Yoga holds.",
            4f, 12f, 2f, enUnit = " s",
            faLabel = "زمان تنفس و تغییر حرکت",
            faHelp = "فرصت آماده‌سازی برای حرکت بعدی بین حرکات یوگا ساده.",
            read = { it.yogaFlowRestSeconds.toFloat() }, write = { s, v -> s.copy(yogaFlowRestSeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "yogaTrainerHoldSeconds",
            "Beginner pose hold",
            "How long to hold good form to master each pose in Yoga for Beginners.",
            3f, 12f, 1f, enUnit = " s",
            faLabel = "زمان تسلط بر حرکت یوگا آموزشی",
            faHelp = "مدت حفظ فرم درست برای تکمیل هر حرکت در یوگا آموزشی.",
            read = { it.yogaTrainerHoldSeconds }, write = { s, v -> s.copy(yogaTrainerHoldSeconds = v) },
        ),
        number("yogaTransitionSeconds", "Time to get into a pose", "The pause before each pose in Yoga for Beginners; it grows when the coach explains the pose.",
            "زمان رفتن به هر حالت", "مکث قبل از هر حالت در یوگا آموزشی؛ وقتی مربی توضیح می‌دهد بیشتر می‌شود.",
            3f..15f, 1f, " s", { it.yogaTransitionSeconds.toFloat() }, { s, v -> s.copy(yogaTransitionSeconds = v.roundToInt()) }),
        number("yogaAttemptSeconds", "Longest try at a pose", "Yoga for Beginners moves on after this long if the pose was not held.",
            "بیشترین زمان هر حالت", "اگر حالت نگه داشته نشد، یوگا آموزشی بعد از این مدت سراغ حالت بعدی می‌رود.",
            15f..60f, 5f, " s", { it.yogaAttemptSeconds.toFloat() }, { s, v -> s.copy(yogaAttemptSeconds = v.roundToInt()) }),
        number("yogaBreathCycleSeconds", "Breath in yoga", "One breath in and out while holding a pose.",
            "نفس در یوگا", "طول یک دم و بازدم در هر حالت.",
            4f..12f, 0.5f, " s", { it.yogaBreathCycleSeconds }, { s, v -> s.copy(yogaBreathCycleSeconds = v) }),
    )
    val morningWorkout = listOf(
        NumberSpec(
            "workoutDemoHoldMs",
            "Demo pose hold",
            "Time spent at each end of a two-pose movement in the demonstration and preview.",
            0f, 1000f, 20f, enUnit = " ms",
            faLabel = "مکث نمایش حرکت",
            faHelp = "مدت مکث در هر انتهای حرکت دوحالته در نمایش و پیش‌نمایش.",
            read = { it.workoutDemoHoldMs.toFloat() }, write = { s, v -> s.copy(workoutDemoHoldMs = v.roundToInt()) },
        ),
        NumberSpec(
            "workoutWorkSeconds",
            "Exercise interval",
            "Seconds of active exercise per station in Morning Workout.",
            20f, 60f, 5f, enUnit = " s",
            faLabel = "مدت هر تمرین",
            faHelp = "مدت انجام هر حرکت ورزشی در ورزش صبحگاهی.",
            read = { it.workoutWorkSeconds.toFloat() }, write = { s, v -> s.copy(workoutWorkSeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "workoutRestSeconds",
            "Rest between exercises",
            "Seconds to catch your breath and preview the next exercise.",
            5f, 30f, 5f, enUnit = " s",
            faLabel = "استراحت بین تمرین‌ها",
            faHelp = "فرصت نفس‌گیری و مشاهده حرکت بعدی.",
            read = { it.workoutRestSeconds.toFloat() }, write = { s, v -> s.copy(workoutRestSeconds = v.roundToInt()) },
        ),
    )
    val deskRelief = listOf(
        NumberSpec(
            "deskReliefWorkSeconds",
            "Relief exercise time",
            "Seconds spent on each wrist, neck, shoulder, or posture exercise in Desk & Mouse Relief.",
            15f, 60f, 5f, enUnit = " s",
            faLabel = "مدت هر حرکت رفع خستگی",
            faHelp = "مدت انجام هر تمرین مچ، گردن، شانه یا اصلاح فرم در رفع خستگی میز و ماوس.",
            read = { it.deskReliefWorkSeconds.toFloat() }, write = { s, v -> s.copy(deskReliefWorkSeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "deskReliefReadySeconds",
            "Get-ready time",
            "Seconds to get into the next move's starting position.",
            3f, 15f, 1f, enUnit = " s",
            faLabel = "زمان آماده شدن",
            faHelp = "فرصت قرار گرفتن در وضعیت شروع حرکت بعدی.",
            read = { it.deskReliefReadySeconds.toFloat() }, write = { s, v -> s.copy(deskReliefReadySeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "deskReliefBreakSeconds",
            "Breathing break",
            "Seconds to breathe and relax after each body area (hands, neck, back, hips) in breaks of 10 minutes or more.",
            0f, 30f, 5f, enUnit = " s", enZeroLabel = "Off",
            faLabel = "استراحت تنفسی",
            faHelp = "فرصت نفس کشیدن و رها کردن بدن بعد از هر بخش (دست، گردن، کمر، لگن) در جلسه‌های ۱۰ دقیقه و بیشتر.",
            read = { it.deskReliefBreakSeconds.toFloat() }, write = { s, v -> s.copy(deskReliefBreakSeconds = v.roundToInt()) },
        ),
    )
    val voiceCoach = listOf(
        number("coachFullExplanations", "Sessions with full explanations",
            "In how many sessions the coach explains a move in full. After that it only names the move. 0 never explains.",
            "تعداد جلسه با توضیح کامل", "در چند جلسه‌ی اول هر حرکت کامل توضیح داده شود. بعد از آن فقط اسم حرکت گفته می‌شود. با صفر، هیچ‌وقت توضیح داده نمی‌شود.",
            0f..10f, 1f, "", { it.coachFullExplanations.toFloat() }, { s, v -> s.copy(coachFullExplanations = v.roundToInt()) }),
        number("coachWaitRepeatSeconds", "Repeat of “get into view”", "Time before the coach asks again when it cannot see you.",
            "تکرارِ «بیا در کادر»", "وقتی دیده نمی‌شوی، مربی بعد از این مدت دوباره می‌گوید.",
            10f..60f, 5f, " s", { it.coachWaitRepeatSeconds.toFloat() }, { s, v -> s.copy(coachWaitRepeatSeconds = v.roundToInt()) }),
        number("breathCycleSeconds", "Breath in rests", "One breath in and out, in rests and holds.",
            "نفس در استراحت", "طول یک دم و بازدم در استراحت و مکث.",
            4f..12f, 0.5f, " s", { it.breathCycleSeconds }, { s, v -> s.copy(breathCycleSeconds = v) }),
        number("praiseReps", "Praise after good reps", "Good reps in a row before the coach praises you.",
            "تشویق بعد از تکرار خوب", "تعداد تکرارِ خوبِ پشت سر هم تا مربی تشویق کند.",
            2f..10f, 1f, "", { it.praiseReps.toFloat() }, { s, v -> s.copy(praiseReps = v.roundToInt()) }),
        number("praiseHoldSeconds", "Praise after a good hold", "Seconds of good form in a held move before the coach praises you.",
            "تشویق بعد از مکث خوب", "چند ثانیه فرم درست در حرکت‌های ثابت تا مربی تشویق کند.",
            3f..20f, 1f, " s", { it.praiseHoldSeconds.toFloat() }, { s, v -> s.copy(praiseHoldSeconds = v.roundToInt()) }),
    )
    val guide = listOf(
        number("guideNoticeSeconds", "Greeting after", "How long someone is in front of the camera before the coach greets them.",
            "سلام بعد از", "کسی چه مدت جلوی دوربین باشد تا مربی سلام کند.",
            0.5f..5f, 0.5f, " s", { it.guideNoticeSeconds }, { s, v -> s.copy(guideNoticeSeconds = v) }),
        number("guideAwaySeconds", "Greeting again after", "How long someone has to be gone to be greeted again.",
            "سلام دوباره بعد از", "کسی چه مدت نباشد تا مربی دوباره به او سلام کند.",
            15f..600f, 15f, " s", { it.guideAwaySeconds.toFloat() }, { s, v -> s.copy(guideAwaySeconds = v.roundToInt()) }),
        number("guideRepeatSeconds", "Explains again after", "How long nothing happens before the coach explains again how to choose.",
            "توضیح دوباره بعد از", "اگر کاری نکنی، مربی بعد از این مدت دوباره می‌گوید چطور انتخاب کنی.",
            10f..60f, 5f, " s", { it.guideRepeatSeconds.toFloat() }, { s, v -> s.copy(guideRepeatSeconds = v.roundToInt()) }),
        number("guideRepeats", "Times explained again", "How many times the coach explains a page again. 0 says it once.",
            "تعداد توضیح دوباره", "مربی هر صفحه را چند بار دوباره توضیح بدهد. با صفر، فقط یک بار می‌گوید.",
            0f..10f, 1f, "", { it.guideRepeats.toFloat() }, { s, v -> s.copy(guideRepeats = v.roundToInt()) }),
    )
    val progress = listOf(
        number("progressWeeks", "Weeks in the chart", "How many weeks the weekly training chart shows.",
            "هفته‌های نمودار", "نمودار هفتگی چند هفته را نشان بدهد.",
            4f..12f, 1f, "", { it.progressWeeks.toFloat() }, { s, v -> s.copy(progressWeeks = v.roundToInt()) }),
        number("progressSessions", "Sessions in the chart", "How many of the latest sessions the pain and exercise charts show.",
            "جلسه‌های نمودار", "نمودار درد و نمودار حرکت‌ها چند جلسهٔ آخر را نشان بدهند.",
            5f..14f, 1f, "", { it.progressSessions.toFloat() }, { s, v -> s.copy(progressSessions = v.roundToInt()) }),
    )
    val painCheck = listOf(
        number("painCheckSeconds", "Time to answer", "How long the pain question waits before going on without an answer.",
            "زمان پاسخ", "پرسش درد تا چه مدت منتظر پاسخ می‌ماند.",
            10f..60f, 5f, " s", { it.painCheckSeconds.toFloat() }, { s, v -> s.copy(painCheckSeconds = v.roundToInt()) }),
    )
    val corrections = listOf(
        number("correctionGapSeconds", "Time between corrections", "The shortest pause between two spoken corrections.",
            "فاصله بین تذکرها", "کمترین فاصله بین دو تذکر صوتی.",
            2f..60f, 1f, " s", { it.correctionGapSeconds.toFloat() }, { s, v -> s.copy(correctionGapSeconds = v.roundToInt()) }),
        number("correctionRepeats", "Repeats of one correction", "How often the same mistake may be mentioned within one move. 0 mentions it every time.",
            "تکرار یک تذکر", "یک ایراد در هر حرکت حداکثر چند بار گفته شود. با صفر، هر بار گفته می‌شود.",
            0f..10f, 1f, "", { it.correctionRepeats.toFloat() }, { s, v -> s.copy(correctionRepeats = v.roundToInt()) }),
        number("correctionReps", "Wrong reps before a correction", "Wrong reps in a row before the coach speaks up.",
            "تکرار غلط تا تذکر", "بعد از چند تکرارِ غلطِ پشت سر هم تذکر داده شود.",
            1f..5f, 1f, "", { it.correctionReps.toFloat() }, { s, v -> s.copy(correctionReps = v.roundToInt()) }),
        number("correctionHoldSeconds", "Wrong hold before a correction", "Seconds a held pose may be wrong before the coach speaks up.",
            "مکث غلط تا تذکر", "بعد از چند ثانیه فرم غلط در حرکت‌های ثابت تذکر داده شود.",
            0.5f..10f, 0.5f, " s", { it.correctionHoldSeconds }, { s, v -> s.copy(correctionHoldSeconds = v) }),
        number("coachIdleSeconds", "Standing still before a reminder", "Seconds without moving before the coach tells you to go on.",
            "توقف تا یادآوری", "بعد از چند ثانیه بی‌حرکتی، مربی بگوید ادامه بده.",
            3f..20f, 1f, " s", { it.coachIdleSeconds.toFloat() }, { s, v -> s.copy(coachIdleSeconds = v.roundToInt()) }),
        number("coachMissedRepSeconds", "Moving without a rep before a reminder", "Seconds of moving without one rep that counts before the coach says why.",
            "حرکتِ شمرده‌نشده تا تذکر", "بعد از چند ثانیه حرکت بدون یک تکرارِ درست، مربی دلیلش را بگوید.",
            3f..20f, 1f, " s", { it.coachMissedRepSeconds.toFloat() }, { s, v -> s.copy(coachMissedRepSeconds = v.roundToInt()) }),
        number("fastestRepPercent", "Fastest rep", "Reps quicker than this share of the demonstration's time are too fast. 0 allows any speed.",
            "سریع‌ترین تکرار", "تکراری که از این درصدِ زمانِ نمایش کوتاه‌تر باشد، زیادی سریع است. با صفر، هر سرعتی مجاز است.",
            0f..90f, 5f, " %", { it.fastestRepPercent.toFloat() }, { s, v -> s.copy(fastestRepPercent = v.roundToInt()) }),
    )
    val strict = listOf(
        number("fixWaitSeconds", "Clock waits for a fix", "The longest one move's clock waits for you to put mistakes right. 0 never waits.",
            "توقف زمان تا اصلاح", "زمانِ هر حرکت حداکثر چند ثانیه برای اصلاح ایرادها صبر کند. با صفر، صبر نمی‌کند.",
            0f..60f, 5f, " s", { it.fixWaitSeconds.toFloat() }, { s, v -> s.copy(fixWaitSeconds = v.roundToInt()) }),
    )
    val handCare = listOf(
        NumberSpec(
            "handCareWorkSeconds",
            "Hand exercise time",
            "Seconds spent on each move in the two hand routines, after the coach explains it.",
            20f, 90f, 5f, enUnit = " s",
            faLabel = "مدت هر حرکت دست",
            faHelp = "مدت انجام هر حرکت در دو تمرین دست، بعد از توضیح مربی.",
            read = { it.handCareWorkSeconds.toFloat() }, write = { s, v -> s.copy(handCareWorkSeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "handCoachHoldSeconds",
            "Press and pull hold",
            "How long the coach holds each press, pull and clasp.",
            1f, 5f, 0.5f, enUnit = " s", decimals = 1,
            faLabel = "مکث در فشار و کشش",
            faHelp = "مدتی که مربی هر فشار، کشش یا قفل دست را نگه می‌دارد.",
            read = { it.handCoachHoldSeconds }, write = { s, v -> s.copy(handCoachHoldSeconds = v) },
        ),
        NumberSpec(
            "handCoachTipGapSeconds",
            "Time between tips",
            "The shortest pause between two spoken tips while you do a hand move.",
            2f, 20f, 1f, enUnit = " s",
            faLabel = "فاصله بین نکته‌ها",
            faHelp = "کمترین فاصله بین دو نکته‌ی مربی هنگام انجام حرکت دست.",
            read = { it.handCoachTipGapSeconds.toFloat() }, write = { s, v -> s.copy(handCoachTipGapSeconds = v.roundToInt()) },
        ),
    )
    val kneeCare = listOf(
        NumberSpec(
            "kneeCareWorkSeconds",
            "Knee exercise time",
            "Seconds spent on each knee, thigh or hip exercise in Knee Care.",
            15f, 60f, 5f, enUnit = " s",
            faLabel = "مدت هر حرکت زانو",
            faHelp = "مدت انجام هر تمرین زانو، ران یا لگن در تقویت زانو.",
            read = { it.kneeCareWorkSeconds.toFloat() }, write = { s, v -> s.copy(kneeCareWorkSeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "kneeCareRestSeconds",
            "Rest between knee moves",
            "Seconds to rest and get into position for the next knee exercise.",
            5f, 25f, 5f, enUnit = " s",
            faLabel = "استراحت بین حرکات زانو",
            faHelp = "فرصت استراحت و قرار گرفتن در وضعیت حرکت بعدی.",
            read = { it.kneeCareRestSeconds.toFloat() }, write = { s, v -> s.copy(kneeCareRestSeconds = v.roundToInt()) },
        ),
    )
    val fullBodyBurn = listOf(
        NumberSpec(
            "fullBodyBurnRounds", "Rounds", "Rounds of five moves in Full-Body Burn.",
            1f, 5f, 1f,
            faLabel = "تعداد دور", faHelp = "تعداد دورهای پنج‌حرکتی در تمرین شدید تمام بدن.",
            read = { it.fullBodyBurnRounds.toFloat() }, write = { s, v -> s.copy(fullBodyBurnRounds = v.roundToInt()) },
        ),
        NumberSpec(
            "fullBodyBurnWorkSeconds", "Work time", "Seconds of work on each Full-Body Burn move.",
            20f, 60f, 5f, enUnit = " s",
            faLabel = "زمان تمرین", faHelp = "مدت انجام هر حرکت در تمرین شدید تمام بدن.",
            read = { it.fullBodyBurnWorkSeconds.toFloat() }, write = { s, v -> s.copy(fullBodyBurnWorkSeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "fullBodyBurnRestSeconds", "Rest time", "Seconds of rest before each next Full-Body Burn move.",
            10f, 40f, 5f, enUnit = " s",
            faLabel = "زمان استراحت", faHelp = "مدت استراحت پیش از هر حرکت بعدی در تمرین شدید تمام بدن.",
            read = { it.fullBodyBurnRestSeconds.toFloat() }, write = { s, v -> s.copy(fullBodyBurnRestSeconds = v.roundToInt()) },
        ),
    )
    val lowImpactCardio = listOf(
        NumberSpec(
            "lowImpactCircuits", "Circuits", "Circuits between the warm-up and the burnout in Low-Impact Cardio.",
            1f, 5f, 1f,
            faLabel = "تعداد مدار", faHelp = "تعداد مدارهای بین گرم‌کردن و بخش پایانی در هوازی کم‌فشار.",
            read = { it.lowImpactCircuits.toFloat() }, write = { s, v -> s.copy(lowImpactCircuits = v.roundToInt()) },
        ),
        NumberSpec(
            "lowImpactWorkSeconds", "Work time", "Seconds on each circuit move; the warm-up and cool-down moves take three quarters of it.",
            20f, 60f, 5f, enUnit = " s",
            faLabel = "زمان تمرین", faHelp = "مدت هر حرکت مدار؛ حرکات گرم‌کردن و سردکردن سه‌چهارم آن طول می‌کشند.",
            read = { it.lowImpactWorkSeconds.toFloat() }, write = { s, v -> s.copy(lowImpactWorkSeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "lowImpactMarchSeconds", "Marching recovery", "Seconds of marching on the spot between circuit moves.",
            10f, 40f, 5f, enUnit = " s",
            faLabel = "ریکاوری با رژه", faHelp = "مدت رژه درجا بین حرکات مدار.",
            read = { it.lowImpactMarchSeconds.toFloat() }, write = { s, v -> s.copy(lowImpactMarchSeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "lowImpactBreakSeconds", "Water break", "Seconds of water break halfway through the circuits, with three or more circuits.",
            0f, 90f, 10f, enUnit = " s", enZeroLabel = "Off",
            faLabel = "استراحت آب", faHelp = "مدت استراحت برای نوشیدن آب در میانه مدارها، وقتی سه مدار یا بیشتر باشد.",
            read = { it.lowImpactBreakSeconds.toFloat() }, write = { s, v -> s.copy(lowImpactBreakSeconds = v.roundToInt()) },
        ),
    )
    val backCore = listOf(
        NumberSpec(
            "backCoreRounds", "Rounds", "Times through the ten Back Pain Core moves.",
            1f, 3f, 1f,
            faLabel = "تعداد دور", faHelp = "تعداد دفعات انجام ده حرکت تقویت مرکز بدن برای کمردرد.",
            read = { it.backCoreRounds.toFloat() }, write = { s, v -> s.copy(backCoreRounds = v.roundToInt()) },
        ),
        NumberSpec(
            "backCoreWorkSeconds", "Work time", "Seconds on each Back Pain Core move.",
            20f, 60f, 5f, enUnit = " s",
            faLabel = "زمان تمرین", faHelp = "مدت انجام هر حرکت تقویت مرکز بدن.",
            read = { it.backCoreWorkSeconds.toFloat() }, write = { s, v -> s.copy(backCoreWorkSeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "backCoreRestSeconds", "Rest time", "Seconds to rest and get into position for the next Back Pain Core move.",
            10f, 40f, 5f, enUnit = " s",
            faLabel = "زمان استراحت", faHelp = "فرصت استراحت و قرار گرفتن در وضعیت حرکت بعدی.",
            read = { it.backCoreRestSeconds.toFloat() }, write = { s, v -> s.copy(backCoreRestSeconds = v.roundToInt()) },
        ),
    )
    val heartHealth = listOf(
        NumberSpec(
            "heartHealthWorkSeconds", "Work time", "Seconds on each Heart Health Cardio move; the cool-down moves take half of it.",
            20f, 60f, 5f, enUnit = " s",
            faLabel = "زمان تمرین", faHelp = "مدت هر حرکت هوازی سلامت قلب؛ حرکت‌های سردکردن نصف این زمان طول می‌کشند.",
            read = { it.heartHealthWorkSeconds.toFloat() }, write = { s, v -> s.copy(heartHealthWorkSeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "heartHealthMarchSeconds", "March between moves", "Seconds of marching on the spot between moves. The coach takes longer to explain a new one.",
            10f, 40f, 5f, enUnit = " s",
            faLabel = "رژه بین حرکت‌ها", faHelp = "مدت رژه‌ی درجا بین حرکت‌ها. توضیح حرکت تازه بیشتر طول می‌کشد.",
            read = { it.heartHealthMarchSeconds.toFloat() }, write = { s, v -> s.copy(heartHealthMarchSeconds = v.roundToInt()) },
        ),
    )
    /** The neck, lower-back and leg-vein sessions. */
    val care = listOf(
        NumberSpec(
            "neckCareRounds", "Neck rounds", "Times through the Neck Disc Care moves.",
            1f, 3f, 1f,
            faLabel = "دورهای گردن", faHelp = "تعداد دفعات انجام حرکت‌های مراقبت از دیسک گردن.",
            read = { it.neckCareRounds.toFloat() }, write = { s, v -> s.copy(neckCareRounds = v.roundToInt()) },
        ),
        NumberSpec(
            "discCareRounds", "Lower-back rounds", "Times through the Lower-Back Disc Care moves.",
            1f, 3f, 1f,
            faLabel = "دورهای کمر", faHelp = "تعداد دفعات انجام حرکت‌های مراقبت از دیسک کمر.",
            read = { it.discCareRounds.toFloat() }, write = { s, v -> s.copy(discCareRounds = v.roundToInt()) },
        ),
        NumberSpec(
            "veinCareRounds", "Leg rounds", "Times through the Leg Vein Care moves, before the last rest with the legs up.",
            1f, 3f, 1f,
            faLabel = "دورهای پا", faHelp = "تعداد دفعات انجام حرکت‌های مراقبت از رگ‌های پا، قبل از استراحت آخر با پاهای بالا.",
            read = { it.veinCareRounds.toFloat() }, write = { s, v -> s.copy(veinCareRounds = v.roundToInt()) },
        ),
        NumberSpec(
            "careWorkSeconds", "Work time", "Seconds on each neck, lower-back and leg-vein move. Small moves take less, resting ones more.",
            20f, 60f, 5f, enUnit = " s",
            faLabel = "زمان تمرین", faHelp = "مدت هر حرکت گردن، کمر و رگ پا. حرکت‌های کوچک کمتر و حالت‌های استراحت بیشتر طول می‌کشند.",
            read = { it.careWorkSeconds.toFloat() }, write = { s, v -> s.copy(careWorkSeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "careRestSeconds", "Rest time", "Seconds to get into position for the next move.",
            5f, 40f, 5f, enUnit = " s",
            faLabel = "زمان استراحت", faHelp = "فرصت قرار گرفتن در وضعیت حرکت بعدی.",
            read = { it.careRestSeconds.toFloat() }, write = { s, v -> s.copy(careRestSeconds = v.roundToInt()) },
        ),
    )
    val stretch = listOf(
        NumberSpec(
            "stretchRounds", "Rounds", "Times through the sixteen stretches.",
            1f, 3f, 1f,
            faLabel = "دورها", faHelp = "تعداد دفعات انجام شانزده کشش.",
            read = { it.stretchRounds.toFloat() }, write = { s, v -> s.copy(stretchRounds = v.roundToInt()) },
        ),
        NumberSpec(
            "stretchHoldSeconds", "Hold time", "Seconds in each stretch.",
            15f, 90f, 5f, enUnit = " s",
            faLabel = "زمان کشش", faHelp = "مدت ماندن در هر کشش.",
            read = { it.stretchHoldSeconds.toFloat() }, write = { s, v -> s.copy(stretchHoldSeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "stretchReadySeconds", "Time to change position", "Seconds to get into the next stretch. The coach takes longer to explain a new one.",
            5f, 40f, 5f, enUnit = " s",
            faLabel = "زمان تغییر وضعیت", faHelp = "فرصت رفتن به کشش بعدی. توضیح حرکت تازه بیشتر طول می‌کشد.",
            read = { it.stretchReadySeconds.toFloat() }, write = { s, v -> s.copy(stretchReadySeconds = v.roundToInt()) },
        ),
    )
    val advancedYoga = listOf(
        NumberSpec(
            "advancedYogaRounds", "Rounds", "Times through the 27-pose advanced yoga flow.",
            1f, 3f, 1f,
            faLabel = "دورها", faHelp = "تعداد دفعات انجام ۲۷ حرکت یوگا حرفه‌ای.",
            read = { it.advancedYogaRounds.toFloat() }, write = { s, v -> s.copy(advancedYogaRounds = v.roundToInt()) },
        ),
        NumberSpec(
            "advancedYogaHoldSeconds", "Pose time", "Seconds in each pose of the flow.",
            15f, 90f, 5f, enUnit = " s",
            faLabel = "زمان هر حرکت", faHelp = "مدت ماندن در هر حرکت یوگا حرفه‌ای.",
            read = { it.advancedYogaHoldSeconds.toFloat() }, write = { s, v -> s.copy(advancedYogaHoldSeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "advancedYogaReadySeconds", "Transition time", "Seconds to flow into the next pose. The coach takes longer to explain a new one.",
            4f, 30f, 2f, enUnit = " s",
            faLabel = "زمان انتقال", faHelp = "فرصت رفتن به حرکت بعدی. توضیح حرکت تازه بیشتر طول می‌کشد.",
            read = { it.advancedYogaReadySeconds.toFloat() }, write = { s, v -> s.copy(advancedYogaReadySeconds = v.roundToInt()) },
        ),
    )
    val trainerSetRest = NumberSpec(
        "trainerSetRestSeconds",
        "Rest between sets",
        "Recovery time between sets of the same exercise in Personal Trainer sessions.",
        15f, 120f, 5f, enUnit = " s",
        faLabel = "استراحت بین ست‌ها",
        faHelp = "زمان استراحت بین ست‌های یک حرکت در جلسات مربی شخصی.",
        read = { it.trainerSetRestSeconds.toFloat() },
        write = { s, v -> s.copy(trainerSetRestSeconds = v.roundToInt()) },
    )
    val trainerExerciseRest = NumberSpec(
        "trainerExerciseRestSeconds",
        "Rest between exercises",
        "Transition rest before starting the next exercise in Personal Trainer sessions.",
        10f, 60f, 5f, enUnit = " s",
        faLabel = "استراحت بین حرکات",
        faHelp = "زمان استراحت هنگام رفتن به حرکت بعدی در جلسات مربی شخصی.",
        read = { it.trainerExerciseRestSeconds.toFloat() },
        write = { s, v -> s.copy(trainerExerciseRestSeconds = v.roundToInt()) },
    )
    val trainer = listOf(
        NumberSpec(
            "builderIntervalSeconds", "Workout interval", "Target work time in a custom workout before adjustments for form and effort.",
            20f, 60f, 5f, enUnit = " s", faLabel = "زمان هر نوبت تمرین", faHelp = "زمان هدف پیش از تنظیم با توجه به فرم و فشار تمرین.",
            read = { it.builderIntervalSeconds.toFloat() }, write = { s, v -> s.copy(builderIntervalSeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "builderPainHistory", "Recent pain reports", "Previous guided sessions checked for painful areas in a custom workout.",
            1f, 10f, 1f, faLabel = "سابقهٔ درد", faHelp = "تعداد جلسات قبلی برای بررسی محل درد در تمرین اختصاصی.",
            read = { it.builderPainHistory.toFloat() }, write = { s, v -> s.copy(builderPainHistory = v.roundToInt()) },
        ),
        NumberSpec(
            "builderRecoveryHours", "Recovery window", "Hours to give recently trained muscles lower priority in a custom workout.",
            1f, 72f, 1f, enUnit = " h", faLabel = "فرصت بازیابی", faHelp = "ساعت‌های اولویت کمتر برای عضلاتی که به‌تازگی تمرین کرده‌اند.",
            read = { it.builderRecoveryHours.toFloat() }, write = { s, v -> s.copy(builderRecoveryHours = v.roundToInt()) },
        ),
        NumberSpec(
            "muscleHighSets", "High activity", "Logged sets per muscle in the selected period to mark high volume.",
            3f, 60f, 1f, faLabel = "فعالیت زیاد", faHelp = "تعداد ست برای نمایش حجم تمرین زیاد هر عضله در بازهٔ انتخابی.",
            read = { it.muscleHighSets.toFloat() }, write = { s, v -> s.copy(muscleHighSets = v.roundToInt()) },
        ),
        NumberSpec(
            "builderBaseDifficulty", "Beginner difficulty limit", "The next two levels each allow one more difficulty grade.",
            1f, 3f, 1f, faLabel = "حد سختی مبتدی", faHelp = "هر سطح بالاتر یک درجه سختی بیشتر دارد.",
            read = { it.builderBaseDifficulty.toFloat() }, write = { s, v -> s.copy(builderBaseDifficulty = v.roundToInt()) },
        ),
        NumberSpec(
            "trainerGoodFormThresholdPercent",
            "Form bar to progress",
            "Minimum percentage of good-form reps needed before the personal trainer increases reps or advances to a harder move.",
            50f, 95f, 5f, enUnit = " %",
            faLabel = "حداقل فرم درست برای ارتقا",
            faHelp = "حداقل درصد تکرارهای با فرم درست که پیش از افزایش تعداد تکرار یا رفتن به سطح بالاتر لازم است.",
            read = { it.trainerGoodFormThresholdPercent.toFloat() },
            write = { s, v -> s.copy(trainerGoodFormThresholdPercent = v.roundToInt()) },
        ),
        trainerSetRest,
        trainerExerciseRest,
        NumberSpec(
            "trainerProgressionStepPercent",
            "Progression pace",
            "How much the personal trainer increases your working reps after a clean, comfortable session (always at least +1 rep).",
            5f, 30f, 5f, enUnit = " %",
            faLabel = "سرعت افزایش فشار تمرین",
            faHelp = "درصد افزایش تکرارها پس از یک جلسهٔ موفق و با فرم درست (همیشه حداقل ۱ تکرار بیشتر).",
            read = { it.trainerProgressionStepPercent.toFloat() },
            write = { s, v -> s.copy(trainerProgressionStepPercent = v.roundToInt()) },
        ),
        NumberSpec(
            "trainerDeloadAfterDays",
            "Return-after-break ease",
            "Days without training before the personal trainer gently reduces volume for your comeback session.",
            3f, 21f, 1f, enUnit = " d",
            faLabel = "تعدیل پس از وقفه",
            faHelp = "تعداد روزهای دوری از تمرین که پس از آن مربی در جلسهٔ بازگشت فشار را کمی سبک‌تر می‌کند.",
            read = { it.trainerDeloadAfterDays.toFloat() },
            write = { s, v -> s.copy(trainerDeloadAfterDays = v.roundToInt()) },
        ),
    )
    val heartProgramme = listOf(
        number("heartWarmUpPercent", "Warm-up", "Share of the session that warms the heart up slowly.",
            "گرم‌کردن", "سهمی از جلسه که قلب را آرام‌آرام گرم می‌کند.",
            20f..40f, 5f, " %", { it.heartWarmUpPercent.toFloat() }, { s, v -> s.copy(heartWarmUpPercent = v.roundToInt()) }),
        number("heartCoolDownPercent", "Cool-down", "Share of the session that lets the heart settle again.",
            "سردکردن", "سهمی از جلسه که قلب را دوباره آرام می‌کند.",
            20f..40f, 5f, " %", { it.heartCoolDownPercent.toFloat() }, { s, v -> s.copy(heartCoolDownPercent = v.roundToInt()) }),
        number("heartStartWorkSeconds", "First efforts", "How long each effort lasts at the start of the programme.",
            "تلاش‌های اول", "مدت هر حرکت در شروع برنامه.",
            15f..60f, 5f, " s", { it.heartStartWorkSeconds.toFloat() }, { s, v -> s.copy(heartStartWorkSeconds = v.roundToInt()) }),
        number("heartWorkStepSeconds", "Added per level", "How much longer each effort gets when sessions feel comfortable.",
            "افزایش در هر سطح", "وقتی جلسه‌ها راحت باشند، هر حرکت این‌قدر طولانی‌تر می‌شود.",
            5f..30f, 5f, " s", { it.heartWorkStepSeconds.toFloat() }, { s, v -> s.copy(heartWorkStepSeconds = v.roundToInt()) }),
        number("heartMaxWorkSeconds", "Longest effort", "Efforts never last longer than this.",
            "بلندترین تلاش", "هیچ حرکتی از این طولانی‌تر نمی‌شود.",
            60f..180f, 10f, " s", { it.heartMaxWorkSeconds.toFloat() }, { s, v -> s.copy(heartMaxWorkSeconds = v.roundToInt()) }),
        number("heartEasySeconds", "Easy steps after each effort", "Slow side steps that keep the legs moving.",
            "قدم آرام بعد از هر تلاش", "گام‌های آهسته که پاها را در حرکت نگه می‌دارند.",
            20f..90f, 5f, " s", { it.heartEasySeconds.toFloat() }, { s, v -> s.copy(heartEasySeconds = v.roundToInt()) }),
        number("heartPauseSeconds", "Pause before each effort", "The coach shows the move in this time.",
            "مکث پیش از هر تلاش", "مربی در این زمان حرکت را نشان می‌دهد.",
            5f..45f, 5f, " s", { it.heartPauseSeconds.toFloat() }, { s, v -> s.copy(heartPauseSeconds = v.roundToInt()) }),
        number("heartArmsAfterMonths", "Arm moves after surgery", "Months the breastbone gets to heal before arm moves come in.",
            "حرکت دست بعد از عمل", "ماه‌هایی که جناغ سینه برای جوش خوردن وقت دارد.",
            3f..12f, 1f, " mo", { it.heartArmsAfterMonths.toFloat() }, { s, v -> s.copy(heartArmsAfterMonths = v.roundToInt()) }),
    )
    val easierFromAge = number("easierFromAge", "Easier settings from age", "From this age a new profile starts with large text, a slower voice, captions and longer rests.",
        "تنظیم راحت‌تر از سن", "از این سن، پروفایل با نوشتهٔ درشت، صدای آهسته‌تر، زیرنویس و استراحت بیشتر شروع می‌شود.",
        50f..90f, 5f, "", { it.easierFromAge.toFloat() }, { s, v -> s.copy(easierFromAge = v.roundToInt()) })
    val idleAutoCloseMinutes = NumberSpec(
        "idleAutoCloseMinutes",
        "Auto-close when idle",
        "Closes the app to save battery and cool the phone after this many minutes without an active session. Set to Off to stay open.",
        0f, 30f, 1f, enUnit = " min", enZeroLabel = "Off",
        faLabel = "بستن خودکار در حالت بیکار",
        faHelp = "پس از این تعداد دقیقه بدون فعالیت، برنامه برای حفظ باتری و خنک ماندن گوشی بسته می‌شود. روی خاموش بگذارید تا باز بماند.",
        read = { it.idleAutoCloseMinutes.toFloat() },
        write = { s, v -> s.copy(idleAutoCloseMinutes = v.roundToInt()) },
    )
    val power = listOf(idleAutoCloseMinutes)
    val all = playZone + playerLossToleranceList + tracking + fingers + round + yogaSessions + morningWorkout + deskRelief + voiceCoach + painCheck + corrections + strict + handCare + kneeCare + fullBodyBurn + lowImpactCardio + heartHealth + backCore + care + stretch + advancedYoga + trainer + heartProgramme + easierFromAge + progress + gestureMenu + guide + display + audio + power
}

/** All validation problems, or an empty list when the settings are usable. */
fun AppSettings.validationErrors(): List<String> = SettingSpecs.all.mapNotNull { it.validate(it.read(this)) }
