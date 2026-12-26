package com.activetrainer.settings

import com.activetrainer.audio.CoachVoice
import com.activetrainer.core.NoticeCenter
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import com.activetrainer.trainer.PhysicalLimitation
import com.activetrainer.trainer.StyleCodec
import com.activetrainer.trainer.TrainerRepository
import com.activetrainer.trainer.UserProfile
import java.time.Year
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Everyone trains with their own coach, voice and text size, and nobody changes them for somebody else. */
class PersonalSettingsTest {
    private val stored = FakePreferences()
    private val notices = NoticeCenter()
    private val people = TrainerRepository()
    private val young = UserProfile(id = "young", name = "Young", birthYear = Year.now().value - 30)
    private val old = UserProfile(id = "old", name = "Old", birthYear = Year.now().value - 68)

    private fun open() = SettingsRepository(stored, notices).also { settings ->
        settings.saveStyle = { person, style -> people.saveStyle(person.id, style) }
        people.onActiveProfile = settings::usePerson
    }

    private val settings = open().also { for (p in listOf(young, old)) assertNull(people.saveProfile(p)) }

    @After
    fun restore() {
        AppLocale.set(AppLanguage.ENGLISH)
        CoachVoice.use(CoachVoiceKind.WOMAN, 100)
    }

    @Test
    fun `an older person and a heart patient start with easier settings, others with the shared ones`() {
        val shared = settings.everyone
        assertEquals(shared, PersonalSettings.suggested(young, shared))
        for (person in listOf(old, young.copy(limitations = setOf(PhysicalLimitation.HEART)), young.copy(limitations = setOf(PhysicalLimitation.POOR_BALANCE)))) {
            val own = PersonalSettings.suggested(person, shared)
            assertTrue(own.largeText && own.handCoachCaptions && !own.strictCoach)
            assertTrue(own.voiceSpeedPercent < shared.voiceSpeedPercent && own.trainerSetRestSeconds >= shared.trainerSetRestSeconds)
        }
        assertEquals(shared, PersonalSettings.suggested(old, shared.copy(easierFromAge = 75)).copy(easierFromAge = shared.easierFromAge))
    }

    @Test
    fun `what someone changes is theirs alone and is still there after a restart`() {
        people.selectProfile("old")
        assertNull(settings.update { it.copy(coachVoice = CoachVoiceKind.MAN, voiceSpeedPercent = 75) })
        assertEquals(CoachVoiceKind.MAN, CoachVoice.kind)
        assertEquals(0.75f, CoachVoice.speed)
        people.selectProfile("young")
        assertEquals(CoachVoiceKind.WOMAN, settings.settings.value.coachVoice)
        assertEquals(CoachVoiceKind.WOMAN, CoachVoice.kind)
        val restarted = open()
        assertEquals(CoachVoiceKind.WOMAN, restarted.settings.value.coachVoice)
        people.selectProfile("old")
        assertEquals(CoachVoiceKind.MAN, restarted.settings.value.coachVoice)
        assertEquals("Only what they chose is kept", setOf("coachVoice", "voiceSpeedPercent"), people.activeProfile?.style?.keys)
    }

    @Test
    fun `other settings stay the same for everybody, without the suggested ones leaking into them`() {
        people.selectProfile("old")
        assertNull(settings.update { it.copy(soundOn = false) })
        people.enterGuestMode()
        assertFalse(settings.settings.value.largeText)
        assertEquals(settings.everyone, settings.settings.value)
        assertFalse(settings.settings.value.soundOn)
    }

    @Test
    fun `starting over clears someone's own settings too`() {
        people.selectProfile("old")
        settings.update { it.copy(largeText = false) }
        assertFalse(settings.settings.value.largeText)
        assertNull(settings.resetToDefaults())
        assertTrue(settings.settings.value.largeText)
        assertEquals(emptyMap<String, String>(), people.activeProfile?.style)
    }

    @Test
    fun `an unreadable own setting falls back to the suggested one and says so`() {
        people.saveProfile(old.copy(style = mapOf("voiceSpeedPercent" to "900", "coach" to "NOBODY")))
        people.selectProfile("old")
        assertEquals(PersonalSettings.suggested(old, settings.everyone), settings.settings.value)
        assertEquals(2, notices.items.value.count { it.key.startsWith("style-") })
    }

    @Test
    fun `every own setting can be written down and read back`() {
        val chosen = AppSettings(
            coachVoice = CoachVoiceKind.MAN, voiceSpeedPercent = 70, voiceVolumePercent = 45f, handCoachCaptions = false, musicOn = false,
            musicVolumePercent = 5f, strictCoach = false, showJointAngles = false, largeText = true, trainerSetRestSeconds = 90, trainerExerciseRestSeconds = 45,
        )
        val written = StyleCodec.decode(StyleCodec.encode(PersonalSettings.choose(emptyMap(), AppSettings(), chosen)))
        assertEquals(chosen, PersonalSettings.apply(AppSettings(), written) { throw AssertionError(it) })
        assertNull(StyleCodec.encode(emptyMap()))
    }
}
