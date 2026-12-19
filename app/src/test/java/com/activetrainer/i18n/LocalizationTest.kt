package com.activetrainer.i18n

import com.activetrainer.audio.VoiceCue
import com.activetrainer.game.GameKind
import com.activetrainer.game.motion.DeskExercise
import com.activetrainer.game.motion.DeskReliefPhase
import com.activetrainer.game.motion.MorningExercise
import com.activetrainer.game.motion.YogaPose
import com.activetrainer.settings.AnalysisResolution
import com.activetrainer.settings.AppSettings
import com.activetrainer.settings.CameraChoice
import com.activetrainer.settings.DeskReliefDuration
import com.activetrainer.settings.KneeCareDuration
import com.activetrainer.settings.GameDifficulty
import com.activetrainer.settings.GoalSetting
import com.activetrainer.settings.PlayStatsRepository
import com.activetrainer.settings.PoseModel
import com.activetrainer.settings.Processor
import com.activetrainer.settings.SettingSpecs
import com.activetrainer.settings.StatsPeriod
import com.activetrainer.settings.WorkoutDuration
import com.activetrainer.settings.YogaDuration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalizationTest {

    @After
    fun restoreEnglish() {
        AppLocale.set(AppLanguage.ENGLISH)
    }

    private fun hasPersianScript(text: String): Boolean =
        text.any { it in '\u0600'..'\u06FF' || it in '\uFB50'..'\uFDFF' || it in '\uFE70'..'\uFEFF' }

    @Test
    fun localeHelpersAndDigitsSwitchBetweenEnglishAndPersian() {
        AppLocale.set(AppLanguage.ENGLISH)
        assertFalse(AppLocale.isPersian)
        assertFalse(AppLocale.isRtl)
        assertEquals("Hello", tr("Hello", "سلام"))
        assertEquals("123", AppLocale.digits("123"))
        assertEquals("P1", AppLocale.playerTag(0))
        assertEquals("Player 2", AppLocale.playerLabel(1))
        assertEquals("Playing", AppLocale.phaseLabel("Playing"))

        AppLocale.set(AppLanguage.PERSIAN)
        assertTrue(AppLocale.isPersian)
        assertTrue(AppLocale.isRtl)
        assertEquals("سلام", tr("Hello", "سلام"))
        assertEquals("۰۱۲۳۴۵۶۷۸۹", AppLocale.digits("0123456789"))
        assertEquals("ب۱", AppLocale.playerTag(0))
        assertEquals("بازیکن ۲", AppLocale.playerLabel(1))
        assertEquals("در حال بازی", AppLocale.phaseLabel("Playing"))
        assertEquals("۱:۱۵", AppLocale.timerText(75))
    }

    @Test
    fun allSessionsHaveCompletePersianMetadata() {
        AppLocale.set(AppLanguage.PERSIAN)
        for (kind in GameKind.entries) {
            assertTrue("Missing Persian title for $kind", hasPersianScript(kind.title))
            assertTrue("Missing Persian description for $kind", hasPersianScript(kind.description))
            assertTrue("Missing Persian category for $kind", hasPersianScript(kind.category))
            assertTrue("Missing Persian playersLabel for $kind", hasPersianScript(kind.playersLabel(4)))
        }
    }

    @Test
    fun allSettingsSpecsAndEnumsLocalizeToPersian() {
        AppLocale.set(AppLanguage.PERSIAN)
        for (spec in SettingSpecs.all) {
            assertTrue("Missing Persian label for ${spec.key}: ${spec.label}", hasPersianScript(spec.label))
            assertTrue("Missing Persian help for ${spec.key}: ${spec.help}", hasPersianScript(spec.help))
        }
        assertEquals("خاموش", SettingSpecs.closestDepthPercent.display(0f))
        assertEquals("خاموش", SettingSpecs.idleAutoCloseMinutes.display(0f))
        assertEquals("۶۵ ٪", SettingSpecs.detectionDepthPercent.display(65f))

        CameraChoice.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        AnalysisResolution.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        PoseModel.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        Processor.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        YogaDuration.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        WorkoutDuration.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        DeskReliefDuration.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        KneeCareDuration.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        GameDifficulty.entries.forEach {
            assertTrue(hasPersianScript(it.label))
            assertTrue(hasPersianScript(it.shortLabel))
        }
        StatsPeriod.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        GoalSetting.entries.forEach { assertTrue(hasPersianScript(it.title)) }
        assertEquals(AppLanguage.ENGLISH, AppSettings().language)
    }

    @Test
    fun allLibrariesAndStatsFormatCleanlyInPersian() {
        AppLocale.set(AppLanguage.PERSIAN)

        YogaPose.entries.forEach {
            assertTrue("Yoga title: ${it.name}", hasPersianScript(it.title))
            assertTrue("Yoga cue: ${it.name}", hasPersianScript(it.cue))
        }
        MorningExercise.entries.forEach {
            assertTrue("Workout title: ${it.name}", hasPersianScript(it.title))
            assertTrue("Workout cue: ${it.name}", hasPersianScript(it.cue))
        }
        DeskReliefPhase.entries.forEach {
            assertTrue("Desk phase title: ${it.name}", hasPersianScript(it.title))
        }
        DeskExercise.entries.forEach {
            assertTrue("Desk title: ${it.name}", hasPersianScript(it.title))
            assertTrue("Desk target: ${it.name}", hasPersianScript(it.targetArea))
            assertTrue("Desk why: ${it.name}", hasPersianScript(it.whyItHelps))
            assertTrue("Desk cue: ${it.name}", hasPersianScript(it.cue))
            assertTrue("Desk motionHint: ${it.name}", hasPersianScript(it.motionHint))
        }

        val durFa = PlayStatsRepository.formatDuration(195_000L)
        val avgFa = PlayStatsRepository.formatAverage(180_000L)
        assertTrue("Expected Persian duration: $durFa", hasPersianScript(durFa))
        assertTrue("Expected Persian average: $avgFa", hasPersianScript(avgFa))

        AppLocale.set(AppLanguage.ENGLISH)
        assertNotEquals(durFa, PlayStatsRepository.formatDuration(195_000L))
        assertEquals("3m 15s", PlayStatsRepository.formatDuration(195_000L))
    }

    @Test
    fun allVoiceCuesExistInBothEnglishAndPersianAssetsAndCoverEveryYogaPose() {
        val assetsRoot = java.io.File("src/main/assets")
        assertTrue("Assets root missing: ${assetsRoot.absolutePath}", assetsRoot.isDirectory)
        for (cue in VoiceCue.entries) {
            for (lang in AppLanguage.entries) {
                val clip = java.io.File(assetsRoot, cue.assetPath(lang))
                assertTrue("Missing voice asset: ${clip.path}", clip.isFile && clip.length() > 500L)
            }
        }
        for (pose in YogaPose.entries) {
            val cue = VoiceCue.forYogaPoseName(pose.name)
            assertTrue("Missing VoiceCue for YogaPose.${pose.name}", cue != null)
        }
        assertEquals(VoiceCue.COUNT_3, VoiceCue.forCountdown(3))
        assertEquals(VoiceCue.COUNT_2, VoiceCue.forCountdown(2))
        assertEquals(VoiceCue.COUNT_1, VoiceCue.forCountdown(1))
        assertTrue(AppSettings().voiceCoachOn)
    }
}
