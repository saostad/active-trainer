package com.activetrainer.settings

import com.activetrainer.trainer.PhysicalLimitation
import com.activetrainer.trainer.UserProfile

/** A setting everyone in the family has for themselves, stored in their profile under [key]. */
class PersonalSetting(
    val key: String,
    val read: (AppSettings) -> String,
    /** [AppSettings] with the stored value, or null when it is not one this setting can have. */
    val write: (AppSettings, String) -> AppSettings?,
)

object PersonalSettings {
    private inline fun <reified E : Enum<E>> choice(key: String, crossinline read: (AppSettings) -> E, crossinline write: (AppSettings, E) -> AppSettings) =
        PersonalSetting(key, { read(it).name }, { s, raw -> enumValues<E>().firstOrNull { it.name == raw }?.let { write(s, it) } })

    private inline fun switch(key: String, crossinline read: (AppSettings) -> Boolean, crossinline write: (AppSettings, Boolean) -> AppSettings) =
        PersonalSetting(key, { read(it).toString() }, { s, raw -> raw.toBooleanStrictOrNull()?.let { write(s, it) } })

    private fun number(spec: NumberSpec) =
        PersonalSetting(spec.key, { spec.format(spec.read(it)) }, { s, raw -> raw.toFloatOrNull()?.takeIf { spec.validate(it) == null }?.let { spec.write(s, it) } })

    val all: List<PersonalSetting> = listOf(
        choice("coach", { it.coach }, { s, v -> s.copy(coach = v) }),
        choice("coachVoice", { it.coachVoice }, { s, v -> s.copy(coachVoice = v) }),
        number(SettingSpecs.voiceSpeed),
        number(SettingSpecs.voiceVolume),
        switch("handCoachCaptions", { it.handCoachCaptions }, { s, v -> s.copy(handCoachCaptions = v) }),
        switch("musicOn", { it.musicOn }, { s, v -> s.copy(musicOn = v) }),
        switch("menuMusic", { it.menuMusic }, { s, v -> s.copy(menuMusic = v) }),
        switch("voiceGuide", { it.voiceGuide }, { s, v -> s.copy(voiceGuide = v) }),
        choice("musicStyle", { it.musicStyle }, { s, v -> s.copy(musicStyle = v) }),
        number(SettingSpecs.musicVolume),
        switch("strictCoach", { it.strictCoach }, { s, v -> s.copy(strictCoach = v) }),
        switch("showJointAngles", { it.showJointAngles }, { s, v -> s.copy(showJointAngles = v) }),
        switch("largeText", { it.largeText }, { s, v -> s.copy(largeText = v) }),
        number(SettingSpecs.trainerSetRest),
        number(SettingSpecs.trainerExerciseRest),
    )
    val keys: Set<String> = all.mapTo(LinkedHashSet()) { it.key }

    /** The settings of [base] that are easier on an older person or a heart patient. */
    private fun easier(base: AppSettings) = base.copy(
        largeText = true,
        voiceSpeedPercent = minOf(base.voiceSpeedPercent, 85),
        handCoachCaptions = true,
        musicStyle = MusicStyle.CALM,
        musicVolumePercent = minOf(base.musicVolumePercent, 30f),
        strictCoach = false,
        showJointAngles = false,
        trainerSetRestSeconds = maxOf(base.trainerSetRestSeconds, 60),
        trainerExerciseRestSeconds = maxOf(base.trainerExerciseRestSeconds, 30),
    )

    fun needsEasier(profile: UserProfile, base: AppSettings): Boolean =
        profile.heartCare || PhysicalLimitation.POOR_BALANCE in profile.limitations || (profile.age() ?: 0) >= base.easierFromAge

    /** What suits [profile] before they chose anything themselves. */
    fun suggested(profile: UserProfile, base: AppSettings): AppSettings = if (needsEasier(profile, base)) easier(base) else base

    /** [suggested] with [chosen] on top; [onUnknown] hears of values that cannot be used. */
    fun apply(suggested: AppSettings, chosen: Map<String, String>, onUnknown: (String) -> Unit = {}): AppSettings =
        all.fold(suggested) { s, setting ->
            val raw = chosen[setting.key] ?: return@fold s
            setting.write(s, raw) ?: s.also { onUnknown(setting.key) }
        }

    /** [chosen] after a change from [before] to [after]. */
    fun choose(chosen: Map<String, String>, before: AppSettings, after: AppSettings): Map<String, String> =
        chosen + all.filter { it.read(before) != it.read(after) }.associate { it.key to it.read(after) }

    /** [after] with everyone's own settings put back to those of [shared]. */
    fun shared(after: AppSettings, shared: AppSettings): AppSettings =
        all.fold(after) { s, setting -> checkNotNull(setting.write(s, setting.read(shared))) }
}
