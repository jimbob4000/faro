package io.github.brunogonzalezlla.faro.viewmodel

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.view.Surface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.brunogonzalezlla.faro.Pref
import io.github.brunogonzalezlla.faro.Prefs
import io.github.brunogonzalezlla.faro.audio.TrackInfo
import io.github.brunogonzalezlla.faro.get
import io.github.brunogonzalezlla.faro.observe
import io.github.brunogonzalezlla.faro.renderer.TrackKind
import io.github.brunogonzalezlla.faro.renderer.TrackState
import io.github.brunogonzalezlla.faro.service.AirPlayService
import io.github.brunogonzalezlla.faro.service.AirPlayService.ServerState
import io.github.brunogonzalezlla.faro.ui.screens.senderAppLabel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

enum class LocalNetworkAccess { GRANTED, ASK, SETTINGS }

@HiltViewModel
class MainViewModel @Inject constructor(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
    private var service: AirPlayService? = null

    private val _serverState = MutableStateFlow(ServerState.STOPPED)
    val serverState: StateFlow<ServerState> = _serverState.asStateFlow()

    private val _connectionCount = MutableStateFlow(0)
    val connectionCount: StateFlow<Int> = _connectionCount.asStateFlow()


    private val _videoAspect = MutableStateFlow(16f / 9f)
    val videoAspect: StateFlow<Float> = _videoAspect.asStateFlow()


    private val _prefStates = mutableMapOf<Pref<*>, StateFlow<*>>()

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> pref(p: Pref<T>): StateFlow<T> = _prefStates.getOrPut(p) {
        prefs.observe { this[p] }.stateIn(viewModelScope, SharingStarted.Eagerly, prefs[p])
    } as StateFlow<T>

    fun <T : Any> set(p: Pref<T>, v: T) { p.write(prefs, v) }


    private val _localNetwork = MutableStateFlow(LocalNetworkAccess.GRANTED)
    val localNetwork: StateFlow<LocalNetworkAccess> = _localNetwork.asStateFlow()
    fun setLocalNetwork(v: LocalNetworkAccess) { _localNetwork.value = v }

    // audio mode
    private val _audioOnly = MutableStateFlow(false)
    val audioOnly: StateFlow<Boolean> = _audioOnly.asStateFlow()
    private val _musicDismissed = MutableStateFlow(false)
    val musicDismissed: StateFlow<Boolean> = _musicDismissed.asStateFlow()
    private val _musicPlaying = MutableStateFlow(false)
    val musicPlaying: StateFlow<Boolean> = _musicPlaying.asStateFlow()
    // the sender's remote control is found: the TV can pause and skip
    private val _musicRemote = MutableStateFlow(false)
    val musicRemote: StateFlow<Boolean> = _musicRemote.asStateFlow()

    private val _videoPlaybackActive = MutableStateFlow(false)
    val videoPlaybackActive: StateFlow<Boolean> = _videoPlaybackActive.asStateFlow()

    // video channel polling but /play not received yet
    private val _videoSessionPending = MutableStateFlow(false)
    val videoSessionPending: StateFlow<Boolean> = _videoSessionPending.asStateFlow()

    // airplay video transport overlay state

    // bumping the tick shows the overlay and restarts its auto-hide timer
    private val _videoOverlayTick = MutableStateFlow(0L)
    val videoOverlayTick: StateFlow<Long> = _videoOverlayTick.asStateFlow()

    private val _videoPositionMs = MutableStateFlow(0L)
    val videoPositionMs: StateFlow<Long> = _videoPositionMs.asStateFlow()

    private val _videoDurationMs = MutableStateFlow(0L)
    val videoDurationMs: StateFlow<Long> = _videoDurationMs.asStateFlow()

    private val _videoPlaybackAspect = MutableStateFlow(16f / 9f)
    val videoPlaybackAspect: StateFlow<Float> = _videoPlaybackAspect.asStateFlow()


    private val _videoBufferedMs = MutableStateFlow(0L)
    val videoBufferedMs: StateFlow<Long> = _videoBufferedMs.asStateFlow()

    private val _musicPositionMs = MutableStateFlow(0L)
    val musicPositionMs: StateFlow<Long> = _musicPositionMs.asStateFlow()

    private val _musicDurationMs = MutableStateFlow(0L)
    val musicDurationMs: StateFlow<Long> = _musicDurationMs.asStateFlow()

    private val _videoBuffering = MutableStateFlow(false)
    val videoBuffering: StateFlow<Boolean> = _videoBuffering.asStateFlow()

    private val _videoTitle = MutableStateFlow("")
    val videoTitle: StateFlow<String> = _videoTitle.asStateFlow()

    private val _videoTracks = MutableStateFlow(TrackState.empty())
    val videoTracks: StateFlow<TrackState> = _videoTracks.asStateFlow()

    private val _videoSubtitle = MutableStateFlow("")
    val videoSubtitle: StateFlow<String> = _videoSubtitle.asStateFlow()

    /** "YouTube", "Safari"... for the player's "From ..." line; null for an unknown app. */
    private val _videoSenderLabel = MutableStateFlow<String?>(null)
    val videoSenderLabel: StateFlow<String?> = _videoSenderLabel.asStateFlow()
    private val _videoHasList = MutableStateFlow(false)
    val videoHasList: StateFlow<Boolean> = _videoHasList.asStateFlow()
    // from asking for another video until the sender plays it, or can't
    private val _videoSkipping = MutableStateFlow(false)
    val videoSkipping: StateFlow<Boolean> = _videoSkipping.asStateFlow()
    private var _videoSkipAt = 0L


    // optimistic for instant icon feedback, re-synced from the delayed snapshot
    private val _videoPlaying = MutableStateFlow(true)
    val videoPlaying: StateFlow<Boolean> = _videoPlaying.asStateFlow()
    private var _videoActionAt = 0L

    // null = idle, -1 = unknown, else 0..100


    private var _lastVideoPlaySeq = 0L

    private val _mirroringActive = MutableStateFlow(false)
    val mirroringActive: StateFlow<Boolean> = _mirroringActive.asStateFlow()

    private val _trackInfo = MutableStateFlow(TrackInfo())
    val trackInfo: StateFlow<TrackInfo> = _trackInfo.asStateFlow()


    // service binding
    fun bindService(svc: AirPlayService) {
        service = svc
        updateFromService()
    }

    fun unbindService() {
        service = null
    }

    fun startServer() {
        service?.startServer()
    }

    fun stopServer() {
        service?.stopServer()
    }

    fun onSurfaceAvailable(surface: Surface) {
        service?.setVideoSurface(surface)
    }

    fun onSurfaceDestroyed(surface: Surface) {
        service?.clearVideoSurface(surface)
    }

    fun onVideoPlaybackSurfaceAvailable(surface: Surface) {
        service?.setVideoPlaybackSurface(surface)
    }

    fun onVideoPlaybackSurfaceDestroyed(surface: Surface) {
        service?.clearVideoPlaybackSurface(surface)
    }

    fun toggleMusicPlayPause() {
        service?.togglePlayPause()
    }

    /** Back on the music screen: pauses the music on the iPhone and shows the home screen. */
    fun dismissMusic() {
        service?.dismissMusic()
    }

    fun nextTrack() {
        service?.dacpController?.nextItem()
    }

    fun skipVideo(next: Boolean) {
        val dacp = service?.dacpController ?: return
        _videoSkipping.value = true
        _videoSkipAt = SystemClock.elapsedRealtime()
        val sent = if (next) dacp.nextItem() else dacp.prevItem()
        sent.addListener({
            // refused: there is no such video
            if (runCatching { sent.get() }.isFailure) _videoSkipping.value = false
        }, Runnable::run)
    }

    fun previousTrack() {
        service?.dacpController?.prevItem()
    }

    fun toggleVideoPlayPause(showOverlay: Boolean = true) = setVideoPlaying(!_videoPlaying.value, showOverlay)

    fun setVideoPlaying(playing: Boolean, showOverlay: Boolean = true) {
        // pending session: there is no local media yet, nothing to toggle
        if (!_videoPlaybackActive.value) return
        _videoPlaying.value = playing
        _videoActionAt = SystemClock.elapsedRealtime()
        service?.setVideoPlaying(playing)
        if (showOverlay) showVideoOverlay()
    }

    fun showVideoOverlay() {
        _videoOverlayTick.value++
    }

    fun stopVideoPlayback() {
        service?.stopVideoPlayback()
    }

    fun seekVideoBy(deltaMs: Long) {
        service?.seekVideoBy(deltaMs)
    }

    /** Viewer's audio/subtitle pick on the TV; a null id turns subtitles off. */
    fun chooseVideoTrack(kind: TrackKind, id: String?) {
        service?.chooseVideoTrack(kind, id)
        service?.let { _videoTracks.value = it.videoTracks.value }
    }


    fun updateFromService() {
        service?.let {
            _serverState.value = it.serverState.value
            _connectionCount.value = it.connectionCount.value
            _videoAspect.value = it.videoAspect.value
            _audioOnly.value = it.audioOnly.value
            _musicDismissed.value = it.musicDismissed.value
            _musicPlaying.value = it.playing.value
            _musicRemote.value = it.remoteReady
            val videoActive = it.videoPlaybackActive.value
            val playSeq = it.videoPlaySeq.value
            if (playSeq != _lastVideoPlaySeq) {
                // fresh /play (incl. back-to-back): drop stale overlay and scrub state
                _lastVideoPlaySeq = playSeq
                _videoPlaying.value = true
                _videoActionAt = 0
                _videoOverlayTick.value = 0
                _videoSkipping.value = false
            }
            if (SystemClock.elapsedRealtime() - _videoSkipAt > VIDEO_SKIP_TIMEOUT_MS) _videoSkipping.value = false
            _videoPlaybackActive.value = videoActive
            _videoSessionPending.value = it.videoSessionPending()
            if (videoActive) {
                val info = it.videoPlaybackInfo.value
                _videoPositionMs.value = info.positionMs
                _videoDurationMs.value = info.durationMs
                _videoBuffering.value = info.buffering
                _videoBufferedMs.value = info.bufferedMs
                _videoPlaybackAspect.value = it.videoPlaybackAspect.value
                // stream metadata first, dmap second; senders rarely provide either for video
                _videoTitle.value = it.videoTitle.value.ifEmpty { it.trackInfo.value.title }
                _videoSenderLabel.value = senderAppLabel(it.videoSenderApp.value)
                _videoHasList.value = it.videoHasList()
                _videoTracks.value = it.videoTracks.value
                _videoSubtitle.value = it.videoSubtitle.value
                // stale snapshots must not overwrite a just-made optimistic action
                if (SystemClock.elapsedRealtime() - _videoActionAt > VIDEO_ACTION_SYNC_HOLD_MS) {
                    _videoPlaying.value = info.playing
                }
            } else {
                _videoPositionMs.value = 0
                _videoDurationMs.value = 0
                _videoBuffering.value = false
                _videoBufferedMs.value = 0
                _videoHasList.value = false
                _videoTracks.value = TrackState.empty()
                _videoSubtitle.value = ""
            }
            _musicPositionMs.value = it.currentPositionMs()
            // 0 hides the progress line: better none than a wrong one
            _musicDurationMs.value = if (it.positionKnown.value) it.durationMs.value else 0
            _mirroringActive.value = it.mirroringActive.value
            _trackInfo.value = it.trackInfo.value
        }
    }

    private companion object {
        // raise if the play/pause icon flickers back right after a local toggle
        const val VIDEO_ACTION_SYNC_HOLD_MS = 700L
        const val VIDEO_SKIP_TIMEOUT_MS = 15_000L
    }
}
