package com.activetrainer.audio

import com.activetrainer.i18n.AppLanguage

/** A bundled recording, `assets/voice/{en,fa}/<clipId>.ogg`, that [SoundFx.speak] can play in either language. */
interface VoiceClip {
    val clipId: String

    fun durationMs(language: AppLanguage): Long

    /** The words, for captions. */
    fun text(language: AppLanguage): String

    fun assetPath(language: AppLanguage): String = "voice/${language.code}/$clipId.ogg"
}
