package io.github.brunogonzalezlla.faro.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class TimeFormatTest {
    @Test fun underOneHour() = assertEquals("4:05", formatPlaybackTime(245_000))
    @Test fun zero() = assertEquals("0:00", formatPlaybackTime(0))
    @Test fun overOneHour() = assertEquals("1:02:03", formatPlaybackTime(3_723_000))
    @Test fun negativeClampsToZero() = assertEquals("0:00", formatPlaybackTime(-5_000))
    @Test fun remainingHasMinus() = assertEquals("-3:20", formatRemaining(positionMs = 40_000, durationMs = 240_000))
    @Test fun roundsLikeTheIphone() {
        assertEquals("0:30", formatPlaybackTime(29_730L.toNearestSecond()))
        assertEquals("0:29", formatPlaybackTime(29_499L.toNearestSecond()))
        assertEquals("0:00", formatPlaybackTime((-700L).toNearestSecond()))
    }
}
