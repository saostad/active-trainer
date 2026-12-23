package com.activetrainer.game.figure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Arrows point out what leads a move, and nothing else. */
class MoveTrailsTest {
    private fun trail(x: Float, y: Float, dx: Float, dy: Float) = JointTrail(floatArrayOf(x, x + dx), floatArrayOf(y, y + dy))
    private fun still(x: Float, y: Float) = trail(x, y, 0f, 0f)
    private val head = still(0f, 1.4f)
    private val hands = listOf(still(-0.5f, 0f), still(0.5f, 0f))
    private val feet = listOf(still(-0.3f, -1.6f), still(0.3f, -1.6f))
    private val knees = listOf(still(-0.3f, -0.8f), still(0.3f, -0.8f))

    private fun pick(hips: JointTrail = still(0f, 0f), hands: List<JointTrail> = this.hands, feet: List<JointTrail> = this.feet, knees: List<JointTrail> = this.knees) =
        MoveTrails.pick(MoveTrails.Joints(hips, hands, feet, knees, head))

    @Test
    fun `a lifted leg gets one arrow, at the foot`() {
        val foot = trail(-0.3f, -1.6f, 0f, 1f)
        val picked = pick(feet = listOf(foot, feet[1]), knees = listOf(trail(-0.3f, -0.8f, 0f, 0.6f), knees[1]))
        assertSame(foot, picked.single())
    }

    @Test
    fun `in a squat the hips lead and the planted feet do not`() {
        val hips = trail(0f, 0f, 0f, -0.7f)
        assertTrue(hips in pick(hips = hips))
        assertTrue(pick(hips = hips).none { it in feet })
    }

    @Test
    fun `hands moving side by side share an arrow, apart they have two`() {
        assertEquals(1, pick(hands = listOf(trail(-0.1f, 0f, 0f, 1f), trail(0.1f, 0f, 0f, 1f))).size)
        assertEquals(2, pick(hands = listOf(trail(-0.6f, 0f, -0.3f, 1f), trail(0.6f, 0f, 0.3f, 1f))).size)
    }

    @Test
    fun `a move too small to see gets none`() = assertTrue(pick(hands = listOf(trail(-0.5f, 0f, 0f, 0.1f), hands[1])).isEmpty())
}
