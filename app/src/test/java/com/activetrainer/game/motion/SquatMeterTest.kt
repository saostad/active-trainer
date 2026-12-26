package com.activetrainer.game.motion

import com.activetrainer.settings.AppSettings
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Test

/** Squats as a camera really sees them: a body in metres, filmed from the front or the side, high or low. */
class SquatMeterTest {
    private data class Spot(val x: Float, val y: Float, val z: Float)

    /** A camera [height] metres up and [distance] away, tilted down by [tilt] degrees; [turn] is how far the person turns from facing it. */
    private data class Camera(val height: Float, val distance: Float = 2.4f, val tilt: Float = 0f, val turn: Float = 0f)

    /**
     * A person of ordinary build with the hips [down] metres below standing, the knees forward and the hips back to
     * match, bowing [bow] degrees and standing [step] metres nearer the camera. [feet] is how wide the feet are.
     */
    private fun film(camera: Camera, down: Float = 0f, bow: Float = down * 90f, step: Float = 0f, feet: Float = 0.32f): MotionPose {
        val back = down * 0.55f
        fun rad(deg: Float) = deg * PI.toFloat() / 180f
        val hipY = 0.90f - down
        val shoulderY = hipY + 0.50f * cos(rad(bow))
        val shoulderZ = 0.50f * sin(rad(bow)) - back
        fun see(x: Float, y: Float, z: Float): Point {
            val turned = Spot(x * cos(rad(camera.turn)) + z * sin(rad(camera.turn)), y, z * cos(rad(camera.turn)) - x * sin(rad(camera.turn)))
            val away = camera.distance - step - turned.z
            val below = camera.height - turned.y
            val depth = away * cos(rad(camera.tilt)) + below * sin(rad(camera.tilt))
            val low = below * cos(rad(camera.tilt)) - away * sin(rad(camera.tilt))
            return Point(960f + 1000f * turned.x / depth, 540f + 1000f * low / depth)
        }
        fun arm(side: Int) = Arm(see(side * 0.18f, shoulderY, shoulderZ), see(side * 0.15f, shoulderY - 0.1f, shoulderZ + 0.45f), see(side * 0.2f, shoulderY - 0.1f, shoulderZ + 0.2f))
        fun leg(side: Int) = Leg(
            see(side * 0.10f, hipY, -back),
            see(side * (0.10f + feet / 2f) / 2f, 0.48f - down * 0.12f, down * 0.75f),
            see(side * feet / 2f, 0.08f, 0f),
        )
        val hips = see(0f, hipY, -back)
        val left = arm(-1)
        val right = arm(1)
        return MotionPose(left, right, hips, hips.y - (left.shoulder.y + right.shoulder.y) / 2f, leg(-1), leg(1))
    }

    private fun squats(detector: ExerciseRepDetector, reps: Int = 3, pose: (Float) -> MotionPose): Int {
        var counted = 0
        fun see(share: Float) { if (detector.update(FRAME_MS, pose(share), TOLERANCE).repAdded) counted++ }
        repeat(30) { see(0f) }
        repeat(reps) {
            for (i in 0..60) see((1f - cos(i / 60f * 2f * PI.toFloat())) / 2f)
            repeat(10) { see(0f) }
        }
        return counted
    }

    private fun detector() = ExerciseRepDetector(MorningExercise.SQUATS)

    private val fromTheFront = listOf(
        Camera(height = 0.6f), Camera(height = 1.0f), Camera(height = 1.8f, tilt = 20f), Camera(height = 2.0f, distance = 2.0f, tilt = 25f),
    )

    @Test
    fun `squats count facing the camera, side-on and in between, whatever the camera height`() {
        for (camera in fromTheFront) for (turn in listOf(0f, 45f, 90f)) for (down in listOf(0.22f, 0.40f)) {
            val seen = camera.copy(turn = turn)
            assertEquals("$seen down $down", 3, squats(detector()) { film(seen, down * it) })
        }
    }

    @Test
    fun `a wide stance that never looks fully upright still counts`() {
        for (camera in fromTheFront) {
            assertEquals("$camera", 3, squats(detector()) { film(camera, 0.35f * it, feet = 0.75f) })
        }
        // Measured on a real person facing the camera: standing tall, hip to knee was only 0.65 of the trunk.
        fun seen(low: Float) = facing(shoulder = 336f + 210f * low, hip = 553f + 149f * low, knee = 694f + 16f * low, ankle = 836f)
        assertEquals(3, squats(detector()) { seen(it) })
    }

    @Test
    fun `quick squats that stop short of standing tall count, pulses at the bottom do not`() {
        for (camera in fromTheFront) {
            fun counted(top: Float, bottom: Float): Int {
                val detector = detector()
                var reps = 0
                repeat(30) { detector.update(FRAME_MS, film(camera), TOLERANCE) }
                for (i in 0 until 5 * 40) {
                    val low = if (i < 20) i / 20f else top + (1f - top) * (1f + cos((i - 20) / 40f * 2f * PI.toFloat())) / 2f
                    if (detector.update(FRAME_MS, film(camera, bottom * low), TOLERANCE).repAdded) reps++
                }
                return reps
            }
            assertEquals("$camera quick", 5, counted(top = 0.17f, bottom = 0.40f))
            assertEquals("$camera pulses", 0, counted(top = 0.70f, bottom = 0.40f))
        }
    }

    @Test
    fun `squats count with the feet out of the picture`() {
        for (camera in fromTheFront) {
            assertEquals("$camera", 3, squats(detector()) { film(camera, 0.40f * it).run { copy(leftLeg = leftLeg?.copy(ankle = null, foot = null), rightLeg = rightLeg?.copy(ankle = null, foot = null)) } })
        }
    }

    @Test
    fun `bowing, stepping about and small dips are not squats`() {
        for (camera in fromTheFront) for (turn in listOf(0f, 90f)) {
            val seen = camera.copy(turn = turn)
            assertEquals("$seen bow", 0, squats(detector()) { film(seen, bow = 60f * it) })
            assertEquals("$seen step in", 0, squats(detector()) { film(seen, step = 0.5f * it) })
            assertEquals("$seen step back", 0, squats(detector()) { film(seen, step = -0.6f * it) })
            assertEquals("$seen dip", 0, squats(detector()) { film(seen, down = 0.04f * it) })
        }
    }

    @Test
    fun `someone who starts low or moves further off is learned again`() {
        val camera = Camera(height = 1.0f)
        val seated = detector()
        repeat(60) { seated.update(FRAME_MS, film(camera, 0.40f), TOLERANCE) }
        assertEquals("starting low", 3, squats(seated) { film(camera, 0.40f * it) })

        for (view in fromTheFront) for (step in listOf(-1.2f, 0.7f)) {
            val moved = detector()
            repeat(60) { moved.update(FRAME_MS, film(view), TOLERANCE) }
            assertEquals("$view moved $step", 3, squats(moved) { film(view, 0.40f * it, step = step) })
        }
    }

    @Test
    fun `the chair squats and the circuit squats count facing the camera too`() {
        for (camera in fromTheFront) {
            val desk = DeskExerciseDetector(DeskExercise.DESK_CHAIR_SQUATS)
            val circuits = CircuitMove.entries.filter { it.squatKey != null }.associateWith { CircuitDetector(it) }
            var chair = 0
            val reps = HashMap<CircuitMove, Int>()
            for (i in 0 until 60 * 4) {
                // Standing first, then three squats.
                val low = if (i < 60) 0f else (1f - cos(i / 60f * 2f * PI.toFloat())) / 2f
                val pose = film(camera, 0.30f * low)
                if (desk.update(FRAME_MS, pose, TOLERANCE).repAdded) chair++
                for ((move, detector) in circuits) if (detector.update(FRAME_MS, pose, TOLERANCE).repAdded) reps.merge(move, 1, Int::plus)
            }
            assertEquals("$camera chair", 3, chair)
            for (move in circuits.keys) assertEquals("$camera $move", 3, reps[move])
        }
    }

    @Test
    fun `leaning forward in a side-on squat is not called a side bend`() {
        fun faults(turn: Float, tip: Float): Int {
            val schedule = listOf(ScheduledWorkoutStep(0, MorningExercise.SQUATS, workMs = 60_000L, restMs = 0L))
            val logic = MorningWorkoutLogic(schedule, TOLERANCE, playerCount = 1, form = FormCheckConfig(15f, mirrored = true, strict = false))
            fun see(low: Float) {
                val pose = film(Camera(height = 1.0f, turn = turn), 0.40f * low)
                fun Point.tipped() = copy(x = x + tip * pose.torsoHeight * low)
                logic.advance(FRAME_MS, mapOf(0 to pose.copy(left = pose.left.copy(shoulder = pose.left.shoulder.tipped()), right = pose.right.copy(shoulder = pose.right.shoulder.tipped()))))
            }
            repeat(20) { see(0f) }
            for (i in 0..60) see((1f - cos(i / 60f * 2f * PI.toFloat())) / 2f)
            repeat(60) { see(0f) }
            assertEquals("turn $turn", 1, logic.totalReps[0])
            return logic.formCoach.judgedReps[0] - logic.formCoach.goodReps[0]
        }
        assertEquals("side-on", 0, faults(turn = 90f, tip = 0f))
        assertEquals("facing", 0, faults(turn = 0f, tip = 0f))
        assertEquals("tipping sideways", 1, faults(turn = 0f, tip = 0.6f))
    }

    @Test
    fun `the depth setting decides how low is low enough`() {
        val camera = Camera(height = 1.0f)
        fun counted(percent: Float) = squats(ExerciseRepDetector(MorningExercise.SQUATS, percent / 100f)) { film(camera, 0.20f * it) }
        assertEquals(3, counted(AppSettings().squatDepthPercent))
        assertEquals(0, counted(35f))
    }

    private fun facing(shoulder: Float, hip: Float, knee: Float, ankle: Float): MotionPose {
        fun arm(side: Int) = Arm(Point(960f + side * 70f, shoulder), Point(960f + side * 30f, shoulder + 40f), Point(960f + side * 80f, shoulder + 60f))
        fun leg(side: Int) = Leg(Point(960f + side * 40f, hip), Point(960f + side * 80f, knee), Point(960f + side * 100f, ankle))
        return MotionPose(arm(-1), arm(1), Point(960f, hip), hip - shoulder, leg(-1), leg(1))
    }

    private companion object {
        const val FRAME_MS = 33L
        const val TOLERANCE = 0.3f
    }
}
