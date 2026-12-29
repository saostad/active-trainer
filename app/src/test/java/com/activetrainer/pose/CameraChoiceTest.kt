package com.activetrainer.pose

import androidx.camera.core.CameraSelector
import com.activetrainer.core.NoticeCenter
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import com.activetrainer.settings.CameraChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraChoiceTest {
    @Test fun currentCameraStatusAndNoticeFollowLanguageChangesWithoutRebinding() {
        val original = AppLocale.current
        try {
            AppLocale.set(AppLanguage.ENGLISH)
            val notices = NoticeCenter()
            val status = CameraController.Status(active = true, labelText = CameraChoice.FRONT.localizedLabel)
            notices.fallback("camera-choice", CameraChoice.REAR_WIDEST.unavailableMessage,
                "camera", "open REAR_WIDEST", "no such camera", "opposite camera")
            val notice = notices.items.value.single()
            assertTrue(notice.fallback)
            assertEquals("Rear camera unavailable. Using the front camera.", notice.message)
            assertEquals("Front", status.label)
            AppLocale.set(AppLanguage.PERSIAN)
            assertEquals("دوربین پشت در دسترس نیست؛ از دوربین جلو استفاده می‌شود.", notice.message)
            assertEquals("جلو", status.label)
            AppLocale.set(AppLanguage.ENGLISH)
            assertEquals("Rear camera unavailable. Using the front camera.", notices.items.value.single().message)
            assertEquals("Front", status.label)
        } finally {
            AppLocale.set(original)
        }
    }

    @Test fun aFrontCameraFallbackNeverRequestsRearZoom() {
        assertFalse(CameraChoice.REAR_WIDEST.usesRearZoom(CameraSelector.LENS_FACING_FRONT))
        assertFalse(CameraChoice.FRONT.usesRearZoom(CameraSelector.LENS_FACING_FRONT))
        assertFalse(CameraChoice.FRONT.usesRearZoom(CameraSelector.LENS_FACING_BACK))
        assertFalse(CameraChoice.REAR.usesRearZoom(CameraSelector.LENS_FACING_BACK))
        assertTrue(CameraChoice.REAR_WIDEST.usesRearZoom(CameraSelector.LENS_FACING_BACK))
    }
}
