package com.activetrainer.game.motion

import com.activetrainer.i18n.tr
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

/** Which way the hands work while a pose is held; the demonstration shows it with arrows. */
internal enum class HandForce { APART, DOWN }

/** A pose the hand demonstration stops at, and how it gets there from the stop before. */
internal class HandStop(
    val guide: PoseGuide,
    val moveMs: Long,
    val holdMs: Long,
    /** The step of the move this stop belongs to, an index into [HandDemo.steps]. */
    val step: Int,
    /** Poses the hands pass through, without stopping, on the way here. */
    val through: List<PoseGuide> = emptyList(),
    val force: HandForce? = null,
    /** How far the fingers fall out of step with each other on the way here, in [FingerCurls] units; 0 when they touch something. */
    val ripple: Float = 0f,
    /**
     * How far the wrists rise and settle again on the way here, in guide units. Fingers curling against a table swing
     * through an arc that would otherwise dip into it.
     */
    val lift: Float = 0f,
    /** How hard the muscles of the hands and forearms work in this pose, 0..1. */
    val load: Float = 1f,
)

/** How the close view looks at the hands: the figure turned [yaw] degrees and seen from [pitch] degrees above. */
internal data class HandCamera(val yaw: Float, val pitch: Float)

/** One moment of a hand demonstration. [effort] is how hard the hands push or pull the way [force] says, 0..1, and [load] how hard their muscles work. */
internal data class HandFrame(val guide: PoseGuide, val step: Int, val force: HandForce? = null, val effort: Float = 0f, val load: Float = 0f)

/** A name for one step of a hand move, one or two words. */
internal class HandStep(private val en: String, private val fa: String) {
    val name: String get() = tr(en, fa)
}

/**
 * A finger or hand move as the coach shows it: a loop of [stops], seen close up. [table] is the height of the table
 * top the hands work on, if there is one.
 */
internal class HandDemo(
    val stops: List<HandStop>,
    val camera: HandCamera,
    val steps: List<HandStep>,
    val table: Float? = null,
    /** Where the hands wait before they first come together for stop 0, and how long that takes them. */
    val entry: PoseGuide? = null,
    val entryMs: Long = 0L,
) {
    /** One whole loop, from the start of the first stop's hold back to it. */
    val cycleMs: Long = stops.sumOf { it.moveMs + it.holdMs }

    /** Every pose the demonstration can show, for framing the view so that no hand ever leaves it. */
    val poses: List<PoseGuide> = stops.flatMap { it.through + it.guide } + listOfNotNull(entry)

    /** For the way to each stop, how far along it (0..1) each of its poses comes, by how much the hands move between them. */
    private val milestones: List<FloatArray> = stops.indices.map { i ->
        val path = path(i)
        val reached = FloatArray(path.size)
        for (k in 1 until path.size) reached[k] = reached[k - 1] + distance(path[k - 1], path[k])
        val total = reached.last()
        FloatArray(path.size) { k -> if (total > 0f) reached[k] / total else k.toFloat() / (path.size - 1) }
    }

    private fun path(n: Int): List<PoseGuide> = listOf(stop(n - 1).guide) + stop(n).through + stop(n).guide

    fun stop(n: Int): HandStop = stops[n.mod(stops.size)]

    /** When the move to stop [n] starts, counting on from stop 0's hold at time 0; [n] may run past one loop. */
    fun moveStart(n: Int): Long {
        val within = n.mod(stops.size)
        val loops = (n - within) / stops.size
        var t = loops * cycleMs - stops[0].moveMs
        for (i in 0 until within) t += stops[i].moveMs + stops[i].holdMs
        return t
    }

    /** The loop [ms] in. It starts holding the first stop. */
    fun loopAt(ms: Long): HandFrame {
        var t = ms.mod(cycleMs)
        for (i in stops.indices) {
            val s = stops[i]
            if (i > 0) {
                if (t < s.moveMs) return moving(i, t.toFloat() / s.moveMs)
                t -= s.moveMs
            }
            if (t < s.holdMs) return holding(i)
            t -= s.holdMs
        }
        return moving(0, t.toFloat() / stops[0].moveMs)
    }

    /** Resting at stop [n]. */
    fun holding(n: Int): HandFrame = stop(n).let { HandFrame(it.guide, it.step, it.force, if (it.force == null) 0f else 1f, it.load) }

    /** Part [t] (0..1) of the way from the entry pose to stop 0. */
    fun entering(t: Float): HandFrame {
        val first = stop(0)
        return HandFrame(entry?.lerp(first.guide, ease(t)) ?: first.guide, first.step, load = first.load * ease(t))
    }

    /** Part [t] (0..1) of the way from the stop before [n] to stop [n]. */
    fun moving(n: Int, t: Float): HandFrame {
        val to = stop(n)
        val from = stop(n - 1)
        val e = ease(t)
        val path = path(n)
        val reached = milestones[n.mod(stops.size)]
        val leg = (0 until path.size - 2).firstOrNull { e < reached[it + 1] } ?: (path.size - 2)
        val span = reached[leg + 1] - reached[leg]
        var guide = path[leg].lerp(path[leg + 1], if (span > 0f) (e - reached[leg]) / span else 1f)
        if (to.ripple != 0f) guide = guide.rippled(to.ripple * sin(PI.toFloat() * e))
        if (to.lift != 0f) guide = guide.lifted(to.lift * 4f * e * (1f - e))
        // The step's name lights up as the hands leave the last pose, and a push builds as they arrive.
        val step = if (t < STEP_CHANGE) from.step else to.step
        val effort = if (to.force == null) 0f else ((t - EFFORT_FROM) / (1f - EFFORT_FROM)).coerceIn(0f, 1f)
        return HandFrame(guide, step, to.force, effort, from.load + (to.load - from.load) * e)
    }

    /** The little finger leads and the index follows, as a real hand closes; negative [amount] opens index first. */
    private fun PoseGuide.rippled(amount: Float) =
        copy(leftHand = leftHand?.rippled(amount), rightHand = rightHand?.rippled(amount))

    private fun GuideHand.rippled(amount: Float) = copy(each = each + RIPPLE * amount)

    private fun PoseGuide.lifted(up: Float) = copy(leftArm = leftArm.lifted(up), rightArm = rightArm.lifted(up))

    // The guide's y points down, and the elbow follows half way.
    private fun GuideLimb.lifted(up: Float) =
        copy(joint = joint.copy(y = joint.y - up / 2f), end = end.copy(y = end.y - up))

    private fun ease(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return t * t * t * (t * (t * 6f - 15f) + 10f)
    }

    private companion object {
        const val STEP_CHANGE = 0.2f
        const val EFFORT_FROM = 0.6f
        val RIPPLE = FingerCurls(-1f, -0.35f, 0.35f, 1f)

        /** Degrees of wrist bend or tilt that count as much as a full palm turn or finger curl. */
        const val BEND_UNIT = 60f

        /** Roughly how much the hands move from [a] to [b]. */
        fun distance(a: PoseGuide, b: PoseGuide): Float {
            fun arm(x: GuideLimb, y: GuideLimb) = hypot(y.end.x - x.end.x, y.end.y - x.end.y) + hypot(y.joint.x - x.joint.x, y.joint.y - x.joint.y)
            fun hand(x: GuideHand?, y: GuideHand?): Float {
                if (x == null || y == null) return 0f
                val palm = if (x.palm != null && y.palm != null) (y.palm - x.palm).length else 0f
                return HAND_WEIGHT * (palm + (abs(y.bend - x.bend) + abs(y.tilt - x.tilt)) / BEND_UNIT + abs(y.knuckles - x.knuckles) + abs(y.joints - x.joints))
            }
            return arm(a.leftArm, b.leftArm) + arm(a.rightArm, b.rightArm) + hand(a.leftHand, b.leftHand) + hand(a.rightHand, b.rightHand)
        }

        const val HAND_WEIGHT = 0.15f
    }
}

/** The hand moves' demonstrations. */
internal object HandDemos {
    private val spider = HandCamera(yaw = 16f, pitch = 12f)
    private val raised = HandCamera(yaw = 0f, pitch = 6f)
    private val onTable = HandCamera(yaw = 14f, pitch = 26f)
    private val grip = HandCamera(yaw = 0f, pitch = 12f)
    private val clasp = HandCamera(yaw = -14f, pitch = 10f)

    // Arms reaching at the viewer would hide behind their own hands, so these look from the side.
    private val armsOut = HandCamera(yaw = 44f, pitch = 18f)
    private val palmsIn = HandCamera(yaw = 32f, pitch = 18f)
    private val inAndOut = HandCamera(yaw = 0f, pitch = 26f)
    private val wholeArm = HandCamera(yaw = -58f, pitch = 12f)

    private val built = HashMap<Pair<DeskExercise, Long>, HandDemo?>()

    /**
     * The demonstration of [exercise], or null for a move of the whole body. Pushes and pulls are held [holdMs]. The
     * same request gives the same demonstration, so its framing is worked out once.
     */
    @Synchronized
    fun of(exercise: DeskExercise, holdMs: Long): HandDemo? = built.getOrPut(exercise to holdMs) { build(exercise, holdMs) }

    private fun build(exercise: DeskExercise, holdMs: Long): HandDemo? = when (exercise) {
        DeskExercise.SPIDER_FINGER_PRESS -> HandDemo(
            listOf(
                HandStop(HandGuides.SPIDER_WIDE, 1300L, 250L, 0, listOf(HandGuides.SPIDER_NEAR, HandGuides.SPIDER_MID), load = 0.2f),
                HandStop(HandGuides.SPIDER_CLOSED, 1300L, 250L, 1, listOf(HandGuides.SPIDER_MID, HandGuides.SPIDER_NEAR)),
            ),
            spider,
            listOf(HandStep("Open", "باز"), HandStep("Press in", "نزدیک")),
        )
        DeskExercise.HOOK_FIST_GLIDE -> HandDemo(
            listOf(
                HandStop(HandGuides.HOOK_HANDS, 900L, 650L, 0, ripple = -0.14f, load = 0.55f),
                HandStop(HandGuides.FIST_HANDS, 900L, 650L, 1, ripple = 0.14f),
            ),
            raised,
            listOf(HandStep("Hook", "قلاب"), HandStep("Fist", "مشت")),
        )
        DeskExercise.TABLE_HOOK_PRESS -> HandDemo(
            listOf(
                HandStop(HandGuides.TABLE_FLAT, 900L, 700L, 0, lift = 0.0135f, load = 0.1f),
                HandStop(HandGuides.TABLE_HOOK, 900L, 150L, 1, lift = 0.0148f, load = 0.5f),
                HandStop(HandGuides.TABLE_PRESS, 350L, holdMs, 2, force = HandForce.DOWN),
            ),
            onTable,
            listOf(HandStep("Flat", "صاف"), HandStep("Hook", "قلاب"), HandStep("Press", "فشار")),
            table = HandGuides.TABLE_HEIGHT,
        )
        DeskExercise.HOOK_GRIP_PULL -> HandDemo(
            listOf(
                HandStop(
                    HandGuides.GRIP_LINKED, 1900L, 350L, 0,
                    listOf(HandGuides.GRIP_LINKED_SWAPPED, HandGuides.GRIP_LOOSE_SWAPPED, HandGuides.GRIP_TURN, HandGuides.GRIP_LOOSE), load = 0.3f,
                ),
                HandStop(HandGuides.GRIP_PULLED, 400L, holdMs, 1, force = HandForce.APART),
                HandStop(
                    HandGuides.GRIP_LINKED_SWAPPED, 1900L, 350L, 2,
                    listOf(HandGuides.GRIP_LINKED, HandGuides.GRIP_LOOSE, HandGuides.GRIP_TURN, HandGuides.GRIP_LOOSE_SWAPPED), load = 0.3f,
                ),
                HandStop(HandGuides.GRIP_PULLED_SWAPPED, 400L, holdMs, 1, force = HandForce.APART),
            ),
            grip,
            listOf(HandStep("Hook", "قلاب"), HandStep("Pull", "بکش"), HandStep("Switch", "جابه‌جا")),
            entry = HandGuides.GRIP_LOOSE, entryMs = 900L,
        )
        DeskExercise.SPREAD_AND_CLASP -> HandDemo(
            listOf(
                HandStop(HandGuides.SPREAD_HANDS, 1300L, 900L, 0, listOf(HandGuides.CLASPING, HandGuides.LACING), load = 0.75f),
                HandStop(HandGuides.CLASPED, 1300L, holdMs + 500L, 1, listOf(HandGuides.LACING, HandGuides.CLASPING)),
            ),
            clasp,
            listOf(HandStep("Spread", "باز"), HandStep("Clasp", "قفل")),
        )
        DeskExercise.WRIST_CIRCLES -> HandDemo(
            listOf(
                HandStop(HandGuides.SWING_UP, 1300L, 120L, 0, HandGuides.SWING_INSIDE),
                HandStop(HandGuides.SWING_DOWN, 1300L, 120L, 1, HandGuides.SWING_OUTSIDE, load = 0.5f),
            ),
            armsOut,
            listOf(HandStep("Up", "بالا"), HandStep("Around and down", "چرخش به پایین")),
        )
        DeskExercise.HAND_ROCK -> HandDemo(
            listOf(
                HandStop(HandGuides.ROCK_UP, 850L, 250L, 0),
                HandStop(HandGuides.ROCK_DOWN, 850L, 250L, 1, load = 0.5f),
            ),
            palmsIn,
            listOf(HandStep("Up", "بالا"), HandStep("Down", "پایین")),
        )
        DeskExercise.HAND_SWAY -> HandDemo(
            listOf(
                HandStop(HandGuides.SWAY_IN, 900L, 250L, 0, load = 0.6f),
                HandStop(HandGuides.SWAY_OUT, 900L, 250L, 1),
            ),
            inAndOut,
            listOf(HandStep("In", "داخل"), HandStep("Out", "بیرون")),
        )
        DeskExercise.FINGER_PLUCK -> HandDemo(
            listOf(
                HandStop(HandGuides.PLUCK_OPEN, 800L, 400L, 0, load = 0.6f),
                HandStop(HandGuides.PLUCK_PINCH, 800L, 350L, 1),
            ),
            armsOut,
            listOf(HandStep("Open", "باز"), HandStep("Pluck", "بچین")),
        )
        DeskExercise.CHAIR_GLIDE -> HandDemo(
            listOf(
                HandStop(HandGuides.GLIDE_OUT, 1800L, 350L, 0),
                HandStop(HandGuides.GLIDE_BACK, 1250L, 300L, 1, load = 0.45f),
                HandStop(HandGuides.GLIDE_OUT, 1250L, 350L, 0),
                HandStop(HandGuides.GLIDE_BACK, 1250L, 300L, 1, load = 0.45f),
                HandStop(HandGuides.GLIDE_OUT_OTHER, 1800L, 350L, 0),
                HandStop(HandGuides.GLIDE_BACK_OTHER, 1250L, 300L, 1, load = 0.45f),
                HandStop(HandGuides.GLIDE_OUT_OTHER, 1250L, 350L, 0),
                HandStop(HandGuides.GLIDE_BACK_OTHER, 1250L, 300L, 1, load = 0.45f),
            ),
            wholeArm,
            listOf(HandStep("Reach", "دراز کن"), HandStep("Back", "عقب")),
        )
        else -> null
    }
}
