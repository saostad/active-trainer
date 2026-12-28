package com.activetrainer.game.motion

import com.activetrainer.audio.MusicMood
import com.activetrainer.i18n.tr
import com.activetrainer.settings.AppSettings
import com.activetrainer.settings.DeskReliefDuration
import com.activetrainer.settings.DiscLean
import com.activetrainer.settings.DiscRelease
import com.activetrainer.settings.KneeCareDuration
import com.activetrainer.game.figure.HandCloseUp
import com.activetrainer.game.figure.Vec3
import com.activetrainer.pose.HandLandmarks
import com.activetrainer.pose.HandPoint3
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToLong
import kotlin.math.sign
import kotlin.math.sin

/** The guided sessions built on the relief engine: the desk break, the knee-care floor routine, the two coached
 * hand routines, one for stiff fingers and one for hands that cut, style and groom all day, and the care sessions for a
 * neck disc, a lower-back disc and leg veins, and a full-body stretch. */
internal enum class ReliefProgram(
    /** Done lying, sitting or side-on, where the camera reads the body differently and pauses are for getting into place. */
    val onFloor: Boolean = false,
    val mood: MusicMood = MusicMood.ENERGY,
) {
    DESK, KNEE(onFloor = true), HAND, BARBER,
    NECK(onFloor = true, mood = MusicMood.CALM),
    DISC(onFloor = true, mood = MusicMood.CALM),
    VEINS(onFloor = true),
    STRETCH(onFloor = true, mood = MusicMood.CALM),
    ADVANCED_YOGA(onFloor = true, mood = MusicMood.CALM);

    /** Whole rounds of a fixed set of moves, as many as the settings ask for. */
    val inRounds: Boolean get() = this == NECK || this == DISC || this == VEINS || this == STRETCH || this == ADVANCED_YOGA
}

internal enum class DeskReliefPhase(
    private val enTitle: String,
    private val faTitle: String,
    val accentColor: Int,
    val program: ReliefProgram = ReliefProgram.DESK,
) {
    WRISTS_ARMS(
        "Hands & Wrists", "دست و مچ",
        0xFF2DD4BF.toInt(),
    ),
    NECK_SHOULDERS(
        "Neck & Shoulders", "گردن و شانه‌ها",
        0xFF38BDF8.toInt(),
    ),
    POSTURE_BACK(
        "Upper Back & Chest", "بالای کمر و سینه",
        0xFF34D399.toInt(),
    ),
    HIPS_RESET(
        "Hips & Posture Reset", "لگن و تنظیم فرم بدن",
        0xFFFBBF24.toInt(),
    ),
    KNEE_QUADS(
        "Thigh & Knee", "ران و زانو",
        0xFF60A5FA.toInt(), ReliefProgram.KNEE,
    ),
    KNEE_HIPS(
        "Glutes & Hips", "باسن و لگن",
        0xFFA78BFA.toInt(), ReliefProgram.KNEE,
    ),
    WORKING_HANDS(
        "Working Hands", "دست‌های پرکار",
        0xFFFBBF24.toInt(), ReliefProgram.BARBER,
    ),
    NECK_CARE(
        "Neck & Upper Back", "گردن و بالای کمر",
        0xFF38BDF8.toInt(), ReliefProgram.NECK,
    ),
    DISC_UNLOAD(
        "Take the Load Off", "برداشتن فشار از کمر",
        0xFF2DD4BF.toInt(), ReliefProgram.DISC,
    ),
    DISC_PRESS(
        "Open the Back", "باز کردن کمر",
        0xFFA78BFA.toInt(), ReliefProgram.DISC,
    ),
    VEIN_PUMP(
        "Calf Pump", "پمپ ساق پا",
        0xFFF472B6.toInt(), ReliefProgram.VEINS,
    ),
    VEIN_LYING(
        "Legs Up", "پاها بالا",
        0xFF60A5FA.toInt(), ReliefProgram.VEINS,
    ),
    STRETCH_LYING(
        "On Your Back", "خوابیده به پشت",
        0xFF2DD4BF.toInt(), ReliefProgram.STRETCH,
    ),
    STRETCH_KNEELING(
        "Kneeling", "روی زانو",
        0xFFA78BFA.toInt(), ReliefProgram.STRETCH,
    ),
    STRETCH_SEATED(
        "Sitting", "نشسته",
        0xFFFBBF24.toInt(), ReliefProgram.STRETCH,
    ),
    ADV_YOGA_WARMUP(
        "Warm-Up & Spine", "گرم‌کردن و ستون فقرات",
        0xFF38BDF8.toInt(), ReliefProgram.ADVANCED_YOGA,
    ),
    ADV_YOGA_FLOW(
        "Lunge & Balance Flow", "لانج و تعادل ایستاده",
        0xFF818CF8.toInt(), ReliefProgram.ADVANCED_YOGA,
    ),
    ADV_YOGA_TWIST(
        "Side Plank & Twist", "پلانک پهلو و چرخش",
        0xFFC084FC.toInt(), ReliefProgram.ADVANCED_YOGA,
    ),
    ADV_YOGA_HIP_ARM(
        "Fallen Star & Arm Balance", "ستاره‌ی افتاده و تعادل دست",
        0xFFF472B6.toInt(), ReliefProgram.ADVANCED_YOGA,
    ),
    ADV_YOGA_BACKBEND(
        "Backbends, Inversion & Rest", "خم به عقب، وارونه و آرامش",
        0xFF2DD4BF.toInt(), ReliefProgram.ADVANCED_YOGA,
    );

    val title: String get() = tr(enTitle, faTitle)

    /** Every phase of a session keeps the same playlist, so the music runs on across phase changes. */
    val mood: MusicMood get() = program.mood
}

internal enum class DeskTrackingKind {
    NERVE_GLIDE,
    SCAPULAR_SQUEEZE,
    WALL_ANGELS,
    SHOULDER_DROP,
    THORACIC_OPEN,
    SQUAT_ACTIVATE,
    HIP_MARCH,

    /** Fingers fold from the first pose's hand shape to the second's, read at the knuckles. */
    FINGER_FOLD,

    /** Fingers curl from flat, as in the first pose, to a hook, as in the second, read over the whole finger. */
    FINGER_CURL,

    /** Hands move from apart, as in the first pose, to together, as in the second. */
    HANDS_MEET,

    /** Open fingers, as in the first pose, close to a pinch, as in the second, read over the whole finger. */
    FINGER_PINCH,

    /** The hand tips up and down at the wrist, read from the wrist to the knuckles. */
    HAND_RISE,

    /** The hands swing in toward each other and out again. */
    HAND_SWING,

    /** A straight leg lifts off the floor and lowers: the straight leg raise and the side-lying lift. */
    LEG_RAISE,

    /** A bent knee straightens: the short arc quad. */
    KNEE_STRAIGHTEN,

    /** Lying on the back, the hips lift until shoulders, hips and knees line up: the bridge. */
    HIP_LIFT,

    /** Sitting with both legs straight along the floor, held: the quad set. */
    LEGS_LONG,

    /** Held while the body is where [DeskExercise.care] asks. */
    CARE_HOLD,

    /** Counted each time the body goes from the first pose of [DeskExercise.care] to the second. */
    CARE_REPS,

    /** Counted each time the other leg takes its turn, as [DeskExercise.care] reads them. */
    CARE_TURNS,

    /** Too small for the camera: nothing is counted, and nothing is claimed. */
    FOLLOW,
    HOLD_RELEASE;

    /** Timed as a hold rather than counted in reps. */
    val holds: Boolean get() = this == HOLD_RELEASE || this == LEGS_LONG || this == CARE_HOLD

    /** Counted from the hand's own points, so it needs finger tracking. */
    val readsFingers: Boolean get() = this == FINGER_FOLD || this == FINGER_CURL || this == FINGER_PINCH || this == HAND_RISE || this == HAND_SWING
}

internal enum class DeskExercise(
    private val enTitle: String,
    private val faTitle: String,
    val phase: DeskReliefPhase,
    val trackingKind: DeskTrackingKind,
    val guideA: PoseGuide,
    val guideB: PoseGuide,
    val tempoMs: Long,
    private val enTarget: String,
    private val faTarget: String,
    private val enWhy: String,
    private val faWhy: String,
    private val enCue: String,
    private val faCue: String,
    private val enMotionHint: String,
    private val faMotionHint: String,
    val workScale: Float = 1f,
    /** A close view of the 3D figure's hands, for exercises where the fingers do the work. */
    val closeUp: HandCloseUp? = null,
    /** What to do in each pose, shown under the demonstration in step with it. */
    val steps: MoveSteps? = null,
    /** The move worked out at every moment, for one that two poses cannot describe. */
    val solved: CareMove? = null,
    /** How long the demonstration stays in the second pose. */
    val demoHoldMs: Long = DemoCycle.POSE_HOLD_MS,
    /** What the camera looks for in a care move. */
    val care: CareCheck? = null,
) {
    MEDIAN_NERVE_GLIDE(
        "Median Nerve & Forearm Glide", "آزادسازی عصب و ساعد دست",
        DeskReliefPhase.WRISTS_ARMS, DeskTrackingKind.NERVE_GLIDE,
        DeskReliefGuides.NERVE_WIDE, DeskReliefGuides.NERVE_FOLD, 1700L,
        "Wrists, Forearms & Carpal Tunnel", "مچ، ساعد و تونل کارپال",
        "Eases mouse-hand forearm tightness & tingling wrists",
        "گرفتگی ساعد و فشار مچ ناشی از ماوس و کیبورد را کم می‌کند",
        "Extend both arms wide pushing palms away, then gently bend elbows toward your shoulders",
        "هر دو دست را باز کن و کف دست‌ها را به بیرون فشار بده، سپس آرنج‌ها را به سمت شانه خم کن",
        "WIDE PALMS ↔ FOLD IN", "دست باز ↔ خم به شانه",
        closeUp = HandCloseUp.screenRight(yawA = -55f, yawB = -35f),
        steps = MoveSteps("Arms wide, palms push out", "دست‌ها باز، کف دست رو به بیرون", "Fingertips to shoulders", "سر انگشت‌ها روی شانه"),
    ),
    WRIST_PRAYER_PRESS(
        "Wrist Flexor Prayer Stretch", "کشش دعایی مچ و ساعد",
        DeskReliefPhase.WRISTS_ARMS, DeskTrackingKind.HOLD_RELEASE,
        DeskReliefGuides.WRIST_PRAYER, DeskReliefGuides.WRIST_PRAYER, 1600L,
        "Forearm Flexors & Wrists", "عضلات خم‌کننده مچ و ساعد",
        "Stretches tight typing & clicking muscles along the inner forearm",
        "عضلات سفت‌شده بخش داخلی ساعد از تایپ و کلیک طولانی را می‌کشد",
        "Press palms together at chest height with elbows wide and shoulders relaxed down",
        "کف دست‌ها را جلوی سینه به هم بچسبان، آرنج‌ها را باز کن و شانه‌ها را رها نگه دار",
        "HOLD STEADY PALMS TOGETHER", "کف دست‌ها کنار هم ثابت",
        workScale = 0.85f,
        closeUp = HandCloseUp.both(30f),
        steps = MoveSteps("Palms together, elbows out", "کف دست‌ها به هم، آرنج‌ها باز"),
    ),
    OVERHEAD_FINGER_DECOMPRESS(
        "Overhead Wrist & Arm Unwind", "کشش و آزادسازی بازو و مچ",
        DeskReliefPhase.WRISTS_ARMS, DeskTrackingKind.SHOULDER_DROP,
        DeskReliefGuides.SHOULDERS_DROPPED, DeskReliefGuides.OVERHEAD_DECOMPRESS, 1800L,
        "Wrists, Elbows & Tight Lats", "مچ، آرنج و عضلات زیربغل",
        "Decompresses arms & fingers held bent over a desk all day",
        "فشار دست‌ها و انگشتانی را که کل روز روی میز خم بوده‌اند آزاد می‌کند",
        "Reach both hands tall with fingers spread wide, then sweep slowly down to relax shoulders",
        "هر دو دست را با انگشتان باز بلند به بالا بکش، سپس آرام پایین بیاور و شانه‌ها را رها کن",
        "REACH TALL ↕ DROP LONG", "کشش بالا ↕ رهاسازی پایین",
        closeUp = HandCloseUp.screenRight(0f),
        steps = MoveSteps("Arms down, shoulders loose", "دست‌ها پایین، شانه‌ها رها", "Reach up, fingers wide", "بالا بکش، انگشت‌ها باز"),
    ),
    HOOK_FIST_GLIDE(
        "Hook-to-Fist Tendon Glide", "سُرِش تاندون: قلاب تا مشت",
        DeskReliefPhase.WRISTS_ARMS, DeskTrackingKind.FINGER_FOLD,
        HandGuides.HOOK_HANDS, HandGuides.FIST_HANDS, 1500L,
        "Finger Tendons & Knuckles", "تاندون‌ها و مفاصل انگشت",
        "Keeps finger tendons gliding freely after hours of typing",
        "تاندون‌های انگشت را بعد از ساعت‌ها تایپ روان و آزاد نگه می‌دارد",
        "Raise both hands, curl your fingers into a hook with straight knuckles, then roll into a full fist",
        "هر دو دست را بالا بیاور، انگشت‌ها را با بند اولِ صاف قلاب کن و بعد کامل مشت کن",
        "HOOK ↔ FIST", "قلاب ↔ مشت",
        closeUp = HandCloseUp.screenRight(-25f),
        steps = MoveSteps("Bend fingers into a hook", "انگشت‌ها را قلاب کن", "Roll into a fist", "کامل مشت کن"),
    ),
    SPREAD_AND_CLASP(
        "Finger Spread & Clasp", "باز کردن و قفل کردن انگشت‌ها",
        DeskReliefPhase.WRISTS_ARMS, DeskTrackingKind.HANDS_MEET,
        HandGuides.SPREAD_HANDS, HandGuides.CLASPED, 1700L,
        "Finger Web Spaces & Palm Muscles", "فاصله بین انگشت‌ها و عضلات کف دست",
        "Opens the web spaces that stay squeezed around a mouse",
        "فاصله بین انگشت‌ها را که دور ماوس جمع مانده باز می‌کند",
        "Spread all ten fingers wide, then lace them together in front of your chest",
        "هر ده انگشت را کاملاً باز کن، سپس جلوی سینه انگشت‌ها را در هم قفل کن",
        "SPREAD ↔ CLASP", "باز ↔ قفل",
        closeUp = HandCloseUp.screenRight(yawA = 0f, yawB = 25f),
        steps = MoveSteps("Spread all ten fingers", "هر ده انگشت را باز کن", "Lace fingers together", "انگشت‌ها را در هم قفل کن"),
    ),
    SPIDER_FINGER_PRESS(
        "Spider Finger Press", "فشار انگشت‌های عنکبوتی",
        DeskReliefPhase.WRISTS_ARMS, DeskTrackingKind.HOLD_RELEASE,
        HandGuides.SPIDER_WIDE, HandGuides.SPIDER_CLOSED, 1400L,
        "Finger Joints & Palms", "مفاصل انگشت و کف دست",
        "Warms stiff finger joints with gentle fingertip pressure",
        "مفاصل خشک انگشت را با فشار آرام سر انگشت‌ها گرم می‌کند",
        "Touch your fingertips together in front of your chest, then gently press and release",
        "سر انگشت‌های دو دست را جلوی سینه به هم بچسبان، سپس آرام فشار بده و رها کن",
        "PRESS FINGERTIPS GENTLY", "سر انگشت‌ها را آرام فشار بده",
        workScale = 0.85f,
        closeUp = HandCloseUp.both(25f),
        steps = MoveSteps("Fingertips touch, palms apart", "سر انگشت‌ها به هم، کف دست‌ها جدا", "Press palms closer", "کف دست‌ها را نزدیک‌تر کن"),
    ),
    HOOK_GRIP_PULL(
        "Hook Grip Pull-Apart", "کشش قلاب انگشت‌ها",
        DeskReliefPhase.WRISTS_ARMS, DeskTrackingKind.HOLD_RELEASE,
        HandGuides.GRIP_LINKED, HandGuides.GRIP_PULLED, 1600L,
        "Finger Flexors & Grip", "عضلات خم‌کننده انگشت و قدرت گرفتن",
        "Builds the grip strength that typing and clicking never train",
        "قدرت گرفتن دست را که تایپ و کلیک هیچ‌وقت تمرین نمی‌دهند می‌سازد",
        "Hook your fingers together at chest height and pull gently apart, elbows wide",
        "انگشت‌ها را جلوی سینه در هم قلاب کن و با آرنج‌های باز آرام به دو طرف بکش",
        "HOOK & PULL APART", "قلاب کن و بکش",
        workScale = 0.85f,
        closeUp = HandCloseUp.both(25f),
        steps = MoveSteps("Hook fingers, one palm up", "انگشت‌ها را قلاب کن، یک کف دست رو به بالا", "Pull apart gently", "آرام به دو طرف بکش"),
    ),
    TABLE_HOOK_PRESS(
        "Hook Stretch on the Table", "کشش قلاب روی میز",
        DeskReliefPhase.WRISTS_ARMS, DeskTrackingKind.FINGER_CURL,
        HandGuides.TABLE_FLAT, HandGuides.TABLE_PRESS, 1600L,
        "Small Hand Muscles", "عضلات کوچک دست",
        "Stretches the small muscles between the knuckles",
        "عضلات کوچک بین بندهای دست را می‌کشد",
        "Lay your hands flat on the table, curl the fingers into a hook, and press down lightly",
        "دست‌ها را صاف روی میز بگذار، انگشت‌ها را قلاب کن و آرام به پایین فشار بده",
        "FLAT ↔ HOOK & PRESS", "صاف ↔ قلاب و فشار",
        closeUp = HandCloseUp.both(14f),
        steps = MoveSteps("Hands flat on the table", "دست‌ها صاف روی میز", "Hook and press down", "قلاب کن و فشار بده"),
    ),
    SHOULDER_BLADE_DROP(
        "Mouse-Shoulder Lift & Drop", "رهاسازی شانه ماوس",
        DeskReliefPhase.NECK_SHOULDERS, DeskTrackingKind.SHOULDER_DROP,
        DeskReliefGuides.SHOULDERS_LIFTED, DeskReliefGuides.SHOULDERS_DROPPED, 1800L,
        "Upper Trapezius & Mouse Shoulder", "ذوزنقه‌ای بالا و شانه ماوس",
        "Breaks the unconscious habit of hunching your mouse shoulder up",
        "عادت ناخودآگاه بالا نگه داشتن شانه هنگام کار با ماوس را می‌شکند",
        "Lift arms lightly, then exhale slowly and press shoulders & hands long toward the floor",
        "دست‌ها را کمی بالا ببر، سپس با بازدم آرام شانه‌ها و دست‌ها را بلند به سمت زمین پایین بکش",
        "LIFT ↕ EXHALE & DROP", "بالا ↕ بازدم و رهاسازی",
    ),
    UPPER_TRAP_RELEASE_LEFT(
        "Left Neck & Trap Release", "کشش گردن و شانه چپ",
        DeskReliefPhase.NECK_SHOULDERS, DeskTrackingKind.HOLD_RELEASE,
        DeskReliefGuides.TRAP_RELEASE_LEFT, DeskReliefGuides.TRAP_RELEASE_LEFT, 1600L,
        "Left Upper Trap & Neck", "گردن و ذوزنقه‌ای سمت چپ",
        "Lengthens stiff tech-neck muscles along the left side of the neck",
        "عضلات خشک‌شده سمت چپ گردن از نگاه طولانی به مانیتور را آزاد می‌کند",
        "Press your left hand down heavy while lifting your right arm gently to open the left neck",
        "دست چپ را سنگین به سمت زمین بکش و دست راست را آرام بالا ببر تا گردن چپ کشیده شود",
        "HOLD LEFT NECK RELEASE", "کشش گردن چپ را نگه دار",
        workScale = 0.85f,
    ),
    UPPER_TRAP_RELEASE_RIGHT(
        "Right Neck & Mouse-Side Release", "کشش گردن و شانه راست (سمت ماوس)",
        DeskReliefPhase.NECK_SHOULDERS, DeskTrackingKind.HOLD_RELEASE,
        DeskReliefGuides.TRAP_RELEASE_LEFT.mirrored(), DeskReliefGuides.TRAP_RELEASE_LEFT.mirrored(), 1600L,
        "Right Upper Trap (Mouse Side)", "گردن و شانه راست (سمت ماوس)",
        "Directly unloads the chronically tight right mouse-hand shoulder",
        "فشار مزمن شانه راست را که ساعت‌ها ماوس را کنترل کرده کم می‌کند",
        "Press your right hand down heavy while lifting your left arm gently to lengthen the right neck",
        "دست راست را سنگین به سمت زمین بکش و دست چپ را آرام بالا ببر تا سمت راست گردن کشیده شود",
        "HOLD RIGHT NECK RELEASE", "کشش گردن راست را نگه دار",
        workScale = 0.85f,
    ),
    DOORWAY_CHEST_OPENER(
        "Goalpost Chest Opener", "بازکننده سینه و شانه‌های خمیده",
        DeskReliefPhase.NECK_SHOULDERS, DeskTrackingKind.HOLD_RELEASE,
        DeskReliefGuides.GOALPOST_OPEN, DeskReliefGuides.GOALPOST_OPEN, 1600L,
        "Pectorals & Front Shoulders", "عضلات سینه و جلوی شانه",
        "Counteracts tight chest muscles shortened by typing at a keyboard",
        "کوتاهی عضلات سینه ناشی از تایپ کردن پشت میز را جبران می‌کند",
        "Hold cactus arms at shoulder height and gently draw elbows back to open your chest",
        "دست‌ها را به شکل دروازه هم‌سطح شانه بگیر و آرنج‌ها را کمی عقب بکش تا سینه باز شود",
        "HOLD CHEST WIDE OPEN", "سینه را باز نگه دار",
        workScale = 0.90f,
    ),
    SCAPULAR_ROWS(
        "Desk-Reversal Scapular Rows", "کشش کتف برای اصلاح قوز",
        DeskReliefPhase.POSTURE_BACK, DeskTrackingKind.SCAPULAR_SQUEEZE,
        DeskReliefGuides.ROW_FORWARD, DeskReliefGuides.ROW_SQUEEZE, 1600L,
        "Rhomboids & Mid-Back", "عضلات بین دو کتف و میانه کمر",
        "Strengthens the weak upper-back muscles stretched out by desk slouching",
        "عضلات ضعیف‌شده بین دو کتف را که از قوز کردن خسته شده‌اند تقویت می‌کند",
        "Reach hands forward at desk height, then pull elbows wide and back squeezing your shoulder blades",
        "دست‌ها را جلو بیاور و بعد آرنج‌ها را باز و به عقب بکش تا کتف‌ها به هم نزدیک شوند",
        "FORWARD ↔ SQUEEZE WIDE", "جلو ↔ باز و جمع کردن کتف",
    ),
    WALL_ANGELS(
        "W-to-Y Scapular Wall Angels", "فرشته دیواری W به Y",
        DeskReliefPhase.POSTURE_BACK, DeskTrackingKind.WALL_ANGELS,
        DeskReliefGuides.WALL_ANGEL_W, DeskReliefGuides.WALL_ANGEL_Y, 1900L,
        "Lower Traps & Rotator Cuff", "ذوزنقه‌ای پایین و چرخاننده شانه",
        "Top physical-therapy move to fix rounded shoulders & forward head",
        "بهترین حرکت فیزیوتراپی برای اصلاح شانه‌های افتاده و سرِ روبه‌جلو",
        "Tuck elbows low into a strong W, then glide both arms tall overhead into a wide Y",
        "آرنج‌ها را پایین و به شکل W جمع کن، سپس هر دو دست را آرام به شکل Y بالای سر ببر",
        "SQUEEZE W ↕ GLIDE Y", "جمع کردن W ↕ کشش Y",
    ),
    THORACIC_OPEN_BOOK(
        "Thoracic Open-Book Sweeps", "چرخش بازکننده قفسه سینه",
        DeskReliefPhase.POSTURE_BACK, DeskTrackingKind.THORACIC_OPEN,
        DeskReliefGuides.OPEN_BOOK_LEFT, DeskReliefGuides.OPEN_BOOK_LEFT.mirrored(), 1700L,
        "Thoracic Spine & Ribcage", "ستون فقرات سینه‌ای و قفسه سینه",
        "Restores upper-spine rotation locked up from staring at a monitor",
        "چرخش بالای کمر را که از خیره شدن به نمایشگر خشک شده برمی‌گرداند",
        "Sweep one arm wide out to the side while opening your chest, alternating left and right",
        "هر بار یک دست را کاملاً به کنار باز کن و سینه را بچرخان، یکی‌درمیان چپ و راست",
        "OPEN LEFT ↔ OPEN RIGHT", "باز کردن چپ ↔ راست",
    ),
    DESK_CHAIR_SQUATS(
        "Glute-Wakeup Chair Squats", "اسکات بیدارکننده بعد از نشستن",
        DeskReliefPhase.HIPS_RESET, DeskTrackingKind.SQUAT_ACTIVATE,
        WorkoutGuides.SQUAT_READY, WorkoutGuides.SQUAT_DOWN, 1700L,
        "Glutes, Quads & Circulation", "باسن، ران و گردش خون پاها",
        "Wakes up dormant glutes and boosts blood flow after hours of sitting",
        "عضلات کم‌تحرک لگن و پاها را بعد از ساعت‌ها نشستن دوباره فعال می‌کند",
        "Sit hips back cleanly with a tall chest, then stand up strong squeezing glutes",
        "با کمر صاف لگن را مثل نشستن روی صندلی عقب ببر و سپس محکم بلند شو",
        "STAND ↕ CONTROLLED SQUAT", "ایستاده ↕ اسکات آرام",
    ),
    HIP_FLEXOR_MARCH(
        "Slow Hip-Flexor Unwind", "باز کردن مفصل لگن",
        DeskReliefPhase.HIPS_RESET, DeskTrackingKind.HIP_MARCH,
        WorkoutGuides.KNEE_UP_LEFT, WorkoutGuides.KNEE_UP_LEFT.mirrored(), 1300L,
        "Hip Flexors & Lower Back", "خم‌کننده‌های لگن و کمر",
        "Loosens shortened hip flexors that pull on your lower back when sitting",
        "عضلات کوتاه‌شده جلوی لگن را که به کمر فشار می‌آورند شل و روان می‌کند",
        "Lift alternating knees slowly with a tall upright spine — smooth and controlled",
        "با ستون فقرات صاف زانوها را آرام و با کنترل یکی‌درمیان بالا بیاور",
        "LEFT KNEE ↔ RIGHT KNEE", "زانوی چپ ↔ زانوی راست",
    ),
    SIDE_RIB_DECOMPRESS_LEFT(
        "Left Side-Spine Decompression", "کشش پهلوی چپ و ستون فقرات",
        DeskReliefPhase.HIPS_RESET, DeskTrackingKind.HOLD_RELEASE,
        WorkoutGuides.SIDE_REACH_LEFT, WorkoutGuides.SIDE_REACH_LEFT, 1600L,
        "Lats, Obliques & Lower Back", "پهلو، زیربغل و کمر",
        "Decompresses a stiff lower back compressed by chair sitting",
        "فشردگی کمر و پهلو ناشی از نشستن طولانی روی صندلی را باز می‌کند",
        "Reach your right arm tall overhead and lean gently left — breathe into your ribs",
        "دست راست را بلند بالای سر بکش و آرام به چپ خم شو — نفس عمیق در دنده‌ها بکش",
        "HOLD LEFT SIDE STRETCH", "کشش پهلوی چپ را نگه دار",
        workScale = 0.85f,
    ),
    SIDE_RIB_DECOMPRESS_RIGHT(
        "Right Side-Spine Decompression", "کشش پهلوی راست و ستون فقرات",
        DeskReliefPhase.HIPS_RESET, DeskTrackingKind.HOLD_RELEASE,
        WorkoutGuides.SIDE_REACH_LEFT.mirrored(), WorkoutGuides.SIDE_REACH_LEFT.mirrored(), 1600L,
        "Lats, Obliques & Lower Back", "پهلو، زیربغل و کمر",
        "Balances spinal decompression across both sides of your torso",
        "بازشدگی و تعادل ستون فقرات را در هر دو سمت بدن کامل می‌کند",
        "Reach your left arm tall overhead and lean gently right — breathe slowly",
        "دست چپ را بلند بالای سر بکش و آرام به راست خم شو — آرام نفس بکش",
        "HOLD RIGHT SIDE STRETCH", "کشش پهلوی راست را نگه دار",
        workScale = 0.85f,
    ),
    POSTURE_BREATH_RESET(
        "Neutral Posture Breath Reset", "تنظیم نهایی فرم بدن و تنفس",
        DeskReliefPhase.HIPS_RESET, DeskTrackingKind.HOLD_RELEASE,
        DeskReliefGuides.POSTURE_RESET, DeskReliefGuides.POSTURE_RESET, 1800L,
        "Full-Body Neutral Alignment", "هم‌ترازی کامل ستون فقرات",
        "Locks in tall neck, open shoulders & relaxed wrists before returning to work",
        "گردن صاف، شانه‌های باز و مچ‌های راحت را پیش از بازگشت به کار تثبیت می‌کند",
        "Stand tall with palms turned gently open, chin level, and take slow deep breaths",
        "صاف بایست، کف دست‌ها کمی رو به جلو، چانه هم‌تراز و نفس‌های عمیق و آرام بکش",
        "STAND TALL & BREATHE", "صاف بایست و نفس بکش",
        workScale = 0.85f,
    ),
    QUAD_SET(
        "Quad Set", "انقباض چهارسر ران",
        DeskReliefPhase.KNEE_QUADS, DeskTrackingKind.LEGS_LONG,
        KneeCareGuides.LONG_SIT, KneeCareGuides.QUAD_SET_PRESSED, 4000L,
        "Quadriceps", "عضله چهارسر ران",
        "Wakes up the thigh muscle that steadies the kneecap",
        "عضله جلوی ران را که کشکک زانو را ثابت نگه می‌دارد بیدار می‌کند",
        "Sit with your legs straight, tighten your thigh and press the back of your knee into the floor for 5 seconds, then relax",
        "با پاهای صاف بنشین، ران را سفت کن و پشت زانو را ۵ ثانیه به زمین فشار بده، بعد رها کن",
        "PRESS 5 S ↔ RELAX", "فشار ۵ ثانیه ↔ رها",
    ),
    STRAIGHT_LEG_RAISE_RIGHT(
        "Right Straight Leg Raise", "بالا بردن پای صاف راست",
        DeskReliefPhase.KNEE_QUADS, DeskTrackingKind.LEG_RAISE,
        KneeCareGuides.LEG_RAISE_DOWN, KneeCareGuides.LEG_RAISE_UP, 2000L,
        "Right Quadriceps & Hip Flexor", "چهارسر ران و خم‌کننده لگن راست",
        "Strengthens the thigh without bending a sore knee",
        "ران را بدون خم کردن زانوی دردناک تقویت می‌کند",
        "Bend your left knee, tighten your right thigh, then lift the straight leg about a foot and lower it slowly",
        "زانوی چپ را خم کن، ران راست را سفت کن، بعد پای صاف را حدود ۳۰ سانت بالا ببر و آرام پایین بیاور",
        "TIGHTEN · LIFT ↕ LOWER", "سفت کن · بالا ↕ پایین",
    ),
    STRAIGHT_LEG_RAISE_LEFT(
        "Left Straight Leg Raise", "بالا بردن پای صاف چپ",
        DeskReliefPhase.KNEE_QUADS, DeskTrackingKind.LEG_RAISE,
        KneeCareGuides.LEG_RAISE_DOWN.mirrored(), KneeCareGuides.LEG_RAISE_UP.mirrored(), 2000L,
        "Left Quadriceps & Hip Flexor", "چهارسر ران و خم‌کننده لگن چپ",
        "Balances thigh strength on both legs",
        "قدرت ران را در هر دو پا متعادل می‌کند",
        "Bend your right knee, tighten your left thigh, then lift the straight leg about a foot and lower it slowly",
        "زانوی راست را خم کن، ران چپ را سفت کن، بعد پای صاف را حدود ۳۰ سانت بالا ببر و آرام پایین بیاور",
        "TIGHTEN · LIFT ↕ LOWER", "سفت کن · بالا ↕ پایین",
    ),
    SHORT_ARC_QUAD_RIGHT(
        "Right Short Arc Quad", "باز کردن زانوی راست روی رول",
        DeskReliefPhase.KNEE_QUADS, DeskTrackingKind.KNEE_STRAIGHTEN,
        KneeCareGuides.SHORT_ARC_BENT, KneeCareGuides.SHORT_ARC_STRAIGHT, 2000L,
        "Right Quadriceps", "چهارسر ران راست",
        "Trains the last bit of knee straightening that walking needs",
        "آخرین بخش صاف شدن زانو را که برای راه رفتن لازم است تمرین می‌دهد",
        "With a rolled towel under your right knee, slowly straighten the knee to lift your heel, then lower it",
        "حوله‌ای لوله‌شده زیر زانوی راست بگذار، زانو را آرام صاف کن تا پاشنه بالا بیاید، بعد پایین بیاور",
        "SLOWLY STRAIGHTEN ↕ LOWER", "آرام صاف ↕ پایین",
    ),
    SHORT_ARC_QUAD_LEFT(
        "Left Short Arc Quad", "باز کردن زانوی چپ روی رول",
        DeskReliefPhase.KNEE_QUADS, DeskTrackingKind.KNEE_STRAIGHTEN,
        KneeCareGuides.SHORT_ARC_BENT.mirrored(), KneeCareGuides.SHORT_ARC_STRAIGHT.mirrored(), 2000L,
        "Left Quadriceps", "چهارسر ران چپ",
        "Gives the left knee the same full straightening",
        "همان صاف شدن کامل را به زانوی چپ هم می‌دهد",
        "With a rolled towel under your left knee, slowly straighten the knee to lift your heel, then lower it",
        "حوله‌ای لوله‌شده زیر زانوی چپ بگذار، زانو را آرام صاف کن تا پاشنه بالا بیاید، بعد پایین بیاور",
        "SLOWLY STRAIGHTEN ↕ LOWER", "آرام صاف ↕ پایین",
    ),
    BRIDGE(
        "Glute Bridge", "پل باسن",
        DeskReliefPhase.KNEE_HIPS, DeskTrackingKind.HIP_LIFT,
        KneeCareGuides.BRIDGE_DOWN, KneeCareGuides.BRIDGE_UP, 2500L,
        "Glutes & Hamstrings", "باسن و همسترینگ",
        "Strong glutes and hamstrings steady the knee from above and behind",
        "باسن و همسترینگ قوی، زانو را از بالا و پشت ثابت نگه می‌دارند",
        "Lie on your back with knees bent, squeeze your glutes and lift your hips, hold for 3 seconds, then lower",
        "به پشت دراز بکش و زانوها را خم کن، باسن را سفت کن و لگن را بالا ببر، ۳ ثانیه نگه دار و پایین بیاور",
        "SQUEEZE · LIFT ↕ LOWER", "سفت کن · بالا ↕ پایین",
    ),
    SINGLE_LEG_BRIDGE_RIGHT(
        "Right Single-Leg Bridge", "پل تک‌پا با پای راست",
        DeskReliefPhase.KNEE_HIPS, DeskTrackingKind.HIP_LIFT,
        KneeCareGuides.SINGLE_BRIDGE_DOWN, KneeCareGuides.SINGLE_BRIDGE_UP, 2500L,
        "Right Glute & Hamstring", "باسن و همسترینگ راست",
        "Builds the one-legged control that stairs and walking ask for",
        "کنترل روی یک پا را که پله و راه رفتن لازم دارند می‌سازد",
        "Keep your right foot planted, hold your left leg straight out, and lift your hips with the right leg",
        "پای راست را روی زمین نگه دار، پای چپ را صاف دراز کن و لگن را با پای راست بالا ببر",
        "LIFT ON THE RIGHT ↕ LOWER", "بالا با پای راست ↕ پایین",
    ),
    SINGLE_LEG_BRIDGE_LEFT(
        "Left Single-Leg Bridge", "پل تک‌پا با پای چپ",
        DeskReliefPhase.KNEE_HIPS, DeskTrackingKind.HIP_LIFT,
        KneeCareGuides.SINGLE_BRIDGE_DOWN.mirrored(), KneeCareGuides.SINGLE_BRIDGE_UP.mirrored(), 2500L,
        "Left Glute & Hamstring", "باسن و همسترینگ چپ",
        "Evens out hip strength between the two legs",
        "قدرت لگن را بین دو پا یکسان می‌کند",
        "Keep your left foot planted, hold your right leg straight out, and lift your hips with the left leg",
        "پای چپ را روی زمین نگه دار، پای راست را صاف دراز کن و لگن را با پای چپ بالا ببر",
        "LIFT ON THE LEFT ↕ LOWER", "بالا با پای چپ ↕ پایین",
    ),
    SIDE_LYING_ABDUCTION_RIGHT(
        "Right Side-Lying Leg Lift", "بالا بردن پای راست به پهلو",
        DeskReliefPhase.KNEE_HIPS, DeskTrackingKind.LEG_RAISE,
        KneeCareGuides.SIDE_LYING_DOWN, KneeCareGuides.SIDE_LYING_UP, 1800L,
        "Right Outer Hip (Glute Medius)", "عضلات کناری لگن راست",
        "Outer hip muscles keep the knee from caving in",
        "عضلات کناری لگن نمی‌گذارند زانو به داخل بچرخد",
        "Lie on your left side, bending the bottom knee if you need balance, then lift your straight right leg up and slightly back, heel first",
        "به پهلوی چپ دراز بکش (برای تعادل می‌توانی زانوی پایینی را خم کنی)، بعد پای راست صاف را با پاشنه کمی به بالا و عقب ببر",
        "HEEL LEADS · UP ↕ DOWN", "پاشنه جلو · بالا ↕ پایین",
    ),
    SIDE_LYING_ABDUCTION_LEFT(
        "Left Side-Lying Leg Lift", "بالا بردن پای چپ به پهلو",
        DeskReliefPhase.KNEE_HIPS, DeskTrackingKind.LEG_RAISE,
        KneeCareGuides.SIDE_LYING_DOWN.mirrored(), KneeCareGuides.SIDE_LYING_UP.mirrored(), 1800L,
        "Left Outer Hip (Glute Medius)", "عضلات کناری لگن چپ",
        "Balances outer hip strength on both sides",
        "قدرت کناری لگن را در هر دو طرف متعادل می‌کند",
        "Lie on your right side, bending the bottom knee if you need balance, then lift your straight left leg up and slightly back, heel first",
        "به پهلوی راست دراز بکش (برای تعادل می‌توانی زانوی پایینی را خم کنی)، بعد پای چپ صاف را با پاشنه کمی به بالا و عقب ببر",
        "HEEL LEADS · UP ↕ DOWN", "پاشنه جلو · بالا ↕ پایین",
    ),
    WRIST_CIRCLES(
        "Wrist Circles", "چرخش مچ",
        DeskReliefPhase.WORKING_HANDS, DeskTrackingKind.HAND_RISE,
        HandGuides.SWING_DOWN, HandGuides.SWING_UP, 1300L,
        "Wrists & Forearms", "مچ و ساعد",
        "Loosens wrists that held one grip for hours",
        "مچ‌هایی را که ساعت‌ها در یک حالت مانده‌اند نرم می‌کند",
        "Arms straight out in front, palms down. Circle both hands out, down, in and up",
        "دست‌ها صاف جلو، کف دست رو به زمین. هر دو دست را بیرون، پایین، داخل و بالا بچرخان",
        "UP ↔ AROUND & DOWN", "بالا ↔ چرخش به پایین",
        closeUp = HandCloseUp.screenRight(-50f),
        steps = MoveSteps("Around and down", "بچرخان به پایین", "In and up", "از داخل به بالا"),
    ),
    HAND_ROCK(
        "Up-and-Down Rock", "تکان بالا و پایین",
        DeskReliefPhase.WORKING_HANDS, DeskTrackingKind.HAND_RISE,
        HandGuides.ROCK_DOWN, HandGuides.ROCK_UP, 850L,
        "Both Sides of the Wrist", "دو طرف مچ",
        "Loosens the thumb side and the little finger side of the wrist",
        "سمت شست و سمت انگشت کوچک مچ را نرم می‌کند",
        "Arms straight out, palms facing each other. Rock both hands down and up at the wrist",
        "دست‌ها صاف جلو، کف دست‌ها رو به هم. هر دو دست را از مچ پایین و بالا ببر",
        "DOWN ↕ UP", "پایین ↕ بالا",
        closeUp = HandCloseUp.screenRight(-32f),
        steps = MoveSteps("Tip the hands down", "دست‌ها را پایین بیاور", "Rock them up", "بالا ببر"),
    ),
    HAND_SWAY(
        "In-and-Out Rock", "تکان داخل و بیرون",
        DeskReliefPhase.WORKING_HANDS, DeskTrackingKind.HAND_SWING,
        HandGuides.SWAY_IN, HandGuides.SWAY_OUT, 900L,
        "Front & Back of the Forearms", "جلو و پشت ساعد",
        "Eases forearms tight from cutting and brushing",
        "ساعدی را که از قیچی و برس سفت شده آزاد می‌کند",
        "Arms straight out, palms facing each other. Swing both hands in, then out",
        "دست‌ها صاف جلو، کف دست‌ها رو به هم. هر دو دست را به داخل و بعد به بیرون ببر",
        "IN ↔ OUT", "داخل ↔ بیرون",
        closeUp = HandCloseUp.both(0f),
        steps = MoveSteps("Hands in", "دست‌ها به داخل", "Hands out", "دست‌ها به بیرون"),
    ),
    FINGER_PLUCK(
        "The Pluck", "چیدن",
        DeskReliefPhase.WORKING_HANDS, DeskTrackingKind.FINGER_PINCH,
        HandGuides.PLUCK_OPEN, HandGuides.PLUCK_PINCH, 800L,
        "Thumb & Fingertips", "شست و سر انگشت‌ها",
        "Trains the pinch that tweezers, clips and combs ask for",
        "گرفتن موچین، گیره و شانه را تمرین می‌دهد",
        "Arms out, palms away. Spread your fingers wide, then pinch thumb and fingertips together",
        "دست‌ها جلو، کف دست رو به بیرون. انگشت‌ها را باز کن و بعد شست و سر انگشت‌ها را به هم برسان",
        "OPEN ↔ PLUCK", "باز ↔ چیدن",
        closeUp = HandCloseUp.screenRight(-50f),
        steps = MoveSteps("Spread every finger", "همه‌ی انگشت‌ها را باز کن", "Pinch the fingertips", "سر انگشت‌ها را به هم برسان"),
    ),
    CHAIR_GLIDE(
        "Chair Glide", "رفت و برگشت بازو",
        DeskReliefPhase.WORKING_HANDS, DeskTrackingKind.HAND_RISE,
        HandGuides.GLIDE_OUT, HandGuides.GLIDE_BACK, 1250L,
        "Shoulder, Elbow & Wrist", "شانه، آرنج و مچ",
        "Moves the whole arm after a day of small, tight work",
        "بعد از یک روز کار ظریف، کل بازو را به حرکت درمی‌آورد",
        "Reach one arm out with the palm away, then draw it back and let the hand hang",
        "یک دست را با کف رو به بیرون دراز کن، بعد عقب بکش و بگذار مچ رها شود",
        "REACH ↔ BACK", "دراز کن ↔ عقب",
        closeUp = HandCloseUp.screenRight(-55f),
        steps = MoveSteps("Reach, palm away", "دراز کن، کف دست رو به بیرون", "Draw back, hand loose", "عقب بکش، مچ رها"),
    ),
    NERVE_FLOSS_LEFT(
        "Left Arm Nerve Glide", "حرکت عصب دست چپ",
        DeskReliefPhase.NECK_CARE, DeskTrackingKind.CARE_HOLD,
        CareGuides.NERVE_FLOSS.start, CareGuides.NERVE_FLOSS.end, 2400L,
        "Left Arm Nerve", "عصب دست چپ",
        "Lets the nerve from the neck to the hand slide freely",
        "به عصبی که از گردن تا دست می‌رود کمک می‌کند آزاد حرکت کند",
        "Left arm out, palm up. Fingers down as your head comes toward the arm, fingers up as it leans away",
        "دست چپ به پهلو، کف دست رو به بالا. انگشت‌ها پایین و سر به طرف دست، انگشت‌ها بالا و سر به طرف دیگر",
        "FINGERS DOWN ↔ UP", "انگشت‌ها پایین ↔ بالا",
        solved = CareGuides.NERVE_FLOSS,
        care = CareCheck.ARM_OUT,
    ),
    NERVE_FLOSS_RIGHT(
        "Right Arm Nerve Glide", "حرکت عصب دست راست",
        DeskReliefPhase.NECK_CARE, DeskTrackingKind.CARE_HOLD,
        CareGuides.NERVE_FLOSS_MIRRORED.start, CareGuides.NERVE_FLOSS_MIRRORED.end, 2400L,
        "Right Arm Nerve", "عصب دست راست",
        "Lets the nerve from the neck to the hand slide freely",
        "به عصبی که از گردن تا دست می‌رود کمک می‌کند آزاد حرکت کند",
        "Right arm out, palm up. Fingers down as your head comes toward the arm, fingers up as it leans away",
        "دست راست به پهلو، کف دست رو به بالا. انگشت‌ها پایین و سر به طرف دست، انگشت‌ها بالا و سر به طرف دیگر",
        "FINGERS DOWN ↔ UP", "انگشت‌ها پایین ↔ بالا",
        solved = CareGuides.NERVE_FLOSS_MIRRORED,
        care = CareCheck.ARM_OUT,
    ),
    BACK_ANGELS(
        "Lying Angels", "فرشته‌ی خوابیده",
        DeskReliefPhase.NECK_CARE, DeskTrackingKind.CARE_REPS,
        CareGuides.BACK_ANGELS.start, CareGuides.BACK_ANGELS.end, 2600L,
        "Chest & Upper Back", "سینه و بالای کمر",
        "Opens the chest so the neck carries less",
        "سینه را باز می‌کند تا بار کمتری روی گردن باشد",
        "On your back, sweep your arms along the floor from your hips to over your head",
        "به پشت دراز بکش و دست‌ها را روی زمین از کنار لگن تا بالای سر ببر",
        "HIPS ↔ OVERHEAD", "کنار لگن ↔ بالای سر",
        solved = CareGuides.BACK_ANGELS,
        care = CareCheck.ARMS_OVERHEAD,
    ),
    MID_BACK_ROLL(
        "Upper-Back Roller", "غلتک بالای کمر",
        DeskReliefPhase.NECK_CARE, DeskTrackingKind.CARE_HOLD,
        CareGuides.MID_BACK_ROLL.start, CareGuides.MID_BACK_ROLL.end, 3200L,
        "Upper Back", "بالای کمر",
        "Frees a stiff upper back that makes the neck work harder",
        "خشکی بالای کمر را که گردن را خسته می‌کند باز می‌کند",
        "Head in your hands, hips up, roll slowly from the middle of your back to the base of your neck",
        "سر را با دست‌ها نگه دار، لگن بالا، آرام از وسط کمر تا پایین گردن غلت بزن",
        "MID-BACK ↔ SHOULDERS", "وسط کمر ↔ شانه‌ها",
        solved = CareGuides.MID_BACK_ROLL,
        care = CareCheck.HIPS_UP,
    ),
    CHIN_TUCK_HOLD(
        "Deep Neck Hold", "نگه‌داشتن عمقی گردن",
        DeskReliefPhase.NECK_CARE, DeskTrackingKind.FOLLOW,
        CareGuides.CHIN_TUCK_HOLD.start, CareGuides.CHIN_TUCK_HOLD.end, 1500L,
        "Deep Neck Muscles", "عضلات عمقی گردن",
        "Trains the small muscles that hold your head up",
        "عضلات کوچکی را که سر را نگه می‌دارند قوی می‌کند",
        "Tuck your chin, float your head just off the floor, and hold",
        "چانه را جمع کن، سر را فقط کمی از زمین بلند کن و نگه دار",
        "TUCK · FLOAT · HOLD", "چانه جمع · سر کمی بالا",
        workScale = 0.6f,
        solved = CareGuides.CHIN_TUCK_HOLD,
        demoHoldMs = 5000L,
    ),
    BED_RELEASE(
        "Bed-Edge Release", "رهاسازی روی لبه‌ی تخت",
        DeskReliefPhase.DISC_UNLOAD, DeskTrackingKind.CARE_HOLD,
        CareGuides.BED_RELEASE.start, CareGuides.BED_RELEASE.end, 1600L,
        "Lower Back", "پایین کمر",
        "Takes your weight off the lower back",
        "وزن بدن را از روی پایین کمر برمی‌دارد",
        "Chest on a pillow on the bed, hips off the edge, knees soft, toes on the floor",
        "سینه روی بالش روی تخت، لگن بیرون از لبه، زانوها شل، پنجه‌ها روی زمین",
        "LET YOUR HIPS HANG", "لگن را رها کن",
        workScale = 1.5f,
        solved = CareGuides.BED_RELEASE,
        care = CareCheck.TRUNK_LEVEL,
    ),
    CHAIR_RELEASE(
        "Two-Chair Release", "رهاسازی بین دو صندلی",
        DeskReliefPhase.DISC_UNLOAD, DeskTrackingKind.CARE_HOLD,
        CareGuides.CHAIR_RELEASE.start, CareGuides.CHAIR_RELEASE.end, 1800L,
        "Lower Back", "پایین کمر",
        "Your arms carry you, so the spine can lengthen",
        "دست‌ها وزنت را می‌گیرند تا ستون فقرات کشیده شود",
        "Press down on two chair backs with straight arms, and let your legs go loose behind you",
        "با دست‌های صاف به پشتی دو صندلی فشار بده و پاها را پشت سرت شل کن",
        "ARMS STRAIGHT · LEGS LOOSE", "دست‌ها صاف · پاها شل",
        solved = CareGuides.CHAIR_RELEASE,
        demoHoldMs = 5000L,
        care = CareCheck.ON_HANDS,
    ),
    BAR_HANG(
        "Bar Hang", "آویزان شدن از بارفیکس",
        DeskReliefPhase.DISC_UNLOAD, DeskTrackingKind.CARE_HOLD,
        CareGuides.BAR_HANG.start, CareGuides.BAR_HANG.end, 1800L,
        "Lower Back & Shoulders", "پایین کمر و شانه",
        "Lets your own weight lengthen the spine",
        "وزن خودت ستون فقرات را آرام می‌کشد",
        "Hold the bar, bend your knees and hang, toes light on the floor",
        "میله را بگیر، زانوها را خم کن و آویزان شو، پنجه‌ها سبک روی زمین",
        "HANG LOOSE", "آویزان و رها",
        solved = CareGuides.BAR_HANG,
        demoHoldMs = 5000L,
        care = CareCheck.HANGING,
    ),
    SIDE_SHIFT_LEFT(
        "Hip Glide, Left Wall", "سُر دادن لگن به چپ",
        DeskReliefPhase.DISC_UNLOAD, DeskTrackingKind.CARE_REPS,
        CareGuides.SIDE_SHIFT.start, CareGuides.SIDE_SHIFT.end, 2000L,
        "Lower Back", "پایین کمر",
        "Brings a leaning back into the middle again",
        "کمری را که کج ایستاده دوباره به وسط می‌آورد",
        "Left forearm on the wall. Slide your hips to the wall, then come back",
        "ساعد چپ روی دیوار. لگن را به طرف دیوار سُر بده و برگرد",
        "HIPS TO THE WALL ↔ BACK", "لگن به دیوار ↔ برگشت",
        solved = CareGuides.SIDE_SHIFT,
        demoHoldMs = 2500L,
        care = CareCheck.HIPS_ASIDE,
    ),
    SIDE_SHIFT_RIGHT(
        "Hip Glide, Right Wall", "سُر دادن لگن به راست",
        DeskReliefPhase.DISC_UNLOAD, DeskTrackingKind.CARE_REPS,
        CareGuides.SIDE_SHIFT_MIRRORED.start, CareGuides.SIDE_SHIFT_MIRRORED.end, 2000L,
        "Lower Back", "پایین کمر",
        "Brings a leaning back into the middle again",
        "کمری را که کج ایستاده دوباره به وسط می‌آورد",
        "Right forearm on the wall. Slide your hips to the wall, then come back",
        "ساعد راست روی دیوار. لگن را به طرف دیوار سُر بده و برگرد",
        "HIPS TO THE WALL ↔ BACK", "لگن به دیوار ↔ برگشت",
        solved = CareGuides.SIDE_SHIFT_MIRRORED,
        demoHoldMs = 2500L,
        care = CareCheck.HIPS_ASIDE,
    ),
    PRONE_PILLOW(
        "Lie Over a Pillow", "خوابیدن روی بالش",
        DeskReliefPhase.DISC_PRESS, DeskTrackingKind.CARE_HOLD,
        CareGuides.PRONE_PILLOW.start, CareGuides.PRONE_PILLOW.end, 1600L,
        "Lower Back", "پایین کمر",
        "The gentlest way to start opening the back",
        "آرام‌ترین شروع برای باز کردن کمر",
        "Lie face down with a pillow under your hips, and breathe slowly",
        "روی شکم دراز بکش، یک بالش زیر لگن، و آرام نفس بکش",
        "LET GO", "رها کن",
        solved = CareGuides.PRONE_PILLOW,
        care = CareCheck.LYING,
    ),
    PRONE_REST(
        "Lie Flat", "خوابیدن صاف روی شکم",
        DeskReliefPhase.DISC_PRESS, DeskTrackingKind.CARE_HOLD,
        CareGuides.PRONE_REST.start, CareGuides.PRONE_REST.end, 1600L,
        "Lower Back", "پایین کمر",
        "Gives the lower back its natural curve back",
        "قوس طبیعی کمر را برمی‌گرداند",
        "Take the pillow away and lie flat on your front",
        "بالش را بردار و صاف روی شکم دراز بکش",
        "LET GO", "رها کن",
        solved = CareGuides.PRONE_REST,
        care = CareCheck.LYING,
    ),
    PRONE_ELBOWS(
        "Prop on Elbows", "تکیه روی آرنج",
        DeskReliefPhase.DISC_PRESS, DeskTrackingKind.CARE_HOLD,
        CareGuides.PRONE_ELBOWS.start, CareGuides.PRONE_ELBOWS.end, 1900L,
        "Lower Back", "پایین کمر",
        "Opens the lower back a little further",
        "پایین کمر را کمی بیشتر باز می‌کند",
        "Elbows under your shoulders, chest up, hips heavy on the floor",
        "آرنج‌ها زیر شانه، سینه بالا، لگن سنگین روی زمین",
        "CHEST UP · HIPS DOWN", "سینه بالا · لگن پایین",
        solved = CareGuides.PRONE_ELBOWS,
        demoHoldMs = 6000L,
        care = CareCheck.CHEST_UP,
    ),
    HALF_PRESS_UP(
        "Half Press-Up", "نیم پرس کمر",
        DeskReliefPhase.DISC_PRESS, DeskTrackingKind.CARE_REPS,
        CareGuides.HALF_PRESS_UP.start, CareGuides.HALF_PRESS_UP.end, 2200L,
        "Lower Back", "پایین کمر",
        "Moves the back toward fully open, step by step",
        "کمر را قدم به قدم به باز شدن کامل می‌رساند",
        "Press your chest halfway up, keep your hips down, and hold",
        "سینه را تا نیمه بالا ببر، لگن روی زمین بماند، و نگه دار",
        "HALF UP · HOLD ↕ DOWN", "نیمه بالا · نگه دار ↕ پایین",
        solved = CareGuides.HALF_PRESS_UP,
        demoHoldMs = 5000L,
        care = CareCheck.CHEST_LIFTS,
    ),
    FULL_PRESS_UP(
        "Full Press-Up", "پرس کامل کمر",
        DeskReliefPhase.DISC_PRESS, DeskTrackingKind.CARE_REPS,
        CareGuides.FULL_PRESS_UP.start, CareGuides.FULL_PRESS_UP.end, 2600L,
        "Lower Back", "پایین کمر",
        "The full stretch that eases many disc bulges",
        "کشش کاملی که خیلی از بیرون‌زدگی‌های دیسک را آرام می‌کند",
        "Straighten your elbows, let your back and hips sag, and hold",
        "آرنج‌ها را صاف کن، کمر و لگن را شل کن و نگه دار",
        "ELBOWS STRAIGHT ↕ DOWN", "آرنج صاف ↕ پایین",
        solved = CareGuides.FULL_PRESS_UP,
        demoHoldMs = 5000L,
        care = CareCheck.CHEST_LIFTS,
    ),
    ANKLE_PUMP_RIGHT(
        "Right Ankle Pump", "پمپ مچ پای راست",
        DeskReliefPhase.VEIN_PUMP, DeskTrackingKind.CARE_HOLD,
        CareGuides.ANKLE_PUMP.start, CareGuides.ANKLE_PUMP.end, 900L,
        "Right Calf", "ساق راست",
        "Your calf squeezes the blood back up toward your heart",
        "ساق پا خون را به طرف قلب بالا می‌فرستد",
        "Lift your right leg out straight, pull the toes to you, then push them away",
        "پای راست را صاف بالا بیاور، پنجه را به طرف خودت بکش، بعد دور کن",
        "TOES IN ↔ AWAY", "پنجه نزدیک ↔ دور",
        workScale = 0.6f,
        solved = CareGuides.ANKLE_PUMP,
        care = CareCheck.LEG_OUT,
    ),
    ANKLE_PUMP_LEFT(
        "Left Ankle Pump", "پمپ مچ پای چپ",
        DeskReliefPhase.VEIN_PUMP, DeskTrackingKind.CARE_HOLD,
        CareGuides.ANKLE_PUMP_MIRRORED.start, CareGuides.ANKLE_PUMP_MIRRORED.end, 900L,
        "Left Calf", "ساق چپ",
        "Your calf squeezes the blood back up toward your heart",
        "ساق پا خون را به طرف قلب بالا می‌فرستد",
        "Lift your left leg out straight, pull the toes to you, then push them away",
        "پای چپ را صاف بالا بیاور، پنجه را به طرف خودت بکش، بعد دور کن",
        "TOES IN ↔ AWAY", "پنجه نزدیک ↔ دور",
        workScale = 0.6f,
        solved = CareGuides.ANKLE_PUMP_MIRRORED,
        care = CareCheck.LEG_OUT,
    ),
    ANKLE_CIRCLE_RIGHT(
        "Right Ankle Circles", "چرخش مچ پای راست",
        DeskReliefPhase.VEIN_PUMP, DeskTrackingKind.CARE_HOLD,
        CareGuides.ANKLE_CIRCLE.start, CareGuides.ANKLE_CIRCLE.end, 3600L,
        "Right Ankle & Calf", "مچ و ساق راست",
        "Keeps the ankle loose, so the calf can pump well",
        "مچ را نرم نگه می‌دارد تا ساق خوب پمپ کند",
        "Hold your right leg out and draw slow circles with your foot, then change direction",
        "پای راست را صاف نگه دار و با پنجه آرام دایره بکش، بعد جهت را عوض کن",
        "CIRCLE ↻ THEN ↺", "چرخش ↻ بعد ↺",
        workScale = 0.6f,
        solved = CareGuides.ANKLE_CIRCLE,
        care = CareCheck.LEG_OUT,
    ),
    ANKLE_CIRCLE_LEFT(
        "Left Ankle Circles", "چرخش مچ پای چپ",
        DeskReliefPhase.VEIN_PUMP, DeskTrackingKind.CARE_HOLD,
        CareGuides.ANKLE_CIRCLE_MIRRORED.start, CareGuides.ANKLE_CIRCLE_MIRRORED.end, 3600L,
        "Left Ankle & Calf", "مچ و ساق چپ",
        "Keeps the ankle loose, so the calf can pump well",
        "مچ را نرم نگه می‌دارد تا ساق خوب پمپ کند",
        "Hold your left leg out and draw slow circles with your foot, then change direction",
        "پای چپ را صاف نگه دار و با پنجه آرام دایره بکش، بعد جهت را عوض کن",
        "CIRCLE ↻ THEN ↺", "چرخش ↻ بعد ↺",
        workScale = 0.6f,
        solved = CareGuides.ANKLE_CIRCLE_MIRRORED,
        care = CareCheck.LEG_OUT,
    ),
    SEATED_MARCH(
        "Seated March", "راه رفتن نشسته",
        DeskReliefPhase.VEIN_PUMP, DeskTrackingKind.CARE_TURNS,
        CareGuides.SEATED_MARCH.start, CareGuides.SEATED_MARCH.end, 1300L,
        "Hips, Thighs & Calves", "لگن، ران و ساق",
        "Gets the blood moving without standing up",
        "بدون ایستادن خون را به حرکت می‌اندازد",
        "Sit tall and lift one knee, then the other",
        "صاف بنشین و زانوها را یکی‌درمیان بالا بیاور",
        "ONE KNEE ↔ THE OTHER", "یک زانو ↔ زانوی دیگر",
        solved = CareGuides.SEATED_MARCH,
        care = CareCheck.KNEES_TAKE_TURNS,
    ),
    CALF_RAISE(
        "Calf Raise", "بالا رفتن روی پنجه",
        DeskReliefPhase.VEIN_PUMP, DeskTrackingKind.CARE_REPS,
        CareGuides.CALF_RAISE.start, CareGuides.CALF_RAISE.end, 1300L,
        "Calves", "ساق پا",
        "The strongest pump for the blood in your legs",
        "قوی‌ترین پمپ برای خون پاها",
        "Hold a chair, rise onto your toes, pause, and lower slowly",
        "صندلی را بگیر، روی پنجه بالا برو، مکث کن و آرام پایین بیا",
        "UP ON YOUR TOES ↕ DOWN", "روی پنجه ↕ پایین",
        solved = CareGuides.CALF_RAISE,
        demoHoldMs = 1200L,
        care = CareCheck.HEELS_RISE,
    ),
    WALL_SIT(
        "Wall Sit", "نشستن به دیوار",
        DeskReliefPhase.VEIN_PUMP, DeskTrackingKind.CARE_HOLD,
        CareGuides.WALL_SIT.start, CareGuides.WALL_SIT.end, 1800L,
        "Thighs & Glutes", "ران و باسن",
        "Strong thighs press the deep veins empty",
        "ران قوی رگ‌های عمقی را خالی می‌کند",
        "Back on the wall, slide down as far as feels fine, and hold",
        "پشت به دیوار، تا جایی که راحت است پایین سُر بخور و نگه دار",
        "SLIDE DOWN · HOLD", "پایین برو · نگه دار",
        solved = CareGuides.WALL_SIT,
        demoHoldMs = 6000L,
        care = CareCheck.SITTING_ON_AIR,
    ),
    LYING_LEG_RAISE_RIGHT(
        "Right Lying Leg Raise", "بالا بردن پای راست",
        DeskReliefPhase.VEIN_LYING, DeskTrackingKind.LEG_RAISE,
        CareGuides.LYING_LEG_RAISE.start, CareGuides.LYING_LEG_RAISE.end, 1700L,
        "Right Thigh", "ران راست",
        "A raised leg empties its veins while the thigh works",
        "پای بالا رگ‌هایش را خالی می‌کند و ران هم کار می‌کند",
        "On your back with the left knee bent, lift your straight right leg and lower it slowly",
        "به پشت دراز بکش، زانوی چپ خم، پای صاف راست را بالا ببر و آرام پایین بیاور",
        "LIFT ↕ LOWER", "بالا ↕ پایین",
        workScale = 0.75f,
        solved = CareGuides.LYING_LEG_RAISE,
    ),
    LYING_LEG_RAISE_LEFT(
        "Left Lying Leg Raise", "بالا بردن پای چپ",
        DeskReliefPhase.VEIN_LYING, DeskTrackingKind.LEG_RAISE,
        CareGuides.LYING_LEG_RAISE_MIRRORED.start, CareGuides.LYING_LEG_RAISE_MIRRORED.end, 1700L,
        "Left Thigh", "ران چپ",
        "A raised leg empties its veins while the thigh works",
        "پای بالا رگ‌هایش را خالی می‌کند و ران هم کار می‌کند",
        "On your back with the right knee bent, lift your straight left leg and lower it slowly",
        "به پشت دراز بکش، زانوی راست خم، پای صاف چپ را بالا ببر و آرام پایین بیاور",
        "LIFT ↕ LOWER", "بالا ↕ پایین",
        workScale = 0.75f,
        solved = CareGuides.LYING_LEG_RAISE_MIRRORED,
    ),
    BICYCLE_LEGS(
        "Bicycle Legs", "دوچرخه با پا",
        DeskReliefPhase.VEIN_LYING, DeskTrackingKind.CARE_TURNS,
        CareGuides.BICYCLE.start, CareGuides.BICYCLE.end, 3600L,
        "Hips, Thighs & Abs", "لگن، ران و شکم",
        "Works every leg pump with the legs up high",
        "همه‌ی پمپ‌های پا را با پاهای بالا به کار می‌اندازد",
        "On your back, pedal slowly in the air, then pedal backward",
        "به پشت دراز بکش و در هوا آرام پدال بزن، بعد برعکس",
        "PEDAL FORWARD, THEN BACK", "پدال به جلو، بعد به عقب",
        solved = CareGuides.BICYCLE,
        care = CareCheck.LEGS_TAKE_TURNS,
    ),
    LEGS_UP_WALL(
        "Legs Up the Wall", "پاها روی دیوار",
        DeskReliefPhase.VEIN_LYING, DeskTrackingKind.CARE_HOLD,
        CareGuides.LEGS_UP_WALL.start, CareGuides.LEGS_UP_WALL.end, 1600L,
        "Leg Veins", "رگ‌های پا",
        "Gravity drains tired, swollen legs",
        "جاذبه پاهای خسته و ورم‌کرده را سبک می‌کند",
        "Hips near the wall, legs resting up on it, knees soft. Breathe and let go",
        "لگن نزدیک دیوار، پاها بالا روی دیوار، زانوها شل. نفس بکش و رها کن",
        "REST · BREATHE", "استراحت · نفس",
        workScale = 3f,
        solved = CareGuides.LEGS_UP_WALL,
        care = CareCheck.LEGS_UP,
    ),
    LYING_TWIST_RIGHT(
        "Right Knee Twist", "چرخش کمر با زانوی راست",
        DeskReliefPhase.STRETCH_LYING, DeskTrackingKind.CARE_HOLD,
        StretchGuides.LYING_TWIST.start, StretchGuides.LYING_TWIST.end, 2400L,
        "Lower Back & Hip", "پایین کمر و لگن",
        "Loosens a stiff lower back",
        "خشکی پایین کمر را باز می‌کند",
        "On your back, let your left hand draw the bent right knee across your body",
        "به پشت دراز بکش و با دست چپ، زانوی خم راست را به آن طرف بدن بکش",
        "KNEE ACROSS · SHOULDERS DOWN", "زانو به آن طرف · شانه‌ها روی زمین",
        solved = StretchGuides.LYING_TWIST,
        demoHoldMs = 6000L,
        care = CareCheck.THIGH_UP,
    ),
    LYING_TWIST_LEFT(
        "Left Knee Twist", "چرخش کمر با زانوی چپ",
        DeskReliefPhase.STRETCH_LYING, DeskTrackingKind.CARE_HOLD,
        StretchGuides.LYING_TWIST_LEFT.start, StretchGuides.LYING_TWIST_LEFT.end, 2400L,
        "Lower Back & Hip", "پایین کمر و لگن",
        "Loosens a stiff lower back",
        "خشکی پایین کمر را باز می‌کند",
        "On your back, let your right hand draw the bent left knee across your body",
        "به پشت دراز بکش و با دست راست، زانوی خم چپ را به آن طرف بدن بکش",
        "KNEE ACROSS · SHOULDERS DOWN", "زانو به آن طرف · شانه‌ها روی زمین",
        solved = StretchGuides.LYING_TWIST_LEFT,
        demoHoldMs = 6000L,
        care = CareCheck.THIGH_UP,
    ),
    LYING_HAMSTRING_RIGHT(
        "Right Hamstring Stretch", "کشش پشت ران راست",
        DeskReliefPhase.STRETCH_LYING, DeskTrackingKind.CARE_HOLD,
        StretchGuides.LYING_HAMSTRING.start, StretchGuides.LYING_HAMSTRING.end, 2400L,
        "Right Hamstring", "پشت ران راست",
        "Eases the tight thighs that pull on your back",
        "پشت ران سفت را که کمر را می‌کشد نرم می‌کند",
        "Hold behind your right thigh and straighten the knee toward the ceiling",
        "پشت ران راست را بگیر و زانو را به طرف سقف صاف کن",
        "KNEE STRAIGHTENS UP", "زانو به طرف سقف صاف",
        solved = StretchGuides.LYING_HAMSTRING,
        demoHoldMs = 6000L,
        care = CareCheck.LEG_HIGH,
    ),
    LYING_HAMSTRING_LEFT(
        "Left Hamstring Stretch", "کشش پشت ران چپ",
        DeskReliefPhase.STRETCH_LYING, DeskTrackingKind.CARE_HOLD,
        StretchGuides.LYING_HAMSTRING_LEFT.start, StretchGuides.LYING_HAMSTRING_LEFT.end, 2400L,
        "Left Hamstring", "پشت ران چپ",
        "Eases the tight thighs that pull on your back",
        "پشت ران سفت را که کمر را می‌کشد نرم می‌کند",
        "Hold behind your left thigh and straighten the knee toward the ceiling",
        "پشت ران چپ را بگیر و زانو را به طرف سقف صاف کن",
        "KNEE STRAIGHTENS UP", "زانو به طرف سقف صاف",
        solved = StretchGuides.LYING_HAMSTRING_LEFT,
        demoHoldMs = 6000L,
        care = CareCheck.LEG_HIGH,
    ),
    FIGURE_FOUR_RIGHT(
        "Right Glute Stretch", "کشش باسن راست",
        DeskReliefPhase.STRETCH_LYING, DeskTrackingKind.CARE_HOLD,
        StretchGuides.FIGURE_FOUR.start, StretchGuides.FIGURE_FOUR.end, 2400L,
        "Right Glute & Deep Hip", "باسن و عمق لگن راست",
        "Frees the deep hip muscle that sits on the sciatic nerve",
        "عضله‌ی عمقی باسن را که روی عصب سیاتیک است آزاد می‌کند",
        "Right ankle on the left thigh, then draw that thigh toward your chest",
        "مچ پای راست روی ران چپ، بعد همان ران را به طرف سینه بکش",
        "ANKLE ON THIGH · PULL IN", "مچ روی ران · به طرف سینه",
        solved = StretchGuides.FIGURE_FOUR,
        demoHoldMs = 6000L,
        care = CareCheck.THIGH_UP,
    ),
    FIGURE_FOUR_LEFT(
        "Left Glute Stretch", "کشش باسن چپ",
        DeskReliefPhase.STRETCH_LYING, DeskTrackingKind.CARE_HOLD,
        StretchGuides.FIGURE_FOUR_LEFT.start, StretchGuides.FIGURE_FOUR_LEFT.end, 2400L,
        "Left Glute & Deep Hip", "باسن و عمق لگن چپ",
        "Frees the deep hip muscle that sits on the sciatic nerve",
        "عضله‌ی عمقی باسن را که روی عصب سیاتیک است آزاد می‌کند",
        "Left ankle on the right thigh, then draw that thigh toward your chest",
        "مچ پای چپ روی ران راست، بعد همان ران را به طرف سینه بکش",
        "ANKLE ON THIGH · PULL IN", "مچ روی ران · به طرف سینه",
        solved = StretchGuides.FIGURE_FOUR_LEFT,
        demoHoldMs = 6000L,
        care = CareCheck.THIGH_UP,
    ),
    KNEELING_LUNGE_RIGHT(
        "Right Front Hip Stretch", "کشش جلوی لگن راست",
        DeskReliefPhase.STRETCH_KNEELING, DeskTrackingKind.CARE_HOLD,
        StretchGuides.KNEELING_LUNGE.start, StretchGuides.KNEELING_LUNGE.end, 2400L,
        "Right Hip Flexor", "جلوی لگن راست",
        "Opens the front of the hip after hours of sitting",
        "جلوی لگن را بعد از ساعت‌ها نشستن باز می‌کند",
        "Right knee down, left foot in front. Glide your hips forward and stay tall",
        "زانوی راست روی زمین، پای چپ جلو. لگن را جلو ببر و صاف بمان",
        "HIPS FORWARD · STAY TALL", "لگن جلو · بدن صاف",
        solved = StretchGuides.KNEELING_LUNGE,
        demoHoldMs = 6000L,
        care = CareCheck.THIGHS_APART,
    ),
    KNEELING_HAMSTRING_LEFT(
        "Left Kneeling Hamstring", "کشش پشت ران چپ روی زانو",
        DeskReliefPhase.STRETCH_KNEELING, DeskTrackingKind.CARE_HOLD,
        StretchGuides.KNEELING_HAMSTRING_LEFT.start, StretchGuides.KNEELING_HAMSTRING_LEFT.end, 2400L,
        "Left Hamstring", "پشت ران چپ",
        "Lengthens the back of the leg with the spine straight",
        "پشت پا را با کمر صاف می‌کشد",
        "Sit your hips back, left leg straight in front, and lean over it with a flat back",
        "لگن را عقب ببر، پای چپ را جلو صاف کن و با کمر صاف روی آن خم شو",
        "FLAT BACK · LEAN", "کمر صاف · خم شو",
        solved = StretchGuides.KNEELING_HAMSTRING_LEFT,
        demoHoldMs = 6000L,
        care = CareCheck.HINGED,
    ),
    KNEELING_LUNGE_LEFT(
        "Left Front Hip Stretch", "کشش جلوی لگن چپ",
        DeskReliefPhase.STRETCH_KNEELING, DeskTrackingKind.CARE_HOLD,
        StretchGuides.KNEELING_LUNGE_LEFT.start, StretchGuides.KNEELING_LUNGE_LEFT.end, 2400L,
        "Left Hip Flexor", "جلوی لگن چپ",
        "Opens the front of the hip after hours of sitting",
        "جلوی لگن را بعد از ساعت‌ها نشستن باز می‌کند",
        "Left knee down, right foot in front. Glide your hips forward and stay tall",
        "زانوی چپ روی زمین، پای راست جلو. لگن را جلو ببر و صاف بمان",
        "HIPS FORWARD · STAY TALL", "لگن جلو · بدن صاف",
        solved = StretchGuides.KNEELING_LUNGE_LEFT,
        demoHoldMs = 6000L,
        care = CareCheck.THIGHS_APART,
    ),
    KNEELING_HAMSTRING_RIGHT(
        "Right Kneeling Hamstring", "کشش پشت ران راست روی زانو",
        DeskReliefPhase.STRETCH_KNEELING, DeskTrackingKind.CARE_HOLD,
        StretchGuides.KNEELING_HAMSTRING.start, StretchGuides.KNEELING_HAMSTRING.end, 2400L,
        "Right Hamstring", "پشت ران راست",
        "Lengthens the back of the leg with the spine straight",
        "پشت پا را با کمر صاف می‌کشد",
        "Sit your hips back, right leg straight in front, and lean over it with a flat back",
        "لگن را عقب ببر، پای راست را جلو صاف کن و با کمر صاف روی آن خم شو",
        "FLAT BACK · LEAN", "کمر صاف · خم شو",
        solved = StretchGuides.KNEELING_HAMSTRING,
        demoHoldMs = 6000L,
        care = CareCheck.HINGED,
    ),
    CHILDS_POSE(
        "Child's Pose", "حالت کودک",
        DeskReliefPhase.STRETCH_KNEELING, DeskTrackingKind.CARE_HOLD,
        StretchGuides.CHILDS_POSE.start, StretchGuides.CHILDS_POSE.end, 2800L,
        "Lower Back & Lats", "پایین کمر و زیربغل",
        "Lets the whole back let go",
        "کل کمر را رها می‌کند",
        "From hands and knees, sit your hips back to your heels and leave your arms long",
        "از حالت چهار دست و پا، لگن را روی پاشنه‌ها ببر و دست‌ها را کشیده جلو بگذار",
        "HIPS TO HEELS", "لگن روی پاشنه‌ها",
        solved = StretchGuides.CHILDS_POSE,
        demoHoldMs = 6000L,
        care = CareCheck.KNEES_FOLDED,
    ),
    SEATED_TURN_LEFT(
        "Seated Turn, Left", "چرخش نشسته به چپ",
        DeskReliefPhase.STRETCH_SEATED, DeskTrackingKind.CARE_HOLD,
        StretchGuides.SEATED_TURN_LEFT.start, StretchGuides.SEATED_TURN_LEFT.end, 2400L,
        "Middle Back & Outer Hip", "وسط کمر و کنار لگن",
        "Gives your spine back its turn",
        "چرخش ستون فقرات را برمی‌گرداند",
        "Left foot over the right leg, right arm round that knee, and turn left",
        "پای چپ آن طرف پای راست، دست راست دور همان زانو، و به چپ بچرخ",
        "SIT TALL · TURN", "صاف بنشین · بچرخ",
        solved = StretchGuides.SEATED_TURN_LEFT,
        demoHoldMs = 6000L,
        care = CareCheck.KNEE_UP_SITTING,
    ),
    SEATED_TURN_RIGHT(
        "Seated Turn, Right", "چرخش نشسته به راست",
        DeskReliefPhase.STRETCH_SEATED, DeskTrackingKind.CARE_HOLD,
        StretchGuides.SEATED_TURN_RIGHT.start, StretchGuides.SEATED_TURN_RIGHT.end, 2400L,
        "Middle Back & Outer Hip", "وسط کمر و کنار لگن",
        "Gives your spine back its turn",
        "چرخش ستون فقرات را برمی‌گرداند",
        "Right foot over the left leg, left arm round that knee, and turn right",
        "پای راست آن طرف پای چپ، دست چپ دور همان زانو، و به راست بچرخ",
        "SIT TALL · TURN", "صاف بنشین · بچرخ",
        solved = StretchGuides.SEATED_TURN_RIGHT,
        demoHoldMs = 6000L,
        care = CareCheck.KNEE_UP_SITTING,
    ),
    CHEST_OPENER(
        "Upper-Back Opener", "باز کردن بالای کمر",
        DeskReliefPhase.STRETCH_SEATED, DeskTrackingKind.CARE_REPS,
        StretchGuides.CHEST_OPENER.start, StretchGuides.CHEST_OPENER.end, 3200L,
        "Upper Back & Chest", "بالای کمر و سینه",
        "Undoes the rounded back of screens and driving",
        "قوز پشت صفحه و فرمان را باز می‌کند",
        "Hands behind your head. Fold in with your elbows together, then open wide and look up",
        "دست‌ها پشت سر. با آرنج‌های جمع خم شو، بعد باز کن و به بالا نگاه کن",
        "FOLD IN ↔ OPEN UP", "جمع شو ↔ باز کن",
        solved = StretchGuides.CHEST_OPENER,
        demoHoldMs = 1500L,
        care = CareCheck.CHEST_OPENS,
    ),
    NECK_PULL_RIGHT(
        "Right Neck Stretch", "کشش سمت راست گردن",
        DeskReliefPhase.STRETCH_SEATED, DeskTrackingKind.CARE_HOLD,
        StretchGuides.NECK_PULL.start, StretchGuides.NECK_PULL.end, 2200L,
        "Right Neck & Shoulder", "سمت راست گردن و شانه",
        "Softens the muscle that carries your stress",
        "عضله‌ای را که از خستگی و استرس سفت می‌شود نرم می‌کند",
        "Left hand over your head, and let it bring the left ear toward the shoulder",
        "دست چپ را روی سر بگذار و گوش چپ را آرام به طرف شانه بیاور",
        "EAR TO SHOULDER", "گوش به طرف شانه",
        solved = StretchGuides.NECK_PULL,
        demoHoldMs = 6000L,
        care = CareCheck.HAND_OVER_HEAD,
    ),
    NECK_PULL_LEFT(
        "Left Neck Stretch", "کشش سمت چپ گردن",
        DeskReliefPhase.STRETCH_SEATED, DeskTrackingKind.CARE_HOLD,
        StretchGuides.NECK_PULL_LEFT.start, StretchGuides.NECK_PULL_LEFT.end, 2200L,
        "Left Neck & Shoulder", "سمت چپ گردن و شانه",
        "Softens the muscle that carries your stress",
        "عضله‌ای را که از خستگی و استرس سفت می‌شود نرم می‌کند",
        "Right hand over your head, and let it bring the right ear toward the shoulder",
        "دست راست را روی سر بگذار و گوش راست را آرام به طرف شانه بیاور",
        "EAR TO SHOULDER", "گوش به طرف شانه",
        solved = StretchGuides.NECK_PULL_LEFT,
        demoHoldMs = 6000L,
        care = CareCheck.HAND_OVER_HEAD,
    ),
    // ---- Advanced Yoga Flow (20 min, minimal-cue full-body vinyasa) ----------------------------------------------
    ADV_CHILDS_POSE(
        "Child's Pose", "حالت کودک",
        DeskReliefPhase.ADV_YOGA_WARMUP, DeskTrackingKind.CARE_HOLD,
        StretchGuides.CHILDS_POSE.start, StretchGuides.CHILDS_POSE.end, 2800L,
        "Lower Back & Hips", "پایین کمر و لگن",
        "Settles your breath and lengthens your spine before the flow",
        "نفس را آرام می‌کند و ستون فقرات را قبل از شروع باز می‌کند",
        "Sit your hips back toward your heels and stretch both arms long",
        "لگن را روی پاشنه‌ها بنشان و هر دو دست را کشیده جلو بگذار",
        "HIPS TO HEELS · BREATHE", "لگن روی پاشنه · نفس عمیق",
        solved = StretchGuides.CHILDS_POSE,
        demoHoldMs = 6000L,
        care = CareCheck.KNEES_FOLDED,
    ),
    KNEELING_SIDE_SWEEP(
        "Kneeling Camel Sweep", "کشش زانوزده و شتر",
        DeskReliefPhase.ADV_YOGA_WARMUP, DeskTrackingKind.CARE_REPS,
        AdvancedYogaGuides.KNEELING_SIDE_SWEEP.start, AdvancedYogaGuides.KNEELING_SIDE_SWEEP.end, 3000L,
        "Chest, Sides & Spine", "سینه، پهلو و ستون فقرات",
        "Opens the chest and ribs while warming the upper back",
        "سینه و دنده‌ها را باز می‌کند و بالای کمر را گرم می‌کند",
        "Kneel tall, sweep one arm overhead and lift your chest gently into camel",
        "روی زانوها صاف بایست، یک دست را بالای سر بچرخان و سینه را به سمت شتر باز کن",
        "SWEEP UP ↔ OPEN CHEST", "چرخش دست ↔ باز کردن سینه",
        solved = AdvancedYogaGuides.KNEELING_SIDE_SWEEP,
        demoHoldMs = 1400L,
        care = CareCheck.ARM_OUT,
    ),
    CAT_COW_FLOW(
        "Cat-Cow Spine Flow", "گربه و گاو",
        DeskReliefPhase.ADV_YOGA_WARMUP, DeskTrackingKind.CARE_REPS,
        AdvancedYogaGuides.CAT_COW_FLOW.start, AdvancedYogaGuides.CAT_COW_FLOW.end, 2800L,
        "Whole Spine & Core", "ستون فقرات و مرکز بدن",
        "Mobilises every segment of the spine in rhythm with the breath",
        "تمام مهره‌های ستون فقرات را هم‌ритم با نفس نرم می‌کند",
        "On hands and knees, round your spine into cat, then arch and lift your chest into cow",
        "چهار دست و پا، با بازدم کمر را گرد کن و با دم سینه را بالا بیاور",
        "CAT ↔ COW", "گربه ↔ گاو",
        solved = AdvancedYogaGuides.CAT_COW_FLOW,
        demoHoldMs = 1200L,
        care = CareCheck.SPINE_ARCH,
    ),
    DOWN_DOG_PLANK(
        "Down Dog to Plank Wave", "موج سگ سرپایین به پلانک",
        DeskReliefPhase.ADV_YOGA_WARMUP, DeskTrackingKind.CARE_REPS,
        AdvancedYogaGuides.DOWN_DOG_PLANK.start, AdvancedYogaGuides.DOWN_DOG_PLANK.end, 3400L,
        "Shoulders, Core & Hamstrings", "شانه، مرکز بدن و پشت ران",
        "Links core strength with hamstring length in a smooth vinyasa wave",
        "قدرت مرکز بدن و کشش پشت ران را در یک موج روان به هم وصل می‌کند",
        "Ripple forward into high plank, then press your hips high back into downward dog",
        "مثل موج به پلانک جلو بیا، بعد لگن را به سگ سرپایین بالا ببر",
        "HIGH PLANK ↔ DOWN DOG", "پلانک ↔ سگ سرپایین",
        solved = AdvancedYogaGuides.DOWN_DOG_PLANK,
        demoHoldMs = 1400L,
        care = CareCheck.SPINE_ARCH,
    ),
    HIGH_LUNGE_OPEN_RIGHT(
        "Right High Lunge Opener", "لانج بلند باز · راست",
        DeskReliefPhase.ADV_YOGA_FLOW, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.HIGH_LUNGE_OPEN.start, AdvancedYogaGuides.HIGH_LUNGE_OPEN.end, 2600L,
        "Quads, Hip Flexor & Chest", "ران، جلوی لگن و سینه",
        "Builds leg stamina while opening the front of the hip and chest",
        "استقامت پا را بالا می‌برد و جلوی لگن و سینه را باز می‌کند",
        "Right foot forward in a deep lunge, sweep both arms overhead and lift your heart",
        "پای راست جلو در لانج عمیق، هر دو دست را بالای سر ببر و سینه را باز کن",
        "DEEP LUNGE · ARMS HIGH", "لانج عمیق · دست‌ها بالا",
        solved = AdvancedYogaGuides.HIGH_LUNGE_OPEN,
        demoHoldMs = 6000L,
        care = CareCheck.THIGHS_APART,
    ),
    STANDING_LEG_EXT_RIGHT(
        "Right Standing Leg Extension", "کشش پای ایستاده · راست",
        DeskReliefPhase.ADV_YOGA_FLOW, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.STANDING_LEG_EXT.start, AdvancedYogaGuides.STANDING_LEG_EXT.end, 2600L,
        "Hip Flexors, Hamstrings & Balance", "جلوی لگن، پشت ران و تعادل",
        "Tests single-leg control and active hamstring flexibility",
        "کنترل تک‌پا و انعطاف فعال پشت ران را تقویت می‌کند",
        "Stand tall on your left leg and extend your right leg straight out in front",
        "روی پای چپ صاف بایست و پای راست را مستقیم جلوی خودت بکش",
        "STAND TALL · LEG STRAIGHT", "صاف بایست · پای صاف جلو",
        solved = AdvancedYogaGuides.STANDING_LEG_EXT,
        demoHoldMs = 6000L,
        care = CareCheck.THIGHS_APART,
    ),
    WARRIOR_THREE_RIGHT(
        "Right Warrior Three", "جنگجوی سه · راست",
        DeskReliefPhase.ADV_YOGA_FLOW, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.WARRIOR_THREE.start, AdvancedYogaGuides.WARRIOR_THREE.end, 2600L,
        "Glutes, Back & Balance", "باسن، کمر و تعادل",
        "Strengthens the entire back line while training steady balance",
        "تمام عضلات پشت بدن را قوی و تعادل را پایدار می‌کند",
        "Hinge horizontal on your standing leg, reaching arms forward and back leg straight behind",
        "روی پای تکیه‌گاه افقی خم شو، دست‌ها جلو و پای عقب در یک خط صاف",
        "ONE LONG HORIZONTAL LINE", "یک خط افقی صاف",
        solved = AdvancedYogaGuides.WARRIOR_THREE,
        demoHoldMs = 6000L,
        care = CareCheck.TRUNK_LEVEL,
    ),
    HIGH_LUNGE_OPEN_LEFT(
        "Left High Lunge Opener", "لانج بلند باز · چپ",
        DeskReliefPhase.ADV_YOGA_FLOW, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.HIGH_LUNGE_OPEN_LEFT.start, AdvancedYogaGuides.HIGH_LUNGE_OPEN_LEFT.end, 2600L,
        "Quads, Hip Flexor & Chest", "ران، جلوی لگن و سینه",
        "Builds leg stamina while opening the front of the hip and chest",
        "استقامت پا را بالا می‌برد و جلوی لگن و سینه را باز می‌کند",
        "Left foot forward in a deep lunge, sweep both arms overhead and lift your heart",
        "پای چپ جلو در لانج عمیق، هر دو دست را بالای سر ببر و سینه را باز کن",
        "DEEP LUNGE · ARMS HIGH", "لانج عمیق · دست‌ها بالا",
        solved = AdvancedYogaGuides.HIGH_LUNGE_OPEN_LEFT,
        demoHoldMs = 6000L,
        care = CareCheck.THIGHS_APART,
    ),
    STANDING_LEG_EXT_LEFT(
        "Left Standing Leg Extension", "کشش پای ایستاده · چپ",
        DeskReliefPhase.ADV_YOGA_FLOW, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.STANDING_LEG_EXT_LEFT.start, AdvancedYogaGuides.STANDING_LEG_EXT_LEFT.end, 2600L,
        "Hip Flexors, Hamstrings & Balance", "جلوی لگن، پشت ران و تعادل",
        "Tests single-leg control and active hamstring flexibility",
        "کنترل تک‌پا و انعطاف فعال پشت ران را تقویت می‌کند",
        "Stand tall on your right leg and extend your left leg straight out in front",
        "روی پای راست صاف بایست و پای چپ را مستقیم جلوی خودت بکش",
        "STAND TALL · LEG STRAIGHT", "صاف بایست · پای صاف جلو",
        solved = AdvancedYogaGuides.STANDING_LEG_EXT_LEFT,
        demoHoldMs = 6000L,
        care = CareCheck.THIGHS_APART,
    ),
    WARRIOR_THREE_LEFT(
        "Left Warrior Three", "جنگجوی سه · چپ",
        DeskReliefPhase.ADV_YOGA_FLOW, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.WARRIOR_THREE_LEFT.start, AdvancedYogaGuides.WARRIOR_THREE_LEFT.end, 2600L,
        "Glutes, Back & Balance", "باسن، کمر و تعادل",
        "Strengthens the entire back line while training steady balance",
        "تمام عضلات پشت بدن را قوی و تعادل را پایدار می‌کند",
        "Hinge horizontal on your standing leg, reaching arms forward and back leg straight behind",
        "روی پای تکیه‌گاه افقی خم شو، دست‌ها جلو و پای عقب در یک خط صاف",
        "ONE LONG HORIZONTAL LINE", "یک خط افقی صاف",
        solved = AdvancedYogaGuides.WARRIOR_THREE_LEFT,
        demoHoldMs = 6000L,
        care = CareCheck.TRUNK_LEVEL,
    ),
    SIDE_PLANK_LIFT_RIGHT(
        "Right Side Plank Star", "ستاره‌ی پلانک پهلو · راست",
        DeskReliefPhase.ADV_YOGA_TWIST, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.SIDE_PLANK_LIFT.start, AdvancedYogaGuides.SIDE_PLANK_LIFT.end, 2600L,
        "Obliques, Shoulders & Outer Hip", "پهلو، شانه و کنار لگن",
        "Builds lateral core and shoulder stability on one arm",
        "ثبات پهلو و شانه را روی یک دست قوی می‌کند",
        "Press strong through your bottom hand, lift your hips and raise the top leg and arm",
        "محکم روی دست پایینی تکیه کن، لگن را بالا نگه دار و دست و پای بالایی را بلند کن",
        "HIPS HIGH · TOP LEG UP", "لگن بالا · پای رویی بالا",
        solved = AdvancedYogaGuides.SIDE_PLANK_LIFT,
        demoHoldMs = 6000L,
        care = CareCheck.TRUNK_LEVEL,
    ),
    REVOLVED_HALF_MOON_RIGHT(
        "Right Revolved Half Moon", "نیم‌ماه چرخیده · راست",
        DeskReliefPhase.ADV_YOGA_TWIST, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.REVOLVED_HALF_MOON.start, AdvancedYogaGuides.REVOLVED_HALF_MOON.end, 2600L,
        "Spine, Hamstrings & Balance", "ستون فقرات، پشت ران و تعادل",
        "Combines a deep standing twist with single-leg balance",
        "چرخش عمیق ستون فقرات را با تعادل تک‌پا ترکیب می‌کند",
        "Balance on one leg, lower one hand toward the mat and twist your top arm to the ceiling",
        "روی یک پا تعادل بگیر، یک دست به سمت زمین و دست دیگر را با چرخش بالا ببر",
        "TWIST OPEN · REACH HIGH", "سینه باز · دست بالا",
        solved = AdvancedYogaGuides.REVOLVED_HALF_MOON,
        demoHoldMs = 6000L,
        care = CareCheck.TRUNK_LEVEL,
    ),
    SKANDASANA_RIGHT(
        "Right Skandasana", "اسکانداسانا · راست",
        DeskReliefPhase.ADV_YOGA_TWIST, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.SKANDASANA.start, AdvancedYogaGuides.SKANDASANA.end, 2600L,
        "Inner Thighs, Hips & Ankles", "داخل ران، لگن و مچ پا",
        "Deeply opens the groin, hips and ankles in a low side lunge",
        "لگن، داخل ران و مچ پا را در لانج پهلوی عمیق باز می‌کند",
        "Sink your hips low toward your right heel with the left leg long and palms at your heart",
        "لگن را پایین به سمت پاشنه‌ی راست ببر، پای چپ صاف و کف دست‌ها جلوی سینه",
        "SINK LOW · CHEST TALL", "لگن پایین · سینه صاف",
        solved = AdvancedYogaGuides.SKANDASANA,
        demoHoldMs = 6000L,
        care = CareCheck.SITTING_ON_AIR,
    ),
    SIDE_PLANK_LIFT_LEFT(
        "Left Side Plank Star", "ستاره‌ی پلانک پهلو · چپ",
        DeskReliefPhase.ADV_YOGA_TWIST, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.SIDE_PLANK_LIFT_LEFT.start, AdvancedYogaGuides.SIDE_PLANK_LIFT_LEFT.end, 2600L,
        "Obliques, Shoulders & Outer Hip", "پهلو، شانه و کنار لگن",
        "Builds lateral core and shoulder stability on one arm",
        "ثبات پهلو و شانه را روی یک دست قوی می‌کند",
        "Press strong through your bottom hand, lift your hips and raise the top leg and arm",
        "محکم روی دست پایینی تکیه کن، لگن را بالا نگه دار و دست و پای بالایی را بلند کن",
        "HIPS HIGH · TOP LEG UP", "لگن بالا · پای رویی بالا",
        solved = AdvancedYogaGuides.SIDE_PLANK_LIFT_LEFT,
        demoHoldMs = 6000L,
        care = CareCheck.TRUNK_LEVEL,
    ),
    REVOLVED_HALF_MOON_LEFT(
        "Left Revolved Half Moon", "نیم‌ماه چرخیده · چپ",
        DeskReliefPhase.ADV_YOGA_TWIST, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.REVOLVED_HALF_MOON_LEFT.start, AdvancedYogaGuides.REVOLVED_HALF_MOON_LEFT.end, 2600L,
        "Spine, Hamstrings & Balance", "ستون فقرات، پشت ران و تعادل",
        "Combines a deep standing twist with single-leg balance",
        "چرخش عمیق ستون فقرات را با تعادل تک‌پا ترکیب می‌کند",
        "Balance on one leg, lower one hand toward the mat and twist your top arm to the ceiling",
        "روی یک پا تعادل بگیر، یک دست به سمت زمین و دست دیگر را با چرخش بالا ببر",
        "TWIST OPEN · REACH HIGH", "سینه باز · دست بالا",
        solved = AdvancedYogaGuides.REVOLVED_HALF_MOON_LEFT,
        demoHoldMs = 6000L,
        care = CareCheck.TRUNK_LEVEL,
    ),
    SKANDASANA_LEFT(
        "Left Skandasana", "اسکانداسانا · چپ",
        DeskReliefPhase.ADV_YOGA_TWIST, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.SKANDASANA_LEFT.start, AdvancedYogaGuides.SKANDASANA_LEFT.end, 2600L,
        "Inner Thighs, Hips & Ankles", "داخل ران، لگن و مچ پا",
        "Deeply opens the groin, hips and ankles in a low side lunge",
        "لگن، داخل ران و مچ پا را در لانج پهلوی عمیق باز می‌کند",
        "Sink your hips low toward your left heel with the right leg long and palms at your heart",
        "لگن را پایین به سمت پاشنه‌ی چپ ببر، پای راست صاف و کف دست‌ها جلوی سینه",
        "SINK LOW · CHEST TALL", "لگن پایین · سینه صاف",
        solved = AdvancedYogaGuides.SKANDASANA_LEFT,
        demoHoldMs = 6000L,
        care = CareCheck.SITTING_ON_AIR,
    ),
    FALLEN_STAR_RIGHT(
        "Right Fallen Star", "ستاره‌ی افتاده · راست",
        DeskReliefPhase.ADV_YOGA_HIP_ARM, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.FALLEN_STAR.start, AdvancedYogaGuides.FALLEN_STAR.end, 2600L,
        "Core, Shoulders & Outer Hip", "مرکز بدن، شانه و کنار لگن",
        "Opens the chest and side body in an energising side-plank variation",
        "سینه و پهلو را در یک حرکت پرانرژی پلانک پهلو باز می‌کند",
        "Extend your right leg across under you, lift your hips and open your top arm skyward",
        "پای راست را از زیر بدن به پهلو بکش، لگن را بالا ببر و دست بالایی را به سقف باز کن",
        "LIFT HIPS · OPEN HEART", "لگن بالا · سینه باز",
        solved = AdvancedYogaGuides.FALLEN_STAR,
        demoHoldMs = 6000L,
        care = CareCheck.TRUNK_LEVEL,
    ),
    TWISTED_PIGEON_RIGHT(
        "Right Twisted Pigeon", "کبوتر چرخیده · راست",
        DeskReliefPhase.ADV_YOGA_HIP_ARM, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.TWISTED_PIGEON.start, AdvancedYogaGuides.TWISTED_PIGEON.end, 2600L,
        "Outer Hip, Glutes & Spine", "کنار لگن، باسن و ستون فقرات",
        "Pairs a deep outer-hip release with a gentle spinal twist",
        "باز شدن عمیق کنار لگن را با یک چرخش ملایم کمر همراه می‌کند",
        "Front shin folded across the mat, back leg long behind, walk your hands to the side to twist",
        "ساق جلو خم روی زیرانداز و پای عقب کشیده، دست‌ها را به پهلو ببر و بچرخ",
        "SOFT HIPS · DEEP TWIST", "لگن رها · چرخش آرام",
        solved = AdvancedYogaGuides.TWISTED_PIGEON,
        demoHoldMs = 6000L,
        care = CareCheck.TRUNK_LEVEL,
    ),
    FLYING_SPLITS_RIGHT(
        "Right Flying Splits", "تعادل دست چرخیده · راست",
        DeskReliefPhase.ADV_YOGA_HIP_ARM, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.FLYING_SPLITS.start, AdvancedYogaGuides.FLYING_SPLITS.end, 2600L,
        "Arms, Core & Hip Flexors", "دست‌ها، مرکز بدن و جلوی لگن",
        "Challenges arm balance, twist control and active core strength",
        "تعادل روی دست، کنترل چرخش و قدرت مرکز بدن را به چالش می‌کشد",
        "Plant both hands, bend elbows into a shelf and scissor your legs, or stay in a seated twist",
        "کف دست‌ها روی زمین، آرنج‌ها خم و پاها قیچی در هوا، یا در چرخش نشسته بمان",
        "STRONG ARMS · LIFT OFF", "دست‌ها محکم · جدا شو",
        solved = AdvancedYogaGuides.FLYING_SPLITS,
        demoHoldMs = 6000L,
        care = CareCheck.TRUNK_LEVEL,
    ),
    FALLEN_STAR_LEFT(
        "Left Fallen Star", "ستاره‌ی افتاده · چپ",
        DeskReliefPhase.ADV_YOGA_HIP_ARM, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.FALLEN_STAR_LEFT.start, AdvancedYogaGuides.FALLEN_STAR_LEFT.end, 2600L,
        "Core, Shoulders & Outer Hip", "مرکز بدن، شانه و کنار لگن",
        "Opens the chest and side body in an energising side-plank variation",
        "سینه و پهلو را در یک حرکت پرانرژی پلانک پهلو باز می‌کند",
        "Extend your left leg across under you, lift your hips and open your top arm skyward",
        "پای چپ را از زیر بدن به پهلو بکش، لگن را بالا ببر و دست بالایی را به سقف باز کن",
        "LIFT HIPS · OPEN HEART", "لگن بالا · سینه باز",
        solved = AdvancedYogaGuides.FALLEN_STAR_LEFT,
        demoHoldMs = 6000L,
        care = CareCheck.TRUNK_LEVEL,
    ),
    TWISTED_PIGEON_LEFT(
        "Left Twisted Pigeon", "کبوتر چرخیده · چپ",
        DeskReliefPhase.ADV_YOGA_HIP_ARM, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.TWISTED_PIGEON_LEFT.start, AdvancedYogaGuides.TWISTED_PIGEON_LEFT.end, 2600L,
        "Outer Hip, Glutes & Spine", "کنار لگن، باسن و ستون فقرات",
        "Pairs a deep outer-hip release with a gentle spinal twist",
        "باز شدن عمیق کنار لگن را با یک چرخش ملایم کمر همراه می‌کند",
        "Front shin folded across the mat, back leg long behind, walk your hands to the side to twist",
        "ساق جلو خم روی زیرانداز و پای عقب کشیده، دست‌ها را به پهلو ببر و بچرخ",
        "SOFT HIPS · DEEP TWIST", "لگن رها · چرخش آرام",
        solved = AdvancedYogaGuides.TWISTED_PIGEON_LEFT,
        demoHoldMs = 6000L,
        care = CareCheck.TRUNK_LEVEL,
    ),
    FLYING_SPLITS_LEFT(
        "Left Flying Splits", "تعادل دست چرخیده · چپ",
        DeskReliefPhase.ADV_YOGA_HIP_ARM, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.FLYING_SPLITS_LEFT.start, AdvancedYogaGuides.FLYING_SPLITS_LEFT.end, 2600L,
        "Arms, Core & Hip Flexors", "دست‌ها، مرکز بدن و جلوی لگن",
        "Challenges arm balance, twist control and active core strength",
        "تعادل روی دست، کنترل چرخش و قدرت مرکز بدن را به چالش می‌کشد",
        "Plant both hands, bend elbows into a shelf and scissor your legs, or stay in a seated twist",
        "کف دست‌ها روی زمین، آرنج‌ها خم و پاها قیچی در هوا، یا در چرخش نشسته بمان",
        "STRONG ARMS · LIFT OFF", "دست‌ها محکم · جدا شو",
        solved = AdvancedYogaGuides.FLYING_SPLITS_LEFT,
        demoHoldMs = 6000L,
        care = CareCheck.TRUNK_LEVEL,
    ),
    COBRA_FLOW(
        "Cobra Backbend", "حالت کبرا",
        DeskReliefPhase.ADV_YOGA_BACKBEND, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.COBRA_FLOW.start, AdvancedYogaGuides.COBRA_FLOW.end, 2600L,
        "Chest, Spine & Upper Back", "سینه، ستون فقرات و بالای کمر",
        "Gently opens the chest and prepares the spine for deeper backbends",
        "سینه را آرام باز می‌کند و کمر را برای خم به عقب آماده می‌سازد",
        "Lie on your belly, elbows tucked by your ribs, and inhale to lift your chest",
        "روی شکم دراز بکش، آرنج‌ها کنار پهلو و با دم سینه را بالا بیاور",
        "SOFT ELBOWS · LIFT CHEST", "آرنج نرم · سینه بالا",
        solved = AdvancedYogaGuides.COBRA_FLOW,
        demoHoldMs = 6000L,
        care = CareCheck.CHEST_UP,
    ),
    LOCUST_BOW(
        "Locust & Bow Backbend", "ملخ و کمان",
        DeskReliefPhase.ADV_YOGA_BACKBEND, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.LOCUST_BOW.start, AdvancedYogaGuides.LOCUST_BOW.end, 2600L,
        "Back, Glutes & Shoulders", "پشت، باسن و شانه‌ها",
        "Strengthens the entire back body without loading the wrists",
        "تمام عضلات پشت بدن را بدون فشار روی مچ‌ها قوی می‌کند",
        "Lift your chest, arms and straight legs together, or reach back for your ankles in bow",
        "سینه، دست‌ها و پاهای صاف را با هم بلند کن، یا برای کمان مچ پاها را بگیر",
        "LIFT CHEST & LEGS", "سینه و پاها بالا",
        solved = AdvancedYogaGuides.LOCUST_BOW,
        demoHoldMs = 6000L,
        care = CareCheck.CHEST_UP,
    ),
    EXTENDED_PUPPY(
        "Extended Puppy Pose", "حالت توله‌سگ کشیده",
        DeskReliefPhase.ADV_YOGA_BACKBEND, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.EXTENDED_PUPPY.start, AdvancedYogaGuides.EXTENDED_PUPPY.end, 2600L,
        "Shoulders, Chest & Upper Back", "شانه، سینه و بالای کمر",
        "Melts open tight shoulders and thoracic spine before inversions",
        "شانه‌های سفت و بالای کمر را قبل از حرکت وارونه باز می‌کند",
        "Keep your hips high over your knees, walk both hands forward and melt your chest down",
        "لگن را بالای زانوها نگه دار، دست‌ها را جلو ببر و سینه را به سمت زمین رها کن",
        "HIPS OVER KNEES · MELT CHEST", "لگن بالای زانو · سینه پایین",
        solved = AdvancedYogaGuides.EXTENDED_PUPPY,
        demoHoldMs = 6000L,
        care = CareCheck.TRUNK_LEVEL,
    ),
    DOLPHIN_INVERSION(
        "Dolphin & Forearm Stand", "دلفین و ایستادن روی ساعد",
        DeskReliefPhase.ADV_YOGA_BACKBEND, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.DOLPHIN_INVERSION.start, AdvancedYogaGuides.DOLPHIN_INVERSION.end, 2800L,
        "Shoulders, Core & Upper Back", "شانه، مرکز بدن و بالای کمر",
        "Builds shoulder power for inversions with an optional forearm-stand lift",
        "قدرت شانه‌ها را برای حرکات وارونه می‌سازد با امکان بالا رفتن روی ساعد",
        "Press your forearms into the mat, lift your hips high and float one leg toward forearm stand",
        "ساعدها را به زیرانداز فشار بده، لگن را بالا ببر و یک پا را به سمت سقف بلند کن",
        "PRESS FOREARMS · LIFT HIGH", "فشار ساعد · پا بالا",
        solved = AdvancedYogaGuides.DOLPHIN_INVERSION,
        demoHoldMs = 6000L,
        care = CareCheck.TRUNK_LEVEL,
    ),
    SAVASANA_REST(
        "Final Savasana", "شاواسانا و آرامش پایانی",
        DeskReliefPhase.ADV_YOGA_BACKBEND, DeskTrackingKind.CARE_HOLD,
        AdvancedYogaGuides.SAVASANA_REST.start, AdvancedYogaGuides.SAVASANA_REST.end, 3000L,
        "Whole Body Recovery", "آرامش تمام بدن",
        "Lets your heart rate settle and lets your body absorb the practice",
        "ضربان قلب را آرام می‌کند تا بدن اثر تمرین را جذب کند",
        "Lie flat on your back, palms open to the ceiling, soften every muscle and breathe",
        "صاف به پشت دراز بکش، کف دست‌ها رو به سقف، تمام بدن را رها کن و آرام نفس بکش",
        "STILLNESS · SLOW BREATH", "سکون · نفس آرام",
        workScale = 2.0f,
        solved = AdvancedYogaGuides.SAVASANA_REST,
        demoHoldMs = 6000L,
        care = CareCheck.LYING,
    ),
    ;

    val title: String get() = tr(enTitle, faTitle)
    val targetArea: String get() = tr(enTarget, faTarget)
    val whyItHelps: String get() = tr(enWhy, faWhy)
    val cue: String get() = tr(enCue, faCue)
    val motionHint: String get() = tr(enMotionHint, faMotionHint)

    /** Where the demonstration is [ms] in: a still hold stays on its first pose. */
    fun cycleAt(ms: Long): DemoFrame = if (guideA == guideB) DemoFrame(0f) else DemoCycle.at(ms, tempoMs, endHoldMs = demoHoldMs)

    /** This move's pose [blend] of the way from its first to its second. */
    fun poseAt(blend: Float): PoseGuide = when {
        solved != null -> solved.at(blend)
        guideA == guideB -> guideA
        else -> guideA.lerp(guideB, blend)
    }
}

internal class DeskExerciseDetector(
    private var exercise: DeskExercise,
    squatDepth: Float = AppSettings().squatDepthPercent / 100f,
) {
    private var primed = false
    private var lastSide = 0
    private var cooldownMs = 0L
    private val squat = SquatMeter(squatDepth)
    private val heels = HeelMeter()

    fun reset(next: DeskExercise) {
        exercise = next
        primed = false
        lastSide = 0
        cooldownMs = 0L
        squat.reset()
        heels.reset()
    }

    /**
     * Reads one frame. [tolerance] is the pose match tolerance; [angleTolerance], in degrees, is how far a knee may
     * stay off straight where a move asks for a straight leg.
     */
    fun update(
        dtMs: Long,
        pose: MotionPose?,
        tolerance: Float,
        fingersTracked: Boolean = true,
        angleTolerance: Float = AppSettings().formAngleToleranceDegrees,
    ): TrackUpdate {
        if (cooldownMs > 0L) cooldownMs = (cooldownMs - dtMs).coerceAtLeast(0L)
        if (pose == null || pose.torsoHeight <= 1f) {
            val cue = if (exercise.phase.program.inRounds) {
                tr("Move until your whole body is in view", "جابه‌جا شو تا تمام بدنت دیده شود")
            } else if (exercise.phase.program == ReliefProgram.KNEE) {
                tr("Lie side-on to the camera with your whole body in view", "به پهلو نسبت به دوربین دراز بکش تا تمام بدنت دیده شود")
            } else {
                tr("Step into view so your upper body is visible", "در کادر بایست تا بالاتنه دیده شود")
            }
            return TrackUpdate(false, false, cue)
        }
        if (exercise.trackingKind == DeskTrackingKind.LEGS_LONG) return legsLong(pose, angleTolerance)
        exercise.care?.let { return care(it, dtMs, pose, tolerance) }

        if (exercise.trackingKind == DeskTrackingKind.HOLD_RELEASE) {
            val status = exercise.guideA.evaluateStretch(pose, tolerance, seated = false)
            val aligned = status.leftArm && status.rightArm && status.torso
            val cue = when {
                aligned -> tr("Great release — breathe slowly & hold!", "کشش عالی — آرام نفس بکش و نگه دار!")
                !status.leftArm -> tr("Adjust your left arm to match the guide", "دست چپ را مثل راهنما تنظیم کن")
                !status.rightArm -> tr("Adjust your right arm to match the guide", "دست راست را مثل راهنما تنظیم کن")
                else -> tr("Keep your spine tall and shoulders relaxed", "ستون فقرات را صاف و شانه‌ها را رها نگه دار")
            }
            return TrackUpdate(false, aligned, cue, status)
        }

        val torso = pose.torsoHeight
        val scY = pose.shoulderCenter.y
        var rep = false
        var fault: SpokenFault? = null
        val cue: String

        when (exercise.trackingKind) {
            DeskTrackingKind.NERVE_GLIDE -> {
                val lh = pose.left.hand
                val rh = pose.right.hand
                if (lh == null || rh == null) {
                    return TrackUpdate(false, false, tr("Keep both hands visible in frame", "هر دو دست را داخل کادر نگه دار"))
                }
                val leftOut = (pose.left.shoulder.x - lh.x) / torso
                val rightOut = (rh.x - pose.right.shoulder.x) / torso
                val avgOut = (leftOut + rightOut) / 2f
                val handsNearShoulderLevel = abs((lh.y - scY) / torso) <= 0.65f && abs((rh.y - scY) / torso) <= 0.65f
                if (avgOut >= 0.72f && handsNearShoulderLevel) {
                    primed = true
                    cue = tr("Palms wide! Now fold fingertips gently toward shoulders", "عالی! حالا دست‌ها را آرام به سمت شانه خم کن")
                } else if (primed && avgOut <= 0.36f && cooldownMs == 0L) {
                    rep = true
                    primed = false
                    cooldownMs = REP_COOLDOWN_MS
                    cue = tr("Smooth glide! Extend both arms wide again", "حرکت روان! دوباره هر دو دست را باز کن")
                } else {
                    cue = if (primed) tr("Bend elbows gently toward shoulders", "آرنج‌ها را آرام به سمت شانه خم کن")
                    else tr("Extend arms wide at shoulder height", "دست‌ها را هم‌سطح شانه کاملاً باز کن")
                }
            }

            DeskTrackingKind.SCAPULAR_SQUEEZE -> {
                val lh = pose.left.hand
                val rh = pose.right.hand
                if (lh == null || rh == null) {
                    return TrackUpdate(false, false, tr("Keep both hands visible in frame", "هر دو دست را داخل کادر نگه دار"))
                }
                val wristSpan = abs(rh.x - lh.x) / torso
                val elbowSpan = if (pose.left.elbow != null && pose.right.elbow != null) {
                    abs(pose.right.elbow.x - pose.left.elbow.x) / torso
                } else wristSpan
                if (wristSpan <= 0.75f) {
                    primed = true
                    cue = tr("Now pull elbows wide & squeeze shoulder blades!", "حالا آرنج‌ها را باز کن و کتف‌ها را به هم فشار بده!")
                } else if (primed && (wristSpan >= 1.35f || elbowSpan >= 1.25f) && cooldownMs == 0L) {
                    rep = true
                    primed = false
                    cooldownMs = REP_COOLDOWN_MS
                    cue = tr("Great squeeze! Reach forward and repeat", "فشار عالی کتف! دوباره به جلو بکش و تکرار کن")
                } else {
                    cue = if (primed) tr("Open arms wider to squeeze mid-back", "دست‌ها را بیشتر باز کن تا کتف‌ها جمع شوند")
                    else tr("Bring hands forward in front of chest", "دست‌ها را جلوی سینه به هم نزدیک کن")
                }
            }

            DeskTrackingKind.WALL_ANGELS -> {
                val lh = pose.left.hand
                val rh = pose.right.hand
                if (lh == null || rh == null) {
                    return TrackUpdate(false, false, tr("Keep both hands visible in frame", "هر دو دست را داخل کادر نگه دار"))
                }
                val avgLift = ((scY - lh.y) / torso + (scY - rh.y) / torso) / 2f
                val avgElbowLift = if (pose.left.elbow != null && pose.right.elbow != null) {
                    ((scY - pose.left.elbow.y) / torso + (scY - pose.right.elbow.y) / torso) / 2f
                } else avgLift
                if (avgElbowLift <= -0.10f || avgLift <= 0.16f) {
                    primed = true
                    cue = tr("Good W squeeze! Now glide arms tall into a Y", "عالی W! حالا دست‌ها را آرام به شکل Y بالا ببر")
                } else if (primed && avgLift >= 0.52f && cooldownMs == 0L) {
                    rep = true
                    primed = false
                    cooldownMs = REP_COOLDOWN_MS
                    cue = tr("Clean Y glide! Pull elbows back down into W", "کشش Y عالی! دوباره آرنج‌ها را به W پایین بکش")
                } else {
                    cue = if (primed) tr("Reach arms smoothly overhead into a Y", "دست‌ها را آرام به شکل Y بالای سر بکش")
                    else tr("Tuck elbows down into a W squeezing shoulder blades", "آرنج‌ها را به شکل W پایین بکش")
                }
            }

            DeskTrackingKind.SHOULDER_DROP -> {
                val lh = pose.left.hand
                val rh = pose.right.hand
                if (lh == null || rh == null) {
                    return TrackUpdate(false, false, tr("Keep both hands visible in frame", "هر دو دست را داخل کادر نگه دار"))
                }
                val avgLift = ((scY - lh.y) / torso + (scY - rh.y) / torso) / 2f
                if (avgLift >= 0.32f) {
                    primed = true
                    cue = tr("Now exhale and drop shoulders & hands long!", "حالا با بازدم شانه‌ها و دست‌ها را کاملاً پایین رها کن!")
                } else if (primed && avgLift <= -0.30f && cooldownMs == 0L) {
                    rep = true
                    primed = false
                    cooldownMs = REP_COOLDOWN_MS
                    cue = tr("Tension released! Lift gently and repeat", "گرفتگی رها شد! آرام بالا ببر و تکرار کن")
                } else {
                    cue = if (primed) tr("Lower hands all the way down by your hips", "دست‌ها را کامل تا کنار لگن پایین بیاور")
                    else tr("Lift both arms up to begin the release", "هر دو دست را بالا ببر برای شروع رهاسازی")
                }
            }

            DeskTrackingKind.THORACIC_OPEN -> {
                val lh = pose.left.hand
                val rh = pose.right.hand
                if (lh == null || rh == null) {
                    return TrackUpdate(false, false, tr("Keep both hands visible in frame", "هر دو دست را داخل کادر نگه دار"))
                }
                val leftSpan = (pose.left.shoulder.x - lh.x) / torso
                val rightSpan = (rh.x - pose.right.shoulder.x) / torso
                val side = when {
                    leftSpan >= 0.65f && rightSpan <= 0.35f -> -1
                    rightSpan >= 0.65f && leftSpan <= 0.35f -> 1
                    else -> 0
                }
                if (side != 0 && side != lastSide && cooldownMs == 0L) {
                    rep = true
                    lastSide = side
                    cooldownMs = REP_COOLDOWN_MS
                    cue = if (side < 0) tr("Great open! Now sweep right arm wide", "بازشدگی عالی! حالا دست راست را باز کن")
                    else tr("Great open! Now sweep left arm wide", "بازشدگی عالی! حالا دست چپ را باز کن")
                } else {
                    cue = tr("Sweep one arm wide out to the side, alternating left & right", "یکی‌درمیان دست چپ و راست را کاملاً به کنار باز کن")
                }
            }

            DeskTrackingKind.SQUAT_ACTIVATE -> {
                val level = squat.update(dtMs, pose)
                if (level == SquatMeter.Level.RELEARNED) primed = false
                if (level == SquatMeter.Level.LOW) {
                    primed = true
                    cue = tr("Good squat! Stand tall to wake up glutes", "اسکات عالی! حالا صاف بایست")
                } else if (primed && level == SquatMeter.Level.STANDING && cooldownMs == 0L) {
                    rep = true
                    primed = false
                    cooldownMs = REP_COOLDOWN_MS
                    cue = tr("Nice! Lower into another slow chair squat", "عالی! یک اسکات آرام دیگر انجام بده")
                } else {
                    cue = if (primed) tr("Stand tall to complete the rep", "صاف بایست تا حرکت ثبت شود")
                    else tr("Sit hips back smoothly like into a chair", "لگن را آرام مثل نشستن روی صندلی عقب ببر")
                }
            }

            DeskTrackingKind.HIP_MARCH -> {
                val lk = pose.leftLeg?.knee?.let { (it.y - pose.leftLeg.hip.y) / torso }
                val rk = pose.rightLeg?.knee?.let { (it.y - pose.rightLeg.hip.y) / torso }
                if (lk == null || rk == null) {
                    return TrackUpdate(false, false, tr("Step back slightly so hips & knees are visible", "کمی عقب برو تا لگن و زانوها دیده شوند"))
                }
                val diff = rk - lk
                val side = when {
                    (lk <= 0.58f || diff >= 0.24f) && lk < rk -> -1
                    (rk <= 0.58f || -diff >= 0.24f) && rk < lk -> 1
                    else -> 0
                }
                if (side != 0 && side != lastSide && cooldownMs == 0L) {
                    rep = true
                    lastSide = side
                    cooldownMs = REP_COOLDOWN_MS
                    cue = if (side < 0) tr("Smooth! Lift right knee next", "عالی! حالا زانوی راست را بالا بیاور")
                    else tr("Smooth! Lift left knee next", "عالی! حالا زانوی چپ را بالا بیاور")
                } else {
                    cue = tr("Lift alternating knees smoothly with a tall spine", "با کمر صاف زانوها را آرام یکی‌درمیان بالا بیاور")
                }
            }

            DeskTrackingKind.FINGER_FOLD, DeskTrackingKind.FINGER_CURL -> {
                if (!fingersTracked) {
                    return TrackUpdate(false, false, trackFingers)
                }
                // A fist folds at the knuckles; a hook from flat leaves them straight, so the whole finger is read.
                val fold = exercise.trackingKind == DeskTrackingKind.FINGER_FOLD
                val measure = if (fold) BodyAngle::knuckleBend else BodyAngle::fingerCurl
                val bends = listOfNotNull(pose.left.fingers?.world, pose.right.fingers?.world).mapNotNull { measure(it) }
                if (bends.isEmpty()) {
                    return TrackUpdate(false, false, tr("Raise your hands so the camera sees your fingers", "دست‌ها را بالا بیاور تا دوربین انگشت‌ها را ببیند").takeIf { fold }
                        ?: tr("Tilt the camera down so it sees your hands", "دوربین را کمی پایین بگیر تا دست‌ها دیده شوند"))
                }
                // Each pose's bend, and a band around each that counts as reaching it.
                fun degrees(guide: PoseGuide) = guide.leftHand?.let { if (fold) it.knuckleDegrees else it.curlDegrees } ?: 0f
                val from = degrees(exercise.guideA)
                val to = degrees(exercise.guideB)
                val bend = bends.average().toFloat()
                val margin = abs(to - from) * repBand(tolerance)
                val nearFrom = abs(bend - from) <= margin
                val nearTo = abs(bend - to) <= margin
                if (nearFrom) {
                    primed = true
                    cue = if (fold) tr("Good hook! Now roll into a full fist", "قلاب خوب! حالا کامل مشت کن")
                    else tr("Good, flat. Now curl into the hook", "خوب است، صاف شد. حالا قلاب کن")
                } else if (primed && nearTo && cooldownMs == 0L) {
                    rep = true
                    primed = false
                    cooldownMs = REP_COOLDOWN_MS
                    cue = if (fold) tr("Nice fist! Open back into the hook", "مشت خوب! دوباره به قلاب برگرد")
                    else tr("Good hook! Press, then slide back to flat", "قلاب خوب! فشار بده، بعد دوباره صاف کن")
                } else {
                    cue = when {
                        fold && primed -> tr("Fold your knuckles into a fist", "بند انگشت‌ها را خم کن و مشت کن")
                        fold -> tr("Straighten your knuckles, fingertips curled", "بند اول را صاف کن و سر انگشت‌ها را خم نگه دار")
                        primed -> tr("Curl your fingers a little more", "انگشت‌ها را کمی بیشتر خم کن")
                        else -> tr("Slide your fingers back to flat", "انگشت‌ها را دوباره صاف کن")
                    }
                }
            }

            DeskTrackingKind.HANDS_MEET -> {
                val lh = pose.left.hand
                val rh = pose.right.hand
                if (lh == null || rh == null) {
                    return TrackUpdate(false, false, tr("Keep both hands visible in frame", "هر دو دست را داخل کادر نگه دار"))
                }
                // How far apart the wrists are in each pose, in torso lengths, and the band to cross toward each.
                val apart = abs(exercise.guideA.rightArm.end.x - exercise.guideA.leftArm.end.x)
                val together = abs(exercise.guideB.rightArm.end.x - exercise.guideB.leftArm.end.x)
                val gap = hypot(rh.x - lh.x, rh.y - lh.y) / torso
                val margin = (apart - together) * repBand(tolerance)
                if (gap >= apart - margin) {
                    primed = true
                    cue = tr("Fingers wide! Now lace them together", "انگشت‌ها باز! حالا آن‌ها را در هم قفل کن")
                } else if (primed && gap <= together + margin && cooldownMs == 0L) {
                    rep = true
                    primed = false
                    cooldownMs = REP_COOLDOWN_MS
                    cue = tr("Clasped! Open and spread them again", "قفل شد! دوباره باز کن و انگشت‌ها را از هم دور کن")
                } else {
                    cue = if (primed) tr("Bring your hands together at your chest", "دست‌ها را جلوی سینه به هم برسان")
                    else tr("Open your hands in front of your chest, fingers wide", "دست‌ها را جلوی سینه از هم باز کن، انگشت‌ها کاملاً باز")
                }
            }

            DeskTrackingKind.FINGER_PINCH, DeskTrackingKind.HAND_RISE, DeskTrackingKind.HAND_SWING -> {
                if (!fingersTracked) return TrackUpdate(false, false, trackFingers)
                val value = HandMeasures.of(exercise, pose)
                    ?: return TrackUpdate(false, false, tr("Raise your hands so the camera sees your fingers", "دست‌ها را بالا بیاور تا دوربین انگشت‌ها را ببیند"))
                val from = HandMeasures.shown(exercise, exercise.guideA)
                val to = HandMeasures.shown(exercise, exercise.guideB)
                val progress = (value - from) / (to - from)
                val band = repBand(tolerance)
                if (progress <= band) {
                    primed = true
                } else if (primed && progress >= 1f - band && cooldownMs == 0L) {
                    rep = true
                    primed = false
                    cooldownMs = REP_COOLDOWN_MS
                }
                cue = exercise.cue
            }

            DeskTrackingKind.LEG_RAISE, DeskTrackingKind.KNEE_STRAIGHTEN, DeskTrackingKind.HIP_LIFT -> {
                val kind = exercise.trackingKind
                val measure: (MotionPose) -> Float? = when (kind) {
                    DeskTrackingKind.LEG_RAISE -> KneeMeasures::legLift
                    DeskTrackingKind.KNEE_STRAIGHTEN -> KneeMeasures::bentKnee
                    else -> KneeMeasures::hipLine
                }
                val value = measure(pose)
                    ?: return TrackUpdate(false, false, tr("Keep your hips, knees and ankles in view", "لگن، زانوها و مچ پاها را در کادر نگه دار"))
                // Where the move starts and ends, measured on the demo's two poses the same way as on the body.
                val from = measure(exercise.guideA.asMotionPose()) ?: 0f
                val to = measure(exercise.guideB.asMotionPose()) ?: 0f
                val progress = if (to == from) 0f else (value - from) / (to - from)
                val band = repBand(tolerance)
                val kneeStraight = kind != DeskTrackingKind.LEG_RAISE ||
                    (KneeMeasures.liftedKnee(pose) ?: 0f) >= CommonTargets.STRAIGHT - angleTolerance
                val cues = KneeCues.of(kind)
                if (progress <= band) {
                    primed = true
                    cue = cues.start
                } else if (primed && progress >= 1f - band && !kneeStraight) {
                    cue = tr("Keep the knee straight as you lift", "هنگام بالا بردن، زانو را صاف نگه دار")
                    fault = SpokenFault("leg_straight")
                } else if (primed && progress >= 1f - band && cooldownMs == 0L) {
                    rep = true
                    primed = false
                    cooldownMs = REP_COOLDOWN_MS
                    cue = cues.done
                } else {
                    cue = if (primed) cues.further else cues.back
                }
            }

            DeskTrackingKind.LEGS_LONG, DeskTrackingKind.HOLD_RELEASE -> {
                cue = tr("Hold steady", "ثابت نگه دار")
            }

            DeskTrackingKind.FOLLOW, DeskTrackingKind.CARE_HOLD, DeskTrackingKind.CARE_REPS, DeskTrackingKind.CARE_TURNS -> cue = exercise.cue
        }
        return TrackUpdate(rep, false, cue, repSide = if (rep) lastSide else 0, fault = fault)
    }

    /** A move of the care sessions, read by its [check] and compared with the demonstration's own two poses. */
    private fun care(check: CareCheck, dtMs: Long, pose: MotionPose, tolerance: Float): TrackUpdate {
        val body = if (check == CareCheck.HEELS_RISE) heels.update(dtMs, pose) else check.of(pose)
        val value = body ?: return TrackUpdate(false, false, tr("Keep your whole body in the picture", "تمام بدنت را در تصویر نگه دار"))
        val from = check.shown(exercise.guideA)
        val to = check.shown(exercise.guideB)
        val band = repBand(tolerance)
        if (exercise.trackingKind == DeskTrackingKind.CARE_HOLD) {
            val held = check.holds(value, to, band)
            return TrackUpdate(false, held, if (held) tr("Good. Breathe and hold", "خوب است. نفس بکش و نگه دار") else exercise.cue)
        }
        val progress = if (to == from) 0f else (value - from) / (to - from)
        var rep = false
        if (exercise.trackingKind == DeskTrackingKind.CARE_TURNS) {
            val side = if (progress <= band) -1 else if (progress >= 1f - band) 1 else 0
            if (side != 0 && side != lastSide && cooldownMs == 0L) {
                // The first leg up starts the count.
                rep = true
                lastSide = side
            }
        } else if (progress <= band) {
            primed = true
        } else if (primed && progress >= 1f - band && cooldownMs == 0L) {
            rep = true
            primed = false
        }
        if (rep) cooldownMs = REP_COOLDOWN_MS
        return TrackUpdate(rep, false, exercise.cue)
    }

    /** The quad set: held while both legs lie straight along the floor. */
    private fun legsLong(pose: MotionPose, angleTolerance: Float): TrackUpdate {
        val knee = KneeMeasures.bentKnee(pose)
        val lift = KneeMeasures.legLift(pose)
        if (knee == null || lift == null) {
            return TrackUpdate(false, false, tr("Keep your hips, knees and ankles in view", "لگن، زانوها و مچ پاها را در کادر نگه دار"))
        }
        val straight = knee >= CommonTargets.STRAIGHT - angleTolerance
        val down = lift <= (KneeMeasures.legLift(exercise.guideA.asMotionPose()) ?: 0f) + angleTolerance
        val aligned = straight && down
        val cue = when {
            aligned -> tr("Tighten your thigh and press the knee down — hold!", "ران را سفت کن و زانو را به زمین فشار بده — نگه دار!")
            !down -> tr("Rest both legs on the floor", "هر دو پا را روی زمین بگذار")
            else -> tr("Straighten both knees along the floor", "هر دو زانو را روی زمین صاف کن")
        }
        return TrackUpdate(false, aligned, cue, LimbMatchStatus(true, true, aligned, aligned, true))
    }

    private companion object {
        /** Shown when a move is counted on the fingers but finger tracking is off. */
        val trackFingers: String
            get() = tr("Turn on Track fingers in Settings to count this move", "برای شمردن این حرکت، «ردیابی انگشت‌ها» را در تنظیمات روشن کن")

        const val REP_COOLDOWN_MS = 280L

        /**
         * The share of the gap between an exercise's two poses that counts as reaching either one: wider as the
         * match tolerance loosens, and under half so the two bands never meet.
         */
        fun repBand(tolerance: Float) = (0.25f + tolerance / 2f).coerceIn(0.25f, 0.45f)
    }
}

internal data class ScheduledDeskStep(
    val index: Int,
    val exercise: DeskExercise,
    val workMs: Long,
    /** The pause before the move: a short get-ready, or with [breathingBreak] a rest that closes a body area. */
    val restMs: Long,
    val breathingBreak: Boolean = false,
) {
    val totalMs: Long get() = workMs + restMs
}

internal object DeskReliefPlanner {
    /** Compact 10-step sequence covering all 4 desk-relief problem zones for a 5-minute break. */
    private val quickBreakSequence = listOf(
        DeskExercise.MEDIAN_NERVE_GLIDE,
        DeskExercise.HOOK_FIST_GLIDE,
        DeskExercise.WRIST_PRAYER_PRESS,
        DeskExercise.SPREAD_AND_CLASP,
        DeskExercise.SHOULDER_BLADE_DROP,
        DeskExercise.UPPER_TRAP_RELEASE_RIGHT,
        DeskExercise.DOORWAY_CHEST_OPENER,
        DeskExercise.SCAPULAR_ROWS,
        DeskExercise.DESK_CHAIR_SQUATS,
        DeskExercise.POSTURE_BREATH_RESET,
    )

    /** The complete ergonomic curriculum for 10+ minute relief sessions: every move that is done standing. */
    private val fullCurriculum = DeskExercise.entries
        .filter { it.phase.program == ReliefProgram.DESK && it != DeskExercise.TABLE_HOOK_PRESS }

    /** Extra activation & mobility loop for 15-20 minute deep rehab sessions. */
    private val deepLoop = listOf(
        DeskExercise.MEDIAN_NERVE_GLIDE,
        DeskExercise.SCAPULAR_ROWS,
        DeskExercise.WALL_ANGELS,
        DeskExercise.THORACIC_OPEN_BOOK,
        DeskExercise.DESK_CHAIR_SQUATS,
        DeskExercise.DOORWAY_CHEST_OPENER,
    )

    /**
     * One knee-care set, ordered so the body moves from sitting to lying on the back to lying on each side: quad set,
     * leg raises, short arc quads, bridge, side-lying lifts.
     */
    private val kneeSet = listOf(
        DeskExercise.QUAD_SET,
        DeskExercise.STRAIGHT_LEG_RAISE_RIGHT,
        DeskExercise.STRAIGHT_LEG_RAISE_LEFT,
        DeskExercise.SHORT_ARC_QUAD_RIGHT,
        DeskExercise.SHORT_ARC_QUAD_LEFT,
        DeskExercise.BRIDGE,
        DeskExercise.SIDE_LYING_ABDUCTION_RIGHT,
        DeskExercise.SIDE_LYING_ABDUCTION_LEFT,
    )

    /** Longer knee sessions add the harder single-leg bridges after the bridge. */
    private val kneeFull = kneeSet.flatMap {
        if (it == DeskExercise.BRIDGE) listOf(it, DeskExercise.SINGLE_LEG_BRIDGE_RIGHT, DeskExercise.SINGLE_LEG_BRIDGE_LEFT) else listOf(it)
    }

    /** The hand routine, easiest first: warm the joints, glide the tendons, stretch, strengthen, and let go. */
    val handSet = listOf(
        DeskExercise.SPIDER_FINGER_PRESS,
        DeskExercise.HOOK_FIST_GLIDE,
        DeskExercise.TABLE_HOOK_PRESS,
        DeskExercise.HOOK_GRIP_PULL,
        DeskExercise.SPREAD_AND_CLASP,
    )

    /** For hands that hold scissors, clippers and brushes all day: the wrists every way they turn, the pinch, then the arms. */
    val barberSet = listOf(
        DeskExercise.WRIST_CIRCLES,
        DeskExercise.HAND_ROCK,
        DeskExercise.HAND_SWAY,
        DeskExercise.FINGER_PLUCK,
        DeskExercise.CHAIR_GLIDE,
    )

    /** For a bulging disc in the neck: free the nerves, open the upper back, and then train the deep neck muscles. */
    private val neckSet = listOf(
        DeskExercise.NERVE_FLOSS_LEFT,
        DeskExercise.NERVE_FLOSS_RIGHT,
        DeskExercise.BACK_ANGELS,
        DeskExercise.MID_BACK_ROLL,
        DeskExercise.CHIN_TUCK_HOLD,
    )

    /** For a bulging disc in the lower back, each step opening it a little further than the one before. */
    private val discPresses = listOf(
        DeskExercise.PRONE_PILLOW,
        DeskExercise.PRONE_REST,
        DeskExercise.PRONE_ELBOWS,
        DeskExercise.HALF_PRESS_UP,
        DeskExercise.FULL_PRESS_UP,
    )

    /** For varicose veins: seated, then standing, then lying with the legs up. */
    private val veinSet = listOf(
        DeskExercise.ANKLE_PUMP_RIGHT,
        DeskExercise.ANKLE_PUMP_LEFT,
        DeskExercise.ANKLE_CIRCLE_RIGHT,
        DeskExercise.ANKLE_CIRCLE_LEFT,
        DeskExercise.SEATED_MARCH,
        DeskExercise.CALF_RAISE,
        DeskExercise.WALL_SIT,
        DeskExercise.LYING_LEG_RAISE_RIGHT,
        DeskExercise.LYING_LEG_RAISE_LEFT,
        DeskExercise.BICYCLE_LEGS,
    )

    /** From head to toe for a stiff body: lying down, then kneeling, then sitting up. */
    private val stretchSet = listOf(
        DeskExercise.LYING_TWIST_RIGHT,
        DeskExercise.LYING_TWIST_LEFT,
        DeskExercise.LYING_HAMSTRING_RIGHT,
        DeskExercise.LYING_HAMSTRING_LEFT,
        DeskExercise.FIGURE_FOUR_RIGHT,
        DeskExercise.FIGURE_FOUR_LEFT,
        DeskExercise.KNEELING_LUNGE_RIGHT,
        DeskExercise.KNEELING_HAMSTRING_LEFT,
        DeskExercise.KNEELING_LUNGE_LEFT,
        DeskExercise.KNEELING_HAMSTRING_RIGHT,
        DeskExercise.SEATED_TURN_LEFT,
        DeskExercise.SEATED_TURN_RIGHT,
        DeskExercise.CHILDS_POSE,
        DeskExercise.CHEST_OPENER,
        DeskExercise.NECK_PULL_RIGHT,
        DeskExercise.NECK_PULL_LEFT,
    )

    /** 20-minute advanced full-body vinyasa flow: warm-up, standing balance, side planks & twists, arm balances, backbends & savasana. */
    private val advancedYogaSet = listOf(
        DeskExercise.ADV_CHILDS_POSE,
        DeskExercise.KNEELING_SIDE_SWEEP,
        DeskExercise.CAT_COW_FLOW,
        DeskExercise.DOWN_DOG_PLANK,
        DeskExercise.HIGH_LUNGE_OPEN_RIGHT,
        DeskExercise.STANDING_LEG_EXT_RIGHT,
        DeskExercise.WARRIOR_THREE_RIGHT,
        DeskExercise.HIGH_LUNGE_OPEN_LEFT,
        DeskExercise.STANDING_LEG_EXT_LEFT,
        DeskExercise.WARRIOR_THREE_LEFT,
        DeskExercise.SIDE_PLANK_LIFT_RIGHT,
        DeskExercise.REVOLVED_HALF_MOON_RIGHT,
        DeskExercise.SKANDASANA_RIGHT,
        DeskExercise.SIDE_PLANK_LIFT_LEFT,
        DeskExercise.REVOLVED_HALF_MOON_LEFT,
        DeskExercise.SKANDASANA_LEFT,
        DeskExercise.FALLEN_STAR_RIGHT,
        DeskExercise.TWISTED_PIGEON_RIGHT,
        DeskExercise.FLYING_SPLITS_RIGHT,
        DeskExercise.FALLEN_STAR_LEFT,
        DeskExercise.TWISTED_PIGEON_LEFT,
        DeskExercise.FLYING_SPLITS_LEFT,
        DeskExercise.COBRA_FLOW,
        DeskExercise.LOCUST_BOW,
        DeskExercise.EXTENDED_PUPPY,
        DeskExercise.DOLPHIN_INVERSION,
        DeskExercise.SAVASANA_REST,
    )

    /** The moves of a care session in order: its whole rounds, with what opens and closes them only once. */
    fun careMoves(program: ReliefProgram, settings: AppSettings): List<DeskExercise> {
        fun rounds(count: Int, moves: List<DeskExercise>) = List(count.coerceAtLeast(1)) { moves }.flatten()
        return when (program) {
            ReliefProgram.NECK -> rounds(settings.neckCareRounds, neckSet)
            ReliefProgram.DISC -> {
                val release = when (settings.discRelease) {
                    DiscRelease.BED -> DeskExercise.BED_RELEASE
                    DiscRelease.CHAIRS -> DeskExercise.CHAIR_RELEASE
                    DiscRelease.BAR -> DeskExercise.BAR_HANG
                }
                val shift = when (settings.discLean) {
                    DiscLean.NONE -> null
                    DiscLean.LEFT -> DeskExercise.SIDE_SHIFT_LEFT
                    DiscLean.RIGHT -> DeskExercise.SIDE_SHIFT_RIGHT
                }
                rounds(settings.discCareRounds, listOfNotNull(release, shift) + discPresses)
            }
            ReliefProgram.VEINS -> rounds(settings.veinCareRounds, veinSet) + DeskExercise.LEGS_UP_WALL
            ReliefProgram.STRETCH -> rounds(settings.stretchRounds, stretchSet)
            ReliefProgram.ADVANCED_YOGA -> rounds(settings.advancedYogaRounds, advancedYogaSet)
            ReliefProgram.DESK, ReliefProgram.KNEE, ReliefProgram.HAND, ReliefProgram.BARBER -> error("$program has no rounds")
        }
    }

    /** A care session: every move for its own share of the work time, with a pause to get into it. */
    fun careSchedule(program: ReliefProgram, settings: AppSettings): List<ScheduledDeskStep> {
        val workSeconds = when (program) {
            ReliefProgram.STRETCH -> settings.stretchHoldSeconds
            ReliefProgram.ADVANCED_YOGA -> settings.advancedYogaHoldSeconds
            else -> settings.careWorkSeconds
        }
        val restSeconds = when (program) {
            ReliefProgram.STRETCH -> settings.stretchReadySeconds
            ReliefProgram.ADVANCED_YOGA -> settings.advancedYogaReadySeconds
            else -> settings.careRestSeconds
        }
        return careMoves(program, settings).mapIndexed { i, ex ->
            ScheduledDeskStep(
                index = i,
                exercise = ex,
                workMs = scaledWorkMs(ex, workSeconds * SECOND_MS),
                restMs = if (i == 0) 0L else restSeconds * SECOND_MS,
            )
        }
    }

    /** How long a care session is, for the menu; explaining a move the first time takes longer. */
    fun careMinutes(program: ReliefProgram, settings: AppSettings): Int = wholeMinutes(careSchedule(program, settings).sumOf { it.totalMs })

    /** A hand routine: each of its [moves] once for [workSeconds], after the [introMs] the coach takes to explain it. */
    fun handSchedule(moves: List<DeskExercise>, workSeconds: Int, introMs: (index: Int, DeskExercise) -> Long): List<ScheduledDeskStep> =
        moves.mapIndexed { i, ex -> ScheduledDeskStep(i, ex, workSeconds * SECOND_MS, introMs(i, ex)) }

    fun buildSchedule(duration: DeskReliefDuration, workSeconds: Int, readySeconds: Int, breakSeconds: Int): List<ScheduledDeskStep> =
        buildSchedule(duration.minutes * 60, workSeconds, readySeconds, breakSeconds = breakSeconds)

    fun buildSchedule(duration: KneeCareDuration, workSeconds: Int, restSeconds: Int): List<ScheduledDeskStep> =
        buildSchedule(duration.minutes * 60, workSeconds, restSeconds, ReliefProgram.KNEE)

    /**
     * Fills [totalSeconds] with moves of about [workSeconds] each. [restSeconds] is the pause to get into each next move.
     * With [breakSeconds] above zero, the pause that starts a new body area is a breathing break of that length instead,
     * so the moves of one area flow back to back and the rest comes after the group, as follow-along routines do.
     */
    fun buildSchedule(
        totalSeconds: Int,
        workSeconds: Int,
        restSeconds: Int,
        program: ReliefProgram = ReliefProgram.DESK,
        breakSeconds: Int = 0,
    ): List<ScheduledDeskStep> {
        val safeWork = workSeconds.coerceIn(MIN_WORK_SECONDS, MAX_WORK_SECONDS)
        val totalMs = totalSeconds.coerceAtLeast(safeWork) * 1000L
        val workMs = safeWork * 1000L
        val restMs = restSeconds.coerceIn(MIN_REST_SECONDS, MAX_REST_SECONDS) * 1000L
        val breakMs = if (breakSeconds <= 0) 0L else breakSeconds.coerceIn(MIN_BREAK_SECONDS, MAX_BREAK_SECONDS) * 1000L

        // Each move with the section it belongs to: its body area, or for an extra round, that round. A quick break runs
        // as one round without breathing breaks: it is short enough to keep moving, and it ends on the breathing reset.
        val quick = program == ReliefProgram.DESK && totalSeconds <= QUICK_BREAK_SECONDS
        val sequence = mutableListOf<Pair<DeskExercise, Int>>()
        sequence += when (program) {
            ReliefProgram.DESK -> if (quick) quickBreakSequence else fullCurriculum
            ReliefProgram.KNEE -> if (totalSeconds <= 600) kneeSet else kneeFull
            ReliefProgram.HAND, ReliefProgram.BARBER -> error("handSchedule plans the hand routines")
            ReliefProgram.NECK, ReliefProgram.DISC, ReliefProgram.VEINS, ReliefProgram.STRETCH, ReliefProgram.ADVANCED_YOGA -> error("careSchedule plans the care sessions")
        }.map { it to if (quick) 0 else it.phase.ordinal }

        fun steps(): List<ScheduledDeskStep> = sequence.mapIndexed { idx, (ex, section) ->
            val breathe = idx > 0 && breakMs > 0L && section != sequence[idx - 1].second
            ScheduledDeskStep(
                index = idx,
                exercise = ex,
                workMs = scaledWorkMs(ex, workMs),
                restMs = when {
                    idx == 0 -> 0L
                    breathe -> breakMs
                    else -> restMs
                },
                breathingBreak = breathe,
            )
        }

        // Longer desk sessions add rounds of posture & wrist moves before the final reset; knee sessions start another
        // set of the same moves, as the routine's "up to three sets" asks.
        var loopIdx = 0
        while (sequence.size < MAX_MOVES) {
            when (program) {
                ReliefProgram.DESK -> sequence.add(
                    (sequence.size - 1).coerceAtLeast(0),
                    deepLoop[loopIdx % deepLoop.size] to EXTRA_ROUND_SECTION + loopIdx / deepLoop.size,
                )
                else -> kneeSet[loopIdx % kneeSet.size].let { sequence.add(it to it.phase.ordinal) }
            }
            if (steps().sumOf { it.totalMs } > totalMs + FILL_SLACK_MS) {
                sequence.removeAt(if (program == ReliefProgram.DESK) (sequence.size - 2).coerceAtLeast(0) else sequence.lastIndex)
                break
            }
            loopIdx++
        }

        val steps = steps().toMutableList()
        reconcileTotalDuration(steps, totalMs, restMs)
        return steps
    }

    private fun scaledWorkMs(ex: DeskExercise, baseWorkMs: Long): Long =
        ((baseWorkMs * ex.workScale) / 1000f).roundToLong().coerceAtLeast(MIN_WORK_SECONDS.toLong()) * 1000L

    /**
     * Stretches or trims the plan to exactly [totalMs]. Extra time goes to the moves. Missing time comes first off moves
     * longer than a comfortable length, then off the breathing breaks, and only then off moves and pauses down to their
     * shortest, so the moves keep enough time to settle into.
     */
    private fun reconcileTotalDuration(steps: MutableList<ScheduledDeskStep>, totalMs: Long, restMs: Long) {
        if (steps.isEmpty()) return
        var extra = totalMs - steps.sumOf { it.totalMs }
        while (extra > 0L) {
            for (i in steps.indices.reversed()) {
                if (extra <= 0L) break
                val add = minOf(SECOND_MS, extra)
                steps[i] = steps[i].copy(workMs = steps[i].workMs + add)
                extra -= add
            }
        }
        var excess = -extra
        excess = shave(steps, excess, COMFORT_WORK_MS, { it.workMs }) { s, v -> s.copy(workMs = v) }
        excess = shave(steps, excess, restMs, { if (it.breathingBreak) it.restMs else 0L }) { s, v ->
            s.copy(restMs = v, breathingBreak = v > restMs)
        }
        excess = shave(steps, excess, MIN_WORK_SECONDS * SECOND_MS, { it.workMs }) { s, v -> s.copy(workMs = v) }
        shave(steps, excess, MIN_REST_SECONDS * SECOND_MS, { if (it.index == 0) 0L else it.restMs }) { s, v -> s.copy(restMs = v) }
    }

    /** Takes [excessMs] off the steps a second at a time, last step first, never taking [read] below [floorMs]. */
    private fun shave(
        steps: MutableList<ScheduledDeskStep>,
        excessMs: Long,
        floorMs: Long,
        read: (ScheduledDeskStep) -> Long,
        write: (ScheduledDeskStep, Long) -> ScheduledDeskStep,
    ): Long {
        var left = excessMs
        while (left > 0L) {
            var took = false
            for (i in steps.indices.reversed()) {
                if (left <= 0L) break
                val value = read(steps[i])
                if (value <= floorMs) continue
                val cut = minOf(SECOND_MS, left, value - floorMs)
                steps[i] = write(steps[i], value - cut)
                left -= cut
                took = true
            }
            if (!took) break
        }
        return left
    }

    private const val SECOND_MS = 1000L
    private const val MIN_WORK_SECONDS = 15
    private const val MAX_WORK_SECONDS = 60
    private const val MIN_REST_SECONDS = 3
    private const val MAX_REST_SECONDS = 25
    private const val MIN_BREAK_SECONDS = 5
    private const val MAX_BREAK_SECONDS = 30

    /** Moves are trimmed to this before the breathing breaks are touched, when a session runs long. */
    private const val COMFORT_WORK_MS = 20_000L

    /** How far over the chosen length an added move may take the plan before the moves are trimmed to fit. */
    private const val FILL_SLACK_MS = 15_000L
    private const val MAX_MOVES = 40

    /** Sessions up to this long are the quick break. */
    private const val QUICK_BREAK_SECONDS = 360

    /** Section numbers for extra rounds start here, clear of the body areas' own. */
    private const val EXTRA_ROUND_SECTION = 100
}

/**
 * Body measures for the knee-care floor moves. Each reads both legs and keeps the one doing the move, so they work
 * whichever side faces the camera and whichever leg the pose tracker calls left.
 */
internal object KneeMeasures {
    private fun legs(pose: MotionPose) = listOfNotNull(pose.leftLeg, pose.rightLeg)

    /** How far a leg's hip-to-ankle line rises above level, in degrees. */
    private fun lift(leg: Leg): Float? {
        val ankle = leg.ankle ?: return null
        val dx = abs(ankle.x - leg.hip.x)
        val dy = leg.hip.y - ankle.y
        if (hypot(dx, dy) < 1e-3f) return null
        return Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
    }

    private fun knee(leg: Leg): Float? = BodyAngle.jointAngle(leg.hip, leg.knee, leg.ankle)

    /** The higher leg's lift off the floor, in degrees: a straight leg raise or a side-lying lift. */
    fun legLift(pose: MotionPose): Float? = legs(pose).mapNotNull(::lift).maxOrNull()

    /** The knee angle of the higher leg. */
    fun liftedKnee(pose: MotionPose): Float? = legs(pose).filter { lift(it) != null }.maxByOrNull { lift(it)!! }?.let(::knee)

    /** The more bent knee's angle, 180 when both are straight: a short arc quad straightening one knee. */
    fun bentKnee(pose: MotionPose): Float? = legs(pose).mapNotNull(::knee).minOrNull()

    /** The straighter shoulder-hip-knee angle, 180 when a bridge lines them up. */
    fun hipLine(pose: MotionPose): Float? = legs(pose).mapNotNull { BodyAngle.jointAngle(pose.shoulderCenter, it.hip, it.knee) }.maxOrNull()
}

/**
 * Measures of the hands for moves done with the arms reaching at the camera, where the picture hides the forearm. They
 * are read from the hand model's own points, whose axes line up with the picture's.
 */
internal object HandMeasures {
    /** What [exercise] is counted by, in degrees, or null when no hand is seen well enough. */
    fun of(exercise: DeskExercise, pose: MotionPose): Float? {
        val arms = listOf(pose.left, pose.right).filter { it.fingers != null }
        // Of a hand at work and a hand at rest, the higher one is working.
        val working = if (exercise == DeskExercise.CHAIR_GLIDE) listOfNotNull(arms.minByOrNull { it.fingers!!.points[HandLandmarks.WRIST].y }) else arms
        val middle = pose.shoulderCenter.x
        val degrees = working.mapNotNull { arm ->
            val hand = arm.fingers!!
            when (exercise.trackingKind) {
                DeskTrackingKind.FINGER_PINCH -> BodyAngle.fingerCurl(hand.world)
                DeskTrackingKind.HAND_RISE -> rise(hand.world)
                else -> inward(hand, if (arm.shoulder.x < middle) 1f else -1f)
            }
        }
        return if (degrees.isEmpty()) null else degrees.average().toFloat()
    }

    /** The same measure as [guide]'s working hand, the screen-left one, shows it with its forearm level. */
    fun shown(exercise: DeskExercise, guide: PoseGuide): Float {
        val hand = guide.leftHand ?: return 0f
        if (exercise.trackingKind == DeskTrackingKind.FINGER_PINCH) return hand.curlDegrees
        // Forward along the arm, leaning to the thumb side, then bent toward the back of the hand.
        val palm = (hand.palm ?: GuideHand.DOWN).normalized()
        val forward = GuideHand.FRONT
        val thumb = forward.cross(palm)
        val tilt = Math.toRadians(hand.tilt.toDouble())
        val bend = Math.toRadians(hand.bend.toDouble())
        val way = (forward * cos(tilt).toFloat() + thumb * sin(tilt).toFloat()) * cos(bend).toFloat() - palm * sin(bend).toFloat()
        return angle(if (exercise.trackingKind == DeskTrackingKind.HAND_RISE) way.y else way.x)
    }

    private fun angle(sine: Float) = Math.toDegrees(asin(sine.coerceIn(-1f, 1f)).toDouble()).toFloat()

    /** Wrist to middle knuckle: its part along x and along y (down), as shares of its length. */
    private fun way(world: List<HandPoint3>): Pair<Float, Float>? {
        val wrist = world.getOrNull(HandLandmarks.WRIST) ?: return null
        val knuckle = world.getOrNull(HandLandmarks.MIDDLE_MCP) ?: return null
        val length = Vec3(knuckle.x - wrist.x, knuckle.y - wrist.y, knuckle.z - wrist.z).length
        return if (length < 1e-4f) null else (knuckle.x - wrist.x) / length to (knuckle.y - wrist.y) / length
    }

    /** How far the hand points above level. */
    private fun rise(world: List<HandPoint3>): Float? = way(world)?.let { angle(-it.second) }

    /** How far the hand points toward the body's middle, which lies [toward] (1 right, -1 left) of it on the canvas. */
    private fun inward(hand: HandShape, toward: Float): Float? {
        val (x, _) = way(hand.world) ?: return null
        // The canvas may be a mirror image; the hand model's points never are.
        val dx = hand.points[HandLandmarks.MIDDLE_MCP].x - hand.points[HandLandmarks.WRIST].x
        return angle(abs(x) * sign(dx) * toward)
    }
}

/** What the coach says through each part of a knee-care rep. */
private class KneeCues(val start: String, val further: String, val done: String, val back: String) {
    companion object {
        fun of(kind: DeskTrackingKind): KneeCues = when (kind) {
            DeskTrackingKind.LEG_RAISE -> KneeCues(
                tr("Tighten your thigh, then lift the straight leg", "ران را سفت کن و پای صاف را بالا ببر"),
                tr("Lift the straight leg a little higher", "پای صاف را کمی بالاتر ببر"),
                tr("Good lift! Lower it slowly", "عالی! آرام پایین بیاور"),
                tr("Lower the leg all the way down", "پا را کامل پایین بیاور"),
            )
            DeskTrackingKind.KNEE_STRAIGHTEN -> KneeCues(
                tr("Now straighten the knee slowly", "حالا زانو را آرام صاف کن"),
                tr("Straighten the knee all the way", "زانو را کامل صاف کن"),
                tr("Fully straight! Lower your heel slowly", "کاملاً صاف! پاشنه را آرام پایین بیاور"),
                tr("Lower your heel back to the floor", "پاشنه را دوباره روی زمین بگذار"),
            )
            else -> KneeCues(
                tr("Squeeze your glutes and lift your hips", "باسن را سفت کن و لگن را بالا ببر"),
                tr("Lift until knees, hips and shoulders line up", "بالا ببر تا زانو، لگن و شانه در یک خط باشند"),
                tr("Strong bridge! Lower slowly", "پل محکم! آرام پایین بیا"),
                tr("Lower your hips to the floor", "لگن را روی زمین پایین بیاور"),
            )
        }
    }
}
