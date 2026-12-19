package com.activetrainer.game.figure

/**
 * A close view of the demo figure's hands: which hands it frames ([screenLeft], [screenRight]) and how far the
 * figure turns for it, in degrees: [yawA] in an exercise's first pose and [yawB] in its second, blended between.
 * Positive turns bring the screen-left side toward the viewer.
 */
internal data class HandCloseUp(
    val screenLeft: Boolean,
    val screenRight: Boolean,
    val yawA: Float,
    val yawB: Float = yawA,
) {
    fun shows(side: Int) = if (side == 0) screenLeft else screenRight

    /** The turn [t] of the way from the first pose to the second. */
    fun yawAt(t: Float) = yawA + (yawB - yawA) * t

    companion object {
        fun screenRight(yawA: Float, yawB: Float = yawA) = HandCloseUp(screenLeft = false, screenRight = true, yawA, yawB)
        fun both(yaw: Float) = HandCloseUp(screenLeft = true, screenRight = true, yaw)
    }
}
