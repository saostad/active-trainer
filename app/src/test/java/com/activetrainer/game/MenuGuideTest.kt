package com.activetrainer.game

import com.activetrainer.audio.SoundFx
import com.activetrainer.audio.VoiceClip
import com.activetrainer.audio.VoiceCue
import com.activetrainer.game.motion.CoachMemory
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.settings.AppSettings
import com.activetrainer.settings.YogaDuration
import com.activetrainer.trainer.PhysicalLimitation
import com.activetrainer.trainer.SessionRpe
import com.activetrainer.trainer.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The coach's voice in the menus: whom it greets, what it says about each page, and when it keeps quiet. */
class MenuGuideTest {
    private val said = mutableListOf<VoiceClip>()
    private var hour = 9
    private val guide = MenuGuide(language = { AppLanguage.ENGLISH }, hour = { hour }) { said += it }
    private val tuning = GuideTuning(noticeMs = 1_000L, awayMs = 30_000L, repeatMs = 10_000L, repeats = 2)
    private val memory = CoachMemory.Session()

    private val standing = GuideSight(someone = true)
    private val nobody = GuideSight(someone = false)
    private val people = GuidePages.people(2)
    private val sessions = GuidePages.sessions(GameKind.entries.size, canGoBack = true)

    private fun run(ms: Long, page: GuidePage?, sight: GuideSight = standing) {
        for (t in 0 until ms step 50L) guide.advance(50L, page, sight, tuning)
    }

    private fun talk(page: GuidePage, before: List<VoiceClip> = emptyList()) =
        (before + page.opening()).sumOf { it.durationMs(AppLanguage.ENGLISH) + 400L } + 2_000L

    @Test
    fun `an empty room hears nothing, and someone who comes is greeted and told how to choose`() {
        run(60_000L, people, nobody)
        assertEquals(emptyList<VoiceClip>(), said)
        assertFalse(guide.here)
        val greeting = listOf(VoiceCue.GUIDE_MORNING, VoiceCue.GUIDE_INTRO)
        run(talk(people, greeting), people)
        assertTrue(guide.here)
        assertEquals(greeting + listOf(VoiceCue.GUIDE_PICKER, VoiceCue.GUIDE_PICKER_HOW), said)
    }

    @Test
    fun `someone who only passes by is not greeted`() {
        repeat(5) {
            run(500L, people)
            run(2_000L, people, nobody)
        }
        assertEquals(emptyList<VoiceClip>(), said)
    }

    @Test
    fun `whoever comes back after a while is greeted again, without the introduction`() {
        run(30_000L, people)
        said.clear()
        run(5_000L, people, nobody)
        run(5_000L, people)
        assertFalse("A short absence is no reason", said.any { it == VoiceCue.GUIDE_MORNING })
        run(31_000L, people, nobody)
        said.clear()
        hour = 18
        run(20_000L, people)
        assertEquals(listOf<VoiceClip>(VoiceCue.GUIDE_EVENING, VoiceCue.GUIDE_PICKER, VoiceCue.GUIDE_PICKER_HOW), said.take(3))
        assertFalse(VoiceCue.GUIDE_INTRO in said)
    }

    @Test
    fun `a new page is explained at once, and the last one is dropped`() {
        run(1_500L, people)
        run(500L, sessions)
        assertEquals("The greeting is not said over again", listOf<VoiceClip>(VoiceCue.GUIDE_MORNING, VoiceCue.GUIDE_GRID), said)
        assertFalse(VoiceCue.GUIDE_PICKER in said)
    }

    @Test
    fun `the way to choose is repeated a few times, and then it is quiet`() {
        run(200_000L, sessions)
        assertEquals(3, said.count { it == VoiceCue.GUIDE_GRID_HOW })
        assertEquals("What else is possible comes with every second repeat", 1, said.count { it == VoiceCue.GUIDE_BACK })
        val before = said.size
        run(200_000L, sessions)
        assertEquals(before, said.size)
    }

    @Test
    fun `a hand that rests on a card hears its name instead of the explanation`() {
        run(6_000L, sessions)
        said.clear()
        val knee = MenuCard.Session(GameKind.KNEE_CARE)
        val pointing = standing.copy(choosing = true, aimed = knee)
        run(150L, sessions, pointing)
        run(50L, sessions, pointing.copy(aimed = MenuCard.Session(GameKind.BACK_CORE)))
        assertEquals("Not while the hand still moves", emptyList<VoiceClip>(), said)
        run(3_000L, sessions, pointing)
        assertEquals(listOf(knee.spoken), said)
        run(3_000L, sessions, pointing.copy(ready = false, aimed = MenuCard.Session(GameKind.NECK_CARE)))
        assertFalse("A hand that does not count yet names nothing", GameKind.NECK_CARE.spokenName in said)
    }

    @Test
    fun `it waits for another voice and does not talk to someone who is choosing`() {
        run(2_000L, people, standing.copy(otherVoice = true))
        assertEquals(emptyList<VoiceClip>(), said)
        run(60_000L, people, standing.copy(choosing = true))
        assertEquals(emptyList<VoiceClip>(), said)
        run(1_000L, people)
        assertEquals(listOf<VoiceClip>(VoiceCue.GUIDE_MORNING), said)
    }

    @Test
    fun `it tells who stands aside or never lowers the hands, but not for ever`() {
        run(talk(people, listOf(VoiceCue.GUIDE_MORNING, VoiceCue.GUIDE_INTRO)), people)
        said.clear()
        run(120_000L, people, standing.copy(centred = false, ready = false))
        assertEquals(2, said.count { it == VoiceCue.GUIDE_MIDDLE })
        run(120_000L, sessions, standing.copy(ready = false))
        assertEquals(2, said.count { it == VoiceCue.GUIDE_LOWER })
    }

    @Test
    fun `a session is left alone, and nobody is greeted anew after it`() {
        run(30_000L, people)
        said.clear()
        run(300_000L, null)
        assertEquals(emptyList<VoiceClip>(), said)
        run(1_000L, sessions)
        assertEquals(listOf<VoiceClip>(VoiceCue.GUIDE_GRID), said)
    }

    @Test
    fun `it names the song once`() {
        val song = SoundFx.Music.DREAM.spoken
        run(30_000L, people, standing.copy(song = song))
        assertEquals(1, said.count { it == song })
        assertTrue("What to do comes first", said.indexOf(song) > said.indexOf(VoiceCue.GUIDE_PICKER_HOW))
        val next = SoundFx.Music.STARLIGHT_HOP.spoken
        run(30_000L, people, standing.copy(song = next))
        assertEquals("A page names one song", 0, said.count { it == next })
    }

    @Test
    fun `thanks come before the page they lead to, and an answer replaces the explanation`() {
        run(1_500L, GuidePages.checkIn())
        said.clear()
        guide.first(VoiceCue.GUIDE_THANKS)
        run(500L, people)
        assertEquals(listOf<VoiceClip>(VoiceCue.GUIDE_THANKS), said)
        guide.answer(checkNotNull(spokenMinutes(20)))
        run(5_000L, people)
        assertEquals(listOf(VoiceCue.GUIDE_THANKS, spokenMinutes(20)), said)
    }

    @Test
    fun `every session, song, answer and length has its words`() {
        val s = AppSettings()
        for (kind in GameKind.entries) {
            val page = GuidePages.session(kind, s, memory)
            assertTrue(kind.name, kind.spokenName in page.opening() && kind.spokenAbout in page.opening())
            kind.minutes(s, memory)?.let { assertNotNull("$kind takes $it min", spokenMinutes(it)) }
        }
        assertEquals(SoundFx.Music.entries.size, SoundFx.Music.entries.map { it.spoken.text(AppLanguage.ENGLISH) }.toSet().size)
        for (heart in listOf(true, false)) (MenuCard.efforts(heart) + MenuCard.areas(heart)).forEach { assertTrue(it.spoken.text(AppLanguage.PERSIAN).isNotBlank()) }
        for (days in 0..7) spokenWeek(days)
        assertEquals("minutes_20", spokenMinutes(18)?.clipId)
        assertEquals("minutes_7", spokenMinutes(7)?.clipId)
        assertNull(spokenMinutes(90))
    }

    @Test
    fun `a heart patient hears of the gentle plan, or of the doctor who has to allow it first`() {
        val person = UserProfile(id = "p", name = "P", birthYear = 1958, limitations = setOf(PhysicalLimitation.HEART), doctorApproved = true)
        assertEquals(VoiceCue.GUIDE_HOME_HEART, GuidePages.home(person, 20).opening().first())
        val waiting = GuidePages.home(person.copy(doctorApproved = false), 20)
        assertEquals(VoiceCue.GUIDE_HOME_DOCTOR, waiting.opening().first())
        assertFalse("There is nothing to start", VoiceCue.GUIDE_HOME_HOW in waiting.opening() + waiting.hint + waiting.extra)
    }

    @Test
    fun `everyone can be chosen by hand, and a visitor too`() {
        val profiles = (1..5).map { UserProfile(id = "$it", name = "P$it") }
        val cards = MenuCard.people(profiles)
        assertTrue(MenuGrid.canScroll(cards.size))
        val reached = (0 until MenuGrid.columnCount(cards.size)).flatMap { first -> (0 until MenuGrid.CELLS).mapNotNull { MenuGrid.cardInCell(first, it, cards) } }
        assertEquals(cards.toSet(), reached.toSet())
        assertEquals(MenuCard.Guest, cards.last())
    }

    @Test
    fun `the answers after a session name the heart first for a heart patient only`() {
        assertEquals(SessionRpe.entries.size, MenuCard.efforts(false).size)
        assertEquals(MenuCard.Area(PhysicalLimitation.HEART), MenuCard.areas(true).first())
        assertFalse(MenuCard.Area(PhysicalLimitation.HEART) in MenuCard.areas(false))
    }

    @Test
    fun `an arm to the right goes through every length and round again`() {
        var s = AppSettings(yogaSessionDuration = YogaDuration.entries.first())
        val seen = YogaDuration.entries.map { s.yogaSessionDuration.also { s = checkNotNull(GameKind.YOGA_FLOW.withNextLength(s)) } }
        assertEquals(YogaDuration.entries, seen)
        assertEquals(YogaDuration.entries.first(), s.yogaSessionDuration)
        assertNull(GameKind.NECK_CARE.withNextLength(s))
    }

    @Test
    fun `yoga group and level picker have spoken cues`() {
        val group = MenuCard.YogaGroup(listOf(GameKind.YOGA_TRAINER, GameKind.YOGA_FLOW, GameKind.ADVANCED_YOGA))
        assertEquals(VoiceCue.GROUP_YOGA, group.spoken)
        assertEquals(VoiceCue.GUIDE_ALL_SESSIONS, MenuCard.Back.spoken)
        assertTrue(group.spoken.text(AppLanguage.PERSIAN).isNotBlank())
        assertTrue(MenuCard.Back.spoken.text(AppLanguage.PERSIAN).isNotBlank())
        val page = GuidePages.yogaLevels(group.levels)
        assertEquals(listOf<VoiceClip>(VoiceCue.GUIDE_YOGA_LEVELS, VoiceCue.GUIDE_GRID_HOW), page.opening())
        assertEquals(listOf<VoiceClip>(VoiceCue.GUIDE_BACK), page.extra)
    }

    @Test
    fun filteredProfilesNeverSeeOrHearAnUnavailableYogaLevel() {
        val s = AppSettings()
        val person = UserProfile(name = "Test", limitations = setOf(PhysicalLimitation.NO_FLOOR))
        val sessions = com.activetrainer.trainer.SuitableSessions.of(person, s)
        val menu = MenuCard.sessionsForGrid(sessions)
        val group = menu.filterIsInstance<MenuCard.YogaGroup>().single()
        assertEquals(listOf(GameKind.YOGA_TRAINER, GameKind.YOGA_FLOW), group.levels)
        assertFalse(group.contains(GameKind.ADVANCED_YOGA))
        val speech = GuidePages.yogaLevels(group.levels).opening()
        assertTrue(VoiceCue.GROUP_YOGA in speech)
        assertFalse(VoiceCue.GUIDE_YOGA_LEVELS in speech)
        assertFalse(group.spoken.text(AppLanguage.ENGLISH).contains("three", ignoreCase = true))
        val limited = person.copy(limitations = setOf(PhysicalLimitation.POOR_BALANCE))
        val noYoga = MenuCard.sessionsForGrid(com.activetrainer.trainer.SuitableSessions.of(limited, s))
        assertTrue(noYoga.none { it is MenuCard.YogaGroup || it.contains(GameKind.YOGA_TRAINER) })
    }

    @Test
    fun yogaDetailDescribesReturningToThePreviousPage() {
        for (kind in GameKind.entries.filter { it.isYoga }) {
            val details = GuidePages.session(kind, AppSettings(), memory, backToYoga = true)
            assertTrue(VoiceCue.GUIDE_BACK_LEFT in details.opening())
            assertTrue(VoiceCue.GUIDE_HOME_HOW in details.hint)
            assertFalse(VoiceCue.GUIDE_DETAIL_HOW in details.opening())
        }
    }

    @Test
    fun classTimeIncludesTheCurrentCoachingScriptWithoutChangingDurationChoices() {
        val base = AppSettings(voiceCoachOn = false)
        val narrated = base.copy(voiceCoachOn = true, voiceVolumePercent = 100f, coachFullExplanations = 1)
        for (kind in listOf(GameKind.YOGA_FLOW, GameKind.ADVANCED_YOGA)) {
            val nominal = requireNotNull(kind.minutes(base, memory))
            assertEquals(nominal, kind.coachedMinutes(base, memory))
            assertTrue(requireNotNull(kind.coachedMinutes(narrated, memory)) > nominal)
            assertEquals(nominal, kind.minutes(narrated, memory))
        }
        assertNull(GameKind.YOGA_TRAINER.coachedMinutes(narrated, memory))
    }
}
