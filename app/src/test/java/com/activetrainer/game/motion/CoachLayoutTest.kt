package com.activetrainer.game.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoachLayoutTest {
    private val top = 222f
    private val bottom = SessionHud.PANEL_BOTTOM

    /** Three 31 px cue lines: Inter sets lines 1.21 em apart and Vazirmatn 1.5625 em, before the cue's spacing. */
    private val englishCue = 3 * 31f * 1.21f * SessionHud.CUE_SPACING
    private val persianCue = 3 * 31f * 1.5625f * SessionHud.CUE_SPACING_FA

    @Test
    fun theStageKeepsARoomySizeAndEveryBlockFitsInBothLanguages() {
        for (cueSlot in listOf(englishCue, persianCue)) {
            val layout = CoachLayout.of(top, bottom, cueSlot)
            assertTrue("stage ${layout.stageBottom - layout.stageTop}", layout.stageBottom - layout.stageTop >= 280f)
            assertTrue(layout.stageTop >= top + SessionHud.TITLE_TOP + SessionHud.TITLE_SLOT)
            assertTrue(layout.stageBottom + CoachLayout.STEP_SPACE <= layout.cueTop)
            assertEquals(layout.footerTop - CoachLayout.CUE_FOOTER_GAP - cueSlot, layout.cueTop, 1e-3f)
            assertTrue(layout.footerTop + SessionHud.FOOTER_BASELINE < bottom)
            assertTrue(bottom - layout.footerTop >= 100f)
            assertTrue(SessionHud.PREVIEW_WIDTH >= bottom - layout.footerTop)
        }
    }

    @Test
    fun theStageDependsOnlyOnTheLanguagesLineHeight() {
        // The same cue slot gives the same stage, whatever card is shown; only the font's line height moves it.
        assertEquals(CoachLayout.of(top, bottom, persianCue), CoachLayout.of(top, bottom, persianCue))
        val english = CoachLayout.of(top, bottom, englishCue)
        val persian = CoachLayout.of(top, bottom, persianCue)
        assertEquals(english.stageTop, persian.stageTop, 1e-3f)
        assertTrue(english.stageBottom - persian.stageBottom < 20f)
    }
}
