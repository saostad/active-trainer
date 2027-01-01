package com.activetrainer.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileWizardTest {
    @Test fun phoneChoicesLeaveSpaceForBothLabelsAndGaps() {
        assertEquals(2, profileChoiceColumns(10, 5, 416.dp, 144.dp, 10.dp))
        assertEquals(2, profileChoiceColumns(10, 5, 298.dp, 144.dp, 10.dp))
        assertEquals(1, profileChoiceColumns(10, 5, 297.dp, 144.dp, 10.dp))
        assertEquals(1, profileChoiceColumns(10, 5, 288.dp, 180.dp, 10.dp))
    }

    @Test fun shortGroupsAvoidOneWideButtonOnTheSecondRow() {
        assertEquals(1, profileChoiceColumns(3, 3, 416.dp, 144.dp, 10.dp))
        assertEquals(2, profileChoiceColumns(4, 4, 288.dp, 76.dp, 10.dp))
        assertEquals(4, profileChoiceColumns(4, 4, 416.dp, 76.dp, 10.dp))
    }

    @Test fun resizingNeverCreatesAnEmptyRowOrExceedsTheGridLimit() {
        assertEquals(1, profileChoiceColumns(8, 4, 0.dp, 144.dp, 10.dp))
        assertEquals(4, profileChoiceColumns(8, 4, 1000.dp, 144.dp, 10.dp))
    }
}
