package com.activetrainer.settings

import com.activetrainer.core.NoticeCenter
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Someone who had the app before the coach was strict gets the strict one, but keeps what they set themselves. */
class StrictCoachSettingsTest {
    private val stored = FakePreferences()

    private fun open() = SettingsRepository(stored, NoticeCenter())

    @After
    fun restoreEnglish() = AppLocale.set(AppLanguage.ENGLISH)

    @Test
    fun `old defaults give way to the strict ones, own choices stay`() {
        stored.edit().putFloat("correctionGapSeconds", 12f).putFloat("correctionRepeats", 2f).putFloat("correctionHoldSeconds", 5f).commit()
        val settings = open().settings.value
        assertTrue(settings.strictCoach)
        assertEquals(AppSettings().correctionGapSeconds, settings.correctionGapSeconds)
        assertEquals(AppSettings().correctionRepeats, settings.correctionRepeats)
        assertEquals(5f, settings.correctionHoldSeconds)
    }

    @Test
    fun `from then on every value is a choice`() {
        assertNull(open().update { it.copy(strictCoach = false, correctionGapSeconds = 12, correctionRepeats = 2) })
        val settings = open().settings.value
        assertFalse(settings.strictCoach)
        assertEquals(12, settings.correctionGapSeconds)
        assertEquals(2, settings.correctionRepeats)
    }
}
