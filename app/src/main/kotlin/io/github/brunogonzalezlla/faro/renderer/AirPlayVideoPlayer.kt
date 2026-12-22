package io.github.brunogonzalezlla.faro.renderer

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

// rate is 0 while buffering; speed is the configured rate regardless of pause state
// native reads the effective rate, overlay reads playWhenReady
data class PlaybackSnapshot(
    val position: Float,
    val duration: Float,
    val rate: Float,
    val ready: Boolean,
    val playWhenReady: Boolean,
    val buffering: Boolean = false,
    /** seconds of media loaded ahead; drives the buffered range on the progress bar */
    val buffered: Float = 0f,
)

// exoplayer calls stay on the main thread; native only reads the onPlaybackInfo snapshot
class AirPlayVideoPlayer(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var pendingSurface: Surface? = null
    private var clientGain = 1f
    private var hidden = false
    private var currentLocation: String? = null
    private var decoderAttempt = DecoderAttempt.HARDWARE

    var onPlaybackInfo: ((PlaybackSnapshot) -> Unit)? = null
    var onVideoSize: ((width: Int, height: Int, aspect: Float) -> Unit)? = null
    var onTitle: ((String?) -> Unit)? = null
    var onEnded: (() -> Unit)? = null
    /** selectable audio and subtitle renditions, refreshed whenever the player's tracks change */
    var onTracks: ((List<TrackOption>) -> Unit)? = null
    /** current subtitle text ("" when none is on screen) */
    var onSubtitle: ((String) -> Unit)? = null

    private var trackGroups: List<Tracks.Group> = emptyList()

    private val _reportTick = object : Runnable {
        override fun run() {
            _reportPlaybackInfo()
            mainHandler.postDelayed(this, REPORT_INTERVAL_MS)
        }
    }

    private val _listener = object : Player.Listener {
        @androidx.annotation.OptIn(UnstableApi::class)
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            // the error may carry the host or playlist lines of what the owner is watching
            Log.w(TAG, "playback error ${error.errorCodeName}")
            val location = currentLocation
            val format = (error as? ExoPlaybackException)?.rendererFormat
            val next = nextDecoderAttempt(decoderAttempt, error.errorCode, format?.width ?: -1, format?.height ?: -1)
            if (location != null && next != null) {
                val failed = player
                val positionMs = failed?.currentPosition ?: 0L
                Log.i(TAG, "$decoderAttempt decoding failed on ${format?.width}x${format?.height}; retrying as $next at ${positionMs}ms")
                // not from inside the failing player's own callback; skip if a stop or new /play came first
                mainHandler.post {
                    if (player === failed) _start(location, positionMs, next)
                }
                return
            }
            onEnded?.invoke()
        }
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED) onEnded?.invoke()
        }
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            // duration is usually established here (esp. hls): report so the held /play releases
            _reportPlaybackInfo()
        }
        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            onTitle?.invoke(mediaMetadata.title?.toString())
        }
        override fun onTracksChanged(tracks: Tracks) {
            trackGroups = tracks.groups
            val options = _trackOptions(tracks.groups)
            Log.i(TAG, "tracks: " + options.joinToString { "${it.kind}/${it.language}/${it.label}${if (it.isDefault) "*" else ""}" })
            onTracks?.invoke(options)
        }
        override fun onCues(cueGroup: CueGroup) {
            onSubtitle?.invoke(cueGroup.cues.mapNotNull { it.text?.toString() }.joinToString("\n"))
        }
        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.height == 0) return
            val width = (videoSize.width * videoSize.pixelWidthHeightRatio).toInt()
            onVideoSize?.invoke(width, videoSize.height, width.toFloat() / videoSize.height)
        }
    }

    fun play(location: String, startPositionSeconds: Float) = mainHandler.post {
        _start(location, (startPositionSeconds * 1000).toLong(), DecoderAttempt.HARDWARE)
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun _start(location: String, startPositionMs: Long, attempt: DecoderAttempt) {
        // recycling must not report the stopped sentinel: senders poll right after /play
        _stopInternal(reportStopped = false)
        currentLocation = location
        decoderAttempt = attempt
        val builder = if (attempt.software) ExoPlayer.Builder(context, _softwareOnlyRenderers()) else ExoPlayer.Builder(context)
        val p = builder.setMediaSourceFactory(_mediaSourceFactory()).build().also {
            it.addListener(_listener)
            pendingSurface?.let { s -> it.setVideoSurface(s) }
            it.volume = clientGain
            // subtitles stay off until the track model picks one (see selectTrack)
            it.trackSelectionParameters = it.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, hidden)
                .build()
            if (attempt.capped) {
                // picks a smaller HLS variant; a single-rendition stream still plays as is
                it.trackSelectionParameters = it.trackSelectionParameters.buildUpon()
                    .setMaxVideoSize(CAPPED_VIDEO_SIZE.maxWidth, CAPPED_VIDEO_SIZE.maxHeight)
                    .build()
            }
        }
        player = p
        p.setMediaItem(MediaItem.fromUri(location), startPositionMs)
        p.playWhenReady = true
        p.prepare()
        onPlaybackInfo?.invoke(PlaybackSnapshot(startPositionMs / 1000f, 0f, 0f, false, true))
        mainHandler.postDelayed(_reportTick, REPORT_INTERVAL_MS)
    }

    // Senders hand an Apple TV the same URL their own AVPlayer would load, and some video hosts only
    // serve media to Apple's player identity; follow http<->https redirects like AVPlayer does.
    @androidx.annotation.OptIn(UnstableApi::class)
    private fun _mediaSourceFactory() = DefaultMediaSourceFactory(
        DefaultDataSource.Factory(
            context,
            DefaultHttpDataSource.Factory()
                .setUserAgent(APPLE_PLAYER_USER_AGENT)
                .setAllowCrossProtocolRedirects(true),
        ),
    )

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun _softwareOnlyRenderers() = DefaultRenderersFactory(context).setMediaCodecSelector { mime, secure, tunneling ->
        softwareOnlyIfAny(MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)) {
            isSoftwareDecoder(it.name, it.softwareOnly)
        }
    }

    /** Applies the track model's choice; a null id turns subtitles off (ignored for audio). */
    fun selectTrack(kind: TrackKind, id: String?) = mainHandler.post {
        val p = player ?: return@post
        val type = if (kind == TrackKind.AUDIO) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
        val builder = p.trackSelectionParameters.buildUpon()
        val target = id?.let { _groupAndIndex(it) }
        if (target == null) {
            if (kind == TrackKind.TEXT) builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).clearOverridesOfType(C.TRACK_TYPE_TEXT)
            else return@post
        } else {
            val (group, index) = target
            builder.setTrackTypeDisabled(type, kind == TrackKind.AUDIO && hidden)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
        }
        val params = builder.build()
        if (params != p.trackSelectionParameters) p.trackSelectionParameters = params
    }

    private fun _groupAndIndex(id: String): Pair<Tracks.Group, Int>? {
        val parts = id.split(':')
        val group = parts.getOrNull(0)?.toIntOrNull()?.let { trackGroups.getOrNull(it) } ?: return null
        val index = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0 until group.length } ?: return null
        return group to index
    }

    private fun _trackOptions(groups: List<Tracks.Group>): List<TrackOption> = buildList {
        groups.forEachIndexed { g, group ->
            val kind = when (group.type) {
                C.TRACK_TYPE_AUDIO -> TrackKind.AUDIO
                C.TRACK_TYPE_TEXT -> TrackKind.TEXT
                else -> return@forEachIndexed
            }
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val f = group.getTrackFormat(i)
                val label = f.label
                val lowered = label?.lowercase().orEmpty()
                add(TrackOption(
                    id = "$g:$i",
                    kind = kind,
                    language = f.language?.takeIf { it != C.LANGUAGE_UNDETERMINED },
                    label = label,
                    isDefault = f.selectionFlags and C.SELECTION_FLAG_DEFAULT != 0,
                    isForced = f.selectionFlags and C.SELECTION_FLAG_FORCED != 0,
                    isAutoGenerated = "auto" in lowered,
                    isOriginal = when {
                        f.roleFlags and C.ROLE_FLAG_MAIN != 0 || "original" in lowered -> true
                        f.roleFlags and C.ROLE_FLAG_DUB != 0 || "dubbed" in lowered -> false
                        else -> null
                    },
                ))
            }
        }
    }

    // pushes the current position/ready state to the native side right away (used on reattach)
    fun reportPlaybackInfoNow() = mainHandler.post { _reportPlaybackInfo() }

    fun scrub(positionSeconds: Float) = mainHandler.post {
        player?.seekTo((positionSeconds * 1000).toLong())
    }

    fun setRate(rate: Float) = mainHandler.post {
        val p = player ?: return@post
        if (rate <= 0f) {
            p.playWhenReady = false
        } else {
            p.playbackParameters = PlaybackParameters(rate.coerceAtLeast(0.1f))
            p.playWhenReady = true
        }
    }

    // local-only: the sender self-syncs from its next /playback-info poll
    fun setPlaying(playing: Boolean) = mainHandler.post {
        player?.playWhenReady = playing
    }

    // linear, unity unless sender volume isn't synced to receiver
    fun setClientGain(gain: Float) = mainHandler.post {
        clientGain = gain
        player?.volume = gain
    }

    /**
     * A hidden video plays without opening a sound output: some TVs run out of them.
     * Not drawing it is up to the screen.
     */
    fun setHidden(hide: Boolean) = mainHandler.post {
        hidden = hide
        val p = player ?: return@post
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, hide)
            .build()
    }

    fun seekBy(deltaMs: Long) = mainHandler.post {
        val p = player ?: return@post
        var target = (p.currentPosition + deltaMs).coerceAtLeast(0)
        val duration = p.duration
        if (duration != C.TIME_UNSET) {
            target = target.coerceAtMost(duration)
        }
        p.seekTo(target)
    }

    fun setSurface(surface: Surface) = mainHandler.post {
        pendingSurface = surface
        player?.setVideoSurface(surface)
    }

    // no-op if a newer surface already replaced this one
    fun clearSurface(surface: Surface) = mainHandler.post {
        if (pendingSurface !== surface) return@post
        pendingSurface = null
        player?.setVideoSurface(null)
    }

    fun stop() = mainHandler.post { _stopInternal(reportStopped = true) }

    private fun _stopInternal(reportStopped: Boolean) {
        mainHandler.removeCallbacks(_reportTick)
        player?.let {
            it.removeListener(_listener)
            it.release()
        }
        player = null
        currentLocation = null
        trackGroups = emptyList()
        // duration=-1 is the "video finished" sentinel for the playback-info handler
        if (reportStopped) {
            onPlaybackInfo?.invoke(PlaybackSnapshot(0f, -1f, 0f, false, false))
        }
    }

    private fun _reportPlaybackInfo() {
        val p = player ?: return
        val durationMs = p.duration
        val position = p.currentPosition / 1000f
        // 0 = live/unknown (TIME_UNSET); a real value only exists for vod
        val duration = if (durationMs == C.TIME_UNSET) 0f else durationMs / 1000f
        val rate = if (p.playWhenReady && p.playbackState == Player.STATE_READY) p.playbackParameters.speed else 0f
        // readyToPlay = the timeline is established, NOT exoplayer's buffering state: for vod that means the duration is known; for live there is no duration so being playable is enough. the sender holds its timeline (and /play) until this, so it must not go true early
        val ready = if (p.isCurrentMediaItemLive) p.playbackState == Player.STATE_READY
                    else durationMs != C.TIME_UNSET
        onPlaybackInfo?.invoke(
            PlaybackSnapshot(
                position = position,
                duration = duration,
                rate = rate,
                ready = ready,
                playWhenReady = p.playWhenReady,
                buffering = p.playbackState == Player.STATE_BUFFERING,
                buffered = p.bufferedPosition / 1000f,
            )
        )
    }

    companion object {
        private const val TAG = "AirPlayVideoPlayer"
        private const val APPLE_PLAYER_USER_AGENT = "AppleCoreMedia/1.0.0.22K557 (Apple TV; U; CPU OS 18_3 like Mac OS X; en_us)"
        private const val REPORT_INTERVAL_MS = 250L
    }
}
