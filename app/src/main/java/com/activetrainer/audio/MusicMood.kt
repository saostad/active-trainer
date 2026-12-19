package com.activetrainer.audio

/** How a stretch of a session should feel; each mood plays its own playlist. */
enum class MusicMood {
    /** Slow, soft tracks for yoga and cool-downs. */
    CALM,

    /** Upbeat house and groove, about 115–130 BPM, for stretching and mobility work. */
    ENERGY,

    /** Driving EDM and techno, 130–170 BPM, for cardio and strength. */
    POWER,
    ;

    val playlist: List<SoundFx.Music> by lazy { SoundFx.Music.entries.filter { it.mood == this } }
}
