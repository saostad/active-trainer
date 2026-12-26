package com.activetrainer.audio

import com.activetrainer.settings.CoachVoiceKind

/**
 * Which of the two recorded voices the coach speaks with, and how fast. Set with the settings, like the language, so
 * that sessions plan their pauses for the voice that is heard.
 */
object CoachVoice {
    @Volatile
    var kind = CoachVoiceKind.WOMAN
        private set

    /** 1 is the speed of the recordings. */
    @Volatile
    var speed = 1f
        private set

    fun use(kind: CoachVoiceKind, speedPercent: Int) {
        this.kind = kind
        speed = speedPercent / 100f
    }

    /** Where this voice's recordings are, among the voice assets. */
    val folder: String get() = if (kind == CoachVoiceKind.MAN) "voice/man" else "voice"

    /** How long a recording takes to say, from its length in each voice. */
    internal fun lasting(womanMs: Long, manMs: Long): Long = ((if (kind == CoachVoiceKind.MAN) manMs else womanMs) / speed).toLong()
}
