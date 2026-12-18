package com.activetrainer.game

import com.activetrainer.game.motion.Arm
import com.activetrainer.game.motion.MotionPose
import com.activetrainer.game.motion.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuGridTest {
    private val tuning = GridTuning(
        columnFraction = 0.38f, rowFraction = 0.28f, holdMs = 1200L, neutralMs = 220L, gapMs = 450L, centerRadius = 384f,
        scrollReachFraction = 0.74f, scrollHoldMs = 750L, scrollCooldownMs = 450L,
        canScrollLeft = false, canScrollRight = false,
    )
    private val pointer = MenuGridPointer()

    private fun pose(left: Point?, right: Point?, shift: Float = 0f) = MotionPose(
        Arm(Point(900f + shift, 400f), left?.let { Point(it.x + shift, it.y) }),
        Arm(Point(1020f + shift, 400f), right?.let { Point(it.x + shift, it.y) }),
        Point(960f + shift, 700f), 300f,
    )

    private val handsDown = pose(Point(900f, 760f), Point(1020f, 760f))
    private val pointRight = pose(Point(900f, 760f), Point(1240f, 250f))
    private val pointMiddle = pose(Point(900f, 760f), Point(1030f, 250f))
    private val pointLeft = pose(Point(680f, 250f), Point(1020f, 760f))

    private fun frame(time: Long, pose: MotionPose, distance: Float = 0f, trackId: Int = 7, customTuning: GridTuning = tuning) =
        pointer.advance(listOf(GridCandidate(trackId, pose, distance)), time, customTuning)

    private fun arm(until: Long = 300L) {
        for (t in 0L..until step 50L) assertNull(frame(t, handsDown))
    }

    @Test
    fun allThreeSessionsSitSideBySideWithoutScrolling() {
        val sessions = GameKind.entries
        assertEquals(3, sessions.size)
        assertEquals(3, MenuGrid.columnCount())
        assertFalse(MenuGrid.canScroll())
        assertEquals(GameKind.YOGA_TRAINER, MenuGrid.gameInCell(0, 0))
        assertEquals(GameKind.YOGA_FLOW, MenuGrid.gameInCell(0, 1))
        assertEquals(GameKind.MORNING_WORKOUT, MenuGrid.gameInCell(0, 2))
        assertNull(MenuGrid.gameInCell(0, 3))
    }

    @Test
    fun tapsLandOnTheCardUnderTheFinger() {
        val l = MenuGrid.LEFT
        assertEquals(GameKind.YOGA_TRAINER, MenuGrid.gameAtPoint(0f, l + 10f, MenuGrid.TOP + 10f))
        assertEquals(GameKind.YOGA_FLOW, MenuGrid.gameAtPoint(0f, l + MenuGrid.COLUMN_PITCH + 10f, MenuGrid.TOP + 10f))
        assertEquals(GameKind.MORNING_WORKOUT, MenuGrid.gameAtPoint(0f, l + 2 * MenuGrid.COLUMN_PITCH + 10f, MenuGrid.TOP + 10f))
        assertNull(MenuGrid.gameAtPoint(0f, l + MenuGrid.CARD_WIDTH + MenuGrid.COLUMN_GAP / 2f, MenuGrid.TOP + 50f))
        assertNull(MenuGrid.gameAtPoint(0f, l - 20f, MenuGrid.TOP + 50f))
    }

    @Test
    fun holdingAPointOpensEachOfTheThreeCards() {
        val cases = listOf(
            pointLeft to 0,
            pointMiddle to 1,
            pointRight to 2,
        )
        for ((p, expectedCell) in cases) {
            pointer.reset()
            arm()
            var command: GridCommand? = null
            var t = 350L
            while (command == null && t < 3000L) {
                command = frame(t, p)
                if (command == null) assertEquals(expectedCell, pointer.cell)
                t += 50L
            }
            assertEquals(GridCommand.Pick(expectedCell, 7), command)
            assertTrue(t - 50L - 350L >= tuning.holdMs)
        }
    }

    @Test
    fun gridStatusCuesDescribePointingState() {
        assertTrue(gridStatusCue(1, true, false, GameKind.YOGA_FLOW).text.contains("Lower your hands"))
        assertTrue(gridStatusCue(1, true, true, GameKind.MORNING_WORKOUT).text.contains(GameKind.MORNING_WORKOUT.title))
    }
}
