package io.github.brunogonzalezlla.faro.service

/**
 * Keeps videos that start by themselves (adverts in a feed) from interrupting music.
 *
 * An iPhone sends the videos an app plays to the TV it is sending music to, muted autoplaying
 * ones included, and the music goes on. So a video that arrives while music is coming in is held
 * (played unseen and unheard, as the sender expects it to play) and shown only if the music
 * stops while the sender still wants it playing.
 *
 * Pure logic so it can be unit-tested; not thread-safe by itself (callers serialize access).
 */
class BackgroundVideoGate {
    /** Is music coming in? Mirroring's sound does not count. */
    var musicPlaying = false

    var holding = false
        private set

    private var paused = false

    /** True to show the video now; false when it is held. */
    fun onPlay(): Boolean {
        paused = false
        holding = musicPlaying
        return !holding
    }

    fun onRate(rate: Float) {
        paused = rate <= 0f
    }

    fun drop() {
        holding = false
    }

    /** True once, when the held video may be shown. */
    fun release(): Boolean {
        if (!holding || musicPlaying || paused) return false
        holding = false
        return true
    }
}
