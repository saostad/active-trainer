package com.activetrainer.audio

import com.activetrainer.i18n.AppLanguage

/** The coach's general lines, by name; their words are in `tools/voice/coach_lines.txt`. */
enum class VoiceCue : VoiceClip {
    BREATHE_IN, BREATHE_OUT, REST_BREATHE,

    COUNT_3, COUNT_2, COUNT_1, COUNT_GO,
    WORKOUT_GO, WORKOUT_REST, WORKOUT_HALFWAY,
    MOVE_FIRST, MOVE_NEXT, MOVE_LAST, SET_SAME, REST_MARCH, REST_WATER, DO_WITH_ME,

    FIXED, NICE_FORM, POSE_MASTERED, GOAL_REACHED, SET_DONE, TARGET_HIGH,

    STEP_BACK, SAFE_DISTANCE, PAUSED_RAISE_HAND,
    SEE_STAND, SEE_SIDE, SEE_FLOOR,

    WAIT_STAND, WAIT_KNEE, WAIT_BACK, WAIT_NECK, WAIT_DISC, WAIT_VEINS, WAIT_STRETCH,
    WELCOME_KNEE, WELCOME_BACK, WELCOME_NECK, WELCOME_DISC, WELCOME_VEINS, WELCOME_STRETCH, WELCOME_HEART, WELCOME_DESK, WELCOME_YOGA, WELCOME_WORKOUT,
    DONE_KNEE, DONE_BACK, DONE_NECK, DONE_DISC, DONE_VEINS, DONE_STRETCH, DONE_HEART, DONE_DESK, YOGA_COMPLETE, WORKOUT_COMPLETE,

    PAIN_BEFORE, PAIN_AFTER, PAIN_ANSWER,

    HOME_HELLO, VOICE_SAMPLE,
    HEART_READY, HEART_UNWELL, WELCOME_HEART_CARE, HEART_TALK, HEART_BREATHE, HEART_COOL_DOWN, HEART_DONE;

    override val clipId: String = name.lowercase()

    private val line: CoachLine by lazy { CoachLines.get(clipId) }

    override fun durationMs(language: AppLanguage): Long = line.durationMs(language)

    override fun text(language: AppLanguage): String = line.text(language)

    companion object {
        fun forCountdown(seconds: Int): VoiceCue? = when (seconds) {
            3 -> COUNT_3
            2 -> COUNT_2
            1 -> COUNT_1
            else -> null
        }
    }
}
