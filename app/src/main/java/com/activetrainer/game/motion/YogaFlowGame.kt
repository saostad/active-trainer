package com.activetrainer.game.motion

import android.graphics.Canvas
import android.graphics.RectF
import com.activetrainer.audio.MusicMood
import com.activetrainer.audio.SoundFx
import com.activetrainer.audio.VoiceClip
import com.activetrainer.audio.VoiceCue
import com.activetrainer.game.figure.DemoFigure
import com.activetrainer.game.Game
import com.activetrainer.game.GameKind
import com.activetrainer.game.GameSpace
import com.activetrainer.game.GameProgressRepository
import com.activetrainer.game.GameSummary
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.pose.FrameTransform
import com.activetrainer.pose.TrackedPlayer
import com.activetrainer.settings.AppSettings
import com.activetrainer.trainer.ExerciseLogEntry
import kotlin.math.ceil

internal enum class YogaFlowStage { TRANSITION, HOLD, COMPLETE }
internal enum class FlowEvent { ENTER_HOLD, ENTER_TRANSITION, SESSION_COMPLETE }

internal class YogaFlowLogic(
    private val schedule: List<ScheduledYogaStep>,
    private val tolerance: Float,
    playerCount: Int,
    private val form: FormCheckConfig = FormCheckConfig.from(AppSettings()),
) {
    var stepIndex = 0
        private set
    var stage = YogaFlowStage.TRANSITION
        private set
    var stageElapsedMs = 0L
        private set
    private val totalDurationMs = schedule.sumOf { it.totalMs }
    var elapsedMs = 0L
        private set

    val alignedSeconds = IntArray(playerCount.coerceAtLeast(1))
    private val alignedMsAccum = LongArray(playerCount.coerceAtLeast(1))
    private val alignedMsBefore = LongArray(playerCount.coerceAtLeast(1))
    private val log = StepLog(playerCount)
    private val alignmentSums = FloatArray(playerCount.coerceAtLeast(1))
    private val alignmentSamples = IntArray(playerCount.coerceAtLeast(1))
    val participants = linkedSetOf<Int>()
    var visibleSlots: Set<Int> = emptySet()
        private set
    val lastFeedback = arrayOfNulls<YogaFormFeedback>(playerCount.coerceAtLeast(1))
    private val events = mutableListOf<FlowEvent>()

    val currentStep: ScheduledYogaStep get() = schedule[stepIndex.coerceIn(0, schedule.lastIndex)]
    val nextStep: ScheduledYogaStep? get() = schedule.getOrNull(stepIndex + 1)
    val totalSteps: Int get() = schedule.size
    val isComplete: Boolean get() = stage == YogaFlowStage.COMPLETE

    val remainingSessionSeconds: Int
        get() = ceil(((totalDurationMs - elapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()

    /** While a mistake is being put right the move goes on but its clock stands still, so no time to do it right is lost. */
    var clockWaits = false
    private var waitedMs = 0L

    private val stageDurationMs: Long get() = if (stage == YogaFlowStage.TRANSITION) currentStep.restMs else currentStep.holdMs + waitedMs

    val stageLeftMs: Long get() = (stageDurationMs - stageElapsedMs).coerceAtLeast(0L)

    val stageSecondsLeft: Int get() = ceil(stageLeftMs / 1000.0).toInt()

    private fun result(slot: Int) = StepLog.Result(0, ((alignedMsAccum[slot] - alignedMsBefore[slot]) / 1000L).toInt(), 0, 0)

    /** What [slot] did in each pose so far. */
    fun entries(slot: Int): List<ExerciseLogEntry> =
        log.entries(slot, currentStep.pose.moveKey, stageElapsedMs, if (stage == YogaFlowStage.HOLD) result(slot) else null)

    val stageProgress: Float
        get() = (stageElapsedMs.toFloat() / stageDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)

    val sessionProgress: Float
        get() = if (totalDurationMs <= 0L) 1f else (elapsedMs.toFloat() / totalDurationMs).coerceIn(0f, 1f)

    fun averageAlignmentPercent(slot: Int): Int {
        if (slot !in alignmentSamples.indices || alignmentSamples[slot] == 0) return 0
        return ((alignmentSums[slot] / alignmentSamples[slot]) * 100f).toInt().coerceIn(0, 100)
    }

    fun consumeEvents(): List<FlowEvent> = events.toList().also { events.clear() }

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>) {
        if (stage == YogaFlowStage.COMPLETE || dtMs <= 0L) return

        visibleSlots = poses.keys.filter { it in alignedSeconds.indices }.toSet()
        participants.addAll(visibleSlots)

        var remainingDt = dtMs
        while (remainingDt > 0L && stage != YogaFlowStage.COMPLETE) {
            val stageDur = stageDurationMs
            val chunk = remainingDt.coerceAtMost((stageDur - stageElapsedMs).coerceAtLeast(1L))
            remainingDt -= chunk
            stageElapsedMs += chunk
            if (stage == YogaFlowStage.HOLD && clockWaits) waitedMs += chunk else elapsedMs += chunk

            for (slot in alignedSeconds.indices) {
                val fb = YogaFormCoach.coach(currentStep.pose, poses[slot], tolerance, form)
                lastFeedback[slot] = fb
                if (stage == YogaFlowStage.HOLD && poses[slot] != null) {
                    alignmentSums[slot] += fb.alignment
                    alignmentSamples[slot]++
                    if (fb.aligned || (!form.strict && (fb.status?.matchedCount ?: 0) >= 4)) {
                        alignedMsAccum[slot] += chunk
                        alignedSeconds[slot] = (alignedMsAccum[slot] / 1000L).toInt()
                    }
                }
            }

            if (stage == YogaFlowStage.TRANSITION && stageElapsedMs >= currentStep.restMs) {
                stage = YogaFlowStage.HOLD
                stageElapsedMs = 0L
                events += FlowEvent.ENTER_HOLD
            } else if (stage == YogaFlowStage.HOLD && stageElapsedMs >= stageDurationMs) {
                log.finish(currentStep.pose.moveKey, stageDurationMs, ::result)
                waitedMs = 0L
                alignedMsAccum.copyInto(alignedMsBefore)
                if (stepIndex + 1 >= schedule.size) {
                    stage = YogaFlowStage.COMPLETE
                    stageElapsedMs = 0L
                    events += FlowEvent.SESSION_COMPLETE
                } else {
                    lastFeedback.fill(null)
                    stepIndex++
                    stage = YogaFlowStage.TRANSITION
                    stageElapsedMs = 0L
                    events += FlowEvent.ENTER_TRANSITION
                }
            }
        }
    }
}

internal class YogaFlowGame(
    settings: AppSettings,
    private val sound: SoundFx,
    private val progressRepo: GameProgressRepository? = null,
    memory: CoachMemory = CoachMemory.Session(),
) : Game {
    override val kind = GameKind.YOGA_FLOW

    private val planned = YogaSessionPlanner.buildFlowSchedule(
        duration = settings.yogaSessionDuration,
        holdSeconds = settings.yogaFlowHoldSeconds,
        restSeconds = settings.yogaFlowRestSeconds,
    )
    private val voice = SessionVoice(
        steps = planned.map { SpokenStep(it.pose.moveKey, it.restMs, it.holdMs) },
        style = CoachStyle.YOGA,
        config = SpokenCoachConfig.from(settings),
        memory = memory,
        out = SoundCoachOutput(sound),
        countdownSeconds = settings.countdownSeconds,
    )
    private val schedule = planned.mapIndexed { i, step -> step.copy(restMs = voice.scripts[i].pauseMs) }
    private val durationMinutes = wholeMinutes(schedule.sumOf { it.totalMs })
    private val logic = YogaFlowLogic(
        schedule = schedule,
        tolerance = settings.poseTolerancePercent / 100f,
        playerCount = settings.maxPlayers,
        form = FormCheckConfig.from(settings),
    )

    private val hasStarted: Boolean get() = voice.started
    private val breathMs = (settings.yogaBreathCycleSeconds * 1000f).toLong()
    private var previousGuide = schedule.first().pose.shown
    private var lastPoseShown = schedule.first().pose
    private var morphMs = MORPH_MS
    private val studio = YogaFlowStudio(durationMinutes, logic)

    internal val currentYogaPose: YogaPose get() = logic.currentStep.pose

    override val roundFinished: Boolean get() = logic.isComplete
    override val musicActive: Boolean get() = hasStarted && !roundFinished
    override val handsMeet: Boolean get() = currentYogaPose.guide.handsMeet

    /** The class fills the whole screen, with words where the person's body would be drawn. */
    override val panel: RectF? get() = wholeScreen.takeIf { hasStarted }
    private val wholeScreen = RectF(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
    override val currentMusicMood: MusicMood? get() = if (musicActive) MusicMood.CALM else null

    override fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings) {
        if (logic.isComplete) return

        val poses = if (transform == null) emptyMap() else buildMap {
            players.forEach { p ->
                if (p.slot in 0 until settings.maxPlayers) {
                    p.motionPose(transform, settings.landmarkVisibility)?.let { put(p.slot, it) }
                }
            }
        }

        voice.configure(settings)
        if (!voice.countIn(dtMs, poses.isNotEmpty())) return
        logic.clockWaits = voice.holdsClock
        logic.advance(dtMs, poses)
        if (!logic.isComplete) voice.frame(dtMs, voiceFrame(poses))
        if (logic.currentStep.pose != lastPoseShown) {
            previousGuide = lastPoseShown.shown
            lastPoseShown = logic.currentStep.pose
            morphMs = 0L
        } else if (morphMs < MORPH_MS) {
            morphMs = (morphMs + dtMs).coerceAtMost(MORPH_MS)
        }

        for (ev in logic.consumeEvents()) {
            when (ev) {
                FlowEvent.ENTER_HOLD -> if (settings.soundOn) sound.play(SoundFx.Sfx.UNLOCK)
                FlowEvent.ENTER_TRANSITION -> if (settings.soundOn) sound.play(SoundFx.Sfx.COLLECT)
                FlowEvent.SESSION_COMPLETE -> {
                    val bestSecs = logic.alignedSeconds.maxOrNull() ?: 0
                    val bestAlign = logic.alignedSeconds.indices.maxOfOrNull { logic.averageAlignmentPercent(it) } ?: 0
                    progressRepo?.recordRound(kind, bestAlign, target = 35, won = true, bestStreak = bestSecs)
                    if (settings.soundOn) sound.play(SoundFx.Sfx.FINISH)
                    voice.finish(VoiceCue.YOGA_COMPLETE)
                }
            }
        }
    }

    override fun waitForPerson(dtMs: Long, settings: AppSettings) {
        voice.configure(settings)
        voice.waitForPerson(dtMs)
    }

    override fun resumed(clip: VoiceClip) = voice.resumed(clip)

    override fun exerciseLogs(): List<ExerciseLogEntry> = logic.entries(logic.participants.minOrNull() ?: 0)

    private fun voiceFrame(poses: Map<Int, MotionPose>): VoiceFrame {
        val holding = logic.stage == YogaFlowStage.HOLD
        return VoiceFrame(
            step = logic.stepIndex,
            working = holding,
            stageMs = logic.stageElapsedMs,
            leftMs = logic.stageLeftMs,
            clocked = false,
            inhaling = if (holding) computeBreathState(logic.stageElapsedMs, breathMs).inhaling else null,
            people = logic.visibleSlots.map { personForm(it, logic.lastFeedback[it], poses[it]) },
            seen = poses.isNotEmpty(),
        )
    }

    override fun summary(): GameSummary {
        val phaseLabel = when {
            voice.waiting -> "Waiting for player"
            !hasStarted -> "Get ready"
            logic.isComplete -> tr("Class Complete", "کلاس کامل شد")
            else -> tr("$durationMinutes min Yoga Flow", "یوگا فلو ${AppLocale.num(durationMinutes)} دقیقه‌ای")
        }
        return GameSummary(
            phase = phaseLabel,
            secondsLeft = logic.remainingSessionSeconds,
            scores = logic.alignedSeconds.toList(),
            statusBadge = logic.currentStep.phase.title,
        )
    }

    override fun draw(canvas: Canvas) {
        when {
            logic.isComplete -> studio.drawCompletion(canvas)
            !hasStarted -> studio.drawArrival(
                canvas,
                if (voice.waiting) null else ceil(voice.countdownLeftMs / 1000.0).toInt(),
            )
            else -> {
                val guide = lastPoseShown.shown
                val progress = (morphMs.toFloat() / MORPH_MS).coerceIn(0f, 1f)
                val mistake = if (voice.showing == Showing.COMPARE && DemoFigure.showsComparison) CoachDemos.of(lastPoseShown.moveKey)?.mistake else null
                studio.drawPractice(canvas, previousGuide, guide, progress, mistake, voice.showingMs)
            }
        }
    }

    private companion object {
        const val MORPH_MS = 380L
    }
}
