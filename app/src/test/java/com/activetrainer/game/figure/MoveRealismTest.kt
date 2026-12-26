package com.activetrainer.game.figure

import com.activetrainer.game.motion.CoachDemos
import com.activetrainer.game.motion.DemoReel
import com.activetrainer.game.motion.DeskExercise
import com.activetrainer.game.motion.HandDemos
import com.activetrainer.game.motion.StageProp
import com.activetrainer.game.motion.poseOn
import com.activetrainer.settings.DemoCoach
import kotlin.math.hypot
import kotlin.math.max
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Every demonstrated move obeys the floor and gravity, and reddens the muscles that are working at that moment. */
@RunWith(Parameterized::class)
class MoveRealismTest(coach: DemoCoach) {
    private val asset = Coaches.wearing(coach)
    private val skeleton = FigureSkeleton(asset)
    private val from = FigurePose(skeleton.boneCount)
    private val to = FigurePose(skeleton.boneCount)
    private val pose = FigurePose(skeleton.boneCount)
    private val globals = FloatArray(skeleton.boneCount * 16)
    private val skin = FigureSkin(asset)
    private val positions = FloatArray(asset.vertexCount * 3)
    private val normals = FloatArray(asset.vertexCount * 3)
    private var before: MuscleEffort? = null

    @Before
    fun measureEffort() {
        before = DemoFigure.effort
        DemoFigure.effort = MuscleEffort(skeleton)
    }

    @After
    fun restore() {
        DemoFigure.effort = before
    }

    /** Arms that sweep along the mat on purpose, and feet that trail back once the arms carry the body. */
    private val GLIDING = setOf("relief.BACK_ANGELS", "relief.CHAIR_RELEASE", "relief.BAR_HANG")

    private fun reel(name: String) = DemoReel.all.single { it.name == name }

    // ---- Floor and balance ----------------------------------------------------------------------------------------

    private class Moment(val joints: List<Vec3>, val weight: Vec3, val upright: Boolean)

    private val joints = listOf(
        "right hand" to skeleton.hand[0], "left hand" to skeleton.hand[1],
        "right toes" to skeleton.ball[0], "left toes" to skeleton.ball[1],
    )

    private fun lowestSkin(): Float {
        skin.skin(globals, positions, normals, relax = false)
        return asset.solid.minOf { positions[it * 3 + 1] }
    }

    /** The body through one cycle, standing on the floor the way the stage draws it. */
    private fun cycle(reel: DemoReel, samples: Int): List<Moment> = List(samples) { i ->
        val demo = reel.at(reel.durationMs * i / samples)
        demo.poseOn(skeleton, from, to, pose)
        skeleton.globals(pose, globals)
        val lift = if (demo.clip == null) lowestSkin() - pose.clearance else 0f
        fun at(bone: Int) = Mat4.translation(globals, bone * 16).let { Vec3(it.x, it.y - lift, it.z) }
        Moment(
            joints.map { at(it.second) }, Footing.weightOf(skeleton, globals),
            // Sitting on the mat, the seat carries the weight.
            upright = (at(skeleton.neck) - at(skeleton.pelvis)).normalized().y > 0.7f && at(skeleton.pelvis).y > SEATED,
        )
    }

    /** The move takes its weight on the floor alone: no wall to lean on, no seat, no hands filling the picture. */
    private fun standsOnFloor(reel: DemoReel) = reel.at(0L).let { it.hands == null && it.from.prop?.kind != StageProp.Kind.WALL }

    /** The hands and feet that move along the floor while they rest on it. */
    private fun slides(reel: DemoReel, samples: Int): List<String> {
        val moments = cycle(reel, samples)
        return joints.indices.mapNotNull { j ->
            val track = moments.map { it.joints[j] }
            // Flat on the floor: at the lowest this joint gets, if that is where a palm or a ball of the foot rests.
            val rest = track.minOf { it.y }
            if (rest > (if (j < 2) PALM_DOWN else BALL_DOWN)) return@mapNotNull null
            var worst = 0f
            var start = -1
            for (i in track.indices) {
                if (track[i].y > rest + PLANTED) {
                    start = -1
                    continue
                }
                if (start < 0) start = i
                for (k in start until i) worst = max(worst, hypot(track[i].x - track[k].x, track[i].z - track[k].z))
            }
            if (worst > SLIDE) "${reel.name}: ${joints[j].first} slides ${(worst * 100).toInt()} cm" else null
        }
    }

    @Test
    fun `a hand or foot on the floor stays where it is planted`() {
        // A quick step can fall between two samples, so a slide is looked at again more closely.
        val sliding = DemoReel.all.filter(::standsOnFloor).filter { it.name !in GLIDING }.filter { slides(it, SAMPLES).isNotEmpty() }
        assertEquals(emptyList<String>(), sliding.flatMap { slides(it, SAMPLES * 5) })
    }

    @Test
    fun `a standing body keeps its weight over its feet`() {
        val falls = DemoReel.all.filter(::standsOnFloor).mapNotNull { reel ->
            val worst = cycle(reel, SAMPLES).filter { it.upright }.maxOfOrNull { m ->
                val feet = m.joints.drop(2).filter { it.y < 0.07f }
                if (feet.isEmpty()) 0f
                else max(feet.minOf { it.x } - m.weight.x, m.weight.x - feet.maxOf { it.x })
            } ?: 0f
            if (worst > TIPPING) "${reel.name}: ${(worst * 100).toInt()} cm off" else null
        }
        assertEquals(emptyList<String>(), falls)
    }

    @Test
    fun `the standing heel stays down through a front kick`() {
        val kick = reel("circuit.FRONT_KICK_TOE_TOUCH").at(0L)
        kick.poseOn(skeleton, from, to, pose)
        skeleton.globals(pose, globals)
        fun y(bone: Int) = Mat4.translation(globals, bone * 16).y
        val standing = if (y(skeleton.ball[0]) < y(skeleton.ball[1])) 0 else 1
        val flat = FigurePose(skeleton.boneCount).also { FigurePoser.fromGuide(skeleton, com.activetrainer.game.motion.PoseGuide.REST, it) }
        val rise = y(skeleton.foot[standing]) - y(skeleton.ball[standing])
        skeleton.globals(flat, globals)
        assertEquals(y(skeleton.foot[standing]) - y(skeleton.ball[standing]), rise, 0.02f)
    }

    @Test
    fun `the towel stays under the knee through a short arc`() {
        for (name in listOf("relief.SHORT_ARC_QUAD_RIGHT", "relief.SHORT_ARC_QUAD_LEFT")) {
            val reel = reel(name)
            for (i in 0 until SAMPLES) {
                val demo = reel.at(reel.durationMs * i / SAMPLES)
                assertEquals("$name at $i", StageProp.Kind.ROLL, (demo.from.prop ?: demo.to.prop)?.kind)
            }
        }
    }

    // ---- Working muscles ------------------------------------------------------------------------------------------

    /** How red [group] is on the figure's right (0) or left (1). */
    private fun ExerciseMuscles.on(group: MuscleGroup, side: Int): Float =
        (primary + secondary).filter { it.group == group && (it.side == MuscleSide.BOTH || (it.side == MuscleSide.LEFT) == (side == 1)) }.maxOf { it.effort }

    private fun DemoReel.efforts() = List(SAMPLES) { at(durationMs * it / SAMPLES).muscles }

    @Test
    fun `every main muscle of every move gets its moment of full red`() {
        val dull = DemoReel.all.filter { it.at(0L).handDemo == null }.flatMap { reel ->
            val efforts = reel.efforts()
            efforts.first().primary.map { it.group }.distinct().mapNotNull { group ->
                val most = efforts.maxOf { m -> m.primary.filter { it.group == group }.maxOf { it.effort } }
                if (most < 0.75f) "${reel.name}: $group only reaches $most" else null
            }
        }
        assertEquals(emptyList<String>(), dull)
    }

    @Test
    fun `marching loads the thigh of the standing leg and the hip of the lifted one`() {
        for (name in listOf("circuit.MARCH", "workout.WARMUP_MARCH", "workout.HIGH_KNEES", "circuit.A_SKIP")) {
            val reel = reel(name)
            for (half in 0..1) {
                val demo = reel.at(reel.durationMs * half / 2)
                demo.poseOn(skeleton, from, to, pose)
                skeleton.globals(pose, globals)
                fun y(side: Int) = Mat4.translation(globals, skeleton.ball[side] * 16).y
                val stance = if (y(0) < y(1)) 0 else 1
                val muscles = demo.muscles
                assertTrue("$name thigh", muscles.on(MuscleGroup.QUADS, stance) > muscles.on(MuscleGroup.QUADS, 1 - stance) + 0.3f)
                assertTrue("$name calf", muscles.on(MuscleGroup.CALVES, stance) > muscles.on(MuscleGroup.CALVES, 1 - stance) + 0.3f)
                assertTrue("$name hip", muscles.on(MuscleGroup.HIP_FLEXORS, 1 - stance) > muscles.on(MuscleGroup.HIP_FLEXORS, stance) + 0.5f)
            }
        }
    }

    @Test
    fun `the thighs redden as a squat goes down`() {
        val efforts = reel("circuit.BODYWEIGHT_SQUAT").efforts().map { it.on(MuscleGroup.QUADS, 0) }
        assertTrue("standing ${efforts.min()}", efforts.min() < 0.3f)
        assertTrue("at the bottom ${efforts.max()}", efforts.max() > 0.95f)
    }

    @Test
    fun `the middle of the body holds a plank up the whole time`() {
        for (name in listOf("circuit.PLANK", "circuit.PLANK_ARM_WALK", "circuit.PLANK_TOE_IN_OUT")) {
            for (muscles in reel(name).efforts()) assertTrue(name, muscles.on(MuscleGroup.ABS, 0) > 0.8f)
        }
    }

    @Test
    fun `hands redden as they press and pale as they let go`() {
        for (move in DeskExercise.entries) {
            val demo = HandDemos.of(move, 1_000L) ?: continue
            val loads = List(SAMPLES) { demo.loopAt(demo.cycleMs * it / SAMPLES).load }
            assertEquals("$move at its hardest", 1f, loads.max(), 0.01f)
            assertTrue("$move at rest", loads.min() < 0.8f)
        }
    }

    @Test
    fun `the right way beside a mistake is the move as it is demonstrated`() {
        val demo = checkNotNull(CoachDemos.of("circuit:FRONT_KICK_TOE_TOUCH"))
        val right = checkNotNull(demo.mistake).right
        val reel = reel("circuit.FRONT_KICK_TOE_TOUCH")
        val shown = List(SAMPLES) { reel.at(reel.durationMs * it / SAMPLES) }.flatMap { listOf(it.from, it.to) }
        assertTrue(shown.any { it.leftArm == right.leftArm && it.rightArm == right.rightArm && it.leftLeg == right.leftLeg })
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun coaches() = DemoCoach.entries

        private const val SAMPLES = 48

        /** How low (metres) the wrist or the ball of the foot is when the hand or foot is down. */
        private const val PALM_DOWN = 0.095f
        private const val BALL_DOWN = 0.05f

        /** The pelvis (metres) at most this high: sitting on the mat. */
        private const val SEATED = 0.25f

        /** Lifted this much (metres), it is on its way. */
        private const val PLANTED = 0.008f

        /** The most (metres) a planted hand or foot may drift. */
        private const val SLIDE = 0.04f

        /** The most (metres) the weight may leave the feet sideways: a step to the side falls toward the foot about to land. */
        private const val TIPPING = 0.13f
    }
}
