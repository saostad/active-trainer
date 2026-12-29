package com.activetrainer.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import com.activetrainer.audio.MusicMood
import com.activetrainer.audio.SoundFx
import com.activetrainer.audio.VoiceClip
import com.activetrainer.audio.VoiceCue
import com.activetrainer.game.Game
import com.activetrainer.game.GameEffects
import com.activetrainer.game.GameKind
import com.activetrainer.game.GameProgressRepository
import com.activetrainer.game.GameSpace
import com.activetrainer.game.GameSummary
import com.activetrainer.game.Palette
import com.activetrainer.game.ParticleStyle
import com.activetrainer.game.PlayerFormHighlight
import com.activetrainer.game.Studio
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.pose.FrameTransform
import com.activetrainer.pose.TrackedPlayer
import com.activetrainer.settings.AppSettings
import com.activetrainer.trainer.ExerciseLogEntry
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

internal data class BreathState(val level: Float, val inhaling: Boolean)

internal fun computeBreathState(restElapsedMs: Long, cycleMs: Long): BreathState {
    val phase = (restElapsedMs.coerceAtLeast(0L) % cycleMs) / cycleMs.toFloat()
    val inhaling = phase < 0.5f
    val halfT = if (inhaling) phase * 2f else (1f - phase) * 2f
    val level = ((1f - cos(halfT * PI.toFloat())) / 2f).coerceIn(0f, 1f)
    return BreathState(level, inhaling)
}

internal enum class WorkoutStage { REST, WORK, COMPLETE }

internal sealed interface WorkoutEvent {
    data object ENTER_WORK : WorkoutEvent
    data object ENTER_REST : WorkoutEvent
    data class REP_SCORED(val slot: Int, val stepReps: Int, val totalReps: Int) : WorkoutEvent
    data object SESSION_COMPLETE : WorkoutEvent
}

private fun SessionFormCoach.startExercise(exercise: MorningExercise) =
    startExercise(MoveForms.of(exercise), exercise.tempoMs)

internal class MorningWorkoutLogic(
    private val schedule: List<ScheduledWorkoutStep>,
    private val tolerance: Float,
    playerCount: Int,
    form: FormCheckConfig = FormCheckConfig.from(AppSettings()),
) {
    var stepIndex = 0
        private set
    var stage = if (schedule.first().restMs == 0L) WorkoutStage.WORK else WorkoutStage.REST
        private set
    var stageElapsedMs = 0L
        private set
    private val totalDurationMs = schedule.sumOf { it.totalMs }
    var elapsedMs = 0L
        private set

    /** While a mistake is being put right the move goes on but its clock stands still, so no time to do it right is lost. */
    var clockWaits = false
    private var waitedMs = 0L

    private val stageDurationMs: Long get() = if (stage == WorkoutStage.REST) currentStep.restMs else currentStep.workMs + waitedMs
    val stageLeftMs: Long get() = stageDurationMs - stageElapsedMs

    val totalReps = IntArray(playerCount.coerceAtLeast(1))
    val stepReps = IntArray(playerCount.coerceAtLeast(1))
    val stretchSeconds = IntArray(playerCount.coerceAtLeast(1))
    private val stretchMsAccum = LongArray(playerCount.coerceAtLeast(1))
    private val stretchMsBefore = LongArray(playerCount.coerceAtLeast(1))
    private val log = StepLog(playerCount)
    var caloriesBurned = 0f
        private set

    private val detectors = Array(playerCount.coerceAtLeast(1)) { ExerciseRepDetector(schedule.first().exercise, form.squatDepth) }
    val formCoach = SessionFormCoach(playerCount, form).apply { startExercise(schedule.first().exercise) }
    val lastUpdates = arrayOfNulls<TrackUpdate>(playerCount.coerceAtLeast(1))
    private val events = mutableListOf<WorkoutEvent>()

    val currentStep: ScheduledWorkoutStep get() = schedule[stepIndex.coerceIn(0, schedule.lastIndex)]
    /** The step after the one on the card, which during a rest is already the coming one: a rest belongs to the step it precedes. */
    val nextStep: ScheduledWorkoutStep? get() = schedule.getOrNull(stepIndex + 1)
    val totalSteps: Int get() = schedule.size
    val isComplete: Boolean get() = stage == WorkoutStage.COMPLETE

    val remainingSessionSeconds: Int
        get() = ceil(((totalDurationMs - elapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()

    val stageSecondsLeft: Int
        get() = ceil(stageLeftMs.coerceAtLeast(0L) / 1000.0).toInt()

    val stageProgress: Float
        get() = (stageElapsedMs.toFloat() / stageDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)

    val sessionProgress: Float
        get() = if (totalDurationMs <= 0L) 1f else (elapsedMs.toFloat() / totalDurationMs).coerceIn(0f, 1f)

    fun consumeEvents(): List<WorkoutEvent> = events.toList().also { events.clear() }

    private fun result(slot: Int) = StepLog.Result(
        stepReps[slot], ((stretchMsAccum[slot] - stretchMsBefore[slot]) / 1000L).toInt(), formCoach.stepGoodReps[slot], formCoach.stepJudgedReps[slot],
    )

    /** What [slot] did in each move so far. */
    fun entries(slot: Int): List<ExerciseLogEntry> =
        log.entries(slot, currentStep.exercise.moveKey, stageElapsedMs, if (stage == WorkoutStage.WORK) result(slot) else null)

    internal fun jumpTo(targetStepIndex: Int, targetStage: WorkoutStage) {
        stretchMsAccum.copyInto(stretchMsBefore)
        stepIndex = targetStepIndex.coerceIn(0, schedule.lastIndex)
        stage = if (targetStage == WorkoutStage.REST && currentStep.restMs <= 0L) WorkoutStage.WORK else targetStage
        stageElapsedMs = 0L
        waitedMs = 0L
        stepReps.fill(0)
        detectors.forEach { it.reset(currentStep.exercise) }
        formCoach.startExercise(currentStep.exercise)
        lastUpdates.fill(null)
        events.clear()
    }

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>) {
        if (stage == WorkoutStage.COMPLETE || dtMs <= 0L) return

        var remainingDt = dtMs
        while (remainingDt > 0L && stage != WorkoutStage.COMPLETE) {
            val stageDur = stageDurationMs
            val chunk = if (stageDur <= 0L) 0L else remainingDt.coerceAtMost((stageDur - stageElapsedMs).coerceAtLeast(1L))
            remainingDt -= chunk
            stageElapsedMs += chunk
            if (stage == WorkoutStage.WORK && clockWaits) waitedMs += chunk else elapsedMs += chunk

            if (stage == WorkoutStage.WORK && poses.isNotEmpty()) {
                caloriesBurned += currentStep.exercise.kcalPerMin * (chunk / 60_000f)
            }

            for (slot in totalReps.indices) {
                val raw = detectors[slot].update(chunk, poses[slot], tolerance)
                val update = formCoach.coach(slot, poses[slot], raw, chunk, working = stage == WorkoutStage.WORK)
                lastUpdates[slot] = update
                if (stage == WorkoutStage.WORK) {
                    if (update.repAdded) {
                        stepReps[slot]++
                        totalReps[slot]++
                        events += WorkoutEvent.REP_SCORED(slot, stepReps[slot], totalReps[slot])
                    }
                    if (update.stretchAligned) {
                        stretchMsAccum[slot] += chunk
                        stretchSeconds[slot] = (stretchMsAccum[slot] / 1000L).toInt()
                    }
                }
            }

            if (stage == WorkoutStage.REST && stageElapsedMs >= currentStep.restMs) {
                stage = WorkoutStage.WORK
                stageElapsedMs = 0L
                stepReps.fill(0)
                detectors.forEach { it.reset(currentStep.exercise) }
                formCoach.startExercise(currentStep.exercise)
                events += WorkoutEvent.ENTER_WORK
            } else if (stage == WorkoutStage.WORK && stageElapsedMs >= stageDurationMs) {
                log.finish(currentStep.exercise.moveKey, stageDurationMs, ::result)
                waitedMs = 0L
                stretchMsAccum.copyInto(stretchMsBefore)
                if (stepIndex + 1 >= schedule.size) {
                    stage = WorkoutStage.COMPLETE
                    stageElapsedMs = 0L
                    events += WorkoutEvent.SESSION_COMPLETE
                } else {
                    stepIndex++
                    stepReps.fill(0)
                    detectors.forEach { it.reset(currentStep.exercise) }
                    formCoach.startExercise(currentStep.exercise)
                    if (currentStep.restMs > 0L) {
                        stage = WorkoutStage.REST
                        stageElapsedMs = 0L
                        events += WorkoutEvent.ENTER_REST
                    } else {
                        stage = WorkoutStage.WORK
                        stageElapsedMs = 0L
                        events += WorkoutEvent.ENTER_WORK
                    }
                }
            }
        }
    }
}

internal class MorningWorkoutGame(
    settings: AppSettings,
    private val sound: SoundFx,
    private val progressRepo: GameProgressRepository? = null,
    memory: CoachMemory = CoachMemory.Session(),
    private val single: MorningExercise? = null,
) : Game {
    override val kind = GameKind.MORNING_WORKOUT

    private val demoHoldMs = settings.workoutDemoHoldMs.toLong()
    private val planned = if (single != null) {
        listOf(ScheduledWorkoutStep(0, single, (settings.workoutWorkSeconds * 1000L * single.workScale).toLong(), 0L))
    } else WorkoutSessionPlanner.buildSchedule(
        duration = settings.workoutDuration,
        workSeconds = settings.workoutWorkSeconds,
        restSeconds = settings.workoutRestSeconds,
    )
    private val voice = SessionVoice(
        steps = planned.map {
            SpokenStep(it.exercise.moveKey, it.restMs, it.workMs, opener = VoiceCue.WORKOUT_REST, seated = it.exercise.seated, onFloor = it.exercise.seated)
        },
        style = CoachStyle.WORKOUT,
        config = SpokenCoachConfig.from(settings),
        memory = memory,
        out = SoundCoachOutput(sound),
        countdownSeconds = settings.countdownSeconds,
    )
    private val schedule = planned.mapIndexed { i, step -> step.copy(restMs = voice.scripts[i].pauseMs) }
    private val durationMinutes = wholeMinutes(schedule.sumOf { it.totalMs })
    private val logic = MorningWorkoutLogic(
        schedule = schedule,
        tolerance = settings.poseTolerancePercent / 100f,
        playerCount = settings.maxPlayers,
        form = FormCheckConfig.from(settings),
    )

    private val hasStarted: Boolean get() = voice.started
    private val breathMs = (settings.breathCycleSeconds * 1000f).toLong()
    private val hud = SessionHud()
    private val participants = sortedSetOf<Int>()
    private val angles = AngleOverlay()
    private var lastPoses: Map<Int, MotionPose> = emptyMap()
    private var showJointAngles = settings.showJointAngles
    private var skeletonOnlyOnMistake = settings.skeletonOnlyOnMistake

    private val fx = GameEffects()
    private val shapes = PartyCanvas()
    private val coachStage = CoachStage(hud, shapes)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Smoothly animated pose guide between guideA and guideB, or breathing motion during REST. */
    internal val activeGuide: PoseGuide
        get() {
            val ex = logic.currentStep.exercise
            if (logic.stage == WorkoutStage.REST) {
                val breath = currentBreath()
                val exhale = if (ex.seated) WorkoutGuides.BREATHE_SEATED_EXHALE else WorkoutGuides.BREATHE_EXHALE
                val inhale = if (ex.seated) WorkoutGuides.BREATHE_SEATED_INHALE else WorkoutGuides.BREATHE_INHALE
                return exhale.lerp(inhale, breath.level)
            }
            if (ex.trackingKind == ExerciseTrackingKind.HOLD_STRETCH || ex.guideA == ex.guideB) {
                return ex.guideA
            }
            val period = (ex.tempoMs * 2L).coerceAtLeast(400L)
            val cycle = (logic.elapsedMs % period).toFloat() / period
            val tri = 1f - abs(2f * cycle - 1f)
            val eased = ((1f - cos(tri * PI.toFloat())) / 2f).coerceIn(0f, 1f)
            return ex.guideA.lerp(ex.guideB, eased)
        }

    internal fun debugJumpTo(exerciseName: String?, restStage: Boolean) {
        voice.begin()
        val targetIdx = when {
            exerciseName == null -> if (restStage && schedule.size > 1) 1 else 0
            exerciseName.equals("COOLDOWN", ignoreCase = true) ->
                schedule.indexOfFirst { it.exercise.phase == WorkoutPhase.COOLDOWN }.takeIf { it >= 0 } ?: 0
            exerciseName.equals("SEATED", ignoreCase = true) ->
                schedule.indexOfFirst { it.exercise.seated }.takeIf { it >= 0 } ?: 0
            else -> schedule.indexOfFirst { it.exercise.name.equals(exerciseName, ignoreCase = true) }
                .takeIf { it >= 0 } ?: if (restStage && schedule.size > 1) 1 else 0
        }
        val targetStage = if (restStage && schedule[targetIdx].restMs > 0L) WorkoutStage.REST else WorkoutStage.WORK
        logic.jumpTo(targetIdx, targetStage)
    }

    private fun currentBreath(): BreathState = computeBreathState(logic.stageElapsedMs, breathMs)

    override val roundFinished: Boolean get() = logic.isComplete
    override val musicActive: Boolean get() = hasStarted && !roundFinished
    override val handsMeet: Boolean get() = logic.currentStep.exercise.let { it.guideA.handsMeet || it.guideB.handsMeet }
    override val panel: RectF? get() = hud.panel.takeIf { hasStarted && !roundFinished }
    override val addressedSlot: Int? get() = voice.attention?.slot
    override val checkingForm: Boolean get() = hasStarted && !logic.isComplete && logic.stage == WorkoutStage.WORK
    override fun formHighlight(slot: Int): PlayerFormHighlight? {
        if (!checkingForm) return null
        val update = logic.lastUpdates.getOrNull(slot)
        val readout = logic.formCoach.readout(slot)
        return GroupCoaching.highlightFrom(
            slot = slot,
            wrongAngles = readout?.wrong.orEmpty(),
            status = update?.stretchStatus,
            fault = update?.fault,
            attention = voice.attention,
        )
    }
    override val wantsHands: Boolean get() = hasStarted && !roundFinished && logic.formCoach.usesHands
    override val currentMusicMood: MusicMood? get() = if (musicActive) logic.currentStep.exercise.phase.mood else null

    override fun animateResults(dtMs: Long) {
        fx.update(dtMs)
    }

    /** Game time for ambient particles: it only advances in [update], so it freezes on pause. */
    private var ambientClockMs = 0L

    override fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings) {
        fx.update(dtMs)
        ambientClockMs += dtMs
        if (logic.isComplete) return
        players.forEach { if (it.slot in logic.totalReps.indices) participants.add(it.slot) }

        val poses = if (transform == null) emptyMap() else buildMap {
            players.forEach { p ->
                if (p.slot in 0 until settings.maxPlayers) {
                    p.motionPose(transform, settings.landmarkVisibility)?.let { put(p.slot, it) }
                }
            }
        }

        lastPoses = poses
        showJointAngles = settings.showJointAngles
        skeletonOnlyOnMistake = settings.skeletonOnlyOnMistake

        voice.configure(settings)
        if (!voice.countIn(dtMs, poses.isNotEmpty())) return
        logic.clockWaits = voice.holdsClock
        logic.advance(dtMs, poses)
        if (!logic.isComplete) voice.frame(dtMs, voiceFrame(poses))

        for (ev in logic.consumeEvents()) {
            when (ev) {
                is WorkoutEvent.REP_SCORED -> {
                    if (settings.soundOn) {
                        sound.play(if (ev.stepReps % 5 == 0) SoundFx.Sfx.COMBO_UP else SoundFx.Sfx.COLLECT)
                    }
                    fx.burst(hud.primaryMetricX, hud.primaryMetricY, ParticleStyle.RING, 1, Studio.ACCENT, size = 18f, lifeMs = 520L)
                }
                WorkoutEvent.ENTER_WORK -> if (settings.soundOn) sound.play(SoundFx.Sfx.GO)
                WorkoutEvent.ENTER_REST -> if (settings.soundOn) sound.play(SoundFx.Sfx.UNLOCK)
                WorkoutEvent.SESSION_COMPLETE -> {
                    val bestReps = logic.totalReps.maxOrNull() ?: 0
                    val bestStretch = logic.stretchSeconds.maxOrNull() ?: 0
                    val score = bestReps + bestStretch / 2
                    val target = (schedule.size * 3).coerceAtLeast(10)
                    progressRepo?.recordRound(kind, score, target = target, won = true, bestStreak = bestReps)
                    if (settings.soundOn) sound.play(SoundFx.Sfx.STAR_AWARD)
                    voice.finish(VoiceCue.WORKOUT_COMPLETE)
                }
            }
        }
    }

    override fun waitForPerson(dtMs: Long, settings: AppSettings) {
        voice.configure(settings)
        voice.waitForPerson(dtMs)
    }

    override fun resumed(clip: VoiceClip) = voice.resumed(clip)

    override fun exerciseLogs(): List<ExerciseLogEntry> = logic.entries(participants.firstOrNull() ?: 0)

    private fun voiceFrame(poses: Map<Int, MotionPose>): VoiceFrame {
        val step = logic.currentStep
        val working = logic.stage == WorkoutStage.WORK
        return VoiceFrame(
            step = step.index,
            working = working,
            stageMs = logic.stageElapsedMs,
            leftMs = logic.stageLeftMs,
            inhaling = if (!working || step.exercise.phase == WorkoutPhase.COOLDOWN) currentBreath().inhaling else null,
            people = participants.filter { it in poses }.map {
                logic.formCoach.personForm(it, logic.lastUpdates[it], logic.stepReps[it], held = step.exercise.trackingKind == ExerciseTrackingKind.HOLD_STRETCH)
            },
            seen = poses.isNotEmpty(),
        )
    }

    override fun summary(): GameSummary {
        val phaseLabel = when {
            voice.waiting -> "Waiting for player"
            !hasStarted -> "Get ready"
            logic.isComplete -> tr("Workout Complete", "ورزش کامل شد")
            else -> tr("$durationMinutes min Morning Workout", "ورزش صبحگاهی ${AppLocale.num(durationMinutes)} دقیقه‌ای")
        }
        return GameSummary(
            phase = phaseLabel,
            secondsLeft = logic.remainingSessionSeconds,
            scores = logic.totalReps.toList(),
            statusBadge = logic.currentStep.exercise.phase.title,
        )
    }

    override fun draw(canvas: Canvas) {
        if (logic.isComplete) {
            drawCompletion(canvas)
            fx.draw(canvas)
            return
        }
        if (!hasStarted) {
            if (voice.waiting) drawWaiting(canvas) else drawCountdown(canvas)
            return
        }

        val step = logic.currentStep
        val ex = step.exercise
        val isRest = logic.stage == WorkoutStage.REST
        val isStretch = ex.trackingKind == ExerciseTrackingKind.HOLD_STRETCH
        val primary = participants.firstOrNull() ?: 0
        hud.drawHeader(
            canvas,
            session = kind.title,
            step = tr(
                "Exercise ${step.index + 1} of ${logic.totalSteps} · ${ex.phase.title}",
                "حرکت ${AppLocale.num(step.index + 1)} از ${AppLocale.num(logic.totalSteps)} · ${ex.phase.title}",
            ),
            clock = SessionHud.clock(logic.remainingSessionSeconds),
            clockLabel = tr("Remaining", "باقی‌مانده"),
            metrics = listOf(
                if (isStretch) {
                    HudMetric(tr("${logic.stretchSeconds[primary]}s", "${AppLocale.num(logic.stretchSeconds[primary])} ث"), tr("Stretch time", "زمان کشش"))
                } else {
                    HudMetric("${logic.stepReps[primary]}", tr("Reps", "تکرار"))
                },
                if (!isRest && logic.formCoach.checksReps) goodFormMetric(primary)
                else HudMetric("${logic.totalReps.sum()}", tr("Total reps", "کل تکرارها")),
                HudMetric("${logic.caloriesBurned.toInt()}", tr("kcal (est.)", "کالری (تخمینی)")),
            ),
            segments = phaseWeights,
            progress = logic.sessionProgress,
        )
        val places = GroupCoaching.placesOf(lastPoses)
        val attention = if (isRest) null else voice.attention
        hud.drawPlayers(
            canvas,
            participants.map { slot ->
                val value = if (isStretch) {
                    tr("${logic.stretchSeconds[slot]}s", "${AppLocale.num(logic.stretchSeconds[slot])} ث")
                } else {
                    tr("${logic.stepReps[slot]} reps", "${AppLocale.num(logic.stepReps[slot])} تکرار")
                }
                PlayerLine(GroupCoaching.tagWithPlace(slot, places[slot]), value, Palette.player(slot), highlighted = attention?.slot == slot)
            },
        )

        val update = logic.lastUpdates.getOrNull(primary)
        val aligned = !isRest && update?.stretchAligned == true
        val groupCue = GroupCoaching.panelCue(
            participants = participants,
            poses = lastPoses,
            attention = attention,
            defaultCue = ex.cue,
            slotCue = { slot -> logic.lastUpdates.getOrNull(slot)?.cue },
            slotAligned = { slot -> logic.lastUpdates.getOrNull(slot)?.stretchAligned == true },
            slotHasFault = { slot -> logic.formCoach.readout(slot)?.wrong?.isNotEmpty() == true },
        )
        val breath = currentBreath()
        val moving = if (isRest) null else ex.demoAt(logic.elapsedMs, demoHoldMs)
        val pulsePhase = logic.elapsedMs / 220f
        val musclePulse = 0.5f + 0.5f * sin(pulsePhase)
        val card = CoachCard(
            stage = when {
                isRest -> tr("Rest · Up next", "استراحت · حرکت بعدی")
                isStretch -> tr("Hold", "نگه دار")
                else -> tr("Work", "تمرین")
            },
            stageColor = when {
                isRest -> Studio.CALM
                aligned -> Studio.GOOD
                else -> Studio.ACCENT
            },
            ringValue = "${logic.stageSecondsLeft}",
            ringFraction = 1f - logic.stageProgress,
            title = ex.title,
            subtitle = null,
            hint = if (isRest) {
                if (breath.inhaling) tr("Breathe in", "دم") else tr("Breathe out", "بازدم")
            } else {
                ex.motionHint
            },
            cue = if (isRest) ex.cue else groupCue.text,
            cueColor = if (isRest) Studio.TEXT else groupCue.color,
            nextLabel = if (logic.nextStep != null) tr("Next", "بعدی") else tr("Final exercise", "حرکت آخر"),
            next = logic.nextStep?.exercise?.demoAt(logic.stageElapsedMs, demoHoldMs),
            previewPhase = pulsePhase,
            badge = if (ex.seated) tr("Seated", "نشسته") else null,
            muscles = moving?.muscles,
            musclePulse = musclePulse,
        )
        val status = if (!isRest && isStretch) update?.stretchStatus?.with(logic.formCoach.readout(primary)?.report) else null
        coachStage.draw(canvas, card, voice, ex.moveKey, pulsePhase, demoHoldMs, moving) { c, cx, cy, scale ->
            if (moving == null) {
                paint.color = ColorUtils.setAlphaComponent(Studio.CALM, (24 + breath.level * 40).toInt())
                c.drawCircle(cx, cy - scale * 0.6f, scale * (0.9f + breath.level * 0.5f), paint)
                val exhale = if (ex.seated) WorkoutGuides.BREATHE_SEATED_EXHALE else WorkoutGuides.BREATHE_EXHALE
                val inhale = if (ex.seated) WorkoutGuides.BREATHE_SEATED_INHALE else WorkoutGuides.BREATHE_INHALE
                exhale.drawBlend(c, shapes, inhale, breath.level, cx, cy, scale, Studio.FIGURE, pulsePhase = pulsePhase)
            } else {
                moving.draw(c, shapes, cx, cy, scale, pulsePhase, status)
            }
        }
        fx.draw(canvas)
    }

    override fun drawForeground(canvas: Canvas) {
        if (!hasStarted || logic.isComplete || logic.stage != WorkoutStage.WORK) return
        val places = GroupCoaching.placesOf(lastPoses)
        val attention = voice.attention
        for ((slot, pose) in lastPoses) {
            val readout = logic.formCoach.readout(slot)
            val showForSlot = !skeletonOnlyOnMistake || readout?.wrong?.isNotEmpty() == true
            if (readout != null && showForSlot) angles.draw(canvas, pose, readout, showJointAngles, onlyWrong = skeletonOnlyOnMistake)
            val liveCue = logic.lastUpdates.getOrNull(slot)?.cue?.takeIf { readout?.wrong?.isNotEmpty() == true }
            GroupCoaching.drawBodyCallout(canvas, pose, slot, places[slot], attention, liveCue, avoidPanel = hud.panel)
        }
    }

    /** Good-form reps out of judged reps in this exercise, e.g. "7/9". */
    private fun goodFormMetric(slot: Int): HudMetric {
        val coach = logic.formCoach
        val good = coach.stepGoodReps.getOrElse(slot) { 0 }
        val judged = coach.stepJudgedReps.getOrElse(slot) { 0 }
        return HudMetric(
            tr("$good/$judged", "${AppLocale.num(good)}/${AppLocale.num(judged)}"),
            tr("Good form", "فرم درست"),
            if (judged > 0 && good == judged) Studio.GOOD else Studio.TEXT,
        )
    }

    /** Share of reps with good form over the whole session, for the summary. */
    private fun goodFormTile(): HudMetric? = logic.formCoach.goodFormShare?.let { share ->
        val percent = (share * 100f).toInt()
        HudMetric(tr("$percent%", "${AppLocale.num(percent)}٪"), tr("Good-form reps", "تکرار با فرم درست"))
    }

    /** How long each phase lasts, in order, for the header's segmented progress bar. */
    private val phaseWeights: List<Float> = WorkoutPhase.entries
        .map { phase -> schedule.filter { it.exercise.phase == phase }.sumOf { it.totalMs }.toFloat() }
        .filter { it > 0f }

    private fun drawWaiting(canvas: Canvas) {
        val phases = WorkoutPhase.entries.filter { phase -> schedule.any { it.exercise.phase == phase } }
        hud.drawWaiting(
            canvas,
            eyebrow = tr("Guided session", "جلسه راهنما"),
            title = kind.title,
            facts = tr(
                "$durationMinutes min · ${logic.totalSteps} exercises · Full body",
                "${AppLocale.num(durationMinutes)} دقیقه · ${AppLocale.num(logic.totalSteps)} حرکت · تمام بدن",
            ),
            sections = phases.map { it.title to it.accentColor },
            instruction = tr("Step back until your head, hands and feet are in view", "عقب بروید تا سر، دست‌ها و پاهایتان در کادر دیده شوند"),
        )
    }

    private fun drawCountdown(canvas: Canvas) {
        val left = voice.countdownLeftMs
        val num = ceil(left / 1000.0).toInt().coerceAtLeast(1)
        val frac = ((left % 1000L).let { if (it == 0L) 1000L else it }) / 1000f
        hud.drawCountdown(canvas, num, frac, tr("Get ready", "آماده شوید"), logic.currentStep.exercise.title)
    }

    private fun drawCompletion(canvas: Canvas) {
        val totalReps = logic.totalReps.sum()
        val totalStretch = logic.stretchSeconds.sum()
        hud.drawSummary(
            canvas,
            eyebrow = tr("Workout complete", "تمرین کامل شد"),
            title = kind.title,
            stats = listOf(
                goodFormTile() ?: HudMetric(tr("$durationMinutes min", "${AppLocale.num(durationMinutes)} دقیقه"), tr("Duration", "مدت")),
                HudMetric("$totalReps", tr("Total reps", "کل تکرارها")),
                HudMetric("${logic.caloriesBurned.toInt()}", tr("kcal (est.)", "کالری (تخمینی)")),
                HudMetric(tr("${totalStretch}s", "${AppLocale.num(totalStretch)} ث"), tr("Stretch time", "زمان کشش")),
            ),
            note = tr(
                "Warm-up, cardio, strength and cool-down completed. Drink some water and keep moving through the day.",
                "گرم‌کردن، هوازی، قدرتی و سرد کردن انجام شد. کمی آب بنوشید و در طول روز فعال بمانید.",
            ),
            players = participants.map { slot ->
                PlayerLine(
                    AppLocale.playerLabel(slot),
                    tr("${logic.totalReps[slot]} reps · ${logic.stretchSeconds[slot]}s", "${AppLocale.num(logic.totalReps[slot])} تکرار · ${AppLocale.num(logic.stretchSeconds[slot])} ث"),
                    Palette.player(slot),
                )
            },
        )
    }
}
