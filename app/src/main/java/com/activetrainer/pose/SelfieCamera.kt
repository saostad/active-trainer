package com.activetrainer.pose

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import com.activetrainer.settings.CameraChoice
import com.activetrainer.trainer.ProfilePhotos
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The camera while a profile photo is taken: its picture goes to the screen then, not to the body tracking. */
class SelfieCamera {
    private val _facing = MutableStateFlow<CameraChoice?>(null)

    /** The camera wanted for the photo, or null while none is being taken. */
    val facing: StateFlow<CameraChoice?> = _facing

    private val _frame = MutableStateFlow<Bitmap?>(null)

    /** What the camera sees now: square, upright, and like a mirror from the front camera. */
    val frame: StateFlow<Bitmap?> = _frame

    fun open(choice: CameraChoice) {
        _frame.value = null
        _facing.value = choice
    }

    fun close() {
        _facing.value = null
        _frame.value = null
    }

    /** Shows [picture], which is only valid during the call; false when no photo is being taken. */
    fun offer(picture: Bitmap, rotationDegrees: Int): Boolean {
        val choice = facing.value ?: return false
        val shown = square(picture, rotationDegrees, mirrored = choice == CameraChoice.FRONT)
        if (facing.value == choice) _frame.value = shown
        return true
    }

    private fun square(picture: Bitmap, rotationDegrees: Int, mirrored: Boolean): Bitmap {
        val side = ProfilePhotos.SIDE
        val scale = side.toFloat() / minOf(picture.width, picture.height)
        val onto = Matrix().apply {
            setTranslate(-picture.width / 2f, -picture.height / 2f)
            postRotate(rotationDegrees.toFloat())
            postScale(if (mirrored) -scale else scale, scale)
            postTranslate(side / 2f, side / 2f)
        }
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(picture, onto, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }
}
