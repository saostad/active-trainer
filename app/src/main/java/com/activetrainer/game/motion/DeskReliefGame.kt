package com.activetrainer.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.ColorUtils
import com.activetrainer.audio.MusicMood
import com.activetrainer.audio.SoundFx
import com.activetrainer.audio.VoiceCue
import com.activetrainer.game.Game
import com.activetrainer.game.GameEffects
import com.activetrainer.game.GameKind
import com.activetrainer.game.GameProgressRepository
import com.activetrainer.game.GameSpace
import com.activetrainer.game.GameSummary
import com.activetrainer.game.Palette
import com.activetrainer.game.ParticleStyle
import com.activetrainer.game.Studio
import com.activetrainer.game.figure.DemoFigure
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.pose.FrameTransform
import com.activetrainer.pose.TrackedPlayer
import com.activetrainer.settings.AppSettings
import java.util.Locale
import kotlin.math.PI
import kotlin.math.ceil

internal enum class DeskReliefStage { REST, WORK, COMPLETE }

internal sealed interface DeskReliefEvent {
    data object ENTER_WORK : DeskReliefEvent
    data object ENTER_REST : DeskReliefEvent
    data class REP_SCORED(val slot: Int, val stepReps: Int, val totalReps: Int) : DeskReliefEvent
    data object SESSION_COMPLETE : DeskReliefEvent
}

private fun SessionFormCoach.startExercise(exercise: DeskExercise) =
    startExercise(DeskForms.forExercise(exercise), exercise.tempoMs)

internal class DeskReliefLogic(
    private val schedule: List<ScheduledDeskStep>,
    private val tolerance: Float,
    playerCount: Int,
    form: FormCheckConfig = FormCheckConfig.from(AppSettings()),
    /** False when finger tracking is off in Settings, so moves counted on the fingers say they cannot count. */
    private val fingersTracked: Boolean = true,
) {
    var stepIndex = 0
        private set
    var stage = if (schedule.first().restMs == 0L) DeskReliefStage.WORK else DeskReliefStage.REST
        private set
    var stageElapsedMs = 0L
        private set
    private val totalDurationMs = schedule.sumOf { it.totalMs }
    var elapsedMs = 0L
        private set

    val totalReps = IntArray(playerCount.coerceAtLeast(1))
    val stepReps = IntArray(playerCount.coerceAtLeast(1))
    val holdSeconds = IntArray(playerCount.coerceAtLeast(1))
    private val holdMsAccum = LongArray(playerCount.coerceAtLeast(1))

    private val detectors = Array(playerCount.coerceAtLeast(1)) { DeskExerciseDetector(schedule.first().exercise) }
    private val angleTolerance = form.angleToleranceDegrees
    val formCoach = SessionFormCoach(playerCount, form).apply { startExercise(schedule.first().exercise) }
    val lastUpdates = arrayOfNulls<TrackUpdate>(playerCount.coerceAtLeast(1))
    private val events = mutableListOf<DeskReliefEvent>()

    val currentStep: ScheduledDeskStep get() = schedule[stepIndex.coerceIn(0, schedule.lastIndex)]
    val nextStep: ScheduledDeskStep? get() = schedule.getOrNull(stepIndex + 1)
    // The schedule stores a rest on the step it precedes.
    val upcoming: ScheduledDeskStep? get() = when (stage) {
        DeskReliefStage.REST -> currentStep
        DeskReliefStage.WORK -> nextStep
        DeskReliefStage.COMPLETE -> null
    }
    val totalSteps: Int get() = schedule.size
    val isComplete: Boolean get() = stage == DeskReliefStage.COMPLETE

    val remainingSessionSeconds: Int
        get() = ceil(((totalDurationMs - elapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()

    val stageSecondsLeft: Int
        get() {
            val dur = if (stage == DeskReliefStage.REST) currentStep.restMs else currentStep.workMs
            return ceil(((dur - stageElapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()
        }

    val stageProgress: Float
        get() {
            val dur = (if (stage == DeskReliefStage.REST) currentStep.restMs else currentStep.workMs).coerceAtLeast(1L)
            return (stageElapsedMs.toFloat() / dur).coerceIn(0f, 1f)
        }

    val sessionProgress: Float
        get() = if (totalDurationMs <= 0L) 1f else (elapsedMs.toFloat() / totalDurationMs).coerceIn(0f, 1f)

    fun consumeEvents(): List<DeskReliefEvent> = events.toList().also { events.clear() }

    internal fun jumpTo(targetStepIndex: Int, targetStage: DeskReliefStage) {
        stepIndex = targetStepIndex.coerceIn(0, schedule.lastIndex)
        stage = if (targetStage == DeskReliefStage.REST && currentStep.restMs <= 0L) DeskReliefStage.WORK else targetStage
        stageElapsedMs = 0L
        stepReps.fill(0)
        detectors.forEach { it.reset(currentStep.exercise) }
        formCoach.startExercise(currentStep.exercise)
        lastUpdates.fill(null)
        events.clear()
    }

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>) {
        if (stage == DeskReliefStage.COMPLETE || dtMs <= 0L) return

        var remainingDt = dtMs
        while (remainingDt > 0L && stage != DeskReliefStage.COMPLETE) {
            val stageDur = if (stage == DeskReliefStage.REST) currentStep.restMs else currentStep.workMs
            val chunk = if (stageDur <= 0L) 0L else remainingDt.coerceAtMost((stageDur - stageElapsedMs).coerceAtLeast(1L))
            remainingDt -= chunk
            elapsedMs += chunk
            stageElapsedMs += chunk

            for (slot in totalReps.indices) {
                val raw = detectors[slot].update(chunk, poses[slot], tolerance, fingersTracked, angleTolerance)
                val update = formCoach.coach(slot, poses[slot], raw, chunk, working = stage == DeskReliefStage.WORK)
                lastUpdates[slot] = update
                if (stage == DeskReliefStage.WORK) {
                    if (update.repAdded) {
                        stepReps[slot]++
                        totalReps[slot]++
                        events += DeskReliefEvent.REP_SCORED(slot, stepReps[slot], totalReps[slot])
                    }
                    if (update.stretchAligned) {
                        holdMsAccum[slot] += chunk
                        holdSeconds[slot] = (holdMsAccum[slot] / 1000L).toInt()
                    }
                }
            }

            if (stage == DeskReliefStage.REST && stageElapsedMs >= currentStep.restMs) {
                stage = DeskReliefStage.WORK
                stageElapsedMs = 0L
                stepReps.fill(0)
                detectors.forEach { it.reset(currentStep.exercise) }
                formCoach.startExercise(currentStep.exercise)
                events += DeskReliefEvent.ENTER_WORK
            } else if (stage == DeskReliefStage.WORK && stageElapsedMs >= currentStep.workMs) {
                if (stepIndex + 1 >= schedule.size) {
                    stage = DeskReliefStage.COMPLETE
                    stageElapsedMs = 0L
                    events += DeskReliefEvent.SESSION_COMPLETE
                } else {
                    stepIndex++
                    stepReps.fill(0)
                    detectors.forEach { it.reset(currentStep.exercise) }
                    formCoach.startExercise(currentStep.exercise)
                    if (currentStep.restMs > 0L) {
                        stage = DeskReliefStage.REST
                        stageElapsedMs = 0L
                        events += DeskReliefEvent.ENTER_REST
                    } else {
                        stage = DeskReliefStage.WORK
                        stageElapsedMs = 0L
                        events += DeskReliefEvent.ENTER_WORK
                    }
                }
            }
        }
    }
}

/** A guided relief session: the desk break, or with [program] KNEE the knee-care floor routine. */
internal class DeskReliefGame(
    settings: AppSettings,
    private val sound: SoundFx,
    private val progressRepo: GameProgressRepository? = null,
    private val program: ReliefProgram = ReliefProgram.DESK,
) : Game {
    override val kind = if (program == ReliefProgram.KNEE) GameKind.KNEE_CARE else GameKind.DESK_RELIEF
    private val knee = program == ReliefProgram.KNEE

    private val durationMinutes = if (knee) settings.kneeCareDuration.minutes else settings.deskReliefDuration.minutes
    private val schedule = if (knee) {
        DeskReliefPlanner.buildSchedule(settings.kneeCareDuration, settings.kneeCareWorkSeconds, settings.kneeCareRestSeconds)
    } else {
        DeskReliefPlanner.buildSchedule(
            settings.deskReliefDuration, settings.deskReliefWorkSeconds, settings.deskReliefReadySeconds, settings.deskReliefBreakSeconds,
        )
    }
    private val logic = DeskReliefLogic(
        schedule = schedule,
        tolerance = settings.poseTolerancePercent / 100f,
        playerCount = settings.maxPlayers,
        form = FormCheckConfig.from(settings),
        fingersTracked = settings.fingerTracking,
    )

    private val countdownTotalMs = settings.countdownSeconds * 1000L
    private var countdownRemainingMs = countdownTotalMs
    private var hasStarted = false
    private var lastCountdownTick = -1
    private var lastStageTick = -1
    private var lastBreathInhaling: Boolean? = null
    private val hud = SessionHud()
    private val participants = sortedSetOf<Int>()
    private val angles = AngleOverlay()
    private var lastPoses: Map<Int, MotionPose> = emptyMap()
    private var showJointAngles = settings.showJointAngles
    private var ambientClockMs = 0L

    private val fx = GameEffects()
    private val shapes = PartyCanvas()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /**
     * Where the demo is between the exercise's first pose and its second, resting on each for a beat; a still hold
     * stays on its first pose.
     */
    private val demoFrame: DemoFrame
        get() {
            val ex = logic.currentStep.exercise
            if (ex.guideA == ex.guideB) return DemoFrame(0f)
            return DemoCycle.at(logic.stageElapsedMs, ex.tempoMs)
        }

    private val guideBlend: Float get() = demoFrame.blend

    /**
     * Smoothly animated pose guide between guideA and guideB, or breathing motion during REST. A hold whose two
     * guides differ (a fingertip press, a grip pull) moves gently between them; it is still checked against guideA.
     * A get-ready pause, and every knee-care rest, shows the next move's starting position instead, so there is time to
     * get into it; only a breathing break between body areas breathes.
     */
    internal val activeGuide: PoseGuide
        get() {
            val ex = logic.currentStep.exercise
            if (logic.stage == DeskReliefStage.REST && !logic.currentStep.breathingBreak) return ex.guideA
            if (logic.stage == DeskReliefStage.REST) {
                val breath = computeBreathState(logic.stageElapsedMs)
                return WorkoutGuides.BREATHE_EXHALE.lerp(WorkoutGuides.BREATHE_INHALE, breath.level)
            }
            if (ex.guideA == ex.guideB) return ex.guideA
            return ex.guideA.lerp(ex.guideB, guideBlend)
        }

    internal fun debugJumpTo(exerciseName: String?, restStage: Boolean) {
        hasStarted = true
        countdownRemainingMs = 0L
        val targetIdx = if (exerciseName == null) {
            if (restStage && schedule.size > 1) 1 else 0
        } else {
            schedule.indexOfFirst { it.exercise.name.equals(exerciseName, ignoreCase = true) }
                .takeIf { it >= 0 } ?: 0
        }
        val targetStage = if (restStage && schedule[targetIdx].restMs > 0L) DeskReliefStage.REST else DeskReliefStage.WORK
        logic.jumpTo(targetIdx, targetStage)
    }

    override val roundFinished: Boolean get() = logic.isComplete
    override val musicActive: Boolean get() = hasStarted && !roundFinished
    override val wantsHands: Boolean get() = hasStarted && !roundFinished && logic.formCoach.usesHands
    override val currentMusicMood: MusicMood? get() = if (musicActive) logic.currentStep.exercise.phase.mood else null

    override fun animateResults(dtMs: Long) {
        fx.update(dtMs)
    }

    override fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings) {
        fx.update(dtMs)
        ambientClockMs += dtMs
        if (logic.isComplete) return
        players.forEach { if (it.slot in logic.totalReps.indices) participants.add(it.slot) }

        val poses = if (transform == null) emptyMap() else buildMap {
            players.forEach { p ->
                if (p.slot in 0 until settings.maxPlayers) {
                    val pose = if (knee) {
                        p.floorMotionPose(transform, settings.landmarkVisibility)
                    } else {
                        p.resilientMotionPose(transform, settings.landmarkVisibility)
                    }
                    pose?.let { put(p.slot, it) }
                }
            }
        }

        lastPoses = poses
        showJointAngles = settings.showJointAngles

        if (!hasStarted) {
            if (poses.isEmpty()) return
            if (countdownRemainingMs > 0L) {
                countdownRemainingMs = (countdownRemainingMs - dtMs).coerceAtLeast(0L)
                val sec = ceil(countdownRemainingMs / 1000.0).toInt()
                if (sec > 0 && sec != lastCountdownTick) {
                    if (settings.soundOn) sound.play(SoundFx.Sfx.TICK)
                    VoiceCue.forCountdown(sec)?.let { sound.speak(it, interrupt = true) }
                    lastCountdownTick = sec
                }
                if (countdownRemainingMs > 0L) return
            }
            hasStarted = true
            if (settings.soundOn) sound.play(SoundFx.Sfx.GO)
            sound.speak(VoiceCue.COUNT_GO, interrupt = true)
            lastBreathInhaling = null
        }

        logic.advance(dtMs, poses)

        val isBreathingStage = (logic.stage == DeskReliefStage.REST && (knee || logic.currentStep.breathingBreak)) ||
            (logic.stage == DeskReliefStage.WORK && logic.currentStep.exercise.trackingKind.holds)
        if (isBreathingStage && logic.stageElapsedMs >= 2_500L && logic.stageSecondsLeft > 3) {
            val inhaling = computeBreathState(logic.stageElapsedMs).inhaling
            if (inhaling != lastBreathInhaling) {
                lastBreathInhaling = inhaling
                sound.speak(if (inhaling) VoiceCue.BREATHE_IN else VoiceCue.BREATHE_OUT, minGapMs = 3_000L)
            }
        }

        val secLeft = logic.stageSecondsLeft
        if (secLeft in 1..3 && secLeft != lastStageTick) {
            lastStageTick = secLeft
            if (settings.soundOn) sound.play(SoundFx.Sfx.TICK)
            VoiceCue.forCountdown(secLeft)?.let { sound.speak(it, interrupt = true) }
        } else if (secLeft > 3) {
            lastStageTick = -1
        }

        for (ev in logic.consumeEvents()) {
            when (ev) {
                is DeskReliefEvent.REP_SCORED -> {
                    if (settings.soundOn) {
                        sound.play(if (ev.stepReps % 5 == 0) SoundFx.Sfx.COMBO_UP else SoundFx.Sfx.COLLECT)
                    }
                    fx.burst(hud.primaryMetricX, hud.primaryMetricY, ParticleStyle.RING, 1, Studio.ACCENT, size = 18f, lifeMs = 520L)
                }
                DeskReliefEvent.ENTER_WORK -> {
                    lastStageTick = -1
                    lastBreathInhaling = null
                    if (settings.soundOn) sound.play(SoundFx.Sfx.GO)
                    sound.speak(VoiceCue.COUNT_GO, interrupt = true)
                }
                DeskReliefEvent.ENTER_REST -> {
                    lastStageTick = -1
                    lastBreathInhaling = null
                    if (settings.soundOn) sound.play(SoundFx.Sfx.UNLOCK)
                    // A short get-ready pause only chimes; its 3-2-1 count follows straight away.
                    if (knee || logic.currentStep.breathingBreak) sound.speak(VoiceCue.REST_BREATHE, interrupt = true)
                }
                DeskReliefEvent.SESSION_COMPLETE -> {
                    val bestReps = logic.totalReps.maxOrNull() ?: 0
                    val bestHold = logic.holdSeconds.maxOrNull() ?: 0
                    val score = bestReps + bestHold / 2
                    val target = (schedule.size * 2).coerceAtLeast(8)
                    progressRepo?.recordRound(kind, score, target = target, won = true, bestStreak = bestReps)
                    if (settings.soundOn) sound.play(SoundFx.Sfx.STAR_AWARD)
                    sound.speak(VoiceCue.YOGA_COMPLETE, interrupt = true)
                }
            }
        }
    }

    override fun summary(): GameSummary {
        val phaseLabel = when {
            !hasStarted && countdownRemainingMs == countdownTotalMs -> "Waiting for player"
            !hasStarted -> "Get ready"
            logic.isComplete && knee -> tr("Knee Care Complete", "تمرین زانو کامل شد")
            logic.isComplete -> tr("Relief Complete", "تمرین رفع خستگی کامل شد")
            knee -> tr("$durationMinutes min Knee Care", "تقویت زانو ${AppLocale.num(durationMinutes)} دقیقه‌ای")
            else -> tr("$durationMinutes min Desk & Mouse Relief", "رفع خستگی میز و ماوس ${AppLocale.num(durationMinutes)} دقیقه‌ای")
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
            if (countdownRemainingMs == countdownTotalMs) drawWaiting(canvas) else drawCountdown(canvas)
            return
        }

        val step = logic.currentStep
        val ex = step.exercise
        val isRest = logic.stage == DeskReliefStage.REST
        val breathing = isRest && step.breathingBreak
        val gettingReady = isRest && !breathing && !knee
        val isHold = ex.trackingKind.holds
        val primary = participants.firstOrNull() ?: 0
        val totalReps = logic.totalReps.sum()
        val totalHold = logic.holdSeconds.sum()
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
                if (isHold) {
                    HudMetric(tr("${logic.holdSeconds[primary]}s", "${AppLocale.num(logic.holdSeconds[primary])} ث"), holdLabel)
                } else {
                    HudMetric("${logic.stepReps[primary]}", tr("Reps", "تکرار"))
                },
                if (!isRest && logic.formCoach.checksReps) goodFormMetric(primary)
                else HudMetric("$totalReps", tr("Total reps", "کل تکرارها")),
            ),
            segments = phaseWeights,
            progress = logic.sessionProgress,
        )
        hud.drawPlayers(
            canvas,
            participants.map { slot ->
                val value = if (isHold) {
                    if (logic.lastUpdates.getOrNull(slot)?.stretchAligned == true) tr("Holding", if (knee) "در حال نگه‌داشتن" else "در حال کشش") else tr("Adjust", "تنظیم فرم")
                } else {
                    tr("${logic.stepReps[slot]} reps", "${AppLocale.num(logic.stepReps[slot])} تکرار")
                }
                PlayerLine(AppLocale.playerTag(slot), value, Palette.player(slot))
            },
        )

        val update = logic.lastUpdates.firstOrNull { it != null }
        val aligned = !isRest && logic.lastUpdates.any { it?.stretchAligned == true }
        val breath = computeBreathState(logic.stageElapsedMs)
        val muscles = if (breathing) null else ExerciseMusclesLibrary.forDesk(ex)
        val pulsePhase = (ambientClockMs % 1200L) / 1200f * (2f * PI.toFloat())
        val musclePulse = 0.5f + 0.5f * kotlin.math.sin(pulsePhase)
        val card = CoachCard(
            stage = when {
                gettingReady -> tr("Get ready", "آماده شو")
                isRest -> tr("Rest · Up next", "استراحت · حرکت بعدی")
                isHold -> tr("Hold", "نگه دار")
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
            subtitle = if (muscles != null && DemoFigure.showMuscles) null else ex.targetArea,
            hint = if (isRest && !breathing) {
                tr("Get into position", "در وضعیت حرکت بعدی قرار بگیر")
            } else if (isRest) {
                if (breath.inhaling) tr("Inhale slowly", "دم آرام") else tr("Exhale, drop your shoulders", "بازدم، شانه‌ها رها")
            } else {
                ex.motionHint
            },
            cue = if (isRest) ex.cue else update?.cue ?: ex.cue,
            cueColor = if (aligned) Studio.GOOD else Studio.TEXT,
            nextLabel = if (logic.upcoming != null) tr("Next", "بعدی") else tr("Final exercise", "حرکت آخر"),
            next = logic.upcoming?.exercise?.demoAt(logic.stageElapsedMs),
            previewPhase = pulsePhase,
            step = ex.steps?.takeIf { !breathing }?.let { steps ->
                val second = !isRest && demoFrame.secondStep && steps.count > 1
                CoachStep(if (second) 2 else 1, steps.count, steps.caption(second))
            },
            muscles = muscles,
            musclePulse = musclePulse,
        )
        val status = if (!isRest && isHold) {
            logic.lastUpdates.firstOrNull { it?.stretchStatus != null }?.stretchStatus?.with(logic.formCoach.readout(primary)?.report)
        } else {
            null
        }
        val guide = activeGuide
        val focus = ex.closeUp?.takeIf { !breathing && DemoFigure.showsHands }
        val blend = if (isRest) 0f else guideBlend
        val closeUp: ((Canvas, Float, Float, Float, Float) -> Unit)? = focus?.let {
            { c, l, t, r, b -> guide.drawHands(c, it, blend, l, t, r, b, Studio.FIGURE, status, pulsePhase, muscles) }
        }
        hud.drawCoach(canvas, card, closeUp) { c, cx, cy, scale ->
            if (breathing) {
                paint.color = ColorUtils.setAlphaComponent(Studio.CALM, (24 + breath.level * 40).toInt())
                c.drawCircle(cx, cy - scale * 0.6f, scale * (0.9f + breath.level * 0.5f), paint)
                WorkoutGuides.BREATHE_EXHALE.drawBlend(c, shapes, WorkoutGuides.BREATHE_INHALE, breath.level, cx, cy, scale, Studio.FIGURE, status = status, pulsePhase = pulsePhase, muscles = muscles)
            } else if (focus != null || isRest || ex.guideA == ex.guideB) {
                // Keep exact solved 2D->3D trajectory for hand-contact close-ups so fingers touch with millimeter precision.
                guide.draw(c, shapes, cx, cy, scale, Studio.FIGURE, status = status, pulsePhase = pulsePhase, muscles = muscles)
            } else {
                val (from, to, t) = demoFrame.along(ex.guideA, ex.guideB)
                from.drawBlend(c, shapes, to, t, cx, cy, scale, Studio.FIGURE, status = status, pulsePhase = pulsePhase, muscles = muscles)
            }
        }
        fx.draw(canvas)
    }

    override fun drawForeground(canvas: Canvas) {
        if (!showJointAngles || !hasStarted || logic.isComplete || logic.stage != DeskReliefStage.WORK) return
        for ((slot, pose) in lastPoses) {
            val readout = logic.formCoach.readout(slot) ?: continue
            angles.draw(canvas, pose, readout.report, readout.neutral)
        }
    }

    /** What held time is called: a quad set is a hold, not a stretch. */
    private val holdLabel: String get() = if (knee) tr("Hold time", "زمان نگه‌داشتن") else tr("Stretch time", "زمان کشش")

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
    private val phaseWeights: List<Float> = DeskReliefPhase.entries
        .map { phase -> schedule.filter { it.exercise.phase == phase }.sumOf { it.totalMs }.toFloat() }
        .filter { it > 0f }

    private fun drawWaiting(canvas: Canvas) {
        val phases = DeskReliefPhase.entries.filter { phase -> schedule.any { it.exercise.phase == phase } }
        hud.drawWaiting(
            canvas,
            eyebrow = tr("Guided session", "جلسه راهنما"),
            title = kind.title,
            facts = if (knee) {
                tr(
                    "$durationMinutes min · ${logic.totalSteps} exercises · On a mat on the floor",
                    "${AppLocale.num(durationMinutes)} دقیقه · ${AppLocale.num(logic.totalSteps)} حرکت · روی زیرانداز روی زمین",
                )
            } else {
                tr(
                    "$durationMinutes min · ${logic.totalSteps} exercises · For long hours at a desk",
                    "${AppLocale.num(durationMinutes)} دقیقه · ${AppLocale.num(logic.totalSteps)} حرکت · برای ساعت‌های طولانی پشت میز",
                )
            },
            sections = phases.map { it.title to it.accentColor },
            instruction = if (knee) {
                tr("Sit on a mat side-on to the camera, legs out straight, with your whole body in view", "روی زیرانداز به پهلو نسبت به دوربین بنشین و پاها را صاف دراز کن تا تمام بدنت دیده شود")
            } else {
                tr("Stand facing the camera with your whole body in view", "رو به دوربین بایستید تا تمام بدنتان دیده شود")
            },
        )
    }

    private fun drawCountdown(canvas: Canvas) {
        val num = ceil(countdownRemainingMs / 1000.0).toInt().coerceAtLeast(1)
        val frac = ((countdownRemainingMs % 1000L).let { if (it == 0L) 1000L else it }) / 1000f
        hud.drawCountdown(canvas, num, frac, tr("Get ready", "آماده شوید"), logic.currentStep.exercise.title)
    }

    private fun drawCompletion(canvas: Canvas) {
        val totalReps = logic.totalReps.sum()
        val totalHold = logic.holdSeconds.sum()
        hud.drawSummary(
            canvas,
            eyebrow = tr("Session complete", "جلسه کامل شد"),
            title = kind.title,
            stats = listOf(
                HudMetric(tr("$durationMinutes min", "${AppLocale.num(durationMinutes)} دقیقه"), tr("Duration", "مدت")),
                goodFormTile() ?: HudMetric("${logic.totalSteps}", tr("Exercises", "حرکت‌ها")),
                HudMetric("$totalReps", if (knee) tr("Reps", "تکرارها") else tr("Mobility reps", "تکرارها")),
                HudMetric(tr("${totalHold}s", "${AppLocale.num(totalHold)} ث"), holdLabel),
            ),
            note = if (knee) {
                tr(
                    "Do this routine most days. Stop any move that makes your knee pain sharper, and see a physical therapist if pain persists.",
                    "این تمرین را بیشتر روزها انجام دهید. هر حرکتی که درد زانو را تیزتر کرد متوقف کنید و اگر درد ادامه داشت به فیزیوتراپ مراجعه کنید.",
                )
            } else {
                tr(
                    "Repeat a short relief break every 2–3 hours of desk work to keep wrists, shoulders and back comfortable.",
                    "هر ۲ تا ۳ ساعت کار پشت میز، یک استراحت کوتاه انجام دهید تا مچ، شانه و کمر راحت بمانند.",
                )
            },
            players = participants.map { slot ->
                PlayerLine(
                    AppLocale.playerLabel(slot),
                    tr("${logic.totalReps[slot]} reps · ${logic.holdSeconds[slot]}s", "${AppLocale.num(logic.totalReps[slot])} تکرار · ${AppLocale.num(logic.holdSeconds[slot])} ث"),
                    Palette.player(slot),
                )
            },
        )
    }
}
