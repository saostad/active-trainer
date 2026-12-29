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
    fun sixteenSessionsScrollAcrossATwoByTwoGrid() {
        val sessions = GameKind.entries
        assertEquals(16, sessions.size)
        assertEquals(8, MenuGrid.columnCount())
        assertEquals(6, MenuGrid.maxFirstColumn())
        assertTrue(MenuGrid.canScroll())
        assertEquals(GameKind.YOGA_TRAINER, MenuGrid.cardInCell(0, 0, GameKind.entries))
        assertEquals(GameKind.MORNING_WORKOUT, MenuGrid.cardInCell(0, 1, GameKind.entries))
        assertEquals(GameKind.YOGA_FLOW, MenuGrid.cardInCell(0, 2, GameKind.entries))
        assertEquals(GameKind.DESK_RELIEF, MenuGrid.cardInCell(0, 3, GameKind.entries))
        assertNull(MenuGrid.cardInCell(0, 4, GameKind.entries))
        // Scrolled one column, the two hand routines show beside Morning Workout and Desk Relief.
        assertEquals(GameKind.MORNING_WORKOUT, MenuGrid.cardInCell(1, 0, GameKind.entries))
        assertEquals(GameKind.HAND_CARE, MenuGrid.cardInCell(1, 1, GameKind.entries))
        assertEquals(GameKind.DESK_RELIEF, MenuGrid.cardInCell(1, 2, GameKind.entries))
        assertEquals(GameKind.BARBER_HANDS, MenuGrid.cardInCell(1, 3, GameKind.entries))
        // Knee care and the three circuits share a page.
        assertEquals(GameKind.KNEE_CARE, MenuGrid.cardInCell(3, 0, GameKind.entries))
        assertEquals(GameKind.LOW_IMPACT_CARDIO, MenuGrid.cardInCell(3, 1, GameKind.entries))
        assertEquals(GameKind.FULL_BODY_BURN, MenuGrid.cardInCell(3, 2, GameKind.entries))
        assertEquals(GameKind.BACK_CORE, MenuGrid.cardInCell(3, 3, GameKind.entries))
        assertEquals(2, MenuGrid.firstColumnShowing(GameKind.KNEE_CARE, 0))
        // The care sessions and the heart session, and then the full-body stretch on its own.
        assertEquals(GameKind.NECK_CARE, MenuGrid.cardInCell(5, 0, GameKind.entries))
        assertEquals(GameKind.VEIN_CARE, MenuGrid.cardInCell(5, 1, GameKind.entries))
        assertEquals(GameKind.DISC_CARE, MenuGrid.cardInCell(5, 2, GameKind.entries))
        assertEquals(GameKind.HEART_HEALTH, MenuGrid.cardInCell(5, 3, GameKind.entries))
        // The grid wraps round, so the last column is one step to the left of the first.
        assertEquals(-1, MenuGrid.firstColumnShowing(GameKind.BODY_STRETCH, 0))
        assertEquals(GameKind.BODY_STRETCH, MenuGrid.cardInCell(-1, 0, GameKind.entries))
        assertEquals(GameKind.ADVANCED_YOGA, MenuGrid.cardInCell(-1, 2, GameKind.entries))
    }

    @Test
    fun fewSuitableSessionsStandSideBySideAndDoNotScroll() {
        val few = listOf(GameKind.DESK_RELIEF, GameKind.HAND_CARE, GameKind.BARBER_HANDS)
        assertFalse(MenuGrid.canScroll(few.size))
        assertEquals(few + null, (0 until MenuGrid.CELLS).map { MenuGrid.cardInCell(0, it, few) })
        assertEquals(few[1], MenuGrid.cardAtPoint(0f, MenuGrid.LEFT + MenuGrid.COLUMN_PITCH + 20f, MenuGrid.TOP + 20f, few))
        assertNull(MenuGrid.cardInCell(1, 1, few))
        assertEquals(0, MenuGrid.firstColumnShowing(GameKind.BARBER_HANDS, 0, few))
    }

    @Test
    fun tapsLandOnEachOfTheFourCards() {
        val l = MenuGrid.LEFT
        assertEquals(GameKind.YOGA_TRAINER, MenuGrid.cardAtPoint(0f, l + 20f, MenuGrid.TOP + 20f, GameKind.entries))
        assertEquals(GameKind.YOGA_FLOW, MenuGrid.cardAtPoint(0f, l + 20f, MenuGrid.TOP + MenuGrid.ROW_PITCH + 20f, GameKind.entries))
        assertEquals(GameKind.MORNING_WORKOUT, MenuGrid.cardAtPoint(0f, l + MenuGrid.COLUMN_PITCH + 20f, MenuGrid.TOP + 20f, GameKind.entries))
        assertEquals(GameKind.DESK_RELIEF, MenuGrid.cardAtPoint(0f, l + MenuGrid.COLUMN_PITCH + 20f, MenuGrid.TOP + MenuGrid.ROW_PITCH + 20f, GameKind.entries))
        assertNull(MenuGrid.cardAtPoint(0f, l + MenuGrid.CARD_WIDTH + MenuGrid.COLUMN_GAP / 2f, MenuGrid.TOP + 50f, GameKind.entries))
        assertNull(MenuGrid.cardAtPoint(0f, l - 20f, MenuGrid.TOP + 50f, GameKind.entries))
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

    /** A right hand [out] from its shoulder and [down] from it, in trunk heights; the other hangs. */
    private fun right(out: Float, down: Float) = pose(Point(900f, 760f), Point(1020f + out * 300f, 400f + down * 300f))
    private val scrolls = tuning.copy(canScroll = true)

    /** Holds [pose] from [from] until something happens or [until]; returns it with its time. */
    private fun hold(pose: MotionPose, from: Long, until: Long = from + 3000L, tuning: GridTuning = scrolls): Pair<GridCommand?, Long> {
        for (t in from..until step 50L) frame(t, pose, customTuning = tuning)?.let { return it to t }
        return null to until
    }

    @Test
    fun aStraightArmPointsAtTheCardsAboveAndBelowTheArrow() {
        // The arm fully out, 25 degrees up or down: on a card. Level: on the arrow.
        val cases = listOf(right(0.95f, -0.45f) to GridCommand.Pick(1, 7), right(0.95f, 0.45f) to GridCommand.Pick(3, 7), right(1f, 0.05f) to GridCommand.Scroll(1))
        for ((p, expected) in cases) {
            pointer.reset()
            arm()
            assertEquals(expected, hold(p, 350L).first)
        }
    }

    @Test
    fun aLowHandHeldAwayFromTheBodyIsOnTheBottomRow() {
        arm()
        assertEquals(GridCommand.Pick(3, 7), hold(right(0.6f, 0.85f), 350L).first)
        pointer.reset()
        // Arms that hang a little away from the body still rest.
        assertNull(hold(right(0.3f, 0.95f), 350L).first)
        assertNull(pointer.cell)
    }

    @Test
    fun thePointerIsOnTheCardThatOpens() {
        arm()
        var t = 350L
        for (out in listOf(-0.7f, -0.3f, 0f, 0.3f, 0.6f)) for (down in listOf(-0.6f, -0.2f, 0.05f, 0.2f, 0.5f, 0.7f)) {
            frame(t, right(out, down), customTuning = scrolls)
            t += 50L
            val at = pointer.cursor!!
            val cell = pointer.cell!!
            val left = MenuGrid.LEFT + cell % 2 * MenuGrid.COLUMN_PITCH
            val top = MenuGrid.TOP + cell / 2 * MenuGrid.ROW_PITCH
            assertTrue("$out $down", at.x in left..left + MenuGrid.CARD_WIDTH && at.y in top..top + MenuGrid.CARD_HEIGHT)
        }
    }

    @Test
    fun aHandThatSlipsOffForAMomentGoesOnWhereItWas() {
        arm()
        assertNull(hold(right(0.3f, -0.4f), 350L, until = 1350L).first)
        assertEquals(1000f / 1200f, pointer.progress, 0.01f)
        frame(1400L, right(0.3f, 0.5f))
        assertEquals(3, pointer.cell)
        frame(1450L, right(0.3f, -0.4f))
        assertEquals(1000f / 1200f, pointer.progress, 0.01f)
        // Away for longer, it starts again.
        assertNull(hold(right(0.3f, 0.5f), 1500L, until = 2100L).first)
        frame(2150L, right(0.3f, -0.4f))
        assertEquals(0f, pointer.progress, 0.01f)
    }

    @Test
    fun handsTheCameraCannotSeeCountAsDown() {
        for (t in 0L..300L step 50L) assertNull(frame(t, pose(null, null)))
        assertEquals(GridCommand.Pick(1, 7), hold(right(0.3f, -0.4f), 350L).first)
    }

    @Test
    fun foldedArmsOpenNothing() {
        arm()
        assertNull(hold(pose(Point(1000f, 520f), Point(920f, 520f)), 350L).first)
        assertNull(pointer.cell)
    }

    @Test
    fun handsThatWereUpBeforeTheMenuOpenNothingByThemselves() {
        assertNull(hold(right(0.3f, -0.4f), 0L).first)
        assertFalse(pointer.armed)
        // Once they have rested, they do.
        assertNull(hold(handsDown, 3050L, until = 3350L).first)
        assertEquals(GridCommand.Pick(1, 7), hold(right(0.3f, -0.4f), 3400L).first)
    }

    @Test
    fun anotherPersonTakesThePointerWhileTheFirstRests() {
        fun both(t: Long, second: MotionPose) = pointer.advance(listOf(GridCandidate(1, handsDown, 0f), GridCandidate(2, second, 200f)), t, tuning)
        for (t in 0L..300L step 50L) both(t, handsDown)
        assertEquals(1, pointer.controller)
        val picked = (350L..3000L step 50L).firstNotNullOfOrNull { both(it, right(0.3f, -0.4f)) }
        assertEquals(GridCommand.Pick(1, 2), picked)
    }

    @Test
    fun anEmptyPlaceGivesTheCardBesideIt() {
        arm()
        assertEquals(GridCommand.Pick(1, 7), hold(right(0.3f, 0.5f), 350L, tuning = tuning.copy(filled = setOf(0, 1, 2))).first)
        pointer.reset()
        arm()
        assertNull(hold(right(0.3f, 0.5f), 350L, tuning = tuning.copy(filled = emptySet())).first)
    }

    @Test
    fun gridStatusCuesDescribePointingState() {
        assertTrue(gridStatusCue(1, true, false, GameKind.DESK_RELIEF.title).text.contains("Lower your hands"))
        assertTrue(gridStatusCue(1, true, true, GameKind.DESK_RELIEF.title).text.contains(GameKind.DESK_RELIEF.title))
    }

    @Test
    fun yogaSessionsGroupIntoOneMainGridCardAndThreeLevelCards() {
        val grid = MenuCard.sessionsForGrid(GameKind.entries)
        assertEquals(14, grid.size)
        val group = grid.first() as MenuCard.YogaGroup
        assertEquals(listOf(GameKind.YOGA_TRAINER, GameKind.YOGA_FLOW, GameKind.ADVANCED_YOGA), group.levels)
        assertTrue(grid.none { it is MenuCard.Session && it.kind.isYoga })

        val levels = MenuCard.yogaLevels(GameKind.entries)
        assertEquals(
            listOf(
                MenuCard.Session(GameKind.YOGA_TRAINER),
                MenuCard.Session(GameKind.YOGA_FLOW),
                MenuCard.Session(GameKind.ADVANCED_YOGA),
                MenuCard.Back,
            ),
            levels,
        )
        assertFalse(MenuGrid.canScroll(levels.size))

        // Only one yoga session available: shown directly without a redundant sub-menu.
        val singleYoga = MenuCard.sessionsForGrid(listOf(GameKind.YOGA_TRAINER, GameKind.DESK_RELIEF))
        assertEquals(listOf(MenuCard.Session(GameKind.YOGA_TRAINER), MenuCard.Session(GameKind.DESK_RELIEF)), singleYoga)
    }

    @Test
    fun swipingALevelStaysInsideYogaAndSkipsUnavailableSessions() {
        val all = GameKind.entries
        val yoga = all.filter { it.isYoga }
        for (level in yoga) assertEquals(yoga, MenuCard.detailSessions(level, all))
        val limited = all - GameKind.ADVANCED_YOGA
        assertEquals(listOf(GameKind.YOGA_TRAINER, GameKind.YOGA_FLOW), MenuCard.detailSessions(GameKind.YOGA_FLOW, limited))
        assertEquals(all.filterNot { it.isYoga }, MenuCard.detailSessions(GameKind.MORNING_WORKOUT, all))
        val one = listOf(GameKind.YOGA_TRAINER, GameKind.DESK_RELIEF)
        assertEquals(one, MenuCard.detailSessions(GameKind.YOGA_TRAINER, one))
    }

    @Test
    fun eachLevelAndBackHaveMatchingTouchAndHandTargets() {
        val all = GameKind.entries.filter { it.isYoga }
        for (available in listOf(all, all - GameKind.ADVANCED_YOGA)) {
            val cards = MenuCard.yogaLevels(available)
            for (cell in cards.indices) {
                val x = MenuGrid.LEFT + (cell % MenuGrid.VISIBLE_COLUMNS) * MenuGrid.COLUMN_PITCH + MenuGrid.CARD_WIDTH / 2
                val y = MenuGrid.TOP + (cell / MenuGrid.VISIBLE_COLUMNS) * MenuGrid.ROW_PITCH + MenuGrid.CARD_HEIGHT / 2
                assertEquals(cards[cell], MenuGrid.cardAtPoint(0f, x, y, cards))
                assertEquals(cards[cell], MenuGrid.cardInCell(0, cell, cards))
            }
            assertEquals(MenuCard.Back, cards.last())
        }
    }
}
