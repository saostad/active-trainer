package com.activetrainer.game.figure

import com.activetrainer.game.motion.DeskExercise
import com.activetrainer.game.motion.DeskReliefGuides
import com.activetrainer.game.motion.HandDemos
import com.activetrainer.game.motion.HandGuides
import com.activetrainer.game.motion.PoseGuide
import com.activetrainer.settings.DemoCoach
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * The demo figure's hands meet the way real hands do: they touch, and the fingers lace, hook and press, but no part
 * of one hand passes into the other or into the body. Each hand and the body near it are modelled as capsules sized
 * from the mesh ([HandCapsules]).
 */
@RunWith(Parameterized::class)
class HandContactTest(coach: DemoCoach) {
    private val asset = Coaches.wearing(coach)
    private val skeleton = FigureSkeleton(asset)
    private val capsules = HandCapsules(skeleton)
    private val pose = FigurePose(skeleton.boneCount)
    private val globals = FloatArray(skeleton.boneCount * 16)

    private fun posed(guide: PoseGuide): FloatArray {
        FigurePoser.fromGuide(skeleton, guide, pose)
        skeleton.globals(pose, globals)
        return globals
    }

    private fun at(bone: Int) = Mat4.translation(globals, bone * 16)

    @Test
    fun `no move passes a hand through the other hand or into the body`() {
        // Hand moves follow their own path between poses; HandDemoTest checks the whole of it.
        val failures = DeskExercise.entries.filter { HandDemos.of(it, 1_000L) == null }.flatMap { exercise ->
            BLENDS.mapNotNull { t ->
                val overlap = capsules.deepest(posed(exercise.guideA.lerp(exercise.guideB, t)))
                overlap?.takeIf { it.share > MAX_OVERLAP }
                    ?.let { "${exercise.name} at $t: ${it.a} into ${it.b} by %.1f mm (%.0f%%)".format(it.depth * 1000f, it.share * 100f) }
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun `hands that meet in a move touch`() {
        val meeting = mapOf(
            "prayer" to DeskReliefGuides.WRIST_PRAYER,
            "clasp" to HandGuides.CLASPED,
            "spider tent" to HandGuides.SPIDER_WIDE,
            "spider press" to HandGuides.SPIDER_CLOSED,
            "hook grip" to HandGuides.GRIP_LINKED,
            "hook grip pulled" to HandGuides.GRIP_PULLED,
        )
        for ((name, guide) in meeting) {
            val (pair, gap) = capsules.closestHands(posed(guide))
            assertTrue("$name: closest $pair is %.1f mm apart".format(gap * 1000f), gap <= TOUCHING)
        }
    }

    @Test
    fun `the hook grip's fingers catch each other`() {
        for (guide in listOf(HandGuides.GRIP_LINKED, HandGuides.GRIP_PULLED)) {
            posed(guide)
            // The screen-left hand's fingers curl up from below, the screen-right hand's curl down from above; each of
            // the left hand's fingers lines up with the right hand's finger on the same side of the grip.
            for (finger in 0 until 4) {
                val up = (1..3).map { at(skeleton.fingers[0][finger][it]) }
                val down = (1..3).map { at(skeleton.fingers[1][3 - finger][it]) }
                val passX = up.maxOf { it.x } - down.minOf { it.x }
                val overlapY = up.maxOf { it.y } - down.minOf { it.y }
                assertTrue("finger $finger: the hooks reach past each other (%.1f mm)".format(passX * 1000f), passX > 0.01f)
                assertTrue("finger $finger: the hooks overlap in height (%.1f mm)".format(overlapY * 1000f), overlapY > 0f)
            }
        }
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun coaches() = DemoCoach.entries

        /** Points through each move, from its first pose to its second. */
        val BLENDS = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)

        /** Flesh pressed together: overlap beyond this share of the two parts' combined thickness passes through. */
        private const val MAX_OVERLAP = 0.2f

        /** Metres: surfaces at most this far apart touch. */
        private const val TOUCHING = 0.005f
    }
}
