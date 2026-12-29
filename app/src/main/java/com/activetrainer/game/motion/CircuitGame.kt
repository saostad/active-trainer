package com.activetrainer.game.motion

import android.graphics.Canvas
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
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.min

internal enum class CircuitStage { REST, WORK, COMPLETE }

internal sealed interface CircuitEvent {
    data object ENTER_WORK : CircuitEvent
    data class ENTER_REST(val rest: CircuitRest) : CircuitEvent
    data class REP_SCORED(val slot: Int, val stepReps: Int, val totalReps: Int) : CircuitEvent
    data object SESSION_COMPLETE : CircuitEvent
}

/** Runs a circuit session's clock and scoring for every person in view: rests, moves, reps and timed work. */
internal class CircuitLogic(
    private val schedule: List<CircuitStep>,
    private val tolerance: Float,
    playerCount: Int,
    form: FormCheckConfig = FormCheckConfig.from(AppSettings()),
) {
    var stepIndex = 0
        private set
    var stage = if (schedule.first().restMs == 0L) CircuitStage.WORK else CircuitStage.REST
        private set
    var stageElapsedMs = 0L
        private set
    private val totalDurationMs = schedule.sumOf { it.totalMs }
    var elapsedMs = 0L
        private set

    /** While a mistake is being put right the move goes on but its clock stands still, so no time to do it right is lost. */
    var clockWaits = false
    private var waitedMs = 0L

    private val size = playerCount.coerceAtLeast(1)
    val totalReps = IntArray(size)
    val stepReps = IntArray(size)

    /** Seconds held in position, or kept moving in a timed move. */
    val activeSeconds = IntArray(size)
    private val activeMs = LongArray(size)
    private val activeMsBefore = LongArray(size)
    private val log = StepLog(size)

    private val detectors = Array(size) { CircuitDetector(schedule.first().move, form.squatDepth, form.mirrored) }
    val formCoach = SessionFormCoach(playerCount, form).apply { startMove(schedule.first().move) }
    val lastUpdates = arrayOfNulls<TrackUpdate>(size)
    private val events = mutableListOf<CircuitEvent>()

    val currentStep: CircuitStep get() = schedule[stepIndex.coerceIn(0, schedule.lastIndex)]
    /** The step after the one on the card, which during a rest is already the coming one: a rest belongs to the step it precedes. */
    val nextStep: CircuitStep? get() = schedule.getOrNull(stepIndex + 1)
    val totalSteps: Int get() = schedule.size
    val isComplete: Boolean get() = stage == CircuitStage.COMPLETE

    val remainingSessionSeconds: Int
        get() = ceil(((totalDurationMs - elapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()

    private val stageDurationMs: Long get() = if (stage == CircuitStage.REST) currentStep.restMs else currentStep.workMs + waitedMs
    val stageLeftMs: Long get() = stageDurationMs - stageElapsedMs

    val stageSecondsLeft: Int
        get() = ceil(((stageDurationMs - stageElapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()

    val stageProgress: Float
        get() = (stageElapsedMs.toFloat() / stageDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)

    val sessionProgress: Float
        get() = if (totalDurationMs <= 0L) 1f else (elapsedMs.toFloat() / totalDurationMs).coerceIn(0f, 1f)

    fun consumeEvents(): List<CircuitEvent> = events.toList().also { events.clear() }

    internal fun jumpTo(targetStepIndex: Int, targetStage: CircuitStage) {
        stepIndex = targetStepIndex.coerceIn(0, schedule.lastIndex)
        stage = if (targetStage == CircuitStage.REST && currentStep.restMs <= 0L) CircuitStage.WORK else targetStage
        stageElapsedMs = 0L
        elapsedMs = schedule.take(stepIndex).sumOf { it.totalMs } + if (stage == CircuitStage.WORK) currentStep.restMs else 0L
        startStep()
        events.clear()
    }

    private fun result(slot: Int) = StepLog.Result(
        stepReps[slot], ((activeMs[slot] - activeMsBefore[slot]) / 1000L).toInt(), formCoach.stepGoodReps[slot], formCoach.stepJudgedReps[slot],
    )

    /** What [slot] did in each move so far. */
    fun entries(slot: Int): List<ExerciseLogEntry> =
        log.entries(slot, currentStep.move.moveKey, stageElapsedMs, if (stage == CircuitStage.WORK) result(slot) else null)

    private fun startStep() {
        waitedMs = 0L
        stepReps.fill(0)
        activeMs.copyInto(activeMsBefore)
        detectors.forEach { it.reset(currentStep.move) }
        formCoach.startMove(currentStep.move)
        lastUpdates.fill(null)
    }

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>) {
        if (stage == CircuitStage.COMPLETE || dtMs <= 0L) return

        var remainingDt = dtMs
        while (remainingDt > 0L && stage != CircuitStage.COMPLETE) {
            val chunk = remainingDt.coerceAtMost((stageDurationMs - stageElapsedMs).coerceAtLeast(1L))
            remainingDt -= chunk
            stageElapsedMs += chunk
            val working = stage == CircuitStage.WORK
            if (working && clockWaits) waitedMs += chunk else elapsedMs += chunk

            for (slot in totalReps.indices) {
                val raw = detectors[slot].update(chunk, poses[slot], tolerance)
                val update = formCoach.coach(slot, poses[slot], raw, chunk, working)
                lastUpdates[slot] = update
                if (!working) continue
                if (update.repAdded) {
                    stepReps[slot]++
                    totalReps[slot]++
                    events += CircuitEvent.REP_SCORED(slot, stepReps[slot], totalReps[slot])
                }
                if (update.stretchAligned) {
                    activeMs[slot] += chunk
                    activeSeconds[slot] = (activeMs[slot] / 1000L).toInt()
                }
            }

            if (stageElapsedMs < stageDurationMs) continue
            if (working) log.finish(currentStep.move.moveKey, currentStep.workMs + waitedMs, ::result)
            if (stage == CircuitStage.REST) {
                stage = CircuitStage.WORK
                stageElapsedMs = 0L
                startStep()
                events += CircuitEvent.ENTER_WORK
            } else if (stepIndex + 1 >= schedule.size) {
                stage = CircuitStage.COMPLETE
                stageElapsedMs = 0L
                events += CircuitEvent.SESSION_COMPLETE
            } else {
                stepIndex++
                stageElapsedMs = 0L
                startStep()
                if (currentStep.restMs > 0L) {
                    stage = CircuitStage.REST
                    events += CircuitEvent.ENTER_REST(currentStep.rest)
                } else {
                    stage = CircuitStage.WORK
                    events += CircuitEvent.ENTER_WORK
                }
            }
        }
    }
}

/** A follow-along circuit session: Full-Body Burn, Low-Impact Cardio, Heart Health Cardio or Back Pain Core. */
internal class CircuitGame(
    settings: AppSettings,
    private val sound: SoundFx,
    private val progressRepo: GameProgressRepository? = null,
    memory: CoachMemory = CoachMemory.Session(),
    private val program: CircuitProgram,
    private val single: CircuitMove? = null,
) : Game {
    override val kind = when (program) {
        CircuitProgram.FULL_BODY_BURN -> GameKind.FULL_BODY_BURN
        CircuitProgram.LOW_IMPACT_CARDIO -> GameKind.LOW_IMPACT_CARDIO
        CircuitProgram.BACK_CORE -> GameKind.BACK_CORE
        CircuitProgram.HEART_HEALTH -> GameKind.HEART_HEALTH
    }

    private val planned = if (single == null) CircuitPlanner.build(program, settings) else {
        val step = CircuitPlanner.build(program, settings).find { it.move == single }
        listOf(CircuitStep(0, single, step?.workMs ?: settings.workoutWorkSeconds * 1000L, CircuitRest.NONE, 0L,
            CircuitSection("Practice", "تمرین", Studio.ACCENT, kind.musicMood)))
    }
    private val voice = SessionVoice(
        steps = planned.map { step ->
            SpokenStep(
                move = step.move.moveKey,
                restMs = step.restMs,
                workMs = step.workMs,
                opener = when (step.rest) {
                    CircuitRest.MARCH -> VoiceCue.REST_MARCH
                    CircuitRest.WATER_BREAK -> VoiceCue.REST_WATER
                    CircuitRest.GET_READY -> if (program == CircuitProgram.BACK_CORE) VoiceCue.REST_BREATHE else VoiceCue.WORKOUT_REST
                    CircuitRest.NONE -> null
                },
                openerNeeded = step.rest == CircuitRest.WATER_BREAK || step.rest == CircuitRest.MARCH,
                onFloor = step.move.onFloor || step.move.sideOn,
            )
        },
        style = when (program) {
            CircuitProgram.BACK_CORE -> CoachStyle.BACK
            CircuitProgram.HEART_HEALTH -> CoachStyle.HEART
            CircuitProgram.FULL_BODY_BURN, CircuitProgram.LOW_IMPACT_CARDIO -> CoachStyle.WORKOUT
        },
        config = SpokenCoachConfig.from(settings),
        memory = memory,
        out = SoundCoachOutput(sound),
        countdownSeconds = settings.countdownSeconds,
    )
    private val schedule = planned.mapIndexed { i, step ->
        val pauseMs = voice.scripts[i].pauseMs
        step.copy(restMs = pauseMs, rest = if (step.rest == CircuitRest.NONE && pauseMs > 0L) CircuitRest.GET_READY else step.rest)
    }
    private val durationMinutes = wholeMinutes(schedule.sumOf { it.totalMs })
    private val logic = CircuitLogic(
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
    private val figurePulseMs = settings.figurePulseMs.toFloat()
    private var ambientClockMs = 0L

    private val fx = GameEffects()
    private val shapes = PartyCanvas()
    private val coachStage = CoachStage(hud, shapes)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Debug only: draws every demo pose (or muscle map) on a page of a grid instead of the session, to check them by eye. */
    internal var galleryPage: Int? = null
    internal var galleryGroup: String = "circuit"

    /** Debug only: poses across each gallery page; one or two fill the screen to inspect a pose up close. */
    internal var galleryColumns: Int = 4

    private val frame: KeyFrame get() = KeyCycle.at(logic.currentStep.move, logic.stageElapsedMs)

    /** Nobody has joined yet. */
    internal val waitingForPlayer: Boolean get() = voice.waiting

    /**
     * The demonstration: the move cycling through its keys; in a rest, the next move's starting position, a march on
     * the spot, or breathing through a water break.
     */
    internal val activeGuide: PoseGuide
        get() {
            val step = logic.currentStep
            if (logic.stage != CircuitStage.REST) return KeyCycle.guide(step.move, frame)
            return when (step.rest) {
                CircuitRest.MARCH -> KeyCycle.guide(CircuitMove.MARCH, KeyCycle.at(CircuitMove.MARCH, logic.stageElapsedMs))
                CircuitRest.WATER_BREAK -> {
                    val breath = computeBreathState(logic.stageElapsedMs, breathMs)
                    WorkoutGuides.BREATHE_EXHALE.lerp(WorkoutGuides.BREATHE_INHALE, breath.level)
                }
                CircuitRest.GET_READY, CircuitRest.NONE -> step.move.keys.first().guide
            }
        }

    internal fun debugJumpTo(moveName: String?, restStage: Boolean) {
        voice.begin()
        val stepNumber = moveName?.toIntOrNull()
        val targetIdx = if (moveName == null) {
            if (restStage && schedule.size > 1) 1 else 0
        } else if (stepNumber != null) {
            // A number is a step index; a negative one counts back from the last step.
            (if (stepNumber < 0) schedule.size + stepNumber else stepNumber).coerceIn(0, schedule.lastIndex)
        } else {
            schedule.indexOfFirst { it.move.name.equals(moveName, ignoreCase = true) }.takeIf { it >= 0 } ?: 0
        }
        val targetStage = if (restStage && schedule[targetIdx].restMs > 0L) CircuitStage.REST else CircuitStage.WORK
        logic.jumpTo(targetIdx, targetStage)
    }

    override val roundFinished: Boolean get() = logic.isComplete
    override val musicActive: Boolean get() = hasStarted && !roundFinished
    override val handsMeet: Boolean get() = logic.currentStep.move.keys.any { it.guide.handsMeet }
    override val panel: RectF? get() = hud.panel.takeIf { hasStarted && !roundFinished }
    override val addressedSlot: Int? get() = voice.attention?.slot
    override val checkingForm: Boolean get() = hasStarted && !logic.isComplete && logic.stage == CircuitStage.WORK && galleryPage == null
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
    override val currentMusicMood: MusicMood? get() = if (musicActive) logic.currentStep.section.mood else null

    override fun animateResults(dtMs: Long) {
        fx.update(dtMs)
    }

    override fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings) {
        fx.update(dtMs)
        ambientClockMs += dtMs
        if (logic.isComplete || galleryPage != null) return
        players.forEach { if (it.slot in logic.totalReps.indices) participants.add(it.slot) }

        val move = logic.currentStep.move
        val poses = if (transform == null) emptyMap() else buildMap {
            players.forEach { p ->
                if (p.slot in 0 until settings.maxPlayers) p.circuitPose(move, transform, settings.landmarkVisibility)?.let { put(p.slot, it) }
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
                is CircuitEvent.REP_SCORED -> {
                    if (settings.soundOn) sound.play(if (ev.stepReps % 5 == 0) SoundFx.Sfx.COMBO_UP else SoundFx.Sfx.COLLECT)
                    fx.burst(hud.primaryMetricX, hud.primaryMetricY, ParticleStyle.RING, 1, Studio.ACCENT, size = 18f, lifeMs = 520L)
                }
                CircuitEvent.ENTER_WORK -> if (settings.soundOn) sound.play(SoundFx.Sfx.GO)
                is CircuitEvent.ENTER_REST -> if (settings.soundOn) sound.play(SoundFx.Sfx.UNLOCK)
                CircuitEvent.SESSION_COMPLETE -> {
                    val bestReps = logic.totalReps.maxOrNull() ?: 0
                    val bestActive = logic.activeSeconds.maxOrNull() ?: 0
                    val target = (schedule.size * 2).coerceAtLeast(8)
                    progressRepo?.recordRound(kind, bestReps + bestActive / 2, target = target, won = true, bestStreak = bestReps)
                    if (settings.soundOn) sound.play(SoundFx.Sfx.STAR_AWARD)
                    voice.finish(closingLine)
                }
            }
        }
    }

    override val closingLine: VoiceClip = when (program) {
        CircuitProgram.BACK_CORE -> VoiceCue.DONE_BACK
        CircuitProgram.HEART_HEALTH -> VoiceCue.DONE_HEART
        CircuitProgram.FULL_BODY_BURN, CircuitProgram.LOW_IMPACT_CARDIO -> VoiceCue.WORKOUT_COMPLETE
    }

    override fun waitForPerson(dtMs: Long, settings: AppSettings) {
        voice.configure(settings)
        voice.waitForPerson(dtMs)
    }

    override fun resumed(clip: VoiceClip) = voice.resumed(clip)

    override fun exerciseLogs(): List<ExerciseLogEntry> = logic.entries(participants.firstOrNull() ?: 0)

    private fun voiceFrame(poses: Map<Int, MotionPose>): VoiceFrame {
        val step = logic.currentStep
        val working = logic.stage == CircuitStage.WORK
        val holds = step.move.count == CircuitCount.HOLD
        val breathes = if (working) holds else step.rest == CircuitRest.WATER_BREAK || program == CircuitProgram.BACK_CORE
        return VoiceFrame(
            step = step.index,
            working = working,
            stageMs = logic.stageElapsedMs,
            leftMs = logic.stageLeftMs,
            inhaling = if (breathes) computeBreathState(logic.stageElapsedMs, breathMs).inhaling else null,
            people = participants.filter { it in poses }.map {
                logic.formCoach.personForm(it, logic.lastUpdates[it], logic.stepReps[it], holds, ownMistake = holds && step.move.onFloor)
            },
            seen = poses.isNotEmpty(),
        )
    }

    override fun summary(): GameSummary {
        val phaseLabel = when {
            voice.waiting -> "Waiting for player"
            !hasStarted -> "Get ready"
            logic.isComplete -> tr("${kind.title} Complete", "${kind.title} کامل شد")
            else -> tr("$durationMinutes min ${kind.title}", "${kind.title} ${AppLocale.num(durationMinutes)} دقیقه‌ای")
        }
        return GameSummary(
            phase = phaseLabel,
            secondsLeft = logic.remainingSessionSeconds,
            scores = logic.totalReps.toList(),
            statusBadge = logic.currentStep.section.title,
        )
    }

    override fun draw(canvas: Canvas) {
        galleryPage?.let {
            drawGallery(canvas, it)
            return
        }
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
        val move = step.move
        val isRest = logic.stage == CircuitStage.REST
        val primary = participants.firstOrNull() ?: 0
        val timed = move.count != CircuitCount.REPS
        hud.drawHeader(
            canvas,
            session = kind.title,
            step = tr(
                "Exercise ${step.index + 1} of ${logic.totalSteps} · ${step.section.title}",
                "حرکت ${AppLocale.num(step.index + 1)} از ${AppLocale.num(logic.totalSteps)} · ${step.section.title}",
            ),
            clock = SessionHud.clock(logic.remainingSessionSeconds),
            clockLabel = tr("Remaining", "باقی‌مانده"),
            metrics = listOf(
                if (timed) {
                    HudMetric(tr("${logic.activeSeconds[primary]}s", "${AppLocale.num(logic.activeSeconds[primary])} ث"), activeLabel(move))
                } else {
                    HudMetric("${logic.stepReps[primary]}", tr("Reps", "تکرار"))
                },
                if (!isRest && logic.formCoach.checksReps) goodFormMetric(primary)
                else HudMetric("${logic.totalReps.sum()}", tr("Total reps", "کل تکرارها")),
            ),
            segments = sectionWeights,
            progress = logic.sessionProgress,
        )
        val places = GroupCoaching.placesOf(lastPoses)
        val attention = if (isRest) null else voice.attention
        hud.drawPlayers(
            canvas,
            participants.map { slot ->
                val value = if (timed) {
                    if (logic.lastUpdates.getOrNull(slot)?.stretchAligned == true) tr("On track", "درست") else tr("Adjust", "تنظیم فرم")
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
            defaultCue = move.cue,
            slotCue = { slot -> logic.lastUpdates.getOrNull(slot)?.cue },
            slotAligned = { slot -> logic.lastUpdates.getOrNull(slot)?.stretchAligned == true },
            slotHasFault = { slot -> logic.formCoach.readout(slot)?.wrong?.isNotEmpty() == true },
        )
        val breath = computeBreathState(logic.stageElapsedMs, breathMs)
        val shown = frame.shownKey
        val waterBreak = isRest && step.rest == CircuitRest.WATER_BREAK
        val moving = if (isRest) null else move.demoAt(logic.stageElapsedMs)
        val figure = when {
            waterBreak -> null
            isRest && step.rest == CircuitRest.MARCH -> CircuitMove.MARCH.demoAt(logic.stageElapsedMs)
            else -> moving ?: move.opening()
        }
        val pulsePhase = ambientClockMs / figurePulseMs * (2f * PI.toFloat())
        val card = CoachCard(
            stage = when {
                !isRest && move.count == CircuitCount.HOLD -> tr("Hold", "نگه دار")
                !isRest -> tr("Work", "تمرین")
                step.rest == CircuitRest.MARCH -> tr("March · Up next", "رژه · حرکت بعدی")
                step.rest == CircuitRest.WATER_BREAK -> tr("Water break · Up next", "استراحت آب · حرکت بعدی")
                else -> tr("Rest · Up next", "استراحت · حرکت بعدی")
            },
            stageColor = when {
                isRest -> Studio.CALM
                aligned -> Studio.GOOD
                else -> Studio.ACCENT
            },
            ringValue = "${logic.stageSecondsLeft}",
            ringFraction = 1f - logic.stageProgress,
            title = move.title,
            subtitle = null,
            hint = if (!isRest) {
                null
            } else {
                when (step.rest) {
                    CircuitRest.MARCH -> tr("Keep marching on the spot", "درجا رژه برو")
                    CircuitRest.WATER_BREAK -> if (breath.inhaling) tr("Have some water, breathe in", "کمی آب بنوش، دم") else tr("Breathe out slowly", "بازدم آرام")
                    else -> tr("Get into position", "در وضعیت حرکت بعدی قرار بگیر")
                }
            },
            cue = if (isRest) move.cue else groupCue.text,
            cueColor = if (isRest) Studio.TEXT else groupCue.color,
            nextLabel = if (logic.nextStep != null) tr("Next", "بعدی") else tr("Final exercise", "حرکت آخر"),
            next = logic.nextStep?.move?.demoAt(logic.stageElapsedMs),
            previewPhase = pulsePhase,
            badge = if (move.sideOn) tr("Side-on", "از پهلو") else null,
            step = when {
                !isRest -> CoachStep(move.keys[shown].caption + 1, move.stepCount, move.caption(move.keys[shown].caption))
                step.rest == CircuitRest.GET_READY -> CoachStep(1, move.stepCount, move.caption(move.keys.first().caption))
                else -> null
            },
            muscles = figure?.muscles,
            musclePulse = 0.5f + 0.5f * kotlin.math.sin(pulsePhase),
        )
        val status = if (!isRest && move.count == CircuitCount.HOLD) {
            logic.lastUpdates.firstOrNull { it?.stretchStatus != null }?.stretchStatus?.with(logic.formCoach.readout(primary)?.report)
        } else {
            null
        }
        coachStage.draw(canvas, card, voice, move.moveKey, pulsePhase, moving = moving) { c, cx, cy, scale ->
            when {
                moving != null -> moving.draw(c, shapes, cx, cy, scale, pulsePhase, status)
                figure == null -> {
                    paint.color = ColorUtils.setAlphaComponent(Studio.CALM, (24 + breath.level * 40).toInt())
                    c.drawCircle(cx, cy - scale * 0.6f, scale * (0.9f + breath.level * 0.5f), paint)
                    WorkoutGuides.BREATHE_EXHALE.drawBlend(c, shapes, WorkoutGuides.BREATHE_INHALE, breath.level, cx, cy, scale, Studio.FIGURE, pulsePhase = pulsePhase)
                }
                else -> figure.draw(c, shapes, cx, cy, scale, pulsePhase)
            }
        }
        fx.draw(canvas)
    }

    override fun drawForeground(canvas: Canvas) {
        if (!hasStarted || logic.isComplete || logic.stage != CircuitStage.WORK || galleryPage != null) return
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

    private fun activeLabel(move: CircuitMove): String =
        if (move.count == CircuitCount.HOLD) tr("Hold time", "زمان نگه‌داشتن") else tr("Active time", "زمان فعال")

    /** Good-form reps out of judged reps in this move, e.g. "7/9". */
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

    private fun goodFormTile(): HudMetric? = logic.formCoach.goodFormShare?.let { share ->
        val percent = (share * 100f).toInt()
        HudMetric(tr("$percent%", "${AppLocale.num(percent)}٪"), tr("Good-form reps", "تکرار با فرم درست"))
    }

    /** Each section's length, in order, for the header's segmented progress bar. */
    private val sectionWeights: List<Float> = sections().map { section -> schedule.filter { it.section == section }.sumOf { it.totalMs }.toFloat() }

    private fun sections(): List<CircuitSection> = schedule.map { it.section }.distinct()

    /** The parts of the session for the start screen; the low-impact circuits share one line. */
    private fun waitingSections(): List<Pair<String, Int>> {
        val all = sections()
        if (program != CircuitProgram.LOW_IMPACT_CARDIO) return all.map { it.title to it.accentColor }
        val circuits = all.filter { it.circuit }
        val count = circuits.size
        val label = if (count == 1) circuits.first().title else tr("Circuits 1–$count", "مدارهای ۱ تا ${AppLocale.num(count)}")
        val out = mutableListOf<Pair<String, Int>>()
        var circuitsAdded = false
        for (s in all) {
            if (s in circuits) {
                if (!circuitsAdded) out += label to s.accentColor
                circuitsAdded = true
            } else {
                out += s.title to s.accentColor
            }
        }
        return out
    }

    private fun drawWaiting(canvas: Canvas) {
        val exercises = logic.totalSteps
        val (where, instruction) = when (program) {
            CircuitProgram.FULL_BODY_BURN -> tr("Room to jump and lie down", "جای کافی برای پرش و دراز کشیدن") to tr(
                "Stand facing the camera with your whole body in view",
                "رو به دوربین بایست تا تمام بدنت دیده شود",
            )
            CircuitProgram.LOW_IMPACT_CARDIO, CircuitProgram.HEART_HEALTH -> tr("Standing, no jumping", "ایستاده، بدون پرش") to tr(
                "Stand facing the camera with your whole body in view",
                "رو به دوربین بایست تا تمام بدنت دیده شود",
            )
            CircuitProgram.BACK_CORE -> tr("On a mat on the floor", "روی زیرانداز روی زمین") to tr(
                "Mat side-on to the camera, whole body in view",
                "زیرانداز پهلو به دوربین، تمام بدن در کادر",
            )
        }
        hud.drawWaiting(
            canvas,
            eyebrow = tr("Guided session", "جلسه راهنما"),
            title = kind.title,
            facts = tr(
                "$durationMinutes min · $exercises exercises · $where",
                "${AppLocale.num(durationMinutes)} دقیقه · ${AppLocale.num(exercises)} حرکت · $where",
            ),
            sections = waitingSections(),
            instruction = instruction,
        )
    }

    private fun drawCountdown(canvas: Canvas) {
        val left = voice.countdownLeftMs
        val num = ceil(left / 1000.0).toInt().coerceAtLeast(1)
        val frac = ((left % 1000L).let { if (it == 0L) 1000L else it }) / 1000f
        hud.drawCountdown(canvas, num, frac, tr("Get ready", "آماده شوید"), logic.currentStep.move.title)
    }

    private fun drawCompletion(canvas: Canvas) {
        val totalReps = logic.totalReps.sum()
        val totalActive = logic.activeSeconds.sum()
        hud.drawSummary(
            canvas,
            eyebrow = tr("Session complete", "جلسه کامل شد"),
            title = kind.title,
            stats = listOf(
                HudMetric(tr("$durationMinutes min", "${AppLocale.num(durationMinutes)} دقیقه"), tr("Duration", "مدت")),
                goodFormTile() ?: HudMetric("${logic.totalSteps}", tr("Exercises", "حرکت‌ها")),
                HudMetric("$totalReps", tr("Reps", "تکرارها")),
                HudMetric(tr("${totalActive}s", "${AppLocale.num(totalActive)} ث"), tr("Active time", "زمان فعال")),
            ),
            note = if (program == CircuitProgram.BACK_CORE) {
                tr(
                    "Stop any move that makes your back pain sharper, and see a physical therapist if the pain persists.",
                    "هر حرکتی که کمردرد را تیزتر کرد متوقف کنید و اگر درد ادامه داشت به فیزیوتراپ مراجعه کنید.",
                )
            } else {
                null
            },
            players = participants.map { slot ->
                PlayerLine(
                    AppLocale.playerLabel(slot),
                    tr(
                        "${logic.totalReps[slot]} reps · ${logic.activeSeconds[slot]}s",
                        "${AppLocale.num(logic.totalReps[slot])} تکرار · ${AppLocale.num(logic.activeSeconds[slot])} ث",
                    ),
                    Palette.player(slot),
                )
            },
        )
    }

    private val galleryCompare = CompareStage()

    private fun drawGallery(canvas: Canvas, page: Int) {
        val columns = galleryColumns
        val rows = if (columns <= 2) 1 else 3
        val perPage = columns * rows
        canvas.drawColor(Studio.BACKDROP)
        val cellW = GameSpace.WIDTH / columns
        val cellH = GameSpace.HEIGHT / rows

        if (galleryGroup.equals("muscles", ignoreCase = true)) {
            val all = com.activetrainer.game.figure.MuscleGroup.entries
            val slice = all.drop(page * perPage).take(perPage)
            slice.forEachIndexed { i, m ->
                val cx = (i % columns + 0.5f) * cellW
                val top = (i / columns) * cellH
                val muscles = com.activetrainer.game.figure.ExerciseMuscles.of(m)
                val s = cellH / 5.2f
                // Front and back 3D views side-by-side to inspect every muscle region on the mannequin!
                PoseGuide.REST.draw(canvas, shapes, cx - cellW * 0.20f, top + cellH * 0.50f, s, Studio.FIGURE, muscles = muscles, yawOverrideDegrees = 0f)
                PoseGuide.REST.draw(canvas, shapes, cx + cellW * 0.20f, top + cellH * 0.50f, s, Studio.FIGURE, muscles = muscles, yawOverrideDegrees = 180f)
                Studio.text(canvas, m.name, cx, top + cellH - 14f, 22f, Studio.TEXT, Studio.Weight.MEDIUM, Paint.Align.CENTER)
            }
            return
        }

        if (galleryGroup.startsWith("moves", ignoreCase = true)) {
            // One whole cycle of each move per row, as its session plays it.
            val moves = DemoReel.of(galleryGroup.substringAfter(':', ""))
            val rowH = GameSpace.HEIGHT / REEL_ROWS
            moves.drop(page * REEL_ROWS).take(REEL_ROWS).forEachIndexed { row, reel ->
                val top = row * rowH
                for (i in 0 until columns) {
                    reel.at(reel.durationMs * i / columns).preview(canvas, shapes, (i + 0.5f) * cellW, top + 4f, cellW - 4f, rowH - 34f, 1.5f)
                }
                Studio.text(canvas, "${reel.name}  ${reel.at(0).muscles.primaryNames()}", 12f, top + rowH - 8f, 20f, Studio.TEXT, Studio.Weight.MEDIUM)
            }
            return
        }

        if (galleryGroup.equals("mistakes", ignoreCase = true)) {
            // Every family's mistake beside the right way, as the coach shows it.
            val demos = com.activetrainer.audio.CoachLines.moves.distinctBy { it.family }.mapNotNull { m -> CoachDemos.of(m.key)?.mistake?.let { m.family to it } }
            demos.drop(page * perPage).take(perPage).forEachIndexed { i, (family, mistake) ->
                val left = (i % columns) * cellW + 8f
                val top = (i / columns) * cellH + 4f
                galleryCompare.draw(canvas, mistake, 1_000L, left, top, left + cellW - 16f, top + cellH - 44f)
                Studio.text(canvas, family, left + cellW / 2f, top + cellH - 14f, 24f, Studio.TEXT, Studio.Weight.MEDIUM, Paint.Align.CENTER)
            }
            return
        }

        val items: List<Triple<String, PoseGuide, com.activetrainer.game.figure.ExerciseMuscles?>> = when (galleryGroup.lowercase()) {
            "desk" -> DeskExercise.entries.filter { it.phase.program == ReliefProgram.DESK }.flatMap { ex ->
                val m = ExerciseMusclesLibrary.forDesk(ex)
                if (ex.guideA == ex.guideB) listOf(Triple(ex.name, ex.guideA, m))
                else listOf(Triple("${ex.name} A", ex.guideA, m), Triple("${ex.name} B", ex.guideB, m))
            }
            "knee", "stretch" -> DeskExercise.entries.filter { it.phase.program.name.equals(galleryGroup, ignoreCase = true) }.flatMap { ex ->
                val m = ExerciseMusclesLibrary.forDesk(ex)
                if (ex.guideA == ex.guideB) listOf(Triple(ex.name, ex.guideA, m))
                else listOf(Triple("${ex.name} A", ex.guideA, m), Triple("${ex.name} B", ex.guideB, m))
            }
            "workout" -> MorningExercise.entries.flatMap { ex ->
                val m = ExerciseMusclesLibrary.forWorkout(ex)
                if (ex.guideA == ex.guideB) listOf(Triple(ex.name, ex.guideA, m))
                else listOf(Triple("${ex.name} A", ex.guideA, m), Triple("${ex.name} B", ex.guideB, m))
            }
            "yoga" -> YogaPose.entries.map { p -> Triple(p.name, p.guide, ExerciseMusclesLibrary.forYoga(p)) }
            else -> {
                val poseMuscles = CircuitMove.entries.flatMap { mv ->
                    val m = ExerciseMusclesLibrary.forCircuit(mv)
                    mv.keys.map { it.guide to m }
                }.toMap()
                CircuitPoses.ALL.map { (name, guide) -> Triple(name, guide, poseMuscles[guide]) }
            }
        }
        val slice = items.drop(page * perPage).take(perPage)
        slice.forEachIndexed { i, (name, guide, muscles) ->
            val cx = (i % columns + 0.5f) * cellW
            val top = (i / columns) * cellH
            guide.draw(canvas, shapes, cx, top + cellH * 0.52f, min(cellH, cellW * 1.3f) / 5.2f, Studio.FIGURE, muscles = muscles)
            Studio.text(canvas, name, cx, top + cellH - 14f, 20f, Studio.TEXT, Studio.Weight.MEDIUM, Paint.Align.CENTER)
        }
    }
}

/** Debug gallery: moves on one page. */
private const val REEL_ROWS = 3
