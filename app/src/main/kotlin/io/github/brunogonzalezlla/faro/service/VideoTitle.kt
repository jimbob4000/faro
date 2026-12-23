package io.github.brunogonzalezlla.faro.service

/**
 * The title to show for a video: the one its app sent, then the stream's own, then the one that came
 * with the sound. [trackBefore] is the track known when the video began: that is the music it
 * interrupted, which may come from another app, so it never names the video.
 */
fun videoTitle(sent: String, stream: String, track: String, trackBefore: String): String =
    sent.ifBlank { stream.ifBlank { if (track == trackBefore) "" else track } }
