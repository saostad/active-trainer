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
    private val pointTopLeft = pose(Point(760f, 250f), Point(1020f, 760f))
    private val pointTopRight = pose(Point(900f, 760f), Point(1160f, 250f))
    private val pointBottomLeft = pose(Point(760f, 520f), Point(1020f, 760f))
    private val pointBottomRight = pose(Point(900f, 760f), Point(1160f, 520f))

    private fun frame(time: Long, pose: MotionPose, distance: Float = 0f, trackId: Int = 7, customTuning: GridTuning = tuning) =
        pointer.advance(listOf(GridCandidate(trackId, pose, distance)), time, customTuning)

    private fun arm(until: Long = 300L) {
        for (t in 0L..until step 50L) assertNull(frame(t, handsDown))
    }

    @Test
    fun fifteenSessionsScrollAcrossATwoByTwoGrid() {
        val sessions = GameKind.entries
        assertEquals(15, sessions.size)
        assertEquals(8, MenuGrid.columnCount())
        assertEquals(6, MenuGrid.maxFirstColumn())
        assertTrue(MenuGrid.canScroll())
        assertEquals(GameKind.YOGA_TRAINER, MenuGrid.gameInCell(0, 0))
        assertEquals(GameKind.MORNING_WORKOUT, MenuGrid.gameInCell(0, 1))
        assertEquals(GameKind.YOGA_FLOW, MenuGrid.gameInCell(0, 2))
        assertEquals(GameKind.DESK_RELIEF, MenuGrid.gameInCell(0, 3))
        assertNull(MenuGrid.gameInCell(0, 4))
        // Scrolled one column, the two hand routines show beside Morning Workout and Desk Relief.
        assertEquals(GameKind.MORNING_WORKOUT, MenuGrid.gameInCell(1, 0))
        assertEquals(GameKind.HAND_CARE, MenuGrid.gameInCell(1, 1))
        assertEquals(GameKind.DESK_RELIEF, MenuGrid.gameInCell(1, 2))
        assertEquals(GameKind.BARBER_HANDS, MenuGrid.gameInCell(1, 3))
        // Knee care and the three circuits share a page.
        assertEquals(GameKind.KNEE_CARE, MenuGrid.gameInCell(3, 0))
        assertEquals(GameKind.LOW_IMPACT_CARDIO, MenuGrid.gameInCell(3, 1))
        assertEquals(GameKind.FULL_BODY_BURN, MenuGrid.gameInCell(3, 2))
        assertEquals(GameKind.BACK_CORE, MenuGrid.gameInCell(3, 3))
        assertEquals(2, MenuGrid.firstColumnShowing(GameKind.KNEE_CARE, 0))
        // The care sessions and the heart session, and then the full-body stretch on its own.
        assertEquals(GameKind.NECK_CARE, MenuGrid.gameInCell(5, 0))
        assertEquals(GameKind.VEIN_CARE, MenuGrid.gameInCell(5, 1))
        assertEquals(GameKind.DISC_CARE, MenuGrid.gameInCell(5, 2))
        assertEquals(GameKind.HEART_HEALTH, MenuGrid.gameInCell(5, 3))
        // The grid wraps round, so the last column is one step to the left of the first.
        assertEquals(-1, MenuGrid.firstColumnShowing(GameKind.BODY_STRETCH, 0))
        assertEquals(GameKind.BODY_STRETCH, MenuGrid.gameInCell(-1, 0))
        assertNull(MenuGrid.gameInCell(-1, 2))
    }

    @Test
    fun tapsLandOnEachOfTheFourCards() {
        val l = MenuGrid.LEFT
        assertEquals(GameKind.YOGA_TRAINER, MenuGrid.gameAtPoint(0f, l + 20f, MenuGrid.TOP + 20f))
        assertEquals(GameKind.YOGA_FLOW, MenuGrid.gameAtPoint(0f, l + 20f, MenuGrid.TOP + MenuGrid.ROW_PITCH + 20f))
        assertEquals(GameKind.MORNING_WORKOUT, MenuGrid.gameAtPoint(0f, l + MenuGrid.COLUMN_PITCH + 20f, MenuGrid.TOP + 20f))
        assertEquals(GameKind.DESK_RELIEF, MenuGrid.gameAtPoint(0f, l + MenuGrid.COLUMN_PITCH + 20f, MenuGrid.TOP + MenuGrid.ROW_PITCH + 20f))
        assertNull(MenuGrid.gameAtPoint(0f, l + MenuGrid.CARD_WIDTH + MenuGrid.COLUMN_GAP / 2f, MenuGrid.TOP + 50f))
        assertNull(MenuGrid.gameAtPoint(0f, l - 20f, MenuGrid.TOP + 50f))
    }

    @Test
    fun holdingAPointOpensEachOfTheFourCards() {
        val cases = listOf(
            pointTopLeft to 0,
            pointTopRight to 1,
            pointBottomLeft to 2,
            pointBottomRight to 3,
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
        assertTrue(gridStatusCue(1, true, false, GameKind.DESK_RELIEF).text.contains("Lower your hands"))
        assertTrue(gridStatusCue(1, true, true, GameKind.DESK_RELIEF).text.contains(GameKind.DESK_RELIEF.title))
    }
}
