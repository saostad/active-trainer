package com.activetrainer.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.ColorUtils
import com.activetrainer.audio.SoundFx
import com.activetrainer.audio.VoiceCue
import com.activetrainer.game.ArcadeArt
import com.activetrainer.game.Game
import com.activetrainer.game.GameEffects
import com.activetrainer.game.GameKind
import com.activetrainer.game.GameProgressRepository
import com.activetrainer.game.GameSpace
import com.activetrainer.game.GameSummary
import com.activetrainer.game.Palette
import com.activetrainer.game.ParticleStyle
import com.activetrainer.game.RoundOutcomeRecord
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.pose.FrameTransform
import com.activetrainer.pose.TrackedPlayer
import com.activetrainer.settings.AppSettings
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

internal enum class DeskReliefStage { REST, WORK, COMPLETE }

internal sealed interface DeskReliefEvent {
    data object ENTER_WORK : DeskReliefEvent
    data object ENTER_REST : DeskReliefEvent
    data class REP_SCORED(val slot: Int, val stepReps: Int, val totalReps: Int) : DeskReliefEvent
    data object SESSION_COMPLETE : DeskReliefEvent
}

internal class DeskReliefLogic(
    private val schedule: List<ScheduledDeskStep>,
    private val tolerance: Float,
    playerCount: Int,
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
    val lastUpdates = arrayOfNulls<TrackUpdate>(playerCount.coerceAtLeast(1))
    private val events = mutableListOf<DeskReliefEvent>()

    val currentStep: ScheduledDeskStep get() = schedule[stepIndex.coerceIn(0, schedule.lastIndex)]
    val nextStep: ScheduledDeskStep? get() = schedule.getOrNull(stepIndex + 1)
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
                val update = detectors[slot].update(chunk, poses[slot], tolerance)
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

internal class DeskReliefGame(
    settings: AppSettings,
    private val sound: SoundFx,
    private val progressRepo: GameProgressRepository? = null,
) : Game {
    override val kind = GameKind.DESK_RELIEF

    private val durationMinutes = settings.deskReliefDuration.minutes
    private val schedule = DeskReliefPlanner.buildSchedule(
        duration = settings.deskReliefDuration,
        workSeconds = settings.deskReliefWorkSeconds,
        restSeconds = settings.deskReliefRestSeconds,
    )
    private val logic = DeskReliefLogic(
        schedule = schedule,
        tolerance = settings.poseTolerancePercent / 100f,
        playerCount = settings.maxPlayers,
    )

    private val countdownTotalMs = settings.countdownSeconds * 1000L
    private var countdownRemainingMs = countdownTotalMs
    private var hasStarted = false
    private var lastCountdownTick = -1
    private var lastStageTick = -1
    private var lastBreathInhaling: Boolean? = null
    private var sparkleTimerMs = 0L
    private var outcomeRecord: RoundOutcomeRecord? = null
    private val coachCue = CoachCue(610, 34f)
    private val participants = sortedSetOf<Int>()
    private var completeElapsedMs = 0L
    private var ambientClockMs = 0L

    private val fx = GameEffects()
    private val shapes = PartyCanvas()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Smoothly animated pose guide between guideA and guideB, or breathing motion during REST. */
    internal val activeGuide: PoseGuide
        get() {
            val ex = logic.currentStep.exercise
            if (logic.stage == DeskReliefStage.REST) {
                val breath = computeBreathState(logic.stageElapsedMs)
                return WorkoutGuides.BREATHE_EXHALE.lerp(WorkoutGuides.BREATHE_INHALE, breath.level)
            }
            if (ex.trackingKind == DeskTrackingKind.HOLD_RELEASE || ex.guideA == ex.guideB) {
                return ex.guideA
            }
            val period = (ex.tempoMs * 2L).coerceAtLeast(500L)
            val cycle = (logic.elapsedMs % period).toFloat() / period
            val tri = 1f - abs(2f * cycle - 1f)
            val eased = ((1f - cos(tri * PI.toFloat())) / 2f).coerceIn(0f, 1f)
            return ex.guideA.lerp(ex.guideB, eased)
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
    override val currentMusic: SoundFx.Music? get() = if (musicActive) logic.currentStep.exercise.phase.music else null
    override val currentMusicPlaylist: List<SoundFx.Music>
        get() = if (musicActive) logic.currentStep.exercise.phase.playlist else emptyList()

    override fun animateResults(dtMs: Long) {
        completeElapsedMs += dtMs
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
                    p.resilientMotionPose(transform, settings.landmarkVisibility)?.let { put(p.slot, it) }
                }
            }
        }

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

        sparkleTimerMs += dtMs
        if (sparkleTimerMs >= 640L) {
            sparkleTimerMs = 0L
            val sx = 140f + ((ambientClockMs * 11) % 1640L)
            fx.ambientDrop(
                sx, 175f, ParticleStyle.SPARKLE,
                ColorUtils.setAlphaComponent(logic.currentStep.exercise.phase.accentColor, 115),
                vx = 0f, vy = 42f, size = 10f, lifeMs = 2200L,
            )
        }

        logic.advance(dtMs, poses)

        val isBreathingStage = logic.stage == DeskReliefStage.REST ||
            logic.currentStep.exercise.trackingKind == DeskTrackingKind.HOLD_RELEASE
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
                    val cx = GameSpace.WIDTH * (ev.slot + 1) / (logic.totalReps.size + 1)
                    val label = if (ev.stepReps % 5 == 0) {
                        tr("${ev.stepReps} REPS!", "${AppLocale.num(ev.stepReps)} تکرار!")
                    } else {
                        tr("+1 REP", "+۱ تکرار")
                    }
                    fx.popup(label, cx, 710f, Palette.player(ev.slot), if (ev.stepReps % 5 == 0) 42f else 32f, 650L)
                }
                DeskReliefEvent.ENTER_WORK -> {
                    lastStageTick = -1
                    lastBreathInhaling = null
                    if (settings.soundOn) sound.play(SoundFx.Sfx.GO)
                    sound.speak(VoiceCue.COUNT_GO, interrupt = true)
                    fx.popup(logic.currentStep.exercise.title, GameSpace.WIDTH / 2f, 190f, logic.currentStep.exercise.phase.accentColor, 40f, 950L)
                }
                DeskReliefEvent.ENTER_REST -> {
                    lastStageTick = -1
                    lastBreathInhaling = null
                    if (settings.soundOn) sound.play(SoundFx.Sfx.UNLOCK)
                    sound.speak(VoiceCue.REST_BREATHE, interrupt = true)
                    fx.burst(GameSpace.WIDTH / 2f, 405f, ParticleStyle.SPARKLE, 12, 0xFF99F6E4.toInt(), 220f, 12f, 850L)
                }
                DeskReliefEvent.SESSION_COMPLETE -> {
                    val bestReps = logic.totalReps.maxOrNull() ?: 0
                    val bestHold = logic.holdSeconds.maxOrNull() ?: 0
                    val score = bestReps + bestHold / 2
                    val target = (schedule.size * 2).coerceAtLeast(8)
                    outcomeRecord = progressRepo?.recordRound(kind, score, target = target, won = true, bestStreak = bestReps)
                    fx.confettiShower(GameSpace.WIDTH, 48)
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
            logic.isComplete -> tr("Relief Complete", "تمرین رفع خستگی کامل شد")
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
        val accent = step.exercise.phase.accentColor
        if (logic.stage == DeskReliefStage.REST) {
            ArcadeArt.drawAmbientVignette(canvas, 0x620A2436, 0x80071828.toInt(), 0xFF2DD4BF.toInt())
        } else {
            ArcadeArt.drawAmbientVignette(canvas, 0x58101C30, 0x760A1526.toInt(), accent)
        }
        drawTopHud(canvas, step, accent)
        drawCoachCard(canvas, step, accent)
        drawPhaseTimeline(canvas, step.exercise.phase)
        fx.draw(canvas)
    }

    private fun drawWaiting(canvas: Canvas) {
        ArcadeArt.drawGlassPill(canvas, 260f, 325f, 1660f, 705f, 44f, 0xDF0F1E33.toInt(), kind.accentColor, 4f)
        ArcadeArt.drawDisplayText(
            canvas,
            tr("$durationMinutes-Minute Desk & Mouse Relief", "رفع خستگی میز و ماوس ${AppLocale.num(durationMinutes)} دقیقه‌ای"),
            GameSpace.WIDTH / 2f, 455f, 66f, Color.WHITE, outlineWidth = 7f,
        )
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("Wrists & Forearms  •  Neck & Mouse Shoulder  •  Upper Back  •  Hips & Reset", "مچ و ساعد  •  گردن و شانه ماوس  •  بالای کمر  •  لگن و تنفس"),
            GameSpace.WIDTH / 2f, 526f, 30f, 0xFF99F6E4.toInt(), outlineWidth = 4f,
        )
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("Designed for long hours of mouse, keyboard & desk work", "طراحی‌شده برای ساعت‌های طولانی کار با ماوس، کیبورد و نشستن پشت میز"),
            GameSpace.WIDTH / 2f, 586f, 28f, 0xFFFDE68A.toInt(), outlineWidth = 3.5f,
        )
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("Step into view facing the camera to start", "رو به دوربین وارد کادر شوید تا شروع شود"),
            GameSpace.WIDTH / 2f, 648f, 30f, 0xFFBAE6FD.toInt(), outlineWidth = 4f,
        )
    }

    private fun drawCountdown(canvas: Canvas) {
        val num = ceil(countdownRemainingMs / 1000.0).toInt().coerceAtLeast(1)
        val frac = ((countdownRemainingMs % 1000L).let { if (it == 0L) 1000L else it }) / 1000f
        val cx = GameSpace.WIDTH / 2f
        val cy = 485f
        ArcadeArt.drawGlassPill(canvas, 390f, 230f, 1530f, 815f, 48f, 0xD2101D34.toInt(), kind.accentColor, 4f)
        ArcadeArt.drawArcRing(canvas, cx, cy, 148f, 18f, frac, 0x4436527A, kind.accentColor)
        ArcadeArt.drawDisplayText(canvas, num.toString(), cx, cy + 60f, 175f, 0xFF99F6E4.toInt(), outlineWidth = 10f)
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("$durationMinutes-Minute Desk & Mouse Relief", "رفع خستگی میز و ماوس ${AppLocale.num(durationMinutes)} دقیقه‌ای"),
            cx, 718f, 44f, Color.WHITE, outlineWidth = 5f,
        )
    }

    private fun drawTopHud(canvas: Canvas, step: ScheduledDeskStep, accent: Int) {
        ArcadeArt.drawGlassPill(canvas, 24f, 18f, 590f, 106f, 28f, 0xD8111D32.toInt(), accent, 3f)
        shapes.bar(canvas, 46f, 74f, 520f, logic.sessionProgress, accent)
        ArcadeArt.drawOutlinedText(
            canvas,
            tr(
                "STEP ${step.index + 1} / ${logic.totalSteps}  •  ${step.exercise.phase.title.uppercase()}",
                "مرحله ${AppLocale.num(step.index + 1)} از ${AppLocale.num(logic.totalSteps)}  •  ${step.exercise.phase.title}",
            ),
            48f, 56f, 24f, Color.WHITE, Paint.Align.LEFT, outlineWidth = 4f,
        )

        val cx = GameSpace.WIDTH / 2f
        val rem = logic.remainingSessionSeconds
        ArcadeArt.drawGlassPill(canvas, cx - 180f, 18f, cx + 180f, 106f, 28f, 0xDD111D32.toInt(), accent, 3.5f)
        ArcadeArt.drawDisplayText(canvas, "%d:%02d".format(Locale.US, rem / 60, rem % 60), cx, 84f, 56f, Color.WHITE, outlineWidth = 6f)

        val totalReps = logic.totalReps.sum()
        val totalHold = logic.holdSeconds.sum()
        ArcadeArt.drawGlassPill(canvas, 1340f, 18f, 1896f, 106f, 28f, 0xD8111D32.toInt(), 0xFF7BF1A8.toInt(), 3f)
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("$totalReps REPS  •  ${totalHold}s RELEASE", "${AppLocale.num(totalReps)} تکرار  •  ${AppLocale.num(totalHold)}ث کشش"),
            1618f, 75f, 30f, 0xFF7BF1A8.toInt(), outlineWidth = 4f,
        )

        val count = participants.size
        val pillW = 240f
        val gap = 20f
        val totalW = count * pillW + (count - 1).coerceAtLeast(0) * gap
        val startX = cx - totalW / 2f
        val isHold = step.exercise.trackingKind == DeskTrackingKind.HOLD_RELEASE
        for ((index, slot) in participants.withIndex()) {
            val l = startX + index * (pillW + gap)
            val color = Palette.player(slot)
            val upd = logic.lastUpdates.getOrNull(slot)
            val value = if (isHold) {
                if (upd?.stretchAligned == true) tr("RELEASING ✓", "در حال کشش ✓") else tr("ALIGN", "تنظیم فرم")
            } else {
                tr("${logic.stepReps[slot]} REPS", "${AppLocale.num(logic.stepReps[slot])} تکرار")
            }
            val borderColor = if (isHold && upd?.stretchAligned == true) 0xFF4ADE80.toInt() else color
            ArcadeArt.drawGlassPill(canvas, l, 118f, l + pillW, 170f, 20f, 0xD8101C32.toInt(), borderColor, 3f)
            ArcadeArt.drawOutlinedText(canvas, "${AppLocale.playerTag(slot)}  •  $value", l + pillW / 2f, 152f, 23f, borderColor, outlineWidth = 3f)
        }
    }

    private fun drawCoachCard(canvas: Canvas, step: ScheduledDeskStep, accent: Int) {
        val ex = step.exercise
        val isRest = logic.stage == DeskReliefStage.REST
        val panelLeft = 24f
        val panelTop = 186f
        val panelRight = 668f
        val panelBottom = 972f
        val cardCx = (panelLeft + panelRight) / 2f

        val cardBg = if (isRest) 0xDC0B2235.toInt() else 0xDA0F1B30.toInt()
        val cardBorder = if (isRest) 0xFF2DD4BF.toInt() else accent
        ArcadeArt.drawGlassPill(canvas, panelLeft, panelTop, panelRight, panelBottom, 34f, cardBg, cardBorder, 3.5f)

        // Top badge + target muscle pill
        val topLabel = if (isRest) {
            tr("BREATHE & UNWIND  •  NEXT UP", "نفس بکش و رها کن  •  حرکت بعدی")
        } else {
            tr("TARGET: ${ex.targetArea.uppercase()}", "هدف: ${ex.targetArea}")
        }
        ArcadeArt.drawGlassPill(canvas, panelLeft + 22f, panelTop + 18f, panelRight - 22f, panelTop + 66f, 20f, 0xCC0A1324.toInt(), cardBorder, 2f)
        ArcadeArt.drawOutlinedText(canvas, topLabel, cardCx, panelTop + 50f, 21f, if (isRest) 0xFF99F6E4.toInt() else 0xFFFDE68A.toInt(), outlineWidth = 3f)

        // Exercise title
        ArcadeArt.drawDisplayText(canvas, ex.title, cardCx, panelTop + 122f, 38f, Color.WHITE, outlineWidth = 5.5f)

        // Ergonomic "Why it helps" subtitle
        ArcadeArt.drawOutlinedText(canvas, ex.whyItHelps, cardCx, panelTop + 158f, 21f, 0xFFBAE6FD.toInt(), outlineWidth = 2.5f)

        // Stage countdown ring
        val ringCx = panelRight - 76f
        val ringCy = panelTop + 258f
        val remainingFrac = 1f - logic.stageProgress
        ArcadeArt.drawArcRing(canvas, ringCx, ringCy, 48f, 10f, remainingFrac, 0x443B557D, cardBorder)
        ArcadeArt.drawDisplayText(canvas, "${logic.stageSecondsLeft}", ringCx, ringCy + 17f, 44f, Color.WHITE, outlineWidth = 5f)
        ArcadeArt.drawOutlinedText(
            canvas,
            if (isRest) tr("REST", "استراحت") else tr("RELIEF", "تمرین"),
            ringCx, ringCy + 76f, 20f, cardBorder, outlineWidth = 3f,
        )

        // Animated coach guide silhouette
        val guideCx = panelLeft + 250f
        val guideCy = panelTop + 370f
        val guideScale = 124f
        val guideColor = if (isRest) 0xFF5EEAD4.toInt() else accent

        if (isRest) {
            val breath = computeBreathState(logic.stageElapsedMs)
            val haloR = 72f + breath.level * 56f
            paint.color = ColorUtils.setAlphaComponent(0xFF2DD4BF.toInt(), (44 + breath.level * 60).toInt())
            canvas.drawCircle(guideCx, guideCy - 18f, haloR, paint)
            val breathText = if (breath.inhaling) tr("INHALE SLOWLY", "دم آرام") else tr("EXHALE & DROP SHOULDERS", "بازدم و رهاسازی شانه")
            ArcadeArt.drawOutlinedText(canvas, breathText, guideCx, panelTop + 210f, 24f, 0xFF99F6E4.toInt(), outlineWidth = 3.5f)
        } else {
            paint.color = ColorUtils.setAlphaComponent(accent, 34)
            canvas.drawCircle(guideCx, guideCy - 14f, 128f, paint)
            ArcadeArt.drawOutlinedText(canvas, ex.motionHint, guideCx, panelTop + 210f, 22f, 0xFFFDE68A.toInt(), outlineWidth = 3f)
        }

        val pulsePhase = (ambientClockMs % 1200L) / 1200f * (2f * PI.toFloat())
        val firstStatus = if (!isRest && ex.trackingKind == DeskTrackingKind.HOLD_RELEASE) {
            logic.lastUpdates.firstOrNull { it?.stretchStatus != null }?.stretchStatus
        } else {
            null
        }
        activeGuide.draw(canvas, shapes, guideCx, guideCy, guideScale, guideColor, status = firstStatus, pulsePhase = pulsePhase)

        // Coaching instruction box
        val primaryLiveCue = if (isRest) {
            ex.cue
        } else {
            logic.lastUpdates.firstOrNull { it != null }?.cue ?: ex.cue
        }
        val cueColor = if (!isRest && logic.lastUpdates.any { it?.stretchAligned == true }) 0xFF7BF1A8.toInt() else Color.WHITE
        val boxTop = panelBottom - 188f
        val boxBottom = panelBottom - 56f
        ArcadeArt.drawGlassPill(canvas, panelLeft + 20f, boxTop, panelRight - 20f, boxBottom, 22f, 0xCC0A1324.toInt(), cardBorder, 2.5f)
        coachCue.draw(canvas, primaryLiveCue, cardCx, (boxTop + boxBottom) / 2f, cueColor)

        // Next up footer
        val nextText = logic.nextStep?.let {
            tr("NEXT: ${it.exercise.title} (${it.exercise.phase.title})", "بعدی: ${it.exercise.title} (${it.exercise.phase.title})")
        } ?: tr("FINAL STEP — GREAT JOB!", "مرحله آخر — آفرین!")
        ArcadeArt.drawOutlinedText(canvas, nextText, cardCx, panelBottom - 20f, 22f, 0xFF94A3B8.toInt(), outlineWidth = 3f)
    }

    private fun drawPhaseTimeline(canvas: Canvas, activePhase: DeskReliefPhase) {
        val phases = DeskReliefPhase.entries
        val totalW = 1220f
        val left = 676f
        val top = 994f
        val gap = 14f
        val pillW = (totalW - gap * (phases.size - 1)) / phases.size
        phases.forEachIndexed { idx, phase ->
            val l = left + idx * (pillW + gap)
            val isCurrent = phase == activePhase
            val done = phase.ordinal < activePhase.ordinal
            val bg = when {
                isCurrent -> ColorUtils.blendARGB(0xFF101C32.toInt(), phase.accentColor, 0.35f)
                done -> 0xCC132A24.toInt()
                else -> 0xBB0D1628.toInt()
            }
            val border = when {
                isCurrent -> phase.accentColor
                done -> 0xFF4ADE80.toInt()
                else -> 0x5564748B
            }
            ArcadeArt.drawGlassPill(canvas, l, top, l + pillW, top + 62f, 20f, bg, border, if (isCurrent) 3.5f else 2f)
            val prefix = if (done) "✓ " else ""
            ArcadeArt.drawOutlinedText(
                canvas,
                "$prefix${phase.title}",
                l + pillW / 2f,
                top + 41f,
                22f,
                if (isCurrent) Color.WHITE else if (done) 0xFF86EFAC.toInt() else 0xFFCBD5E1.toInt(),
                outlineWidth = 3f,
            )
        }
    }

    private fun drawCompletion(canvas: Canvas) {
        ArcadeArt.drawAmbientVignette(canvas, 0x6E0B1A2E, 0x90071222.toInt(), 0xFF2DD4BF.toInt())
        val cx = GameSpace.WIDTH / 2f
        val cardL = 330f
        val cardR = 1590f
        val cardT = 175f
        val cardB = 772f
        ArcadeArt.drawGlassPill(canvas, cardL, cardT, cardR, cardB, 46f, 0xEB0E1B30.toInt(), 0xFF2DD4BF.toInt(), 4.5f)
        ArcadeArt.drawDisplayText(
            canvas,
            tr("DESK & MOUSE RELIEF COMPLETE!", "تمرین رفع خستگی میز و ماوس کامل شد!"),
            cx, cardT + 96f, 54f, 0xFF99F6E4.toInt(), outlineWidth = 7f,
        )
        val totalReps = logic.totalReps.sum()
        val totalHold = logic.holdSeconds.sum()
        ArcadeArt.drawOutlinedText(
            canvas,
            tr(
                "$durationMinutes min complete  •  $totalReps mobility reps  •  ${totalHold}s stretches",
                "${AppLocale.num(durationMinutes)} دقیقه کامل شد  •  ${AppLocale.num(totalReps)} تکرار  •  ${AppLocale.num(totalHold)} ثانیه کشش",
            ),
            cx, cardT + 158f, 32f, Color.WHITE, outlineWidth = 4f,
        )

        val stars = outcomeRecord?.starsEarned ?: 3
        val starY = cardT + 258f
        for (i in 0 until 3) {
            val sx = cx + (i - 1) * 116f
            val earned = i < stars
            val pop = if (earned) 1f + 0.08f * sin((completeElapsedMs / 360f) + i) else 1f
            ArcadeArt.drawStar(
                canvas, sx, starY, 44f * pop, 19f * pop,
                if (earned) 0xFFFFD166.toInt() else 0x445C7192,
                if (earned) Color.WHITE else 0x668DA3C7,
                if (earned) 3.5f else 2f,
            )
        }

        ArcadeArt.drawOutlinedText(
            canvas,
            tr(
                "Wrists looser  •  Shoulders dropped  •  Spine taller & refreshed!",
                "مچ‌ها سبک‌تر  •  شانه‌ها رها  •  ستون فقرات صاف و سرحال!",
            ),
            cx, cardT + 372f, 30f, 0xFF7BF1A8.toInt(), outlineWidth = 4f,
        )
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("Tip: Take a quick 5-minute relief break every 2–3 hours at the desk.", "نکته: هر ۲ تا ۳ ساعت پشت میز، یک استراحت ۵ دقیقه‌ای انجام بده."),
            cx, cardT + 448f, 26f, 0xFFBAE6FD.toInt(), outlineWidth = 3f,
        )
    }
}
