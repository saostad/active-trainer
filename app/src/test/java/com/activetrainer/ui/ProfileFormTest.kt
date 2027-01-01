package com.activetrainer.ui

import android.content.pm.ActivityInfo
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileFormTest {
    @Test fun fullScreenPhonesRequestPortraitForBothProfileForms() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT, profileOrientation(448, inMultiWindow = false))
        assertFalse(fitsTwoEditorPanes(416.dp))
    }

    @Test fun splitScreenAndTabletsKeepTheirOrientation() {
        assertNull(profileOrientation(320, inMultiWindow = true))
        assertNull(profileOrientation(600, inMultiWindow = false))
        assertNull(profileOrientation(800, inMultiWindow = false))
    }

    @Test fun editorNeedsSpaceForTwoCompletePanesAndTheirGap() {
        assertFalse(fitsTwoEditorPanes(655.dp))
        assertTrue(fitsTwoEditorPanes(656.dp))
        assertTrue(fitsTwoEditorPanes(960.dp))
    }
}
