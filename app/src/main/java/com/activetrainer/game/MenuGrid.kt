package com.activetrainer.game

import android.graphics.RectF
import com.activetrainer.game.motion.MotionPose
import com.activetrainer.game.motion.Point
import com.activetrainer.game.motion.shoulderCenter
import com.activetrainer.settings.AppSettings
import kotlin.math.abs
import kotlin.math.floor

/**
 * The session picker: displays Yoga Trainer, Yoga Flow, and Morning Workout side-by-side
 * across a single centered row of three cards.
 */
internal object MenuGrid {
    const val ROWS = 1
    const val VISIBLE_COLUMNS = 3
    const val CELLS = ROWS * VISIBLE_COLUMNS

    const val CARD_WIDTH = 520f
    const val IMAGE_HEIGHT = 330f
    const val NAME_HEIGHT = 70f
    const val CARD_HEIGHT = IMAGE_HEIGHT + NAME_HEIGHT
    const val COLUMN_GAP = 40f
    const val ROW_GAP = 16f
    const val TOP = 310f
    const val COLUMN_PITCH = CARD_WIDTH + COLUMN_GAP
    const val ROW_PITCH = CARD_HEIGHT + ROW_GAP
    val LEFT = (GameSpace.WIDTH - (VISIBLE_COLUMNS * CARD_WIDTH + (VISIBLE_COLUMNS - 1) * COLUMN_GAP)) / 2f
    val BOTTOM = TOP + ROWS * CARD_HEIGHT + (ROWS - 1) * ROW_GAP

    val LEFT_ARROW = RectF(10f, TOP - 40f, LEFT - 10f, BOTTOM + 40f)
    val RIGHT_ARROW = RectF(GameSpace.WIDTH - LEFT + 10f, LEFT_ARROW.top, GameSpace.WIDTH - 10f, LEFT_ARROW.bottom)

    fun columnCount(total: Int = GameKind.entries.size) = (total + ROWS - 1) / ROWS

    fun canScroll(total: Int = GameKind.entries.size) = columnCount(total) > VISIBLE_COLUMNS

    fun maxFirstColumn(total: Int = GameKind.entries.size) = (columnCount(total) - VISIBLE_COLUMNS).coerceAtLeast(0)

    fun wrappedColumn(column: Int, total: Int = GameKind.entries.size): Int {
        val count = columnCount(total)
        return if (count <= 0) 0 else column.mod(count)
    }

    fun columnOf(kind: GameKind) = kind.ordinal / ROWS

    fun gameAt(column: Int, row: Int): GameKind? {
        if (row !in 0 until ROWS) return null
        val count = columnCount()
        if (count <= 0) return null
        val resolved = if (canScroll()) column.mod(count) else column
        return if (resolved !in 0 until count) null else GameKind.entries.getOrNull(resolved * ROWS + row)
    }

    fun gameInCell(firstColumn: Int, cell: Int): GameKind? =
        if (cell !in 0 until CELLS) null else gameAt(firstColumn + cell % VISIBLE_COLUMNS, cell / VISIBLE_COLUMNS)

    fun firstColumnShowing(kind: GameKind, current: Int): Int {
        if (!canScroll()) return 0
        val count = columnCount()
        val offset = (columnOf(kind) - current).mod(count)
        if (offset < VISIBLE_COLUMNS) return current
        val stepsRight = offset - (VISIBLE_COLUMNS - 1)
        val stepsLeft = count - offset
        return if (stepsLeft < stepsRight) current - stepsLeft else current + stepsRight
    }

    fun cardRect(visibleColumn: Float, row: Int, out: RectF): RectF {
        val left = LEFT + visibleColumn * COLUMN_PITCH
        val top = TOP + row * ROW_PITCH
        out.set(left, top, left + CARD_WIDTH, top + CARD_HEIGHT)
        return out
    }

    fun gameAtPoint(scroll: Float, x: Float, y: Float): GameKind? {
        if (x < LEFT || x > GameSpace.WIDTH - LEFT || y < TOP || y > BOTTOM) return null
        val gridX = x - LEFT + scroll * COLUMN_PITCH
        val gridY = y - TOP
        val column = floor(gridX / COLUMN_PITCH).toInt()
        val row = floor(gridY / ROW_PITCH).toInt()
        if (gridX - column * COLUMN_PITCH > CARD_WIDTH || gridY - row * ROW_PITCH > CARD_HEIGHT) return null
        return gameAt(column, row)
    }
}

internal data class GridCandidate(val trackId: Int, val pose: MotionPose, val distanceFromCenter: Float)

internal sealed interface GridCommand {
    data class Pick(val cell: Int, val trackId: Int) : GridCommand
    data class Scroll(val columns: Int) : GridCommand
}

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
    val canScrollLeft: Boolean = false,
    val canScrollRight: Boolean = false,
    val aimToleranceFraction: Float = AppSettings().menuGridAimTolerancePercent / 100f,
)

internal class MenuGridPointer {
    var controller: Int? = null
        private set
    var cell: Int? = null
        private set
    var progress = 0f
        private set
    var armed = false
        private set
    var hand: Point? = null
        private set
    var scrollDirection = 0
        private set
    var scrollProgress = 0f
        private set
    var scrollHand: Point? = null
        private set

    private var lastFrameMs: Long? = null
    private var controllerSeenMs = 0L
    private var pointingLeft: Boolean? = null
    private var entryAim: Point? = null
    private var entryCell: Int? = null
    private var heldMs = 0L
    private var neutralHeldMs: Long? = null
    private var scrollHeldMs = 0L
    private var scrollCooldownUntilMs = 0L
    private var lastScrolledDir = 0

    fun reset() {
        controller = null
        armed = false
        lastFrameMs = null
        clearPoint()
        clearScroll(clearCooldown = true)
    }

    fun advance(candidates: List<GridCandidate>, frameMs: Long, tuning: GridTuning): GridCommand? {
        val last = lastFrameMs
        if (last != null && frameMs <= last) return null
        if (controller != null && frameMs - controllerSeenMs > tuning.gapMs) reset()
        lastFrameMs = frameMs

        val chosen = candidates.asSequence().filter {
            (controller == null || it.trackId == controller) && it.distanceFromCenter <= tuning.centerRadius &&
                (it.pose.left.hand != null || it.pose.right.hand != null)
        }.minByOrNull { it.distanceFromCenter } ?: return null
        val pose = chosen.pose
        val torso = pose.torsoHeight
        if (torso <= 0f) return null
        val elapsed = if (controller != null && controllerSeenMs == last) frameMs - controllerSeenMs else 0L
        controller = chosen.trackId
        val restY = pose.hipCenter.y - tuning.rowFraction * torso
        val left = pose.left.hand?.takeIf { it.y < restY }
        val right = pose.right.hand?.takeIf { it.y < restY }
        if (left == null && right == null) {
            if ((pointingLeft == true || scrollDirection < 0) && pose.left.hand == null ||
                (pointingLeft == false || scrollDirection > 0) && pose.right.hand == null
            ) return null
            controllerSeenMs = frameMs
            val rested = neutralHeldMs?.plus(elapsed) ?: 0L
            neutralHeldMs = rested
            if (rested >= tuning.neutralMs) {
                armed = true
                clearPoint()
                clearScroll(clearCooldown = true)
            }
            return null
        }

        controllerSeenMs = frameMs
        val heldDelta = if (neutralHeldMs == null) elapsed else 0L
        neutralHeldMs = null
        val useLeft = when {
            left == null -> false
            right == null -> true
            else -> pointingLeft ?: (left.y <= right.y)
        }
        val arm = if (useLeft) pose.left else pose.right
        val wrist = arm.hand ?: return null
        val sameHand = pointingLeft == useLeft
        val previous = cell.takeIf { sameHand }
        val dx = (wrist.x - arm.shoulder.x) / torso
        val dy = (wrist.y - arm.shoulder.y) / torso
        val margin = tuning.aimToleranceFraction
        val mid = (pose.shoulderCenter.x - arm.shoulder.x) / torso
        val column = band(
            dx, minOf(-tuning.columnFraction, mid - margin), maxOf(tuning.columnFraction, mid + margin),
            previous?.rem(MenuGrid.VISIBLE_COLUMNS), margin,
        )
        val pointed = column

        val dir = if (useLeft) -1 else 1
        val reach = maxOf(tuning.scrollReachFraction, tuning.columnFraction + margin)
        val alreadyScrolling = scrollDirection == dir
        val threshold = when {
            alreadyScrolling -> reach - margin
            previous == pointed -> reach + margin
            else -> reach
        }
        val canScroll = if (useLeft) tuning.canScrollLeft else tuning.canScrollRight
        val bothOut = left != null && right != null && pose.left.shoulder.x - left.x >= reach * torso &&
            right.x - pose.right.shoulder.x >= reach * torso
        if (bothOut) {
            clearPoint()
            clearScroll(clearCooldown = true)
            return null
        }
        val level = abs(dy) <= tuning.rowFraction + margin
        if (canScroll && level && dx * dir >= threshold) {
            clearPoint()
            return scroll(dir, wrist, frameMs, heldDelta, tuning)
        }

        clearScroll(clearCooldown = false)
        val wasArmed = armed
        if (!armed) {
            val origin = entryAim
            if (!sameHand || origin == null) {
                entryAim = Point(dx, dy)
                entryCell = pointed
            } else if (entryCell != pointed &&
                (abs(dx - origin.x) >= tuning.columnFraction || abs(dy - origin.y) >= tuning.rowFraction)
            ) {
                armed = true
            }
        }
        pointingLeft = useLeft
        cell = pointed
        hand = wrist
        heldMs = if (wasArmed && previous == pointed) heldMs + heldDelta else 0L
        progress = (heldMs.toFloat() / tuning.holdMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        if (progress < 1f) return null
        armed = false
        clearPoint()
        return GridCommand.Pick(pointed, chosen.trackId)
    }

    private fun band(offset: Float, low: Float, high: Float, previous: Int?, margin: Float): Int {
        val left = when (previous) {
            0 -> low + margin
            1 -> low - margin
            else -> low
        }
        val right = when (previous) {
            2 -> high - margin
            1 -> high + margin
            else -> high
        }
        return when {
            offset < left -> 0
            offset > right -> 2
            else -> 1
        }
    }

    private fun scroll(dir: Int, wrist: Point, frameMs: Long, elapsed: Long, tuning: GridTuning): GridCommand? {
        if (dir != lastScrolledDir) scrollCooldownUntilMs = 0L
        val continuing = scrollDirection == dir && armed && frameMs >= scrollCooldownUntilMs
        scrollHeldMs = if (continuing) scrollHeldMs + elapsed else 0L
        scrollDirection = dir
        scrollHand = wrist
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
        hand = null
        pointingLeft = null
        entryAim = null
        entryCell = null
        heldMs = 0L
        progress = 0f
        neutralHeldMs = null
    }

    private fun clearScroll(clearCooldown: Boolean) {
        scrollDirection = 0
        scrollProgress = 0f
        scrollHand = null
        scrollHeldMs = 0L
        if (clearCooldown) {
            scrollCooldownUntilMs = 0L
            lastScrolledDir = 0
        }
    }
}
