package com.activetrainer.game.motion

import com.activetrainer.audio.CoachLines
import com.activetrainer.audio.MoveLine
import com.activetrainer.audio.MoveVoice
import com.activetrainer.audio.SoundFx
import com.activetrainer.audio.VoiceClip
import com.activetrainer.audio.VoiceCue
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import com.activetrainer.settings.AppSettings
import kotlin.math.ceil

/** Where the coach's words go. */
internal interface CoachOutput {
    fun speak(clip: VoiceClip)
    fun play(sfx: SoundFx.Sfx)
}

internal class SoundCoachOutput(private val sound: SoundFx) : CoachOutput {
    override fun speak(clip: VoiceClip) = sound.speak(clip, interrupt = true)
    override fun play(sfx: SoundFx.Sfx) = sound.play(sfx)
}

/** The kind of session: how the coach greets, places and sends off the person, and what it says between moves. */
internal enum class CoachStyle(
    val wait: VoiceCue?,
    val welcome: VoiceCue?,
    val unseen: VoiceCue?,
    val go: VoiceCue?,
    /** "Halfway there" is for efforts, not for slow or healing moves. */
    val callsHalfway: Boolean = false,
    /** Tells what to do if a move hurts. */
    val care: Boolean = false,
    /** Counts the last seconds aloud. */
    val counts: Boolean = true,
) {
    KNEE(VoiceCue.WAIT_KNEE, VoiceCue.WELCOME_KNEE, VoiceCue.SEE_SIDE, VoiceCue.COUNT_GO, care = true),
    BACK(VoiceCue.WAIT_BACK, VoiceCue.WELCOME_BACK, VoiceCue.SEE_SIDE, VoiceCue.COUNT_GO, care = true),
    NECK(VoiceCue.WAIT_NECK, VoiceCue.WELCOME_NECK, VoiceCue.SEE_FLOOR, VoiceCue.COUNT_GO, care = true),
    DISC(VoiceCue.WAIT_DISC, VoiceCue.WELCOME_DISC, VoiceCue.SEE_FLOOR, VoiceCue.COUNT_GO, care = true),
    VEINS(VoiceCue.WAIT_VEINS, VoiceCue.WELCOME_VEINS, VoiceCue.SEE_FLOOR, VoiceCue.COUNT_GO, care = true),
    STRETCH(VoiceCue.WAIT_STRETCH, VoiceCue.WELCOME_STRETCH, VoiceCue.SEE_FLOOR, VoiceCue.COUNT_GO, care = true),
    ADVANCED_YOGA(VoiceCue.WAIT_STRETCH, VoiceCue.WELCOME_ADV_YOGA, VoiceCue.SEE_FLOOR, VoiceCue.COUNT_GO, care = true),
    DESK(VoiceCue.WAIT_STAND, VoiceCue.WELCOME_DESK, VoiceCue.SEE_STAND, VoiceCue.COUNT_GO),
    WORKOUT(VoiceCue.WAIT_STAND, VoiceCue.WELCOME_WORKOUT, VoiceCue.SEE_STAND, VoiceCue.WORKOUT_GO, callsHalfway = true),
    HEART(VoiceCue.WAIT_STAND, VoiceCue.WELCOME_HEART, VoiceCue.SEE_STAND, VoiceCue.WORKOUT_GO, callsHalfway = true),
    HEART_CARE(VoiceCue.WAIT_STAND, VoiceCue.WELCOME_HEART_CARE, VoiceCue.SEE_STAND, VoiceCue.COUNT_GO, care = true),
    YOGA(VoiceCue.WAIT_STAND, VoiceCue.WELCOME_YOGA, VoiceCue.SEE_STAND, null, counts = false),

    /** The hand routine has its own coaching; only the seconds are ticked off. */
    HAND(null, null, null, null, counts = false),
}

/** One step of a session, as the coach needs to know it. */
internal class SpokenStep(
    /** The move's library and name, such as `desk:QUAD_SET`; null for a move with its own coaching. */
    val move: String?,
    val restMs: Long,
    val workMs: Long,
    /** What the pause before the move is, said first if there is room for it. Without a pause only a needed one is said, as the move starts. */
    val opener: VoiceCue? = null,
    /** The opener matters even in a short pause, as for a water break. */
    val openerNeeded: Boolean = false,
    /** The set's goal, such as "ten repetitions". */
    val target: VoiceClip? = null,
    /** The same move again: only its goal is said. */
    val again: Boolean = false,
    val seated: Boolean = false,
    /** On the floor or seen from the side, where "step back" would not help. */
    val onFloor: Boolean = false,
    /** Said first in the pause if the person earned it, so it needs room too. */
    val mayAnnounce: VoiceClip? = null,
)

/** A sentence in the plan, and what about the move it tells. */
internal class PlannedLine(val clip: VoiceClip, val about: MoveLine? = null)

/** What the coach says for one step: in the pause before it, as it starts, and later on. */
internal class StepScript(
    val step: SpokenStep,
    val voice: MoveVoice?,
    val full: Boolean,
    val pause: List<PlannedLine>,
    val early: List<PlannedLine>,
    val later: List<Pair<Long, PlannedLine>>,
    /** How long the pause before the move lasts, with time for everything in it. */
    val pauseMs: Long,
) {
    fun line(kind: MoveLine): VoiceClip? = voice?.let { CoachLines.of(it, kind) }
}

/**
 * Lays out what the coach says over a session. A move is explained in full in the person's first sessions, once per
 * session; after that the coach only names it. Pauses grow to fit the words, in whichever language they are longer.
 */
internal object SessionScript {
    fun write(steps: List<SpokenStep>, style: CoachStyle, config: SpokenCoachConfig, memory: CoachMemory): List<StepScript> {
        if (!config.enabled) return steps.map { silent(it) }
        val explained = HashSet<String>()
        return steps.mapIndexed { i, step -> script(i, i == steps.lastIndex && i > 0, step, style, config, memory, explained) }
    }

    private fun silent(step: SpokenStep) =
        StepScript(step, step.move?.let(CoachLines::voiceOf), false, emptyList(), emptyList(), emptyList(), step.restMs)

    private fun script(
        index: Int, last: Boolean, step: SpokenStep, style: CoachStyle, config: SpokenCoachConfig, memory: CoachMemory, explained: MutableSet<String>,
    ): StepScript {
        val voice = step.move?.let(CoachLines::voiceOf)
        if (voice == null) {
            val said = listOfNotNull(step.opener).map { PlannedLine(it) }.takeIf { step.openerNeeded || lengthOf(it) <= step.restMs }.orEmpty()
            return StepScript(step, null, false, said, emptyList(), emptyList(), step.restMs)
        }
        fun line(kind: MoveLine) = CoachLines.of(voice, kind)?.let { PlannedLine(it, kind) }
        val full = memory.timesExplained(voice.family) < config.fullExplanations && !step.again && explained.add(voice.family)
        val target = step.target?.let { PlannedLine(it) }
        val brief = if (step.again) listOfNotNull(target) else listOfNotNull(line(MoveLine.BRIEF), target)
        val careful = style.care || style == CoachStyle.DESK
        val explanation = listOfNotNull(
            line(MoveLine.WHY), line(MoveLine.START), line(MoveLine.DO), line(MoveLine.WRONG).takeIf { careful }, target,
        )

        // The first step always gets its explanation up front; a flowing move without a pause is explained as it starts.
        val paused = step.restMs > 0L || (index == 0 && full)
        if (!paused) {
            val choices = if (full) {
                listOf(listOf(MoveLine.WHY, MoveLine.DO), listOf(MoveLine.DO)).map { kinds -> kinds.mapNotNull(::line) } + listOf(brief)
            } else {
                listOf(brief)
            }
            val opener = listOfNotNull(step.opener?.takeIf { step.openerNeeded }?.let { PlannedLine(it) })
            val early = opener + choices.firstOrNull { it.isNotEmpty() && lengthOf(opener + it) <= step.workMs * EARLY_SHARE }.orEmpty()
            return StepScript(step, voice, full, emptyList(), early, later(full, careful, style, step, ::line), step.restMs)
        }
        val lead = when {
            index == 0 -> if (full) style.welcome else VoiceCue.MOVE_FIRST
            last -> VoiceCue.MOVE_LAST
            step.again -> VoiceCue.SET_SAME
            else -> null
        }?.let { PlannedLine(it) }
        val needed = listOfNotNull(lead) + if (full) explanation else brief
        val opener = step.opener?.takeIf { lead == null || step.openerNeeded }?.let { PlannedLine(it) }
        val withOpener = listOfNotNull(opener) + needed
        val reserveMs = step.mayAnnounce?.let { longest(it) + SessionVoice.GAP_MS } ?: 0L
        val said = if (step.openerNeeded || pauseFor(withOpener, style) + reserveMs <= step.restMs) withOpener else needed
        val pauseMs = maxOf(step.restMs, pauseFor(said, style) + reserveMs)
        return StepScript(step, voice, full, said, emptyList(), later(full, careful, style, step, ::line), pauseMs)
    }

    private fun later(full: Boolean, careful: Boolean, style: CoachStyle, step: SpokenStep, line: (MoveLine) -> PlannedLine?): List<Pair<Long, PlannedLine>> {
        if (!full) return emptyList()
        val kind = if (style.care) MoveLine.PAIN else if (careful) return emptyList() else MoveLine.WRONG
        return listOfNotNull(line(kind)?.let { minOf((step.workMs * LATER_SHARE).toLong(), LATER_MS) to it })
    }

    private fun lengthOf(lines: List<PlannedLine>) = SessionVoice.LEAD_MS + lines.sumOf { longest(it.clip) + SessionVoice.GAP_MS }

    private fun pauseFor(lines: List<PlannedLine>, style: CoachStyle) =
        lengthOf(lines) + if (style.counts) SessionVoice.COUNT_ROOM_MS else SessionVoice.SETTLE_MS

    /** Someone may switch the language halfway, so there is room for either. */
    private fun longest(clip: VoiceClip) = AppLanguage.entries.maxOf { clip.durationMs(it) }

    /** The most of a move's own time an explanation may take, and when the reminder during it comes. */
    private const val EARLY_SHARE = 0.55f
    private const val LATER_SHARE = 0.4f
    private const val LATER_MS = 12_000L
}

/** A long line's caption, a few whole sentences at a time as they are said, since the panel has room for three lines. */
internal object CaptionPages {
    private const val LONGEST = 90
    private val sentenceEnd = Regex("(?<=[.!?؟])\\s+")
    private var text = ""
    private var pages = listOf("")

    /** The part of [line] being said once [progress] (0..1) of it is over. */
    @Synchronized
    fun at(line: String, progress: Float): String {
        if (line != text) {
            text = line
            pages = split(line)
        }
        var left = progress.coerceIn(0f, 1f) * pages.sumOf { it.length }
        return pages.firstOrNull { page -> (left < page.length).also { left -= page.length } } ?: pages.last()
    }

    fun split(line: String): List<String> = line.split(sentenceEnd).fold(emptyList()) { pages, sentence ->
        val last = pages.lastOrNull()
        if (last != null && last.length + 1 + sentence.length <= LONGEST) pages.dropLast(1) + "$last $sentence" else pages + sentence
    }
}

/** What the demonstration should show while the coach talks. */
internal enum class Showing {
    /** Whatever the session shows by itself. */
    OWN,

    /** The starting position, held. */
    START,

    /** The move. */
    MOVE,

    /** The common mistake next to the right way. */
    COMPARE,
}

/** Who the coach is speaking to right now (or just addressed), for on-body and panel callouts. */
internal data class CoachAttention(
    /** The addressed player slot, or null when addressing everyone together. */
    val slot: Int?,
    val place: GroupPlace?,
    val text: String,
    val fixed: Boolean = false,
)

/** One moment of a session. */
internal class VoiceFrame(
    val step: Int,
    val working: Boolean,
    val stageMs: Long,
    val leftMs: Long,
    /** The stage ends with the clock, so its last seconds can be counted. */
    val clocked: Boolean = true,
    /** Breathing in or out, where the session paces the breath. */
    val inhaling: Boolean? = null,
    val people: List<PersonForm> = emptyList(),
    /** Someone's body is in view well enough to follow. */
    val seen: Boolean = true,
)

/**
 * The coach's voice through a session: it gets people into view, counts in, explains each move in the pause before it,
 * and while they work says the one thing that matters most. One sentence at a time, never over the final countdown.
 * It keeps time by the session's own clock, so a paused session does not lose its place.
 */
internal class SessionVoice(
    steps: List<SpokenStep>,
    private val style: CoachStyle,
    private var config: SpokenCoachConfig,
    private val memory: CoachMemory,
    private val out: CoachOutput,
    countdownSeconds: Int,
    private val language: () -> AppLanguage = { AppLocale.current },
) {
    val scripts: List<StepScript> = SessionScript.write(steps, style, config, memory)

    private val countdownMs = countdownSeconds * 1000L
    var countdownLeftMs = countdownMs
        private set
    var started = false
        private set

    /** Nobody has been seen yet. */
    val waiting: Boolean get() = !started && countdownLeftMs == countdownMs

    private val corrections = SpokenCorrections(config)
    private val queue = ArrayDeque<PlannedLine>()
    private val later = ArrayDeque<Pair<Long, PlannedLine>>()
    private var current: PlannedLine? = null
    private var currentMs = 0L
    private var currentLength = 0L
    private var gapMs = 0L
    private var step = -1
    private var working = false
    private var announced: VoiceClip? = null
    private var waitedMs = 0L
    private var unseenMs = 0L
    private var sinceUnseenMs = Long.MAX_VALUE / 2
    private var tick = -1
    private var praised = false
    private var halfwaySaid = false
    private var goodMs = 0L
    private var goodReps = 0
    private var judgedReps = 0
    private var lastGood = 0
    private var lastInhaling: Boolean? = null
    private var scripted = false

    private var waitedForFixMs = 0L
    private var attentionClip: CoachAttention? = null
    private var attentionLeftMs = 0L

    /** The active or recent spoken correction/praise and who it is directed at. */
    val attention: CoachAttention? get() = attentionClip?.takeIf { attentionLeftMs > 0L }

    /** A mistake was mentioned and not yet put right, so the move's clock should wait. */
    val holdsClock: Boolean get() = working && !counting && corrections.waiting && waitedForFixMs < config.fixWaitMs

    /** The last seconds are being counted, and those do not stop. */
    private var counting = false

    var showing = Showing.OWN
        private set

    /** How long the demonstration has been showing this. */
    var showingMs = 0L
        private set

    val caption: String?
        get() = current?.takeIf { config.captions && it.clip !in UNWRITTEN }?.clip?.text(language())
            ?.let { CaptionPages.at(it, currentMs.toFloat() / currentLength.coerceAtLeast(1L)) }
    val captions: Boolean get() = config.captions

    val waitLine: VoiceClip? get() = style.wait
    private var settings: AppSettings? = null

    fun configure(settings: AppSettings) {
        if (settings === this.settings) return
        this.settings = settings
        val config = SpokenCoachConfig.from(settings)
        this.config = config
        corrections.configure(config)
    }

    /** With nobody in view, says how to get into it, and again now and then. */
    fun waitForPerson(dtMs: Long, line: VoiceClip? = style.wait) {
        if (started || line == null) return
        val before = waitedMs - WAIT_LEAD_MS
        waitedMs += dtMs
        val now = waitedMs - WAIT_LEAD_MS
        if (now >= 0L && (before < 0L || before / config.waitRepeatMs != now / config.waitRepeatMs)) out.speak(line)
    }

    /** Counts down once someone is in view; true when the session is running. */
    fun countIn(dtMs: Long, personInView: Boolean, waitLine: VoiceClip? = style.wait): Boolean {
        if (started) return true
        if (!personInView) {
            waitForPerson(dtMs, waitLine)
            return false
        }
        countdownLeftMs = (countdownLeftMs - dtMs).coerceAtLeast(0L)
        if (countdownLeftMs > 0L) {
            // With an explanation up next, "go" would be too soon.
            countSecond(ceil(countdownLeftMs / 1000.0).toInt(), aloud = style.counts && scripts.first().pause.isEmpty())
            return false
        }
        begin()
        return true
    }

    /** Starts without the countdown. */
    fun begin() {
        started = true
        countdownLeftMs = 0L
        tick = -1
        if (config.soundOn) out.play(SoundFx.Sfx.GO)
    }

    private fun countSecond(second: Int, aloud: Boolean) {
        if (second == tick || second <= 0) return
        tick = second
        if (config.soundOn) out.play(SoundFx.Sfx.TICK)
        if (aloud) VoiceCue.forCountdown(second)?.let(::cutIn)
    }

    /** Says [clip] as soon as the next stage begins, before anything planned there. */
    fun announce(clip: VoiceClip) {
        announced = clip
    }

    /** Says [clip] now, over anything else, as at the end of the session. */
    fun finish(clip: VoiceClip) {
        cutIn(clip)
        queue.clear()
    }

    /** The session was held up, and [clip] was said over the coach: takes the sentence it cut off from the top. */
    fun resumed(clip: VoiceClip) {
        val cut = current ?: return
        if (currentMs < currentLength) queue.addFirst(cut)
        current = null
        gapMs = clip.durationMs(language()) + GAP_MS
    }

    fun frame(dtMs: Long, f: VoiceFrame) {
        if (f.step != step || f.working != working) enter(f)
        advance(dtMs)
        if (f.working) {
            if (holdsClock) waitedForFixMs += dtMs
            observe(dtMs, f)
        }
        val left = ceil(f.leftMs / 1000.0).toInt()
        counting = f.clocked && left <= 3
        if (counting) {
            countSecond(left, aloud = style.counts)
            queue.clear()
        } else {
            tick = -1
            if (current == null && gapMs <= 0L) speakNext(f)
        }
        show(dtMs, f)
    }

    private fun enter(f: VoiceFrame) {
        val movedOn = f.step != step
        step = f.step
        working = f.working
        queue.clear()
        later.clear()
        current = null
        tick = -1
        gapMs = 0L
        lastInhaling = null
        val script = scripts.getOrNull(step)
        scripted = script != null && (script.pause.isNotEmpty() || script.early.isNotEmpty())
        val extra = announced?.let { PlannedLine(it) }
        announced = null
        if (!f.working) {
            gapMs = LEAD_MS
            attentionClip = null
            attentionLeftMs = 0L
            extra?.let(queue::add)
            script?.pause?.let(queue::addAll)
            return
        }
        corrections.startStep(script?.step?.seated == true)
        waitedForFixMs = 0L
        attentionClip = null
        attentionLeftMs = 0L
        praised = false
        halfwaySaid = false
        goodMs = 0L
        goodReps = 0
        judgedReps = 0
        lastGood = 0
        unseenMs = 0L
        script?.later?.let(later::addAll)
        val early = script?.early.orEmpty()
        when {
            extra != null || early.isNotEmpty() -> {
                extra?.let(queue::add)
                queue.addAll(early)
                if (!movedOn || extra == null) gapMs = EARLY_LEAD_MS
            }
            script?.full == true && style.care -> say(PlannedLine(VoiceCue.DO_WITH_ME))
            else -> style.go?.let { say(PlannedLine(it)) }
        }
    }

    private fun advance(dtMs: Long) {
        gapMs = (gapMs - dtMs).coerceAtLeast(0L)
        sinceUnseenMs += dtMs
        if (attentionLeftMs > 0L) {
            attentionLeftMs = (attentionLeftMs - dtMs).coerceAtLeast(0L)
            if (attentionLeftMs == 0L) attentionClip = null
        }
        val line = current ?: return
        currentMs += dtMs
        if (currentMs < currentLength) return
        current = null
        gapMs = GAP_MS
        // Knowing how to do the move is what counts as having had it explained.
        if (line.about == MoveLine.DO) scripts.getOrNull(step)?.voice?.let { memory.markExplained(it.family) }
    }

    private fun observe(dtMs: Long, f: VoiceFrame) {
        corrections.observe(dtMs, f.people)
        unseenMs = if (f.seen) 0L else unseenMs + dtMs
        if (f.people.any { it.held }) goodMs = if (f.people.any { it.good }) goodMs + dtMs else 0L
        val judged = f.people.sumOf { it.judgedReps }
        val good = f.people.sumOf { it.goodReps }
        if (judged > judgedReps) {
            // Reps in a row: one bad rep starts the count again.
            goodReps = if (good - lastGood >= judged - judgedReps) goodReps + (good - lastGood) else 0
        }
        judgedReps = judged
        lastGood = good
    }

    private fun speakNext(f: VoiceFrame) {
        // A clock that waits leaves the coach time to say it again.
        val room = f.leftMs + (if (holdsClock) config.fixWaitMs - waitedForFixMs else 0L) - if (f.clocked) COUNT_ROOM_MS else 0L
        fun fits(clip: VoiceClip) = clip.durationMs(language()) <= room
        while (queue.isNotEmpty()) {
            val line = queue.removeFirst()
            if (fits(line.clip)) return say(line)
        }
        breathe(f, room)
        if (current != null || !f.working || !config.enabled || style == CoachStyle.HAND) return
        val script = scripts.getOrNull(step) ?: return
        if (script.voice == null) return
        later.firstOrNull()?.takeIf { f.stageMs >= it.first }?.let {
            later.removeFirst()
            if (fits(it.second.clip)) return say(it.second)
        }
        if (unseenMs >= config.unseenMs && sinceUnseenMs >= config.waitRepeatMs) {
            val clip = if (style.unseen == VoiceCue.SEE_STAND && script.step.onFloor) VoiceCue.SEE_FLOOR else style.unseen
            if (clip != null && fits(clip)) {
                sinceUnseenMs = 0L
                return say(PlannedLine(clip))
            }
        }
        if (f.stageMs < SETTLE_MS) return
        corrections.next(script.line(MoveLine.WRONG), script.line(MoveLine.DO))?.let {
            val lang = language()
            val lead = it.who?.let { w -> w.durationMs(lang) + GAP_MS } ?: 0L
            val line = listOf(PlannedLine(it.clip, it.about), PlannedLine(it.brief)).firstOrNull { l -> l.clip.durationMs(lang) + lead <= room } ?: return@let
            corrections.spoken(it)
            attentionClip = CoachAttention(
                slot = it.slot,
                place = it.place,
                text = line.clip.text(lang),
                fixed = it.kind == null,
            )
            attentionLeftMs = lead + line.clip.durationMs(lang) + ATTENTION_LINGER_MS
            if (it.who == null) return say(line)
            queue.addFirst(line)
            return say(PlannedLine(it.who))
        }
        val doingWell = !praised && !corrections.spokeInStep && (goodMs >= config.praiseHoldMs || goodReps >= config.praiseReps)
        val halfway = style.callsHalfway && !halfwaySaid && f.clocked && script.step.workMs >= HALFWAY_FROM_MS && f.stageMs * 2 >= f.stageMs + f.leftMs
        if (halfway) {
            halfwaySaid = true
            if (fits(VoiceCue.WORKOUT_HALFWAY)) return say(PlannedLine(VoiceCue.WORKOUT_HALFWAY))
        }
        if (doingWell && fits(VoiceCue.NICE_FORM)) {
            praised = true
            say(PlannedLine(VoiceCue.NICE_FORM))
        }
    }

    private fun breathe(f: VoiceFrame, room: Long) {
        val inhaling = f.inhaling ?: return
        if (f.stageMs < SETTLE_MS || inhaling == lastInhaling) return
        lastInhaling = inhaling
        val clip = if (inhaling) VoiceCue.BREATHE_IN else VoiceCue.BREATHE_OUT
        if (clip.durationMs(language()) <= room) say(PlannedLine(clip))
    }

    private fun say(line: PlannedLine) {
        current = line
        currentMs = 0L
        currentLength = line.clip.durationMs(language())
        gapMs = 0L
        out.speak(line.clip)
    }

    /** Says [clip] over whatever is being said. */
    private fun cutIn(clip: VoiceClip) = say(PlannedLine(clip))

    private fun show(dtMs: Long, f: VoiceFrame) {
        val about = current?.about
        val next = when {
            about == MoveLine.WRONG -> Showing.COMPARE
            f.working -> Showing.OWN
            counting && scripted -> Showing.START
            about == MoveLine.START -> Showing.START
            about != null -> Showing.MOVE
            // Between two sentences the figure carries on; once all is said it waits in the starting position.
            queue.isNotEmpty() || !scripted -> showing.takeIf { it != Showing.COMPARE && f.stageMs > LEAD_MS } ?: Showing.OWN
            else -> Showing.START
        }
        showingMs = if (next == showing) showingMs + dtMs else 0L
        showing = next
    }

    internal companion object {
        /** A breath before the first word of a stage, and between sentences. */
        const val LEAD_MS = 600L
        const val GAP_MS = 350L
        private const val EARLY_LEAD_MS = 200L

        /** Room for "three, two, one". */
        const val COUNT_ROOM_MS = 3_200L

        /** How long people get to settle into a move before anything about it is said. */
        const val SETTLE_MS = 2_500L

        private const val WAIT_LEAD_MS = 1_500L

        /** The screen counts down by itself. */
        private val UNWRITTEN = setOf<VoiceClip>(VoiceCue.COUNT_3, VoiceCue.COUNT_2, VoiceCue.COUNT_1, VoiceCue.COUNT_GO, VoiceCue.WORKOUT_GO)

        /** Moves shorter than this are over before a halfway point is worth calling. */
        private const val HALFWAY_FROM_MS = 25_000L

        /** How long an on-body/panel callout stays readable after the coach finishes saying it. */
        private const val ATTENTION_LINGER_MS = 2_500L
    }
}

/** A session's length for the screen, rounded, at least one minute. */
internal fun wholeMinutes(ms: Long): Int = ((ms + 30_000L) / 60_000L).toInt().coerceAtLeast(1)
