package com.activetrainer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.activetrainer.ActiveTrainerApp
import com.activetrainer.BuildConfig
import com.activetrainer.core.Notice
import com.activetrainer.core.NoticeLevel
import com.activetrainer.display.TvDisplayController.TvState
import com.activetrainer.game.ArcadePage
import com.activetrainer.game.EngineStatus
import com.activetrainer.game.GameKind
import com.activetrainer.game.GameView
import com.activetrainer.game.MenuView
import com.activetrainer.audio.CoachVoice
import com.activetrainer.audio.VoiceCue
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.pose.CameraController
import com.activetrainer.pose.PoseTracker
import com.activetrainer.settings.DeskReliefDuration
import com.activetrainer.settings.KneeCareDuration
import com.activetrainer.settings.WorkoutDuration
import com.activetrainer.settings.YogaDuration
import com.activetrainer.trainer.PhysicalLimitation
import com.activetrainer.trainer.ProfileSessionState
import com.activetrainer.trainer.TrainingProgress
import com.activetrainer.trainer.UserProfile
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate
import java.util.Locale

@Composable
fun AppRoot(
    app: ActiveTrainerApp,
    permission: StateFlow<CameraPermission>,
    cameraStatus: StateFlow<CameraController.Status>,
    trackerStatus: StateFlow<PoseTracker.Status>,
    tvState: StateFlow<TvState>,
    onRequestPermission: () -> Unit,
    simStatus: StateFlow<Boolean>? = null,
    onToggleSim: (() -> Unit)? = null,
) {
    val perm by permission.collectAsStateWithLifecycle()
    val menu by app.engine.status.collectAsStateWithLifecycle()
    val currentSettings by app.settings.settings.collectAsStateWithLifecycle()
    val sessionState by app.trainer.repository.sessionState.collectAsStateWithLifecycle()
    val profiles by app.trainer.repository.profiles.collectAsStateWithLifecycle()
    val lastProfileId by app.trainer.repository.lastProfileId.collectAsStateWithLifecycle()
    val activeSessions by app.trainer.repository.activeSessions.collectAsStateWithLifecycle()
    val pendingCheckIn by app.trainer.pendingCheckIn.collectAsStateWithLifecycle()
    val lastAdaptation by app.trainer.lastAdaptation.collectAsStateWithLifecycle()

    var editingProfile by remember { mutableStateOf<UserProfile?>(null) }
    var creatingProfile by remember { mutableStateOf(false) }
    var showDetails by rememberSaveable { mutableStateOf(false) }

    val toggleLanguage: () -> Unit = {
        val next = if (currentSettings.language == AppLanguage.PERSIAN) AppLanguage.ENGLISH else AppLanguage.PERSIAN
        app.settings.update { it.copy(language = next) }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (perm == CameraPermission.DENIED) {
            PermissionScreen(onRequestPermission)
        } else {
            val inActiveSession = menu.game != null || menu.askingPain
            val activeProfile = (sessionState as? ProfileSessionState.Active)?.profile
            val home = activeProfile != null && menu.menuView == MenuView.HOME
            val simpleHome = currentSettings.largeText && !showDetails
            BackHandler(enabled = !inActiveSession && home && currentSettings.largeText && showDetails) { showDetails = false }
            BackHandler(enabled = menu.menuPage == ArcadePage.GAMES && menu.canGoBackInMenu) { app.engine.goBackInMenu() }
            Box(Modifier.fillMaxSize()) {
                when {
                    // Any running camera session (Personal Trainer, Baseline, or Free Session) runs full-screen in HomeScreen.
                    inActiveSession || sessionState == ProfileSessionState.Guest || (activeProfile != null && !home) -> {
                        HomeScreen(
                            app = app,
                            cameraStatus = cameraStatus,
                            trackerStatus = trackerStatus,
                            tvState = tvState,
                            onOpenSettings = app.engine::openSettings,
                            activeProfile = activeProfile,
                            onReturnToTrainer = {
                                app.engine.showHome()
                                if (activeProfile == null) app.trainer.repository.showProfilePicker()
                            },
                            simStatus = simStatus,
                            onToggleSim = onToggleSim,
                        )
                    }

                    activeProfile != null -> {
                        val todayPlan = remember(activeProfile, activeSessions, currentSettings) {
                            app.trainer.buildTodayPlan(activeProfile, currentSettings)
                        }
                        val switchProfile = {
                            showDetails = false
                            app.trainer.clearLastAdaptation()
                            app.trainer.repository.showProfilePicker()
                        }
                        if (simpleHome) PersonalHomeScreen(
                            profile = activeProfile,
                            todayPlan = todayPlan,
                            daysThisWeek = remember(activeSessions, currentSettings.language) {
                                TrainingProgress.weeks(activeSessions, 1, LocalDate.now(), TrainingProgress.firstDayOfWeek()).single().days
                            },
                            lastAdaptation = lastAdaptation,
                            onStart = app.engine::startToday,
                            onSessions = app.engine::showAllGames,
                            onDetails = { showDetails = true },
                            onEditProfile = { editingProfile = activeProfile },
                            onSwitchProfile = switchProfile,
                        ) else TrainerDashboardScreen(
                            profile = activeProfile,
                            todayPlan = todayPlan,
                            onBack = if (currentSettings.largeText) ({ showDetails = false }) else null,
                            history = activeSessions,
                            lastAdaptation = lastAdaptation,
                            settings = currentSettings,
                            onStartToday = app.engine::startToday,
                            onStartBaseline = {
                                app.trainer.clearLastAdaptation()
                                val baseline = app.trainer.buildBaselinePlan(activeProfile, currentSettings)
                                app.engine.startPersonalSession(baseline)
                            },
                            onOpenFreeSessions = app.engine::showAllGames,
                            onSwitchProfile = switchProfile,
                            onEditProfile = { editingProfile = activeProfile },
                            onOpenSettings = app.engine::openSettings,
                            onToggleLanguage = toggleLanguage,
                            onDismissAdaptation = app.trainer::clearLastAdaptation,
                        )
                    }

                    else -> {
                        ProfilePickerScreen(
                            profiles = profiles,
                            lastProfileId = lastProfileId,
                            language = currentSettings.language,
                            onToggleLanguage = toggleLanguage,
                            onSelectProfile = { p ->
                                app.trainer.clearLastAdaptation()
                                app.trainer.repository.selectProfile(p.id)
                            },
                            onCreateProfile = { creatingProfile = true },
                            onEditProfile = { p -> editingProfile = p },
                            onContinueAsGuest = {
                                app.trainer.repository.enterGuestMode()
                            },
                            onOpenSettings = app.engine::openSettings,
                        )
                    }
                }

                // Post-session 1-tap RPE / pain check-in overlay
                pendingCheckIn?.let { pending ->
                    TrainerCheckInOverlay(
                        pending = pending,
                        heartCare = profiles.any { it.id == pending.profileId && it.heartCare },
                        onSubmit = { rpe, pain, addLim ->
                            app.trainer.submitCheckIn(rpe, pain, addLim, currentSettings)
                            app.engine.showHome()
                            if (PhysicalLimitation.HEART in pain) app.engine.restToday()
                        },
                        onSkip = {
                            app.trainer.dismissCheckIn()
                            app.engine.showHome()
                        },
                    )
                }

                // Full-screen profile creation / editor
                if (creatingProfile || editingProfile != null) {
                    ProfileEditorScreen(
                        existing = editingProfile,
                        everyone = app.settings.everyone,
                        onSave = { draft, photo ->
                            val err = app.trainer.saveProfile(draft, selectAfterSave = true, storePhoto = photo?.let { { app.photos.save(it) } })
                            if (err == null) {
                                creatingProfile = false
                                editingProfile = null
                            }
                            err
                        },
                        onTryVoice = { settings ->
                            CoachVoice.use(settings.coachVoice, settings.voiceSpeedPercent)
                            app.sound.configure(settings)
                            app.sound.speak(VoiceCue.VOICE_SAMPLE, interrupt = true)
                        },
                        onDelete = editingProfile?.let { existing ->
                            { id ->
                                app.trainer.repository.deleteProfile(id)
                                editingProfile = null
                            }
                        },
                        onCancel = {
                            app.settings.restoreVoice()
                            creatingProfile = false
                            editingProfile = null
                        },
                    )
                }

                if (menu.menuPage == ArcadePage.SETTINGS) {
                    Surface(Modifier.fillMaxSize()) {
                        SettingsScreen(app.settings, app.playStats, onBack = app.engine::closeSettings)
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionScreen(onRequestPermission: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            tr("Active Trainer needs the camera", "اکتیو ترینر به دوربین نیاز دارد"),
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            tr(
                "The camera tracks your body alignment and workout reps. Video is processed on this phone only and is never saved or uploaded.",
                "دوربین فرم بدن و تکرار تمرین‌ها را ردیابی می‌کند. ویدیو فقط روی همین گوشی پردازش می‌شود و هرگز ذخیره یا ارسال نمی‌گردد.",
            ),
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRequestPermission) { Text(tr("Allow camera", "اجازه دسترسی به دوربین")) }
    }
}

@Composable
private fun HomeScreen(
    app: ActiveTrainerApp,
    cameraStatus: StateFlow<CameraController.Status>,
    trackerStatus: StateFlow<PoseTracker.Status>,
    tvState: StateFlow<TvState>,
    onOpenSettings: () -> Unit,
    activeProfile: UserProfile?,
    onReturnToTrainer: () -> Unit,
    simStatus: StateFlow<Boolean>? = null,
    onToggleSim: (() -> Unit)? = null,
) {
    val tv by tvState.collectAsStateWithLifecycle()
    val cam by cameraStatus.collectAsStateWithLifecycle()
    val trk by trackerStatus.collectAsStateWithLifecycle()
    val engine by app.engine.status.collectAsStateWithLifecycle()
    val notices by app.notices.items.collectAsStateWithLifecycle()
    val currentSettings by app.settings.settings.collectAsStateWithLifecycle()
    val simRunning = if (simStatus != null) simStatus.collectAsStateWithLifecycle().value else false
    var panelHidden by rememberSaveable { mutableStateOf(true) }
    // The questions to a heart patient have the screen to themselves.
    val asking = engine.game == null && engine.menuView in setOf(MenuView.READY, MenuView.STOPPED, MenuView.UNWELL)
    val showPanel = (tv.connected || !panelHidden) && !asking
    val toggleLanguage: () -> Unit = {
        val next = if (currentSettings.language == AppLanguage.PERSIAN) AppLanguage.ENGLISH else AppLanguage.PERSIAN
        app.settings.update { it.copy(language = next) }
    }

    Row(Modifier.fillMaxSize()) {
        if (showPanel) {
            Column(
                Modifier.width(360.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        tr("Active Trainer", "اکتیو ترینر"),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    OutlinedButton(
                        onClick = toggleLanguage,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            if (currentSettings.language == AppLanguage.PERSIAN) "English" else "فارسی",
                            fontSize = 12.sp,
                            maxLines = 1,
                        )
                    }
                }
                SessionCard(
                    engine = engine,
                    selected = engine.selectedGame,
                    sessions = remember(activeProfile, currentSettings) { activeProfile?.let { app.trainer.suitableSessions(it, currentSettings) } ?: GameKind.entries },
                    maxPlayers = currentSettings.maxPlayers,
                    yogaDuration = currentSettings.yogaSessionDuration,
                    onYogaDurationChange = { dur -> app.settings.update { it.copy(yogaSessionDuration = dur) } },
                    workoutDuration = currentSettings.workoutDuration,
                    onWorkoutDurationChange = { dur -> app.settings.update { it.copy(workoutDuration = dur) } },
                    deskReliefDuration = currentSettings.deskReliefDuration,
                    onDeskReliefDurationChange = { dur -> app.settings.update { it.copy(deskReliefDuration = dur) } },
                    kneeCareDuration = currentSettings.kneeCareDuration,
                    onKneeCareDurationChange = { dur -> app.settings.update { it.copy(kneeCareDuration = dur) } },
                    onSelect = app.engine::selectGame,
                    onStart = app.engine::startGame,
                    onStop = app.engine::stopGame,
                )
                NoticeList(notices, onDismiss = app.notices::clear)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onReturnToTrainer,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(
                            if (activeProfile != null) tr("← ${activeProfile.name}", "→ ${activeProfile.name}")
                            else tr("Profiles", "پروفایل‌ها"),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(tr("Settings", "تنظیمات"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (!tv.connected) {
                        OutlinedButton(
                            onClick = { panelHidden = true },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Text(tr("Full screen", "تمام‌صفحه"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (BuildConfig.DEBUG && onToggleSim != null) {
                    OutlinedButton(onClick = onToggleSim) {
                        Text(if (simRunning) tr("Stop Sim", "توقف شبیه‌ساز") else tr("Sim Participant", "شبیه‌سازی"))
                    }
                }
                StatusCard(tv, cam, trk, engine)
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
            AndroidView(factory = { GameView(it, app.engine) }, modifier = Modifier.fillMaxSize())
            if (asking) {
                activeProfile?.emergencyPhone?.takeIf { engine.menuView == MenuView.UNWELL }?.let {
                    EmergencyCallButton(it, Modifier.align(AbsoluteAlignment.BottomRight).padding(24.dp))
                }
            } else if (!showPanel && !app.engine.previewCapture) {
                // Two small round buttons in the corner, clear of the session header.
                Column(
                    Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CornerButton(
                        label = "☰",
                        description = tr("Phone controls", "کنترل گوشی"),
                        onClick = { panelHidden = false },
                    )
                    CornerButton(
                        label = if (currentSettings.language == AppLanguage.PERSIAN) "EN" else "فا",
                        description = tr("Switch language", "تغییر زبان"),
                        onClick = toggleLanguage,
                    )
                    if (engine.game == null) {
                        CornerButton(
                            label = if (activeProfile != null) activeProfile.initials else "👤",
                            description = tr("Personal trainer", "مربی شخصی"),
                            onClick = onReturnToTrainer,
                            person = activeProfile,
                        )
                    }
                }
                // Place the stage-advance pill on the open far bottom corner so it never overlaps the Coach Card.
                engine.personalStageActionLabel?.let { actionLabel ->
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 20.dp, bottom = 20.dp)
                            .background(Color(0xE014171B), RoundedCornerShape(22.dp))
                            .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.75f), RoundedCornerShape(22.dp))
                            .clickable(onClick = app.engine::finishPersonalStageEarly)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text(
                            actionLabel,
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CornerButton(label: String, description: String, onClick: () -> Unit, person: UserProfile? = null) {
    Box(
        Modifier
            .size(40.dp)
            .background(Color(0xB314171B), CircleShape)
            .border(1.dp, Color(0x26FFFFFF), CircleShape)
            .clickable(onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        if (person != null) ProfileAvatar(person, 40.dp)
        else Text(label, color = Color(0xFFF4F5F6), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun StatusCard(tv: TvState, cam: CameraController.Status, trk: PoseTracker.Status, engine: EngineStatus) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            StatusLine(
                tr("TV", "تلویزیون"),
                if (tv.connected) "${tv.name} (${AppLocale.digits(tv.size.orEmpty())})"
                else tr(
                    "Not connected. Plug in a USB-C → HDMI adapter. The session shows on this phone for now.",
                    "متصل نیست. مبدل USB-C به HDMI را وصل کنید. فعلاً روی گوشی نمایش داده می‌شود.",
                ),
                ok = tv.connected,
            )
            val zoom = cam.zoomRatio?.let { " · ${AppLocale.decimal(it, 2)}×" } ?: ""
            StatusLine(
                tr("Camera", "دوربین"),
                cam.label + zoom + (cam.resolution?.let { " · ${AppLocale.digits(it)}" } ?: ""),
                ok = cam.active,
            )
            val tracking = when {
                trk.failed -> tr("Failed to start", "خطا در راه‌اندازی")
                !trk.ready -> tr("Starting…", "در حال راه‌اندازی…")
                else -> {
                    val engineName = when (trk.backend) {
                        com.activetrainer.settings.PoseBackend.YOLO26_LITERT -> "yolo26n"
                        else -> "mediapipe ${trk.model?.name?.lowercase() ?: ""}".trim()
                    }
                    val procName = trk.processorInUse?.name ?: trk.processorInUse?.label
                    val fpsText = AppLocale.digits(String.format(Locale.US, "%.0f", engine.trackingFps))
                    val latText = AppLocale.num(engine.latencyMs)
                    tr(
                        "$engineName on $procName · $fpsText fps · $latText ms",
                        "$engineName روی $procName · $fpsText فریم/ث · $latText میلی‌ث",
                    )
                }
            }
            StatusLine(tr("Tracking", "ردیابی"), tracking, ok = trk.ready && !trk.failed)
            StatusLine(tr("Tracked", "ردیابی‌شده"), AppLocale.num(engine.playersSeen), ok = engine.playersSeen > 0)
        }
    }
}

@Composable
private fun StatusLine(label: String, value: String, ok: Boolean) {
    Row {
        Text(if (ok) "● " else "○ ", color = if (ok) Color(0xFF4ADE80) else WarningColor)
        Text("$label: ", fontWeight = FontWeight.SemiBold)
        Text(value)
    }
}

@Composable
private fun SessionCard(
    engine: EngineStatus,
    selected: GameKind,
    sessions: List<GameKind>,
    maxPlayers: Int,
    yogaDuration: YogaDuration,
    onYogaDurationChange: (YogaDuration) -> Unit,
    workoutDuration: WorkoutDuration,
    onWorkoutDurationChange: (WorkoutDuration) -> Unit,
    deskReliefDuration: DeskReliefDuration,
    onDeskReliefDurationChange: (DeskReliefDuration) -> Unit,
    kneeCareDuration: KneeCareDuration,
    onKneeCareDurationChange: (KneeCareDuration) -> Unit,
    onSelect: (GameKind) -> Unit,
    onStart: (GameKind) -> Unit,
    onStop: () -> Unit,
) {
    val running = engine.game
    if (running != null) {
        val summary = engine.summary
        Card {
            Column(Modifier.padding(12.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(engine.personalSessionTitle ?: running.title, style = MaterialTheme.typography.titleLarge)
                if (summary != null) {
                    val timeLabel = if (summary.secondsLeft > 0) AppLocale.timerText(summary.secondsLeft) else null
                    val phaseText = AppLocale.phaseLabel(summary.phase)
                    Text(if (timeLabel != null) "$phaseText · $timeLabel" else phaseText)
                    if (engine.proximityPaused) {
                        Text(
                            tr("⚠ Paused — too close to TV/camera", "⚠ متوقف شد — فاصله تا دوربین کم است"),
                            color = WarningColor,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (engine.playerPaused) {
                        Text(
                            tr(
                                "⏸ Tracking paused — face the camera & raise one hand to continue",
                                "⏸ ردیابی متوقف شد — رو به دوربین بایستید و یک دست را بالا ببرید",
                            ),
                            color = WarningColor,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(summary.scores.mapIndexed { i, s -> "${AppLocale.playerTag(i)}: ${AppLocale.num(s)}" }.joinToString("   "))
                    summary.goal?.let { Text(AppLocale.digits(it), style = MaterialTheme.typography.bodyMedium) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (engine.personalSessionTitle == null) {
                        Button(onClick = { onStart(running) }) {
                            Text(tr("Start again", "شروع مجدد"))
                        }
                    }
                    OutlinedButton(onClick = onStop) {
                        Text(if (engine.personalSessionTitle != null) tr("End session", "پایان تمرین") else tr("Sessions", "تمرین‌ها"))
                    }
                }
            }
        }
        return
    }
    var choosing by remember { mutableStateOf(false) }
    Card {
        Column(Modifier.padding(12.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(selected.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                PeopleBadge(selected.playerLimit(maxPlayers))
            }
            Text(selected.description, style = MaterialTheme.typography.bodyMedium)
            if (selected == GameKind.YOGA_FLOW) {
                SettingDropdownRow(
                    label = tr("Duration", "مدت"),
                    options = YogaDuration.entries,
                    selectedLabel = yogaDuration.label,
                    isSelected = { it == yogaDuration },
                    optionLabel = { it.label },
                    onSelect = onYogaDurationChange,
                )
            }
            if (selected == GameKind.MORNING_WORKOUT) {
                SettingDropdownRow(
                    label = tr("Duration", "مدت"),
                    options = WorkoutDuration.entries,
                    selectedLabel = workoutDuration.label,
                    isSelected = { it == workoutDuration },
                    optionLabel = { it.label },
                    onSelect = onWorkoutDurationChange,
                )
            }
            if (selected == GameKind.DESK_RELIEF) {
                SettingDropdownRow(
                    label = tr("Duration", "مدت"),
                    options = DeskReliefDuration.entries,
                    selectedLabel = deskReliefDuration.label,
                    isSelected = { it == deskReliefDuration },
                    optionLabel = { it.label },
                    onSelect = onDeskReliefDurationChange,
                )
            }
            if (selected == GameKind.KNEE_CARE) {
                SettingDropdownRow(
                    label = tr("Duration", "مدت"),
                    options = KneeCareDuration.entries,
                    selectedLabel = kneeCareDuration.label,
                    isSelected = { it == kneeCareDuration },
                    optionLabel = { it.label },
                    onSelect = onKneeCareDurationChange,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onStart(selected) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    Text(tr("Start", "شروع"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.weight(1.25f)) {
                    OutlinedButton(
                        onClick = { choosing = true },
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    ) {
                        Text(tr("Choose session ▾", "انتخاب تمرین ▾"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                        sessions.forEach { kind ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (kind == selected) "✓ ${kind.title}" else kind.title,
                                        fontWeight = if (kind == selected) FontWeight.Bold else FontWeight.Normal,
                                    )
                                },
                                onClick = {
                                    onSelect(kind)
                                    choosing = false
                                },
                                trailingIcon = { PeopleBadge(kind.playerLimit(maxPlayers)) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> SettingDropdownRow(
    label: String,
    options: List<T>,
    selectedLabel: String,
    isSelected: (T) -> Boolean,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.38f),
        )
        Box(Modifier.weight(0.62f)) {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        selectedLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text("▾")
                }
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { option ->
                    val chosen = isSelected(option)
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (chosen) "✓ ${optionLabel(option)}" else optionLabel(option),
                                fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal,
                            )
                        },
                        onClick = {
                            onSelect(option)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun NoticeList(notices: List<Notice>, onDismiss: (String) -> Unit) {
    notices.forEach { n ->
        val color = when (n.level) {
            NoticeLevel.ERROR -> MaterialTheme.colorScheme.error
            NoticeLevel.WARNING -> WarningColor
            NoticeLevel.INFO -> MaterialTheme.colorScheme.primary
        }
        Card(colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.16f))) {
            Row(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    (if (n.fallback) tr("Fallback: ", "حالت جایگزین: ") else "") + n.message,
                    color = color,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onDismiss(n.key) }) { Text(tr("Dismiss", "بستن")) }
            }
        }
    }
}
