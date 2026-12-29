package com.activetrainer.game

import com.activetrainer.audio.VoiceClip
import com.activetrainer.audio.VoiceCue
import com.activetrainer.game.motion.CoachMemory
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import com.activetrainer.settings.AppSettings
import com.activetrainer.trainer.UserProfile

/** What there is to say about a page of the menu. */
internal class GuidePage(
    /** The page is explained afresh when this changes. */
    val key: Any,
    /** How to choose, said again to someone who does nothing. */
    val hint: List<VoiceClip>,
    /** What else is possible here, after every second [hint]. */
    val extra: List<VoiceClip> = emptyList(),
    /** What this page is and how to choose on it, said once when it opens. */
    val opening: () -> List<VoiceClip>,
)

/** The words for each page of the menu. */
internal object GuidePages {
    fun people(cards: Int) = GuidePage(
        "people", listOf(VoiceCue.GUIDE_PICKER_HOW), if (MenuGrid.canScroll(cards)) listOf(VoiceCue.GUIDE_GRID_MORE) else emptyList(),
    ) { listOf(VoiceCue.GUIDE_PICKER, VoiceCue.GUIDE_PICKER_HOW) }

    fun home(person: UserProfile, minutes: Int?): GuidePage {
        val key = "home" to person.id
        if (person.needsDoctor) return GuidePage(key, listOf(VoiceCue.GUIDE_HOME_MORE), listOf(VoiceCue.GUIDE_SWITCH)) {
            listOf(VoiceCue.GUIDE_HOME_DOCTOR, VoiceCue.GUIDE_HOME_MORE)
        }
        return GuidePage(key, listOf(VoiceCue.GUIDE_HOME_HOW), listOf(VoiceCue.GUIDE_HOME_MORE, VoiceCue.GUIDE_STOP)) {
            listOfNotNull(
                if (person.heartCare) VoiceCue.GUIDE_HOME_HEART else VoiceCue.GUIDE_HOME, minutes?.let(::spokenMinutes),
                VoiceCue.GUIDE_HOME_HOW, VoiceCue.GUIDE_HOME_MORE, VoiceCue.GUIDE_SWITCH,
            )
        }
    }

    fun sessions(cards: Int, canGoBack: Boolean): GuidePage {
        val more = listOf(VoiceCue.GUIDE_GRID_MORE).filter { MenuGrid.canScroll(cards) }
        return GuidePage("sessions", listOf(VoiceCue.GUIDE_GRID_HOW), more + listOf(VoiceCue.GUIDE_BACK).filter { canGoBack }) {
            listOf(VoiceCue.GUIDE_GRID, VoiceCue.GUIDE_GRID_HOW) + more
        }
    }

    fun yogaLevels(levels: List<GameKind>): GuidePage =
        GuidePage(MenuView.YOGA_LEVELS to levels, listOf(VoiceCue.GUIDE_GRID_HOW), listOf(VoiceCue.GUIDE_BACK)) {
            val all = levels == GameKind.entries.filter { it.isYoga }
            listOf(if (all) VoiceCue.GUIDE_YOGA_LEVELS else VoiceCue.GROUP_YOGA, VoiceCue.GUIDE_GRID_HOW)
        }

    private val startAndBack = listOf(VoiceCue.GUIDE_HOME_HOW, VoiceCue.GUIDE_BACK_LEFT)

    fun session(
        kind: GameKind, s: AppSettings, memory: CoachMemory, backToYoga: Boolean = false,
        minutes: Int? = kind.coachedMinutes(s, memory),
    ): GuidePage {
        val length = listOf(VoiceCue.GUIDE_LENGTH_HOW).filter { kind.withNextLength(s) != null }
        val how = if (backToYoga) startAndBack else listOf(VoiceCue.GUIDE_DETAIL_HOW)
        return GuidePage(kind, how, length + VoiceCue.GUIDE_STOP) {
            listOfNotNull(VoiceCue.GUIDE_CHOSEN, kind.spokenName, kind.spokenAbout, minutes?.let(::spokenMinutes)) + how + length
        }
    }

    /** The question itself was asked when the page opened. */
    fun question(view: MenuView) = GuidePage(view, listOf(VoiceCue.HEART_READY)) { emptyList() }

    fun unwell() = GuidePage(MenuView.UNWELL, listOf(VoiceCue.GUIDE_BACK_LEFT)) { listOf(VoiceCue.GUIDE_BACK_LEFT) }

    fun progress(daysThisWeek: Int) = GuidePage(MenuView.PROGRESS, listOf(VoiceCue.GUIDE_BACK_LEFT)) {
        listOf(spokenWeek(daysThisWeek), VoiceCue.GUIDE_BACK_LEFT)
    }

    fun checkIn() = GuidePage(MenuView.CHECK_IN, listOf(VoiceCue.GUIDE_CHECK_IN_HOW)) { listOf(VoiceCue.GUIDE_CHECK_IN, VoiceCue.GUIDE_CHECK_IN_HOW) }

    fun painArea() = GuidePage(MenuView.PAIN_AREA, listOf(VoiceCue.GUIDE_CHECK_IN_HOW), listOf(VoiceCue.GUIDE_GRID_MORE)) {
        listOf(VoiceCue.GUIDE_PAIN_WHERE, VoiceCue.GUIDE_CHECK_IN_HOW, VoiceCue.GUIDE_GRID_MORE)
    }

    /** The results of [session]. */
    fun finished(session: Game, backToYoga: Boolean): GuidePage {
        val how = when {
            session.isPersonalSession -> listOf(VoiceCue.GUIDE_DONE_HOW)
            backToYoga -> startAndBack
            else -> listOf(VoiceCue.GUIDE_AGAIN_HOW)
        }
        return GuidePage(session, how) { how }
    }
}

/** What the camera sees of the people in front of it while a menu is open. */
internal data class GuideSight(
    val someone: Boolean,
    /** Someone stands in the middle, where their hands count. */
    val centred: Boolean = someone,
    /** Their hands have been down since the page opened, so that raising one means something. */
    val ready: Boolean = centred,
    /** They are choosing right now. */
    val choosing: Boolean = false,
    /** The card under their hand. */
    val aimed: MenuCard? = null,
    /** A line of someone else than the guide is being said. */
    val otherVoice: Boolean = false,
    /** The line about the song that plays now. */
    val song: VoiceClip? = null,
)

internal data class GuideTuning(val noticeMs: Long, val awayMs: Long, val repeatMs: Long, val repeats: Int) {
    companion object {
        fun from(s: AppSettings) = GuideTuning(
            noticeMs = (s.guideNoticeSeconds * 1000).toLong(), awayMs = s.guideAwaySeconds * 1000L,
            repeatMs = s.guideRepeatSeconds * 1000L, repeats = s.guideRepeats,
        )
    }
}

/**
 * The coach's voice in the menus. It greets whoever comes in front of the camera, tells what each page is and how to
 * choose with the hands, names the card the hand is on, and repeats itself a few times to someone who does nothing.
 */
internal class MenuGuide(
    private val language: () -> AppLanguage = { AppLocale.current },
    /** The hour of the day, for the greeting. */
    private val hour: () -> Int,
    private val speak: (VoiceClip) -> Unit,
) {
    /** Someone is there: seen for a moment, and not gone for long since. */
    var here = false
        private set
    private var seenMs = 0L
    private var goneMs = 0L
    private var introduced = false

    private var key: Any? = null
    private val lines = ArrayDeque<VoiceClip>()

    /** Until the line being said is over. */
    private var leftMs = 0L
    private var idleMs = 0L
    private var hints = 0
    private var remarks = 0
    private var aimed: MenuCard? = null
    private var aimedMs = 0L
    private var trouble: VoiceClip? = null
    private var troubleMs = 0L
    private var song: VoiceClip? = null

    /** The calm songs are short, so a page names only its first one. */
    private var songNamed = false

    /** Watches who is there; [page] is null while there is nothing to explain, as during a session. */
    fun advance(dtMs: Long, page: GuidePage?, sight: GuideSight, tuning: GuideTuning) {
        leftMs = (leftMs - dtMs).coerceAtLeast(0L)
        val greeting = watch(dtMs, sight.someone, tuning)
        if (page == null || !here) {
            forget()
            return
        }
        if (page.key != key || greeting) {
            open(page, tuning)
            if (greeting) greet()
        }
        if (!sight.someone) return
        val named = name(dtMs, sight)
        val stuck = remark(dtMs, sight, tuning)
        if (sight.otherVoice || named || stuck) return
        if (sight.choosing) {
            idleMs = 0L
            return
        }
        if (leftMs > 0L) return
        val next = lines.removeFirstOrNull()
        if (next != null) {
            say(next)
            return
        }
        if (sight.song != null && sight.song != song && !songNamed) {
            songNamed = true
            song = sight.song
            say(sight.song)
            return
        }
        idleMs += dtMs
        if (idleMs >= tuning.repeatMs && hints < tuning.repeats) {
            hints++
            lines += page.hint
            if (hints % 2 == 0) lines += page.extra
        }
    }

    /** Says [clip] now, about something the person just changed. */
    fun answer(clip: VoiceClip) {
        if (!here) return
        lines.clear()
        say(clip)
    }

    /** Puts [clip] before what the next page has to say. */
    fun first(clip: VoiceClip) {
        preface = clip
    }

    private var preface: VoiceClip? = null

    /** Whether someone just came. */
    private fun watch(dtMs: Long, someone: Boolean, tuning: GuideTuning): Boolean {
        if (someone) {
            seenMs += dtMs
            goneMs = 0L
            if (here || seenMs < tuning.noticeMs) return false
            here = true
            return true
        }
        goneMs += dtMs
        if (goneMs > FLICKER_MS) seenMs = 0L
        if (goneMs >= tuning.awayMs) here = false
        return false
    }

    private fun open(page: GuidePage, tuning: GuideTuning) {
        key = page.key
        lines.clear()
        preface?.let(lines::add)
        preface = null
        lines += page.opening()
        // The page is on the screen before the voice begins, and a line about the last page is cut off.
        leftMs = PAGE_PAUSE_MS
        idleMs = 0L
        hints = 0
        remarks = tuning.repeats
        songNamed = false
        aimed = null
        trouble = null
    }

    private fun greet() {
        val hello = when (hour()) {
            in 5..11 -> VoiceCue.GUIDE_MORNING
            in 16..20 -> VoiceCue.GUIDE_EVENING
            else -> VoiceCue.GUIDE_DAY
        }
        if (!introduced) lines.addFirst(VoiceCue.GUIDE_INTRO)
        introduced = true
        lines.addFirst(hello)
    }

    /** Names the card the hand has come to rest on. */
    private fun name(dtMs: Long, sight: GuideSight): Boolean {
        val card = sight.aimed.takeIf { sight.ready }
        aimedMs = if (card == aimed) aimedMs + dtMs else 0L
        aimed = card
        if (card == null || aimedMs < AIM_MS || aimedMs - dtMs >= AIM_MS) return false
        // Whoever points has understood the explanation.
        lines.clear()
        say(card.spoken)
        return true
    }

    /** Tells what keeps the hands from counting, when that lasts. */
    private fun remark(dtMs: Long, sight: GuideSight, tuning: GuideTuning): Boolean {
        val now = when {
            !sight.centred -> VoiceCue.GUIDE_MIDDLE
            !sight.ready -> VoiceCue.GUIDE_LOWER
            else -> null
        }
        troubleMs = if (now != null && now == trouble) troubleMs + dtMs else 0L
        trouble = now
        if (now == null || remarks == 0 || troubleMs < tuning.noticeMs * 2 || leftMs > 0L || sight.otherVoice) return false
        remarks--
        troubleMs = -tuning.repeatMs
        say(now)
        return true
    }

    private fun say(clip: VoiceClip) {
        speak(clip)
        leftMs = clip.durationMs(language()) + LINE_GAP_MS
        idleMs = 0L
    }

    private fun forget() {
        key = null
        lines.clear()
        aimed = null
        trouble = null
    }

    private companion object {
        /** A person is not gone when the camera misses them this briefly. */
        const val FLICKER_MS = 500L
        const val PAGE_PAUSE_MS = 400L
        const val LINE_GAP_MS = 350L

        /** A hand that only passes over a card stays shorter. */
        const val AIM_MS = 200L
    }
}
