package com.activetrainer.trainer

import android.graphics.Canvas
import android.graphics.RectF
import com.activetrainer.audio.MusicMood
import com.activetrainer.audio.CoachLines
import com.activetrainer.audio.SoundFx
import com.activetrainer.audio.VoiceClip
import com.activetrainer.audio.VoiceCue
import com.activetrainer.game.Game
import com.activetrainer.game.GameEffects
import com.activetrainer.game.GameKind
import com.activetrainer.game.GameSummary
import com.activetrainer.game.ParticleStyle
import com.activetrainer.game.PlayerFormHighlight
import com.activetrainer.game.Studio
import com.activetrainer.game.motion.AngleOverlay
import com.activetrainer.game.motion.CircuitCount
import com.activetrainer.game.motion.CircuitDetector
import com.activetrainer.game.motion.CircuitMove
import com.activetrainer.game.motion.CoachCard
import com.activetrainer.game.motion.CoachMemory
import com.activetrainer.game.motion.CoachStep
import com.activetrainer.game.motion.CoachStyle
import com.activetrainer.game.motion.ExerciseMusclesLibrary
import com.activetrainer.game.motion.FormCheckConfig
import com.activetrainer.game.motion.GroupCoaching
import com.activetrainer.game.motion.HudMetric
import com.activetrainer.game.motion.KeyCycle
import com.activetrainer.game.motion.KeyFrame
import com.activetrainer.game.motion.MotionPose
import com.activetrainer.game.motion.PartyCanvas
import com.activetrainer.game.motion.PoseGuide
import com.activetrainer.game.motion.SessionFormCoach
import com.activetrainer.game.motion.SessionHud
import com.activetrainer.game.motion.SessionVoice
import com.activetrainer.game.motion.SoundCoachOutput
import com.activetrainer.game.motion.SpokenCoachConfig
import com.activetrainer.game.motion.SpokenStep
import com.activetrainer.game.motion.TrackUpdate
import com.activetrainer.game.motion.VoiceFrame
import com.activetrainer.game.motion.circuitPose
import com.activetrainer.game.motion.computeBreathState
import com.activetrainer.game.motion.CoachStage
import com.activetrainer.game.motion.demoAt
import com.activetrainer.game.motion.handsMeet
import com.activetrainer.game.motion.opening
import com.activetrainer.game.motion.moveKey
import com.activetrainer.game.motion.with
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.pose.FrameTransform
import com.activetrainer.pose.TrackedPlayer
import com.activetrainer.settings.AppSettings
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The longest this step's work may last. */
internal val PlannedStepMode.limitSeconds: Int
    get() = when (this) {
        is PlannedStepMode.RepTarget -> maxSeconds
        is PlannedStepMode.HoldTarget -> maxSeconds
        is PlannedStepMode.TimedWork -> workSeconds
        is PlannedStepMode.BaselineReps -> maxSeconds
        is PlannedStepMode.BaselineHold -> maxSeconds
    }

/** The set's goal, as the coach says it; numbers without a recording become "until I tell you to stop". */
private val PlannedStepMode.spokenTarget: VoiceClip?
    get() = when (this) {
        is PlannedStepMode.RepTarget -> CoachLines.find("reps_$targetReps") ?: VoiceCue.TARGET_HIGH
        is PlannedStepMode.HoldTarget -> CoachLines.find("hold_$targetSeconds") ?: VoiceCue.TARGET_HIGH
        is PlannedStepMode.BaselineReps, is PlannedStepMode.BaselineHold -> VoiceCue.TARGET_HIGH
        is PlannedStepMode.TimedWork -> null
    }

internal enum class TrainerStage { REST, WORK, COMPLETE }

internal sealed interface TrainerEvent {
    data object ENTER_WORK : TrainerEvent
    data object ENTER_REST : TrainerEvent
    data class REP_SCORED(val stepReps: Int, val targetReps: Int) : TrainerEvent
    data object SET_GOAL_HIT : TrainerEvent
    data object SET_TIME_UP : TrainerEvent
    data object SESSION_COMPLETE : TrainerEvent
}

/**
 * Pure-logic state machine for a personal trainer session supporting rep-target sets,
 * hold-target sets, timed intervals, and open camera baseline tests.
 */
internal class PersonalTrainerLogic(
    val plan: PlannedWorkout,
    private val tolerance: Float,
    formConfig: FormCheckConfig = FormCheckConfig.from(AppSettings()),
) {
    var stepIndex = 0
        private set
    var stage = if (plan.steps.first().restBeforeSeconds <= 0) TrainerStage.WORK else TrainerStage.REST
        private set
    var stageElapsedMs = 0L
        private set
    var totalElapsedMs = 0L
        private set

    /** While a mistake is being put right the move goes on but its clock stands still, so no time to do it right is lost. */
    var clockWaits = false
    private var waitedMs = 0L

    var stepReps = 0
        private set
    var totalReps = 0
        private set
    private var stepHoldMs = 0L
    val stepHoldSeconds: Int get() = (stepHoldMs / 1000L).toInt()
    var totalActiveSeconds = 0
        private set

    private var detector = CircuitDetector(plan.steps.first().exercise.move, formConfig.squatDepth, formConfig.mirrored)
    val formCoach = SessionFormCoach(1, formConfig).apply {
        startMove(plan.steps.first().exercise.move)
    }
    var lastUpdate: TrackUpdate? = null
        private set

    private val completedLogs = ArrayList<ExerciseLogEntry>()
    val logs: List<ExerciseLogEntry> get() = completedLogs

    private val events = ArrayList<TrainerEvent>()

    val currentStep: PlannedStep get() = plan.steps[stepIndex.coerceIn(0, plan.steps.lastIndex)]
    /** The step after the one on the card, which during a rest is already the coming one: a rest belongs to the step it precedes. */
    val nextStep: PlannedStep? get() = plan.steps.getOrNull(stepIndex + 1)

    val isComplete: Boolean get() = stage == TrainerStage.COMPLETE
    val totalSteps: Int get() = plan.steps.size

    val currentStageLimitMs: Long
        get() = if (stage == TrainerStage.REST) {
            currentStep.restBeforeSeconds * 1000L
        } else {
            currentStep.mode.limitSeconds * 1000L + waitedMs
        }

    val stageSecondsLeft: Int
        get() = ceil(((currentStageLimitMs - stageElapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()

    val remainingEstimatedSeconds: Int
        get() {
            if (isComplete) return 0
            val future = plan.steps.drop(stepIndex + 1).sumOf { it.estimatedSeconds }
            val currentRem = if (stage == TrainerStage.REST) {
                stageSecondsLeft + (currentStep.estimatedSeconds - currentStep.restBeforeSeconds).coerceAtLeast(5)
            } else {
                when (val m = currentStep.mode) {
                    is PlannedStepMode.RepTarget -> ((m.targetReps - stepReps).coerceAtLeast(0) * 3).coerceAtLeast(0)
                    is PlannedStepMode.HoldTarget -> (m.targetSeconds - stepHoldSeconds).coerceAtLeast(0)
                    else -> stageSecondsLeft
                }
            }
            return (future + currentRem).coerceAtLeast(0)
        }

    val sessionProgress: Float
        get() {
            if (isComplete) return 1f
            val stepShare = stepIndex.toFloat() / totalSteps.coerceAtLeast(1)
            val within = if (stage == TrainerStage.REST) 0f else currentWorkFraction() / totalSteps.coerceAtLeast(1)
            return (stepShare + within).coerceIn(0f, 1f)
        }

    fun currentWorkFraction(): Float = when (val m = currentStep.mode) {
        is PlannedStepMode.RepTarget -> (stepReps.toFloat() / m.targetReps.coerceAtLeast(1)).coerceIn(0f, 1f)
        is PlannedStepMode.HoldTarget -> (stepHoldMs.toFloat() / (m.targetSeconds.coerceAtLeast(1) * 1000f)).coerceIn(0f, 1f)
        else -> (stageElapsedMs.toFloat() / currentStageLimitMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    }

    fun consumeEvents(): List<TrainerEvent> = events.toList().also { events.clear() }

    /** Allows the user to end a set/baseline early (or skip rest) and cleanly log actual reps achieved. */
    fun finishCurrentStageEarly() {
        if (stage == TrainerStage.COMPLETE) return
        if (stage == TrainerStage.REST) {
            enterWork()
        } else {
            val isBaseline = currentStep.mode is PlannedStepMode.BaselineReps || currentStep.mode is PlannedStepMode.BaselineHold
            val hitGoal = when (val m = currentStep.mode) {
                is PlannedStepMode.RepTarget -> stepReps >= m.targetReps
                is PlannedStepMode.HoldTarget -> stepHoldSeconds >= m.targetSeconds
                else -> true
            }
            completeCurrentStep(stoppedEarly = !isBaseline && !hitGoal)
        }
    }

    fun advance(dtMs: Long, pose: MotionPose?) {
        if (stage == TrainerStage.COMPLETE || dtMs <= 0L) return
        totalElapsedMs += dtMs
        stageElapsedMs += dtMs

        val working = stage == TrainerStage.WORK
        if (working && clockWaits) waitedMs += dtMs
        val raw = detector.update(dtMs, pose, tolerance)
        val update = formCoach.coach(0, pose, raw, dtMs, working)
        lastUpdate = update

        if (!working) {
            if (stageElapsedMs >= currentStageLimitMs) enterWork()
            return
        }

        if (update.repAdded) {
            stepReps++
            totalReps++
            val target = (currentStep.mode as? PlannedStepMode.RepTarget)?.targetReps ?: 0
            events += TrainerEvent.REP_SCORED(stepReps, target)
        }
        if (update.stretchAligned) {
            val prevSec = stepHoldSeconds
            stepHoldMs += dtMs
            if (stepHoldSeconds > prevSec) totalActiveSeconds += (stepHoldSeconds - prevSec)
        }

        val done = when (val m = currentStep.mode) {
            is PlannedStepMode.RepTarget -> stepReps >= m.targetReps || stageElapsedMs >= currentStageLimitMs
            is PlannedStepMode.HoldTarget -> stepHoldSeconds >= m.targetSeconds || stageElapsedMs >= currentStageLimitMs
            is PlannedStepMode.TimedWork -> stageElapsedMs >= currentStageLimitMs
            is PlannedStepMode.BaselineReps -> stageElapsedMs >= currentStageLimitMs
            is PlannedStepMode.BaselineHold -> stageElapsedMs >= currentStageLimitMs
        }
        if (done) {
            val hitTarget = when (val m = currentStep.mode) {
                is PlannedStepMode.RepTarget -> stepReps >= m.targetReps
                is PlannedStepMode.HoldTarget -> stepHoldSeconds >= m.targetSeconds
                else -> false
            }
            if (hitTarget) events += TrainerEvent.SET_GOAL_HIT
            val timedOutShort = when (val m = currentStep.mode) {
                is PlannedStepMode.RepTarget -> stepReps < m.targetReps
                is PlannedStepMode.HoldTarget -> stepHoldSeconds < m.targetSeconds
                else -> false
            }
            if (timedOutShort) events += TrainerEvent.SET_TIME_UP
            completeCurrentStep(stoppedEarly = timedOutShort)
        }
    }

    private fun enterWork() {
        stage = TrainerStage.WORK
        stageElapsedMs = 0L
        resetStepDetectors()
        events += TrainerEvent.ENTER_WORK
    }

    private fun completeCurrentStep(stoppedEarly: Boolean) {
        val step = currentStep
        val setIdx = when (val m = step.mode) {
            is PlannedStepMode.RepTarget -> m.setNumber - 1
            is PlannedStepMode.HoldTarget -> m.setNumber - 1
            else -> 0
        }
        val targetReps = (step.mode as? PlannedStepMode.RepTarget)?.targetReps ?: 0
        val targetHold = (step.mode as? PlannedStepMode.HoldTarget)?.targetSeconds ?: 0
        completedLogs += ExerciseLogEntry(
            exerciseId = step.exercise.id,
            goalTrack = step.goalTrack,
            ladderStep = step.ladderStep,
            setIndex = setIdx,
            targetReps = targetReps,
            completedReps = stepReps,
            targetHoldSeconds = targetHold,
            completedHoldSeconds = stepHoldSeconds,
            goodFormReps = formCoach.stepGoodReps.getOrElse(0) { 0 },
            judgedReps = formCoach.stepJudgedReps.getOrElse(0) { 0 },
            durationMs = stageElapsedMs,
            stoppedEarly = stoppedEarly,
        )

        if (stepIndex + 1 >= plan.steps.size) {
            stage = TrainerStage.COMPLETE
            stageElapsedMs = 0L
            events += TrainerEvent.SESSION_COMPLETE
        } else {
            stepIndex++
            stageElapsedMs = 0L
            resetStepDetectors()
            if (currentStep.restBeforeSeconds > 0) {
                stage = TrainerStage.REST
                events += TrainerEvent.ENTER_REST
            } else {
                stage = TrainerStage.WORK
                events += TrainerEvent.ENTER_WORK
            }
        }
    }

    private fun resetStepDetectors() {
        stepReps = 0
        waitedMs = 0L
        stepHoldMs = 0L
        val move = currentStep.exercise.move
        detector.reset(move)
        formCoach.startMove(move)
        lastUpdate = null
    }

    fun buildRecord(startedAtMs: Long, completedAtMs: Long): WorkoutSessionRecord {
        val judgedTotal = completedLogs.sumOf { it.judgedReps }
        val goodTotal = completedLogs.sumOf { it.goodFormReps }
        val formPct = if (judgedTotal > 0) ((goodTotal.toFloat() / judgedTotal) * 100f).roundToInt() else null
        return WorkoutSessionRecord(
            profileId = plan.profileId,
            startedAtMs = startedAtMs,
            completedAtMs = completedAtMs,
            sessionTitle = plan.title,
            mode = plan.mode,
            totalReps = totalReps,
            goodFormPercent = formPct,
            durationMs = totalElapsedMs,
            provenance = plan.provenance,
            exercises = completedLogs.toList(),
        )
    }
}

/** Live camera-tracked Personal Trainer session supporting sets, rep targets, holds, and baseline checks. */
internal class PersonalTrainerGame(
    planned: PlannedWorkout,
    settings: AppSettings,
    private val sound: SoundFx,
    memory: CoachMemory = CoachMemory.Session(),
    private val onSessionCompleted: (WorkoutSessionRecord) -> Unit,
) : Game {
    override val kind: GameKind = GameKind.MORNING_WORKOUT
    override val isPersonalSession: Boolean = true
    override val sessionTitle: String get() = plan.title

    private val voice = SessionVoice(
        steps = planned.steps.mapIndexed { i, step ->
            val move = step.exercise.move
            SpokenStep(
                move = move.moveKey,
                restMs = step.restBeforeSeconds * 1000L,
                workMs = step.mode.limitSeconds * 1000L,
                opener = if (planned.heart) HeartPlan.opener(planned.steps, i) else VoiceCue.REST_BREATHE,
                openerNeeded = planned.heart,
                target = step.mode.spokenTarget,
                again = i > 0 && planned.steps[i - 1].exercise.move == move,
                onFloor = move.onFloor || move.sideOn,
                mayAnnounce = if (i > 0) VoiceCue.GOAL_REACHED else null,
            )
        },
        style = if (planned.heart) CoachStyle.HEART_CARE else CoachStyle.WORKOUT,
        config = SpokenCoachConfig.from(settings),
        memory = memory,
        out = SoundCoachOutput(sound),
        countdownSeconds = settings.countdownSeconds,
    )

    /** The plan, with pauses long enough for what the coach says in them. */
    val plan: PlannedWorkout = planned.copy(
        steps = planned.steps.mapIndexed { i, step -> step.copy(restBeforeSeconds = ceil(voice.scripts[i].pauseMs / 1000.0).toInt()) },
    )

    private val logic = PersonalTrainerLogic(
        plan = plan,
        tolerance = settings.poseTolerancePercent / 100f,
        formConfig = FormCheckConfig.from(settings),
    )

    private val startedAtMs = System.currentTimeMillis()
    private val hasStarted: Boolean get() = voice.started

    /** Started and not yet at its end. */
    internal val underWay: Boolean get() = hasStarted && !logic.isComplete
    private val breathMs = (settings.breathCycleSeconds * 1000f).toLong()
    private var completedNotified = false
    private var ambientClockMs = 0L
    private val figurePulseMs = settings.figurePulseMs.toFloat()

    private val hud = SessionHud()
    private val angles = AngleOverlay()
    private val fx = GameEffects()
    private val shapes = PartyCanvas()
    private val coachStage = CoachStage(hud, shapes)
    private var lastPose: MotionPose? = null
    private var showJointAngles = settings.showJointAngles
    private var skeletonOnlyOnMistake = settings.skeletonOnlyOnMistake

    private val frame: KeyFrame get() = KeyCycle.at(logic.currentStep.exercise.move, logic.stageElapsedMs)

    /** Current demonstration guide, also followed by [com.activetrainer.debug.VirtualPoseDriver] on the emulator. */
    internal val activeGuide: PoseGuide
        get() {
            val move = logic.currentStep.exercise.move
            return if (logic.stage == TrainerStage.REST) move.keys.first().guide else KeyCycle.guide(move, frame)
        }

    internal val currentStepMode: PlannedStepMode get() = logic.currentStep.mode
    internal val currentStage: TrainerStage get() = logic.stage

    /** Skips rest or finishes the active set / baseline step early, logging real reps completed. */
    fun finishCurrentStageEarly() {
        if (!hasStarted) {
            voice.begin()
            return
        }
        logic.finishCurrentStageEarly()
        drainEvents(playAudio = true)
    }

    override val roundFinished: Boolean get() = logic.isComplete
    override val musicActive: Boolean get() = hasStarted && !roundFinished
    override val handsMeet: Boolean get() = logic.currentStep.exercise.move.keys.any { it.guide.handsMeet }
    override val panel: RectF? get() = hud.panel.takeIf { hasStarted && !roundFinished }
    override val checkingForm: Boolean get() = hasStarted && !logic.isComplete && logic.stage == TrainerStage.WORK
    override fun formHighlight(slot: Int): PlayerFormHighlight? {
        if (!checkingForm || slot != 0) return null
        val update = logic.lastUpdate
        val readout = logic.formCoach.readout(0)
        return GroupCoaching.highlightFrom(
            slot = 0,
            wrongAngles = readout?.wrong.orEmpty(),
            status = update?.stretchStatus,
            fault = update?.fault,
            attention = voice.attention,
        )
    }
    override val currentMusicMood: MusicMood? get() = if (musicActive) logic.currentStep.section.mood else null

    override fun animateResults(dtMs: Long) {
        fx.update(dtMs)
    }

    override fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings) {
        fx.update(dtMs)
        ambientClockMs += dtMs
        if (logic.isComplete) return

        val move = logic.currentStep.exercise.move
        val pose = if (transform == null) null else players.firstOrNull()?.circuitPose(move, transform, settings.landmarkVisibility)
        lastPose = pose
        showJointAngles = settings.showJointAngles
        skeletonOnlyOnMistake = settings.skeletonOnlyOnMistake

        voice.configure(settings)
        if (!voice.countIn(dtMs, pose != null)) return
        logic.clockWaits = voice.holdsClock
        logic.advance(dtMs, pose)
        drainEvents(playAudio = settings.soundOn)
        if (!logic.isComplete) voice.frame(dtMs, voiceFrame(pose))
    }

    private fun drainEvents(playAudio: Boolean) {
        for (ev in logic.consumeEvents()) {
            when (ev) {
                is TrainerEvent.REP_SCORED -> {
                    if (playAudio) sound.play(if (ev.targetReps > 0 && ev.stepReps >= ev.targetReps) SoundFx.Sfx.COMBO_UP else SoundFx.Sfx.COLLECT)
                    fx.burst(hud.primaryMetricX, hud.primaryMetricY, ParticleStyle.RING, 1, Studio.ACCENT, size = 18f, lifeMs = 520L)
                }
                TrainerEvent.SET_GOAL_HIT -> {
                    if (playAudio) sound.play(SoundFx.Sfx.POWERUP)
                    voice.announce(VoiceCue.GOAL_REACHED)
                }
                TrainerEvent.SET_TIME_UP -> voice.announce(VoiceCue.SET_DONE)
                TrainerEvent.ENTER_WORK -> if (playAudio) sound.play(SoundFx.Sfx.GO)
                TrainerEvent.ENTER_REST -> if (playAudio) sound.play(SoundFx.Sfx.UNLOCK)
                TrainerEvent.SESSION_COMPLETE -> {
                    if (playAudio) sound.play(SoundFx.Sfx.STAR_AWARD)
                    voice.finish(if (plan.heart) VoiceCue.HEART_DONE else VoiceCue.WORKOUT_COMPLETE)
                    if (!completedNotified) {
                        completedNotified = true
                        onSessionCompleted(logic.buildRecord(startedAtMs, System.currentTimeMillis()))
                    }
                }
            }
        }
    }

    override fun waitForPerson(dtMs: Long, settings: AppSettings) {
        voice.configure(settings)
        voice.waitForPerson(dtMs)
    }

    override fun resumed(clip: VoiceClip) = voice.resumed(clip)

    private fun voiceFrame(pose: MotionPose?): VoiceFrame {
        val step = logic.currentStep
        val working = logic.stage == TrainerStage.WORK
        val holds = step.exercise.move.count == CircuitCount.HOLD
        return VoiceFrame(
            step = logic.stepIndex,
            working = working,
            stageMs = logic.stageElapsedMs,
            leftMs = logic.currentStageLimitMs - logic.stageElapsedMs,
            // A set ends when its target is reached, so there is nothing to count down to.
            clocked = !working || (step.mode !is PlannedStepMode.RepTarget && step.mode !is PlannedStepMode.HoldTarget),
            inhaling = if (working && holds) computeBreathState(logic.stageElapsedMs, breathMs).inhaling else null,
            people = if (pose == null) emptyList()
            else listOf(logic.formCoach.personForm(0, logic.lastUpdate, logic.stepReps, holds, ownMistake = holds && step.exercise.move.onFloor)),
            seen = pose != null,
        )
    }

    override fun summary(): GameSummary {
        val phaseLabel = when {
            voice.waiting -> "Waiting for player"
            !hasStarted -> "Get ready"
            logic.isComplete -> tr("Workout complete", "تمرین کامل شد")
            logic.stage == TrainerStage.REST -> tr("Rest", "استراحت")
            else -> logic.currentStep.section.title
        }
        val goalText = when (val m = logic.currentStep.mode) {
            is PlannedStepMode.RepTarget -> tr(
                "Set ${m.setNumber}/${m.totalSets} · ${logic.stepReps}/${m.targetReps} reps",
                "ست ${AppLocale.num(m.setNumber)}/${AppLocale.num(m.totalSets)} · ${AppLocale.num(logic.stepReps)}/${AppLocale.num(m.targetReps)} تکرار",
            )
            is PlannedStepMode.HoldTarget -> tr(
                "Set ${m.setNumber}/${m.totalSets} · ${logic.stepHoldSeconds}/${m.targetSeconds}s",
                "ست ${AppLocale.num(m.setNumber)}/${AppLocale.num(m.totalSets)} · ${AppLocale.num(logic.stepHoldSeconds)}/${AppLocale.num(m.targetSeconds)} ث",
            )
            is PlannedStepMode.BaselineReps -> tr("Baseline · ${logic.stepReps} reps", "ارزیابی · ${AppLocale.num(logic.stepReps)} تکرار")
            is PlannedStepMode.BaselineHold -> tr("Baseline · ${logic.stepHoldSeconds}s", "ارزیابی · ${AppLocale.num(logic.stepHoldSeconds)} ث")
            is PlannedStepMode.TimedWork -> null
        }
        return GameSummary(
            phase = phaseLabel,
            secondsLeft = logic.remainingEstimatedSeconds,
            scores = listOf(logic.totalReps),
            goal = goalText,
            statusBadge = logic.currentStep.section.title,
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
        val move = step.exercise.move
        val isRest = logic.stage == TrainerStage.REST

        val primaryMetric = when (val m = step.mode) {
            is PlannedStepMode.RepTarget -> HudMetric(
                tr("${logic.stepReps}/${m.targetReps}", "${AppLocale.num(logic.stepReps)}/${AppLocale.num(m.targetReps)}"),
                tr("Set ${m.setNumber}/${m.totalSets}", "ست ${AppLocale.num(m.setNumber)}/${AppLocale.num(m.totalSets)}"),
                if (logic.stepReps >= m.targetReps) Studio.GOOD else Studio.ACCENT,
            )
            is PlannedStepMode.HoldTarget -> HudMetric(
                tr("${logic.stepHoldSeconds}/${m.targetSeconds}s", "${AppLocale.num(logic.stepHoldSeconds)}/${AppLocale.num(m.targetSeconds)} ث"),
                tr("Set ${m.setNumber}/${m.totalSets}", "ست ${AppLocale.num(m.setNumber)}/${AppLocale.num(m.totalSets)}"),
                if (logic.stepHoldSeconds >= m.targetSeconds) Studio.GOOD else Studio.ACCENT,
            )
            is PlannedStepMode.BaselineReps -> HudMetric("${AppLocale.num(logic.stepReps)}", tr("Clean reps", "تکرار درست"), Studio.ACCENT)
            is PlannedStepMode.BaselineHold -> HudMetric(tr("${logic.stepHoldSeconds}s", "${AppLocale.num(logic.stepHoldSeconds)} ث"), tr("Hold time", "زمان نگه‌داشتن"), Studio.ACCENT)
            is PlannedStepMode.TimedWork -> HudMetric("${AppLocale.num(logic.totalReps)}", tr("Total reps", "کل تکرارها"))
        }
        val secondaryMetric = if (!isRest && logic.formCoach.checksReps) {
            val good = logic.formCoach.stepGoodReps.getOrElse(0) { 0 }
            val judged = logic.formCoach.stepJudgedReps.getOrElse(0) { 0 }
            HudMetric(
                tr("$good/$judged", "${AppLocale.num(good)}/${AppLocale.num(judged)}"),
                tr("Good form", "فرم درست"),
                if (judged > 0 && good == judged) Studio.GOOD else Studio.TEXT,
            )
        } else if (step.mode !is PlannedStepMode.TimedWork) {
            HudMetric("${AppLocale.num(logic.totalReps)}", tr("Total reps", "کل تکرارها"))
        } else {
            null
        }

        hud.drawHeader(
            canvas,
            session = plan.title,
            step = tr(
                "Step ${step.index + 1} of ${logic.totalSteps} · ${step.section.title}",
                "گام ${AppLocale.num(step.index + 1)} از ${AppLocale.num(logic.totalSteps)} · ${step.section.title}",
            ),
            clock = SessionHud.clock(logic.remainingEstimatedSeconds),
            clockLabel = tr("Remaining", "باقی‌مانده"),
            metrics = listOfNotNull(primaryMetric, secondaryMetric),
            segments = sectionWeights,
            progress = logic.sessionProgress,
        )

        val update = logic.lastUpdate
        val aligned = !isRest && update?.stretchAligned == true
        val moving = if (isRest) null else move.demoAt(logic.stageElapsedMs)
        val figure = moving ?: move.opening()
        val pulsePhase = ambientClockMs / figurePulseMs * (2f * PI.toFloat())
        val shown = frame.shownKey

        val (stageLabel, ringValue, ringFraction) = when {
            isRest -> Triple(
                tr("Rest · Up next", "استراحت · حرکت بعدی"),
                AppLocale.num(logic.stageSecondsLeft),
                1f - (logic.stageElapsedMs.toFloat() / logic.currentStageLimitMs.coerceAtLeast(1L)).coerceIn(0f, 1f),
            )
            else -> when (val m = step.mode) {
                is PlannedStepMode.RepTarget -> Triple(
                    tr("Set ${m.setNumber}/${m.totalSets}", "ست ${AppLocale.num(m.setNumber)} از ${AppLocale.num(m.totalSets)}"),
                    tr("${logic.stepReps}/${m.targetReps}", "${AppLocale.num(logic.stepReps)}/${AppLocale.num(m.targetReps)}"),
                    logic.currentWorkFraction(),
                )
                is PlannedStepMode.HoldTarget -> Triple(
                    tr("Hold · Set ${m.setNumber}/${m.totalSets}", "نگه دار · ست ${AppLocale.num(m.setNumber)}/${AppLocale.num(m.totalSets)}"),
                    tr("${logic.stepHoldSeconds}s", "${AppLocale.num(logic.stepHoldSeconds)}"),
                    logic.currentWorkFraction(),
                )
                is PlannedStepMode.BaselineReps -> Triple(
                    tr("Baseline · Max reps", "ارزیابی · حداکثر تکرار"),
                    AppLocale.num(logic.stepReps),
                    1f - (logic.stageElapsedMs.toFloat() / logic.currentStageLimitMs.coerceAtLeast(1L)).coerceIn(0f, 1f),
                )
                is PlannedStepMode.BaselineHold -> Triple(
                    tr("Baseline · Hold", "ارزیابی · نگه‌داشتن"),
                    tr("${logic.stepHoldSeconds}s", "${AppLocale.num(logic.stepHoldSeconds)}"),
                    1f - (logic.stageElapsedMs.toFloat() / logic.currentStageLimitMs.coerceAtLeast(1L)).coerceIn(0f, 1f),
                )
                is PlannedStepMode.TimedWork -> Triple(
                    if (move.count == CircuitCount.HOLD) tr("Hold", "نگه دار") else tr("Work", "تمرین"),
                    AppLocale.num(logic.stageSecondsLeft),
                    1f - (logic.stageElapsedMs.toFloat() / logic.currentStageLimitMs.coerceAtLeast(1L)).coerceIn(0f, 1f),
                )
            }
        }

        val card = CoachCard(
            stage = stageLabel,
            stageColor = when {
                isRest -> Studio.CALM
                aligned -> Studio.GOOD
                else -> Studio.ACCENT
            },
            ringValue = ringValue,
            ringFraction = ringFraction,
            title = move.title,
            subtitle = null,
            hint = when {
                !isRest -> null
                plan.heart -> tr("Keep your legs moving", "پاهایت را حرکت بده")
                else -> tr("Catch your breath · Get ready", "نفس بگیر · آماده شو")
            },
            cue = if (isRest) move.cue else update?.cue ?: move.cue,
            cueColor = if (aligned) Studio.GOOD else Studio.TEXT,
            nextLabel = if (logic.nextStep != null) tr("Next", "بعدی") else tr("Final step", "مرحلهٔ آخر"),
            next = logic.nextStep?.exercise?.move?.demoAt(logic.stageElapsedMs),
            previewPhase = pulsePhase,
            badge = if (move.sideOn) tr("Side-on", "از پهلو") else null,
            step = if (!isRest) {
                CoachStep(move.keys[shown].caption + 1, move.stepCount, move.caption(move.keys[shown].caption))
            } else {
                CoachStep(1, move.stepCount, move.caption(move.keys.first().caption))
            },
            muscles = figure.muscles,
            musclePulse = 0.5f + 0.5f * kotlin.math.sin(pulsePhase),
        )

        val status = if (!isRest && move.count == CircuitCount.HOLD) {
            update?.stretchStatus?.with(logic.formCoach.readout(0)?.report)
        } else {
            null
        }
        coachStage.draw(canvas, card, voice, move.moveKey, pulsePhase, moving = moving) { c, cx, cy, scale ->
            figure.draw(c, shapes, cx, cy, scale, pulsePhase, status)
        }
        fx.draw(canvas)
    }

    override fun drawForeground(canvas: Canvas) {
        if (!hasStarted || logic.isComplete || logic.stage != TrainerStage.WORK) return
        val pose = lastPose ?: return
        val readout = logic.formCoach.readout(0) ?: return
        if (!skeletonOnlyOnMistake || readout.wrong.isNotEmpty()) {
            angles.draw(canvas, pose, readout, showJointAngles, onlyWrong = skeletonOnlyOnMistake)
        }
    }

    private val sectionWeights: List<Float> = plan.steps
        .map { it.section }
        .distinct()
        .map { sec -> plan.steps.filter { it.section == sec }.sumOf { it.estimatedSeconds }.toFloat() }

    private fun drawWaiting(canvas: Canvas) {
        val sections = plan.steps.map { it.section }.distinct().map { it.title to it.accentColor }
        hud.drawWaiting(
            canvas,
            eyebrow = tr("Personal Trainer", "مربی شخصی"),
            title = plan.title,
            facts = tr(
                "~${plan.estimatedMinutes} min · ${logic.totalSteps} steps · ${plan.focusSummary}",
                "حدود ${AppLocale.num(plan.estimatedMinutes)} دقیقه · ${AppLocale.num(logic.totalSteps)} گام · ${plan.focusSummary}",
            ),
            sections = sections,
            instruction = if (plan.heart) tr("Stand facing the camera, with your whole body in view", "رو به دوربین بایست تا تمام بدنت دیده شود")
            else tr(
                "Step into full view facing the camera (turn side-on for floor & push-up moves)",
                "کامل داخل کادر بایست (برای حرکات زمینی و پوش‌آپ به پهلو نسبت به دوربین قرار بگیر)",
            ),
        )
    }

    private fun drawCountdown(canvas: Canvas) {
        val left = voice.countdownLeftMs
        val num = ceil(left / 1000.0).toInt().coerceAtLeast(1)
        val frac = ((left % 1000L).let { if (it == 0L) 1000L else it }) / 1000f
        hud.drawCountdown(canvas, num, frac, tr("Get ready", "آماده شوید"), logic.currentStep.exercise.title)
    }

    private fun drawCompletion(canvas: Canvas) {
        val formShare = logic.formCoach.goodFormShare
        val formTile = formShare?.let {
            val pct = (it * 100f).roundToInt()
            HudMetric(tr("$pct%", "${AppLocale.num(pct)}٪"), tr("Good-form reps", "تکرار با فرم درست"))
        }
        val elapsedMin = ((logic.totalElapsedMs + 30_000L) / 60_000L).toInt().coerceAtLeast(1)
        hud.drawSummary(
            canvas,
            eyebrow = tr("Personal session complete", "تمرین شخصی کامل شد"),
            title = plan.title,
            stats = listOfNotNull(
                HudMetric(tr("$elapsedMin min", "${AppLocale.num(elapsedMin)} دقیقه"), tr("Duration", "مدت")),
                formTile,
                HudMetric(AppLocale.num(logic.totalReps), tr("Reps", "تکرارها")),
                HudMetric(tr("${logic.totalActiveSeconds}s", "${AppLocale.num(logic.totalActiveSeconds)} ث"), tr("Active hold", "زمان نگه‌داشتن")),
            ),
            note = null,
            players = emptyList(),
        )
    }
}
