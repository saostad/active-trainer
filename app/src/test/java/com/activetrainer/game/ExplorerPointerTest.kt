package com.activetrainer.game

import com.activetrainer.game.motion.Arm
import com.activetrainer.game.motion.MotionPose
import com.activetrainer.game.motion.Point
import org.junit.Assert.*
import org.junit.Test

class ExplorerPointerTest {
    @Test fun multipleTargetsInOneGridCellHaveIndependentDwellTime() {
        val pointer = MenuGridPointer()
        val tuning = GridTuning(0.38f, 0.28f, 400L, 450L, 200L, 384f,
            targetAt = { p -> if (p.x > 1500) 99 else 42 })
        fun frame(ms: Long, x: Float?) = pointer.advance(listOf(GridCandidate(1, MotionPose(
            Arm(Point(900f, 400f), Point(900f, 760f)),
            Arm(Point(1020f, 400f), if (x == null) Point(1020f, 760f) else Point(x, 240f)),
            Point(960f, 700f), 300f), 0f)), ms, tuning)
        for (t in 0L..250L step 50L) assertNull(frame(t, null))
        for (t in 300L..600L step 50L) assertNull(frame(t, 1100f))
        assertEquals(42, pointer.cell)
        for (t in 650L..1000L step 50L) assertNull(frame(t, 1160f))
        assertEquals(GridCommand.Pick(99, 1), frame(1050L, 1160f))
    }
}
