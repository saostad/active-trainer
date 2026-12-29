package com.activetrainer.game

import android.graphics.Canvas
import android.graphics.RectF
import com.activetrainer.audio.MusicMood
import com.activetrainer.audio.SoundFx
import com.activetrainer.audio.VoiceClip
import com.activetrainer.game.motion.CircuitGame
import com.activetrainer.game.motion.CircuitProgram
import com.activetrainer.game.motion.CoachMemory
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
import com.activetrainer.trainer.ExerciseLogEntry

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

/** Body parts on screen that can be highlighted in yellow when a person's form needs adjustment. */
enum class BodyPart { SCREEN_LEFT_ARM, SCREEN_RIGHT_ARM, SCREEN_LEFT_LEG, SCREEN_RIGHT_LEG, TRUNK, SHOULDERS }

/** Per-player mistake state for in-round skeleton rendering. */
data class PlayerFormHighlight(
    val hasMistake: Boolean,
    val wrongParts: Set<BodyPart> = emptySet(),
)

internal interface EliminationAwareGame {
    fun setEliminatedPlayers(slots: Set<Int>)
}

interface Game {
    val kind: GameKind
    /** True for adaptive personal-trainer / baseline sessions launched from a user profile. */
    val isPersonalSession: Boolean get() = false
    /** Display title for the phone control card and HUD. */
    val sessionTitle: String get() = kind.title
    val roundFinished: Boolean get() = false
    val firstPersonRideActive: Boolean get() = false
    val musicActive: Boolean get() = false
    /** The current exercise checks fingers or wrists, so hands should be tracked. */
    val wantsHands: Boolean get() = false
    /** The current move brings the hands together in front of the chest, which must not pass for the crossed arms that end a session. */
    val handsMeet: Boolean get() = false
    /** How far right of centre the session wants the camera picture, so a wide panel leaves the person in view. */
    val cameraShift: Float get() = 0f
    /** The panel this session has drawn over the picture, if any; what is drawn on a person's body stays out of it. */
    val panel: RectF? get() = null
    /** The player slot the coach is actively addressing right now, for highlighting their tag on screen. */
    val addressedSlot: Int? get() = null
    /** True while the session is actively checking form (work/hold/practice stages, not waiting/countdown). */
    val checkingForm: Boolean get() = false
    /** Per-player mistake & wrong-limb highlight during active form checks, or null if not checked. */
    fun formHighlight(slot: Int): PlayerFormHighlight? = null
    /** The mood of music the session wants now, or null for silence. */
    val currentMusicMood: MusicMood? get() = if (musicActive) kind.musicMood else null
    fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings)
    fun animateResults(dtMs: Long) {}
    fun draw(canvas: Canvas)

    /** Drawn after the body skeletons, for readouts that sit on the user's body. */
    fun drawForeground(canvas: Canvas) {}
    fun summary(): GameSummary

    /** Runs instead of [update] while the session waits for its first person to come into view. */
    fun waitForPerson(dtMs: Long, settings: AppSettings) {}

    /** The session goes on after a pause in which [clip] was said. */
    fun resumed(clip: VoiceClip) {}

    /** The sentence the session ends with, said as it finishes. */
    val closingLine: VoiceClip? get() = null

    /** What the first person did, move by move, up to now. */
    fun exerciseLogs(): List<ExerciseLogEntry> = emptyList()
    fun release() {}
}

/** How many people can take part in a session together, up to [limit]. */
fun peopleLabel(limit: Int): String =
    if (limit <= 1) tr("Solo", "تک‌نفره") else tr("1–$limit people", "۱ تا ${AppLocale.num(limit)} نفره")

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
        "Yoga for Beginners", "یوگا آموزشی",
        "Pose-by-pose yoga with live form feedback. Hold each pose with good alignment to move on.",
        "تمرین کامل یوگا حرکت‌به‌حرکت با راهنمای زنده فرم بدن و نگه‌داشتن دقیق حرکات.",
        "Yoga", "یوگا", 4, 0xFF2DD4BF.toInt(), 0xFF34D399.toInt(),
    ),
    YOGA_FLOW(
        "Intermediate Yoga", "یوگا ساده",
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
    HAND_CARE(
        "Finger & Hand Care", "مراقبت از دست و انگشت",
        "A coached routine that loosens stiff fingers, with both hands together: spider fingers, hook to fist, table stretch, hook pull, and spread and clasp.",
        "تمرین با مربی برای نرم کردن انگشت‌های خشک، هر دو دست با هم: انگشت عنکبوتی، قلاب به مشت، کشش روی میز، کشش قلاب، و باز و قفل کردن.",
        "Rehab", "توانبخشی", 4, 0xFF34D399.toInt(), 0xFF2DD4BF.toInt(),
    ),
    BARBER_HANDS(
        "Barber & Beauty Hands", "دست‌های آرایشگر",
        "A coached routine for hands that hold scissors, clippers and brushes all day: wrist circles, two wrist rocks, a fingertip pluck and an arm glide.",
        "تمرین با مربی برای دست‌هایی که تمام روز قیچی، ماشین اصلاح و برس می‌گیرند: چرخش مچ، دو حرکت تکان مچ، چیدن با سر انگشت‌ها و رفت و برگشت بازو.",
        "Rehab", "توانبخشی", 4, 0xFFFBBF24.toInt(), 0xFF34D399.toInt(),
    ),
    KNEE_CARE(
        "Knee Care", "تقویت زانو",
        "A 10 to 20-minute floor routine that strengthens the thighs and hips around a painful knee: quad sets, leg raises, short-arc quads, bridges and side leg lifts.",
        "تمرین ۱۰ تا ۲۰ دقیقه‌ای روی زمین برای تقویت ران و لگن در زانودرد: انقباض چهارسر، بالا بردن پای صاف، باز کردن زانو روی رول، پل و بالا بردن پا به پهلو.",
        "Rehab", "توانبخشی", 4, 0xFF60A5FA.toInt(), 0xFFA78BFA.toInt(),
    ),
    FULL_BODY_BURN(
        "Full-Body Burn", "تمرین شدید تمام بدن",
        "A 25-minute full-body interval circuit: five rounds of five moves, 40 seconds on and 20 off, with jumps, burpees, planks and squats.",
        "تمرین اینتروال ۲۵ دقیقه‌ای تمام بدن: پنج دور از پنج حرکت، ۴۰ ثانیه تمرین و ۲۰ ثانیه استراحت، با پرش، برپی، پلانک و اسکوات.",
        "Fitness", "تناسب اندام", 4, 0xFFF97316.toInt(), 0xFFF472B6.toInt(),
    ),
    LOW_IMPACT_CARDIO(
        "Low-Impact Cardio", "هوازی کم‌فشار",
        "A 26-minute standing cardio class with no jumping: boxing, lunges, side steps and knee drives in short circuits, with a warm-up and cool-down.",
        "کلاس ۲۶ دقیقه‌ای هوازی ایستاده و بدون پرش: بوکس، لانج، گام به پهلو و بالا آوردن زانو در مدارهای کوتاه، با گرم‌کردن و سردکردن.",
        "Fitness", "تناسب اندام", 4, 0xFFF43F5E.toInt(), 0xFFFBBF24.toInt(),
    ),
    BACK_CORE(
        "Back Pain Core", "تقویت مرکز بدن برای کمردرد",
        "A 10-minute floor routine that strengthens the core around a sore lower back: bridges, side planks, bird dogs, planks and gentle crunches.",
        "تمرین ۱۰ دقیقه‌ای روی زمین برای تقویت عضلات مرکز بدن در کمردرد: پل، پلانک پهلو، برد داگ، پلانک و کرانچ ملایم.",
        "Rehab", "توانبخشی", 4, 0xFF22D3EE.toInt(), 0xFF818CF8.toInt(),
    ),
    NECK_CARE(
        "Neck Disc Care", "مراقبت از دیسک گردن",
        "A gentle routine for a bulging disc in the neck: arm nerve glides, lying angels, an upper-back roller and a deep neck hold.",
        "تمرین ملایم برای بیرون‌زدگی دیسک گردن: حرکت عصب دست، فرشته‌ی خوابیده، غلتک بالای کمر و نگه‌داشتن عمقی گردن.",
        "Rehab", "توانبخشی", 4, 0xFF38BDF8.toInt(), 0xFF2DD4BF.toInt(),
    ),
    DISC_CARE(
        "Lower-Back Disc Care", "مراقبت از دیسک کمر",
        "A step-by-step routine for a bulging disc in the lower back: take the load off, then open the back from lying flat to a full press-up.",
        "تمرین قدم‌به‌قدم برای بیرون‌زدگی دیسک کمر: اول برداشتن فشار، بعد باز کردن کمر از خوابیدن روی شکم تا پرس کامل.",
        "Rehab", "توانبخشی", 4, 0xFFA78BFA.toInt(), 0xFF2DD4BF.toInt(),
    ),
    VEIN_CARE(
        "Leg Vein Care", "مراقبت از رگ‌های پا",
        "Moves that pump the blood up out of heavy legs and varicose veins: ankle pumps, a seated march, calf raises, a wall sit, bicycle legs and a rest with the legs up.",
        "حرکت‌هایی که خون را از پاهای سنگین و واریسی بالا می‌برند: پمپ مچ پا، راه رفتن نشسته، بالا رفتن روی پنجه، نشستن به دیوار، دوچرخه و استراحت با پاهای بالا.",
        "Rehab", "توانبخشی", 4, 0xFFF472B6.toInt(), 0xFF60A5FA.toInt(),
    ),
    HEART_HEALTH(
        "Heart Health Cardio", "هوازی سلامت قلب",
        "Ten standing moves with no jumping that keep your heart working: step jacks, heel kicks, reaches, knee chops, swings, punches, squats and a victory march.",
        "ده حرکت ایستاده و بدون پرش که قلب را فعال نگه می‌دارند: ستاره، پاشنه به پشت، کشش ضربدری، تبر زدن با زانو، تاب دست، مشت، اسکوات و رژه‌ی پیروزی.",
        "Fitness", "تناسب اندام", 4, 0xFFFB7185.toInt(), 0xFFF97316.toInt(),
    ),
    BODY_STRETCH(
        "Full-Body Stretch", "کشش کل بدن",
        "Sixteen gentle stretches for stiff bodies, from the lower back and hips to the neck: lying down, kneeling, then sitting.",
        "شانزده کشش آرام برای بدن‌های خشک، از کمر و لگن تا گردن: اول خوابیده، بعد روی زانو و بعد نشسته.",
        "Mobility", "تحرک و اصلاح", 4, 0xFF2DD4BF.toInt(), 0xFFA78BFA.toInt(),
    ),
    ADVANCED_YOGA(
        "Advanced Yoga", "یوگا حرفه‌ای",
        "A full-body flow with lunges, twists, balances, backbends and inversions.",
        "کلاس ۲۰ دقیقه‌ای یوگا حرفه‌ای و تمام‌بدن: لانج و جنگجوی سه، پلانک پهلو، اسکانداسانا، ستاره‌ی افتاده، کبوتر چرخیده، تعادل دست، خم به عقب و دلفین.",
        "Yoga", "یوگا", 4, 0xFF818CF8.toInt(), 0xFFC084FC.toInt(),
    );

    /** True for the three yoga levels grouped under the single Yoga card in the session menu. */
    val isYoga: Boolean
        get() = this == YOGA_TRAINER || this == YOGA_FLOW || this == ADVANCED_YOGA

    /** Short level label shown inside the Yoga level picker. */
    val yogaLevel: String?
        get() = when (this) {
            YOGA_TRAINER -> tr("Beginner", "مبتدی")
            YOGA_FLOW -> tr("Intermediate", "متوسط")
            ADVANCED_YOGA -> tr("Advanced", "حرفه‌ای")
            else -> null
        }

    /** A therapy session, where it matters how much something hurts before and after. */
    val therapy: Boolean
        get() = when (this) {
            KNEE_CARE, BACK_CORE, HAND_CARE, BARBER_HANDS, NECK_CARE, DISC_CARE, VEIN_CARE -> true
            YOGA_TRAINER, YOGA_FLOW, MORNING_WORKOUT, DESK_RELIEF, FULL_BODY_BURN, LOW_IMPACT_CARDIO, HEART_HEALTH, BODY_STRETCH, ADVANCED_YOGA -> false
        }

    /** Whether the coach has running shoes on; on the mat and in therapy the feet are bare. */
    val shoes: Boolean
        get() = when (this) {
            MORNING_WORKOUT, FULL_BODY_BURN, LOW_IMPACT_CARDIO, HEART_HEALTH -> true
            YOGA_TRAINER, YOGA_FLOW, DESK_RELIEF, HAND_CARE, BARBER_HANDS, KNEE_CARE, BACK_CORE, NECK_CARE, DISC_CARE, VEIN_CARE, BODY_STRETCH, ADVANCED_YOGA -> false
        }

    val title: String get() = tr(enTitle, faTitle)
    val description: String get() = tr(enDescription, faDescription)
    val category: String get() = tr(enCategory, faCategory)

    fun playerLimit(configuredPlayers: Int): Int = minOf(configuredPlayers, supportedPlayers)

    fun playersLabel(configuredPlayers: Int): String = peopleLabel(playerLimit(configuredPlayers))

    fun offset(delta: Int): GameKind = entries[(ordinal + delta).mod(entries.size)]
    val previous: GameKind get() = offset(-1)
    val next: GameKind get() = offset(1)

    internal val musicMood: MusicMood
        get() = when (this) {
            YOGA_TRAINER, YOGA_FLOW, HAND_CARE, BARBER_HANDS, NECK_CARE, DISC_CARE, BODY_STRETCH, ADVANCED_YOGA -> MusicMood.CALM
            MORNING_WORKOUT, DESK_RELIEF, KNEE_CARE, BACK_CORE, VEIN_CARE -> MusicMood.ENERGY
            FULL_BODY_BURN, LOW_IMPACT_CARDIO, HEART_HEALTH -> MusicMood.POWER
        }

    fun create(
        settings: AppSettings,
        sound: SoundFx,
        progress: GameProgressRepository? = null,
        memory: CoachMemory = CoachMemory.Session(),
    ): Game {
        val limited = settings.copy(maxPlayers = playerLimit(settings.maxPlayers))
        return when (this) {
            YOGA_TRAINER -> YogaTrainerGame(limited, sound, progress, memory)
            YOGA_FLOW -> YogaFlowGame(limited, sound, progress, memory)
            MORNING_WORKOUT -> MorningWorkoutGame(limited, sound, progress, memory)
            DESK_RELIEF -> DeskReliefGame(limited, sound, progress, memory)
            HAND_CARE -> DeskReliefGame(limited, sound, progress, memory, ReliefProgram.HAND)
            BARBER_HANDS -> DeskReliefGame(limited, sound, progress, memory, ReliefProgram.BARBER)
            KNEE_CARE -> DeskReliefGame(limited, sound, progress, memory, ReliefProgram.KNEE)
            FULL_BODY_BURN -> CircuitGame(limited, sound, progress, memory, CircuitProgram.FULL_BODY_BURN)
            LOW_IMPACT_CARDIO -> CircuitGame(limited, sound, progress, memory, CircuitProgram.LOW_IMPACT_CARDIO)
            BACK_CORE -> CircuitGame(limited, sound, progress, memory, CircuitProgram.BACK_CORE)
            HEART_HEALTH -> CircuitGame(limited, sound, progress, memory, CircuitProgram.HEART_HEALTH)
            NECK_CARE -> DeskReliefGame(limited, sound, progress, memory, ReliefProgram.NECK)
            DISC_CARE -> DeskReliefGame(limited, sound, progress, memory, ReliefProgram.DISC)
            VEIN_CARE -> DeskReliefGame(limited, sound, progress, memory, ReliefProgram.VEINS)
            BODY_STRETCH -> DeskReliefGame(limited, sound, progress, memory, ReliefProgram.STRETCH)
            ADVANCED_YOGA -> DeskReliefGame(limited, sound, progress, memory, ReliefProgram.ADVANCED_YOGA)
        }
    }
}
