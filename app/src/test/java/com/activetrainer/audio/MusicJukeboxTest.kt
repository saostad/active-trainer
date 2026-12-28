package com.activetrainer.audio

import com.activetrainer.game.GameKind
import com.activetrainer.game.motion.DeskReliefPhase
import com.activetrainer.game.motion.WorkoutPhase
import com.activetrainer.settings.MusicStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MusicJukeboxTest {
    @Test
    fun allMusicTracksHaveTitlesDistinctResourcesAndEveryMoodHasAMultiTrackPlaylist() {
        assertEquals(SoundFx.Music.entries.size, SoundFx.Music.entries.map { it.resource }.toSet().size)
        assertTrue(SoundFx.Music.entries.all { it.title.isNotBlank() })
        for (mood in MusicMood.entries) {
            val pl = mood.playlist
            assertTrue("$mood playlist should have >= 4 songs, got ${pl.size}", pl.size >= 4)
            assertEquals("$mood playlist has duplicate tracks", pl.size, pl.toSet().size)
            assertTrue(pl.all { it.mood == mood })
        }
    }

    @Test
    fun deskAndKneeSessionsPlayUpbeatMusicThroughEveryPhase() {
        assertEquals(MusicMood.ENERGY, GameKind.DESK_RELIEF.musicMood)
        assertEquals(MusicMood.ENERGY, GameKind.KNEE_CARE.musicMood)
        assertEquals(MusicMood.CALM, GameKind.HAND_CARE.musicMood)
        assertEquals(MusicMood.CALM, GameKind.BARBER_HANDS.musicMood)
        assertEquals(MusicMood.POWER, GameKind.FULL_BODY_BURN.musicMood)
        assertEquals(MusicMood.POWER, GameKind.LOW_IMPACT_CARDIO.musicMood)
        assertEquals(MusicMood.ENERGY, GameKind.BACK_CORE.musicMood)
        assertEquals(MusicMood.POWER, GameKind.HEART_HEALTH.musicMood)
        assertEquals(MusicMood.ENERGY, GameKind.VEIN_CARE.musicMood)
        assertEquals(MusicMood.CALM, GameKind.NECK_CARE.musicMood)
        assertEquals(MusicMood.CALM, GameKind.DISC_CARE.musicMood)
        assertEquals(MusicMood.CALM, GameKind.BODY_STRETCH.musicMood)
        assertEquals(MusicMood.CALM, GameKind.ADVANCED_YOGA.musicMood)
        // One mood for every phase keeps the same playlist, so a phase change never cuts the song.
        assertTrue(DeskReliefPhase.entries.groupBy { it.program }.values.all { phases -> phases.map { it.mood }.distinct().size == 1 })
        assertEquals(MusicMood.ENERGY, DeskReliefPhase.KNEE_QUADS.mood)
        assertEquals(MusicMood.POWER, WorkoutPhase.CARDIO.mood)
        assertEquals(MusicMood.POWER, WorkoutPhase.STRENGTH.mood)
        assertEquals(MusicMood.CALM, WorkoutPhase.COOLDOWN.mood)
        assertEquals(MusicMood.CALM, GameKind.YOGA_TRAINER.musicMood)
        assertEquals(MusicMood.CALM, GameKind.YOGA_FLOW.musicMood)
    }

    @Test
    fun musicStyleOverridesTheSessionMood() {
        for (mood in MusicMood.entries) assertEquals(mood, MusicStyle.MATCH_SESSION.resolve(mood))
        assertEquals(MusicMood.ENERGY, MusicStyle.ENERGETIC.resolve(MusicMood.CALM))
        assertEquals(MusicMood.POWER, MusicStyle.ENERGETIC.resolve(MusicMood.POWER))
        for (mood in MusicMood.entries) assertEquals(MusicMood.CALM, MusicStyle.CALM.resolve(mood))
        assertEquals(MusicStyle.MATCH_SESSION, com.activetrainer.settings.AppSettings().musicStyle)
    }

    @Test
    fun jukeboxIsIdempotentCoversPlaylistWithoutImmediateRepeatsAndRemembersAcrossStop() {
        val jukebox = MusicJukebox(Random(17))
        val playlist = MusicMood.POWER.playlist

        assertTrue(jukebox.setPlaylist(playlist))
        assertFalse(jukebox.setPlaylist(playlist))

        val firstCycle = mutableListOf(checkNotNull(jukebox.currentTrack))
        repeat(playlist.size - 1) {
            assertTrue(jukebox.onTrackCompleted(24_000))
            val prev = firstCycle.last()
            val cur = checkNotNull(jukebox.currentTrack)
            assertNotEquals("Back-to-back repeat within cycle", prev, cur)
            firstCycle += cur
        }
        assertEquals(playlist.toSet(), firstCycle.toSet())

        val endOfCycle = checkNotNull(jukebox.currentTrack)
        assertTrue(jukebox.onTrackCompleted(24_000))
        assertNotEquals(endOfCycle, jukebox.currentTrack)

        val beforeStop = checkNotNull(jukebox.currentTrack)
        assertTrue(jukebox.setPlaylist(emptyList()))
        assertNull(jukebox.currentTrack)
        assertTrue(jukebox.setPlaylist(playlist))
        assertNotEquals(beforeStop, jukebox.currentTrack)
    }

    @Test
    fun shortTracksLoopOnceLongTracksRotateImmediatelyAndSingleTrackNeverRotates() {
        val jukebox = MusicJukebox(Random(9))
        val playlist = MusicMood.CALM.playlist
        jukebox.setPlaylist(playlist)
        val first = checkNotNull(jukebox.currentTrack)

        assertFalse(jukebox.onTrackCompleted(14_545))
        assertEquals(first, jukebox.currentTrack)
        assertTrue(jukebox.onTrackCompleted(14_545))
        val second = checkNotNull(jukebox.currentTrack)
        assertNotEquals(first, second)

        assertTrue(jukebox.onTrackCompleted(24_000))
        assertNotEquals(second, jukebox.currentTrack)

        assertTrue(jukebox.setPlaylist(listOf(SoundFx.Music.YOGA_ZEN)))
        assertFalse(jukebox.onTrackCompleted(15_000))
        assertFalse(jukebox.onTrackCompleted(15_000))
        assertEquals(SoundFx.Music.YOGA_ZEN, jukebox.currentTrack)
    }
}
