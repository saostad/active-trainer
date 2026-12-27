package com.activetrainer.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.activetrainer.ActiveTrainerApp
import com.activetrainer.trainer.WorkoutSessionRecord
import com.activetrainer.trainer.TrainerSessionMode
import com.activetrainer.trainer.ExerciseLogEntry
import com.activetrainer.BuildConfig
import com.activetrainer.app
import com.activetrainer.debug.VirtualPoseDriver
import com.activetrainer.display.TvDisplayController
import com.activetrainer.game.GameKind
import com.activetrainer.game.motion.Point
import com.activetrainer.game.IdleTimeoutTracker
import com.activetrainer.pose.CameraController
import com.activetrainer.pose.HandTracker
import com.activetrainer.pose.SyntheticHands
import com.activetrainer.pose.PoseTracker
import com.activetrainer.pose.SelfieCamera
import com.activetrainer.settings.AnalysisResolution
import com.activetrainer.settings.YogaDuration
import com.activetrainer.trainer.BiologicalSex
import com.activetrainer.trainer.FitnessLevel
import com.activetrainer.trainer.GoalTrack
import com.activetrainer.trainer.PersonalGoal
import com.activetrainer.trainer.PhysicalLimitation
import com.activetrainer.trainer.SessionRpe
import com.activetrainer.trainer.UserProfile
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

enum class CameraPermission { UNKNOWN, GRANTED, DENIED }

class MainActivity : ComponentActivity() {
    private lateinit var analysisExecutor: ExecutorService
    private lateinit var camera: CameraController
    private val selfie = SelfieCamera()
    private lateinit var tracker: PoseTracker
    private lateinit var hands: HandTracker
    private lateinit var tv: TvDisplayController
    private var virtualPose: VirtualPoseDriver? = null

    /** Debug builds: a still photo fed to body and hand tracking in place of the camera. */
    @Volatile
    private var stillPhoto: Bitmap? = null
    private val idleTracker = IdleTimeoutTracker()
    private var lastObservedEngineInteractionMs = 0L
    private val permission = MutableStateFlow(CameraPermission.UNKNOWN)

    private val requestCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permission.value = if (granted) CameraPermission.GRANTED else CameraPermission.DENIED
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val app = app
        analysisExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "camera-analysis") }
        hands = HandTracker(this, app.notices, app.engine::submitHands)
        tracker = PoseTracker(this, app.notices) { frame ->
            app.engine.submitFrame(frame)
            hands.submit(frame, app.engine.handRequest)
        }
        camera = CameraController(this, app.notices, analysisExecutor, shouldProcess = { selfie.facing.value != null || stillPhoto == null && !tracker.isBusy() }) { bitmap, rotationDegrees ->
            if (!selfie.offer(bitmap, rotationDegrees)) {
                tracker.ensureConfigured(PoseTracker.Config.from(app.settings.settings.value))
                tracker.process(bitmap, rotationDegrees)
            }
        }
        tv = TvDisplayController(this, app.engine, app.notices)
        val simDriver = if (BuildConfig.DEBUG) VirtualPoseDriver(app.engine).also { virtualPose = it } else null

        setContent {
            val currentSettings by app.settings.settings.collectAsStateWithLifecycle()
            ActiveKidsTheme(currentSettings.language, currentSettings.largeText) {
                AppRoot(
                    app = app,
                    permission = permission,
                    cameraStatus = camera.status,
                    selfie = selfie,
                    trackerStatus = tracker.status,
                    tvState = tv.state,
                    onRequestPermission = ::requestOrOpenSettings,
                    simStatus = simDriver?.running,
                    onToggleSim = {
                        if (simDriver != null) {
                            if (simDriver.running.value) simDriver.stop() else simDriver.start(1)
                        }
                    },
                )
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(permission, app.settings.settings, simDriver?.running ?: flowOf(false), selfie.facing) { p, s, sim, photo ->
                    {
                        if (sim && photo == null) camera.unbind()
                        else if (p == CameraPermission.GRANTED && hasCameraPermission()) {
                            if (photo != null) camera.bind(photo, AnalysisResolution.HD) else camera.bind(s.camera, s.resolution)
                        }
                    }
                }.collect { apply -> apply() }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    val now = SystemClock.uptimeMillis()
                    val engineTouch = app.engine.lastInteractionMs
                    if (engineTouch != lastObservedEngineInteractionMs) {
                        lastObservedEngineInteractionMs = engineTouch
                        idleTracker.recordActivity(now)
                    }
                    val result = idleTracker.evaluate(
                        nowMs = now,
                        isPlayingGame = app.engine.isActivelyPlaying,
                        timeoutMinutes = app.settings.settings.value.idleAutoCloseMinutes,
                    )
                    app.engine.setIdleCloseSecondsLeft(result.warningSecondsLeft)
                    if (result.shouldClose) {
                        app.engine.setIdleCloseSecondsLeft(null)
                        app.engine.stopGame()
                        camera.unbind()
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        finishAndRemoveTask()
                        break
                    }
                    delay(1_000L)
                }
            }
        }

        if (intent != null && BuildConfig.DEBUG) {
            applyDebugIntent(intent)
        }

        if (hasCameraPermission()) {
            permission.value = CameraPermission.GRANTED
        } else if (!BuildConfig.DEBUG || !intent.getBooleanExtra("sim_players", false)) {
            requestCamera.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (BuildConfig.DEBUG) applyDebugIntent(intent)
    }

    private fun applyDebugIntent(intent: Intent) {
        val sim = virtualPose ?: return
        val app = app
        if (intent.hasExtra("sim_players")) {
            val enable = intent.getBooleanExtra("sim_players", false)
            val count = intent.getIntExtra("sim_count", 1)
            if (enable) {
                permission.value = CameraPermission.GRANTED
                sim.start(count, testRoster = intent.getBooleanExtra("sim_roster", false))
            } else {
                sim.stop()
            }
        } else if (intent.hasExtra("sim_count")) {
            sim.setPlayerCount(intent.getIntExtra("sim_count", 1))
        }
        if (intent.hasExtra("sim_exit_gesture")) {
            sim.setExitGesture(intent.getBooleanExtra("sim_exit_gesture", false))
        }
        if (intent.hasExtra("sim_preview_capture")) {
            app.engine.previewCapture = intent.getBooleanExtra("sim_preview_capture", false)
        }

        val autoGame = intent.getStringExtra("auto_game")
        if (autoGame != null) {
            if (!intent.getBooleanExtra("sim_keep_profile", false)) app.trainer.repository.enterGuestMode()
            if (autoGame.equals("MENU", ignoreCase = true)) {
                app.engine.stopGame()
                val selected = intent.getStringExtra("auto_select")?.let { sel ->
                    GameKind.entries.firstOrNull { it.name.equals(sel, ignoreCase = true) }
                }
                if (selected != null) app.engine.selectGame(selected) else app.engine.showAllGames()
            } else {
                GameKind.entries.firstOrNull { it.name.equals(autoGame, ignoreCase = true) }?.let { kind ->
                    val roundOverride = if (intent.hasExtra("sim_round_seconds")) intent.getIntExtra("sim_round_seconds", 120) else null
                    val countdownOverride = if (intent.hasExtra("sim_countdown")) intent.getIntExtra("sim_countdown", 3) else null
                    val playersOverride = if (intent.hasExtra("sim_count")) intent.getIntExtra("sim_count", 1) else null
                    val yogaMinutes = if (intent.hasExtra("sim_yoga_minutes")) intent.getIntExtra("sim_yoga_minutes", 15) else null
                    val yogaDuration = yogaMinutes?.let { mins -> YogaDuration.entries.firstOrNull { it.minutes == mins } }
                    app.engine.startDebugGame(kind, roundOverride, countdownOverride, playersOverride, yogaDuration)
                }
            }
        }

        if (intent.hasExtra("sim_workout_jump") || intent.hasExtra("sim_workout_rest")) {
            app.engine.debugJumpMorningWorkout(
                intent.getStringExtra("sim_workout_jump"),
                intent.getBooleanExtra("sim_workout_rest", false),
            )
        }
        intent.getStringExtra("sim_yoga_jump")?.let { app.engine.debugJumpYogaTrainer(it) }
        if (intent.hasExtra("sim_photo")) {
            // A photo on the device, e.g. /data/local/tmp/person.jpg, run through the real trackers; "off" stops it.
            val path = intent.getStringExtra("sim_photo").orEmpty()
            val photo = if (path == "off") null else BitmapFactory.decodeFile(path, BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            })
            if (photo == null && path != "off") {
                app.notices.error("sim-photo", "Test photo could not be read.", "debug", "decodeFile failed for $path")
            }
            if (photo != null) Log.i("ActiveKids", "[debug] still photo ${photo.width}x${photo.height} from $path")
            startStillPhoto(photo)
        }
        if (intent.hasExtra("sim_hands")) {
            // "curl,spread,wristBend" in degrees, e.g. "10,12,85" for open palms pushed away, or "off".
            val parts = intent.getStringExtra("sim_hands").orEmpty().split(',').mapNotNull { it.trim().toFloatOrNull() }
            sim.handShape = if (parts.size == 3) SyntheticHands.Shape(parts[0], parts[1], parts[2]) else null
        }
        if (intent.hasExtra("sim_point")) {
            // "out,down" in trunk heights from the right shoulder, e.g. "0.3,-0.4" for the top right card, or "off".
            // With ",left" after them it is the left hand, from the left shoulder.
            val point = intent.getStringExtra("sim_point").orEmpty()
            sim.pointingLeft = point.endsWith(",left")
            val parts = point.removeSuffix(",left").split(',').mapNotNull { it.trim().toFloatOrNull() }
            sim.pointing = if (parts.size == 2) Point(parts[0], parts[1]) else null
        }
        if (intent.hasExtra("sim_knee_offset")) {
            sim.leftKneeOffsetDegrees = intent.getIntExtra("sim_knee_offset", 0).toFloat()
        }
        if (intent.hasExtra("sim_knee_slot")) {
            val s = intent.getIntExtra("sim_knee_slot", -1)
            sim.kneeOffsetSlot = s.takeIf { it >= 0 }
        }
        if (intent.hasExtra("sim_desk_jump") || intent.hasExtra("sim_desk_rest")) {
            app.engine.debugJumpDeskRelief(
                intent.getStringExtra("sim_desk_jump"),
                intent.getBooleanExtra("sim_desk_rest", false),
            )
        }
        if (intent.hasExtra("sim_circuit_jump") || intent.hasExtra("sim_circuit_rest")) {
            app.engine.debugJumpCircuit(
                intent.getStringExtra("sim_circuit_jump"),
                intent.getBooleanExtra("sim_circuit_rest", false),
            )
        }
        if (intent.hasExtra("sim_coach")) {
            val name = intent.getStringExtra("sim_coach").orEmpty()
            com.activetrainer.settings.DemoCoach.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?.let { coach -> app.settings.update { it.copy(coach = coach) } }
        }
        if (intent.hasExtra("sim_anatomy")) {
            val styleName = intent.getStringExtra("sim_anatomy").orEmpty()
            val style = com.activetrainer.settings.FigureAnatomyStyle.entries
                .firstOrNull { it.name.equals(styleName, ignoreCase = true) }
            if (style != null) {
                app.settings.update { it.copy(anatomyStyle = style) }
            }
        }
        if (intent.hasExtra("sim_pose_gallery") || intent.hasExtra("sim_gallery_group")) {
            // A page of demo poses or muscle maps, from 0; -1 returns to the session.
            val group = intent.getStringExtra("sim_gallery_group")
            val page = if (intent.hasExtra("sim_pose_gallery")) intent.getIntExtra("sim_pose_gallery", 0).takeIf { it >= 0 } else 0
            val columns = intent.getIntExtra("sim_gallery_cols", 4)
            app.engine.debugPoseGallery(page, group, columns)
        }
        if (intent.hasExtra("sim_lang")) {
            val langCode = intent.getStringExtra("sim_lang").orEmpty()
            val lang = com.activetrainer.i18n.AppLanguage.entries.firstOrNull {
                it.code.equals(langCode, ignoreCase = true) || it.name.equals(langCode, ignoreCase = true)
            }
            if (lang != null) app.settings.update { it.copy(language = lang) }
        }
        if (intent.getBooleanExtra("sim_seed_profiles", false)) {
            if (app.trainer.repository.profiles.value.isEmpty()) {
                app.trainer.saveProfile(
                    UserProfile(
                        name = "Saeid",
                        avatarColor = com.activetrainer.trainer.AvatarPalette.COLORS[0],
                        birthYear = 1990,
                        sex = BiologicalSex.MALE,
                        fitnessLevel = FitnessLevel.BEGINNER,
                        limitations = setOf(PhysicalLimitation.KNEE_PAIN),
                        goals = listOf(
                            PersonalGoal(track = GoalTrack.PUSH_UPS, targetValue = 20),
                            PersonalGoal(track = GoalTrack.PLANK, targetValue = 60),
                        ),
                        preferredMinutes = 15,
                        daysPerWeek = 4,
                    ),
                    selectAfterSave = false,
                )
                app.trainer.saveProfile(
                    UserProfile(
                        name = "سارا",
                        avatarColor = com.activetrainer.trainer.AvatarPalette.COLORS[1],
                        birthYear = 1993,
                        sex = BiologicalSex.FEMALE,
                        fitnessLevel = FitnessLevel.INTERMEDIATE,
                        limitations = setOf(PhysicalLimitation.LOWER_BACK_PAIN),
                        goals = listOf(
                            PersonalGoal(track = GoalTrack.SQUATS, targetValue = 50),
                            PersonalGoal(track = GoalTrack.DESK_MOBILITY),
                        ),
                        preferredMinutes = 20,
                        daysPerWeek = 3,
                    ),
                    selectAfterSave = false,
                )
            }
            app.trainer.repository.showProfilePicker()
        }
        if (intent.hasExtra("sim_seed_heart")) {
            // true: a doctor already allowed exercise.
            app.trainer.saveProfile(
                UserProfile(
                    id = "sim-heart", name = "پدربزرگ", birthYear = java.time.Year.now().value - 68, sex = BiologicalSex.MALE,
                    limitations = setOf(PhysicalLimitation.HEART), preferredMinutes = 20, daysPerWeek = 5,
                    heartSurgery = java.time.YearMonth.now().minusMonths(6), doctorApproved = intent.getBooleanExtra("sim_seed_heart", false), emergencyPhone = "115",
                ),
            )
        }
        if (intent.getBooleanExtra("sim_seed_history", false)) seedHistory(app)
        intent.getStringExtra("sim_select_profile")?.let { name ->
            val target = app.trainer.repository.profiles.value.firstOrNull { it.name.equals(name, ignoreCase = true) }
            if (target != null) {
                app.engine.stopGame()
                app.trainer.repository.selectProfile(target.id)
            }
        }
        if (intent.getBooleanExtra("sim_picker", false)) {
            app.engine.stopGame()
            app.trainer.repository.showProfilePicker()
        }
        if (intent.getBooleanExtra("sim_start_personal", false)) {
            val active = app.trainer.repository.activeProfile ?: app.trainer.repository.profiles.value.firstOrNull()
            if (active != null) {
                app.trainer.repository.selectProfile(active.id)
                val countdown = if (intent.hasExtra("sim_countdown")) intent.getIntExtra("sim_countdown", 1) else 1
                val plan = app.trainer.buildTodayPlan(active, app.settings.settings.value)
                app.engine.startPersonalSession(plan, countdownOverride = countdown)
            }
        }
        if (intent.getBooleanExtra("sim_start_baseline", false)) {
            val active = app.trainer.repository.activeProfile ?: app.trainer.repository.profiles.value.firstOrNull()
            if (active != null) {
                app.trainer.repository.selectProfile(active.id)
                val countdown = if (intent.hasExtra("sim_countdown")) intent.getIntExtra("sim_countdown", 1) else 1
                val plan = app.trainer.buildBaselinePlan(active, app.settings.settings.value)
                app.engine.startPersonalSession(plan, countdownOverride = countdown)
            }
        }
        if (intent.getBooleanExtra("sim_finish_stage", false)) {
            app.engine.finishPersonalStageEarly()
        }
        intent.getStringExtra("sim_submit_rpe")?.let { raw ->
            val rpe = SessionRpe.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            if (rpe != null) {
                app.trainer.submitCheckIn(rpe, emptySet(), false, app.settings.settings.value)
                app.engine.stopGame()
            }
        }
    }

    private fun hasCameraPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun requestOrOpenSettings() {
        if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) || permission.value == CameraPermission.UNKNOWN) {
            requestCamera.launch(Manifest.permission.CAMERA)
        } else {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        idleTracker.recordActivity(SystemClock.uptimeMillis())
        app.engine.setIdleCloseSecondsLeft(null)
    }

    override fun onStart() {
        super.onStart()
        idleTracker.recordActivity(SystemClock.uptimeMillis())
        app.engine.setIdleCloseSecondsLeft(null)
        tv.start()
    }

    override fun onResume() {
        super.onResume()
        app.sound.setForeground(true)
        if (hasCameraPermission()) permission.value = CameraPermission.GRANTED
    }

    override fun onPause() {
        super.onPause()
        app.engine.flushPlaySession()
        app.sound.setForeground(false)
    }

    override fun onStop() {
        super.onStop()
        tv.stop()
    }

    private fun startStillPhoto(photo: Bitmap?) {
        stillPhoto = photo
        if (photo == null) return
        virtualPose?.stop()
        permission.value = CameraPermission.GRANTED
        lifecycleScope.launch {
            while (isActive && stillPhoto === photo) {
                analysisExecutor.execute {
                    if (stillPhoto === photo && !tracker.isBusy()) {
                        tracker.ensureConfigured(PoseTracker.Config.from(app.settings.settings.value))
                        tracker.process(photo, 0)
                    }
                }
                delay(STILL_PHOTO_FRAME_MS)
            }
        }
    }

    override fun onDestroy() {
        virtualPose?.stop()
        super.onDestroy()
        camera.unbind()
        tracker.close()
        hands.close()
        analysisExecutor.shutdown()
        if (isFinishing) app.sound.release()
    }

    private companion object {
        /** About 15 frames a second from a debug still photo. */
        const val STILL_PHOTO_FRAME_MS = 66L
    }

    /** Six weeks of made-up sessions for every profile, to look at the charts with. */
    private fun seedHistory(app: ActiveTrainerApp) {
        val now = System.currentTimeMillis()
        val kinds = listOf(GameKind.KNEE_CARE, GameKind.DESK_RELIEF, GameKind.HAND_CARE, GameKind.BARBER_HANDS, GameKind.NECK_CARE, GameKind.VEIN_CARE)
        for (profile in app.trainer.repository.profiles.value) for (n in 0 until 14) {
            val kind = kinds[n % kinds.size]
            val at = now - (n * 3L + n % 2) * 24 * 3_600_000L
            val moves = if (kind == GameKind.KNEE_CARE) listOf("desk:QUAD_SET", "desk:STRAIGHT_LEG_RAISE_RIGHT", "desk:BRIDGE")
            else listOf("desk:WRIST_PRAYER_PRESS", "desk:WALL_ANGELS", "desk:OVERHEAD_FINGER_DECOMPRESS")
            app.trainer.repository.recordSession(
                WorkoutSessionRecord(
                    id = "sim-${profile.id}-$n", profileId = profile.id, startedAtMs = at, completedAtMs = at, sessionTitle = kind.title,
                    mode = TrainerSessionMode.FREE_SESSION, totalReps = 40 + n, goodFormPercent = 90 - n, durationMs = (6 + n * 5 % 14) * 60_000L,
                    exercises = moves.mapIndexed { i, key ->
                        ExerciseLogEntry(key, completedReps = 18 - n + i, goodFormReps = 12 - n / 2, judgedReps = 14, durationMs = 40_000L)
                    },
                    painBefore = (3 + n / 3).takeIf { kind.therapy }, painAfter = (1 + n / 4).takeIf { kind.therapy && n != 6 }, gameKind = kind,
                ),
            )
        }
    }
}
