package io.github.brunogonzalezlla.faro

import io.github.brunogonzalezlla.faro.audio.MusicProgress
import io.github.brunogonzalezlla.faro.audio.musicProgress
import io.github.brunogonzalezlla.faro.audio.sameTrackLength
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicProgressTest {
    private val second = 44100L

    private fun report(startMs: Long, positionMs: Long, durationMs: Long = 180_000, previous: MusicProgress? = null) =
        musicProgress(startMs * 441 / 10, (startMs + positionMs) * 441 / 10, (startMs + durationMs) * 441 / 10, previous)!!

    @Test fun `position within a track`() {
        assertEquals(30_000, report(0, 30_000).positionMs)
        assertEquals(180_000, report(0, 30_000).durationMs)
    }

    // as logged from an iPhone: 20 ms, then 1.12 s later 130 ms
    @Test fun `timer does not run ahead of a new track and fall back`() {
        val old = report(0, 100_000)
        val announced = report(100_000, 20, previous = old)
        val corrected = report(101_010, 130, previous = announced)
        assertEquals(130, corrected.positionMs)
        assertEquals(corrected.positionMs.toDouble(), (announced.positionMs + 1120).toDouble(), 50.0)
    }

    @Test fun `track of another length is new even right after a skip`() =
        assertEquals(-980, report(1_500, 20, durationMs = 200_000, previous = report(0, 20)).positionMs)

    @Test fun `joining in the middle of a track is taken as is`() =
        assertEquals(3_300, report(0, 3_300).positionMs)

    @Test fun `rtp time may wrap around during a track`() {
        val start = (1L shl 32) - 10 * second
        assertEquals(MusicProgress(20_000, 180_000, start), musicProgress(start, 10 * second, 170 * second, null))
    }

    @Test fun `degenerate progress is ignored`() {
        assertNull(musicProgress(5, 5, 5, null))
        assertNull(musicProgress(5, 5, 4, null))
    }

    @Test fun `track length tells whether a paused sender changed track`() {
        assertTrue(sameTrackLength(210_000, 210_004))
        assertFalse(sameTrackLength(210_000, 295_000))
        assertFalse(sameTrackLength(0, 210_000))
    }
}
