package com.activetrainer.game.motion

import com.activetrainer.audio.SoundFx
import com.activetrainer.game.Game
import com.activetrainer.settings.AppSettings
import com.activetrainer.trainer.GuidedMove
import com.activetrainer.trainer.MuscleLibrary

/** Run one real step with its normal tracking, voice script and log. Never award a whole class record. */
internal fun GuidedMove.practice(settings: AppSettings, sound: SoundFx, memory: CoachMemory): Game {
    val s = settings.copy(maxPlayers = kind.playerLimit(settings.maxPlayers))
    val name = key.substringAfter(':')
    return when (key.substringBefore(':')) {
        "morning" -> MorningWorkoutGame(s, sound, memory = memory, single = MorningExercise.valueOf(name))
        "yoga" -> YogaTrainerGame(s, sound, memory = memory, single = YogaPose.valueOf(name))
        "circuit" -> CircuitGame(s, sound, memory = memory, program = MuscleLibrary.circuitKinds.entries.single { it.value == kind }.key,
            single = CircuitMove.valueOf(name))
        "desk" -> DeskReliefGame(s, sound, memory = memory, program = MuscleLibrary.reliefKinds.entries.single { it.value == kind }.key,
            single = DeskExercise.valueOf(name))
        else -> error("Unsupported exercise family")
    }
}
