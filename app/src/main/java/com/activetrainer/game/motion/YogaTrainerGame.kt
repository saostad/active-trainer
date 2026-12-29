package com.activetrainer.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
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
import kotlin.math.ceil
import kotlin.math.sin

internal enum class YogaTrainerStage {
    WAITING, COUNTDOWN, TRANSITION, PRACTICE, MASTERED, COMPLETE,
}

internal enum class TrainerEvent { POSE_MASTERED, POSE_SKIPPED, SESSION_COMPLETE }

internal class YogaTrainerLogic(
    private val curriculum: List<YogaPose>,
    private val masteryHoldMs: Long,
    /** The pause before each pose of the curriculum. */
    private val transitionsMs: List<Long>,
    private val maxAttemptMs: Long,
    /** How long a mastered pose is celebrated before the next one. */
    private val celebrateMs: Long,
    private val tolerance: Float,
    playerCount: Int,
    private val form: FormCheckConfig = FormCheckConfig.from(AppSettings()),
) {
    var poseIndex = 0
        private set
    var stage = YogaTrainerStage.TRANSITION
        private set
    var stageElapsedMs = 0L
        private set
    val stageLeftMs: Long
        get() = when (stage) {
            YogaTrainerStage.TRANSITION -> transitionMs - stageElapsedMs
            YogaTrainerStage.PRACTICE -> attemptMs - stageElapsedMs
            else -> 0L
        }
    val transitionProgress: Float get() = (stageElapsedMs.toFloat() / transitionMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    var sessionElapsedMs = 0L
        private set

    /** While a mistake is being put right the try at a pose gets that much longer. */
    var clockWaits = false
    private var waitedMs = 0L
    private val attemptMs: Long get() = maxAttemptMs + waitedMs

    private val transitionMs: Long get() = transitionsMs[poseIndex]
    private val log = StepLog(playerCount)
    private val alignedMs = LongArray(playerCount.coerceAtLeast(1))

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
            YogaTrainerStage.PRACTICE -> ceil(((attemptMs - stageElapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()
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
        if (stage == YogaTrainerStage.PRACTICE && clockWaits) waitedMs += dtMs

        for (slot in holdProgressMs.indices) {
            val fb = YogaFormCoach.coach(currentPose, poses[slot], tolerance, form)
            lastFeedback[slot] = fb
            if (stage == YogaTrainerStage.PRACTICE && poses[slot] != null) {
                alignmentSums[slot] += fb.alignment
                alignmentSamples[slot]++
                if (fb.aligned) alignedMs[slot] += dtMs
            }
        }

        when (stage) {
            YogaTrainerStage.TRANSITION -> {
                if (stageElapsedMs >= transitionMs) {
                    stage = YogaTrainerStage.PRACTICE
                    stageElapsedMs = 0L
                    waitedMs = 0L
                    holdProgressMs.fill(0f)
                    alignedMs.fill(0L)
                }
            }
            YogaTrainerStage.PRACTICE -> {
                var anyMastered = false
                for (slot in holdProgressMs.indices) {
                    val fb = lastFeedback[slot] ?: continue
                    val matched = fb.status?.matchedCount ?: 0
                    val rate = when {
                        fb.aligned -> 1.0f
                        matched >= 4 -> if (form.strict) 0f else 0.45f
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
                    logPose()
                    stage = YogaTrainerStage.MASTERED
                    stageElapsedMs = 0L
                    events += TrainerEvent.POSE_MASTERED
                } else if (stageElapsedMs >= attemptMs && lastFeedback.none { it?.aligned == true }) {
                    // A pose held right when the time runs out may be held to its end.
                    logPose()
                    events += TrainerEvent.POSE_SKIPPED
                    advanceToNextPose()
                }
            }
            YogaTrainerStage.MASTERED -> {
                if (stageElapsedMs >= celebrateMs) {
                    advanceToNextPose()
                }
            }
            else -> Unit
        }
    }

    private fun result(slot: Int) = StepLog.Result(0, (alignedMs[slot] / 1000L).toInt(), 0, 0)

    private fun logPose() = log.finish(currentPose.moveKey, stageElapsedMs, ::result)

    /** What [slot] did in each pose so far. */
    fun entries(slot: Int): List<ExerciseLogEntry> =
        log.entries(slot, currentPose.moveKey, stageElapsedMs, if (stage == YogaTrainerStage.PRACTICE) result(slot) else null)

    /** Debug builds only: start practising [index] straight away. */
    internal fun jumpTo(index: Int) {
        poseIndex = index.coerceIn(0, curriculum.lastIndex)
        holdProgressMs.fill(0f)
        stage = YogaTrainerStage.PRACTICE
        stageElapsedMs = 0L
        waitedMs = 0L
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
}

internal class YogaTrainerGame(
    settings: AppSettings,
    private val sound: SoundFx,
    private val progressRepo: GameProgressRepository? = null,
    memory: CoachMemory = CoachMemory.Session(),
    private val single: YogaPose? = null,
) : Game {
    override val kind = GameKind.YOGA_TRAINER

    private val curriculum = single?.let { listOf(it) } ?: YogaSessionPlanner.buildTrainingCurriculum()
    private val voice = SessionVoice(
        steps = curriculum.map { SpokenStep(it.moveKey, settings.yogaTransitionSeconds * 1000L, settings.yogaAttemptSeconds * 1000L) },
        style = CoachStyle.YOGA,
        config = SpokenCoachConfig.from(settings),
        memory = memory,
        out = SoundCoachOutput(sound),
        countdownSeconds = settings.countdownSeconds,
    )
    private val logic = YogaTrainerLogic(
        curriculum = curriculum,
        masteryHoldMs = (settings.yogaTrainerHoldSeconds * 1000f).toLong().coerceAtLeast(2000L),
        transitionsMs = voice.scripts.map { it.pauseMs },
        maxAttemptMs = settings.yogaAttemptSeconds * 1000L,
        celebrateMs = maxOf(MASTERED_MS, VoiceCue.POSE_MASTERED.durationMs(AppLocale.current) + SessionVoice.GAP_MS),
        tolerance = settings.poseTolerancePercent / 100f,
        playerCount = settings.maxPlayers,
        form = FormCheckConfig.from(settings),
    )

    private val hasStarted: Boolean get() = voice.started
    private val breathMs = (settings.yogaBreathCycleSeconds * 1000f).toLong()
    private var previousGuide = curriculum.first().shown
    private var lastPoseShown = curriculum.first()
    private var morphMs = MORPH_MS
    private val participants = sortedSetOf<Int>()

    private val fx = GameEffects()
    private val shapes = PartyCanvas()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val hud = SessionHud()
    private val coachStage = CoachStage(hud, shapes)
    private val angles = AngleOverlay()
    private var lastPoses: Map<Int, MotionPose> = emptyMap()
    private var showJointAngles = settings.showJointAngles
    private var skeletonOnlyOnMistake = settings.skeletonOnlyOnMistake

    internal val currentYogaPose: YogaPose get() = logic.currentPose

    internal fun debugJumpTo(poseName: String) {
        voice.begin()
        val index = curriculum.indexOfFirst { it.name.equals(poseName, ignoreCase = true) }.takeIf { it >= 0 } ?: 0
        logic.jumpTo(index)
        lastPoseShown = logic.currentPose
        previousGuide = logic.currentPose.shown
        morphMs = MORPH_MS
    }

    override val roundFinished: Boolean get() = logic.isComplete
    override val musicActive: Boolean get() = hasStarted && !roundFinished
    override val handsMeet: Boolean get() = currentYogaPose.guide.handsMeet
    override val panel: RectF? get() = hud.panel.takeIf { hasStarted && !roundFinished }
    override val addressedSlot: Int? get() = voice.attention?.slot
    override val checkingForm: Boolean get() = hasStarted && !logic.isComplete && logic.stage == YogaTrainerStage.PRACTICE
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
        skeletonOnlyOnMistake = settings.skeletonOnlyOnMistake

        voice.configure(settings)
        if (!voice.countIn(dtMs, poses.isNotEmpty())) return
        logic.clockWaits = voice.holdsClock
        logic.advance(dtMs, poses)
        if (logic.currentPose != lastPoseShown) {
            previousGuide = lastPoseShown.shown
            lastPoseShown = logic.currentPose
            morphMs = 0L
        } else if (morphMs < MORPH_MS) {
            morphMs = (morphMs + dtMs).coerceAtMost(MORPH_MS)
        }
        if (!logic.isComplete && logic.stage != YogaTrainerStage.MASTERED) voice.frame(dtMs, voiceFrame(poses))

        for (ev in logic.consumeEvents()) {
            when (ev) {
                TrainerEvent.POSE_MASTERED -> {
                    if (settings.soundOn) sound.play(SoundFx.Sfx.MATCH)
                    voice.finish(VoiceCue.POSE_MASTERED)
                    fx.burst(hud.primaryMetricX, hud.primaryMetricY, ParticleStyle.RING, 1, Studio.GOOD, size = 18f, lifeMs = 600L)
                }
                TrainerEvent.POSE_SKIPPED -> Unit
                TrainerEvent.SESSION_COMPLETE -> {
                    val best = logic.masteredCounts.maxOrNull() ?: 0
                    val target = maxOf(1, (curriculum.size * 0.55f).toInt())
                    progressRepo?.recordRound(kind, best, target, won = true, bestStreak = best)
                    if (settings.soundOn) sound.play(SoundFx.Sfx.STAR_AWARD)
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

    override fun exerciseLogs(): List<ExerciseLogEntry> = logic.entries(participants.firstOrNull() ?: 0)

    private fun voiceFrame(poses: Map<Int, MotionPose>): VoiceFrame {
        val working = logic.stage == YogaTrainerStage.PRACTICE
        return VoiceFrame(
            step = logic.poseIndex,
            working = working,
            stageMs = logic.stageElapsedMs,
            leftMs = logic.stageLeftMs,
            clocked = false,
            inhaling = if (working) computeBreathState(logic.stageElapsedMs, breathMs).inhaling else null,
            people = participants.filter { it in poses }.map { personForm(it, logic.lastFeedback[it], poses[it]) },
            seen = poses.isNotEmpty(),
        )
    }

    override fun summary(): GameSummary {
        val phaseLabel = when {
            voice.waiting -> "Waiting for player"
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
            if (voice.waiting) drawWaiting(canvas) else drawCountdown(canvas)
            return
        }

        val pose = logic.currentPose
        val primary = participants.firstOrNull() ?: 0
        val fb = logic.lastFeedback.getOrNull(primary)
        val places = GroupCoaching.placesOf(lastPoses)
        val attention = voice.attention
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
                PlayerLine(
                    GroupCoaching.tagWithPlace(slot, places[slot]),
                    tr("${logic.masteredCounts[slot]} mastered", "${AppLocale.num(logic.masteredCounts[slot])} حرکت"),
                    Palette.player(slot),
                    highlighted = attention?.slot == slot,
                )
            },
        )

        val stage = logic.stage
        val ringValue = when (stage) {
            YogaTrainerStage.TRANSITION -> logic.transitionProgress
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
                else -> groupCue.text
            },
            cueColor = when (stage) {
                YogaTrainerStage.MASTERED -> Studio.GOOD
                YogaTrainerStage.PRACTICE -> groupCue.color
                else -> Studio.TEXT
            },
            nextLabel = if (logic.nextPose != null) tr("Next", "بعدی") else tr("Final pose", "حرکت آخر"),
            next = logic.nextPose?.demo(),
            previewPhase = pulsePhase,
            muscles = muscles,
            musclePulse = 0.5f + 0.5f * sin(pulsePhase),
        )
        val morphT = (morphMs.toFloat() / MORPH_MS).coerceIn(0f, 1f)
        coachStage.draw(canvas, card, voice, pose.moveKey, pulsePhase) { c, cx, cy, scale ->
            previousGuide.drawBlend(c, shapes, pose.shown, morphT, cx, cy, scale, Studio.FIGURE, fb?.status?.with(fb.form), pulsePhase, muscles = muscles)
        }
        fx.draw(canvas)
    }

    override fun drawForeground(canvas: Canvas) {
        if (!hasStarted || logic.isComplete || logic.stage == YogaTrainerStage.MASTERED) return
        val places = GroupCoaching.placesOf(lastPoses)
        val attention = if (logic.stage == YogaTrainerStage.PRACTICE) voice.attention else null
        for ((slot, pose) in lastPoses) {
            val feedback = logic.lastFeedback.getOrNull(slot)
            val report = feedback?.form
            val wrong = report?.results?.filterNot { it.ok }.orEmpty()
            val showForSlot = !skeletonOnlyOnMistake || wrong.isNotEmpty() || feedback?.aligned == false
            if (report != null && showForSlot) {
                angles.draw(canvas, pose, AngleReadout(report, emptySet(), wrong), showJointAngles, onlyWrong = skeletonOnlyOnMistake)
            }
            if (logic.stage == YogaTrainerStage.PRACTICE) {
                val liveCue = feedback?.takeIf { !it.aligned && report?.allOk == false }?.coachingCue
                GroupCoaching.drawBodyCallout(canvas, pose, slot, places[slot], attention, liveCue, avoidPanel = hud.panel)
            }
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
        val left = voice.countdownLeftMs
        val num = ceil(left / 1000.0).toInt().coerceAtLeast(1)
        val frac = ((left % 1000L).let { if (it == 0L) 1000L else it }) / 1000f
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
            note = if (bestMastered >= curriculum.size) {
                tr("You held every pose with good form.", "همهٔ حرکت‌ها را با فرم درست نگه داشتید.")
            } else {
                tr(
                    "Practise the poses you did not master at an easier level, then build up your hold time.",
                    "حرکاتی را که کامل نشدند در سطح آسان‌تر تمرین کنید و کم‌کم زمان نگه‌داشتن را بیشتر کنید.",
                )
            },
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

        /** The least a mastered pose is celebrated. */
        const val MASTERED_MS = 2_000L
    }
}
