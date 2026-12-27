package com.activetrainer.trainer

import com.activetrainer.audio.MusicMood
import com.activetrainer.audio.VoiceCue
import com.activetrainer.game.motion.CircuitSection
import com.activetrainer.i18n.AppLocale
import com.activetrainer.settings.AppSettings
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The daily exercise of someone after heart surgery or with a heart condition, after the home advice of cardiac
 * physiotherapists (sources in docs/heart-programme.md): a long warm-up, short efforts with easy stepping between
 * them, and a long cool-down. Everything is standing and unhurried; nothing is held for long, tested to the limit or
 * done on the floor. It starts once a doctor allowed it and builds up only while sessions feel comfortable.
 */
internal object HeartPlan {
    const val ENGINE = "active-trainer-heart-v1"

    /** What a new heart patient starts with: short, on most days of the week. */
    const val USUAL_MINUTES = 20
    const val USUAL_DAYS = 5

    private val WARM_UP = CircuitSection("Warm-Up", "گرم‌کردن", 0xFFFBBF24.toInt(), MusicMood.CALM)
    private val EFFORT = CircuitSection("Heart Work", "تمرین قلب", 0xFFFB7185.toInt(), MusicMood.CALM)
    private val COOL_DOWN = CircuitSection("Cool-Down", "سردکردن", 0xFF60A5FA.toInt(), MusicMood.CALM)

    /** Moves that pull on the breastbone, which needs its time to heal. */
    private val pullsOnChest = setOf("arms_open", "open_arms", "cross_reach", "knees_to_hands", "wall_push_up")

    /** What each level adds to the efforts. */
    private val effortsFromLevel = listOf(
        1 to listOf("march", "half_squat", "hamstring_curls"),
        2 to listOf("arms_open", "cross_reach"),
        3 to listOf("wall_push_up", "knees_to_hands"),
    )
    private const val EASY = "side_steps"

    fun highestLevel(settings: AppSettings): Int =
        1 + max(0, settings.heartMaxWorkSeconds - settings.heartStartWorkSeconds) / settings.heartWorkStepSeconds

    fun workSeconds(level: Int, settings: AppSettings): Int =
        (settings.heartStartWorkSeconds + (level - 1) * settings.heartWorkStepSeconds).coerceAtMost(max(settings.heartStartWorkSeconds, settings.heartMaxWorkSeconds))

    /** The breastbone has healed long enough for arm work. Without a known month it counts as recent. */
    fun chestHealed(profile: UserProfile, settings: AppSettings, now: YearMonth): Boolean =
        profile.heartSurgery?.let { ChronoUnit.MONTHS.between(it, now) >= settings.heartArmsAfterMonths } == true

    fun build(profile: UserProfile, history: List<WorkoutSessionRecord>, settings: AppSettings, nowMs: Long): PlannedWorkout {
        val notesEn = ArrayList<String>()
        val notesFa = ArrayList<String>()
        val month = YearMonth.from(Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()))

        val daysAway = history.maxOfOrNull { it.completedAtMs }?.let { ((nowMs - it).coerceAtLeast(0L) / DAY_MS).toInt() } ?: 0
        val lost = daysAway / settings.trainerDeloadAfterDays
        val level = (profile.heartLevel.coerceIn(1, highestLevel(settings)) - lost).coerceAtLeast(1)
        if (lost > 0) {
            notesEn += "Welcome back after $daysAway days. We start more gently today."
            notesFa += "بعد از ${AppLocale.num(daysAway)} روز خوش برگشتی. امروز آرام‌تر شروع می‌کنیم."
        }

        val limits = profile.limitations + history.take(2).flatMap { it.painAreas }
        val healed = chestHealed(profile, settings, month)
        if (!healed) {
            notesEn += if (profile.heartSurgery == null) "The month of surgery is not in the profile, so arm moves are left out."
            else "Arm moves are left out until the breastbone has healed."
            notesFa += if (profile.heartSurgery == null) "ماه عمل در پروفایل ثبت نشده؛ حرکت‌های دست کنار گذاشته شد."
            else "تا جوش خوردن کامل جناغ سینه، حرکت‌های دست کنار گذاشته شده."
        }
        notesEn += "Go at a pace where you can still talk. Keep a sturdy chair beside you."
        notesFa += "طوری تمرین کن که بتوانی راحت حرف بزنی. یک صندلی محکم کنارت بگذار."

        fun allowed(id: String) = checkNotNull(ExerciseCatalog.get(id)).takeIf { it.isSafeFor(limits) && (healed || id !in pullsOnChest) }
        val easy = checkNotNull(ExerciseCatalog.get(EASY))
        val warm = listOf(EASY, "march", "arms_open", "cross_reach").mapNotNull(::allowed)
        val cool = listOf(EASY, "open_arms").mapNotNull(::allowed)
        val efforts = effortsFromLevel.filter { it.first <= level }.flatMap { it.second }.mapNotNull(::allowed)

        val total = profile.preferredMinutes * 60
        val warmSeconds = total * settings.heartWarmUpPercent / 100
        val coolSeconds = total * settings.heartCoolDownPercent / 100
        val steps = ArrayList<PlannedStep>()
        fun add(exercise: CatalogExercise, section: CircuitSection, seconds: Int, rest: Int = 0) {
            steps += PlannedStep(steps.size, exercise, section, PlannedStepMode.TimedWork(seconds), rest)
        }
        blocks(warmSeconds).forEachIndexed { i, seconds -> add(warm[i % warm.size], WARM_UP, seconds) }

        val work = workSeconds(level, settings)
        val pause = settings.heartPauseSeconds
        val round = work + settings.heartEasySeconds + pause
        val rounds = ((total - warmSeconds - coolSeconds).toFloat() / round).roundToInt().coerceAtLeast(1)
        repeat(rounds) { i ->
            add(efforts[i % efforts.size], EFFORT, work, rest = pause)
            add(easy, EFFORT, settings.heartEasySeconds)
        }
        blocks(coolSeconds).forEachIndexed { i, seconds -> add(cool[i % cool.size], COOL_DOWN, seconds) }

        fun minutes(section: CircuitSection) = ((steps.filter { it.section == section }.sumOf { it.estimatedSeconds } + 30) / 60).coerceAtLeast(1)
        val parts = listOf(WARM_UP, EFFORT, COOL_DOWN).map(::minutes)
        return PlannedWorkout(
            profileId = profile.id,
            profileName = profile.name,
            mode = TrainerSessionMode.DAILY_PLAN,
            titleEn = "Heart Programme · ${profile.name}",
            titleFa = "برنامهٔ قلب · ${profile.name}",
            focusSummaryEn = "Warm-up ${parts[0]} · Heart ${parts[1]} · Cool-down ${parts[2]} min",
            focusSummaryFa = "گرم‌کردن ${AppLocale.num(parts[0])} · قلب ${AppLocale.num(parts[1])} · سردکردن ${AppLocale.num(parts[2])} دقیقه",
            steps = steps,
            coachNotesEn = notesEn,
            coachNotesFa = notesFa,
            provenance = PlanProvenance(PlanSource.OFFLINE_COACH, ENGINE, nowMs),
        )
    }

    /**
     * What the coach says as step [index] of [steps] begins, besides the move: every other effort whether talking is
     * still easy, in between to keep breathing, and at the cool-down why it does not end at once.
     */
    fun opener(steps: List<PlannedStep>, index: Int): VoiceCue? {
        val step = steps[index]
        val before = steps.getOrNull(index - 1) ?: return null
        if (step.section == COOL_DOWN) return VoiceCue.HEART_COOL_DOWN.takeIf { before.section != COOL_DOWN }
        val effort = steps.take(index).count(::isEffort)
        if (!isEffort(step) || effort == 0) return null
        return if (effort % 2 == 1) VoiceCue.HEART_TALK else VoiceCue.HEART_BREATHE
    }

    private fun isEffort(step: PlannedStep) = step.section == EFFORT && step.exercise.id != EASY

    /** [seconds] in blocks of about a minute, so nobody does one thing for long. */
    private fun blocks(seconds: Int): List<Int> {
        val count = (seconds.toFloat() / BLOCK_SECONDS).roundToInt().coerceAtLeast(1)
        return List(count) { i -> seconds / count + if (i < seconds % count) 1 else 0 }
    }

    /**
     * One level up after a session that was too easy, or after every second comfortable one in a row; one down after a
     * hard or painful one. Signs from the heart (HEART among [painAreas]) stop the programme until a doctor allows it again.
     */
    fun evaluate(
        profile: UserProfile, record: WorkoutSessionRecord, rpe: SessionRpe?, painAreas: Set<PhysicalLimitation>,
        settings: AppSettings, nowMs: Long, history: List<WorkoutSessionRecord>,
    ): AdaptationOutcome {
        val highest = highestLevel(settings)
        val level = profile.heartLevel.coerceIn(1, highest)
        val comfortable = setOf(SessionRpe.TOO_EASY, SessionRpe.JUST_RIGHT)
        val before = history.filter { it.id != record.id && it.provenance.engineId == ENGINE }.sortedByDescending { it.completedAtMs }
            .takeWhile { it.rpe in comfortable }.size
        val whole = record.durationMs >= profile.preferredMinutes * 60_000L * WHOLE_SHARE
        val symptoms = PhysicalLimitation.HEART in painAreas
        val next = when {
            symptoms -> 1
            rpe == SessionRpe.HARD || rpe == SessionRpe.PAIN -> level - 1
            !whole -> level
            rpe == SessionRpe.TOO_EASY -> level + 1
            rpe == SessionRpe.JUST_RIGHT && before % 2 == 1 -> level + 1
            else -> level
        }.coerceIn(1, highest)
        val work = workSeconds(next, settings)
        val (en, fa) = when {
            symptoms -> "Exercise is stopped until a doctor allows it again. If the pain or breathlessness is still there, call emergency now." to
                "تمرین متوقف شد تا پزشک دوباره اجازه بدهد. اگر درد یا تنگی نفس هنوز هست، همین حالا با اورژانس تماس بگیر."
            next > level -> "Well done. Next time each effort lasts $work seconds." to "آفرین. دفعهٔ بعد هر حرکت ${AppLocale.num(work)} ثانیه طول می‌کشد."
            next < level -> "Next time is gentler: each effort lasts $work seconds." to "دفعهٔ بعد آرام‌تر است: هر حرکت ${AppLocale.num(work)} ثانیه."
            rpe == SessionRpe.HARD || rpe == SessionRpe.PAIN -> "We stay at the gentlest level." to "روی آرام‌ترین سطح می‌مانیم."
            else -> "Well done. Next time stays the same." to "آفرین. دفعهٔ بعد همین‌قدر می‌ماند."
        }
        return AdaptationOutcome(
            updatedProfile = profile.copy(heartLevel = next, doctorApproved = profile.doctorApproved && !symptoms, lastActiveAtMs = nowMs),
            adaptationNoteEn = en,
            adaptationNoteFa = fa,
            suggestedLimitations = if (rpe == SessionRpe.PAIN) painAreas - profile.limitations else emptySet(),
        )
    }

    private const val BLOCK_SECONDS = 60
    private const val DAY_MS = 24L * 60L * 60L * 1000L

    /** The share of the planned time that counts as a whole session; half of one says nothing about being ready for more. */
    private const val WHOLE_SHARE = 0.7f
}
