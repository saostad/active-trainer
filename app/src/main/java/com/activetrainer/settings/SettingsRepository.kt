package com.activetrainer.settings

import android.content.Context
import android.content.SharedPreferences
import com.activetrainer.audio.CoachVoice
import com.activetrainer.core.NoticeCenter
import com.activetrainer.i18n.AppLanguage
import com.activetrainer.i18n.AppLocale
import com.activetrainer.i18n.tr
import com.activetrainer.trainer.UserProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Stores [AppSettings] in SharedPreferences. Bad stored values fall back to defaults, with a visible notice. */
class SettingsRepository internal constructor(private val prefs: SharedPreferences, private val notices: NoticeCenter) {
    constructor(context: Context, notices: NoticeCenter) : this(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE), notices)

    /** The settings stored on this device, for people without a profile. */
    private var shared = load()
    private var person: UserProfile? = null

    private val _settings = MutableStateFlow(shared)

    /** Everyone's settings, without anybody's own on top. */
    val everyone: AppSettings get() = shared

    /** The shared settings, with those of the person training now on top. */
    val settings: StateFlow<AppSettings> = _settings

    /** Stores what the active person chose for themselves in their profile; false when it could not. */
    var saveStyle: (UserProfile, Map<String, String>) -> Boolean = { _, _ -> false }

    init {
        publish()
    }

    /** From now on [profile] trains, or nobody in particular. */
    fun usePerson(profile: UserProfile?) {
        person = profile
        publish()
    }

    fun update(transform: (AppSettings) -> AppSettings): String? {
        val before = _settings.value
        val next = transform(before)
        next.validationErrors().firstOrNull()?.let { return it }
        val profile = person ?: return store(next)
        val style = PersonalSettings.choose(profile.style, before, next)
        if (style != profile.style && !saveStyle(profile, style)) return notSaved()
        val common = PersonalSettings.shared(next, shared)
        return if (common == shared) null.also { publish() } else store(common)
    }

    fun resetToDefaults(): String? {
        val profile = person
        if (profile != null && profile.style.isNotEmpty() && !saveStyle(profile, emptyMap())) return notSaved()
        return store(AppSettings(language = shared.language))
    }

    private fun store(next: AppSettings): String? {
        if (!save(next)) return notSaved()
        shared = next
        publish()
        return null
    }

    private fun notSaved() = tr("Could not save settings. Try again.", "ذخیره تنظیمات ممکن نشد. دوباره تلاش کنید.")

    /** What [profile] trains with: what suits them, and what they chose on top. */
    fun settingsOf(profile: UserProfile): AppSettings =
        PersonalSettings.apply(PersonalSettings.suggested(profile, shared), profile.style) { key ->
            notices.fallback(
                key = "style-$key",
                userMessage = tr("A personal setting ($key) of ${profile.name} was unreadable, so the suggested one is used.",
                    "یکی از تنظیم‌های شخصی ${profile.name} ($key) خوانا نبود؛ مقدار پیشنهادی استفاده شد."),
                area = "settings",
                attempted = "read personal setting $key",
                reason = "unusable value",
                fallback = "suggested value",
            )
        }

    /** Goes back to the voice of these settings after another one was tried out. */
    fun restoreVoice() = _settings.value.let { CoachVoice.use(it.coachVoice, it.voiceSpeedPercent) }

    private fun publish() {
        val next = person?.let(::settingsOf) ?: shared
        AppLocale.set(next.language)
        CoachVoice.use(next.coachVoice, next.voiceSpeedPercent)
        _settings.value = next
    }

    private fun load(): AppSettings {
        val initialLanguage = readEnum(KEY_LANGUAGE, AppSettings().language)
        AppLocale.set(initialLanguage)
        var s = AppSettings(
            language = initialLanguage,
            camera = readEnum(KEY_CAMERA, AppSettings().camera),
            resolution = readEnum(KEY_RESOLUTION, AppSettings().resolution),
            poseBackend = readEnum(KEY_POSE_BACKEND, AppSettings().poseBackend),
            model = readEnum(KEY_MODEL, AppSettings().model),
            processor = readEnum(KEY_PROCESSOR, AppSettings().processor),
            yogaSessionDuration = readEnum(KEY_YOGA_DURATION, AppSettings().yogaSessionDuration),
            workoutDuration = readEnum(KEY_WORKOUT_DURATION, AppSettings().workoutDuration),
            deskReliefDuration = readEnum(KEY_DESK_RELIEF_DURATION, AppSettings().deskReliefDuration),
            kneeCareDuration = readEnum(KEY_KNEE_CARE_DURATION, AppSettings().kneeCareDuration),
            discRelease = readEnum(KEY_DISC_RELEASE, AppSettings().discRelease),
            discLean = readEnum(KEY_DISC_LEAN, AppSettings().discLean),
            showCameraPicture = readBool(KEY_CAMERA_PICTURE, AppSettings().showCameraPicture),
            showSkeleton = readBool(KEY_SKELETON, AppSettings().showSkeleton),
            skeletonOnlyOnMistake = readBool(KEY_SKELETON_ONLY_ON_MISTAKE, AppSettings().skeletonOnlyOnMistake),
            showJointAngles = readBool(KEY_SHOW_JOINT_ANGLES, AppSettings().showJointAngles),
            figure3d = readBool(KEY_FIGURE_3D, AppSettings().figure3d),
            handCloseUp = readBool(KEY_HAND_CLOSE_UP, AppSettings().handCloseUp),
            coach = readEnum(KEY_COACH, AppSettings().coach),
            coachVoice = readEnum(KEY_COACH_VOICE, AppSettings().coachVoice),
            largeText = readBool(KEY_LARGE_TEXT, AppSettings().largeText),
            anatomyStyle = if (!prefs.contains(KEY_ANATOMY_STYLE) && !readBool(KEY_SHOW_MUSCLES, AppSettings().showMuscles)) {
                FigureAnatomyStyle.OFF
            } else {
                readEnum(KEY_ANATOMY_STYLE, AppSettings().anatomyStyle)
            },
            fingerTracking = readBool(KEY_FINGER_TRACKING, AppSettings().fingerTracking),
            prioritizeSmallerBodies = readBool(KEY_PRIORITIZE_SMALLER_BODIES, AppSettings().prioritizeSmallerBodies),
            showPlayerDividerLines = readBool(KEY_SHOW_PLAYER_DIVIDER_LINES, AppSettings().showPlayerDividerLines),
            showDepthZoneGuides = readBool(KEY_SHOW_DEPTH_ZONE_GUIDES, AppSettings().showDepthZoneGuides),
            pauseWhenTooClose = readBool(KEY_PAUSE_WHEN_TOO_CLOSE, AppSettings().pauseWhenTooClose),
            pauseWhenPlayerLeaves = readBool(KEY_PAUSE_WHEN_PLAYER_LEAVES, AppSettings().pauseWhenPlayerLeaves),
            mirrorView = readBool(KEY_MIRROR, AppSettings().mirrorView),
            preferHdmiAudio = readBool(KEY_HDMI_AUDIO, AppSettings().preferHdmiAudio),
            soundOn = readBool(KEY_SOUND, AppSettings().soundOn),
            musicOn = readBool(KEY_MUSIC, AppSettings().musicOn),
            voiceGuide = readBool(KEY_VOICE_GUIDE, AppSettings().voiceGuide),
            menuMusic = readBool(KEY_MENU_MUSIC, AppSettings().menuMusic),
            musicStyle = readEnum(KEY_MUSIC_STYLE, AppSettings().musicStyle),
            handCoachCaptions = readBool(KEY_HAND_COACH_CAPTIONS, AppSettings().handCoachCaptions),
            // Replaces the hand coach's own on/off switch: off meant never explaining.
            coachFullExplanations = if (readBool(KEY_HAND_COACH_EXPLAINS, true)) AppSettings().coachFullExplanations else 0,
            spokenCorrections = readBool(KEY_SPOKEN_CORRECTIONS, AppSettings().spokenCorrections),
            strictCoach = readBool(KEY_STRICT_COACH, AppSettings().strictCoach),
            demoArrows = readBool(KEY_DEMO_ARROWS, AppSettings().demoArrows),
            demoCloseUp = readBool(KEY_DEMO_CLOSE_UP, AppSettings().demoCloseUp),
            demoRightWrong = readBool(KEY_DEMO_RIGHT_WRONG, AppSettings().demoRightWrong),
            painCheck = readBool(KEY_PAIN_CHECK, AppSettings().painCheck),
            voiceCoachOn = readBool(KEY_VOICE_COACH, AppSettings().voiceCoachOn),
            exitGestureEnabled = readBool(KEY_EXIT_GESTURE_ENABLED, AppSettings().exitGestureEnabled),
            trainerShowSafetySubstitutions = readBool(KEY_TRAINER_SAFETY_NOTES, AppSettings().trainerShowSafetySubstitutions),
        )
        for (spec in SettingSpecs.all) {
            val stored = readNumber(spec, spec.key)
            // Every save writes all settings, so an old default there was not picked by anybody.
            val oldDefault = !prefs.contains(KEY_STRICT_COACH) && stored == LENIENT_DEFAULTS[spec.key]
            if (stored != null && !oldDefault) s = spec.write(s, stored)
        }
        if (!prefs.contains(SettingSpecs.menuLeftReach.key)) {
            s = s.copy(menuLeftReachPercent = s.menuReachPercent)
        }
        if (!prefs.contains(SettingSpecs.menuRightReach.key)) {
            s = s.copy(menuRightReachPercent = s.menuReachPercent)
        }
        return s
    }

    private fun readNumber(spec: NumberSpec, key: String): Float? {
        if (!prefs.contains(key)) return null
        val stored = try {
            prefs.getFloat(key, Float.NaN)
        } catch (e: ClassCastException) {
            Float.NaN
        }
        val problem = spec.validate(stored) ?: return stored
        notices.fallback(
            key = "settings-$key",
            userMessage = tr(
                "Saved setting “${spec.label}” was invalid, so the default (${AppLocale.digits(spec.format(spec.read(AppSettings())))}${spec.unit}) is used.",
                "تنظیم ذخیره‌شده «${spec.label}» نامعتبر بود؛ مقدار پیش‌فرض (${AppLocale.digits(spec.format(spec.read(AppSettings())))}${spec.unit}) استفاده شد.",
            ),
            area = "settings",
            attempted = "load $key",
            reason = problem,
            fallback = "default",
        )
        return null
    }

    private fun save(s: AppSettings): Boolean {
        val editor = prefs.edit()
        if (prefs.contains(KEY_LANGUAGE) || s.language != shared.language) editor.putString(KEY_LANGUAGE, s.language.name)
        editor
            .putString(KEY_CAMERA, s.camera.name)
            .putString(KEY_RESOLUTION, s.resolution.name)
            .putString(KEY_POSE_BACKEND, s.poseBackend.name)
            .putString(KEY_MODEL, s.model.name)
            .putString(KEY_PROCESSOR, s.processor.name)
            .putString(KEY_YOGA_DURATION, s.yogaSessionDuration.name)
            .putString(KEY_WORKOUT_DURATION, s.workoutDuration.name)
            .putString(KEY_DESK_RELIEF_DURATION, s.deskReliefDuration.name)
            .putString(KEY_KNEE_CARE_DURATION, s.kneeCareDuration.name)
            .putString(KEY_DISC_RELEASE, s.discRelease.name)
            .putString(KEY_DISC_LEAN, s.discLean.name)
            .putBoolean(KEY_CAMERA_PICTURE, s.showCameraPicture)
            .putBoolean(KEY_SKELETON, s.showSkeleton)
            .putBoolean(KEY_SKELETON_ONLY_ON_MISTAKE, s.skeletonOnlyOnMistake)
            .putBoolean(KEY_SHOW_JOINT_ANGLES, s.showJointAngles)
            .putBoolean(KEY_FIGURE_3D, s.figure3d)
            .putBoolean(KEY_HAND_CLOSE_UP, s.handCloseUp)
            .putString(KEY_COACH, s.coach.name)
            .putString(KEY_COACH_VOICE, s.coachVoice.name)
            .putBoolean(KEY_LARGE_TEXT, s.largeText)
            .putString(KEY_ANATOMY_STYLE, s.anatomyStyle.name)
            .putBoolean(KEY_SHOW_MUSCLES, s.showMuscles)
            .putBoolean(KEY_FINGER_TRACKING, s.fingerTracking)
            .putBoolean(KEY_PRIORITIZE_SMALLER_BODIES, s.prioritizeSmallerBodies)
            .putBoolean(KEY_SHOW_PLAYER_DIVIDER_LINES, s.showPlayerDividerLines)
            .putBoolean(KEY_SHOW_DEPTH_ZONE_GUIDES, s.showDepthZoneGuides)
            .putBoolean(KEY_PAUSE_WHEN_TOO_CLOSE, s.pauseWhenTooClose)
            .putBoolean(KEY_PAUSE_WHEN_PLAYER_LEAVES, s.pauseWhenPlayerLeaves)
            .putBoolean(KEY_MIRROR, s.mirrorView)
            .putBoolean(KEY_HDMI_AUDIO, s.preferHdmiAudio)
            .putBoolean(KEY_SOUND, s.soundOn)
            .putBoolean(KEY_MUSIC, s.musicOn)
            .putBoolean(KEY_VOICE_GUIDE, s.voiceGuide)
            .putBoolean(KEY_MENU_MUSIC, s.menuMusic)
            .putString(KEY_MUSIC_STYLE, s.musicStyle.name)
            .putBoolean(KEY_HAND_COACH_CAPTIONS, s.handCoachCaptions)
            .putBoolean(KEY_SPOKEN_CORRECTIONS, s.spokenCorrections)
            .putBoolean(KEY_STRICT_COACH, s.strictCoach)
            .putBoolean(KEY_DEMO_ARROWS, s.demoArrows)
            .putBoolean(KEY_DEMO_CLOSE_UP, s.demoCloseUp)
            .putBoolean(KEY_DEMO_RIGHT_WRONG, s.demoRightWrong)
            .putBoolean(KEY_PAIN_CHECK, s.painCheck)
            .putBoolean(KEY_VOICE_COACH, s.voiceCoachOn)
            .putBoolean(KEY_EXIT_GESTURE_ENABLED, s.exitGestureEnabled)
            .putBoolean(KEY_TRAINER_SAFETY_NOTES, s.trainerShowSafetySubstitutions)
        // Sessions no longer have a difficulty level; drop the old per-session picks.
        prefs.all.keys.filter { it.startsWith(LEGACY_DIFFICULTY_PREFIX) }.forEach(editor::remove)
        SettingSpecs.all.forEach { editor.putFloat(it.key, it.read(s)) }
        val ok = editor.commit()
        if (!ok) {
            notices.error("settings-save", tr("Could not save settings.", "ذخیره تنظیمات ممکن نشد."), "settings", "SharedPreferences commit returned false")
        } else {
            notices.clear("settings-save")
        }
        return ok
    }

    private inline fun <reified E : Enum<E>> readEnum(key: String, default: E): E {
        val raw = try {
            prefs.getString(key, null)
        } catch (e: ClassCastException) {
            "<wrong type>"
        } ?: return default
        return enumValues<E>().firstOrNull { it.name == raw } ?: default.also {
            notices.fallback(
                key = "settings-$key",
                userMessage = tr(
                    "A saved setting ($key) was not recognized, so the default is used.",
                    "یک تنظیم ذخیره‌شده ($key) قابل شناسایی نبود؛ مقدار پیش‌فرض استفاده شد.",
                ),
                area = "settings",
                attempted = "load $key",
                reason = "unknown value \"$raw\"",
                fallback = default.name,
            )
        }
    }

    private fun readBool(key: String, default: Boolean): Boolean = try {
        prefs.getBoolean(key, default)
    } catch (e: ClassCastException) {
        notices.fallback(
            "settings-$key",
            tr(
                "A saved setting ($key) was unreadable, so the default is used.",
                "یک تنظیم ذخیره‌شده ($key) خوانا نبود؛ مقدار پیش‌فرض استفاده شد.",
            ),
            "settings", "load $key", "wrong type", default.toString(),
        )
        default
    }

    private companion object {
        const val PREFS = "active_trainer_settings"
        /**
         * Only there once someone picked a language. Older versions wrote the device's language under "language" with
         * any change of settings, so that one says nothing about what they want.
         */
        const val KEY_LANGUAGE = "chosenLanguage"
        const val KEY_CAMERA = "camera"
        const val KEY_RESOLUTION = "resolution"
        const val KEY_POSE_BACKEND = "poseBackend"
        const val KEY_MODEL = "model"
        const val KEY_PROCESSOR = "processor"
        const val KEY_YOGA_DURATION = "yogaSessionDuration"
        const val KEY_WORKOUT_DURATION = "workoutDuration"
        const val KEY_DESK_RELIEF_DURATION = "deskReliefDuration"
        const val KEY_KNEE_CARE_DURATION = "kneeCareDuration"
        const val KEY_DISC_RELEASE = "discRelease"
        const val KEY_DISC_LEAN = "discLean"
        const val KEY_CAMERA_PICTURE = "showCameraPicture"
        const val KEY_SKELETON = "showSkeleton"
        const val KEY_SKELETON_ONLY_ON_MISTAKE = "skeletonOnlyOnMistake"
        const val KEY_SHOW_JOINT_ANGLES = "showJointAngles"
        const val KEY_FIGURE_3D = "figure3d"
        const val KEY_HAND_CLOSE_UP = "handCloseUp"
        const val KEY_SHOW_MUSCLES = "showMuscles"
        const val KEY_COACH = "coach"
        const val KEY_COACH_VOICE = "coachVoice"
        const val KEY_LARGE_TEXT = "largeText"
        const val KEY_ANATOMY_STYLE = "anatomyStyle"
        const val KEY_FINGER_TRACKING = "fingerTracking"
        const val KEY_PRIORITIZE_SMALLER_BODIES = "prioritizeSmallerBodies"
        const val KEY_SHOW_PLAYER_DIVIDER_LINES = "showPlayerDividerLines"
        const val KEY_SHOW_DEPTH_ZONE_GUIDES = "showDepthZoneGuides"
        const val KEY_PAUSE_WHEN_TOO_CLOSE = "pauseWhenTooClose"
        const val KEY_PAUSE_WHEN_PLAYER_LEAVES = "pauseWhenPlayerLeaves"
        const val KEY_MIRROR = "mirrorView"
        const val LEGACY_DIFFICULTY_PREFIX = "difficulty_"
        const val KEY_HDMI_AUDIO = "preferHdmiAudio"
        const val KEY_SOUND = "soundOn"
        const val KEY_MUSIC = "musicOn"
        const val KEY_VOICE_GUIDE = "voiceGuide"
        const val KEY_MENU_MUSIC = "menuMusic"
        const val KEY_MUSIC_STYLE = "musicStyle"
        const val KEY_HAND_COACH_CAPTIONS = "handCoachCaptions"
        const val KEY_HAND_COACH_EXPLAINS = "handCoachExplains"
        const val KEY_SPOKEN_CORRECTIONS = "spokenCorrections"
        const val KEY_STRICT_COACH = "strictCoach"

        /** What the corrections were set to before the coach was strict, by setting. */
        val LENIENT_DEFAULTS = mapOf("correctionGapSeconds" to 12f, "correctionRepeats" to 2f, "correctionReps" to 2f, "correctionHoldSeconds" to 3f)
        const val KEY_DEMO_ARROWS = "demoArrows"
        const val KEY_DEMO_CLOSE_UP = "demoCloseUp"
        const val KEY_DEMO_RIGHT_WRONG = "demoRightWrong"
        const val KEY_PAIN_CHECK = "painCheck"
        const val KEY_VOICE_COACH = "voiceCoachOn"
        const val KEY_EXIT_GESTURE_ENABLED = "exitGestureEnabled"
        const val KEY_TRAINER_SAFETY_NOTES = "trainerShowSafetySubstitutions"
    }
}
