package io.github.brunogonzalezlla.faro.audio

import android.graphics.Bitmap

data class TrackInfo(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val genre: String = "",
    val durationMs: Long = 0,
    val coverArt: Bitmap? = null,
) {
    /**
     * May the cover shown with [previous] belong to this track too? Senders send a track's cover
     * apart from its names, and none at all for some tracks (a web page's video, say).
     */
    fun mayShareCoverWith(previous: TrackInfo): Boolean = when {
        title == previous.title && artist == previous.artist && album == previous.album -> true
        else -> album.isNotEmpty() && album == previous.album && artist == previous.artist
    }

    companion object {
        fun fromDmap(map: Map<String, Any>, existingArt: Bitmap? = null): TrackInfo {
            // DMAP data is often wrapped in mlit container
            val flat = _flatten(map)
            return TrackInfo(
                title = flat["minm"] as? String ?: "",
                artist = flat["asar"] as? String ?: "",
                album = flat["asal"] as? String ?: "",
                genre = flat["asgn"] as? String ?: "",
                durationMs = (flat["astm"] as? Long) ?: 0L,
                coverArt = existingArt,
            )
        }

        @Suppress("UNCHECKED_CAST")
        private fun _flatten(map: Map<String, Any>): Map<String, Any> {
            val result = mutableMapOf<String, Any>()
            for ((k, v) in map) {
                if (v is Map<*, *>) {
                    result.putAll(_flatten(v as Map<String, Any>))
                } else {
                    result[k] = v
                }
            }
            return result
        }
    }
}
