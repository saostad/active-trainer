package com.activetrainer.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import com.activetrainer.audio.HandCoachLine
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
import com.activetrainer.game.figure.DemoFigure
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.pose.FrameTransform
import com.activetrainer.pose.TrackedPlayer
import com.activetrainer.settings.AppSettings
import com.activetrainer.trainer.ExerciseLogEntry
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
    startExercise(MoveForms.of(exercise), exercise.tempoMs)

internal class DeskReliefLogic(
    schedule: List<ScheduledDeskStep>,
    private val tolerance: Float,
    playerCount: Int,
    form: FormCheckConfig = FormCheckConfig.from(AppSettings()),
    /** False when finger tracking is off in Settings, so moves counted on the fingers say they cannot count. */
    private val fingersTracked: Boolean = true,
) {
    private var schedule = schedule
    var stepIndex = 0
        private set
    var stage = if (schedule.first().restMs == 0L) DeskReliefStage.WORK else DeskReliefStage.REST
        private set
    var stageElapsedMs = 0L
        private set
    private var totalDurationMs = schedule.sumOf { it.totalMs }
    var elapsedMs = 0L
        private set

    /** While a mistake is being put right the move goes on but its clock stands still, so no time to do it right is lost. */
    var clockWaits = false
    private var waitedMs = 0L

    private val stageDurationMs: Long get() = if (stage == DeskReliefStage.REST) currentStep.restMs else currentStep.workMs + waitedMs
    val stageLeftMs: Long get() = stageDurationMs - stageElapsedMs

    val totalReps = IntArray(playerCount.coerceAtLeast(1))
    val stepReps = IntArray(playerCount.coerceAtLeast(1))
    val holdSeconds = IntArray(playerCount.coerceAtLeast(1))
    private val holdMsAccum = LongArray(playerCount.coerceAtLeast(1))
    private val holdMsBefore = LongArray(playerCount.coerceAtLeast(1))
    private val log = StepLog(playerCount)

    private val detectors = Array(playerCount.coerceAtLeast(1)) { DeskExerciseDetector(schedule.first().exercise, form.squatDepth) }
    private val angleTolerance = form.angleToleranceDegrees
    val formCoach = SessionFormCoach(playerCount, form).apply { startExercise(schedule.first().exercise) }
    val lastUpdates = arrayOfNulls<TrackUpdate>(playerCount.coerceAtLeast(1))
    private val events = mutableListOf<DeskReliefEvent>()

    val currentStep: ScheduledDeskStep get() = schedule[stepIndex.coerceIn(0, schedule.lastIndex)]
    /** The step after the one on the card, which during a rest is already the coming one: a rest belongs to the step it precedes. */
    val nextStep: ScheduledDeskStep? get() = schedule.getOrNull(stepIndex + 1)
    val totalSteps: Int get() = schedule.size
    val isComplete: Boolean get() = stage == DeskReliefStage.COMPLETE

    val remainingSessionSeconds: Int
        get() = ceil(((totalDurationMs - elapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()

    val stageSecondsLeft: Int
        get() = ceil(stageLeftMs.coerceAtLeast(0L) / 1000.0).toInt()

    val stageProgress: Float
        get() = (stageElapsedMs.toFloat() / stageDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)

    val sessionProgress: Float
        get() = if (totalDurationMs <= 0L) 1f else (elapsedMs.toFloat() / totalDurationMs).coerceIn(0f, 1f)

    fun consumeEvents(): List<DeskReliefEvent> = events.toList().also { events.clear() }

    private fun result(slot: Int) = StepLog.Result(
        stepReps[slot], ((holdMsAccum[slot] - holdMsBefore[slot]) / 1000L).toInt(), formCoach.stepGoodReps[slot], formCoach.stepJudgedReps[slot],
    )

    /** What [slot] did in each move so far. */
    fun entries(slot: Int): List<ExerciseLogEntry> =
        log.entries(slot, currentStep.exercise.moveKey, stageElapsedMs, if (stage == DeskReliefStage.WORK) result(slot) else null)

    /** Carries on with [plan], the same moves with other pause lengths, from the start of the current move's pause. */
    fun replan(plan: List<ScheduledDeskStep>) {
        if (stage == DeskReliefStage.COMPLETE) return
        schedule = plan
        totalDurationMs = plan.sumOf { it.totalMs }
        elapsedMs = plan.take(stepIndex).sumOf { it.totalMs }
        jumpTo(stepIndex, DeskReliefStage.REST)
    }

    internal fun jumpTo(targetStepIndex: Int, targetStage: DeskReliefStage) {
        stepIndex = targetStepIndex.coerceIn(0, schedule.lastIndex)
        stage = if (targetStage == DeskReliefStage.REST && currentStep.restMs <= 0L) DeskReliefStage.WORK else targetStage
        stageElapsedMs = 0L
        waitedMs = 0L
        stepReps.fill(0)
        holdMsAccum.copyInto(holdMsBefore)
        detectors.forEach { it.reset(currentStep.exercise) }
        formCoach.startExercise(currentStep.exercise)
        lastUpdates.fill(null)
        events.clear()
    }

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>) {
        if (stage == DeskReliefStage.COMPLETE || dtMs <= 0L) return

        var remainingDt = dtMs
        while (remainingDt > 0L && stage != DeskReliefStage.COMPLETE) {
            val stageDur = stageDurationMs
            val chunk = if (stageDur <= 0L) 0L else remainingDt.coerceAtMost((stageDur - stageElapsedMs).coerceAtLeast(1L))
            remainingDt -= chunk
            stageElapsedMs += chunk
            if (stage == DeskReliefStage.WORK && clockWaits) waitedMs += chunk else elapsedMs += chunk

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
            } else if (stage == DeskReliefStage.WORK && stageElapsedMs >= stageDurationMs) {
                log.finish(currentStep.exercise.moveKey, stageDurationMs, ::result)
                waitedMs = 0L
                holdMsAccum.copyInto(holdMsBefore)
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

/** A guided relief session: the desk break, or with [program] the knee-care floor routine, a coached hand routine, or a neck, lower-back or vein care session. */
internal class DeskReliefGame(
    settings: AppSettings,
    private val sound: SoundFx,
    private val progressRepo: GameProgressRepository? = null,
    private val memory: CoachMemory = CoachMemory.Session(),
    private val program: ReliefProgram = ReliefProgram.DESK,
    private val single: DeskExercise? = null,
) : Game {
    override val kind = when (program) {
        ReliefProgram.DESK -> GameKind.DESK_RELIEF
        ReliefProgram.KNEE -> GameKind.KNEE_CARE
        ReliefProgram.HAND -> GameKind.HAND_CARE
        ReliefProgram.BARBER -> GameKind.BARBER_HANDS
        ReliefProgram.NECK -> GameKind.NECK_CARE
        ReliefProgram.DISC -> GameKind.DISC_CARE
        ReliefProgram.VEINS -> GameKind.VEIN_CARE
        ReliefProgram.STRETCH -> GameKind.BODY_STRETCH
        ReliefProgram.ADVANCED_YOGA -> GameKind.ADVANCED_YOGA
    }
    private val onFloor = program.onFloor
    private val handRoutine = HandRoutine.of(program)
    private val hand = handRoutine != null

    private val handHoldMs = HandCareSession.holdMs(settings)
    private var language = AppLocale.current
    private val handMoves = single?.let { listOf(it) } ?: handRoutine?.moves.orEmpty()
    private var routine = handRoutine?.let { HandCareSession.plans(it, settings, memory, moves = handMoves) }.orEmpty()
    private val planned = if (single != null && !hand) {
        val seconds = when (program) {
            ReliefProgram.DESK -> settings.deskReliefWorkSeconds
            ReliefProgram.KNEE -> settings.kneeCareWorkSeconds
            ReliefProgram.ADVANCED_YOGA -> settings.advancedYogaHoldSeconds
            ReliefProgram.STRETCH -> settings.stretchHoldSeconds
            else -> settings.careWorkSeconds
        }
        listOf(ScheduledDeskStep(0, single, (seconds * 1000L * single.workScale).toLong(), 0L))
    } else when (program) {
        ReliefProgram.DESK -> DeskReliefPlanner.buildSchedule(
            settings.deskReliefDuration, settings.deskReliefWorkSeconds, settings.deskReliefReadySeconds, settings.deskReliefBreakSeconds,
        )
        ReliefProgram.KNEE -> DeskReliefPlanner.buildSchedule(settings.kneeCareDuration, settings.kneeCareWorkSeconds, settings.kneeCareRestSeconds)
        ReliefProgram.HAND, ReliefProgram.BARBER -> handSchedule(settings)
        ReliefProgram.NECK, ReliefProgram.DISC, ReliefProgram.VEINS, ReliefProgram.STRETCH, ReliefProgram.ADVANCED_YOGA -> DeskReliefPlanner.careSchedule(program, settings)
    }

    private fun handSchedule(settings: AppSettings) =
        DeskReliefPlanner.handSchedule(handMoves, settings.handCareWorkSeconds) { i, _ -> routine[i].introMs }

    private val voice = SessionVoice(
        steps = planned.map { step ->
            SpokenStep(
                // The hand moves have their own coaching.
                move = step.exercise.moveKey.takeIf { HandDemos.of(step.exercise, 0L) == null },
                restMs = step.restMs,
                workMs = step.workMs,
                opener = when {
                    onFloor || step.breathingBreak -> VoiceCue.REST_BREATHE
                    HandDemos.of(step.exercise, 0L) != null -> VoiceCue.MOVE_NEXT
                    else -> null
                },
                onFloor = onFloor,
            )
        },
        style = when (program) {
            ReliefProgram.DESK -> CoachStyle.DESK
            ReliefProgram.KNEE -> CoachStyle.KNEE
            ReliefProgram.HAND, ReliefProgram.BARBER -> CoachStyle.HAND
            ReliefProgram.NECK -> CoachStyle.NECK
            ReliefProgram.DISC -> CoachStyle.DISC
            ReliefProgram.VEINS -> CoachStyle.VEINS
            ReliefProgram.STRETCH -> CoachStyle.STRETCH
            ReliefProgram.ADVANCED_YOGA -> CoachStyle.ADVANCED_YOGA
        },
        config = SpokenCoachConfig.from(settings),
        memory = memory,
        out = SoundCoachOutput(sound),
        countdownSeconds = settings.countdownSeconds,
    )
    private var schedule = planned.mapIndexed { i, step -> step.copy(restMs = voice.scripts[i].pauseMs) }
    private val durationMinutes = wholeMinutes(schedule.sumOf { it.totalMs })

    /** What the coach says and shows for each step; null for a move of the whole body. */
    private var coaching: List<HandCoachPlan?> =
        if (hand) routine else schedule.map { HandCareSession.deskPlan(it.exercise, it.workMs, settings, memory) }
    private val plan: HandCoachPlan? get() = coaching[logic.currentStep.index]

    /** How far into its coaching the current hand move is; the hand routine explains during the pause before the move. */
    private val planMs: Long
        get() = when {
            !hand -> if (logic.stage == DeskReliefStage.WORK) logic.stageElapsedMs else 0L
            logic.stage == DeskReliefStage.WORK -> logic.currentStep.restMs + logic.stageElapsedMs
            else -> logic.stageElapsedMs
        }
    private var unseenMs = 0L
    private var alignedMs = 0L
    private var praised = false
    private var askedForHands = false
    private var spokenStep = -1
    private var spokenMs = -1L
    private val handStage = HandStage()

    /** How far the picture has moved aside for the hand routine's wide panel, 0..1. */
    private var aside = 0f
    private val logic = DeskReliefLogic(
        schedule = schedule,
        tolerance = settings.poseTolerancePercent / 100f,
        playerCount = settings.maxPlayers,
        form = FormCheckConfig.from(settings),
        fingersTracked = settings.fingerTracking,
    )

    private val hasStarted: Boolean get() = voice.started
    private val breathMs = (settings.breathCycleSeconds * 1000f).toLong()
    private val hud = SessionHud()
    private val participants = sortedSetOf<Int>()
    private val angles = AngleOverlay()
    private var lastPoses: Map<Int, MotionPose> = emptyMap()
    private var showJointAngles = settings.showJointAngles
    private var skeletonOnlyOnMistake = settings.skeletonOnlyOnMistake
    private val fingersTracked = settings.fingerTracking
    private val figurePulseMs = settings.figurePulseMs.toFloat()
    private var ambientClockMs = 0L

    private val fx = GameEffects()
    private val shapes = PartyCanvas()
    private val coachStage = CoachStage(hud, shapes)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /**
     * Where the demo is between the exercise's first pose and its second, resting on each for a beat; a still hold
     * stays on its first pose.
     */
    private val demoFrame: DemoFrame
        get() {
            return logic.currentStep.exercise.cycleAt(logic.stageElapsedMs)
        }

    private val guideBlend: Float get() = demoFrame.blend

    /** Nobody has joined yet. */
    internal val waitingForPlayer: Boolean get() = voice.waiting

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
                val breath = computeBreathState(logic.stageElapsedMs, breathMs)
                return WorkoutGuides.BREATHE_EXHALE.lerp(WorkoutGuides.BREATHE_INHALE, breath.level)
            }
            return ex.poseAt(guideBlend)
        }

    internal fun debugJumpTo(exerciseName: String?, restStage: Boolean) {
        voice.begin()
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
    override val handsMeet: Boolean get() = logic.currentStep.exercise.let { it.guideA.handsMeet || it.guideB.handsMeet }
    override val panel: RectF? get() = hud.panel.takeIf { hasStarted && !roundFinished }
    override val addressedSlot: Int? get() = voice.attention?.slot
    override val checkingForm: Boolean get() = !hand && hasStarted && !logic.isComplete && logic.stage == DeskReliefStage.WORK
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
    override val wantsHands: Boolean
        get() = hasStarted && !roundFinished && (logic.formCoach.usesHands || logic.currentStep.exercise.trackingKind.readsFingers)
    override val cameraShift: Float
        get() {
            if (!hand || roundFinished) return 0f
            val eased = aside * aside * (3f - 2f * aside)
            return eased * SessionHud.HAND_CAMERA_SHIFT * if (AppLocale.isPersian) -1f else 1f
        }
    override val currentMusicMood: MusicMood? get() = if (musicActive) if (hand) kind.musicMood else logic.currentStep.exercise.phase.mood else null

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
                    val pose = if (onFloor) {
                        p.floorMotionPose(transform, settings.landmarkVisibility)
                    } else {
                        p.resilientMotionPose(transform, settings.landmarkVisibility)
                    }
                    pose?.let { put(p.slot, it) }
                }
            }
        }

        voice.configure(settings)
        if (AppLocale.current != language) changeLanguage(settings)

        lastPoses = poses
        showJointAngles = settings.showJointAngles
        skeletonOnlyOnMistake = settings.skeletonOnlyOnMistake

        val running = hasStarted
        if (!voice.countIn(dtMs, poses.isNotEmpty(), waitLine)) return
        if (running) aside = (aside + dtMs / ASIDE_MS).coerceAtMost(1f)
        logic.clockWaits = voice.holdsClock
        logic.advance(dtMs, poses)
        if (!logic.isComplete) {
            speakCoaching()
            respondToHands(dtMs, poses.values, settings)
            voice.frame(dtMs, voiceFrame(poses))
        }

        for (ev in logic.consumeEvents()) {
            when (ev) {
                is DeskReliefEvent.REP_SCORED -> {
                    if (settings.soundOn) {
                        sound.play(if (ev.stepReps % 5 == 0) SoundFx.Sfx.COMBO_UP else SoundFx.Sfx.COLLECT)
                    }
                    fx.burst(hud.primaryMetricX, hud.primaryMetricY, ParticleStyle.RING, 1, Studio.ACCENT, size = 18f, lifeMs = 520L)
                }
                DeskReliefEvent.ENTER_WORK -> if (settings.soundOn) sound.play(SoundFx.Sfx.GO)
                DeskReliefEvent.ENTER_REST -> if (settings.soundOn) sound.play(SoundFx.Sfx.UNLOCK)
                DeskReliefEvent.SESSION_COMPLETE -> {
                    val bestReps = logic.totalReps.maxOrNull() ?: 0
                    val bestHold = logic.holdSeconds.maxOrNull() ?: 0
                    val score = bestReps + bestHold / 2
                    val target = (schedule.size * 2).coerceAtLeast(8)
                    progressRepo?.recordRound(kind, score, target = target, won = true, bestStreak = bestReps)
                    if (settings.soundOn) sound.play(SoundFx.Sfx.STAR_AWARD)
                    voice.finish(closingLine)
                }
            }
        }
    }

    override val closingLine: VoiceClip = when (program) {
        ReliefProgram.KNEE -> VoiceCue.DONE_KNEE
        ReliefProgram.DESK -> VoiceCue.DONE_DESK
        ReliefProgram.HAND, ReliefProgram.BARBER -> checkNotNull(handRoutine).outro
        ReliefProgram.NECK -> VoiceCue.DONE_NECK
        ReliefProgram.DISC -> VoiceCue.DONE_DISC
        ReliefProgram.VEINS -> VoiceCue.DONE_VEINS
        ReliefProgram.STRETCH -> VoiceCue.DONE_STRETCH
        ReliefProgram.ADVANCED_YOGA -> VoiceCue.YOGA_COMPLETE
    }

    private val waitLine: VoiceClip? get() = if (hand) HandCoachLine.HAND_WAIT else voice.waitLine

    override fun waitForPerson(dtMs: Long, settings: AppSettings) {
        voice.configure(settings)
        waitLine?.let { voice.waitForPerson(dtMs, it) }
    }

    override fun resumed(clip: VoiceClip) = voice.resumed(clip)

    override fun exerciseLogs(): List<ExerciseLogEntry> = logic.entries(participants.firstOrNull() ?: 0)

    private fun voiceFrame(poses: Map<Int, MotionPose>): VoiceFrame {
        val step = logic.currentStep
        val working = logic.stage == DeskReliefStage.WORK
        val holds = step.exercise.trackingKind.holds
        val breathes = plan == null && if (working) holds else onFloor || step.breathingBreak
        return VoiceFrame(
            step = step.index,
            working = working,
            stageMs = logic.stageElapsedMs,
            leftMs = logic.stageLeftMs,
            // The hand coach is still talking when an explanation ends, so only the end of the move itself counts down.
            clocked = !hand || working,
            inhaling = if (breathes) computeBreathState(logic.stageElapsedMs, breathMs).inhaling else null,
            people = participants.filter { it in poses }.map { logic.formCoach.personForm(it, logic.lastUpdates[it], logic.stepReps[it], holds) },
            seen = poses.isNotEmpty(),
        )
    }

    /**
     * The other language's recordings run for other lengths, so the coaching is laid out again; the hand routine
     * explains the current move afresh, as someone who just switched has not followed it.
     */
    private fun changeLanguage(settings: AppSettings) {
        language = AppLocale.current
        sound.stopVoice()
        if (handRoutine != null) {
            routine = HandCareSession.plans(handRoutine, settings, memory, moves = handMoves)
            coaching = routine
            schedule = handSchedule(settings)
            logic.replan(schedule)
            spokenStep = -1
        } else {
            coaching = schedule.map { HandCareSession.deskPlan(it.exercise, it.workMs, settings, memory) }
        }
    }

    /** Answers what the camera sees, once per move and only in a gap between the coach's own lines. */
    private fun respondToHands(dtMs: Long, poses: Collection<MotionPose>, settings: AppSettings) {
        val plan = plan ?: return
        if (logic.stage != DeskReliefStage.WORK) {
            unseenMs = 0L
            alignedMs = 0L
            praised = false
            askedForHands = false
            return
        }
        val exercise = logic.currentStep.exercise
        val seen = poses.any { pose ->
            if (exercise.trackingKind.readsFingers) pose.left.fingers != null || pose.right.fingers != null
            else pose.left.hand != null || pose.right.hand != null
        }
        unseenMs = if (seen) 0L else unseenMs + dtMs
        // Hands on a table are often below the picture, and that is fine: only the counting misses them.
        val canLift = exercise != DeskExercise.TABLE_HOOK_PRESS && countsReps(exercise)
        val primary = participants.firstOrNull() ?: 0
        if (logic.lastUpdates[primary]?.stretchAligned == true) alignedMs += dtMs
        val line = when {
            canLift && !askedForHands && unseenMs >= settings.playerLossToleranceMs -> HandCoachLine.HAND_UNSEEN
            !praised && (logic.stepReps[primary] >= settings.praiseReps || alignedMs >= settings.praiseHoldSeconds * 1000L) -> HandCoachLine.HAND_GOOD
            else -> return
        }
        val room = line.spoken(language).durationMs + RESPONSE_GAP_MS
        val now = planMs
        if (plan.lines.any { it.atMs < now + room && it.endMs > now }) return
        if (line == HandCoachLine.HAND_UNSEEN) askedForHands = true else praised = true
        sound.speak(line)
    }

    /** Says the lines whose moment has come. A line the session jumped past, as after a long stall, stays unsaid. */
    private fun speakCoaching() {
        val plan = plan ?: return
        if (!hand && logic.stage != DeskReliefStage.WORK) return
        val step = logic.currentStep.index
        val now = planMs
        if (step != spokenStep) {
            spokenStep = step
            spokenMs = -1L
        }
        plan.starting(spokenMs, now).lastOrNull()?.let {
            if (now - it.atMs < LATE_LINE_MS) sound.speak(it.line, interrupt = !it.beat)
            if (it.line == plan.lastExplained) memory.markExplained(HandCareSession.family(logic.currentStep.exercise))
        }
        spokenMs = now
    }

    override fun summary(): GameSummary {
        val phaseLabel = when {
            voice.waiting -> "Waiting for player"
            !hasStarted -> "Get ready"
            logic.isComplete && program == ReliefProgram.KNEE -> tr("Knee Care Complete", "تمرین زانو کامل شد")
            logic.isComplete && program.inRounds -> tr("${kind.title} Complete", "${kind.title} کامل شد")
            logic.isComplete && program == ReliefProgram.BARBER -> tr("Barber & Beauty Hands Complete", "تمرین دست آرایشگر کامل شد")
            logic.isComplete && hand -> tr("Hand Care Complete", "تمرین دست کامل شد")
            logic.isComplete -> tr("Relief Complete", "تمرین رفع خستگی کامل شد")
            program == ReliefProgram.KNEE -> tr("$durationMinutes min Knee Care", "تقویت زانو ${AppLocale.num(durationMinutes)} دقیقه‌ای")
            program.inRounds -> tr("$durationMinutes min ${kind.title}", "${kind.title} ${AppLocale.num(durationMinutes)} دقیقه‌ای")
            program == ReliefProgram.BARBER -> tr("$durationMinutes min Barber & Beauty Hands", "دست آرایشگر ${AppLocale.num(durationMinutes)} دقیقه‌ای")
            hand -> tr("$durationMinutes min Hand Care", "مراقبت از دست ${AppLocale.num(durationMinutes)} دقیقه‌ای")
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
            if (voice.waiting) drawWaiting(canvas) else drawCountdown(canvas)
            return
        }

        val step = logic.currentStep
        val ex = step.exercise
        val isRest = logic.stage == DeskReliefStage.REST
        val breathing = isRest && step.breathingBreak
        val gettingReady = isRest && !breathing && !onFloor
        val isHold = ex.trackingKind.holds
        val primary = participants.firstOrNull() ?: 0
        val totalReps = logic.totalReps.sum()
        val totalHold = logic.holdSeconds.sum()
        hud.drawPictureEdge(canvas, cameraShift)
        hud.drawHeader(
            canvas,
            session = kind.title,
            step = tr(
                "Exercise ${step.index + 1} of ${logic.totalSteps}" + if (hand) "" else " · ${ex.phase.title}",
                "حرکت ${AppLocale.num(step.index + 1)} از ${AppLocale.num(logic.totalSteps)}" + if (hand) "" else " · ${ex.phase.title}",
            ),
            clock = SessionHud.clock(logic.remainingSessionSeconds),
            clockLabel = tr("Remaining", "باقی‌مانده"),
            metrics = listOfNotNull(
                if (isHold) {
                    HudMetric(tr("${logic.holdSeconds[primary]}s", "${AppLocale.num(logic.holdSeconds[primary])} ث"), holdLabel)
                } else {
                    HudMetric(if (countsReps(ex)) "${logic.stepReps[primary]}" else "—", tr("Reps", "تکرار"))
                },
                if (hand) null
                else if (!isRest && logic.formCoach.checksReps) goodFormMetric(primary)
                else HudMetric("$totalReps", tr("Total reps", "کل تکرارها")),
            ),
            segments = if (hand) schedule.map { it.totalMs.toFloat() } else phaseWeights,
            progress = logic.sessionProgress,
        )
        val places = GroupCoaching.placesOf(lastPoses)
        val attention = if (isRest) null else voice.attention
        hud.drawPlayers(
            canvas,
            participants.map { slot ->
                val value = if (isHold) {
                    if (logic.lastUpdates.getOrNull(slot)?.stretchAligned == true) tr("Holding", if (onFloor) "در حال نگه‌داشتن" else "در حال کشش") else tr("Adjust", "تنظیم فرم")
                } else {
                    tr("${logic.stepReps[slot]} reps", "${AppLocale.num(logic.stepReps[slot])} تکرار")
                }
                PlayerLine(GroupCoaching.tagWithPlace(slot, places[slot]), value, Palette.player(slot), highlighted = attention?.slot == slot)
            },
        )

        val update = logic.lastUpdates.getOrNull(primary) ?: logic.lastUpdates.firstOrNull { it != null }
        val aligned = !isRest && logic.lastUpdates.any { it?.stretchAligned == true }
        val groupCue = GroupCoaching.panelCue(
            participants = participants,
            poses = lastPoses,
            attention = attention,
            defaultCue = ex.cue,
            slotCue = { slot -> logic.lastUpdates.getOrNull(slot)?.cue },
            slotAligned = { slot -> logic.lastUpdates.getOrNull(slot)?.stretchAligned == true },
            slotHasFault = { slot -> logic.formCoach.readout(slot)?.wrong?.isNotEmpty() == true },
        )
        val coached = plan
        val coachedFrame = coached?.frameAt(planMs)
        val caption = coached?.takeIf { voice.captions && (hand || !isRest) }?.captionAt(planMs)?.spoken(AppLocale.current)?.text
        val handPulse = ambientClockMs / figurePulseMs * (2f * PI.toFloat())
        if (hand && coached != null && coachedFrame != null) {
            hud.drawHandCoach(
                canvas,
                HandCard(
                    stage = if (isRest) tr("Watch first", "اول نگاه کن") else tr("Follow along", "همراه شو"),
                    stageColor = if (isRest) Studio.CALM else Studio.ACCENT,
                    ringValue = "${logic.stageSecondsLeft}",
                    ringFraction = 1f - logic.stageProgress,
                    title = ex.title,
                    steps = coached.demo.steps.map { it.name },
                    step = coachedFrame.step,
                    caption = if (voice.captions) caption ?: ex.cue else null,
                    nextLabel = if (logic.nextStep != null) tr("Next", "بعدی") else tr("Final exercise", "حرکت آخر"),
                    next = logic.nextStep?.exercise?.title,
                    // The voice gives feedback; only a missing count needs its reason in writing.
                    live = update?.cue?.takeIf { !isRest && it != ex.cue && (voice.captions || !countsReps(ex)) },
                    liveColor = if (aligned) Studio.GOOD else Studio.WARN,
                ),
            ) { c, l, t, r, b -> handStage.draw(c, coached.demo, coachedFrame, l, t, r, b, handPulse) }
            fx.draw(canvas)
            return
        }
        val breath = computeBreathState(logic.stageElapsedMs, breathMs)
        val moving = if (isRest || coached != null) null else ex.demoAt(logic.stageElapsedMs, handHoldMs)
        val muscles = if (breathing) null else moving?.muscles ?: ExerciseMusclesLibrary.forDesk(ex)
        val pulsePhase = handPulse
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
            cue = caption ?: if (isRest) ex.cue else groupCue.text,
            cueColor = if (caption != null || isRest) Studio.TEXT else groupCue.color,
            nextLabel = if (logic.nextStep != null) tr("Next", "بعدی") else tr("Final exercise", "حرکت آخر"),
            next = logic.nextStep?.exercise?.demoAt(logic.stageElapsedMs, handHoldMs),
            previewPhase = pulsePhase,
            step = if (coached != null && coachedFrame != null && !breathing) {
                CoachStep(coachedFrame.step + 1, coached.demo.steps.size, coached.demo.steps[coachedFrame.step].name)
            } else ex.steps?.takeIf { !breathing }?.let { steps ->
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
        val hands: ((Canvas, Float, Float, Float, Float) -> Unit)? =
            if (coached == null || coachedFrame == null || focus == null) null
            else { c, l, t, r, b -> handStage.draw(c, coached.demo, coachedFrame, l, t, r, b, pulsePhase) }
        val figure = { c: Canvas, cx: Float, cy: Float, scale: Float ->
            if (breathing) {
                paint.color = ColorUtils.setAlphaComponent(Studio.CALM, (24 + breath.level * 40).toInt())
                c.drawCircle(cx, cy - scale * 0.6f, scale * (0.9f + breath.level * 0.5f), paint)
                WorkoutGuides.BREATHE_EXHALE.drawBlend(c, shapes, WorkoutGuides.BREATHE_INHALE, breath.level, cx, cy, scale, Studio.FIGURE, status = status, pulsePhase = pulsePhase, muscles = muscles)
            } else if (focus != null) {
                // Keep exact solved 2D->3D trajectory for hand-contact close-ups so fingers touch with millimeter precision.
                guide.draw(c, shapes, cx, cy, scale, Studio.FIGURE, status = status, pulsePhase = pulsePhase, muscles = muscles)
            } else {
                (moving ?: ex.opening()).draw(c, shapes, cx, cy, scale, pulsePhase, status)
            }
        }
        // The hand coach shows its own words with its own hands.
        if (coached != null) hud.drawCoach(canvas, card, closeUp, hands, figure)
        else coachStage.draw(canvas, card, voice, ex.moveKey, pulsePhase, moving = moving, closeUp = closeUp, hands = hands, own = figure)
        fx.draw(canvas)
    }

    override fun drawForeground(canvas: Canvas) {
        if (hand || !hasStarted || logic.isComplete || logic.stage != DeskReliefStage.WORK) return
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

    /**
     * A move counted on the fingers cannot be counted with finger tracking off; its live cue says so. One too small for
     * the camera is never counted.
     */
    private fun countsReps(exercise: DeskExercise) =
        exercise.trackingKind != DeskTrackingKind.FOLLOW && (fingersTracked || !exercise.trackingKind.readsFingers)

    /** What held time is called: a quad set is a hold, not a stretch. */
    private val holdLabel: String get() = if (onFloor && program != ReliefProgram.STRETCH && program != ReliefProgram.ADVANCED_YOGA) tr("Hold time", "زمان نگه‌داشتن") else tr("Flow time", "زمان حرکت")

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
            facts = when (program) {
                ReliefProgram.KNEE -> tr(
                    "$durationMinutes min · ${logic.totalSteps} exercises · On a mat on the floor",
                    "${AppLocale.num(durationMinutes)} دقیقه · ${AppLocale.num(logic.totalSteps)} حرکت · روی زیرانداز روی زمین",
                )
                ReliefProgram.DESK -> tr(
                    "$durationMinutes min · ${logic.totalSteps} exercises · For long hours at a desk",
                    "${AppLocale.num(durationMinutes)} دقیقه · ${AppLocale.num(logic.totalSteps)} حرکت · برای ساعت‌های طولانی پشت میز",
                )
                ReliefProgram.HAND -> tr(
                    "$durationMinutes min · Seated, at a table or with your lap free",
                    "${AppLocale.num(durationMinutes)} دقیقه · نشسته، پشت میز یا روی صندلی",
                )
                ReliefProgram.BARBER -> tr(
                    "$durationMinutes min · Seated, with room to reach forward",
                    "${AppLocale.num(durationMinutes)} دقیقه · نشسته، با جای باز جلوی دست‌ها",
                )
                ReliefProgram.NECK -> careFacts(tr("A mat and a foam roller", "زیرانداز و غلتک فومی"))
                ReliefProgram.DISC -> careFacts(
                    when (schedule.first().exercise) {
                        DeskExercise.CHAIR_RELEASE -> tr("A mat, a pillow and two sturdy chairs", "زیرانداز، بالش و دو صندلی محکم")
                        DeskExercise.BAR_HANG -> tr("A mat, a pillow and a pull-up bar", "زیرانداز، بالش و میله‌ی بارفیکس")
                        else -> tr("A mat, two pillows and a bed", "زیرانداز، دو بالش و تخت")
                    },
                )
                ReliefProgram.VEINS -> careFacts(tr("A chair, a mat and a free wall", "صندلی، زیرانداز و یک دیوار خالی"))
                ReliefProgram.STRETCH -> careFacts(tr("A mat", "زیرانداز"))
                ReliefProgram.ADVANCED_YOGA -> careFacts(tr("A yoga mat · Advanced", "زیرانداز یوگا · پیشرفته"))
            },
            sections = if (hand) schedule.map { it.exercise.title to it.exercise.phase.accentColor } else phases.map { it.title to it.accentColor },
            instruction = when (program) {
                ReliefProgram.KNEE -> tr("Sit on a mat side-on to the camera, legs out straight, with your whole body in view", "روی زیرانداز به پهلو نسبت به دوربین بنشین و پاها را صاف دراز کن تا تمام بدنت دیده شود")
                ReliefProgram.DESK -> tr("Stand facing the camera with your whole body in view", "رو به دوربین بایستید تا تمام بدنتان دیده شود")
                ReliefProgram.HAND, ReliefProgram.BARBER -> tr("Sit facing the camera with your head, shoulders and hands in view", "رو به دوربین بنشین تا سر، شانه‌ها و دست‌هایت دیده شود")
                ReliefProgram.NECK -> tr("Sit on the mat facing the camera, with your whole body in view", "روی زیرانداز رو به دوربین بنشین تا تمام بدنت دیده شود")
                ReliefProgram.DISC -> tr("Stand where the camera sees your whole body, with room to lie side-on", "جایی بایست که دوربین تمام بدنت را ببیند و بتوانی از پهلو دراز بکشی")
                ReliefProgram.VEINS -> tr("Sit on the chair side-on to the camera, with your whole body in view", "روی صندلی پهلو به دوربین بنشین تا تمام بدنت دیده شود")
                ReliefProgram.STRETCH -> tr("Sit on a mat side-on to the camera, with your whole body in view", "روی زیرانداز پهلو به دوربین بنشین تا تمام بدنت دیده شود")
                ReliefProgram.ADVANCED_YOGA -> tr("Place a mat side-on to the camera with room to stand and reach overhead", "زیرانداز را پهلو به دوربین بگذار تا در حالت ایستاده و خوابیده تمام بدنت دیده شود")
            },
        )
    }

    private fun careFacts(needs: String) = tr("$durationMinutes min · $needs", "${AppLocale.num(durationMinutes)} دقیقه · $needs")

    private fun drawCountdown(canvas: Canvas) {
        val left = voice.countdownLeftMs
        val num = ceil(left / 1000.0).toInt().coerceAtLeast(1)
        val frac = ((left % 1000L).let { if (it == 0L) 1000L else it }) / 1000f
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
                HudMetric(
                    if (schedule.any { countsReps(it.exercise) && !it.exercise.trackingKind.holds }) "$totalReps" else "—",
                    if (program == ReliefProgram.DESK) tr("Mobility reps", "تکرارها") else tr("Reps", "تکرارها"),
                ),
                HudMetric(tr("${totalHold}s", "${AppLocale.num(totalHold)} ث"), holdLabel),
            ),
            note = when (program) {
                ReliefProgram.HAND -> tr(
                    "Do this once a day. Stop any move that hurts, and see a doctor or hand therapist if pain or stiffness stays.",
                    "روزی یک بار انجامش بده. هر حرکتی که درد داشت متوقف کن و اگر درد یا خشکی ماند، به پزشک یا درمانگر دست مراجعه کن.",
                )
                ReliefProgram.BARBER -> tr(
                    "Do this at least once a day, and again on a busy day. Stop any move that hurts, and see a doctor or hand therapist if pain or numbness stays.",
                    "دست‌کم روزی یک بار انجامش بده و در روز شلوغ یک بار دیگر هم. هر حرکتی که درد داشت متوقف کن و اگر درد یا بی‌حسی ماند، به پزشک یا درمانگر دست مراجعه کن.",
                )
                ReliefProgram.KNEE -> tr(
                    "Do this routine most days. Stop any move that makes your knee pain sharper, and see a physical therapist if pain persists.",
                    "این تمرین را بیشتر روزها انجام دهید. هر حرکتی که درد زانو را تیزتر کرد متوقف کنید و اگر درد ادامه داشت به فیزیوتراپ مراجعه کنید.",
                )
                ReliefProgram.NECK -> tr(
                    "Do this every other day. Stop if pain or tingling travels further down your arm, and see a doctor if your arm or hand gets weak.",
                    "یک روز در میان انجامش بده. اگر درد یا گزگز بیشتر به طرف دست رفت متوقف کن و اگر بازو یا دستت ضعیف شد به پزشک مراجعه کن.",
                )
                ReliefProgram.DISC -> tr(
                    "Pain that moves out of the leg and into the back is a good sign. If it travels further down the leg, stop and see a physical therapist.",
                    "اگر درد از پا به طرف کمر جمع شود نشانه‌ی خوبی است. اگر بیشتر به طرف پا رفت، متوقف کن و به فیزیوتراپ مراجعه کن.",
                )
                ReliefProgram.VEINS -> tr(
                    "Do this every day. Exercise eases heavy legs but does not remove large veins: see a doctor for those, or if one leg suddenly swells or hurts.",
                    "هر روز انجامش بده. ورزش سنگینی پا را کم می‌کند ولی رگ‌های بزرگ را از بین نمی‌برد: برای آن‌ها، یا اگر یک پا ناگهان ورم کرد یا درد گرفت، به پزشک مراجعه کن.",
                )
                ReliefProgram.STRETCH -> tr(
                    "Do this most days: a stiff body loosens over weeks, not in one session. Stretch to a gentle pull, never into pain.",
                    "بیشتر روزها انجامش بده: بدن خشک در چند هفته نرم می‌شود، نه یک جلسه. تا جایی بکش که کشش ملایم حس کنی، نه درد.",
                )
                ReliefProgram.ADVANCED_YOGA -> tr(
                    "Strong practice. Take a slow breath in stillness and come back whenever you want a focused flow.",
                    "تمرین فوق‌العاده‌ای بود. یک نفس عمیق در سکون بکش و هر زمان که یک فلو متمرکز خواستی دوباره برگرد.",
                )
                ReliefProgram.DESK -> tr(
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

    private companion object {
        /** How long the picture takes to move aside for the wide panel. */
        const val ASIDE_MS = 700f

        /** A line this late no longer matches what the hands are doing. */
        const val LATE_LINE_MS = 600L

        /** The air left before the coach's next line. */
        const val RESPONSE_GAP_MS = 400L
    }
}
