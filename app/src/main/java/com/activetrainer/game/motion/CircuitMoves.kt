package com.activetrainer.game.motion

import com.activetrainer.game.motion.CircuitPoses.otherSide
import com.activetrainer.i18n.tr

/** How a circuit move is scored. */
internal enum class CircuitCount {
    /** Each pass through the move's counted positions is a rep. */
    REPS,

    /** A still position, timed while the body matches it. */
    HOLD,

    /** Continuous movement too quick or too small to count rep by rep (rope skipping, pulsing): timed while it keeps moving. */
    TIMED,
}

/** One position of a move's demonstration, with the caption shown while the demonstration is nearest it. */
internal data class MoveKey(val guide: PoseGuide, val caption: Int, val holdMs: Long? = null)

/** A short step caption, in English and Persian. */
internal class Caption(private val en: String, private val fa: String) {
    val text: String get() = tr(en, fa)
}

private fun key(guide: PoseGuide, caption: Int = 0, holdMs: Long? = null) = MoveKey(guide, caption, holdMs)

private fun say(en: String, fa: String) = Caption(en, fa)

private fun peak(targets: List<AngleTarget>) = targets.map { RepCheck(it, RepMoment.PEAK) }

private val shouldersUp = listOf(
    AngleTarget(BodyAngle.LEFT_SHOULDER, 135f, AngleRule.AT_LEAST),
    AngleTarget(BodyAngle.RIGHT_SHOULDER, 135f, AngleRule.AT_LEAST),
)

/**
 * The moves of the circuit sessions. A move cycles through its [keys] in order and back to the first; reaching a key
 * in [repKeys] counts a rep. Standing moves face the camera; floor moves are seen side-on, except the side plank,
 * which faces it lying on one side.
 */
internal enum class CircuitMove(
    private val enTitle: String,
    private val faTitle: String,
    val count: CircuitCount,
    val keys: List<MoveKey>,
    private val captions: List<Caption>,
    private val enCue: String,
    private val faCue: String,
    /** How long the demonstration takes to move from one key to the next. */
    val moveMs: Long,
    /** How long the demonstration rests on each key, unless a key sets its own. */
    val holdMs: Long = DemoCycle.POSE_HOLD_MS,
    /** The keys whose arrival counts a rep. */
    val repKeys: Set<Int> = setOf(1),
    val form: ExerciseForm = ExerciseForm.NONE,
    /** A motion-capture clip the 3D figure plays instead of the keyframes, when it has one. */
    val demoClip: String? = null,
    /** The key a plain squat goes down to: such a move is counted by how far the body comes down, whatever the arms do. */
    val squatKey: Int? = null,
) {
    // ---- Full-Body Burn ----

    JUMPING_JACK(
        "Jumping Jacks", "جامپینگ جک", CircuitCount.REPS,
        listOf(key(CircuitPoses.STAND, 0), key(CircuitPoses.STAR, 1)),
        listOf(say("Feet together, arms down", "پاها جفت، دست‌ها پایین"), say("Jump out, arms overhead", "پرش به باز، دست‌ها بالای سر")),
        "Land softly and bring your arms all the way up", "نرم فرود بیا و دست‌ها را کامل بالا ببر",
        moveMs = 320L, holdMs = 120L, form = ExerciseForm(reps = peak(shouldersUp)), demoClip = "jumping-jacks",
    ),
    SQUAT_KNEE_TO_ELBOW(
        "Squat Knee to Elbow", "اسکوات و زانو به آرنج", CircuitCount.REPS,
        listOf(
            key(CircuitPoses.SQUAT_HANDS_HEAD, 0), key(CircuitPoses.SIDE_CRUNCH, 1),
            key(CircuitPoses.SQUAT_HANDS_HEAD, 0), key(CircuitPoses.SIDE_CRUNCH.mirrored(), 1),
        ),
        listOf(say("Squat, hands behind your head", "اسکوات، دست‌ها پشت سر"), say("Stand, knee up to the elbow", "بایست، زانو به آرنج")),
        "Sit back into the squat, then crunch to the side", "در اسکوات باسن را عقب ببر، بعد به پهلو جمع شو",
        moveMs = 650L, holdMs = 250L, repKeys = setOf(1, 3), form = ExerciseForm(reps = peak(CommonTargets.squatDepth)),
    ),
    BURPEE(
        "Burpees", "برپی", CircuitCount.REPS,
        listOf(key(CircuitPoses.SIDE_STAND, 0), key(CircuitPoses.CROUCH, 1), key(CircuitPoses.PLANK, 2), key(CircuitPoses.CROUCH, 3)),
        listOf(
            say("Stand tall", "صاف بایست"), say("Hands to the floor", "دست‌ها روی زمین"),
            say("Jump back to a plank", "پرش به عقب تا پلانک"), say("Jump in and stand", "پاها جلو و بایست"),
        ),
        "Keep your back flat in the plank", "در پلانک کمر را صاف نگه دار",
        moveMs = 450L, holdMs = 200L, repKeys = setOf(2),
    ),
    CROSS_KNEE_TO_ELBOW(
        "Cross Knee to Elbow", "زانو به آرنج مخالف", CircuitCount.REPS,
        listOf(
            key(CircuitPoses.STAND_HANDS_HEAD, 0), key(CircuitPoses.CROSS_CRUNCH, 1),
            key(CircuitPoses.STAND_HANDS_HEAD, 0), key(CircuitPoses.CROSS_CRUNCH.mirrored(), 1),
        ),
        listOf(say("Hands behind your head", "دست‌ها پشت سر"), say("Knee across to the other elbow", "زانو به سمت آرنج مخالف")),
        "Turn your trunk to bring the elbow to the knee", "تنه را بچرخان تا آرنج به زانو برسد",
        moveMs = 450L, holdMs = 200L, repKeys = setOf(1, 3),
    ),
    BACK_EXTENSION_PULL(
        "Back Extension Pull-Up", "اکستنشن کمر با کشش", CircuitCount.REPS,
        listOf(key(CircuitPoses.PRONE_Y, 0), key(CircuitPoses.PRONE_PULL, 1)),
        listOf(say("Face down, reach forward", "دمر، دست‌ها رو به جلو"), say("Pull your elbows to your ribs", "آرنج‌ها را به پهلو بکش")),
        "Keep your chest lifted and squeeze your shoulder blades", "سینه را بالا نگه دار و کتف‌ها را به هم فشار بده",
        moveMs = 700L,
    ),
    HIP_BRIDGE(
        "Hip Bridge", "پل باسن", CircuitCount.REPS,
        listOf(key(CircuitPoses.BRIDGE_DOWN, 0), key(CircuitPoses.BRIDGE_UP, 1)),
        listOf(say("On your back, knees bent", "به پشت، زانوها خم"), say("Lift your hips", "باسن را بالا ببر")),
        "Squeeze your glutes at the top", "در بالا باسن را سفت کن",
        moveMs = 700L,
    ),
    A_SKIP(
        "A-Skip", "ای‌اسکیپ", CircuitCount.REPS,
        listOf(key(CircuitPoses.A_SKIP, 0), key(CircuitPoses.A_SKIP.mirrored(), 1)),
        listOf(say("Drive one knee high", "یک زانو را بالا بیاور"), say("Skip to the other knee", "با جهش زانوی دیگر")),
        "Swing the opposite arm with each knee", "با هر زانو دست مخالف را جلو ببر",
        moveMs = 380L, holdMs = 160L, repKeys = setOf(0, 1),
    ),
    SQUAT_CALF_RAISE(
        "Squat & Calf Raise", "اسکوات و بالا رفتن روی پنجه", CircuitCount.REPS,
        listOf(key(CircuitPoses.SQUAT_CHEST, 0), key(CircuitPoses.CALF_RAISE_TOP, 1)),
        listOf(say("Squat down", "اسکوات پایین"), say("Stand and rise onto your toes", "بایست و روی پنجه برو")),
        "Push through your heels, then rise up tall", "از پاشنه فشار بده و بعد بلند شو",
        moveMs = 650L, holdMs = 300L, repKeys = setOf(0), form = ExerciseForm(reps = peak(CommonTargets.squatDepth)), squatKey = 0,
    ),
    SLOW_BURPEE(
        "Slow Burpees", "برپی آهسته", CircuitCount.REPS,
        listOf(
            key(CircuitPoses.SIDE_STAND, 0), key(CircuitPoses.CROUCH, 1), key(CircuitPoses.CROUCH_STEP_BACK, 2),
            key(CircuitPoses.PLANK, 2), key(CircuitPoses.CROUCH_STEP_BACK, 3), key(CircuitPoses.CROUCH, 3),
        ),
        listOf(
            say("Stand tall", "صاف بایست"), say("Hands to the floor", "دست‌ها روی زمین"),
            say("Step back one foot at a time", "پاها را یکی‌یکی عقب ببر"), say("Step in and stand", "پاها جلو و بایست"),
        ),
        "No jump: step back and in with control", "بدون پرش: با کنترل قدم به عقب و جلو",
        moveMs = 650L, holdMs = 250L, repKeys = setOf(3),
    ),
    FRONT_KICK_TOE_TOUCH(
        "Front Kick Toe Touch", "ضربه جلو و لمس پنجه", CircuitCount.REPS,
        listOf(key(CircuitPoses.FRONT_KICK, 0), key(CircuitPoses.FRONT_KICK.mirrored(), 1)),
        listOf(say("Kick up, reach for the toes", "پا را بالا بیاور و پنجه را لمس کن"), say("Switch legs", "پای دیگر")),
        "Keep the kicking leg straight and reach with the opposite hand", "پای ضربه را صاف نگه دار و با دست مخالف پنجه را لمس کن",
        moveMs = 500L, holdMs = 200L, repKeys = setOf(0, 1),
    ),
    HEEL_TOUCH_CRUNCH(
        "Heel Touch Crunch", "کرانچ لمس پاشنه", CircuitCount.TIMED,
        listOf(key(CircuitPoses.HEEL_TOUCH, 0), key(CircuitPoses.HEEL_TOUCH.otherSide(), 1)),
        listOf(say("Shoulders up, reach for one heel", "شانه‌ها بالا، دست به پاشنه"), say("Then the other heel", "و بعد پاشنه دیگر")),
        "Keep your shoulders off the floor the whole time", "شانه‌ها را تمام مدت از زمین بالا نگه دار",
        moveMs = 420L, holdMs = 160L, repKeys = setOf(0, 1),
    ),
    JUMP_ROPE(
        "Jump Rope", "طناب‌زنی", CircuitCount.TIMED,
        listOf(key(CircuitPoses.ROPE_DOWN, 0), key(CircuitPoses.ROPE_UP, 0)),
        listOf(say("Small hops, turn the rope with your wrists", "پرش‌های کوتاه، طناب را با مچ بچرخان")),
        "Stay light on the balls of your feet", "سبک روی پنجه‌ها بمان",
        moveMs = 220L, holdMs = 80L, repKeys = setOf(1),
    ),
    REVERSE_LUNGE_TOE_TOUCH(
        "Reverse Lunge Toe Touch", "لانج معکوس و لمس پنجه", CircuitCount.REPS,
        listOf(
            key(CircuitPoses.STAND, 0), key(CircuitPoses.LUNGE_TOE_TOUCH, 1),
            key(CircuitPoses.STAND, 0), key(CircuitPoses.LUNGE_TOE_TOUCH.mirrored(), 1),
        ),
        listOf(say("Stand tall", "صاف بایست"), say("Step back and reach for your toes", "یک قدم عقب و دست به پنجه")),
        "Bend the front knee over your foot", "زانوی جلو را روی پا خم کن",
        moveMs = 650L, holdMs = 250L, repKeys = setOf(1, 3),
    ),
    ARM_WALK(
        "Arm Walk", "راه رفتن با دست", CircuitCount.REPS,
        listOf(key(CircuitPoses.SIDE_STAND, 0), key(CircuitPoses.FOLD, 1), key(CircuitPoses.PLANK, 2), key(CircuitPoses.FOLD, 3)),
        listOf(
            say("Stand tall", "صاف بایست"), say("Fold, hands to the floor", "خم شو، دست‌ها روی زمین"),
            say("Walk your hands out to a plank", "با دست‌ها تا پلانک جلو برو"), say("Walk back and stand", "برگرد و بایست"),
        ),
        "Keep your legs as straight as you can", "پاها را تا جای ممکن صاف نگه دار",
        moveMs = 1400L, holdMs = 300L, repKeys = setOf(2),
    ),
    STANDING_KNEE_TO_ELBOW(
        "Standing Knee to Elbow", "زانو به آرنج ایستاده", CircuitCount.REPS,
        listOf(
            key(CircuitPoses.STAND_HANDS_HEAD, 0), key(CircuitPoses.SIDE_CRUNCH, 1),
            key(CircuitPoses.STAND_HANDS_HEAD, 0), key(CircuitPoses.SIDE_CRUNCH.mirrored(), 1),
        ),
        listOf(say("Hands behind your head", "دست‌ها پشت سر"), say("Knee up to the elbow on the same side", "زانو به آرنج همان سمت")),
        "Crunch your side to bring the elbow down", "پهلو را جمع کن تا آرنج پایین بیاید",
        moveMs = 450L, holdMs = 200L, repKeys = setOf(1, 3),
    ),
    DONKEY_KICK(
        "Donkey Kicks", "دانکی کیک", CircuitCount.REPS,
        listOf(key(CircuitPoses.TABLETOP, 0), key(CircuitPoses.DONKEY_KICK, 1)),
        listOf(say("Hands and knees", "چهار دست و پا"), say("Press one foot up to the ceiling", "کف یک پا را به سمت سقف ببر")),
        "Keep the knee bent and your back flat", "زانو را خم و کمر را صاف نگه دار",
        moveMs = 550L,
    ),
    PLANK_TOE_IN_OUT(
        "High Plank Toe In & Out", "پلانک بلند با جمع و باز پا", CircuitCount.REPS,
        listOf(key(CircuitPoses.PLANK, 0), key(CircuitPoses.PLANK_FEET_IN, 1)),
        listOf(say("High plank", "پلانک بلند"), say("Walk your feet in", "پاها را جلو بیاور")),
        "Hands stay under your shoulders", "دست‌ها زیر شانه‌ها بمانند",
        moveMs = 550L,
    ),
    JOG(
        "Jog on the Spot", "دویدن درجا", CircuitCount.TIMED,
        listOf(key(CircuitPoses.JOG, 0), key(CircuitPoses.JOG.mirrored(), 0)),
        listOf(say("Jog, arms swinging", "درجا بدو، دست‌ها در حرکت")),
        "Quick, light steps", "قدم‌های سریع و سبک",
        moveMs = 260L, holdMs = 80L, repKeys = setOf(0, 1),
    ),
    BOUNCE_SQUAT(
        "Bounce Squat", "اسکوات پالسی", CircuitCount.TIMED,
        listOf(key(CircuitPoses.HALF_SQUAT_CHEST, 0), key(CircuitPoses.SQUAT_CHEST, 0)),
        listOf(say("Stay low and bounce", "پایین بمان و کوتاه بالا و پایین برو")),
        "Keep your chest up", "سینه را بالا نگه دار",
        moveMs = 300L, holdMs = 100L,
    ),
    PLANK_ARM_WALK(
        "Plank Arm Walk", "راه رفتن در پلانک", CircuitCount.TIMED,
        listOf(key(CircuitPoses.PLANK, 0), key(CircuitPoses.PLANK_HAND_STEP, 0)),
        listOf(say("In a high plank, walk your hands and feet sideways", "در پلانک بلند، دست‌ها و پاها را به پهلو ببر")),
        "Keep your hips level", "لگن را هم‌تراز نگه دار",
        moveMs = 1100L, holdMs = 200L,
    ),
    BACK_EXTENSION(
        "Back Extension", "اکستنشن کمر", CircuitCount.REPS,
        listOf(key(CircuitPoses.PRONE_HANDS_HEAD, 0), key(CircuitPoses.PRONE_CHEST_UP, 1)),
        listOf(say("Face down, hands by your temples", "دمر، دست‌ها کنار شقیقه"), say("Lift your chest", "سینه را بالا بیاور")),
        "Lift with your back, not your hands", "با عضلات کمر بالا بیا، نه با دست",
        moveMs = 700L,
    ),
    SIDE_TO_SIDE_SQUAT(
        "Side to Side Squat", "اسکوات پهلو به پهلو", CircuitCount.REPS,
        listOf(key(CircuitPoses.SIDE_SQUAT, 0), key(CircuitPoses.SIDE_SQUAT.mirrored(), 1)),
        listOf(say("Sink over one knee", "روی یک زانو پایین برو"), say("Shift to the other side", "به سمت دیگر برو")),
        "Stay low as you shift across", "در جابه‌جایی پایین بمان",
        moveMs = 650L, holdMs = 250L, repKeys = setOf(0, 1),
    ),
    PLANK(
        "Plank", "پلانک", CircuitCount.HOLD,
        listOf(key(CircuitPoses.FOREARM_PLANK, 0)),
        listOf(say("Elbows under shoulders, body in one line", "آرنج زیر شانه، بدن در یک خط")),
        "Tighten your belly and breathe", "شکم را سفت کن و نفس بکش",
        moveMs = 0L,
    ),
    HEEL_BRIDGE(
        "Heel Bridge", "پل روی پاشنه", CircuitCount.REPS,
        listOf(key(CircuitPoses.SUPINE_FLAT, 0), key(CircuitPoses.HEEL_BRIDGE, 1)),
        listOf(say("On your back, legs long", "به پشت، پاها دراز"), say("Press your heels down, lift your hips", "پاشنه‌ها را فشار بده و باسن را بالا ببر")),
        "Keep your legs straight", "پاها را صاف نگه دار",
        moveMs = 700L,
    ),

    // ---- Low-Impact Cardio ----

    KNEES_TO_HANDS(
        "Knees Up to Hands", "زانو به دست", CircuitCount.REPS,
        listOf(
            key(CircuitPoses.REACH_HIGH, 0), key(CircuitPoses.KNEE_TO_HANDS, 1),
            key(CircuitPoses.REACH_HIGH, 0), key(CircuitPoses.KNEE_TO_HANDS.mirrored(), 1),
        ),
        listOf(say("Reach up", "دست‌ها بالا"), say("Pull down to the rising knee", "دست‌ها پایین تا زانو")),
        "Lift each knee to meet your hands", "هر زانو را تا دست‌ها بالا بیاور",
        moveMs = 550L, holdMs = 200L, repKeys = setOf(1, 3),
    ),
    HAMSTRING_CURLS(
        "Hamstring Curls", "خم کردن زانو به عقب", CircuitCount.REPS,
        listOf(key(CircuitPoses.HEEL_UP, 0), key(CircuitPoses.HEEL_UP.mirrored(), 1)),
        listOf(say("Heel up behind, elbows back", "پاشنه به عقب، آرنج‌ها عقب"), say("Other heel", "پاشنه دیگر")),
        "Dip a little as you switch", "هنگام تعویض کمی زانو را خم کن",
        moveMs = 450L, holdMs = 200L, repKeys = setOf(0, 1),
    ),
    ARMS_OPEN(
        "Arms Out & Open", "دست‌ها جلو و باز", CircuitCount.REPS,
        listOf(key(CircuitPoses.ARMS_FORWARD, 0), key(CircuitPoses.ARMS_WIDE, 1)),
        listOf(say("Hands out in front", "دست‌ها جلو"), say("Open them wide", "دست‌ها را باز کن")),
        "Squeeze your shoulder blades as you open", "هنگام باز کردن کتف‌ها را به هم نزدیک کن",
        moveMs = 650L, form = ExerciseForm(reps = peak(CommonTargets.armsOut)),
    ),
    DIP_AND_REACH(
        "Dip & Reach", "خم شدن و کشش به بالا", CircuitCount.REPS,
        listOf(key(CircuitPoses.DIP, 0), key(CircuitPoses.REACH_HIGH, 1)),
        listOf(say("Little dip", "کمی زانو خم"), say("Reach up tall", "به بالا کشیده شو")),
        "Reach all the way up", "دست‌ها را کامل بالا ببر",
        moveMs = 650L, form = ExerciseForm(reps = peak(CommonTargets.armsOverhead)),
    ),
    MARCH(
        "March", "رژه درجا", CircuitCount.REPS,
        listOf(key(CircuitPoses.MARCH, 0), key(CircuitPoses.MARCH.mirrored(), 1)),
        listOf(say("March, lifting the knees", "رژه با بالا آوردن زانو"), say("Swing your arms", "دست‌ها را تکان بده")),
        "Keep marching", "به رژه ادامه بده",
        moveMs = 420L, holdMs = 200L, repKeys = setOf(0, 1),
    ),
    HOOK_KNEE_RIGHT(
        "Hook & Knee · Right", "هوک و زانو · راست", CircuitCount.REPS,
        listOf(key(CircuitPoses.HOOK.mirrored(), 0), key(CircuitPoses.HOOK_KNEE.mirrored(), 1)),
        listOf(say("Hook across", "هوک از کنار"), say("Knee up, fist down to it", "زانو بالا، مشت به زانو")),
        "Turn from the hips as you hook", "هنگام هوک از لگن بچرخ",
        moveMs = 500L, holdMs = 200L,
    ),
    HOOK_KNEE_LEFT(
        "Hook & Knee · Left", "هوک و زانو · چپ", CircuitCount.REPS,
        listOf(key(CircuitPoses.HOOK, 0), key(CircuitPoses.HOOK_KNEE, 1)),
        listOf(say("Hook across", "هوک از کنار"), say("Knee up, fist down to it", "زانو بالا، مشت به زانو")),
        "Turn from the hips as you hook", "هنگام هوک از لگن بچرخ",
        moveMs = 500L, holdMs = 200L,
    ),
    SHOULDER_RAISE_LUNGE(
        "Shoulder Raise Lunge", "لانج با پرس شانه", CircuitCount.REPS,
        listOf(
            key(CircuitPoses.RACK_STAND, 0), key(CircuitPoses.LUNGE_PRESS, 1),
            key(CircuitPoses.RACK_STAND, 0), key(CircuitPoses.LUNGE_PRESS.mirrored(), 1),
        ),
        listOf(say("Hands at your shoulders", "دست‌ها کنار شانه"), say("Step back and press up", "قدم به عقب و دست‌ها بالا")),
        "Drop the back knee straight down", "زانوی عقب را مستقیم پایین ببر",
        moveMs = 650L, holdMs = 250L, repKeys = setOf(1, 3), form = ExerciseForm(reps = peak(CommonTargets.armsOverhead)),
    ),
    TOUCH_KNEE_RAISE_RIGHT(
        "Touch & Knee Raise · Right", "لمس و بالا آوردن زانو · راست", CircuitCount.REPS,
        listOf(key(CircuitPoses.LOW_TOUCH, 0), key(CircuitPoses.TOUCH_KNEE.mirrored(), 1)),
        listOf(say("Sit back and touch low", "باسن عقب و دست پایین"), say("Drive the knee up", "زانو را بالا بیاور")),
        "Push the hips back as you touch down", "هنگام لمس پایین، لگن را عقب بده",
        moveMs = 600L, holdMs = 250L,
    ),
    TOUCH_KNEE_RAISE_LEFT(
        "Touch & Knee Raise · Left", "لمس و بالا آوردن زانو · چپ", CircuitCount.REPS,
        listOf(key(CircuitPoses.LOW_TOUCH, 0), key(CircuitPoses.TOUCH_KNEE, 1)),
        listOf(say("Sit back and touch low", "باسن عقب و دست پایین"), say("Drive the knee up", "زانو را بالا بیاور")),
        "Push the hips back as you touch down", "هنگام لمس پایین، لگن را عقب بده",
        moveMs = 600L, holdMs = 250L,
    ),
    STRAIGHT_PUNCHES(
        "Straight Punches", "مشت مستقیم", CircuitCount.REPS,
        listOf(key(CircuitPoses.PUNCH, 0), key(CircuitPoses.PUNCH.mirrored(), 0)),
        listOf(say("Punch across, the other fist at your chin", "مشت به جلو، مشت دیگر کنار چانه")),
        "Turn your shoulder into each punch", "با هر مشت شانه را بچرخان",
        moveMs = 320L, holdMs = 150L, repKeys = setOf(0, 1),
    ),
    POWER_PUNCHES(
        "Power Punches", "مشت‌های قدرتی", CircuitCount.REPS,
        listOf(key(CircuitPoses.PUNCH, 0), key(CircuitPoses.PUNCH.mirrored(), 0)),
        listOf(say("Fast, strong punches", "مشت‌های سریع و محکم")),
        "Brace your core and go fast", "شکم را سفت کن و سریع بزن",
        moveMs = 250L, holdMs = 100L, repKeys = setOf(0, 1),
    ),
    SIDE_STEP_SQUAT_RIGHT(
        "Side Step Squat · Right", "اسکوات گام به پهلو · راست", CircuitCount.REPS,
        listOf(key(CircuitPoses.GUARD, 0), key(CircuitPoses.STEP_SQUAT, 1)),
        listOf(say("Feet together, fists up", "پاها نزدیک، مشت‌ها بالا"), say("Step out into a squat", "قدم به پهلو و اسکوات")),
        "Sit back into the squat", "در اسکوات باسن را عقب ببر",
        moveMs = 600L, holdMs = 250L,
    ),
    SIDE_STEP_SQUAT_LEFT(
        "Side Step Squat · Left", "اسکوات گام به پهلو · چپ", CircuitCount.REPS,
        listOf(key(CircuitPoses.GUARD, 0), key(CircuitPoses.STEP_SQUAT.mirrored(), 1)),
        listOf(say("Feet together, fists up", "پاها نزدیک، مشت‌ها بالا"), say("Step out into a squat", "قدم به پهلو و اسکوات")),
        "Sit back into the squat", "در اسکوات باسن را عقب ببر",
        moveMs = 600L, holdMs = 250L,
    ),
    HAMSTRING_PUNCHES(
        "Hamstring Punches", "خم زانو به عقب با مشت", CircuitCount.REPS,
        listOf(key(CircuitPoses.HAMSTRING_PUNCH, 0), key(CircuitPoses.HAMSTRING_PUNCH.mirrored(), 1)),
        listOf(say("Heel up behind, punch across", "پاشنه به عقب، مشت به جلو"), say("Switch sides", "سمت دیگر")),
        "Punch with the arm opposite the heel", "با دست مخالف پاشنه مشت بزن",
        moveMs = 450L, holdMs = 200L, repKeys = setOf(0, 1),
    ),
    OBLIQUE_CRUNCH(
        "Standing Oblique Crunch", "کرانچ پهلو ایستاده", CircuitCount.REPS,
        listOf(
            key(CircuitPoses.OPEN_HANDS_HEAD, 0), key(CircuitPoses.SIDE_CRUNCH, 1),
            key(CircuitPoses.OPEN_HANDS_HEAD, 0), key(CircuitPoses.SIDE_CRUNCH, 1),
            key(CircuitPoses.OPEN_HANDS_HEAD, 0), key(CircuitPoses.SIDE_CRUNCH.mirrored(), 2),
            key(CircuitPoses.OPEN_HANDS_HEAD, 0), key(CircuitPoses.SIDE_CRUNCH.mirrored(), 2),
        ),
        listOf(
            say("Hands behind your head", "دست‌ها پشت سر"), say("Two crunches on one side", "دو کرانچ به یک سمت"),
            say("Two on the other side", "دو کرانچ به سمت دیگر"),
        ),
        "Bring the knee and elbow together at your side", "زانو و آرنج را کنار بدن به هم برسان",
        moveMs = 450L, holdMs = 200L, repKeys = setOf(1, 3, 5, 7),
    ),
    RUN(
        "Run", "دویدن", CircuitCount.TIMED,
        listOf(key(CircuitPoses.JOG, 0), key(CircuitPoses.JOG.mirrored(), 0)),
        listOf(say("Run on the spot, as fast as you can", "درجا با حداکثر سرعت بدو")),
        "Pump your arms", "دست‌ها را تند حرکت بده",
        moveMs = 220L, holdMs = 60L, repKeys = setOf(0, 1),
    ),
    STARS(
        "Stars", "ستاره", CircuitCount.REPS,
        listOf(
            key(CircuitPoses.STAND, 0), key(CircuitPoses.STAR_STEP, 1),
            key(CircuitPoses.STAND, 0), key(CircuitPoses.STAR_STEP.mirrored(), 1),
        ),
        listOf(say("Feet together, arms down", "پاها جفت، دست‌ها پایین"), say("Step out, arms up in a V", "قدم به پهلو، دست‌ها بالا")),
        "Reach long through your fingertips", "تا نوک انگشتان کشیده شو",
        moveMs = 420L, holdMs = 150L, repKeys = setOf(1, 3), form = ExerciseForm(reps = peak(shouldersUp)),
    ),
    SIDE_STEPS(
        "Side Steps", "گام به پهلو", CircuitCount.REPS,
        listOf(key(CircuitPoses.STEP_TOUCH, 0), key(CircuitPoses.STEP_TOUCH.mirrored(), 1)),
        listOf(say("Step out and tap in", "قدم به پهلو و پای دیگر کنارش"), say("Other way", "سمت دیگر")),
        "Easy pace, let your breathing slow", "آرام قدم بزن تا نفست آرام شود",
        moveMs = 700L, holdMs = 300L, repKeys = setOf(0, 1),
    ),
    OPEN_ARMS(
        "Open Arms", "باز کردن دست‌ها", CircuitCount.REPS,
        listOf(key(CircuitPoses.ARMS_FORWARD, 0), key(CircuitPoses.ARMS_WIDE, 1)),
        listOf(say("Hands together in front", "دست‌ها جلو کنار هم"), say("Open your chest", "سینه را باز کن")),
        "Slow and wide, breathing in as you open", "آرام و باز، هنگام باز کردن دم بگیر",
        moveMs = 1100L, holdMs = 500L, form = ExerciseForm(reps = peak(CommonTargets.armsOut)),
    ),
    QUAD_STRETCH_RIGHT(
        "Quad Stretch · Right", "کشش جلوی ران · راست", CircuitCount.HOLD,
        listOf(key(CircuitPoses.QUAD_STRETCH.mirrored(), 0)),
        listOf(say("Hold your foot behind you", "پا را از پشت بگیر")),
        "Knees together, stand tall", "زانوها کنار هم، صاف بایست",
        moveMs = 0L,
    ),
    QUAD_STRETCH_LEFT(
        "Quad Stretch · Left", "کشش جلوی ران · چپ", CircuitCount.HOLD,
        listOf(key(CircuitPoses.QUAD_STRETCH, 0)),
        listOf(say("Hold your foot behind you", "پا را از پشت بگیر")),
        "Knees together, stand tall", "زانوها کنار هم، صاف بایست",
        moveMs = 0L,
    ),
    LIFT_UP(
        "Lift Up", "کشش به بالا", CircuitCount.HOLD,
        listOf(key(CircuitPoses.REACH_HIGH, 0)),
        listOf(say("Reach up above your head", "دست‌ها را بالای سر بکش")),
        "Breathe in and lengthen", "دم بگیر و بدن را بکش",
        moveMs = 0L, form = ExerciseForm(hold = CommonTargets.armsOverhead),
    ),
    FORWARD_FOLD(
        "Forward Fold", "خم شدن به جلو", CircuitCount.HOLD,
        listOf(key(CircuitPoses.FORWARD_HANG, 0)),
        listOf(say("Fold forward and hang", "به جلو خم شو و رها کن")),
        "Soft knees, let your head hang", "زانوها نرم، سر را رها کن",
        moveMs = 0L,
    ),

    // ---- Heart Health Cardio ----

    CROSS_REACH(
        "Cross-Body Reach", "کشش ضربدری دست", CircuitCount.REPS,
        listOf(key(CircuitPoses.REACH_ACROSS, 0), key(CircuitPoses.REACH_ACROSS.mirrored(), 1)),
        listOf(say("Sweep one arm across", "یک دست را از جلوی بدن رد کن"), say("Now the other", "حالا دست دیگر")),
        "Turn your chest with the arm", "سینه را همراه دست بچرخان",
        moveMs = 700L, holdMs = 200L, repKeys = setOf(0, 1),
    ),
    KNEE_CHOP(
        "Knee Chop", "تبر زدن با زانو", CircuitCount.REPS,
        listOf(
            key(CircuitPoses.CHOP_HIGH, 0), key(CircuitPoses.CHOP_KNEE, 1),
            key(CircuitPoses.CHOP_HIGH.mirrored(), 0), key(CircuitPoses.CHOP_KNEE.mirrored(), 1),
        ),
        listOf(say("Clasped hands up over one shoulder", "دست‌های قفل‌شده بالای یک شانه"), say("Chop down across the rising knee", "پایین بیاور و از روی زانو رد کن")),
        "Press your palms together and pull the knee up to meet the chop", "کف دست‌ها را به هم فشار بده و زانو را بالا بیاور",
        moveMs = 520L, holdMs = 180L, repKeys = setOf(1, 3),
    ),
    SWING_UP(
        "Sit Back, Swing Up", "عقب برو، بالا تاب بده", CircuitCount.REPS,
        listOf(key(CircuitPoses.SWING_LOW, 0), key(CircuitPoses.SWING_HIGH, 1)),
        listOf(say("Hips back, arms behind you", "لگن عقب، دست‌ها پشت سر"), say("Swing up onto your toes", "تا روی پنجه بالا تاب بده")),
        "Send your hips back, then rise tall onto your toes", "لگن را عقب ببر، بعد روی پنجه بلند شو",
        moveMs = 700L, holdMs = 200L, form = ExerciseForm(reps = peak(CommonTargets.armsOverhead)),
    ),
    WIDE_NARROW(
        "Wide & Narrow Steps", "گام باز و بسته", CircuitCount.REPS,
        listOf(
            key(CircuitPoses.STEPS_IN, 0), key(CircuitPoses.STEPS_WIDE, 1),
        ),
        listOf(say("In, in", "تو، تو"), say("Out, out", "بیرون، بیرون")),
        "Out, out, in, in, and pump your arms", "بیرون، بیرون، تو، تو، و دست‌ها را تاب بده",
        moveMs = 700L, holdMs = 100L,
    ),
    FRONT_SIDE_PUNCHES(
        "Two Front, Two Side", "دو مشت جلو، دو مشت پهلو", CircuitCount.REPS,
        listOf(
            key(CircuitPoses.PUNCH_AHEAD, 0), key(CircuitPoses.PUNCH_AHEAD.mirrored(), 0),
            key(CircuitPoses.PUNCH_SIDE, 1), key(CircuitPoses.PUNCH_SIDE.mirrored(), 1),
        ),
        listOf(say("Two punches to the front", "دو مشت به جلو"), say("Two out to the sides", "دو مشت به پهلوها")),
        "Push from your legs, shoulders low", "از پاها نیرو بگیر، شانه‌ها پایین",
        moveMs = 380L, holdMs = 160L, repKeys = setOf(0, 1, 2, 3),
    ),
    HOOP_SHOT(
        "Squat & Shoot", "اسکوات و پرتاب به حلقه", CircuitCount.REPS,
        listOf(
            key(CircuitPoses.HOOP_LOW, 0), key(CircuitPoses.HOOP_HIGH, 1),
            key(CircuitPoses.HOOP_LOW.mirrored(), 0), key(CircuitPoses.HOOP_HIGH, 1),
        ),
        listOf(say("Step out and squat", "قدم به پهلو و اسکوات"), say("Step in and shoot up high", "پا را بیاور و تا بالا پرتاب کن")),
        "Sit back low, then reach for the hoop", "پایین بنشین، بعد تا حلقه بکش",
        moveMs = 620L, holdMs = 200L, repKeys = setOf(1, 3), form = ExerciseForm(reps = peak(CommonTargets.armsOverhead)),
    ),
    CROSS_STEP_KNEE(
        "Cross Step & Knee", "گام ضربدری و زانو", CircuitCount.REPS,
        listOf(
            key(CircuitPoses.CROSS_STEP, 0), key(CircuitPoses.CROSS_KNEE, 1), key(CircuitPoses.STAND, 2),
            key(CircuitPoses.CROSS_STEP.mirrored(), 0), key(CircuitPoses.CROSS_KNEE.mirrored(), 1), key(CircuitPoses.STAND, 2),
        ),
        listOf(say("Step one foot across", "یک پا را ضربدری جلو بگذار"), say("Drive the other knee up", "زانوی دیگر را بالا بیاور"), say("Step back to the middle", "به وسط برگرد")),
        "Pump your arms and drive the knee to the ceiling", "دست‌ها را تاب بده و زانو را تا سقف بالا ببر",
        moveMs = 420L, holdMs = 100L, repKeys = setOf(1, 4),
    ),
    VICTORY_MARCH(
        "Victory March", "رژه‌ی پیروزی", CircuitCount.REPS,
        listOf(
            key(CircuitPoses.VICTORY_UP, 0), key(CircuitPoses.VICTORY_DOWN, 1),
            key(CircuitPoses.VICTORY_UP.mirrored(), 0), key(CircuitPoses.VICTORY_DOWN, 1),
        ),
        listOf(say("Knee up, arms up in a V", "زانو بالا، دست‌ها بالا و باز"), say("Hands back to your shoulders", "دست‌ها تا شانه پایین")),
        "Throw your arms up with every knee", "با هر زانو دست‌ها را بالا بینداز",
        moveMs = 380L, holdMs = 140L, repKeys = setOf(0, 2), form = ExerciseForm(reps = peak(shouldersUp)),
    ),

    // ---- Back Pain Core ----

    SINGLE_LEG_BRIDGE_LEFT(
        "Single-Leg Bridge · Left", "پل تک‌پا · چپ", CircuitCount.REPS,
        listOf(key(CircuitPoses.SINGLE_BRIDGE_DOWN.mirrored(), 0), key(CircuitPoses.SINGLE_BRIDGE_UP.mirrored(), 1, holdMs = 2_500L)),
        listOf(say("Left foot planted, right leg straight", "پای چپ روی زمین، پای راست صاف"), say("Lift your hips and hold", "باسن را بالا ببر و نگه دار")),
        "Keep your hips level as you lift", "هنگام بالا رفتن لگن را صاف نگه دار",
        moveMs = 900L,
    ),
    SINGLE_LEG_BRIDGE_RIGHT(
        "Single-Leg Bridge · Right", "پل تک‌پا · راست", CircuitCount.REPS,
        listOf(key(CircuitPoses.SINGLE_BRIDGE_DOWN, 0), key(CircuitPoses.SINGLE_BRIDGE_UP, 1, holdMs = 2_500L)),
        listOf(say("Right foot planted, left leg straight", "پای راست روی زمین، پای چپ صاف"), say("Lift your hips and hold", "باسن را بالا ببر و نگه دار")),
        "Keep your hips level as you lift", "هنگام بالا رفتن لگن را صاف نگه دار",
        moveMs = 900L,
    ),
    SIDE_PLANK_HIP_LIFT_LEFT(
        "Side Plank Hip Lift · Left", "پلانک پهلو با بالا آوردن لگن · چپ", CircuitCount.REPS,
        listOf(key(CircuitPoses.SIDE_PLANK_DOWN, 0), key(CircuitPoses.SIDE_PLANK_UP, 1, holdMs = 2_000L)),
        listOf(say("On your left elbow and knees", "روی آرنج چپ و زانوها"), say("Lift your hips and top knee, hold", "لگن و زانوی بالایی را بالا ببر و نگه دار")),
        "Elbow under your shoulder", "آرنج زیر شانه",
        moveMs = 800L,
    ),
    SIDE_PLANK_HIP_LIFT_RIGHT(
        "Side Plank Hip Lift · Right", "پلانک پهلو با بالا آوردن لگن · راست", CircuitCount.REPS,
        listOf(key(CircuitPoses.SIDE_PLANK_DOWN.mirrored(), 0), key(CircuitPoses.SIDE_PLANK_UP.mirrored(), 1, holdMs = 2_000L)),
        listOf(say("On your right elbow and knees", "روی آرنج راست و زانوها"), say("Lift your hips and top knee, hold", "لگن و زانوی بالایی را بالا ببر و نگه دار")),
        "Elbow under your shoulder", "آرنج زیر شانه",
        moveMs = 800L,
    ),
    BIRD_DOG(
        "Bird Dog", "برد داگ", CircuitCount.REPS,
        listOf(
            key(CircuitPoses.TABLETOP, 0), key(CircuitPoses.BIRD_DOG, 1, holdMs = 2_000L),
            key(CircuitPoses.TABLETOP, 0), key(CircuitPoses.BIRD_DOG_OTHER, 1, holdMs = 2_000L),
        ),
        listOf(say("Hands and knees", "چهار دست و پا"), say("Reach the opposite arm and leg, hold", "دست و پای مخالف را بکش و نگه دار")),
        "Keep your back flat like a table", "کمر را مثل میز صاف نگه دار",
        moveMs = 800L, repKeys = setOf(1, 3),
    ),
    CORE_PLANK(
        "Plank", "پلانک", CircuitCount.HOLD,
        listOf(key(CircuitPoses.FOREARM_PLANK, 0)),
        listOf(say("Elbows under shoulders, body in one line", "آرنج زیر شانه، بدن در یک خط")),
        "Don't let your lower back sag", "نگذار پایین کمر پایین بیفتد",
        moveMs = 0L,
    ),
    UPPER_CIRCLE_CRUNCH(
        "Upper Circle Crunch", "کرانچ دایره‌ای بالاتنه", CircuitCount.REPS,
        listOf(key(CircuitPoses.SUPINE_HANDS_HEAD, 0), key(CircuitPoses.CRUNCH_UP, 1)),
        listOf(say("Hands behind your head", "دست‌ها پشت سر"), say("Lift your shoulder blades and circle", "کتف‌ها را بالا بیاور و دایره بزن")),
        "Keep your lower back on the floor", "پایین کمر روی زمین بماند",
        moveMs = 700L,
    ),
    REVERSE_CRUNCH(
        "Reverse Crunch", "کرانچ معکوس", CircuitCount.REPS,
        listOf(key(CircuitPoses.SUPINE_TABLETOP, 0), key(CircuitPoses.TAILBONE_LIFT, 1)),
        listOf(say("Legs in tabletop", "پاها در حالت میز"), say("Curl your tailbone up", "دنبالچه را بالا بیاور")),
        "Small and slow, no swinging", "کوچک و آهسته، بدون تاب",
        moveMs = 700L,
    ),
    TABLETOP_TOE_TAP(
        "Tabletop Toe Tap", "ضربه پنجه در حالت میز", CircuitCount.REPS,
        listOf(
            key(CircuitPoses.SUPINE_TABLETOP, 0), key(CircuitPoses.TOE_TAP, 1),
            key(CircuitPoses.SUPINE_TABLETOP, 0), key(CircuitPoses.TOE_TAP_OTHER, 1),
        ),
        listOf(say("Legs in tabletop", "پاها در حالت میز"), say("Lower one foot to tap the floor", "یک پا را پایین بیاور تا به زمین بخورد")),
        "Keep your back flat on the floor", "کمر را صاف روی زمین نگه دار",
        moveMs = 700L, repKeys = setOf(1, 3),
    ),
    SWIMMER(
        "Swimmer", "شنا روی زمین", CircuitCount.REPS,
        listOf(
            key(CircuitPoses.PRONE_REACH, 0), key(CircuitPoses.SWIMMER, 1),
            key(CircuitPoses.PRONE_REACH, 0), key(CircuitPoses.SWIMMER_OTHER, 1),
        ),
        listOf(say("Face down, arms long", "دمر، دست‌ها کشیده"), say("Lift the opposite arm and leg", "دست و پای مخالف را بالا بیاور")),
        "Lift from your back, keep your neck long", "با کمر بالا بیا و گردن را کشیده نگه دار",
        moveMs = 600L, repKeys = setOf(1, 3),
    ),

    // ---- Personal Trainer Progressions ----

    WALL_PUSH_UP(
        "Wall Push-Ups", "پوش‌آپ دیواری", CircuitCount.REPS,
        listOf(key(CircuitPoses.WALL_PUSH_UP_TOP, 0), key(CircuitPoses.WALL_PUSH_UP_BOTTOM, 1)),
        listOf(say("Hands on wall, arms straight", "دست‌ها روی دیوار، آرنج صاف"), say("Bend elbows, lean chest in", "آرنج‌ها را خم کن و سینه را نزدیک کن")),
        "Keep your body in one straight line as you press off the wall", "بدن را در یک خط صاف نگه دار و از دیوار فشار بده",
        moveMs = 700L, holdMs = 260L,
        form = ExerciseForm(
            reps = peak(
                listOf(
                    AngleTarget(BodyAngle.LEFT_ELBOW, 110f, AngleRule.AT_MOST, toleranceScale = 1.1f),
                    AngleTarget(BodyAngle.RIGHT_ELBOW, 110f, AngleRule.AT_MOST, toleranceScale = 1.1f),
                ),
            ),
        ),
    ),
    INCLINE_PUSH_UP(
        "Incline Push-Ups", "پوش‌آپ شیب‌دار", CircuitCount.REPS,
        listOf(key(CircuitPoses.INCLINE_PUSH_UP_TOP, 0), key(CircuitPoses.INCLINE_PUSH_UP_BOTTOM, 1)),
        listOf(say("Hands on bench or counter", "دست‌ها روی سطح محکم"), say("Lower chest with elbows tucked", "سینه را با آرنج جمع پایین بیاور")),
        "Brace your core and keep hips in line with shoulders", "شکم را سفت کن و لگن را هم‌تراز شانه‌ها نگه دار",
        moveMs = 750L, holdMs = 260L,
        form = ExerciseForm(
            reps = peak(
                listOf(
                    AngleTarget(BodyAngle.LEFT_ELBOW, 110f, AngleRule.AT_MOST, toleranceScale = 1.1f),
                    AngleTarget(BodyAngle.RIGHT_ELBOW, 110f, AngleRule.AT_MOST, toleranceScale = 1.1f),
                ),
            ),
        ),
    ),
    KNEE_PUSH_UP(
        "Knee Push-Ups", "پوش‌آپ روی زانو", CircuitCount.REPS,
        listOf(key(CircuitPoses.KNEE_PUSH_UP_TOP, 0), key(CircuitPoses.KNEE_PUSH_UP_BOTTOM, 1)),
        listOf(say("Knees on mat, straight body line", "زانوها روی زیرانداز، بدن صاف"), say("Lower chest close to the floor", "سینه را نزدیک زمین پایین بیاور")),
        "Keep a straight line from knees to head, don't sag hips", "از زانو تا سر یک خط صاف بساز و لگن را رها نکن",
        moveMs = 800L, holdMs = 260L,
        form = ExerciseForm(
            reps = peak(
                listOf(
                    AngleTarget(BodyAngle.LEFT_ELBOW, 110f, AngleRule.AT_MOST, toleranceScale = 1.1f),
                    AngleTarget(BodyAngle.RIGHT_ELBOW, 110f, AngleRule.AT_MOST, toleranceScale = 1.1f),
                ),
            ),
        ),
    ),
    PUSH_UP(
        "Push-Ups", "پوش‌آپ استاندارد", CircuitCount.REPS,
        listOf(key(CircuitPoses.PLANK, 0), key(CircuitPoses.PUSH_UP_BOTTOM, 1)),
        listOf(say("High plank, hands under shoulders", "پلانک بلند، دست‌ها زیر شانه"), say("Lower chest, elbows at 45°", "سینه پایین، آرنج‌ها نیمه‌جمع")),
        "Lower under control and press straight back to plank", "با کنترل پایین برو و با قدرت به حالت پلانک برگرد",
        moveMs = 800L, holdMs = 260L,
        form = ExerciseForm(
            reps = peak(
                listOf(
                    AngleTarget(BodyAngle.LEFT_ELBOW, 110f, AngleRule.AT_MOST, toleranceScale = 1.1f),
                    AngleTarget(BodyAngle.RIGHT_ELBOW, 110f, AngleRule.AT_MOST, toleranceScale = 1.1f),
                ),
            ),
        ),
    ),
    HALF_SQUAT(
        "Half Squats", "نیمه‌اسکوات", CircuitCount.REPS,
        listOf(key(CircuitPoses.STAND, 0), key(CircuitPoses.HALF_SQUAT_CHEST, 1)),
        listOf(say("Stand tall, feet hip-width", "صاف بایست، پاها اندازه عرض لگن"), say("Gentle bend, chest proud", "خم ملایم زانو، سینه بالا")),
        "Sit slightly back without straining your knees", "لگن را کمی عقب ببر و روی زانوها فشار نیاور",
        moveMs = 650L, holdMs = 260L, squatKey = 1,
        form = ExerciseForm(
            reps = peak(
                listOf(
                    AngleTarget(BodyAngle.LEFT_KNEE_BEND, 135f, AngleRule.AT_MOST, toleranceScale = 1.2f),
                    AngleTarget(BodyAngle.RIGHT_KNEE_BEND, 135f, AngleRule.AT_MOST, toleranceScale = 1.2f),
                ),
            ),
        ),
    ),
    BODYWEIGHT_SQUAT(
        "Bodyweight Squats", "اسکوات کامل", CircuitCount.REPS,
        listOf(key(CircuitPoses.STAND, 0), key(CircuitPoses.SQUAT_CHEST, 1)),
        listOf(say("Stand tall, hands ready", "صاف بایست، دست‌ها آماده"), say("Sit back into full squat", "باسن عقب، نشست کامل اسکوات")),
        "Keep weight on heels and knees tracking over toes", "وزن روی پاشنه بماند و زانوها هم‌راستای پنجه باشند",
        moveMs = 700L, holdMs = 280L,
        form = ExerciseForm(reps = peak(CommonTargets.squatDepth)), squatKey = 1,
    ),
    KNEE_PLANK(
        "Knee Plank", "پلانک روی زانو", CircuitCount.HOLD,
        listOf(key(CircuitPoses.KNEE_PLANK, 0)),
        listOf(say("Elbows under shoulders, knees grounded", "آرنج زیر شانه، زانوها روی زمین")),
        "Brace your belly and hold a steady line from knees to head", "شکم را سفت کن و از زانو تا سر خط صاف نگه دار",
        moveMs = 0L,
    ),
    ;

    val title: String get() = tr(enTitle, faTitle)
    val cue: String get() = tr(enCue, faCue)

    /** The number of different step captions, for the numbered dots under the demonstration. */
    val stepCount: Int get() = captions.size

    fun caption(index: Int): String = captions[index.coerceIn(0, captions.lastIndex)].text

    /** Done on the floor: lying, kneeling or in a plank, read with the floor pose reader. */
    val onFloor: Boolean get() = keys.any { it.guide.onFloor }

    /** Shown side-on, so the camera should see the body from the side. */
    val sideOn: Boolean get() = keys.any { it.guide.view != GuideView.FRONT }

    /** Works the side it is named after, standing where the camera can tell the two apart. */
    val oneSided: Boolean get() = !onFloor && !sideOn && (name.endsWith("_LEFT") || name.endsWith("_RIGHT"))

    /** How long the demonstration rests on [key]. */
    fun holdMsAt(key: Int): Long = keys[key].holdMs ?: holdMs

    /** One full pass of the demonstration through every key. */
    val cycleMs: Long get() = keys.indices.sumOf { holdMsAt(it) + moveMs }
}
