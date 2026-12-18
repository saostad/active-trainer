package com.activetrainer.audio

import com.activetrainer.game.GameKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MusicJukeboxTest {
    @Test
    fun allMusicTracksHaveTitlesDistinctResourcesAndSessionsHaveMultiTrackPlaylists() {
        assertEquals(15, SoundFx.Music.entries.size)
        assertEquals(15, SoundFx.Music.entries.map { it.resource }.toSet().size)
        assertTrue(SoundFx.Music.entries.all { it.title.isNotBlank() })

        for (kind in GameKind.entries) {
            if (kind.backgroundMusic != null) {
                val pl = kind.backgroundPlaylist
                assertTrue("${kind.name} playlist should have >= 4 songs, got ${pl.size}", pl.size >= 4)
                assertEquals("${kind.name} playlist has duplicate tracks", pl.size, pl.toSet().size)
            } else {
                assertTrue(kind.backgroundPlaylist.isEmpty())
            }
        }
    }

    @Test
    fun jukeboxIsIdempotentCoversPlaylistWithoutImmediateRepeatsAndRemembersAcrossStop() {
        val jukebox = MusicJukebox(Random(17))
        val playlist = SoundFx.Music.WORKOUT_CARDIO_PLAYLIST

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
        val playlist = SoundFx.Music.ZEN_PLAYLIST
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
