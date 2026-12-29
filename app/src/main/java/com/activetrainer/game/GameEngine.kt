package com.activetrainer.game

import android.graphics.Color
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import com.activetrainer.BuildConfig
import com.activetrainer.audio.MusicMood
import com.activetrainer.audio.SoundFx
import com.activetrainer.audio.VoiceClip
import com.activetrainer.audio.VoiceCue
import com.activetrainer.core.Notice
import com.activetrainer.core.NoticeCenter
import com.activetrainer.core.NoticeLevel
import com.activetrainer.game.figure.DemoFigure
import com.activetrainer.game.motion.CoachMemory
import com.activetrainer.game.motion.DeskReliefGame
import com.activetrainer.game.motion.MorningWorkoutGame
import com.activetrainer.game.motion.practice
import com.activetrainer.game.motion.shoulderCenter
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.pose.FrameTransform
import com.activetrainer.pose.HandFrame
import com.activetrainer.pose.HandMatcher
import com.activetrainer.pose.HandRequest
import com.activetrainer.pose.HandTracker
import com.activetrainer.pose.PoseLandmarks
import com.activetrainer.pose.PlayerTracker
import com.activetrainer.pose.PoseFrame
import com.activetrainer.pose.PoseSmoother
import com.activetrainer.pose.PoseTracker
import com.activetrainer.pose.TrackedPlayer
import com.activetrainer.settings.AppSettings
import com.activetrainer.settings.PlayStatsRepository
import com.activetrainer.settings.PoseBackend
import com.activetrainer.settings.SettingsRepository
import com.activetrainer.settings.YogaDuration
import com.activetrainer.trainer.GuidedMove
import com.activetrainer.trainer.PersonalTrainerGame
import com.activetrainer.trainer.PhysicalLimitation
import com.activetrainer.trainer.PlannedStepMode
import com.activetrainer.trainer.PlannedWorkout
import com.activetrainer.trainer.ProfileSessionState
import com.activetrainer.trainer.SessionRpe
import com.activetrainer.trainer.TrainerService
import com.activetrainer.trainer.TrainerStage
import com.activetrainer.trainer.TrainingProgress
import com.activetrainer.trainer.UserProfile
import com.activetrainer.trainer.WeekTotals
import com.activetrainer.trainer.WorkoutSessionRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

enum class ArcadePage { GAMES, SETTINGS }

data class EngineStatus(
    val trackingFps: Float = 0f,
    val latencyMs: Long = 0,
    val playersSeen: Int = 0,
    val game: GameKind? = null,
    val personalSessionTitle: String? = null,
    val personalStageActionLabel: String? = null,
    val summary: GameSummary? = null,
    val selectedGame: GameKind = GameKind.YOGA_TRAINER,
    val proximityPaused: Boolean = false,
    val playerPaused: Boolean = false,
    val menuPage: ArcadePage = ArcadePage.GAMES,
    val canGoBackInMenu: Boolean = false,
    /** The question about pain is waiting for an answer, perhaps after the session is gone. */
    val askingPain: Boolean = false,
    val menuView: MenuView = MenuView.GRID,
)

/**
 * Runs the session loop once per display frame on the main thread, for every attached screen
 * (TV and/or phone). Pose frames arrive from the tracking thread via [submitFrame].
 */
class GameEngine(
    private val settingsRepo: SettingsRepository,
    private val sound: SoundFx,
    val notices: NoticeCenter,
    val progress: GameProgressRepository = GameProgressRepository(),
    val playStats: PlayStatsRepository? = null,
    val trainer: TrainerService? = null,
) : Choreographer.FrameCallback {
    private val latest = AtomicReference<PoseFrame?>(null)
    private val latestHands = AtomicReference<HandFrame?>(null)
    private var handsMissingSinceMs: Long? = null
    private var handsNoticeShown = false

    /** What the hand tracker should look for in the next camera frame, or null when no exercise needs fingers. */
    @Volatile
    var handRequest: HandRequest? = null
        private set
    private val tracker = PlayerTracker()
    private val poseSmoother = PoseSmoother()
    private val views = LinkedHashSet<GameView>()
    private var running = false
    private var lastFrameNanos = 0L
    private var lastFrameTs = Long.MIN_VALUE
    private var lastFrameReceivedMs = 0L
    private var renderFrameCounter = 0L
    internal val renderFrameId: Long get() = renderFrameCounter
    private var activeSessionKind: GameKind? = null
    private var activeSessionStartedAtMs = 0L
    private var activeSessionDurationMs = 0L

    private fun beginPlaySession(kind: GameKind) {
        flushPlaySession()
        yogaMinutes.clear()
        activeSessionKind = kind
        activeSessionStartedAtMs = System.currentTimeMillis()
        activeSessionDurationMs = 0L
    }

    /** The question about pain on the screen now; the session, or the menu, waits behind it. */
    internal var painCheck: PainCheck? = null
        private set
    private var painBefore: Int? = null

    /** A therapy session of a signed-in person starts and ends with it; nobody else has a history to keep it in. */
    private fun askBefore(kind: GameKind, s: AppSettings) {
        painBefore = null
        painCheck = if (kind.therapy && s.painCheck && trainer?.repository?.activeProfile != null) painCheck(s, null, 0L) else null
    }

    private fun askAfter(session: WorkoutSessionRecord, closing: VoiceClip?) {
        val s = settings
        painCheck = painCheck(s, session, closing?.let { it.durationMs(AppLocale.current) + PAIN_AFTER_GAP_MS } ?: 0L)
    }

    private fun painCheck(s: AppSettings, after: WorkoutSessionRecord?, leadMs: Long) = PainCheck(
        after, holdMs = (s.menuHoldSeconds * 1000).toLong(), answerMs = s.painCheckSeconds * 1000L, leadMs = leadMs,
        speak = { sound.speak(it, interrupt = true) },
    )

    private fun advancePainCheck(check: PainCheck, dtMs: Long, s: AppSettings) {
        val frame = currentFrame
        val pose = frame?.let {
            val transform = FrameTransform(GameSpace.WIDTH, GameSpace.HEIGHT, it.width.toFloat(), it.height.toFloat(), mirror = true)
            roomPlayers.filterNot { p -> p.isCoasting }.mapNotNull { p -> p.menuMotionPose(transform, s.landmarkVisibility) }
                .minByOrNull { p -> abs(p.shoulderCenter.x - GameSpace.WIDTH / 2f) }
        }
        check.advance(dtMs, pose)
        if (!check.done) return
        touchInteraction()
        painCheck = null
        publishStatus(_status.value.trackingFps)
        val score = check.score ?: return
        sound.play(SoundFx.Sfx.SELECT)
        if (check.after == null) painBefore = score else trainer?.recordPainAfter(check.after, score)
    }

    internal fun flushPlaySession(): WorkoutSessionRecord? {
        val kind = activeSessionKind ?: return null
        val duration = activeSessionDurationMs
        val startedAt = activeSessionStartedAtMs
        activeSessionKind = null
        activeSessionStartedAtMs = 0L
        activeSessionDurationMs = 0L
        playStats?.recordSession(kind, startedAt, duration)
        val played = game ?: return null
        return trainer?.recordFreeSession(kind, startedAt, duration, played.summary().scores.sum(), played.exerciseLogs(), painBefore)
    }

    private val guestMemory = CoachMemory.Session()
    private var timingSettings: AppSettings? = null
    private val yogaMinutes = mutableMapOf<GameKind, Int?>()

    /** Cache script planning across frames, never across profiles or practice sessions. */
    internal fun menuMinutes(kind: GameKind): Int? {
        if (kind != GameKind.YOGA_FLOW && kind != GameKind.ADVANCED_YOGA) return kind.minutes(settings, coachMemory)
        if (timingSettings !== settings) {
            timingSettings = settings
            yogaMinutes.clear()
        }
        return yogaMinutes.getOrPut(kind) { kind.coachedMinutes(settings, coachMemory) }
    }


    /** Which moves the person training now already had explained. */
    val coachMemory: CoachMemory get() = trainer?.coachMemory ?: guestMemory

    var currentFrame: PoseFrame? = null
        private set
    var players: List<TrackedPlayer> = emptyList()
        private set
    private var roomPlayers: List<TrackedPlayer> = emptyList()
    internal val roster = GameRoster()
    internal var rosterToastText: String? = null
        private set
    internal var rosterToastColor: Int = Color.WHITE
        private set
    internal var rosterToastMs: Long = 0L
        private set
    var game: Game? = null
        private set(value) {
            field = value
            views.forEach { it.syncGameLayer() }
        }
    internal var selectedGame = GameKind.YOGA_TRAINER
        private set
    internal val menuGestures = MenuGestures()
    internal var menuView = MenuView.GRID
        private set
    internal var gridFirstColumn = 0
        private set
    internal val gridPointer = MenuGridPointer()
    internal val explorer = MuscleExplorer(this)
    internal val exploring get() = game == null && menuView == MenuView.EXPLORER && !pickerActive && !menuSuspended
    private var practice: GuidedMove? = null

    internal fun practiceMove(move: GuidedMove) {
        if (!exploring || !move.available(person, sessions)) return
        startGameInternal(move.kind, settings, single = move)
    }

    internal fun explorerInteraction() {
        touchInteraction()
        gridPointer.reset()
    }
    /** Who trains now has a start page of their own. */
    private val person: UserProfile? get() = trainer?.repository?.activeProfile
    private var personId: String? = null

    /** The sessions to choose from: for someone with a profile only those that suit them. */
    internal val sessions: List<GameKind>
        get() {
            val person = person ?: return GameKind.entries
            val settings = settingsRepo.settings.value
            if (sessionsFor?.first !== person || sessionsFor?.second !== settings) {
                sessionsFor = person to settings
                suitable = trainer?.suitableSessions(person, settings) ?: GameKind.entries
            }
            return suitable
        }
    private var sessionsFor: Pair<UserProfile, AppSettings>? = null
    private var suitable: List<GameKind> = GameKind.entries

    /** Today's plan of the person training, for their start page; made again only when something in it may have changed. */
    internal val todayPlan: PlannedWorkout?
        get() {
            val person = person ?: return null
            val service = trainer ?: return null
            val basis = listOf(person, service.repository.activeSessions.value, settingsRepo.settings.value, LocalDate.now())
            if (basis != planBasis) {
                planBasis = basis
                plan = service.buildTodayPlan(person, settingsRepo.settings.value)
                weeks = TrainingProgress.weeks(service.repository.activeSessions.value, settings.progressWeeks, LocalDate.now(), TrainingProgress.firstDayOfWeek())
            }
            return plan
        }
    private var planBasis: List<Any> = emptyList()
    private var plan: PlannedWorkout? = null

    /** What the person trained in the last weeks, this one last, as of [todayPlan]. */
    internal var weeks: List<WeekTotals> = emptyList()
        private set
    internal val daysThisWeek: Int get() = weeks.lastOrNull()?.days ?: 0

    /** [next] trains from now on, or nobody in particular: the menu opens on the page that is theirs. */
    internal fun usePerson(next: UserProfile?) {
        if (next?.id == personId) {
            // An edit to the current profile can remove the selected level.
            if (next != null && game == null && selectedGame !in sessions) {
                selectedGame = sessions.first()
                if (menuView == MenuView.DETAIL) showAllGames()
            }
            if (menuView == MenuView.YOGA_LEVELS && yogaSessions.size < 2) showAllGames()
            return
        }
        personId = next?.id
        yogaMinutes.clear()
        explorer.clear()
        menuView = if (next == null) MenuView.GRID else MenuView.HOME
        gridFirstColumn = 0
        otherColumn = 0
        if (selectedGame !in sessions) selectedGame = sessions.first()
        gridPointer.reset()
        menuGestures.reset()
        exitTracker.reset()
        // Someone else may not answer for the last person's session; it counts as it was measured.
        trainer?.pendingCheckIn?.value?.let { if (it.profileId != personId) trainer.dismissCheckIn() }
        publishStatus(_status.value.trackingFps)
    }

    private fun say(cue: VoiceCue) {
        sound.configure(settings)
        sound.speak(cue, interrupt = true)
    }

    /** Starts today's plan of the person training. A heart patient is asked how they feel first. */
    internal fun startToday() {
        val person = person ?: return
        if (refuse(person)) return
        trainer?.clearLastAdaptation()
        if (todayPlan?.steps?.isEmpty() == true && !person.heartCare) {
            choose(MenuCard.Explorer)
            explorer.openWeek()
        } else if (person.heartCare) show(MenuView.READY, VoiceCue.HEART_READY) else beginToday()
    }

    private fun beginToday() {
        todayPlan?.let(::startPersonalSession)
    }

    /** The heart programme waits for a doctor, whoever or whatever starts it. */
    private fun refuse(person: UserProfile?): Boolean {
        if (person?.needsDoctor != true) return false
        sound.play(SoundFx.Sfx.WARNING)
        guide.answer(VoiceCue.GUIDE_HOME_DOCTOR)
        notices.post(
            Notice(
                KEY_NEEDS_DOCTOR, NoticeLevel.WARNING,
                tr("The heart programme starts once a doctor allows it. Record that in the profile.",
                    "برنامهٔ قلب بعد از اجازهٔ پزشک شروع می‌شود. این اجازه را در پروفایل ثبت کنید."),
            ),
        )
        return true
    }

    /** Someone with a heart condition does not feel well: no exercise now. */
    internal fun restToday() = show(MenuView.UNWELL, VoiceCue.HEART_UNWELL)

    /** The answer to how they feel, before the session or after stopping one. */
    internal fun answerFeeling(well: Boolean) = when {
        !well -> restToday()
        menuView == MenuView.READY -> beginToday()
        else -> showHome()
    }

    /** Leaves whatever is on the screen for the start page; a session of someone's own ends there anyway, or asks how they feel. */
    internal fun showHome() {
        val personal = game?.isPersonalSession == true
        if (game != null) stopGame()
        if (personal) return
        show(if (person == null) MenuView.GRID else if (trainer?.pendingCheckIn?.value != null) MenuView.CHECK_IN else MenuView.HOME, null)
    }

    internal fun showProgress() = show(MenuView.PROGRESS, null)

    /** Asks who trains now. */
    internal fun showPeople() {
        trainer?.repository?.showProfilePicker()
        show(MenuView.GRID, null)
    }

    /** Does what [card] stands for, whether a hand held still on it or a finger tapped it. */
    internal fun choose(card: MenuCard) {
        when (card) {
            MenuCard.Explorer -> {
                explorer.open()
                show(MenuView.EXPLORER, null)
            }
            is MenuCard.Session -> pickGame(card.kind)
            is MenuCard.YogaGroup -> showYogaLevels()
            MenuCard.Back -> showAllGames()
            is MenuCard.Person -> {
                trainer?.clearLastAdaptation()
                trainer?.repository?.selectProfile(card.profile.id)
                touchInteraction()
                sound.play(SoundFx.Sfx.SELECT)
            }
            MenuCard.Guest -> {
                trainer?.repository?.enterGuestMode()
                show(MenuView.GRID, null)
            }
            is MenuCard.Effort -> if (card.rpe == SessionRpe.PAIN) show(MenuView.PAIN_AREA, null) else checkIn(card.rpe, null)
            is MenuCard.Area -> checkIn(SessionRpe.PAIN, card.area)
        }
    }

    /** Stores how the session was. What hurts is protected from then on, but a sign from the heart ends the day. */
    private fun checkIn(rpe: SessionRpe, area: PhysicalLimitation?) {
        val heart = area == PhysicalLimitation.HEART
        trainer?.submitCheckIn(rpe, setOfNotNull(area), addPainToProfileLimitations = area != null && !heart, settingsRepo.settings.value)
        if (heart) return restToday()
        guide.first(VoiceCue.GUIDE_THANKS)
        show(MenuView.HOME, null)
    }

    /** Gives the session on its page its next length. */
    internal fun nextLength() {
        val kind = selectedGame
        if (kind.withNextLength(settings) == null) return
        val problem = settingsRepo.update { kind.withNextLength(it) ?: it }
        if (problem != null) {
            notices.error(KEY_LENGTH, problem, "settings", "next length of ${kind.name} not stored")
            return
        }
        notices.clear(KEY_LENGTH)
        touchInteraction()
        sound.play(SoundFx.Sfx.BROWSE)
        menuMinutes(kind)?.let(::spokenMinutes)?.let(guide::answer)
    }

    /** The coach's voice in the menus. */
    private var guideSaid: VoiceClip? = null
    private val guide = MenuGuide(hour = { LocalTime.now().hour }) {
        guideSaid = it
        if (BuildConfig.DEBUG) Log.d(NoticeCenter.TAG, "guide: ${it.clipId}")
        sound.speak(it, interrupt = true)
    }

    private fun guideMenu(dtMs: Long, s: AppSettings, signal: Boolean) {
        val pointing = gridActive || exploring
        val voice = sound.speaking
        val sight = GuideSight(
            someone = signal && players.any { !it.isCoasting },
            centred = if (pointing) gridPointer.controller != null else menuGestures.playerSlot != null,
            ready = if (pointing) gridPointer.armed else menuGestures.armed,
            choosing = menuGestures.active != null || gridPointer.cursor != null || exitTracker.isOverlayVisible,
            aimed = gridPointer.cell?.let { MenuGrid.cardInCell(cardColumn, it, cards) },
            otherVoice = voice != null && voice !== guideSaid,
            song = sound.playing?.spoken,
        )
        guide.advance(dtMs, if (s.voiceGuide) guidePage(s) else null, sight, GuideTuning.from(s))
    }

    private fun guidePage(s: AppSettings): GuidePage? {
        if (!menuVisible || menuSuspended || phoneBusy || painCheck != null) return null
        game?.let { return GuidePages.finished(it, backToYoga) }
        if (pickerActive) return GuidePages.people(cards.size)
        val person = person
        return when (menuView) {
            MenuView.GRID -> GuidePages.sessions(gridCards.size, canGoBack)
            MenuView.YOGA_LEVELS -> GuidePages.yogaLevels(yogaSessions)
            MenuView.EXPLORER -> GuidePage(MenuView.EXPLORER, listOf(VoiceCue.GUIDE_HOLD)) { listOf(VoiceCue.GUIDE_EXPLORER) }
            MenuView.DETAIL -> GuidePages.session(selectedGame, s, coachMemory, backToYoga, menuMinutes(selectedGame))
            MenuView.HOME -> person?.let { GuidePages.home(it, todayPlan?.takeIf { p -> p.steps.isNotEmpty() }?.estimatedMinutes) }
            MenuView.PROGRESS -> todayPlan?.let { GuidePages.progress(daysThisWeek) }
            MenuView.READY, MenuView.STOPPED -> GuidePages.question(menuView)
            MenuView.UNWELL -> GuidePages.unwell()
            MenuView.CHECK_IN -> GuidePages.checkIn()
            MenuView.PAIN_AREA -> GuidePages.painArea()
        }
    }

    /** What music goes with the menu while someone is there: on a session's page its own kind, and none where it is about how someone feels. */
    private fun menuMusic(s: AppSettings): MusicMood? = when {
        !menuVisible || !s.menuMusic || phoneBusy || painCheck != null || !guide.here -> null
        menuView == MenuView.READY || menuView == MenuView.STOPPED || menuView == MenuView.UNWELL -> null
        game == null && menuView == MenuView.DETAIL && !pickerActive -> selectedGame.musicMood
        else -> MusicMood.CALM
    }

    /** The song to name on the menu's pages. */
    internal val song: String? get() = sound.playing?.title

    private fun show(view: MenuView, cue: VoiceCue?) {
        menuPage = ArcadePage.GAMES
        menuView = view
        otherColumn = 0
        gridPointer.reset()
        menuGestures.reset()
        exitTracker.reset()
        touchInteraction()
        sound.play(SoundFx.Sfx.BROWSE)
        cue?.let(::say)
        publishStatus(_status.value.trackingFps)
    }

    /** The page asks who trains. Before there is any profile there is nobody to choose. */
    internal val pickerActive: Boolean
        get() = menuPage == ArcadePage.GAMES && game == null && hasPeople &&
            trainer?.repository?.sessionState?.value == ProfileSessionState.Choosing
    private val hasPeople get() = trainer?.repository?.profiles?.value.orEmpty().isNotEmpty()

    private val gridCards: List<MenuCard> get() = withExplorer(MenuCard.sessionsForGrid(sessions))

    private fun withExplorer(cards: List<MenuCard>): List<MenuCard> = cards.toMutableList().apply {
        add(if (isEmpty()) 0 else 1, MenuCard.Explorer)
    }
    internal val yogaSessions: List<GameKind> get() = sessions.filter { it.isYoga }
    internal val backToYoga: Boolean get() = selectedGame.isYoga && yogaSessions.size >= 2
    internal val detailSessions: List<GameKind> get() = MenuCard.detailSessions(selectedGame, sessions)

    private fun firstColumnFor(kind: GameKind): Int {
        val cards = gridCards
        val index = cards.indexOfFirst { card ->
            card is MenuCard.SessionOption && card.contains(kind)
        }
        return MenuGrid.firstColumnShowingIndex(index, gridFirstColumn, cards.size)
    }

    /** The cards a hand can point at on this page; none on pages with other controls. */
    internal val cards: List<MenuCard>
        get() = when {
            menuPage != ArcadePage.GAMES || game != null -> emptyList()
            pickerActive -> MenuCard.people(trainer?.repository?.profiles?.value.orEmpty())
            menuView == MenuView.GRID -> gridCards
            menuView == MenuView.YOGA_LEVELS -> MenuCard.yogaLevels(sessions)
            menuView == MenuView.CHECK_IN -> MenuCard.efforts(person?.heartCare == true)
            menuView == MenuView.PAIN_AREA -> MenuCard.areas(person?.heartCare == true)
            else -> emptyList()
        }
    internal val gridActive get() = cards.isNotEmpty()

    /** The first column of [cards] on the screen. The sessions keep theirs while one of them is open. */
    internal val cardColumn: Int get() = if (menuView == MenuView.GRID && !pickerActive) gridFirstColumn else otherColumn
    private var otherColumn = 0

    private val canGoBack: Boolean
        get() = !pickerActive && (exploring || game?.roundFinished == true || menuView == MenuView.DETAIL || menuView == MenuView.YOGA_LEVELS || person != null || hasPeople)

    /** Something on the phone lies over the menu, such as a profile being edited; nobody is guided or watched for gestures then. */
    internal var phoneBusy = false
        set(value) {
            if (field == value) return
            field = value
            gridPointer.reset()
            menuGestures.reset()
            exitTracker.reset()
        }
    internal var previewCapture = false
    internal val exitTracker = ExitGestureTracker()
    private val proximityGuard = ProximityGuard()
    internal val proximity: ProximitySnapshot get() = proximityGuard.snapshot
    internal var menuPage = ArcadePage.GAMES
        private set
    internal val menuSuspended get() = menuPage == ArcadePage.SETTINGS
    internal val menuVisible get() = menuSuspended || game?.roundFinished != false
    internal var simulatedInputActive = false
    internal var simulatedRosterActive = false
    internal val usesLiveRoster get() = !simulatedInputActive || simulatedRosterActive
    private var roundSettingsOverride: AppSettings? = null
    val settings: AppSettings get() = roundSettingsOverride ?: settingsRepo.settings.value

    internal val playerPaused: Boolean
        get() = usesLiveRoster && !menuVisible && roster.pausedForMissingPlayers

    val isActivelyPlaying: Boolean
        get() = !menuVisible && !playerPaused && (players.isNotEmpty() || game?.summary()?.phase != "Waiting for player")

    @Volatile
    var lastInteractionMs: Long = 0L
        private set

    var idleCloseSecondsLeft: Int? = null
        private set

    fun setIdleCloseSecondsLeft(seconds: Int?) {
        if (idleCloseSecondsLeft != seconds) {
            idleCloseSecondsLeft = seconds
            views.forEach { it.invalidate() }
        }
    }

    private fun touchInteraction() {
        lastInteractionMs = SystemClock.uptimeMillis()
    }

    private val _status = MutableStateFlow(EngineStatus())
    val status: StateFlow<EngineStatus> = _status
    private var statsStartMs = 0L
    private var statsFrames = 0

    fun submitFrame(frame: PoseFrame) {
        if (!simulatedInputActive) latest.set(frame)
    }

    internal fun submitSimulatedFrame(frame: PoseFrame) {
        latest.set(frame)
    }

    fun submitHands(frame: HandFrame) {
        if (!simulatedInputActive) latestHands.set(frame)
    }

    internal fun submitSimulatedHands(frame: HandFrame) {
        latestHands.set(frame)
    }

    /**
     * Asks for hands while the session's exercise checks fingers, and attaches the latest ones to each person's
     * wrists. When no hand has been seen for the tracking-loss tolerance, says that finger checks are paused.
     */
    private fun updateHands(current: List<TrackedPlayer>, g: Game?, s: AppSettings, now: Long, aspectRatio: Float): List<TrackedPlayer> {
        val wanted = s.fingerTracking && g != null && !menuVisible && g.wantsHands
        handRequest = if (wanted && current.isNotEmpty()) {
            HandRequest(HandTracker.Config.from(s), current.mapNotNull(::shoulderMidpoint))
        } else null
        if (!wanted || current.isEmpty()) {
            handsMissingSinceMs = null
            clearHandsNotice()
            return current
        }
        val frame = latestHands.get()?.takeIf { now - it.timestampMs <= s.handMaxAgeMs }
        val withHands = HandMatcher.attach(current, frame?.hands.orEmpty(), aspectRatio)
        if (withHands.any { it.hands.isNotEmpty() }) {
            handsMissingSinceMs = null
            clearHandsNotice()
        } else {
            val since = handsMissingSinceMs ?: now.also { handsMissingSinceMs = it }
            if (!handsNoticeShown && now - since >= s.playerLossToleranceMs) {
                handsNoticeShown = true
                notices.fallback(
                    KEY_HANDS_UNSEEN,
                    tr(
                        "Hands not seen, so finger checks are paused. Face your palms to the camera.",
                        "دست‌ها دیده نمی‌شوند؛ بررسی انگشت‌ها متوقف است. کف دست‌ها را رو به دوربین بگیرید.",
                    ),
                    "hands", "finger checks", "no hand near the wrists for ${now - since} ms", "body angle checks only",
                    mapOf("session" to g.kind.name, "frameAgeMs" to latestHands.get()?.let { now - it.timestampMs }),
                )
            }
        }
        return withHands
    }

    private fun clearHandsNotice() {
        if (!handsNoticeShown) return
        handsNoticeShown = false
        notices.clear(KEY_HANDS_UNSEEN)
    }

    private fun shoulderMidpoint(p: TrackedPlayer): Pair<Float, Float>? {
        val l = p.landmarks.getOrNull(PoseLandmarks.LEFT_SHOULDER) ?: return null
        val r = p.landmarks.getOrNull(PoseLandmarks.RIGHT_SHOULDER) ?: return null
        return (l.x + r.x) / 2f to (l.y + r.y) / 2f
    }

    fun startGame(kind: GameKind) {
        roundSettingsOverride = null
        requestStart(kind)
    }

    /** Starts an adaptive Personal Trainer or Baseline camera session for the active profile. */
    internal fun startPersonalSession(
        plan: PlannedWorkout,
        countdownOverride: Int? = null,
    ) {
        if (plan.steps.isEmpty() || refuse(trainer?.repository?.profiles?.value?.firstOrNull { it.id == plan.profileId })) return
        notices.clear(KEY_NEEDS_DOCTOR)
        val effectiveSettings = settingsRepo.settings.value.let { base ->
            base.copy(
                maxPlayers = 1,
                countdownSeconds = countdownOverride ?: base.countdownSeconds,
            )
        }
        flushPlaySession()
        roundSettingsOverride = effectiveSettings
        game?.release()
        val next = PersonalTrainerGame(
            planned = plan,
            settings = effectiveSettings,
            sound = sound,
            memory = coachMemory,
            onSessionCompleted = { record ->
                trainer?.onPersonalSessionCompleted(record, settingsRepo.settings.value)
            },
        )
        if (simulatedInputActive) {
            tracker.reset()
            poseSmoother.reset()
            roster.reset()
        }
        if (usesLiveRoster) {
            roster.startRound(1, null, currentFrame?.timestampMs ?: 0L)
        }
        rosterToastMs = 0L
        rosterToastText = null
        menuGestures.reset()
        exitTracker.reset()
        proximityGuard.reset()
        sound.stopRound()
        sound.configure(effectiveSettings)
        sound.play(SoundFx.Sfx.SELECT)
        menuPage = ArcadePage.GAMES
        menuView = MenuView.DETAIL
        game = next
        painCheck = null
        painBefore = null
        // Personal sessions record their own rich per-set history through TrainerService.
        activeSessionKind = null
        touchInteraction()
        notices.clear("game-start")
        publishStatus(_status.value.trackingFps)
    }

    /** Skips rest or ends the current set/baseline early during a Personal Trainer session. */
    fun finishPersonalStageEarly() {
        val pt = game as? PersonalTrainerGame ?: return
        pt.finishCurrentStageEarly()
        touchInteraction()
        publishStatus(_status.value.trackingFps)
    }

    private fun requestStart(kind: GameKind, starterTrackId: Int? = null) {
        val replay = practice?.takeIf { game?.roundFinished == true && it.kind == kind }
        if (replay?.available(person, sessions) == false || (replay == null && kind !in sessions)) return
        startGameInternal(kind, settings, starterTrackId, replay)
    }

    internal fun startDebugGame(
        kind: GameKind,
        roundSecondsOverride: Int? = null,
        countdownOverride: Int? = null,
        maxPlayersOverride: Int? = null,
        yogaDurationOverride: YogaDuration? = null,
    ) {
        val base = settingsRepo.settings.value
        val overridden = base.copy(
            roundSeconds = roundSecondsOverride ?: base.roundSeconds,
            countdownSeconds = countdownOverride ?: base.countdownSeconds,
            maxPlayers = maxPlayersOverride?.coerceIn(1, base.maxPlayers) ?: base.maxPlayers,
            yogaSessionDuration = yogaDurationOverride ?: base.yogaSessionDuration,
        )
        roundSettingsOverride = overridden
        startGameInternal(kind, overridden)
    }

    internal fun debugJumpMorningWorkout(exerciseName: String?, restStage: Boolean) {
        (game as? MorningWorkoutGame)?.debugJumpTo(exerciseName, restStage)
    }

    internal fun debugJumpYogaTrainer(poseName: String) {
        (game as? com.activetrainer.game.motion.YogaTrainerGame)?.debugJumpTo(poseName)
    }

    internal fun debugJumpDeskRelief(exerciseName: String?, restStage: Boolean) {
        (game as? DeskReliefGame)?.debugJumpTo(exerciseName, restStage)
    }

    internal fun debugJumpCircuit(moveName: String?, restStage: Boolean) {
        (game as? com.activetrainer.game.motion.CircuitGame)?.debugJumpTo(moveName, restStage)
    }

    /** Debug only: shows a page of demo poses (or muscle maps) in a grid, or the session again with null. */
    internal fun debugPoseGallery(page: Int?, group: String? = null, columns: Int = 4) {
        val g = game as? com.activetrainer.game.motion.CircuitGame ?: return
        if (group != null) g.galleryGroup = group
        g.galleryColumns = columns.coerceIn(1, 6)
        g.galleryPage = page
    }

    private fun startGameInternal(
        kind: GameKind,
        effectiveSettings: AppSettings,
        starterTrackId: Int? = null,
        single: GuidedMove? = null,
    ) {
        flushPlaySession()
        game?.release()
        val next = try {
            single?.practice(effectiveSettings, sound, coachMemory) ?: kind.create(effectiveSettings, sound, progress, coachMemory)
        } catch (e: RuntimeException) {
            notices.error(
                "game-start",
                tr("${kind.title} could not start. Try selecting it again.", "اجرای «${kind.title}» ممکن نشد. دوباره انتخابش کنید."),
                "session", "start failed", e,
                mapOf("session" to kind.name),
            )
            return
        }
        if (simulatedInputActive) {
            tracker.reset()
            poseSmoother.reset()
            roster.reset()
        }
        if (usesLiveRoster) {
            val maxGameSlots = effectiveTrackerMaxSlots(effectiveSettings.maxPlayers, next)
            val starter = starterTrackId?.let { id -> roomPlayers.firstOrNull { it.trackId == id } }
            roster.startRound(maxGameSlots, starter, currentFrame?.timestampMs ?: 0L)
        }
        rosterToastMs = 0L
        rosterToastText = null
        menuGestures.reset()
        exitTracker.reset()
        proximityGuard.reset()
        sound.stopRound()
        sound.configure(effectiveSettings)
        sound.play(SoundFx.Sfx.SELECT)
        practice = single
        selectedGame = kind
        menuPage = ArcadePage.GAMES
        menuView = MenuView.DETAIL
        gridFirstColumn = firstColumnFor(kind)
        game = next
        beginPlaySession(kind)
        askBefore(kind, effectiveSettings)
        touchInteraction()
        notices.clear("game-start")
        publishStatus(_status.value.trackingFps)
    }

    fun stopGame() {
        val stopped = flushPlaySession()
        val left = game as? PersonalTrainerGame
        val leaveYoga = game != null && left == null && practice == null && backToYoga
        if (practice != null && selectedGame !in sessions) selectedGame = sessions.first()
        practice = null
        painCheck = null
        menuView = when {
            left != null && person != null -> MenuView.HOME
            leaveYoga -> MenuView.YOGA_LEVELS
            else -> MenuView.GRID
        }
        otherColumn = 0
        gridPointer.reset()
        game?.release()
        roundSettingsOverride = null
        game = null
        roster.reset()
        rosterToastMs = 0L
        rosterToastText = null
        touchInteraction()
        proximityGuard.reset()
        sound.stopRound()
        menuGestures.reset()
        exitTracker.reset()
        // Someone who stops early may well be stopping because it hurts.
        if (stopped != null && painBefore != null) askAfter(stopped, null)
        if (left != null && person != null) {
            if (left.plan.heart && left.underWay) show(MenuView.STOPPED, VoiceCue.HEART_READY)
            else if (trainer?.pendingCheckIn?.value != null) show(MenuView.CHECK_IN, null)
        }
        publishStatus(_status.value.trackingFps)
    }

    fun selectGame(kind: GameKind) = openGame(kind, SoundFx.Sfx.BROWSE)

    internal fun pickGame(kind: GameKind) = openGame(kind, SoundFx.Sfx.SELECT)

    private fun openGame(kind: GameKind, sfx: SoundFx.Sfx) {
        if (kind !in sessions) return
        gridPointer.reset()
        menuPage = ArcadePage.GAMES
        menuView = MenuView.DETAIL
        selectedGame = kind
        gridFirstColumn = firstColumnFor(kind)
        if (game?.roundFinished == true) {
            game?.release()
            game = null
        }
        touchInteraction()
        menuGestures.reset()
        sound.configure(settings)
        sound.play(sfx)
        publishStatus(_status.value.trackingFps)
    }

    internal fun showAllGames() {
        if (game != null) stopGame()
        menuPage = ArcadePage.GAMES
        menuView = MenuView.GRID
        gridFirstColumn = firstColumnFor(selectedGame)
        gridPointer.reset()
        menuGestures.reset()
        touchInteraction()
        sound.play(SoundFx.Sfx.BROWSE)
        publishStatus(_status.value.trackingFps)
    }

    internal fun showYogaLevels() {
        if (game != null) stopGame()
        if (yogaSessions.size < 2) return showAllGames()
        gridFirstColumn = firstColumnFor(yogaSessions.first())
        show(MenuView.YOGA_LEVELS, null)
    }

    internal fun leaveDetail() {
        if (backToYoga) showYogaLevels() else showAllGames()
    }

    internal fun scrollGrid(columns: Int) {
        touchInteraction()
        if (columns == 0 || !MenuGrid.canScroll(cards.size)) return
        if (menuView == MenuView.GRID && !pickerActive) gridFirstColumn += columns else otherColumn += columns
        gridPointer.clearPoint()
        sound.play(SoundFx.Sfx.BROWSE)
    }

    internal fun openSettings() {
        if (menuSuspended) return
        changePage(ArcadePage.SETTINGS)
    }

    internal fun closeSettings() {
        if (menuSuspended) changePage(ArcadePage.GAMES)
    }

    internal fun goBackInMenu() {
        when {
            menuSuspended -> closeSettings()
            !canGoBack -> Unit
            exploring -> if (!explorer.back()) showAllGames()
            game?.isPersonalSession == true -> showHome()
            game?.roundFinished == true || menuView == MenuView.DETAIL -> leaveDetail()
            menuView == MenuView.YOGA_LEVELS -> showAllGames()
            person == null || menuView == MenuView.HOME -> showPeople()
            menuView == MenuView.PAIN_AREA -> show(MenuView.CHECK_IN, null)
            menuView == MenuView.CHECK_IN -> {
                trainer?.dismissCheckIn()
                show(MenuView.HOME, null)
            }
            else -> showHome()
        }
    }

    private fun changePage(page: ArcadePage) {
        menuPage = page
        gridPointer.reset()
        menuGestures.reset()
        exitTracker.reset()
        touchInteraction()
        publishStatus(_status.value.trackingFps)
        views.forEach { it.invalidate() }
    }

    /** Where [frame] is on the screen, moved aside while a session with a wide panel runs. */
    fun transformFor(frame: PoseFrame) = FrameTransform(
        GameSpace.WIDTH, GameSpace.HEIGHT, frame.width.toFloat(), frame.height.toFloat(), settings.mirrorView,
        shiftX = if (menuVisible) 0f else game?.cameraShift ?: 0f,
    )

    /** [frame] centred, for telling people apart by where they stand in the room. */
    private fun roomTransform(frame: PoseFrame) =
        FrameTransform(GameSpace.WIDTH, GameSpace.HEIGHT, frame.width.toFloat(), frame.height.toFloat(), settings.mirrorView)

    internal fun attach(view: GameView) {
        views += view
        if (!running) {
            running = true
            lastFrameNanos = 0L
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    internal fun detach(view: GameView) {
        views -= view
        if (views.isEmpty() && running) {
            running = false
            lastFrameReceivedMs = 0L
            rosterToastMs = 0L
            rosterToastText = null
            menuGestures.reset()
            exitTracker.reset()
            proximityGuard.reset()
            sound.stopRound()
            flushPlaySession()
            Choreographer.getInstance().removeFrameCallback(this)
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dtMs = if (lastFrameNanos == 0L) 16L else frameDeltaMs(lastFrameNanos, frameTimeNanos).coerceIn(0L, MAX_STEP_MS)
        lastFrameNanos = frameTimeNanos
        val s = settings
        sound.configure(s)
        DemoFigure.enabled = s.figure3d
        DemoFigure.choose(settingsRepo.settings.value.coach)
        DemoFigure.handCloseUp = s.handCloseUp
        DemoFigure.arrows = s.demoArrows
        DemoFigure.closeUps = s.demoCloseUp
        DemoFigure.comparison = s.demoRightWrong
        DemoFigure.anatomyStyle = s.anatomyStyle
        DemoFigure.showMuscles = s.showMuscles
        val now = SystemClock.uptimeMillis()
        if (rosterToastMs > 0L) {
            rosterToastMs = (rosterToastMs - dtMs).coerceAtLeast(0L)
            if (rosterToastMs == 0L) rosterToastText = null
        }

        val frame = latest.get()
        val freshFrame = frame != null && frame.timestampMs > lastFrameTs
        val signalGraceMs = (s.playerSignalGapSeconds * 1000).toLong()
        if (frame != null && freshFrame) {
            lastFrameTs = frame.timestampMs
            lastFrameReceivedMs = now
            currentFrame = frame
            val liveRound = usesLiveRoster && !menuVisible
            val trackerMax = when {
                !usesLiveRoster -> effectiveTrackerMaxSlots(s.maxPlayers, game)
                !liveRound -> s.maxPlayers
                s.poseBackend == PoseBackend.MEDIAPIPE -> PoseTracker.mediaPipeCandidateLimit(s.maxPlayers)
                else -> PoseTracker.yoloCandidateLimit(s.maxPlayers)
            }
            val reservedIds = when {
                !usesLiveRoster -> emptySet()
                !menuVisible -> roster.reservedTrackIds + roster.pendingTrackIds
                else -> {
                    val confirming = menuGestures.playerSlot.takeIf { menuGestures.active == MenuGesture.CONFIRM }
                    roster.reservedTrackIds + listOfNotNull(confirming)
                }
            }
            val tracked = tracker.assign(
                poses = frame.poses,
                maxSlots = trackerMax,
                minTorsoHeight = s.minPlayerTorsoHeight,
                maxTorsoHeight = s.maxPlayerTorsoHeight,
                aspectRatio = frame.width.toFloat() / frame.height.coerceAtLeast(1),
                timestampMs = frame.timestampMs,
                preferSmallerBodies = s.prioritizeSmallerBodies,
                joinZoneHalfWidth = s.playerJoinZonePercent / 200f,
                joinMinVisibility = s.landmarkVisibility,
                reservedTrackIds = reservedIds,
                appearances = frame.appearances,
                lockPercent = s.playerLockPercent,
                signalGraceMs = signalGraceMs,
                localRecoveryMs = s.playerLossToleranceMs,
                trackSpectators = liveRound,
                recoverableTrackIds = if (liveRound) roster.reservedTrackIds else emptySet(),
            )
            poseSmoother.beta = s.motionResponse
            roomPlayers = if (usesLiveRoster) poseSmoother.smooth(tracked, frame.timestampMs) else tracked
            statsFrames++
        }

        val currentGame = game
        val aspectRatio = currentFrame?.let { it.width.toFloat() / it.height.coerceAtLeast(1) } ?: (16f / 9f)
        val wasPlayerPaused = playerPaused
        if (currentGame == null || currentGame.roundFinished || !usesLiveRoster || menuSuspended) {
            players = roomPlayers
        } else {
            val rosterUpdate = roster.update(
                dtMs = dtMs,
                timestampMs = currentFrame?.timestampMs ?: now,
                roomPlayers = if (now - lastFrameReceivedMs <= signalGraceMs) roomPlayers else emptyList(),
                transform = currentFrame?.let(::roomTransform),
                landmarkVisibility = s.landmarkVisibility,
                eliminatedGameSlots = emptySet(),
                configuredLimit = s.maxPlayers,
                pauseOnAllMissing = s.pauseWhenPlayerLeaves,
                absencePauseMs = s.playerLossToleranceMs,
            )
            players = rosterUpdate.activePlayers
            if (rosterUpdate.pausedNow) {
                if (s.soundOn) sound.play(SoundFx.Sfx.WARNING)
                sound.speak(VoiceCue.PAUSED_RAISE_HAND, interrupt = true, allowDuringPause = true)
            }
            for (slot in rosterUpdate.joinedSlots) {
                if (s.soundOn) sound.play(SoundFx.Sfx.POWERUP)
                rosterToastText = tr(
                    "★ PLAYER ${slot + 1} JOINED! ★",
                    "★ ${AppLocale.playerLabel(slot)} وارد تمرین شد! ★",
                )
                rosterToastColor = Palette.player(slot)
                rosterToastMs = 2_000L
            }
            for (slot in rosterUpdate.resumedSlots) {
                if (s.soundOn) sound.play(SoundFx.Sfx.GO)
                rosterToastText = tr(
                    "★ PLAYER ${slot + 1} RESUMED! ★",
                    "★ ${AppLocale.playerLabel(slot)} به تمرین برگشت! ★",
                )
                rosterToastColor = Palette.player(slot)
                rosterToastMs = 2_000L
            }
        }

        players = updateHands(players, game, s, now, aspectRatio)

        val g = game
        val finishedBeforeUpdate = g?.roundFinished == true
        val inActiveGame = g != null && !finishedBeforeUpdate && !menuSuspended
        val wasPaused = proximityGuard.snapshot.isGamePaused
        val prox = proximityGuard.evaluate(
            dtMs = dtMs,
            enabled = s.pauseWhenTooClose && s.closestDepthPercent > 0 && s.maxPlayerTorsoHeight.isFinite(),
            inActiveGame = inActiveGame,
            players = players,
            rawPoses = if (now - lastFrameReceivedMs <= signalGraceMs) currentFrame?.poses.orEmpty() else emptyList(),
            maxTorsoHeight = s.maxPlayerTorsoHeight,
            aspectRatio = aspectRatio,
        )
        if (s.soundOn) {
            if (prox.playWarningCue) sound.play(SoundFx.Sfx.WARNING)
            if (prox.playResumeCue) sound.play(SoundFx.Sfx.GO)
        }
        if (!wasPaused && prox.isGamePaused) {
            sound.speak(VoiceCue.STEP_BACK, interrupt = true, allowDuringPause = true)
        } else if (prox.playResumeCue) {
            sound.speak(VoiceCue.SAFE_DISTANCE, interrupt = true, allowDuringPause = true)
            g?.resumed(VoiceCue.SAFE_DISTANCE)
        }
        val waitingForFirstJoin = usesLiveRoster && !menuVisible && roster.waitingForFirstPlayer
        val holdingForMissingPlayers = usesLiveRoster && !menuVisible && s.pauseWhenPlayerLeaves &&
            !roster.waitingForFirstPlayer && !roster.hasActivePlayers
        val pausedByAbsence = playerPaused || holdingForMissingPlayers
        val asking = painCheck
        if (asking != null) {
            if (!prox.isGamePaused && !menuSuspended) advancePainCheck(asking, dtMs, s)
            if (finishedBeforeUpdate) g.animateResults(dtMs)
        } else if (g != null && !prox.isGamePaused && !waitingForFirstJoin && !pausedByAbsence && !menuSuspended) {
            try {
                if (finishedBeforeUpdate) g.animateResults(dtMs)
                else {
                    g.update(dtMs, players, currentFrame?.let(::transformFor), s)
                    activeSessionDurationMs += dtMs
                }
            } catch (e: RuntimeException) {
                notices.error(
                    "game-crash",
                    tr("${g.kind.title} hit a problem and was stopped.", "تمرین «${g.kind.title}» با مشکل مواجه شد و متوقف گردید."),
                    "session", "update failed", e, mapOf("session" to g.kind.name),
                )
                stopGame()
            }
            if (!finishedBeforeUpdate && g.roundFinished) {
                flushPlaySession()?.takeIf { g.kind.therapy && s.painCheck }?.let { askAfter(it, g.closingLine) }
                roster.reset()
                menuGestures.reset()
                exitTracker.reset()
                publishStatus(_status.value.trackingFps)
            }
        }
        if (asking == null && g != null && waitingForFirstJoin && !finishedBeforeUpdate && !prox.isGamePaused && !menuSuspended) g.waitForPerson(dtMs, s)
        if (wasPaused != prox.isGamePaused || wasPlayerPaused != playerPaused) {
            publishStatus(_status.value.trackingFps)
        }
        if (menuVisible) {
            if (!menuSuspended && !phoneBusy && asking == null) {
                if (canGoBack) {
                    updateExitGesture(frame, freshFrame, now, s, fromMenu = true)
                } else exitTracker.reset()
                if (!exitTracker.isOverlayVisible) updateMenu(frame, freshFrame, now, s)
            }
        } else {
            updateExitGesture(frame, freshFrame, now, s)
        }
        guideMenu(dtMs, s, signal = now - lastFrameReceivedMs <= signalGraceMs)
        val mood = game?.currentMusicMood ?: menuMusic(s)
        sound.setMusicPaused(prox.isGamePaused || playerPaused || menuSuspended)
        sound.setBackgroundPlaylist(mood?.let { s.musicStyle.resolve(it).playlist }.orEmpty())
        renderFrameCounter++
        val hasTvDisplay = views.size > 1 && views.any { it.isTvPresentation }
        val redrawPhoneMirror = !hasTvDisplay || menuVisible || (renderFrameCounter % 3L == 0L)
        // Render TV presentation first so its full-resolution 3D figure bitmaps can be reused by the phone mirror.
        for (v in views) {
            if (v.isTvPresentation) v.invalidate()
        }
        if (redrawPhoneMirror) {
            for (v in views) {
                if (!v.isTvPresentation) v.invalidate()
            }
        }

        if (statsStartMs == 0L) statsStartMs = now
        if (now - statsStartMs >= STATS_WINDOW_MS) {
            publishStatus(statsFrames * 1000f / (now - statsStartMs))
            statsFrames = 0
            statsStartMs = now
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun updateMenu(frame: PoseFrame?, fresh: Boolean, now: Long, settings: AppSettings) {
        val graceSeconds = if (menuGestures.active == MenuGesture.CONFIRM) {
            settings.menuRaiseGraceSeconds
        } else settings.menuTrackingGraceSeconds
        val gapMs = (graceSeconds * 1000).toLong()
        if (frame == null || lastFrameReceivedMs == 0L || now - lastFrameReceivedMs > gapMs) {
            menuGestures.reset()
            gridPointer.reset()
            return
        }
        if (!fresh) return

        val transform = FrameTransform(GameSpace.WIDTH, GameSpace.HEIGHT, frame.width.toFloat(), frame.height.toFloat(), mirror = true)
        if (gridActive || exploring) {
            updateGrid(frame, transform, settings, gapMs)
            return
        }
        val reach = settings.menuReachPercent / 100f
        val candidates = players.mapNotNull { player ->
            if (player.isCoasting) return@mapNotNull null
            val pose = player.menuMotionPose(transform, settings.landmarkVisibility) ?: return@mapNotNull null
            val gesture = pose.menuGesture(
                reach,
                currentActive = if (player.trackId == menuGestures.playerSlot) menuGestures.active else null,
                leftReachFraction = settings.menuLeftReachPercent / 100f,
                rightReachFraction = settings.menuRightReachPercent / 100f,
            ) ?: return@mapNotNull null
            MenuCandidate(player.trackId, gesture, abs(pose.shoulderCenter.x - GameSpace.WIDTH / 2f), player)
        }
        val (slot, command) = menuGestures.advanceCandidates(
            candidates, frame.timestampMs, (settings.menuHoldSeconds * 1000).toLong(), gapMs,
            centerRadius = GameSpace.WIDTH * settings.menuCenterWidthPercent / 200f,
        ) ?: return
        when (command) {
            MenuGesture.CONFIRM -> when {
                menuSuspended -> Unit
                game?.isPersonalSession == true -> showHome()
                else -> when (menuView) {
                    MenuView.DETAIL -> requestStart(selectedGame, starterTrackId = slot)
                    MenuView.GRID -> Unit
                    MenuView.EXPLORER -> Unit
                    MenuView.HOME -> startToday()
                    MenuView.READY, MenuView.STOPPED -> answerFeeling(well = true)
                    MenuView.YOGA_LEVELS, MenuView.UNWELL, MenuView.PROGRESS, MenuView.CHECK_IN, MenuView.PAIN_AREA -> Unit
                }
            }
            MenuGesture.PREVIOUS -> when {
                game?.isPersonalSession == true || menuView == MenuView.UNWELL || menuView == MenuView.PROGRESS -> showHome()
                menuView == MenuView.READY || menuView == MenuView.STOPPED -> answerFeeling(well = false)
                game?.roundFinished == true || menuView == MenuView.DETAIL -> leaveDetail()
                else -> showAllGames()
            }
            MenuGesture.NEXT -> when {
                game != null -> Unit
                menuView == MenuView.HOME -> showProgress()
                menuView == MenuView.DETAIL -> nextLength()
            }
            else -> Unit
        }
    }

    private fun updateGrid(frame: PoseFrame, transform: FrameTransform, settings: AppSettings, gapMs: Long) {
        val candidates = players.mapNotNull { player ->
            if (player.isCoasting) return@mapNotNull null
            val pose = player.menuMotionPose(transform, settings.landmarkVisibility) ?: return@mapNotNull null
            GridCandidate(player.trackId, pose, abs(pose.shoulderCenter.x - GameSpace.WIDTH / 2f))
        }
        val tuning = GridTuning(
            columnFraction = settings.menuGridColumnPercent / 100f,
            rowFraction = settings.menuGridRowPercent / 100f,
            aimToleranceFraction = settings.menuGridAimTolerancePercent / 100f,
            holdMs = (settings.menuGridHoldSeconds * 1000).toLong(),
            gapMs = gapMs,
            neutralMs = (settings.menuGridNeutralSeconds * 1000).toLong(),
            centerRadius = GameSpace.WIDTH * settings.menuCenterWidthPercent / 200f,
            scrollReachFraction = settings.menuGridScrollReachPercent / 100f,
            scrollHoldMs = (settings.menuGridScrollHoldSeconds * 1000).toLong(),
            scrollCooldownMs = (settings.menuGridScrollCooldownSeconds * 1000).toLong(),
            canScroll = MenuGrid.canScroll(cards.size),
            targetAt = if (exploring) explorer::targetAt else null,
            rowSplitFraction = settings.menuGridRowSplitPercent / 100f,
            filled = (0 until MenuGrid.CELLS).filter { MenuGrid.cardInCell(cardColumn, it, cards) != null }.toSet(),
        )
        when (val command = gridPointer.advance(candidates, frame.timestampMs, tuning)) {
            is GridCommand.Pick -> if (exploring) explorer.activate(command.cell)
                else MenuGrid.cardInCell(cardColumn, command.cell, cards)?.let(::choose)
            is GridCommand.Scroll -> scrollGrid(command.columns)
            null -> Unit
        }
    }

    internal fun browseGames(direction: Int) {
        if (gridActive) {
            scrollGrid(direction)
            return
        }
        if (menuView != MenuView.DETAIL) return
        val siblings = detailSessions
        if (siblings.size <= 1 || selectedGame !in siblings) return
        selectedGame = siblings[(siblings.indexOf(selectedGame) + direction).mod(siblings.size)]
        gridFirstColumn = firstColumnFor(selectedGame)
        game?.release()
        game = null
        touchInteraction()
        sound.play(SoundFx.Sfx.BROWSE)
        publishStatus(_status.value.trackingFps)
    }

    private fun publishStatus(fps: Float) {
        val g = game
        val pt = g as? PersonalTrainerGame
        val stageAction = if (pt != null && !pt.roundFinished) {
            when {
                pt.currentStage == TrainerStage.REST -> tr("Skip rest ⏭", "رد استراحت ⏭")
                pt.currentStepMode is PlannedStepMode.BaselineReps ||
                    pt.currentStepMode is PlannedStepMode.BaselineHold -> tr("Done · Next →", "کافیست · بعدی ←")
                pt.currentStepMode is PlannedStepMode.RepTarget ||
                    pt.currentStepMode is PlannedStepMode.HoldTarget -> tr("End set ✓", "پایان ست ✓")
                else -> tr("Next step ⏭", "گام بعدی ⏭")
            }
        } else null
        _status.value = EngineStatus(
            trackingFps = fps,
            latencyMs = currentFrame?.latencyMs ?: 0,
            playersSeen = players.size,
            game = g?.kind,
            personalSessionTitle = if (g?.isPersonalSession == true) g.sessionTitle else null,
            personalStageActionLabel = stageAction,
            summary = g?.summary(),
            selectedGame = selectedGame,
            proximityPaused = proximity.isGamePaused,
            playerPaused = playerPaused,
            menuPage = menuPage,
            canGoBackInMenu = menuVisible && canGoBack,
            askingPain = painCheck != null,
            menuView = menuView,
        )
    }

    private fun updateExitGesture(frame: PoseFrame?, fresh: Boolean, now: Long, settings: AppSettings, fromMenu: Boolean = false) {
        if (!settings.exitGestureEnabled || menuSuspended) {
            exitTracker.reset()
            return
        }
        val gapMs = ExitGestureTracker.DROPOUT_TOLERANCE_MS
        if (frame == null || lastFrameReceivedMs == 0L || now - lastFrameReceivedMs > gapMs) {
            exitTracker.reset()
            return
        }
        if (!fresh) return

        val transform = transformFor(frame)
        val candidates = if (players.isNotEmpty() || fromMenu) {
            players
        } else {
            roomPlayers.filter { !it.isCoasting && it.canEnroll }
        }
        val matched = candidates.filter { player ->
            !player.isCoasting && player.menuMotionPose(transform, settings.landmarkVisibility)
                ?.let { pose ->
                    (!fromMenu || abs(pose.shoulderCenter.x - GameSpace.WIDTH / 2f) <= GameSpace.WIDTH * settings.menuCenterWidthPercent / 200f) &&
                        pose.isCrossedArmsExit(settings.exitPoseTolerancePercent / 100f, handsMeet = !fromMenu && game?.handsMeet == true)
                } == true
        }
        val preferredSlot = matched.firstOrNull { it.trackId == exitTracker.playerSlot }?.trackId
            ?: matched.minByOrNull { it.slot }?.trackId
        if (exitTracker.advance(preferredSlot, frame.timestampMs, (settings.exitHoldSeconds * 1000).toLong())) {
            sound.play(SoundFx.Sfx.SELECT)
            if (fromMenu) goBackInMenu() else stopGame()
        }
    }

    private companion object {
        const val MAX_STEP_MS = 100L
        const val STATS_WINDOW_MS = 500L
        const val KEY_HANDS_UNSEEN = "hands-unseen"
        const val PAIN_AFTER_GAP_MS = 700L
        const val KEY_NEEDS_DOCTOR = "needs-doctor"
        const val KEY_LENGTH = "session-length"
    }
}

internal fun frameDeltaMs(previousNs: Long, currentNs: Long): Long =
    currentNs / 1_000_000L - previousNs / 1_000_000L

internal fun effectiveTrackerMaxSlots(settingsMaxPlayers: Int, activeGame: Game?): Int {
    if (activeGame == null || activeGame.roundFinished) return settingsMaxPlayers
    val kindLimit = activeGame.kind.playerLimit(settingsMaxPlayers)
    val gameSlots = activeGame.summary().scores.size
    return if (gameSlots > 0) minOf(kindLimit, gameSlots) else kindLimit
}

/** The menu's pages. */
enum class MenuView {
    EXPLORER,
    /** All sessions. */
    GRID,

    /** The yoga levels (Beginner, Intermediate, Advanced). */
    YOGA_LEVELS,

    /** One session. */
    DETAIL,

    /** The start page of the person training, with today's plan. */
    HOME,

    /** How much that person trained lately. */
    PROGRESS,

    /** Asks how a session of theirs was, and where it hurt. */
    CHECK_IN, PAIN_AREA,

    /** Asks a heart patient how they feel, before the session or after they stopped one. */
    READY, STOPPED,

    /** They do not feel well: what to do now. */
    UNWELL,
}
