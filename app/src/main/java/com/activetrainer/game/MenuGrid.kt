package com.activetrainer.game

import android.graphics.RectF
import com.activetrainer.game.motion.MotionPose
import com.activetrainer.game.motion.Point
import com.activetrainer.game.motion.shoulderCenter
import com.activetrainer.settings.AppSettings
import kotlin.math.abs
import kotlin.math.floor

/**
 * Two rows of cards to point at, two columns of them on the screen at once.
 */
internal object MenuGrid {
    const val ROWS = 2
    const val VISIBLE_COLUMNS = 2
    const val CELLS = ROWS * VISIBLE_COLUMNS

    const val CARD_WIDTH = 680f
    const val IMAGE_HEIGHT = 290f
    const val NAME_HEIGHT = 64f
    const val CARD_HEIGHT = IMAGE_HEIGHT + NAME_HEIGHT
    const val COLUMN_GAP = 56f
    const val ROW_GAP = 32f
    const val TOP = 216f
    const val COLUMN_PITCH = CARD_WIDTH + COLUMN_GAP
    const val ROW_PITCH = CARD_HEIGHT + ROW_GAP
    val LEFT = (GameSpace.WIDTH - (VISIBLE_COLUMNS * CARD_WIDTH + (VISIBLE_COLUMNS - 1) * COLUMN_GAP)) / 2f
    val BOTTOM = TOP + ROWS * CARD_HEIGHT + (ROWS - 1) * ROW_GAP

    val LEFT_ARROW = RectF(10f, TOP + ROW_PITCH * 0.25f, LEFT - 10f, BOTTOM - ROW_PITCH * 0.25f)
    val RIGHT_ARROW = RectF(GameSpace.WIDTH - LEFT + 10f, LEFT_ARROW.top, GameSpace.WIDTH - 10f, LEFT_ARROW.bottom)

    fun columnCount(total: Int = GameKind.entries.size) = (total + ROWS - 1) / ROWS

    fun canScroll(total: Int = GameKind.entries.size) = columnCount(total) > VISIBLE_COLUMNS

    fun maxFirstColumn(total: Int = GameKind.entries.size) = (columnCount(total) - VISIBLE_COLUMNS).coerceAtLeast(0)

    fun wrappedColumn(column: Int, total: Int = GameKind.entries.size): Int {
        val count = columnCount(total)
        return if (count <= 0) 0 else column.mod(count)
    }

    /** With too few cards to scroll they fill the top row first, so that they stand side by side. */
    private fun indexAt(column: Int, row: Int, total: Int): Int =
        if (canScroll(total)) column.mod(columnCount(total)) * ROWS + row else row * VISIBLE_COLUMNS + column

    fun <T> cardAt(column: Int, row: Int, cards: List<T>): T? {
        if (row !in 0 until ROWS || !canScroll(cards.size) && column !in 0 until VISIBLE_COLUMNS) return null
        return cards.getOrNull(indexAt(column, row, cards.size))
    }

    fun <T> cardInCell(firstColumn: Int, cell: Int, cards: List<T>): T? =
        if (cell !in 0 until CELLS) null else cardAt(firstColumn + cell % VISIBLE_COLUMNS, cell / VISIBLE_COLUMNS, cards)

    fun firstColumnShowingIndex(index: Int, current: Int, total: Int): Int {
        if (!canScroll(total)) return 0
        val count = columnCount(total)
        val offset = (index.coerceAtLeast(0) / ROWS - current).mod(count)
        if (offset < VISIBLE_COLUMNS) return current
        val stepsRight = offset - (VISIBLE_COLUMNS - 1)
        val stepsLeft = count - offset
        return if (stepsLeft < stepsRight) current - stepsLeft else current + stepsRight
    }

    fun firstColumnShowing(kind: GameKind, current: Int, games: List<GameKind> = GameKind.entries): Int =
        firstColumnShowingIndex(games.indexOf(kind), current, games.size)

    fun cardRect(visibleColumn: Float, row: Int, out: RectF): RectF {
        val left = LEFT + visibleColumn * COLUMN_PITCH
        val top = TOP + row * ROW_PITCH
        out.set(left, top, left + CARD_WIDTH, top + CARD_HEIGHT)
        return out
    }

    fun <T> cardAtPoint(scroll: Float, x: Float, y: Float, cards: List<T>): T? {
        if (x < LEFT || x > GameSpace.WIDTH - LEFT || y < TOP || y > BOTTOM) return null
        val gridX = x - LEFT + scroll * COLUMN_PITCH
        val gridY = y - TOP
        val column = floor(gridX / COLUMN_PITCH).toInt()
        val row = floor(gridY / ROW_PITCH).toInt()
        if (gridX - column * COLUMN_PITCH > CARD_WIDTH || gridY - row * ROW_PITCH > CARD_HEIGHT) return null
        return cardAt(column, row, cards)
    }

    val LEFT_ARROW_MIDDLE = Point(LEFT / 2f, (TOP + BOTTOM) / 2f)
    val RIGHT_ARROW_MIDDLE = Point(GameSpace.WIDTH - LEFT / 2f, (TOP + BOTTOM) / 2f)

    /** [cell], or the nearest one that holds a card when it is empty: first the other row, then the other column. */
    fun nearestFilled(cell: Int, filled: Set<Int>): Int? = filled.minByOrNull {
        2 * abs(it % VISIBLE_COLUMNS - cell % VISIBLE_COLUMNS) + abs(it / VISIBLE_COLUMNS - cell / VISIBLE_COLUMNS)
    }

    /**
     * Where the pointer stands for a hand [across] from the middle of the body and [down] from the shoulders, in trunk
     * heights, on the card in [cell]. An arm out as far as scrolling takes reaches the grid's edge, a hand about to rest
     * its bottom, and the hand passes between the rows and columns where the card under it changes.
     */
    fun cursorAt(across: Float, down: Float, shoulder: Float, cell: Int, tuning: GridTuning): Point {
        val perAcross = (GameSpace.WIDTH / 2f - LEFT) / (shoulder + tuning.scrollReachFraction).coerceAtLeast(0.1f)
        val perDown = (BOTTOM - TOP) / 2f / (1f - tuning.rowFraction - tuning.rowSplitFraction).coerceAtLeast(0.1f)
        val left = LEFT + cell % VISIBLE_COLUMNS * COLUMN_PITCH
        val top = TOP + cell / VISIBLE_COLUMNS * ROW_PITCH
        return Point(
            (GameSpace.WIDTH / 2f + across * perAcross).coerceIn(left + CURSOR_INSET, left + CARD_WIDTH - CURSOR_INSET),
            ((TOP + BOTTOM) / 2f + (down - tuning.rowSplitFraction) * perDown).coerceIn(top + CURSOR_INSET, top + CARD_HEIGHT - CURSOR_INSET),
        )
    }

    /** The pointer keeps this far inside its card. */
    private const val CURSOR_INSET = 34f
}

internal data class GridCandidate(val trackId: Int, val pose: MotionPose, val distanceFromCenter: Float)

internal sealed interface GridCommand {
    data class Pick(val cell: Int, val trackId: Int) : GridCommand
    data class Scroll(val columns: Int) : GridCommand
}

/** Distances are shares of the trunk's height, so they fit any body at any distance. */
internal data class GridTuning(
    val columnFraction: Float,
    val rowFraction: Float,
    val holdMs: Long,
    val gapMs: Long,
    val neutralMs: Long,
    val centerRadius: Float,
    val scrollReachFraction: Float = 0.74f,
    val scrollHoldMs: Long = 750L,
    val scrollCooldownMs: Long = 450L,
    val canScroll: Boolean = false,
    val aimToleranceFraction: Float = AppSettings().menuGridAimTolerancePercent / 100f,
    /** How far below the shoulder the hand goes over from the top row to the bottom one. */
    val rowSplitFraction: Float = AppSettings().menuGridRowSplitPercent / 100f,
    /** The cells that hold a card. */
    val filled: Set<Int> = (0 until MenuGrid.CELLS).toSet(),
    val targetAt: ((Point) -> Int?)? = null,
)

/**
 * A pointer over the cards that follows a raised hand. The comfortable reach of either arm, from hanging at the
 * hip to over the head and from across the chest to out at the side, is stretched over the whole grid, and the card under
 * the pointer is the one that opens. An arm straight out to the side is on the arrow there.
 */
internal class MenuGridPointer {
    var controller: Int? = null
        private set
    var cell: Int? = null
        private set
    var progress = 0f
        private set

    /** Whether holding still counts: hands that were already up when the menu came do not open anything by themselves. */
    var armed = false
        private set

    /** Where the pointer is on the screen; null while no hand points. */
    var cursor: Point? = null
        private set
    var scrollDirection = 0
        private set
    var scrollProgress = 0f
        private set

    private var lastFrameMs: Long? = null
    private var controllerSeenMs = 0L
    private var aimedMs: Long? = null
    private var pointingLeft: Boolean? = null
    private var entry: Point? = null
    private var entryCell: Int? = null
    private var heldMs = 0L

    /** The card left last, how long it had been held and until when: a hand that slips off and comes back goes on from there. */
    private var leftCell: Int? = null
    private var leftHeldMs = 0L
    private var leftAtMs = 0L

    /** Since when each person's hands have been down, and who has rested them long enough to point. */
    private val downSince = HashMap<Int, Long>()
    private val rested = HashSet<Int>()

    private var scrollHeldMs = 0L
    private var scrollCooldownUntilMs = 0L
    private var lastScrolledDir = 0

    fun reset() {
        controller = null
        armed = false
        lastFrameMs = null
        downSince.clear()
        rested.clear()
        clearPoint()
        clearScroll(clearCooldown = true)
    }

    /** One hand that points: [dx], [dy] from its shoulder and [across] from the middle of the body, in trunk heights. */
    private class Aim(val left: Boolean, val dx: Float, val dy: Float, val across: Float) {
        val dir = if (left) -1 else 1

        /** From the middle of the body to the shoulder. */
        val shoulder = (across - dx) * dir
        val outward = dx * dir
    }

    private fun aimOf(pose: MotionPose, left: Boolean, tuning: GridTuning): Aim? {
        val arm = if (left) pose.left else pose.right
        val wrist = arm.hand ?: return null
        val torso = pose.torsoHeight
        val aim = Aim(left, (wrist.x - arm.shoulder.x) / torso, (wrist.y - pose.shoulderCenter.y) / torso, (wrist.x - pose.shoulderCenter.x) / torso)
        // A hanging arm rests. One held away from the body still points, at the bottom row, until it is at the hip.
        val aside = aim.outward >= tuning.columnFraction + tuning.aimToleranceFraction
        return aim.takeIf { it.dy < 1f - tuning.rowFraction || aside && it.dy < HIP }
    }

    /** The hand that points; null while both rest, are folded on the chest, or are both held out. */
    private fun aimOf(pose: MotionPose, wasLeft: Boolean?, tuning: GridTuning): Aim? {
        val left = aimOf(pose, left = true, tuning)
        val right = aimOf(pose, left = false, tuning)
        if (left == null || right == null) return left ?: right
        fun folded(aim: Aim) = abs(aim.across) < FOLDED && aim.dy > 0f
        if (folded(left) && folded(right)) return null
        if (left.outward >= tuning.scrollReachFraction && right.outward >= tuning.scrollReachFraction) return null
        return when (wasLeft) {
            true -> left
            false -> right
            null -> if (left.dy <= right.dy) left else right
        }
    }

    fun advance(candidates: List<GridCandidate>, frameMs: Long, tuning: GridTuning): GridCommand? {
        val last = lastFrameMs
        if (last != null && frameMs <= last) return null
        if (controller != null && frameMs - controllerSeenMs > tuning.gapMs) reset()
        lastFrameMs = frameMs

        val near = candidates.filter { it.distanceFromCenter <= tuning.centerRadius && it.pose.torsoHeight > 0f }
        val aims = near.associate { it.trackId to aimOf(it.pose, pointingLeft.takeIf { _ -> it.trackId == controller }, tuning) }
        rested.retainAll { it in aims || it == controller }
        downSince.keys.retainAll { it in aims }
        for ((id, aim) in aims) {
            if (aim != null) downSince.remove(id)
            else if (frameMs - downSince.getOrPut(id) { frameMs } >= tuning.neutralMs) rested += id
        }

        val chosen = choose(near, aims) ?: return null
        val id = chosen.trackId
        if (id != controller) {
            clearPoint()
            clearScroll(clearCooldown = true)
            controller = id
            armed = false
        }
        armed = armed || id in rested
        val aim = aims.getValue(id)
        if (aim == null) {
            val hand = if (scrollDirection < 0 || pointingLeft == true) chosen.pose.left.hand else chosen.pose.right.hand
            // The camera lost the pointing hand for a moment.
            if (cursor != null && hand == null && frameMs - controllerSeenMs <= tuning.gapMs) return null
            controllerSeenMs = frameMs
            if (frameMs - downSince.getValue(id) >= tuning.neutralMs) {
                clearPoint()
                clearScroll(clearCooldown = true)
            }
            return null
        }
        controllerSeenMs = frameMs
        val elapsed = if (last != null && aimedMs == last) frameMs - last else 0L
        aimedMs = frameMs

        val scrolling = scrollDirection == aim.dir
        val margin = tuning.aimToleranceFraction
        val reach = tuning.scrollReachFraction
        val level = abs(aim.dy) <= tuning.rowFraction + if (scrolling) margin else 0f
        if (tuning.canScroll && level && aim.outward >= reach - if (scrolling) margin else 0f) {
            leave(frameMs)
            clearPoint()
            return scroll(aim.dir, frameMs, elapsed, tuning)
        }
        clearScroll(clearCooldown = false)
        return point(aim, id, frameMs, elapsed, tuning)
    }

    /** Whoever points keeps the pointer; while they rest, another person who raises a hand takes it. */
    private fun choose(near: List<GridCandidate>, aims: Map<Int, Aim?>): GridCandidate? {
        val current = near.firstOrNull { it.trackId == controller }
        if (current == null && controller != null) return null
        if (current != null && (cursor != null || aims[current.trackId] != null)) return current
        val raising = near.filter { it.trackId in rested && aims[it.trackId] != null }.minByOrNull { it.distanceFromCenter }
        return raising ?: current ?: near.minByOrNull { it.distanceFromCenter }
    }

    private fun point(aim: Aim, trackId: Int, frameMs: Long, elapsed: Long, tuning: GridTuning): GridCommand? {
        val sameHand = pointingLeft == aim.left
        val previous = cell.takeIf { sameHand }
        val margin = tuning.aimToleranceFraction
        val column = twoBand(aim.across, 0f, previous?.rem(MenuGrid.VISIBLE_COLUMNS), margin)
        val row = twoBand(aim.dy, tuning.rowSplitFraction, previous?.div(MenuGrid.VISIBLE_COLUMNS), margin)
        val free = tuning.targetAt
        val position = if (free != null) {
            val width = (aim.shoulder + tuning.scrollReachFraction).coerceAtLeast(0.1f)
            val height = (1f - tuning.rowFraction - tuning.rowSplitFraction).coerceAtLeast(0.1f)
            Point(
                (GameSpace.WIDTH / 2f * (1f + aim.across / width)).coerceIn(0f, GameSpace.WIDTH),
                (GameSpace.HEIGHT / 2f * (1f + (aim.dy - tuning.rowSplitFraction) / height)).coerceIn(0f, GameSpace.HEIGHT),
            )
        } else null
        val pointed = if (position == null) MenuGrid.nearestFilled(row * MenuGrid.VISIBLE_COLUMNS + column, tuning.filled)
            else free?.invoke(position)
        if (pointed == null) {
            clearPoint()
            cursor = position
            return null
        }

        val here = Point(aim.dx, aim.dy)
        val wasArmed = armed
        val origin = entry
        if (!armed) {
            if (!sameHand || origin == null) {
                entry = here
                entryCell = pointed
            } else if (entryCell != pointed && (abs(here.x - origin.x) >= tuning.columnFraction || abs(here.y - origin.y) >= tuning.rowFraction)) {
                armed = true
            }
        }
        if (previous != pointed) {
            val cameBack = pointed == leftCell && frameMs - leftAtMs <= tuning.gapMs
            val before = leftHeldMs
            leave(frameMs)
            heldMs = if (cameBack) before else 0L
        } else if (wasArmed) {
            heldMs += elapsed
        }
        pointingLeft = aim.left
        cell = pointed
        cursor = position ?: MenuGrid.cursorAt(aim.across, aim.dy, aim.shoulder, pointed, tuning)
        progress = (heldMs.toFloat() / tuning.holdMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        if (progress < 1f) return null
        armed = false
        rested -= trackId
        leftCell = null
        clearPoint()
        return GridCommand.Pick(pointed, trackId)
    }

    /** Remembers the card held until now. */
    private fun leave(frameMs: Long) {
        val held = cell ?: return
        leftCell = held
        leftHeldMs = heldMs
        leftAtMs = frameMs
    }

    private fun twoBand(offset: Float, split: Float, previous: Int?, margin: Float): Int {
        val threshold = when (previous) {
            0 -> split + margin
            1 -> split - margin
            else -> split
        }
        return if (offset < threshold) 0 else 1
    }

    private fun scroll(dir: Int, frameMs: Long, elapsed: Long, tuning: GridTuning): GridCommand? {
        if (dir != lastScrolledDir) scrollCooldownUntilMs = 0L
        val continuing = scrollDirection == dir && armed && frameMs >= scrollCooldownUntilMs
        scrollHeldMs = if (continuing) scrollHeldMs + elapsed else 0L
        scrollDirection = dir
        cursor = (if (dir < 0) MenuGrid.LEFT_ARROW_MIDDLE else MenuGrid.RIGHT_ARROW_MIDDLE)
        scrollProgress = (scrollHeldMs.toFloat() / tuning.scrollHoldMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        if (scrollProgress < 1f) return null
        lastScrolledDir = dir
        scrollCooldownUntilMs = frameMs + tuning.scrollCooldownMs
        scrollHeldMs = 0L
        scrollProgress = 0f
        return GridCommand.Scroll(dir)
    }

    fun clearPoint() {
        cell = null
        if (scrollDirection == 0) cursor = null
        pointingLeft = null
        entry = null
        entryCell = null
        heldMs = 0L
        progress = 0f
    }

    private fun clearScroll(clearCooldown: Boolean) {
        if (scrollDirection != 0) cursor = null
        scrollDirection = 0
        scrollProgress = 0f
        scrollHeldMs = 0L
        if (clearCooldown) {
            scrollCooldownUntilMs = 0L
            lastScrolledDir = 0
        }
    }

    private companion object {
        /** The hip's height below the shoulders. */
        const val HIP = 1f

        /** Hands nearer the middle of the body than this, both at once, are folded, not pointing. */
        const val FOLDED = 0.35f
    }
}
