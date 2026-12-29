package com.activetrainer.pose

import androidx.camera.core.CameraSelector
import com.activetrainer.settings.CameraChoice
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraChoiceTest {
    @Test fun aFrontCameraFallbackNeverRequestsRearZoom() {
        assertFalse(CameraChoice.REAR_WIDEST.usesRearZoom(CameraSelector.LENS_FACING_FRONT))
        assertFalse(CameraChoice.FRONT.usesRearZoom(CameraSelector.LENS_FACING_FRONT))
        assertFalse(CameraChoice.FRONT.usesRearZoom(CameraSelector.LENS_FACING_BACK))
        assertFalse(CameraChoice.REAR.usesRearZoom(CameraSelector.LENS_FACING_BACK))
        assertTrue(CameraChoice.REAR_WIDEST.usesRearZoom(CameraSelector.LENS_FACING_BACK))
    }
}
