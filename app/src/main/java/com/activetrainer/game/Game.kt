package com.activetrainer.game

import android.content.Context
import android.graphics.Canvas
import com.activetrainer.audio.SoundFx
import com.activetrainer.game.motion.DeskReliefGame
import com.activetrainer.game.motion.MorningWorkoutGame
import com.activetrainer.game.motion.ReliefProgram
import com.activetrainer.game.motion.YogaFlowGame
import com.activetrainer.game.motion.YogaTrainerGame
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.pose.FrameTransform
import com.activetrainer.pose.TrackedPlayer
import com.activetrainer.settings.AppSettings
import com.activetrainer.settings.GameDifficulty
import com.activetrainer.settings.SettingSpecs
import kotlin.math.roundToInt

/** Sessions draw into a fixed 16:9 space; each screen scales it to fit (letterboxed). */
object GameSpace {
    const val WIDTH = 1920f
    const val HEIGHT = 1080f
}

data class GameSummary(
    val phase: String,
    val secondsLeft: Int,
    val scores: List<Int>,
    val mistakes: Int = 0,
    val playerMistakes: Map<Int, Int> = emptyMap(),
    val goal: String? = null,
    val streak: Int = 0,
    val wave: Int = 1,
    val feverActive: Boolean = false,
    val statusBadge: String? = null,
)

internal interface EliminationAwareGame {
    fun setEliminatedPlayers(slots: Set<Int>)
}

interface Game {
    val kind: GameKind
    val roundFinished: Boolean get() = false
    val firstPersonRideActive: Boolean get() = false
    val musicActive: Boolean get() = false
    /** The current exercise checks fingers or wrists, so hands should be tracked. */
    val wantsHands: Boolean get() = false
    val currentMusic: SoundFx.Music? get() = if (musicActive) kind.backgroundMusic else null
    val currentMusicPlaylist: List<SoundFx.Music> get() = if (musicActive) kind.backgroundPlaylist else emptyList()
    fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings)
    fun animateResults(dtMs: Long) {}
    fun draw(canvas: Canvas)

    /** Drawn after the body skeletons, for readouts that sit on the user's body. */
    fun drawForeground(canvas: Canvas) {}
    fun summary(): GameSummary
    fun release() {}
}

enum class GameKind(
    private val enTitle: String,
    private val faTitle: String,
    private val enDescription: String,
    private val faDescription: String,
    private val enCategory: String,
    private val faCategory: String,
    val supportedPlayers: Int,
    val accentColor: Int,
    val secondaryColor: Int,
) {
    YOGA_TRAINER(
        "Yoga Trainer", "مربی یوگا",
        "Pose-by-pose yoga with live form feedback. Hold each pose with good alignment to move on.",
        "تمرین کامل یوگا حرکت‌به‌حرکت با راهنمای زنده فرم بدن و نگه‌داشتن دقیق حرکات.",
        "Yoga", "یوگا", 4, 0xFF2DD4BF.toInt(), 0xFF34D399.toInt(),
    ),
    YOGA_FLOW(
        "Yoga Flow", "یوگا فلو",
        "A 15, 20 or 30-minute yoga class that flows from warm-up to deep stretch.",
        "کلاس کامل ۱۵، ۲۰ یا ۳۰ دقیقه‌ای یوگا از گرم‌کردن تا کشش عمیق و آرامش.",
        "Yoga", "یوگا", 4, 0xFF38BDF8.toInt(), 0xFF818CF8.toInt(),
    ),
    MORNING_WORKOUT(
        "Morning Workout", "ورزش صبحگاهی",
        "A 10 to 30-minute full-body workout: warm-up, cardio, strength and a cool-down stretch, with automatic rep counting.",
        "تمرین ۱۰ تا ۳۰ دقیقه‌ای تمام بدن: گرم‌کردن، هوازی، قدرتی و کشش پایانی، با شمارش خودکار تکرارها.",
        "Fitness", "تناسب اندام", 4, 0xFFFB923C.toInt(), 0xFFFBBF24.toInt(),
    ),
    DESK_RELIEF(
        "Desk & Mouse Relief", "رفع خستگی میز و ماوس",
        "A 5 to 20-minute mobility routine for long hours at a desk: wrists and forearms, neck, rounded shoulders, upper back and hips.",
        "تمرین تخصصی ۵، ۱۰، ۱۵ یا ۲۰ دقیقه‌ای برای رفع خستگی کار با ماوس، کیبورد و نشستن پشت میز: مچ و ساعد، گردن، شانه‌ها، بالای کمر و لگن.",
        "Mobility", "تحرک و اصلاح", 4, 0xFF14B8A6.toInt(), 0xFF38BDF8.toInt(),
    ),
    KNEE_CARE(
        "Knee Care", "تقویت زانو",
        "A 10 to 20-minute floor routine that strengthens the thighs and hips around a painful knee: quad sets, leg raises, short-arc quads, bridges and side leg lifts.",
        "تمرین ۱۰ تا ۲۰ دقیقه‌ای روی زمین برای تقویت ران و لگن در زانودرد: انقباض چهارسر، بالا بردن پای صاف، باز کردن زانو روی رول، پل و بالا بردن پا به پهلو.",
        "Rehab", "توانبخشی", 4, 0xFF60A5FA.toInt(), 0xFFA78BFA.toInt(),
    );

    val title: String get() = tr(enTitle, faTitle)
    val description: String get() = tr(enDescription, faDescription)
    val category: String get() = tr(enCategory, faCategory)

    fun playerLimit(configuredPlayers: Int): Int = minOf(configuredPlayers, supportedPlayers)

    fun playersLabel(configuredPlayers: Int): String {
        val limit = playerLimit(configuredPlayers)
        return if (limit == 1) tr("Solo", "تک‌نفره")
        else tr("1–$limit Players", "۱ تا ${AppLocale.num(limit)} نفره")
    }

    fun offset(delta: Int): GameKind = entries[(ordinal + delta).mod(entries.size)]
    val previous: GameKind get() = offset(-1)
    val next: GameKind get() = offset(1)

    internal val backgroundMusic: SoundFx.Music?
        get() = when (this) {
            YOGA_TRAINER, YOGA_FLOW, DESK_RELIEF, KNEE_CARE -> SoundFx.Music.YOGA_ZEN
            MORNING_WORKOUT -> SoundFx.Music.DANCE_TROPICAL
        }

    internal val backgroundPlaylist: List<SoundFx.Music>
        get() = when (this) {
            YOGA_TRAINER, YOGA_FLOW, DESK_RELIEF, KNEE_CARE -> SoundFx.Music.ZEN_PLAYLIST
            MORNING_WORKOUT -> SoundFx.Music.WORKOUT_WARMUP_PLAYLIST
        }

    fun create(
        settings: AppSettings,
        sound: SoundFx,
        progress: GameProgressRepository? = null,
        @Suppress("UNUSED_PARAMETER") context: Context? = null,
    ): Game {
        val limited = settings.copy(maxPlayers = playerLimit(settings.maxPlayers))
        val tuned = limited.effectiveFor(this)
        return when (this) {
            YOGA_TRAINER -> YogaTrainerGame(tuned, sound, progress)
            YOGA_FLOW -> YogaFlowGame(tuned, sound, progress)
            MORNING_WORKOUT -> MorningWorkoutGame(tuned, sound, progress)
            DESK_RELIEF -> DeskReliefGame(tuned, sound, progress)
            KNEE_CARE -> DeskReliefGame(tuned, sound, progress, ReliefProgram.KNEE)
        }
    }
}

fun AppSettings.difficultyFor(kind: GameKind): GameDifficulty = difficultyFor(kind.name)

fun AppSettings.withDifficulty(kind: GameKind, difficulty: GameDifficulty): AppSettings =
    withDifficulty(kind.name, difficulty)

/** Returns a difficulty-tuned copy of [this] for [kind], leaving `MEDIUM` identical to baseline. */
fun AppSettings.effectiveFor(kind: GameKind): AppSettings {
    val diff = difficultyFor(kind)
    if (diff == GameDifficulty.MEDIUM) return this
    val easy = diff == GameDifficulty.EASY

    fun scale(spec: com.activetrainer.settings.NumberSpec, factor: Float): Float =
        spec.snap((spec.read(this) * factor).coerceIn(spec.min, spec.max))

    fun shift(spec: com.activetrainer.settings.NumberSpec, delta: Float): Float =
        spec.snap((spec.read(this) + delta).coerceIn(spec.min, spec.max))

    fun numberSpec(key: String) = SettingSpecs.all.first { it.key == key }
    fun sScale(key: String, easyF: Float, hardF: Float) = scale(numberSpec(key), if (easy) easyF else hardF)
    fun sShift(key: String, easyD: Float, hardD: Float) = shift(numberSpec(key), if (easy) easyD else hardD)

    return when (kind) {
        GameKind.YOGA_TRAINER -> copy(
            yogaTrainerHoldSeconds = sScale("yogaTrainerHoldSeconds", 0.67f, 1.50f),
            poseTolerancePercent = sShift("poseTolerancePercent", 10f, -8f),
            formAngleToleranceDegrees = sShift("formAngleToleranceDegrees", 5f, -4f),
        )
        GameKind.YOGA_FLOW -> copy(
            yogaFlowHoldSeconds = sScale("yogaFlowHoldSeconds", 0.75f, 1.30f).roundToInt(),
            yogaFlowRestSeconds = sShift("yogaFlowRestSeconds", 4f, -2f).roundToInt(),
            poseTolerancePercent = sShift("poseTolerancePercent", 10f, -8f),
            formAngleToleranceDegrees = sShift("formAngleToleranceDegrees", 5f, -4f),
        )
        GameKind.MORNING_WORKOUT -> copy(
            workoutWorkSeconds = sScale("workoutWorkSeconds", 0.80f, 1.25f).roundToInt(),
            workoutRestSeconds = sShift("workoutRestSeconds", 5f, -5f).roundToInt(),
            poseTolerancePercent = sShift("poseTolerancePercent", 8f, -6f),
            formAngleToleranceDegrees = sShift("formAngleToleranceDegrees", 5f, -4f),
        )
        GameKind.DESK_RELIEF -> copy(
            deskReliefWorkSeconds = sScale("deskReliefWorkSeconds", 0.85f, 1.25f).roundToInt(),
            deskReliefReadySeconds = sShift("deskReliefReadySeconds", 2f, -1f).roundToInt(),
            deskReliefBreakSeconds = sShift("deskReliefBreakSeconds", 5f, -5f).roundToInt(),
            poseTolerancePercent = sShift("poseTolerancePercent", 10f, -6f),
            formAngleToleranceDegrees = sShift("formAngleToleranceDegrees", 5f, -4f),
        )
        GameKind.KNEE_CARE -> copy(
            kneeCareWorkSeconds = sScale("kneeCareWorkSeconds", 0.75f, 1.25f).roundToInt(),
            kneeCareRestSeconds = sShift("kneeCareRestSeconds", 5f, -5f).roundToInt(),
            poseTolerancePercent = sShift("poseTolerancePercent", 10f, -6f),
            formAngleToleranceDegrees = sShift("formAngleToleranceDegrees", 5f, -4f),
        )
    }
}
