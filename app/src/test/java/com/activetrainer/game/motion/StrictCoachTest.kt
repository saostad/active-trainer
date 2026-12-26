package com.activetrainer.game.motion

import com.activetrainer.audio.CoachLines
import java.util.Random
import kotlin.math.cos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One person in front of a strict coach, seen frame by frame as a camera would. */
internal class Trainee(private val config: FormCheckConfig = FormCheckConfig(15f, mirrored = true)) {
    val coach = SessionFormCoach(1, config)
    var counted = 0
    var approved = 0
    val faults = sortedMapOf<String, Int>()
    var alignedMs = 0L
    var workedMs = 0L
    var last: TrackUpdate? = null
    private var detect: (Long, MotionPose?) -> TrackUpdate = { _, _ -> error("No move yet") }
    private var held = false

    fun start(move: CircuitMove) {
        val detector = CircuitDetector(move, strictSides = config.mirrored).apply { reset(move) }
        detect = { dt, pose -> detector.update(dt, pose, TOLERANCE) }
        held = move.count == CircuitCount.HOLD
        stand()
        coach.startMove(move)
    }

    fun start(exercise: MorningExercise) {
        val detector = ExerciseRepDetector(exercise).apply { reset(exercise) }
        detect = { dt, pose -> detector.update(dt, pose, TOLERANCE) }
        held = exercise.trackingKind == ExerciseTrackingKind.HOLD_STRETCH
        stand()
        coach.startExercise(MoveForms.of(exercise), exercise.tempoMs)
    }

    fun start(exercise: DeskExercise) {
        val detector = DeskExerciseDetector(exercise).apply { reset(exercise) }
        detect = { dt, pose -> detector.update(dt, pose, TOLERANCE) }
        held = exercise.trackingKind.holds
        stand()
        coach.startExercise(MoveForms.of(exercise), exercise.tempoMs)
    }

    /** In the pause before the move the camera learns how tall the person stands. */
    private fun stand() = repeat(100) { coach.coach(0, PoseGuide.REST.seen(), TrackUpdate(false, false, ""), FRAME_MS, working = false) }

    fun see(pose: MotionPose?) {
        val raw = detect(FRAME_MS, pose)
        if (raw.repAdded) counted++
        val update = coach.coach(0, pose, raw, FRAME_MS, working = true)
        last = update
        if (update.repAdded) approved++
        workedMs += FRAME_MS
        if (update.stretchAligned) alignedMs += FRAME_MS
        val form = coach.personForm(0, update, approved, held)
        for (kind in listOfNotNull(form.extra?.clipId) + form.report?.results.orEmpty().filterNot { it.ok }.map { it.spokenFault(true, false).clipId } +
            form.now?.results.orEmpty().map { it.spokenFault(true, false).clipId }) faults.merge(kind, 1, Int::plus)
    }

    /** Does [move] for [ms] as demonstrated, only [wrong]. */
    fun perform(move: CircuitMove, ms: Long = maxOf(move.cycleMs * 5, 12_000L), noise: Random? = null, wrong: (PoseGuide) -> PoseGuide = { it }): Trainee {
        start(move)
        for (t in 0 until ms step FRAME_MS) see(wrong(KeyCycle.guide(move, KeyCycle.at(move, t))).seen(noise))
        return this
    }

    fun perform(exercise: MorningExercise, ms: Long = 15_000L, noise: Random? = null, wrong: (PoseGuide) -> PoseGuide = { it }): Trainee {
        start(exercise)
        for (t in 0 until ms step FRAME_MS) see(wrong(exercise.guideA.lerp(exercise.guideB, DemoCycle.at(t, exercise.tempoMs, 200L).blend)).seen(noise))
        return this
    }

    fun perform(exercise: DeskExercise, ms: Long = 20_000L, noise: Random? = null, wrong: (PoseGuide) -> PoseGuide = { it }): Trainee {
        start(exercise)
        for (t in 0 until ms step FRAME_MS) {
            val blend = if (exercise.trackingKind == DeskTrackingKind.CARE_HOLD) 1f else DemoCycle.at(t, exercise.tempoMs, 300L).blend
            see(wrong(exercise.guideA.lerp(exercise.guideB, blend)).seen(noise))
        }
        return this
    }

    /** Share of the time that counted. */
    val share: Float get() = alignedMs.toFloat() / workedMs

    companion object {
        const val FRAME_MS = 33L
        const val TOLERANCE = 0.30f

        private fun cosine(degrees: Float) = cos(Math.toRadians(degrees.toDouble())).toFloat()

        /** The guide as a camera sees a body in this pose: standing on the floor, a folded trunk shorter, with a head. */
        fun PoseGuide.seen(noise: Random? = null): MotionPose {
            val flat = if (onFloor) toTestPose() else toGroundedPose()
            // Bent toward the camera, the trunk looks shorter; so does a neck with the head down or the shoulders up.
            val sunk = if (view == GuideView.FRONT) flat.torsoHeight * (1f - cosine(torsoPitch)) else 0f
            fun Point.lower() = Point(x, y + sunk)
            fun Arm.lower() = Arm(shoulder.lower(), hand?.lower(), elbow?.lower())
            val body = flat.copy(left = flat.left.lower(), right = flat.right.lower(), torsoHeight = flat.torsoHeight - sunk, hipCenter = flat.leftLeg!!.hip.let { a -> flat.rightLeg!!.hip.let { b -> Point((a.x + b.x) / 2f, (a.y + b.y) / 2f) } })
            fun Point.shaken() = if (noise == null) this else Point(x + noise.nextGaussian().toFloat() * 2.5f, y + noise.nextGaussian().toFloat() * 2.5f)
            fun Arm.shaken() = Arm(shoulder.shaken(), hand?.shaken(), elbow?.shaken())
            fun Leg.shaken() = Leg(hip.shaken(), knee?.shaken(), ankle?.shaken())
            return body.copy(left = body.left.shaken(), right = body.right.shaken(), leftLeg = body.leftLeg?.shaken(), rightLeg = body.rightLeg?.shaken(), neck = 70f * cosine(headPitch) * (1f - shoulderLift / 100f))
        }
    }
}

/** Every move done as shown counts in silence, and what is done wrong does not count and is named. */
class StrictCoachTest {
    private val rest = PoseGuide.REST

    private fun moved(limb: GuideLimb, dx: Float, dy: Float): GuideLimb {
        fun Point.moved() = Point(x + dx, y + dy)
        return GuideLimb(limb.start.moved(), limb.joint.moved(), limb.end.moved())
    }

    private fun PoseGuide.armsHanging(): PoseGuide {
        fun hang(arm: GuideLimb, at: Point) = moved(arm, at.x - arm.start.x, at.y - arm.start.y)
        return copy(leftArm = hang(rest.leftArm, leftArm.start), rightArm = hang(rest.rightArm, rightArm.start))
    }

    private fun PoseGuide.legsStill() = copy(leftLeg = rest.leftLeg, rightLeg = rest.rightLeg)

    /** The move's own common mistake, as the coach shows it, on top of the move. */
    private fun mistake(key: String): (PoseGuide) -> PoseGuide {
        val demo = requireNotNull(CoachDemos.of(key)?.mistake) { key }
        fun Point.off(a: Point, b: Point) = Point(x + b.x - a.x, y + b.y - a.y)
        fun GuideLimb.off(a: GuideLimb, b: GuideLimb) = GuideLimb(start.off(a.start, b.start), joint.off(a.joint, b.joint), end.off(a.end, b.end))
        val a = demo.right
        val b = demo.wrong
        return { g ->
            g.copy(
                leftArm = g.leftArm.off(a.leftArm, b.leftArm), rightArm = g.rightArm.off(a.rightArm, b.rightArm),
                leftLeg = g.leftLeg.off(a.leftLeg, b.leftLeg), rightLeg = g.rightLeg.off(a.rightLeg, b.rightLeg),
                torsoPitch = g.torsoPitch + b.torsoPitch - a.torsoPitch, headPitch = g.headPitch + b.headPitch - a.headPitch,
                shoulderLift = g.shoulderLift + b.shoulderLift - a.shoulderLift,
            )
        }
    }

    /** The hands and heels have counters of their own, tested with them; the chin tuck is only shown. */
    private val bodyMoves = DeskExercise.entries.filter {
        it !in DeskReliefPlanner.handSet + DeskReliefPlanner.barberSet && !MoveForms.of(it).usesHands && it.care != CareCheck.HEELS_RISE &&
            it.trackingKind !in setOf(DeskTrackingKind.FOLLOW, DeskTrackingKind.HAND_RISE, DeskTrackingKind.HAND_SWING) &&
            !it.trackingKind.name.startsWith("FINGER")
    }

    @Test
    fun `waiting in the start position through a rest does not spoil the first rep`() {
        for (move in CircuitMove.entries.filter { it.count == CircuitCount.REPS }) {
            val t = Trainee().apply { start(move) }
            val waiting = with(Trainee) { move.keys.first().guide.seen() }
            repeat(600) { t.coach.coach(0, waiting, TrackUpdate(false, false, ""), Trainee.FRAME_MS, working = false) }
            for (ms in 0 until maxOf(move.cycleMs * 3, 6_000L) step Trainee.FRAME_MS) t.see(with(Trainee) { KeyCycle.guide(move, KeyCycle.at(move, ms)).seen() })
            assertTrue("${move.name}: ${t.faults}", t.faults.isEmpty())
        }
    }

    @Test
    fun `every move done as shown counts and is not corrected, even with an unsteady camera`() {
        fun check(name: String, t: Trainee, timed: Boolean) {
            assertTrue("$name: ${t.faults}", t.faults.values.all { it <= 1 })
            if (timed) assertTrue("$name held ${t.share}", t.share > 0.95f)
            else assertTrue("$name counted ${t.counted}, approved ${t.approved}", t.counted >= 2 && t.approved >= t.counted - 1)
        }
        for (noise in listOf(null, Random(7))) {
            for (move in CircuitMove.entries) {
                check(move.name, Trainee().perform(move, noise = noise), move.count != CircuitCount.REPS)
                // Leading with the other side is as good, unless the move is for one side.
                if (!move.oneSided) check("${move.name} mirrored", Trainee().perform(move, noise = noise) { it.mirrored() }, move.count != CircuitCount.REPS)
            }
            for (ex in MorningExercise.entries) check(ex.name, Trainee().perform(ex, noise = noise), ex.trackingKind == ExerciseTrackingKind.HOLD_STRETCH)
            for (ex in bodyMoves) check(ex.name, Trainee().perform(ex, noise = noise), ex.trackingKind.holds)
            for (pose in YogaPose.entries) {
                val feedback = YogaFormCoach.coach(pose, with(Trainee) { pose.guide.seen(noise) }, Trainee.TOLERANCE, FormCheckConfig(15f, mirrored = true))
                assertTrue("${pose.name} ${feedback.form.worst}", feedback.aligned)
            }
        }
    }

    @Test
    fun `half a move, with the arms or the legs left out, does not count and is said`() {
        for (move in CircuitMove.entries) {
            val pace = MoveForms.of(move, strictSides = true).pace ?: continue
            if (move.keys.any { it.guide.view != GuideView.FRONT }) continue
            for ((part, needed, wrong) in listOf(Triple("arms", pace.arms, { g: PoseGuide -> g.armsHanging() }), Triple("legs", pace.legs, { g: PoseGuide -> g.legsStill() }))) {
                if (needed == 0f) continue
                val t = Trainee().perform(move, wrong = wrong)
                assertTrue("${move.name} without the $part counted ${t.approved} of ${t.counted}", t.approved <= 2)
                assertTrue("${move.name} without the $part held ${t.share}", t.share < 0.5f)
                assertTrue("${move.name} without the $part went unsaid", t.faults.isNotEmpty())
            }
        }
        assertTrue("fix_use_legs" in Trainee().perform(CircuitMove.JUMPING_JACK) { it.legsStill() }.faults)
        assertTrue("fix_use_legs" in Trainee().perform(CircuitMove.JOG) { it.legsStill() }.faults)
    }

    @Test
    fun `standing still in a move is noticed`() {
        for (move in CircuitMove.entries) {
            val pace = MoveForms.of(move, strictSides = true).pace ?: continue
            if (!pace.visible && !pace.bobs) continue
            val t = Trainee().perform(move) { move.keys.first().guide }
            assertTrue("${move.name} ${t.faults}", "fix_keep_moving" in t.faults)
            assertEquals(move.name, 0, t.approved)
        }
    }

    @Test
    fun `the common mistakes a camera can see are named and do not count`() {
        val named = mapOf(
            CircuitMove.JUMPING_JACK to "fix_arm_raise_left", CircuitMove.HIP_BRIDGE to "fix_hips_up", CircuitMove.MARCH to "fix_trunk_fold",
            CircuitMove.BODYWEIGHT_SQUAT to "fix_knees_out", CircuitMove.STRAIGHT_PUNCHES to "fix_neck_long", CircuitMove.PUSH_UP to "fix_body_line",
            CircuitMove.PLANK_TOE_IN_OUT to "fix_body_line", CircuitMove.BURPEE to "fix_body_line", CircuitMove.LIFT_UP to "fix_elbow_straighten_left",
            CircuitMove.PLANK to "fix_body_line", CircuitMove.PLANK_ARM_WALK to "fix_body_line",
        )
        for ((move, fault) in named) {
            val t = Trainee().perform(move, wrong = mistake(move.moveKey))
            assertTrue("${move.name} ${t.faults}", fault in t.faults)
            assertTrue("${move.name} counted ${t.approved}", t.approved <= 1 && t.share < 0.1f)
        }
    }

    @Test
    fun `a move for one side done on the other is told so`() {
        val t = Trainee().perform(CircuitMove.HOOK_KNEE_RIGHT) { it.mirrored() }
        assertEquals(0, t.approved)
        assertTrue("${t.faults}", "fix_other_side" in t.faults)
        // With the picture not mirrored nobody can say which side is meant.
        assertTrue(Trainee(FormCheckConfig(15f, mirrored = false)).perform(CircuitMove.HOOK_KNEE_RIGHT) { it.mirrored() }.approved >= 5)
    }

    @Test
    fun `rushing a squat is noticed, quick jacks are not`() {
        fun quick(move: CircuitMove): Trainee {
            val t = Trainee()
            t.start(move)
            for (ms in 0 until 6_000L step Trainee.FRAME_MS) t.see(with(Trainee) { KeyCycle.guide(move, KeyCycle.at(move, ms * 3)).seen() })
            return t
        }
        assertTrue("fix_slower" in quick(CircuitMove.BODYWEIGHT_SQUAT).faults)
        assertFalse("fix_slower" in quick(CircuitMove.JUMPING_JACK).faults)
    }

    @Test
    fun `without the strict coach a poor rep still counts`() {
        val t = Trainee(FormCheckConfig(15f, mirrored = true, strict = false)).perform(CircuitMove.JUMPING_JACK, wrong = mistake(CircuitMove.JUMPING_JACK.moveKey))
        assertEquals(t.counted, t.approved)
        assertTrue(t.counted > 5 && "fix_arm_raise_left" in t.faults)
    }

    @Test
    fun `everything the coach can find wrong has a sentence`() {
        val kinds = with(FormFault) { listOf(BODY_LINE, HIPS_UP, CHEST_UP, CURL_UP, KNEES_OUT, TRUNK_FOLD, NECK, KEEP_MOVING, WATCH_ME, OTHER_SIDE, SLOWER, USE_ARMS, USE_LEGS) }
        for (line in kinds.map { "fix_$it" } + listOf("who_left", "who_middle", "who_right")) assertNotNull(line, CoachLines.find(line))
    }
}
