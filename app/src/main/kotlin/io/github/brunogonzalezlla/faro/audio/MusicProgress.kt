package io.github.brunogonzalezlla.faro.audio

import kotlin.math.abs

/** Track position at the time of a report; negative while the track is still waiting to start. */
data class MusicProgress(val positionMs: Long, val durationMs: Long, val start: Long)

private const val RTP_RATE = 44100L
private const val RTP_WRAP = 1L shl 32
private const val EARLY_ANNOUNCE_MS = 1000L

/**
 * Converts the sender's progress (32-bit rtp times) to a position. Null for the degenerate
 * progress sent around pause and resume.
 *
 * iPhones announce a new track about a second before it starts, as if it had started already,
 * and correct that a second later. So a track that just began is taken to be waiting, or the
 * timer would count to 0:01 and fall back to 0:00.
 */
fun musicProgress(start: Long, curr: Long, end: Long, previous: MusicProgress?): MusicProgress? {
    val durationMs = rtpMs(end, start)
    if (durationMs <= 0) return null
    val positionMs = rtpMs(curr, start)
    // the correction moves the start as well, but only by that second
    val newTrack = previous == null || !sameTrackLength(previous.durationMs, durationMs) ||
        abs(rtpMs(start, previous.start)) >= 2 * EARLY_ANNOUNCE_MS
    val early = newTrack && positionMs < EARLY_ANNOUNCE_MS
    return MusicProgress(if (early) positionMs - EARLY_ANNOUNCE_MS else positionMs, durationMs, start)
}

/**
 * After an unreliable report, whether a position known from before still holds: only its
 * duration can be trusted, and a different one means the sender moved to another track.
 */
fun sameTrackLength(knownMs: Long, reportedMs: Long): Boolean = abs(knownMs - reportedMs) < 1000

// rtp times wrap around at 32 bits, possibly in the middle of a track
private fun rtpMs(a: Long, b: Long): Long {
    val d = (a - b).mod(RTP_WRAP)
    return (if (d >= RTP_WRAP / 2) d - RTP_WRAP else d) * 1000 / RTP_RATE
}
