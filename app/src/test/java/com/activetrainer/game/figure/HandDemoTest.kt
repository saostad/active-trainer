package com.activetrainer.game.figure

import com.activetrainer.game.motion.DeskExercise
import com.activetrainer.game.motion.HandDemo
import com.activetrainer.game.motion.HandDemos
import com.activetrainer.game.motion.HandFrame
import com.activetrainer.game.motion.HandGuides
import com.activetrainer.game.motion.HandRoutine
import com.activetrainer.settings.DemoCoach
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** The hand demonstrations over their whole loop, not only at the poses they stop in. */
@RunWith(Parameterized::class)
class HandDemoTest(coach: DemoCoach) {
    private val skeleton = FigureSkeleton(
        Coaches.wearing(coach),
    )
    private val capsules = HandCapsules(skeleton)
    private val pose = FigurePose(skeleton.boneCount)
    private val globals = FloatArray(skeleton.boneCount * 16)

    private fun pose(frame: HandFrame) {
        FigurePoser.fromGuide(skeleton, frame.guide, pose)
        skeleton.globals(pose, globals)
    }

    private fun at(bone: Int) = Mat4.translation(globals, bone * 16)

    private fun demo(exercise: DeskExercise): HandDemo = requireNotNull(HandDemos.of(exercise, 1_000L))

    /** Every moment of the loop, and of the way in when there is one. */
    private fun HandDemo.moments(): List<HandFrame> =
        (0 until cycleMs step 40L).map { loopAt(it) } + if (entry == null) emptyList() else (0..10).map { entering(it / 10f) }

    @Test
    fun `no hand passes through the other anywhere in a demonstration`() {
        for (exercise in HandRoutine.entries.flatMap { it.moves }) demo(exercise).moments().forEachIndexed { i, frame ->
            pose(frame)
            val overlap = capsules.deepest(globals) ?: return@forEachIndexed
            assertTrue("$exercise moment $i: ${overlap.a} into ${overlap.b} by ${overlap.share}", overlap.share <= 0.2f)
        }
    }

    @Test
    fun `spider fingers keep all five fingertips together the whole time`() {
        for ((i, frame) in demo(DeskExercise.SPIDER_FINGER_PRESS).moments().withIndex()) {
            pose(frame)
            for (finger in 0 until 5) {
                val gap = (at(skeleton.fingers[0][finger].last()) - at(skeleton.fingers[1][finger].last())).length
                assertTrue("moment $i finger $finger: the last joints are %.1f mm apart".format(gap * 1000f), gap < 0.05f)
            }
        }
    }

    @Test
    fun `hands work on the table, never through it`() {
        val demo = demo(DeskExercise.TABLE_HOOK_PRESS)
        val table = requireNotNull(demo.table)
        for ((i, frame) in demo.moments().withIndex()) {
            pose(frame)
            for (side in 0..1) {
                // The last joint sits on the skin of the fingertip, so resting on the table puts it at the table's height.
                val lowest = skeleton.fingers[side].flatMap { it.asList() }.minOf { at(it).y } - table
                assertTrue("moment $i: the lowest finger joint is %.1f mm over the table".format(lowest * 1000f), lowest in -0.001f..0.008f)
            }
        }
    }

    @Test
    fun `the view holds every joint of the hands for the whole demonstration`() {
        val framing = HandFraming(skeleton)
        for (exercise in HandRoutine.entries.flatMap { it.moves }) {
            val demo = demo(exercise)
            val box = framing.of(demo)
            val lens = box.lens(100f, 200f, 1068f, 660f)
            val view = HandView(skeleton, demo.camera)
            for ((i, frame) in demo.moments().withIndex()) {
                pose(frame)
                for (side in 0..1) for (bone in skeleton.fingers[side].flatMap { it.asList() }) {
                    val p = view.place(at(bone))
                    assertTrue("$exercise moment $i: a finger leaves the view", lens.x(p.x) in 100f..1068f && lens.y(p.y) in 200f..660f)
                }
            }
            assertTrue("$exercise: the hands fill the view", (box.right - box.left) * lens.scale > 900f || (box.top - box.bottom) * lens.scale > 440f)
        }
    }

    @Test
    fun `pulling draws the hands apart and pressing keeps the hook`() {
        val grip = demo(DeskExercise.HOOK_GRIP_PULL)
        fun wrists(frame: HandFrame): Float {
            pose(frame)
            return (at(skeleton.hand[1]) - at(skeleton.hand[0])).length
        }
        assertTrue(wrists(grip.holding(1)) > wrists(grip.holding(0)))
        assertEquals(1f, grip.holding(1).effort, 0f)
        assertEquals(0f, grip.holding(0).effort, 0f)
        assertEquals(HandGuides.TABLE_PRESS, demo(DeskExercise.TABLE_HOOK_PRESS).holding(2).guide)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun coaches() = DemoCoach.entries
    }
}
