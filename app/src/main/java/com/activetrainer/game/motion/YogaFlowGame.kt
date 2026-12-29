package com.activetrainer.game.motion

import android.graphics.Canvas
import android.graphics.RectF
import com.activetrainer.audio.MusicMood
import com.activetrainer.audio.SoundFx
import com.activetrainer.audio.VoiceClip
import com.activetrainer.audio.VoiceCue
import com.activetrainer.game.Game
import com.activetrainer.game.GameEffects
import com.activetrainer.game.GameKind
import com.activetrainer.game.GameProgressRepository
import com.activetrainer.game.GameSummary
import com.activetrainer.game.Palette
import com.activetrainer.game.PlayerFormHighlight
import com.activetrainer.game.Studio
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.pose.FrameTransform
import com.activetrainer.pose.TrackedPlayer
import com.activetrainer.settings.AppSettings
import com.activetrainer.trainer.ExerciseLogEntry
import kotlin.math.ceil
import kotlin.math.sin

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

internal fun ScheduledYogaStep.spokenStep() = SpokenStep(pose.moveKey, restMs, holdMs)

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
        steps = planned.map { it.spokenStep() },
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
    private val fx = GameEffects()
    private val shapes = PartyCanvas()
    private val hud = SessionHud()
    private val coachStage = CoachStage(hud, shapes)
    private val angles = AngleOverlay()
    private var lastPoses: Map<Int, MotionPose> = emptyMap()
    private var showJointAngles = settings.showJointAngles
    private var skeletonOnlyOnMistake = settings.skeletonOnlyOnMistake

    internal val currentYogaPose: YogaPose get() = logic.currentStep.pose

    override val roundFinished: Boolean get() = logic.isComplete
    override val musicActive: Boolean get() = hasStarted && !roundFinished
    override val handsMeet: Boolean get() = currentYogaPose.guide.handsMeet
    override val panel: RectF? get() = hud.panel.takeIf { hasStarted && !roundFinished }
    override val addressedSlot: Int? get() = voice.attention?.slot
    override val checkingForm: Boolean get() = hasStarted && !logic.isComplete && logic.stage == YogaFlowStage.HOLD
    override fun formHighlight(slot: Int): PlayerFormHighlight? {
        if (!checkingForm) return null
        val fb = logic.lastFeedback.getOrNull(slot) ?: return null
        return GroupCoaching.highlightFrom(
            slot = slot,
            wrongAngles = fb.form.results.filterNot { it.ok },
            status = fb.status,
            attention = voice.attention,
        )
    }
    override val currentMusicMood: MusicMood? get() = if (musicActive) MusicMood.CALM else null

    override fun animateResults(dtMs: Long) {
        fx.update(dtMs)
    }

    override fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings) {
        fx.update(dtMs)
        if (logic.isComplete) return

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
            else -> tr("$durationMinutes min · ${kind.title}", "${kind.title} · ${AppLocale.num(durationMinutes)} دقیقه")
        }
        return GameSummary(
            phase = phaseLabel,
            secondsLeft = logic.remainingSessionSeconds,
            scores = logic.alignedSeconds.toList(),
            statusBadge = logic.currentStep.phase.title,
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
        val pose = step.pose
        val holding = logic.stage == YogaFlowStage.HOLD
        val participants = logic.participants.sorted()
        val primary = participants.firstOrNull() ?: 0
        val fb = logic.lastFeedback.getOrNull(primary)
        val places = GroupCoaching.placesOf(lastPoses)
        val attention = if (holding) voice.attention else null
        val groupCue = GroupCoaching.panelCue(
            participants = participants,
            poses = lastPoses,
            attention = attention,
            defaultCue = pose.cue,
            slotCue = { slot -> logic.lastFeedback.getOrNull(slot)?.coachingCue },
            slotAligned = { slot -> logic.lastFeedback.getOrNull(slot)?.aligned == true },
            slotHasFault = { slot -> logic.lastFeedback.getOrNull(slot)?.form?.allOk == false },
        )
        val breathCycle = (logic.stageElapsedMs % breathMs) / breathMs.toFloat()
        hud.drawHeader(
            canvas,
            session = kind.title,
            step = tr(
                "Pose ${logic.stepIndex + 1} of ${logic.totalSteps} · ${step.phase.title}",
                "حرکت ${AppLocale.num(logic.stepIndex + 1)} از ${AppLocale.num(logic.totalSteps)} · ${step.phase.title}",
            ),
            clock = SessionHud.clock(logic.remainingSessionSeconds),
            clockLabel = tr("Remaining", "باقی‌مانده"),
            metrics = listOf(
                HudMetric(
                    tr("${((fb?.alignment ?: 0f) * 100).toInt()}%", "${AppLocale.num(((fb?.alignment ?: 0f) * 100).toInt())}٪"),
                    tr("Form", "فرم"),
                    if (holding && fb?.aligned == true) Studio.GOOD else Studio.TEXT,
                ),
                HudMetric(tr("${logic.alignedSeconds[primary]}s", "${AppLocale.num(logic.alignedSeconds[primary])} ث"), tr("Aligned", "هماهنگ")),
            ),
            segments = phaseWeights,
            progress = logic.sessionProgress,
        )
        hud.drawPlayers(
            canvas,
            participants.map { slot ->
                val state = if (holding && logic.lastFeedback.getOrNull(slot)?.aligned == true) {
                    tr("Matched", "دقیق")
                } else {
                    tr("${logic.alignedSeconds[slot]}s", "${AppLocale.num(logic.alignedSeconds[slot])} ث")
                }
                PlayerLine(
                    GroupCoaching.tagWithPlace(slot, places[slot]),
                    state,
                    Palette.player(slot),
                    highlighted = attention?.slot == slot,
                )
            },
        )

        val muscles = ExerciseMusclesLibrary.forYoga(pose)
        val pulsePhase = logic.elapsedMs / 250f
        val card = CoachCard(
            stage = if (holding) tr("Hold gently", "به‌آرامی نگه دار") else tr("Move into position", "به حالت حرکت برو"),
            stageColor = when {
                !holding -> Studio.CALM
                fb?.aligned == true -> Studio.GOOD
                else -> Studio.ACCENT
            },
            ringValue = "${logic.stageSecondsLeft}",
            ringFraction = 1f - logic.stageProgress,
            title = pose.title,
            subtitle = pose.sanskrit,
            hint = if (breathCycle < 0.5f) tr("Inhale", "دم") else tr("Exhale", "بازدم"),
            cue = if (holding) groupCue.text else pose.cue,
            cueColor = if (holding) groupCue.color else Studio.TEXT,
            nextLabel = if (logic.nextStep != null) tr("Next", "بعدی") else tr("Final pose", "حرکت آخر"),
            next = logic.nextStep?.pose?.demo(),
            previewPhase = pulsePhase,
            muscles = muscles,
            musclePulse = 0.5f + 0.5f * sin(pulsePhase),
        )
        val morphT = (morphMs.toFloat() / MORPH_MS).coerceIn(0f, 1f)
        coachStage.draw(canvas, card, voice, pose.moveKey, pulsePhase) { c, cx, cy, scale ->
            previousGuide.drawBlend(
                c, shapes, pose.shown, morphT, cx, cy, scale, Studio.FIGURE,
                if (holding) fb?.status?.with(fb.form) else null, pulsePhase, muscles = muscles,
            )
        }
        fx.draw(canvas)
    }

    override fun drawForeground(canvas: Canvas) {
        if (!hasStarted || logic.isComplete) return
        val holding = logic.stage == YogaFlowStage.HOLD
        val places = GroupCoaching.placesOf(lastPoses)
        val attention = if (holding) voice.attention else null
        for ((slot, pose) in lastPoses) {
            val feedback = logic.lastFeedback.getOrNull(slot)
            val report = feedback?.form
            val wrong = report?.results?.filterNot { it.ok }.orEmpty()
            val showForSlot = !skeletonOnlyOnMistake || wrong.isNotEmpty() || feedback?.aligned == false
            if (holding && report != null && showForSlot) {
                angles.draw(canvas, pose, AngleReadout(report, emptySet(), wrong), showJointAngles, onlyWrong = skeletonOnlyOnMistake)
            }
            if (holding) {
                val liveCue = feedback?.takeIf { !it.aligned && report?.allOk == false }?.coachingCue
                GroupCoaching.drawBodyCallout(canvas, pose, slot, places[slot], attention, liveCue, avoidPanel = hud.panel)
            }
        }
    }

    /** Steps per phase, in order, for the header's segmented progress bar. */
    private val phaseWeights: List<Float> = YogaPhase.entries
        .map { phase -> schedule.filter { it.phase == phase }.sumOf { it.totalMs }.toFloat() }
        .filter { it > 0f }

    private fun drawWaiting(canvas: Canvas) {
        val phases = YogaPhase.entries.filter { phase -> schedule.any { it.phase == phase } }
        hud.drawWaiting(
            canvas,
            eyebrow = tr("Guided class", "کلاس راهنما"),
            title = kind.title,
            facts = tr(
                "$durationMinutes min · ${logic.totalSteps} poses · Flow smoothly from warm-up to stretch",
                "${AppLocale.num(durationMinutes)} دقیقه · ${AppLocale.num(logic.totalSteps)} حرکت · جریان آرام از گرم‌کردن تا کشش",
            ),
            sections = phases.map { it.title to it.accentColor },
            instruction = tr("Leave room to stretch and keep your whole body in view", "فضای کافی برای کشش داشته باشید و تمام بدنتان در کادر باشد"),
        )
    }

    private fun drawCountdown(canvas: Canvas) {
        val left = voice.countdownLeftMs
        val num = ceil(left / 1000.0).toInt().coerceAtLeast(1)
        val frac = ((left % 1000L).let { if (it == 0L) 1000L else it }) / 1000f
        hud.drawCountdown(canvas, num, frac, tr("Get ready", "آماده شوید"), logic.currentStep.pose.title)
    }

    private fun drawCompletion(canvas: Canvas) {
        val participants = logic.participants.sorted()
        val bestAligned = logic.alignedSeconds.maxOrNull() ?: 0
        val avgAlign = if (participants.isEmpty()) 0 else participants.sumOf { logic.averageAlignmentPercent(it) } / participants.size
        hud.drawSummary(
            canvas,
            eyebrow = tr("Class complete", "کلاس کامل شد"),
            title = kind.title,
            stats = listOf(
                HudMetric(tr("$durationMinutes min", "${AppLocale.num(durationMinutes)} دقیقه"), tr("Duration", "مدت")),
                HudMetric(tr("${bestAligned}s", "${AppLocale.num(bestAligned)} ث"), tr("Time aligned", "زمان هماهنگ")),
                HudMetric(tr("$avgAlign%", "${AppLocale.num(avgAlign)}٪"), tr("Average form", "میانگین فرم")),
            ),
            note = tr("Take a moment to rest and breathe slowly.", "لحظه‌ای استراحت کنید و آرام نفس بکشید."),
            players = participants.map { slot ->
                PlayerLine(
                    AppLocale.playerLabel(slot),
                    tr("${logic.alignedSeconds[slot]}s matched · ${logic.averageAlignmentPercent(slot)}%", "${AppLocale.num(logic.alignedSeconds[slot])} ث هماهنگ · ${AppLocale.num(logic.averageAlignmentPercent(slot))}٪"),
                    Palette.player(slot),
                )
            },
        )
    }

    private companion object {
        const val MORPH_MS = 380L
    }
}
