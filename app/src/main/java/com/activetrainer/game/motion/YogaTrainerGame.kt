package com.activetrainer.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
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
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.pose.FrameTransform
import com.activetrainer.pose.TrackedPlayer
import com.activetrainer.settings.AppSettings
import java.util.Locale
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.sin

internal enum class YogaTrainerStage {
    WAITING, COUNTDOWN, TRANSITION, PRACTICE, MASTERED, COMPLETE,
}

internal enum class TrainerEvent { POSE_MASTERED, POSE_SKIPPED, SESSION_COMPLETE }

internal class YogaTrainerLogic(
    private val curriculum: List<YogaPose>,
    private val masteryHoldMs: Long,
    private val transitionMs: Long,
    private val maxAttemptMs: Long,
    private val tolerance: Float,
    playerCount: Int,
    private val form: FormCheckConfig = FormCheckConfig.from(AppSettings()),
) {
    var poseIndex = 0
        private set
    var stage = YogaTrainerStage.TRANSITION
        private set
    private var stageElapsedMs = 0L
    var sessionElapsedMs = 0L
        private set

    private val holdProgressMs = FloatArray(playerCount.coerceAtLeast(1))
    val masteredCounts = IntArray(playerCount.coerceAtLeast(1))
    val alignmentSums = FloatArray(playerCount.coerceAtLeast(1))
    val alignmentSamples = IntArray(playerCount.coerceAtLeast(1))
    val lastFeedback = arrayOfNulls<YogaFormFeedback>(playerCount.coerceAtLeast(1))
    private val events = mutableListOf<TrainerEvent>()

    val currentPose: YogaPose get() = curriculum[poseIndex.coerceIn(0, curriculum.lastIndex)]
    val nextPose: YogaPose? get() = curriculum.getOrNull(poseIndex + 1)
    val totalPoses: Int get() = curriculum.size
    val isComplete: Boolean get() = stage == YogaTrainerStage.COMPLETE

    val stageSecondsLeft: Int
        get() = when (stage) {
            YogaTrainerStage.TRANSITION -> ceil(((transitionMs - stageElapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()
            YogaTrainerStage.PRACTICE -> ceil(((maxAttemptMs - stageElapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()
            else -> 0
        }

    fun masteryRatio(slot: Int): Float =
        if (slot in holdProgressMs.indices && masteryHoldMs > 0L) (holdProgressMs[slot] / masteryHoldMs).coerceIn(0f, 1f) else 0f

    fun bestMasteryRatio(): Float = holdProgressMs.indices.maxOfOrNull { masteryRatio(it) } ?: 0f

    fun averageAlignmentPercent(slot: Int): Int {
        if (slot !in alignmentSamples.indices || alignmentSamples[slot] == 0) return 0
        return ((alignmentSums[slot] / alignmentSamples[slot]) * 100f).toInt().coerceIn(0, 100)
    }

    fun consumeEvents(): List<TrainerEvent> = events.toList().also { events.clear() }

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>) {
        if (stage == YogaTrainerStage.COMPLETE || dtMs <= 0L) return
        sessionElapsedMs += dtMs
        stageElapsedMs += dtMs

        for (slot in holdProgressMs.indices) {
            val fb = YogaFormCoach.coach(currentPose, poses[slot], tolerance, form)
            lastFeedback[slot] = fb
            if (stage == YogaTrainerStage.PRACTICE && poses[slot] != null) {
                alignmentSums[slot] += fb.alignment
                alignmentSamples[slot]++
            }
        }

        when (stage) {
            YogaTrainerStage.TRANSITION -> {
                if (stageElapsedMs >= transitionMs) {
                    stage = YogaTrainerStage.PRACTICE
                    stageElapsedMs = 0L
                    holdProgressMs.fill(0f)
                }
            }
            YogaTrainerStage.PRACTICE -> {
                var anyMastered = false
                for (slot in holdProgressMs.indices) {
                    val fb = lastFeedback[slot] ?: continue
                    val matched = fb.status?.matchedCount ?: 0
                    val rate = when {
                        fb.aligned -> 1.0f
                        matched >= 4 -> 0.45f
                        else -> -0.25f
                    }
                    holdProgressMs[slot] = (holdProgressMs[slot] + dtMs * rate).coerceIn(0f, masteryHoldMs.toFloat())
                    if (holdProgressMs[slot] >= masteryHoldMs) {
                        anyMastered = true
                    }
                }
                if (anyMastered) {
                    for (slot in holdProgressMs.indices) {
                        if (holdProgressMs[slot] >= masteryHoldMs * 0.65f || lastFeedback[slot]?.aligned == true) {
                            masteredCounts[slot]++
                        }
                    }
                    stage = YogaTrainerStage.MASTERED
                    stageElapsedMs = 0L
                    events += TrainerEvent.POSE_MASTERED
                } else if (stageElapsedMs >= maxAttemptMs) {
                    events += TrainerEvent.POSE_SKIPPED
                    advanceToNextPose()
                }
            }
            YogaTrainerStage.MASTERED -> {
                if (stageElapsedMs >= MASTERED_CELEBRATE_MS) {
                    advanceToNextPose()
                }
            }
            else -> Unit
        }
    }

    /** Debug builds only: start practising [index] straight away. */
    internal fun jumpTo(index: Int) {
        poseIndex = index.coerceIn(0, curriculum.lastIndex)
        holdProgressMs.fill(0f)
        stage = YogaTrainerStage.PRACTICE
        stageElapsedMs = 0L
    }

    private fun advanceToNextPose() {
        holdProgressMs.fill(0f)
        stageElapsedMs = 0L
        if (poseIndex + 1 >= curriculum.size) {
            stage = YogaTrainerStage.COMPLETE
            events += TrainerEvent.SESSION_COMPLETE
        } else {
            poseIndex++
            stage = YogaTrainerStage.TRANSITION
        }
    }

    companion object {
        const val MASTERED_CELEBRATE_MS = 2000L
    }
}

internal class YogaTrainerGame(
    settings: AppSettings,
    private val sound: SoundFx,
    private val progressRepo: GameProgressRepository? = null,
) : Game {
    override val kind = GameKind.YOGA_TRAINER

    private val curriculum = YogaSessionPlanner.buildTrainingCurriculum()
    private val logic = YogaTrainerLogic(
        curriculum = curriculum,
        masteryHoldMs = (settings.yogaTrainerHoldSeconds * 1000f).toLong().coerceAtLeast(2000L),
        transitionMs = 4000L,
        maxAttemptMs = 25_000L,
        tolerance = settings.poseTolerancePercent / 100f,
        playerCount = settings.maxPlayers,
        form = FormCheckConfig.from(settings),
    )

    private val countdownTotalMs = settings.countdownSeconds * 1000L
    private var countdownRemainingMs = countdownTotalMs
    private var hasStarted = false
    private var lastTick = -1
    private var previousGuide = curriculum.first().guide
    private var lastPoseShown = curriculum.first()
    private var morphMs = MORPH_MS
    private val participants = sortedSetOf<Int>()
    private var lastBreathHalf = -1
    private var practiceVoiceDelayMs = 0L

    private val fx = GameEffects()
    private val shapes = PartyCanvas()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val hud = SessionHud()
    private val angles = AngleOverlay()
    private var lastPoses: Map<Int, MotionPose> = emptyMap()
    private var showJointAngles = settings.showJointAngles

    internal val currentYogaPose: YogaPose get() = logic.currentPose

    internal fun debugJumpTo(poseName: String) {
        hasStarted = true
        countdownRemainingMs = 0L
        val index = curriculum.indexOfFirst { it.name.equals(poseName, ignoreCase = true) }.takeIf { it >= 0 } ?: 0
        logic.jumpTo(index)
        lastPoseShown = logic.currentPose
        previousGuide = logic.currentPose.guide
        morphMs = MORPH_MS
    }

    override val roundFinished: Boolean get() = logic.isComplete
    override val musicActive: Boolean get() = hasStarted && !roundFinished
    override val currentMusicMood: MusicMood? get() = if (musicActive) MusicMood.CALM else null

    override fun animateResults(dtMs: Long) {
        fx.update(dtMs)
    }

    /** Game time for ambient particles: it only advances in [update], so it freezes on pause. */
    private var ambientClockMs = 0L

    override fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings) {
        fx.update(dtMs)
        ambientClockMs += dtMs
        if (logic.isComplete) return
        players.forEach { if (it.slot in logic.masteredCounts.indices) participants.add(it.slot) }

        val poses = if (transform == null) emptyMap() else buildMap {
            players.forEach { p ->
                if (p.slot in 0 until settings.maxPlayers) {
                    p.motionPose(transform, settings.landmarkVisibility)?.let { put(p.slot, it) }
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
                if (sec > 0 && sec != lastTick) {
                    if (settings.soundOn) sound.play(SoundFx.Sfx.TICK)
                    VoiceCue.forCountdown(sec)?.let { sound.speak(it, interrupt = true) }
                    lastTick = sec
                }
                if (countdownRemainingMs > 0L) return
            }
            hasStarted = true
            if (settings.soundOn) sound.play(SoundFx.Sfx.GO)
            sound.speakYogaPose(logic.currentPose.name, interrupt = true)
            lastBreathHalf = -1
            practiceVoiceDelayMs = 0L
        }

        if (logic.currentPose != lastPoseShown) {
            previousGuide = lastPoseShown.guide
            lastPoseShown = logic.currentPose
            morphMs = 0L
            lastBreathHalf = -1
            practiceVoiceDelayMs = 0L
            sound.speakYogaPose(logic.currentPose.name, interrupt = true)
        } else if (morphMs < MORPH_MS) {
            morphMs = (morphMs + dtMs).coerceAtMost(MORPH_MS)
        }

        logic.advance(dtMs, poses)

        if (logic.stage == YogaTrainerStage.PRACTICE) {
            practiceVoiceDelayMs += dtMs
            if (practiceVoiceDelayMs >= 1_200L) {
                val breathHalf = if ((logic.sessionElapsedMs % 8000L) < 4000L) 0 else 1
                if (breathHalf != lastBreathHalf) {
                    lastBreathHalf = breathHalf
                    sound.speak(
                        if (breathHalf == 0) VoiceCue.BREATHE_IN else VoiceCue.BREATHE_OUT,
                        minGapMs = 2_800L,
                    )
                }
            }
        } else {
            practiceVoiceDelayMs = 0L
            lastBreathHalf = -1
        }

        for (ev in logic.consumeEvents()) {
            when (ev) {
                TrainerEvent.POSE_MASTERED -> {
                    if (settings.soundOn) sound.play(SoundFx.Sfx.MATCH)
                    sound.speak(VoiceCue.POSE_MASTERED, interrupt = true)
                    fx.burst(hud.primaryMetricX, hud.primaryMetricY, ParticleStyle.RING, 1, Studio.GOOD, size = 18f, lifeMs = 600L)
                }
                TrainerEvent.POSE_SKIPPED -> {
                    sound.speak(VoiceCue.NEXT_POSE, interrupt = true)
                }
                TrainerEvent.SESSION_COMPLETE -> {
                    val best = logic.masteredCounts.maxOrNull() ?: 0
                    val target = maxOf(1, (curriculum.size * 0.55f).toInt())
                    progressRepo?.recordRound(kind, best, target, won = true, bestStreak = best)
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
            logic.isComplete -> tr("Training Complete", "تمرین کامل شد")
            else -> tr("Yoga Training", "تمرین یوگا")
        }
        return GameSummary(
            phase = phaseLabel,
            secondsLeft = (logic.sessionElapsedMs / 1000L).toInt(),
            scores = logic.masteredCounts.toList(),
            statusBadge = logic.currentPose.phase.title,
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

        val pose = logic.currentPose
        val fb = logic.lastFeedback.firstOrNull()
        val primary = participants.firstOrNull() ?: 0
        val breathCycle = (logic.sessionElapsedMs % 8000L) / 8000f
        hud.drawHeader(
            canvas,
            session = kind.title,
            step = tr(
                "Pose ${logic.poseIndex + 1} of ${logic.totalPoses} · ${pose.phase.title}",
                "حرکت ${AppLocale.num(logic.poseIndex + 1)} از ${AppLocale.num(logic.totalPoses)} · ${pose.phase.title}",
            ),
            clock = SessionHud.clock((logic.sessionElapsedMs / 1000L).toInt()),
            clockLabel = tr("Elapsed", "سپری‌شده"),
            metrics = listOf(
                HudMetric(
                    tr("${((fb?.alignment ?: 0f) * 100).toInt()}%", "${AppLocale.num(((fb?.alignment ?: 0f) * 100).toInt())}٪"),
                    tr("Form", "فرم"),
                    if (fb?.aligned == true) Studio.GOOD else Studio.TEXT,
                ),
                HudMetric("${logic.masteredCounts[primary]}", tr("Mastered", "تسلط")),
            ),
            segments = phaseWeights,
            progress = logic.poseIndex.toFloat() / logic.totalPoses.coerceAtLeast(1),
        )
        hud.drawPlayers(
            canvas,
            participants.map { slot ->
                PlayerLine(AppLocale.playerTag(slot), tr("${logic.masteredCounts[slot]} mastered", "${AppLocale.num(logic.masteredCounts[slot])} حرکت"), Palette.player(slot))
            },
        )

        val stage = logic.stage
        val ringValue = when (stage) {
            YogaTrainerStage.TRANSITION -> 1f - (logic.stageSecondsLeft / 4f).coerceIn(0f, 1f)
            YogaTrainerStage.MASTERED -> 1f
            else -> logic.bestMasteryRatio()
        }
        val muscles = ExerciseMusclesLibrary.forYoga(pose)
        val pulsePhase = logic.sessionElapsedMs / 250f
        val card = CoachCard(
            stage = when (stage) {
                YogaTrainerStage.TRANSITION -> tr("Move into the pose", "به حالت حرکت بروید")
                YogaTrainerStage.MASTERED -> tr("Mastered", "تسلط کامل")
                else -> tr("Hold steady", "ثابت نگه دارید")
            },
            stageColor = when {
                stage == YogaTrainerStage.TRANSITION -> Studio.CALM
                stage == YogaTrainerStage.MASTERED || fb?.aligned == true -> Studio.GOOD
                else -> Studio.ACCENT
            },
            ringValue = when (stage) {
                YogaTrainerStage.TRANSITION -> "${logic.stageSecondsLeft}"
                YogaTrainerStage.MASTERED -> "✓"
                else -> "${(ringValue * 100).toInt()}"
            },
            ringFraction = ringValue,
            title = pose.title,
            subtitle = pose.sanskrit,
            hint = if (breathCycle < 0.5f) tr("Inhale", "دم") else tr("Exhale", "بازدم"),
            cue = when (stage) {
                YogaTrainerStage.TRANSITION -> pose.cue
                YogaTrainerStage.MASTERED -> tr("Good form. Take a calm breath before the next pose.", "فرم خوبی بود. پیش از حرکت بعدی یک نفس آرام بکشید.")
                else -> fb?.coachingCue ?: pose.cue
            },
            cueColor = if (stage == YogaTrainerStage.MASTERED || fb?.aligned == true) Studio.GOOD else Studio.TEXT,
            nextLabel = if (logic.nextPose != null) tr("Next", "بعدی") else tr("Final pose", "حرکت آخر"),
            next = logic.nextPose?.title,
            muscles = muscles,
            musclePulse = 0.5f + 0.5f * sin(pulsePhase),
        )
        val morphT = (morphMs.toFloat() / MORPH_MS).coerceIn(0f, 1f)
        val guide = if (morphT < 1f) previousGuide.lerp(pose.guide, morphT) else pose.guide
        hud.drawCoach(canvas, card) { c, cx, cy, scale ->
            guide.draw(c, shapes, cx, cy, scale, Studio.FIGURE, fb?.status?.with(fb.form), pulsePhase, muscles = muscles)
        }
        fx.draw(canvas)
    }

    override fun drawForeground(canvas: Canvas) {
        if (!showJointAngles || !hasStarted || logic.isComplete || logic.stage == YogaTrainerStage.MASTERED) return
        for ((slot, pose) in lastPoses) {
            val report = logic.lastFeedback.getOrNull(slot)?.form ?: continue
            angles.draw(canvas, pose, report)
        }
    }

    /** Poses per phase, in order, for the header's segmented progress bar. */
    private val phaseWeights: List<Float> = YogaPhase.entries
        .map { phase -> curriculum.count { it.phase == phase }.toFloat() }
        .filter { it > 0f }

    private fun drawWaiting(canvas: Canvas) {
        val phases = YogaPhase.entries.filter { phase -> curriculum.any { it.phase == phase } }
        hud.drawWaiting(
            canvas,
            eyebrow = tr("Guided session", "جلسه راهنما"),
            title = kind.title,
            facts = tr(
                "${curriculum.size} poses · Hold each with good form to move on",
                "${AppLocale.num(curriculum.size)} حرکت · هر حرکت را با فرم درست نگه دارید تا جلو بروید",
            ),
            sections = phases.map { it.title to it.accentColor },
            instruction = tr("Unroll your mat and step back until your whole body is in view", "زیرانداز را پهن کنید و عقب بروید تا تمام بدنتان دیده شود"),
        )
    }

    private fun drawCountdown(canvas: Canvas) {
        val num = ceil(countdownRemainingMs / 1000.0).toInt().coerceAtLeast(1)
        val frac = ((countdownRemainingMs % 1000L).let { if (it == 0L) 1000L else it }) / 1000f
        hud.drawCountdown(canvas, num, frac, tr("Get ready", "آماده شوید"), logic.currentPose.title)
    }

    private fun drawCompletion(canvas: Canvas) {
        val bestMastered = logic.masteredCounts.maxOrNull() ?: 0
        val avgAlign = if (participants.isEmpty()) 0 else participants.sumOf { logic.averageAlignmentPercent(it) } / participants.size
        hud.drawSummary(
            canvas,
            eyebrow = tr("Session complete", "جلسه کامل شد"),
            title = kind.title,
            stats = listOf(
                HudMetric(SessionHud.clock((logic.sessionElapsedMs / 1000L).toInt()), tr("Duration", "مدت")),
                HudMetric(tr("$bestMastered / ${curriculum.size}", "${AppLocale.num(bestMastered)} از ${AppLocale.num(curriculum.size)}"), tr("Poses mastered", "حرکات موفق")),
                HudMetric(tr("$avgAlign%", "${AppLocale.num(avgAlign)}٪"), tr("Average form", "میانگین فرم")),
            ),
            note = tr(
                "Practise the poses you did not master at an easier level, then build up your hold time.",
                "حرکاتی را که کامل نشدند در سطح آسان‌تر تمرین کنید و کم‌کم زمان نگه‌داشتن را بیشتر کنید.",
            ),
            players = participants.map { slot ->
                PlayerLine(
                    AppLocale.playerLabel(slot),
                    tr("${logic.masteredCounts[slot]} poses · ${logic.averageAlignmentPercent(slot)}%", "${AppLocale.num(logic.masteredCounts[slot])} حرکت · ${AppLocale.num(logic.averageAlignmentPercent(slot))}٪"),
                    Palette.player(slot),
                )
            },
        )
    }

    private companion object {
        const val MORPH_MS = 380L
    }
}
