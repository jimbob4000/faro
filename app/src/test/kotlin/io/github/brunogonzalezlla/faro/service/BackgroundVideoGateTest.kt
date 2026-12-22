package io.github.brunogonzalezlla.faro.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundVideoGateTest {
    private val gate = BackgroundVideoGate()

    @Test fun withoutMusicAVideoShowsAtOnce() {
        assertTrue(gate.onPlay())
        assertFalse(gate.holding)
        assertFalse(gate.release())
    }

    @Test fun anAdvertDuringMusicIsNeverShown() {
        gate.musicPlaying = true
        assertFalse(gate.onPlay())
        gate.onRate(1f)
        assertFalse(gate.release())
        gate.drop()
        gate.musicPlaying = false
        assertFalse(gate.release())
    }

    @Test fun aChosenVideoShowsOnceTheMusicStops() {
        gate.musicPlaying = true
        assertFalse(gate.onPlay())
        gate.onRate(1f)
        gate.musicPlaying = false
        assertTrue(gate.release())
        assertFalse(gate.release())
    }

    @Test fun aPausedVideoWaitsUntilItPlays() {
        gate.musicPlaying = true
        gate.onPlay()
        gate.onRate(0f)
        gate.musicPlaying = false
        assertFalse(gate.release())
        gate.onRate(1f)
        assertTrue(gate.release())
    }

    @Test fun aVideoAfterTheMusicStoppedIsNotHeld() {
        gate.musicPlaying = true
        gate.onPlay()
        gate.musicPlaying = false
        assertTrue(gate.onPlay())
        assertFalse(gate.holding)
    }
}
