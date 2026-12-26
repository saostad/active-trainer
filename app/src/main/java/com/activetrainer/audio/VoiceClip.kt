package com.activetrainer.audio

import com.activetrainer.i18n.AppLanguage

/** A recording in both languages and both voices, `assets/voice/{en,fa}/<clipId>.ogg` and `assets/voice/man/…`, for [SoundFx.speak]. */
interface VoiceClip {
    val clipId: String

    /** How long it takes in the [CoachVoice] in use. */
    fun durationMs(language: AppLanguage): Long

    /** The words, for captions. */
    fun text(language: AppLanguage): String

    fun assetPath(language: AppLanguage): String = "${CoachVoice.folder}/${language.code}/$clipId.ogg"
}
