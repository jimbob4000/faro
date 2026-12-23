package io.github.brunogonzalezlla.faro.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import android.view.Surface
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.media.app.NotificationCompat as MediaNotificationCompat
import io.github.brunogonzalezlla.faro.MainActivity
import io.github.brunogonzalezlla.faro.Prefs
import io.github.brunogonzalezlla.faro.R
import io.github.brunogonzalezlla.faro.withAppLanguage
import io.github.brunogonzalezlla.faro.audio.DacpController
import io.github.brunogonzalezlla.faro.audio.directDacpAddress
import io.github.brunogonzalezlla.faro.audio.DacpPlayer
import io.github.brunogonzalezlla.faro.audio.DmapParser
import io.github.brunogonzalezlla.faro.audio.MusicProgress
import io.github.brunogonzalezlla.faro.audio.TrackInfo
import io.github.brunogonzalezlla.faro.audio.VolumeBroadcast
import io.github.brunogonzalezlla.faro.audio.VolumeStepper
import io.github.brunogonzalezlla.faro.audio.musicProgress
import io.github.brunogonzalezlla.faro.audio.progressFloor
import io.github.brunogonzalezlla.faro.audio.sameTrackLength
import io.github.brunogonzalezlla.faro.bridge.LogListener
import io.github.brunogonzalezlla.faro.bridge.NativeBridge
import io.github.brunogonzalezlla.faro.bridge.RaopCallbackHandler
import io.github.brunogonzalezlla.faro.changes
import io.github.brunogonzalezlla.faro.discovery.MdnsService
import io.github.brunogonzalezlla.faro.discovery.NsdServiceManager
import io.github.brunogonzalezlla.faro.get
import io.github.brunogonzalezlla.faro.hasLocalNetwork
import io.github.brunogonzalezlla.faro.observe
import io.github.brunogonzalezlla.faro.realDisplaySize
import io.github.brunogonzalezlla.faro.renderer.AirPlayVideoPlayer
import io.github.brunogonzalezlla.faro.renderer.AudioRenderer
import io.github.brunogonzalezlla.faro.renderer.TrackKind
import io.github.brunogonzalezlla.faro.renderer.TrackState
import io.github.brunogonzalezlla.faro.renderer.VideoRenderer
import io.github.brunogonzalezlla.faro.renderer.applySenderSelection
import io.github.brunogonzalezlla.faro.renderer.chooseOnTv
import io.github.brunogonzalezlla.faro.renderer.refreshTracks
import io.github.brunogonzalezlla.faro.renderer.senderSelectionOf
import java.net.NetworkInterface
import java.security.SecureRandom
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VideoPlaybackInfo(
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val playing: Boolean = true,
    val buffering: Boolean = false,
    val bufferedMs: Long = 0,
)

class AirPlayService : LifecycleService(), RaopCallbackHandler, LogListener {

    private var nativeHandle = 0L
    private var nsdManager: NsdServiceManager? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var foregroundStarted = false
    private var lastOrientation = Configuration.ORIENTATION_UNDEFINED

    val videoRenderer = VideoRenderer(this)
    val audioRenderer = AudioRenderer()
    private val audioManager by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val airPlayVideoPlayer by lazy { AirPlayVideoPlayer(this) }

    private val prefs: SharedPreferences by lazy {
        getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
    }
    private val _serverState = MutableStateFlow(ServerState.STOPPED)
    val serverState = _serverState.asStateFlow()

    private val _connectionCount = MutableStateFlow(0)
    val connectionCount = _connectionCount.asStateFlow()

    private val _videoAspect = MutableStateFlow(16f / 9f)
    val videoAspect = _videoAspect.asStateFlow()

    private val _audioOnly = MutableStateFlow(false)
    val audioOnly = _audioOnly.asStateFlow()

    private val _videoPlaybackActive = MutableStateFlow(false)
    val videoPlaybackActive = _videoPlaybackActive.asStateFlow()

    private val _videoPlaybackInfo = MutableStateFlow(VideoPlaybackInfo())
    val videoPlaybackInfo = _videoPlaybackInfo.asStateFlow()

    // bumped per /play so the ui resets transport state on back-to-back plays too
    private val _videoPlaySeq = MutableStateFlow(0L)
    val videoPlaySeq = _videoPlaySeq.asStateFlow()

    private val _videoPlaybackAspect = MutableStateFlow(16f / 9f)
    val videoPlaybackAspect = _videoPlaybackAspect.asStateFlow()

    // container/manifest metadata
    private val _videoTitle = MutableStateFlow("")
    val videoTitle = _videoTitle.asStateFlow()
    // main thread: the title that came with the next /play, then the one of the video playing
    private var _nextSentTitle = ""
    private var _sentTitle = ""
    private var _streamTitle = ""
    private var _trackBeforeVideo = ""

    // audio/subtitle renditions of the current video and which ones play (see renderer/Tracks.kt)
    private val _videoTracks = MutableStateFlow(TrackState.empty())
    val videoTracks = _videoTracks.asStateFlow()
    private val _videoSubtitle = MutableStateFlow("")
    val videoSubtitle = _videoSubtitle.asStateFlow()

    // bundle id of the app that sent the current video; /play never carries a title
    private val _videoSenderApp = MutableStateFlow("")
    val videoSenderApp = _videoSenderApp.asStateFlow()

    // recent /playback-info polls with no playback = pending video; polls start ~1s before /play
    @Volatile private var _lastVideoPollAt = 0L
    @Volatile private var _videoPollSuppressed = false
    // keeps the video playing when the iPhone locks; all access on the main thread
    private val _senderSleep = SenderSleepDetector({ SystemClock.elapsedRealtime() })
    private val _senderSleepCheck = Runnable {
        if (_videoPlaybackActive.value && _senderSleep.checkAsleep()) {
            airPlayVideoPlayer.setPlaying(true)
            log("Sender asleep after pause; resuming on TV")
        }
    }

    fun videoSessionPending(): Boolean =
        !_videoPlaybackActive.value && !_audioOnly.value && !_mirroringActive.value &&
            !_videoPollSuppressed &&
            SystemClock.elapsedRealtime() - _lastVideoPollAt < VIDEO_POLL_PENDING_TIMEOUT_MS

    // set once mirroring reports a real size; stops with session
    private val _mirroringActive = MutableStateFlow(false)
    val mirroringActive = _mirroringActive.asStateFlow()

    private val _trackInfo = MutableStateFlow(TrackInfo())
    val trackInfo = _trackInfo.asStateFlow()

    // a sender that connects paused doesn't tell its real position until it plays
    private val _positionKnown = MutableStateFlow(false)
    val positionKnown = _positionKnown.asStateFlow()
    @Volatile private var _lastProgress: MusicProgress? = null

    private val _positionMs = MutableStateFlow(0L)
    val positionMs = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs = _durationMs.asStateFlow()

    private val _playing = MutableStateFlow(true)
    val playing = _playing.asStateFlow()

    @Volatile private var _progressBaseMs = 0L
    @Volatile private var _progressBaseTime = 0L
    // a sender's correction must not take the running timer back: it holds at this until caught up
    @Volatile private var _progressFloorMs = 0L

    fun currentPositionMs(): Long {
        if (_progressBaseTime == 0L || !_playing.value) return _positionMs.value
        val elapsed = SystemClock.elapsedRealtime() - _progressBaseTime
        return maxOf(_progressBaseMs + elapsed, _progressFloorMs).coerceIn(0, _durationMs.value)
    }

    var dacpController: DacpController? = null
        private set
    lateinit var dacpPlayer: DacpPlayer
        private set
    private val _mainHandler = Handler(Looper.getMainLooper())
    // from the first sound of an audio session to its teardown
    private val _soundComing = MutableStateFlow(false)
    // Back on the music screen: home until sound comes again or the sender leaves
    private val _musicDismissed = MutableStateFlow(false)
    val musicDismissed = _musicDismissed.asStateFlow()
    @Volatile private var _musicDismissedAt = NOT_DISMISSED

    /** Can the TV act on the sender's music (pause, skip)? Only once its remote control is found. */
    val remoteReady: Boolean get() = dacpController?.ready == true
    // main thread only
    private var _serverPort = 0
    private var _videoOffered = true
    @Volatile private var _coverArtBytes: ByteArray? = null
    @Volatile private var _coverArtAt = 0L
    private var mediaSession: MediaSessionCompat? = null
    private var mediaReceiver: BroadcastReceiver? = null
    private var volumeReceiver: BroadcastReceiver? = null
    @Volatile private var _syncClientVol = Prefs.SYNC_CLIENT_VOLUME.def
    private val _volumeStepper by lazy {
        VolumeStepper(
            current = { audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) },
            step = {
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, it, 0)
                Log.d(TAG, "receiver volume step $it -> ${audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)}")
            },
            // one thread that ends when idle, so the volume can still be put back while the service closes
            executor = ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue()),
        )
    }
    // senders park volume at -30 as route closes
    private var _serverPreZeroIdx = -1
    @Volatile private var _clientVol: Float? = null
    private var _clientVolTarget = -1f
    private var _clientVolHint = 0
    private var _clientVolDir = 0
    private var _clientVolSteps = 0
    private val _clientVolTimeout = Runnable { _clientVolDriveEnd() }

    private fun log(msg: String) {
        Log.i(TAG, msg)
    }

    /** The native engine already writes its lines to logcat; nothing in the app shows them. */
    override fun onLog(msg: String) = Unit

    inner class LocalBinder : Binder() {
        val service: AirPlayService
            get() = this@AirPlayService
    }

    override fun onBind(intent: Intent): IBinder {
        super.onBind(intent)
        return LocalBinder()
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.withAppLanguage())
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        dacpController = DacpController(this)
        dacpPlayer = DacpPlayer(
            mainLooper,
            dacp = { dacpController },
            snapshot = {
                DacpPlayer.Snapshot(
                    track = _trackInfo.value,
                    artworkData = _coverArtBytes,
                    durationMs = _durationMs.value,
                    playing = _playing.value,
                    active = _audioOnly.value && _connectionCount.value > 0,
                )
            },
            positionMs = ::currentPositionMs,
            setPlaying = ::_setPlaying,
        )
        mediaSession = MediaSessionCompat(this, "AirPlay").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    if (_videoPlaybackActive.value) {
                        setVideoPlaying(true)
                        return
                    }
                    _setPlaying(true)
                    dacpController?.play()
                }
                override fun onPause() {
                    if (_videoPlaybackActive.value) {
                        setVideoPlaying(false)
                        return
                    }
                    _setPlaying(false)
                    dacpController?.pause()
                }
                override fun onStop() {
                    if (_videoPlaybackActive.value) stopVideoPlayback()
                }
                override fun onFastForward() {
                    if (_videoPlaybackActive.value) airPlayVideoPlayer.seekBy(VIDEO_SEEK_STEP_MS)
                }
                override fun onRewind() {
                    if (_videoPlaybackActive.value) airPlayVideoPlayer.seekBy(-VIDEO_SEEK_STEP_MS)
                }
                override fun onSeekTo(pos: Long) {
                    if (_videoPlaybackActive.value) airPlayVideoPlayer.scrub(pos / 1000f)
                }
                override fun onSkipToNext() {
                    if (!_videoPlaybackActive.value || videoHasList()) dacpController?.nextItem()
                }
                override fun onSkipToPrevious() {
                    if (!_videoPlaybackActive.value || videoHasList()) dacpController?.prevItem()
                }
            })
        }
        mediaReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                when (intent.action) {
                    ACTION_PLAY_PAUSE -> togglePlayPause()
                    ACTION_NEXT -> dacpController?.nextItem()
                    ACTION_PREV -> dacpController?.prevItem()
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(ACTION_PLAY_PAUSE)
            addAction(ACTION_NEXT)
            addAction(ACTION_PREV)
        }
        ContextCompat.registerReceiver(this, mediaReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        volumeReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.getIntExtra(VolumeBroadcast.EXTRA_STREAM_TYPE, -1) != AudioManager.STREAM_MUSIC) return
                val idx = intent.getIntExtra(VolumeBroadcast.EXTRA_VALUE, -1)
                val prev = intent.getIntExtra(VolumeBroadcast.EXTRA_PREV_VALUE, -1)
                if (idx < 0 || prev < 0 || idx == prev) return
                if (_volumeStepper.consumeOwnChange()) return
                if (!_phoneSetsTvVolume() || _connectionCount.value == 0) return
                val target = idx.toFloat() / _serverVolMax()
                Log.d(TAG, "receiver volume $prev -> $idx, sync sender to $target")
                _serverPreZeroIdx = -1
                _driveClientVol(target, if (idx > prev) 1 else -1)
            }
        }
        ContextCompat.registerReceiver(this, volumeReceiver, IntentFilter(VolumeBroadcast.ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED)

        airPlayVideoPlayer.onVideoSize = { width, height, aspect ->
            _videoPlaybackAspect.value = aspect
        }
        airPlayVideoPlayer.onTitle = {
            _streamTitle = it ?: ""
            _updateVideoTitle()
        }
        airPlayVideoPlayer.onTracks = { options -> _setTracks(refreshTracks(_videoTracks.value, options)) }
        airPlayVideoPlayer.onSubtitle = { _videoSubtitle.value = it }
        airPlayVideoPlayer.onEnded = { _endVideoPlayback("AirPlay Video stopped (player)") }
        airPlayVideoPlayer.onPlaybackInfo = { snapshot ->
            if (nativeHandle != 0L) {
                NativeBridge.nativeUpdatePlaybackInfo(nativeHandle, snapshot.position, snapshot.duration, snapshot.rate, snapshot.ready)
            }
            if (_videoPlaybackActive.value) {
                _updateVideoPlaybackState(snapshot.position, snapshot.rate)
                _videoPlaybackInfo.value = VideoPlaybackInfo(
                    positionMs = (snapshot.position * 1000).toLong(),
                    durationMs = if (snapshot.duration > 0f) (snapshot.duration * 1000).toLong() else 0L,
                    playing = snapshot.playWhenReady,
                    buffering = snapshot.buffering,
                    bufferedMs = (snapshot.buffered * 1000).toLong(),
                )
            }
        }
        lifecycleScope.launch {
            prefs.audioConfigFlow()
                .debounce(AUDIO_CONFIG_DEBOUNCE_MS)
                .collect { audioRenderer.updateConfig(it) }
        }
        lifecycleScope.launch {
            combine(
                prefs.observe { this[Prefs.VIDEO_DURING_MUSIC] }, _audioOnly, _soundComing, _videoPlaybackActive, _connectionCount,
                ::withholdsVideo,
            ).distinctUntilChanged().collectLatest { withhold ->
                if (withhold) {
                    delay(STOP_OFFERING_VIDEO_MS)
                    _offerVideo(false)
                } else {
                    if (!_videoOffered) delay(OFFER_VIDEO_AGAIN_MS)
                    _offerVideo(true)
                }
            }
        }
        lifecycleScope.launch {
            prefs.observe { this[Prefs.SYNC_CLIENT_VOLUME] }.collect {
                _syncClientVol = it
                _clientVolDriveEnd()
                _applyClientVol()
            }
        }
        lifecycleScope.launch {
            prefs.changes()
                .filter { Prefs.all[it]?.restart == true }
                .debounce(SERVER_RESTART_DEBOUNCE_MS)
                .collect { _restartServer() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_START_SERVER) {
            promoteToForeground()
            _startServer(ensureServiceStarted = false)
            if (_serverState.value != ServerState.RUNNING) stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    fun startServer() {
        _startServer(ensureServiceStarted = true)
    }

    private fun _startServer(ensureServiceStarted: Boolean) {
        if (_serverState.value == ServerState.RUNNING) return
        if (!hasLocalNetwork()) {
            log("Local network permission denied")
            _failStart()
            return
        }
        val effectiveName = prefs[Prefs.SERVER_NAME].ifBlank { Prefs.SERVER_NAME.def }

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "airplay:server").apply { acquire() }

        nsdManager = NsdServiceManager(this).apply { acquireMulticastLock() }

        val hwAddr = getHwAddr()
        val keyFile = filesDir.resolve("airplay.pem").absolutePath
        val nohold = prefs[Prefs.ALLOW_NEW_CONN]

        // oboe's OpenSL ES backend (pre-AAudio devices, API < 27) can't discover native
        // rate / burst size itself; feed it AudioManager values so low-latency buffer
        // sizing works there
        // see: https://github.com/google/oboe/blob/main/docs/GettingStarted.md#obtaining-optimal-latency
        NativeBridge.nativeSetDefaultStreamValues(
            audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 0,
            audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull() ?: 0
        )
        nativeHandle = NativeBridge.nativeInit(this, hwAddr, effectiveName, keyFile, nohold, requirePin = false)
        if (nativeHandle == 0L) {
            log("Native init failed")
            _failStart()
            return
        }
        audioRenderer.attachEngine(nativeHandle)

        // apply settings from preferences
        val maxFps = prefs[Prefs.MAX_FPS]
        val overscanned = prefs[Prefs.OVERSCANNED]
        val audioLatencyMs = prefs[Prefs.AUDIO_LATENCY_MS]
        val (reqW, reqH) = _displaySize(clamp = false)
        val h265 = videoRenderer.selectDecoders(reqW, reqH, maxFps, Prefs.forced(prefs[Prefs.H265]))
        val alac = prefs[Prefs.ALAC_ENABLED]
        val aac = prefs[Prefs.AAC_ENABLED]

        videoRenderer.enforceSdr = prefs[Prefs.ENFORCE_SDR]
        videoRenderer.keyAllowFrameDrop = prefs[Prefs.KEY_ALLOW_FRAME_DROP]
        videoRenderer.selector.maxOperatingRate = Prefs.forced(prefs[Prefs.OPERATING_RATE])
        videoRenderer.scheduledOutputBufferRelease = prefs[Prefs.SCHEDULED_OUTPUT_BUFFER_RELEASE]
        NativeBridge.nativeSetH265Enabled(nativeHandle, h265)
        NativeBridge.nativeSetCodecs(nativeHandle, alac, aac)
        val advertiseVideo = prefs[Prefs.ADVERTISE_VIDEO]
        val advertiseMirroring = prefs[Prefs.ADVERTISE_MIRRORING]
        val advertiseAudio = prefs[Prefs.ADVERTISE_AUDIO]
        NativeBridge.nativeSetHlsEnabled(nativeHandle, advertiseVideo)
        // no preferred-language list: UxPlay would let it override the sender's own audio choice and the
        // stream's default track, so a TV set to English played YouTube's English auto-dub of a Spanish video
        NativeBridge.nativeSetFeature(nativeHandle, NativeBridge.FT_MIRROR, advertiseMirroring)
        NativeBridge.nativeSetFeature(nativeHandle, NativeBridge.FT_AUDIO, advertiseAudio)
        NativeBridge.nativeSetPlist(nativeHandle, "maxFPS", maxFps)
        NativeBridge.nativeSetPlist(nativeHandle, "overscanned", if (overscanned) 1 else 0)
        if (audioLatencyMs >= 0) {
            NativeBridge.nativeSetPlist(nativeHandle, "audio_delay_micros", audioLatencyMs * 1000)
        }

        // set display params
        lastOrientation = resources.configuration.orientation
        val (w, h) = _displaySize()
        videoRenderer.setResolution(w, h)
        _videoAspect.value = w.toFloat() / h
        NativeBridge.nativeSetDisplaySize(nativeHandle, w, h, maxFps)

        val requestedPort = prefs[Prefs.SERVER_PORT]
        val port = NativeBridge.nativeStart(nativeHandle, requestedPort)
        if (port < 0) {
            log("Failed to start on port $requestedPort")
            _failStart()
            return
        }

        // register mdns services
        _serverPort = port
        _videoOffered = true
        nsdManager?.register(_mdnsServices())

        _serverState.value = ServerState.RUNNING
        if (ensureServiceStarted) {
            ContextCompat.startForegroundService(this, Intent(this, AirPlayService::class.java))
        }
        promoteToForeground()
        log("Server started on port $port")
    }

    private fun _orientationFollowsDevice(): Boolean =
        prefs[Prefs.RESOLUTION] == Prefs.AUTO

    private fun _displaySize(clamp: Boolean = true): Pair<Int, Int> {
        val res = prefs[Prefs.RESOLUTION]
        val portrait = when (res) {
            Prefs.PORTRAIT -> true
            Prefs.LANDSCAPE -> false
            else -> resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        }
        val (rawW, rawH) = realDisplaySize()
        val device = if (portrait != rawH >= rawW) rawH to rawW else rawW to rawH
        if (res == Prefs.PORTRAIT || res == Prefs.LANDSCAPE) return device
        val (w, h) = if (res.contains("x")) {
            res.split("x").let { it[0].toInt() to it[1].toInt() }
        } else device
        if (!clamp) return w to h
        // strict decoders black-screen past their limits; advertised size is only upper bound for senders
        val (maxW, maxH) = videoRenderer.maxResolution()
        return w.coerceAtMost(maxW) to h.coerceAtMost(maxH)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (newConfig.orientation == lastOrientation) return
        lastOrientation = newConfig.orientation
        if (nativeHandle == 0L || _serverState.value != ServerState.RUNNING) return
        if (!_orientationFollowsDevice()) return
        val (w, h) = _displaySize()
        NativeBridge.nativeSetDisplaySize(nativeHandle, w, h, prefs[Prefs.MAX_FPS])
        log("Advertising ${w}x${h} from next session")
    }

    private fun _failStart() {
        audioRenderer.detachEngine()
        if (nativeHandle != 0L) {
            NativeBridge.nativeDestroy(nativeHandle)
            nativeHandle = 0L
        }
        nsdManager?.release()
        nsdManager = null
        wakeLock?.release()
        wakeLock = null
        _serverState.value = ServerState.ERROR
        if (foregroundStarted) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }
    }

    fun stopServer() {
        _shutdown()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        foregroundStarted = false
        stopSelf()
    }

    private fun _mdnsServices(): List<MdnsService> {
        val raopTxt = NativeBridge.nativeGetRaopTxtRecords(nativeHandle) ?: emptyMap()
        val airplayTxt = NativeBridge.nativeGetAirplayTxtRecords(nativeHandle) ?: emptyMap()
        val raopName = NativeBridge.nativeGetRaopServiceName(nativeHandle) ?: "AirPlay"
        val name = NativeBridge.nativeGetServerName(nativeHandle)
            ?: prefs[Prefs.SERVER_NAME].ifBlank { Prefs.SERVER_NAME.def }
        return buildList {
            if (prefs[Prefs.ADVERTISE_AUDIO]) add(MdnsService(raopName, "_raop._tcp", _serverPort, raopTxt))
            add(MdnsService(name, "_airplay._tcp", _serverPort, airplayTxt))
        }
    }

    /** Main thread only. Announces again with or without video; see [withholdsVideo]. */
    private fun _offerVideo(offered: Boolean) {
        if (offered == _videoOffered || nativeHandle == 0L || !prefs[Prefs.ADVERTISE_VIDEO]) return
        _videoOffered = offered
        NativeBridge.nativeOfferVideo(nativeHandle, _serverPort, offered)
        nsdManager?.replace(_mdnsServices())
        log(if (offered) "Video offered again" else "Video not offered while music plays")
    }

    private fun _restartServer() {
        if (_serverState.value != ServerState.RUNNING) return
        _shutdown()
        _startServer(ensureServiceStarted = false)
        if (_serverState.value != ServerState.RUNNING) stopSelf()
    }

    private fun _shutdown() {
        audioRenderer.detachEngine()
        if (nativeHandle != 0L) {
            NativeBridge.nativeStop(nativeHandle)
            NativeBridge.nativeDestroy(nativeHandle)
            nativeHandle = 0L
        }
        dacpController?.reset()
        nsdManager?.release()
        nsdManager = null
        wakeLock?.release()
        wakeLock = null
        videoRenderer.release()
        airPlayVideoPlayer.stop()
        mediaSession?.isActive = false
        _audioOnly.value = false
        _soundComing.value = false
        _musicDismissed.value = false
        _videoPlaybackActive.value = false
        _mirroringActive.value = false
        _videoPlaybackInfo.value = VideoPlaybackInfo()
        _lastVideoPollAt = 0
        _videoPollSuppressed = false
        _coverArtBytes = null
        _trackInfo.value = TrackInfo()
        _positionMs.value = 0
        _positionKnown.value = false
        _durationMs.value = 0
        _serverState.value = ServerState.STOPPED
        _connectionCount.value = 0
        _clientVol = null
        _clientVolDriveEnd()
        _applyClientVol()
        _refreshDacpPlayer()
        log("Server stopped")
    }

    fun setVideoSurface(surface: Surface) {
        videoRenderer.setSurface(surface)
    }

    fun clearVideoSurface(surface: Surface) {
        videoRenderer.clearSurface(surface)
    }

    fun setVideoPlaybackSurface(surface: Surface) {
        airPlayVideoPlayer.setSurface(surface)
    }

    fun clearVideoPlaybackSurface(surface: Surface) {
        airPlayVideoPlayer.clearSurface(surface)
    }

    /** Play or pause from the TV (remote or media keys); main thread, like the sleep detector. */
    fun setVideoPlaying(playing: Boolean) {
        if (playing) _senderSleep.onLocalPlay()
        airPlayVideoPlayer.setPlaying(playing)
    }

    fun seekVideoBy(deltaMs: Long) {
        airPlayVideoPlayer.seekBy(deltaMs)
    }

    fun stopVideoPlayback() = _endVideoPlayback("AirPlay Video stopped (local)")

    private fun _endVideoPlayback(message: String) {
        if (!_videoPlaybackActive.value) return
        _mainHandler.removeCallbacks(_senderSleepCheck)
        _mainHandler.post { _senderSleep.onPlaybackEnded() }
        // lingering polls after a stop must not bounce the UI back to a pending session
        _videoPollSuppressed = true
        _videoPlaybackActive.value = false
        // a later sender without clientBundleID must not inherit this app's name
        _videoSenderApp.value = ""
        airPlayVideoPlayer.stop()
        if (!_audioOnly.value) mediaSession?.isActive = false
        log(message)
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override fun onDestroy() {
        stopServer()
        dacpPlayer.release()
        mediaReceiver?.let {
            try { unregisterReceiver(it) } catch (_: Exception) {}
        }
        mediaReceiver = null
        volumeReceiver?.let {
            try { unregisterReceiver(it) } catch (_: Exception) {}
        }
        volumeReceiver = null
        dacpController?.release()
        dacpController = null
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    // RaopCallbackHandler (called from native threads)

    override fun onVideoData(data: ByteArray, ntpTimeNs: Long, isH265: Boolean) {
        videoRenderer.feedFrame(data, ntpTimeNs, isH265)
    }

    override fun onVideoSessionPoll() {
        _lastVideoPollAt = SystemClock.elapsedRealtime()
        _mainHandler.post { _senderSleep.onPoll() }
    }

    /** Viewer's pick on the TV; a null id turns subtitles off. Main thread. */
    fun chooseVideoTrack(kind: TrackKind, id: String?) = _setTracks(chooseOnTv(_videoTracks.value, kind, id))

    // the iPhone's audio/subtitle choice; it may arrive before the tracks are known (kept pending)
    override fun onVideoMediaSelection(groupType: String?, optionType: String?, languageCode: String?, name: String?) {
        val selection = senderSelectionOf(groupType, optionType, languageCode, name) ?: return
        Log.i(TAG, "sender selection: $selection")
        _mainHandler.post {
            if (_videoPlaybackActive.value) _setTracks(applySenderSelection(_videoTracks.value, listOf(selection)))
        }
    }

    private fun _setTracks(state: TrackState) {
        _videoTracks.value = state
        state.selectedAudioId?.let { airPlayVideoPlayer.selectTrack(TrackKind.AUDIO, it) }
        airPlayVideoPlayer.selectTrack(TrackKind.TEXT, state.selectedTextId)
        if (state.selectedTextId == null) _videoSubtitle.value = ""
    }

    override fun onVideoTitle(title: ByteArray) {
        _mainHandler.post { _nextSentTitle = String(title, Charsets.UTF_8) }
    }

    private fun _updateVideoTitle() {
        _videoTitle.value = videoTitle(_sentTitle, _streamTitle, _trackInfo.value.title, _trackBeforeVideo)
    }

    override fun onVideoSenderApp(bundleId: String) {
        _mainHandler.post {
            if (_videoListApp == "") _videoListApp = bundleId
            _videoSenderApp.value = bundleId
        }
    }

    // main thread: the app that gave its address for next and previous; "" until its video arrives
    private var _videoListApp: String? = null

    /** Whether this video's app can be asked for its next or previous one. Another app's video can't. */
    fun videoHasList(): Boolean =
        remoteReady && _videoSenderApp.value.isNotEmpty() && _videoListApp == _videoSenderApp.value

    override fun onVideoPlay(location: String, startPositionSeconds: Float) {
        _mainHandler.post { _onVideoPlay(location, startPositionSeconds) }
    }

    private fun _onVideoPlay(location: String, startPositionSeconds: Float) {
        _mainHandler.removeCallbacks(_senderSleepCheck)
        val sentTitle = _nextSentTitle
        _nextSentTitle = ""
        if (_senderSleep.onPlay(location) == PlayDecision.REATTACH && _videoPlaybackActive.value) {
            // same video re-sent after the iPhone woke up: keep the TV position, hand control back
            _videoPollSuppressed = false
            airPlayVideoPlayer.reportPlaybackInfoNow()
            mediaSession?.isActive = true
            log("Reattached to sender (same video); keeping TV position")
            return
        }
        _videoPlaySeq.value++
        _videoPollSuppressed = false
        _videoPlaybackInfo.value = VideoPlaybackInfo(positionMs = (startPositionSeconds * 1000).toLong())
        _videoPlaybackAspect.value = 16f / 9f
        // from one video straight to the next, the music is still the one from before the first
        if (!_videoPlaybackActive.value) _trackBeforeVideo = _trackInfo.value.title
        _sentTitle = sentTitle
        _streamTitle = ""
        _updateVideoTitle()
        _videoTracks.value = TrackState.empty()
        _videoSubtitle.value = ""
        _videoPlaybackActive.value = true
        // the phone may have connected long before, with the screensaver starting since
        if (shouldLaunchOnConnect()) _endScreensaver()
        airPlayVideoPlayer.play(location, startPositionSeconds)
        // claim media-button routing for keys that arrive as media-session events
        mediaSession?.isActive = true
        // the URL is the owner's viewing: never logged
        log("AirPlay Video play @ ${startPositionSeconds}s")
    }

    override fun onVideoScrub(positionSeconds: Float) {
        _mainHandler.post {
            // Safari may send a stray scrub to its old position right after a reattach
            if (_senderSleep.shouldIgnoreScrub()) log("Ignoring scrub to ${positionSeconds}s after reattach")
            else airPlayVideoPlayer.scrub(positionSeconds)
        }
    }

    override fun onVideoRate(rate: Float) {
        airPlayVideoPlayer.setRate(rate)
        _mainHandler.post {
            _mainHandler.removeCallbacks(_senderSleepCheck)
            _senderSleep.onRate(rate)
            if (rate <= 0f) _mainHandler.postDelayed(_senderSleepCheck, _senderSleep.checkDelayMs)
        }
    }

    override fun onVideoStop() {
        _mainHandler.post {
            if (_videoPlaybackActive.value && _senderSleep.onStop() == StopDecision.DETACH) {
                // iOS (not the user) removed the item: the TV keeps the video in its current state
                _videoPollSuppressed = true
                log("Detached from sender; keeping the video on TV")
            } else {
                _endVideoPlayback("AirPlay Video stopped")
            }
        }
    }

    override fun onAudioFormat(ct: Int, spf: Int, usingScreen: Boolean) {
        audioRenderer.start()
        audioRenderer.setFormat(ct, spf)
        // a paused sender can connect too: playing starts with the sound (onAudioPlaying)
        if (!usingScreen) _setPlaying(false)
        if (!usingScreen && !_audioOnly.value) {
            // pure music streaming (not screen mirroring audio)
            _setAudioOnly(true)
        }
        log("Audio format: ct=$ct spf=$spf screen=$usingScreen")
    }

    override fun onVideoSize(srcW: Float, srcH: Float, w: Float, h: Float) {
        if (w > 0 && h > 0) {
            _videoAspect.value = w / h
            videoRenderer.setResolution(w.toInt(), h.toInt())
            _mirroringActive.value = true
        }
        log("Video size: ${srcW}x${srcH} -> ${w}x${h}")
    }

    override fun onClientVolume(db: Float) {
        val frac = _dbToFrac(db)
        _clientVol = frac
        Log.d(TAG, "sender volume ${db}dB, frac $frac")
        _mainHandler.post {
            val driving = _clientVolTarget >= 0f
            if (driving) _clientVolStep()
            if (!driving || !_phoneSetsTvVolume()) _applyClientVol()
        }
    }

    override fun onClientVolumeQuery(): Float {
        val db = _fracToDb(_clientVolExpected())
        Log.d(TAG, "sender volume query -> ${db}dB")
        return db
    }

    // a TV with fixed volume (its volume set over HDMI-CEC) can't follow the iPhone: each step
    // could reach the TV or soundbar as a key press. The iPhone sets the gain of what it sends instead
    private fun _phoneSetsTvVolume() = _syncClientVol && !audioManager.isVolumeFixed

    private fun _clientVolExpected(): Float = if (_phoneSetsTvVolume()) _serverVolFrac() else _clientVol ?: 1f

    private fun _applyClientVol() {
        val frac = _clientVol
        if (!_phoneSetsTvVolume()) {
            _setClientGain(_clientGain(frac ?: 1f))
            return
        }
        _setClientGain(1f)
        if (frac == null) return
        val cur = _serverVol()
        val idx = _serverVolIdx(frac)
        _serverPreZeroIdx = if (idx == 0) (if (_serverPreZeroIdx < 0) cur else _serverPreZeroIdx) else -1
        if (idx != cur) _volumeStepper.walkTo(idx)
    }

    private fun _setClientGain(gain: Float) {
        if (gain == audioRenderer.clientGain) return
        audioRenderer.setClientGain(gain)
        airPlayVideoPlayer.setClientGain(gain)
    }

    private fun _serverVolMax() = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    private fun _serverVolIdx(frac: Float) = (frac * _serverVolMax()).roundToInt()
    // where it is heading counts as its volume already
    private fun _serverVol() = _volumeStepper.goal ?: audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
    private fun _serverVolFrac() = _serverVol().toFloat() / _serverVolMax()

    private fun _driveClientVol(target: Float, hint: Int) {
        val active = _clientVolTarget >= 0f
        _clientVolTarget = target
        _clientVolHint = hint
        _clientVolDir = 0
        _clientVolSteps = 0
        if (!active) _clientVolStep()
    }

    private fun _clientVolStep() {
        _mainHandler.removeCallbacks(_clientVolTimeout)
        val target = _clientVolTarget
        if (target < 0f) return
        val frac = _clientVol
        val want = when {
            frac == null -> _clientVolHint
            abs(target - frac) <= CLIENT_VOL_EPS -> 0
            target > frac -> 1
            else -> -1
        }
        if (want == 0 || (_clientVolDir != 0 && want != _clientVolDir) || _clientVolSteps >= CLIENT_VOL_MAX_STEPS) {
            _clientVolDriveEnd()
            return
        }
        _clientVolDir = want
        _clientVolSteps++
        if (want > 0) dacpController?.volumeUp() else dacpController?.volumeDown()
        _mainHandler.postDelayed(_clientVolTimeout, CLIENT_VOL_TIMEOUT_MS)
    }

    private fun _clientVolDriveEnd() {
        _mainHandler.removeCallbacks(_clientVolTimeout)
        if (_clientVolTarget >= 0f) Log.d(TAG, "sender volume drive done: sender $_clientVol, target $_clientVolTarget")
        _clientVolTarget = -1f
        _clientVolDir = 0
    }

    override fun onConnectionInit() {
        val firstConnection = _connectionCount.value == 0
        if (firstConnection) _volumeStepper.retry()
        // another sender may be taking over: its position is not the current one
        _positionKnown.value = false
        _lastProgress = null
        _connectionCount.value++
        log("Sender connected (${_connectionCount.value})")
        if (firstConnection && shouldLaunchOnConnect()) launchMainActivity()
    }

    override fun onConnectionDestroy() {
        _connectionCount.value = (_connectionCount.value - 1).coerceAtLeast(0)
        if (_connectionCount.value == 0) {
            // clients may drop without POST /stop; a sender we detached from is gone on purpose.
            // Posted so it runs after a pending /stop decision (same main-thread queue).
            _mainHandler.post {
                if (_senderSleep.shouldEndOnLastDisconnect()) _endVideoPlayback("AirPlay Video stopped (disconnect)")
            }
            // last client gone: release audio output devices to save power
            audioRenderer.stop()
            _audioOnly.value = false
            _soundComing.value = false
            _musicDismissed.value = false
            _lastVideoPollAt = 0
            _videoPollSuppressed = false
            _coverArtBytes = null
            _trackInfo.value = TrackInfo()
            _positionMs.value = 0
            _positionKnown.value = false
            _durationMs.value = 0
            dacpController?.reset()
            _clientVol = null
            _mainHandler.post {
                _clientVolDriveEnd()
                if (_serverPreZeroIdx >= 0) {
                    _volumeStepper.walkTo(_serverPreZeroIdx)
                    _serverPreZeroIdx = -1
                }
                _applyClientVol()
            }
            mediaSession?.isActive = false
            _refreshDacpPlayer()
            _updateMediaNotification()
        }
        log("Sender disconnected (${_connectionCount.value})")
    }

    override fun onConnectionReset(reason: Int) {
        log("Connection reset: $reason")
    }

    // PIN pairing is not offered (requirePin = false), so the native side never asks for one
    override fun onDisplayPin(pin: String) = Unit

    override fun onMetadata(data: ByteArray) {
        val map = DmapParser.parse(data)
        val previous = _trackInfo.value
        val info = TrackInfo.fromDmap(map, previous.coverArt)
        // another track picked while paused: its position comes with the sound
        if (!_playing.value && info.title != previous.title) _positionKnown.value = false
        _trackInfo.value = info
        _mainHandler.post { _updateVideoTitle() }
        // another app's sound (a video in X, say) can take over the audio session: the sender pauses the
        // track without a teardown and then reports it playing, while the sound is the other app's. The
        // timer waits for the track's next progress report, which comes when the track plays again
        if (TrackInfo.pausedIn(map) == true && _playing.value) _setPlaying(false)
        if (!info.mayShareCoverWith(previous)) _dropCoverUnlessReplaced(previous.coverArt)
        if (info.durationMs > 0) _durationMs.value = info.durationMs
        _updateMediaMetadata()
        _refreshDacpPlayer()
    }

    // the new cover follows the names: waiting for it avoids a blank flash at every track
    private fun _dropCoverUnlessReplaced(cover: Bitmap?) {
        if (cover == null || SystemClock.elapsedRealtime() - _coverArtAt < COVER_AHEAD_MS) return
        _mainHandler.postDelayed({
            if (_trackInfo.value.coverArt !== cover) return@postDelayed
            _coverArtBytes = null
            _trackInfo.update { if (it.coverArt === cover) it.copy(coverArt = null) else it }
            _updateMediaMetadata()
            _refreshDacpPlayer()
        }, COVER_WAIT_MS)
    }

    override fun onCoverArt(data: ByteArray) {
        val bmp = BitmapFactory.decodeByteArray(data, 0, data.size) ?: return
        _coverArtBytes = data
        _coverArtAt = SystemClock.elapsedRealtime()
        _trackInfo.value = _trackInfo.value.copy(coverArt = bmp)
        _updateMediaMetadata()
        _refreshDacpPlayer()
    }

    override fun onAudioPlaying(playing: Boolean) {
        if (playing) {
            _soundComing.value = true
            if (soundEndsDismissal(SystemClock.elapsedRealtime(), _musicDismissedAt)) _musicDismissed.value = false
        }
        if (_audioOnly.value) _setPlaying(playing)
    }

    override fun onProgress(start: Long, curr: Long, end: Long, playing: Boolean, reliable: Boolean) {
        // pause/resume transitions emit degenerate progress; keep the last good value
        val progress = musicProgress(start, curr, end, _lastProgress) ?: return
        if (!reliable) {
            if (!sameTrackLength(_durationMs.value, progress.durationMs)) _positionKnown.value = false
            _durationMs.value = progress.durationMs
            return
        }
        val running = _progressBaseTime != 0L && _playing.value && playing
        _progressFloorMs = progressFloor(if (running) currentPositionMs() else null, progress, _lastProgress)
        _lastProgress = progress
        _positionKnown.value = true
        _positionMs.value = progress.positionMs.coerceAtLeast(0)
        _durationMs.value = progress.durationMs
        // may be negative: holds the position at 0 until the track is heard
        _progressBaseMs = progress.positionMs
        _progressBaseTime = if (playing) SystemClock.elapsedRealtime() else 0
        _playing.value = playing
        _updatePlaybackState()
        _refreshDacpPlayer()
    }

    override fun onAudioTeardown() {
        _soundComing.value = false
        _setPlaying(false)
    }

    override fun onDacpId(dacpId: String, activeRemote: String) {
        dacpController?.update(dacpId, activeRemote)
        val direct = directDacpAddress(dacpId) != null
        _mainHandler.post { _videoListApp = if (direct) "" else null }
        log("DACP: ${dacpId.substringBefore('@')}")
    }

    override fun onMirrorRunning(running: Boolean) {
        if (running) videoRenderer.startSession() else {
            videoRenderer.stopSession()
            _mirroringActive.value = false
        }
        _setAudioOnly(!running)
    }

    private fun _setAudioOnly(audioOnly: Boolean) {
        val prev = _audioOnly.value
        _audioOnly.value = audioOnly
        _refreshDacpPlayer()
        if (audioOnly && !prev) {
            mediaSession?.isActive = true
            log("Audio mode")
        } else if (!audioOnly && prev) {
            mediaSession?.isActive = false
            _coverArtBytes = null
            _trackInfo.value = TrackInfo()
            _positionMs.value = 0
            _positionKnown.value = false
            _durationMs.value = 0
            _updateMediaNotification()
            log("Mirror mode")
        }
    }

    private fun _updateMediaMetadata() {
        val info = _trackInfo.value
        val builder = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, info.title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, info.artist)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, info.album)
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, _durationMs.value)
        info.coverArt?.let { builder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, it) }
        mediaSession?.setMetadata(builder.build())
        _updateMediaNotification()
    }

    /** Back on the music screen: pauses the music on the sender and leaves for the home screen. */
    fun dismissMusic() {
        // without the remote the music can't be paused: it carries on, and the TV must not say it stopped
        if (_playing.value && remoteReady) {
            _setPlaying(false)
            dacpController?.pause()
        }
        _musicDismissedAt = SystemClock.elapsedRealtime()
        _musicDismissed.value = true
    }

    fun togglePlayPause() {
        // without the remote nothing would change on the sender: showing it paused would be wrong
        if (!remoteReady) return
        val nowPlaying = !_playing.value
        _setPlaying(nowPlaying)
        dacpController?.let { if (nowPlaying) it.play() else it.pause() }
    }

    private fun _setPlaying(playing: Boolean) {
        // freeze the position while still playing: once stopped, currentPositionMs() gives the last
        // report, which for a sender that reports rarely (Spotify) can be minutes back
        if (!playing) _positionMs.value = currentPositionMs()
        _playing.value = playing
        _refreshDacpPlayer()
        if (playing) {
            // resume extrapolation from current position
            _progressBaseMs = _positionMs.value
            _progressBaseTime = SystemClock.elapsedRealtime()
        } else {
            _progressBaseTime = 0
            _progressFloorMs = 0
        }
        _updatePlaybackState()
    }

    private fun _untilTrackStartMs(): Long {
        if (_progressBaseTime == 0L || !_playing.value) return 0
        return (_progressBaseTime - _progressBaseMs - SystemClock.elapsedRealtime()).coerceAtLeast(0)
    }

    private fun _updatePlaybackState() {
        // the sender's silent raop audio session must not overwrite video session state
        if (_videoPlaybackActive.value) return
        val isPlaying = _playing.value
        val pbState = if (isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED
        val speed = if (isPlaying) 1f else 0f
        val state = PlaybackStateCompat.Builder()
            .setActions(
                PlaybackStateCompat.ACTION_PLAY or
                    PlaybackStateCompat.ACTION_PAUSE or
                    PlaybackStateCompat.ACTION_PLAY_PAUSE or
                    PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                    PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
            )
            // a track that is not heard yet starts counting from 0 at a later time
            .setState(pbState, _positionMs.value, speed, SystemClock.elapsedRealtime() + _untilTrackStartMs())
            .build()
        mediaSession?.setPlaybackState(state)
        _updateMediaNotification()
    }

    // consumers extrapolate position from (position, speed, updateTime): push only discontinuities
    private fun _updateVideoPlaybackState(positionSeconds: Float, rate: Float) {
        val playing = rate > 0f
        val posMs = (positionSeconds * 1000).toLong()
        val now = SystemClock.elapsedRealtime()
        val expectedMs = _lastVideoStatePosMs +
            if (_lastVideoStateRate > 0f) ((now - _lastVideoStateAtMs) * _lastVideoStateRate).toLong() else 0L
        if (rate == _lastVideoStateRate && abs(posMs - expectedMs) < 1000) return
        _lastVideoStateRate = rate
        _lastVideoStatePosMs = posMs
        _lastVideoStateAtMs = now
        val state = PlaybackStateCompat.Builder()
            .setActions(
                PlaybackStateCompat.ACTION_PLAY or
                    PlaybackStateCompat.ACTION_PAUSE or
                    PlaybackStateCompat.ACTION_PLAY_PAUSE or
                    PlaybackStateCompat.ACTION_STOP or
                    PlaybackStateCompat.ACTION_FAST_FORWARD or
                    PlaybackStateCompat.ACTION_REWIND or
                    PlaybackStateCompat.ACTION_SEEK_TO
            )
            .setState(
                if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                posMs,
                rate,
                now
            )
            .build()
        mediaSession?.setPlaybackState(state)
    }

    private var _lastVideoStateRate = -1f
    private var _lastVideoStatePosMs = 0L
    private var _lastVideoStateAtMs = 0L

    private fun _refreshDacpPlayer() {
        _mainHandler.post { dacpPlayer.refresh() }
    }

    // helpers

    private fun getHwAddr(): ByteArray {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            for (iface in interfaces) {
                if (iface.name.startsWith("wlan") || iface.name.startsWith("eth")) {
                    val mac = iface.hardwareAddress
                    if (isUsableMac(mac)) return mac!!
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to get hardware address", e)
        }

        // fall back to stable per-install random address
        return persistedRandomMac()
            ?: byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte(), 0xEE.toByte(), 0xFF.toByte())
    }

    private fun isUsableMac(mac: ByteArray?): Boolean =
        mac != null && mac.size == 6 &&
            mac.any { it != 0.toByte() } &&
            !(mac[0] == 0x02.toByte() && mac.drop(1).all { it == 0.toByte() })

    private fun persistedRandomMac(): ByteArray? {
        macFromString(prefs.getString(Prefs.FALLBACK_MAC_ADDRESS, null))
            ?.takeIf { isUsableMac(it) }?.let { return it }
        repeat(10) {
            val mac = randomAaiMac()
            if (isUsableMac(mac)) {
                prefs.edit().putString(Prefs.FALLBACK_MAC_ADDRESS, macToString(mac)).apply()
                return mac
            }
        }
        return null
    }

    // random locally-administered unicast MAC in AAI SLAP quadrant
    private fun randomAaiMac(): ByteArray {
        val mac = ByteArray(6).also { SecureRandom().nextBytes(it) }
        mac[0] = ((mac[0].toInt() and 0xF0) or 0x0A).toByte()
        return mac
    }

    private fun macToString(mac: ByteArray): String = mac.joinToString(":") { "%02x".format(it) }

    private fun macFromString(s: String?): ByteArray? {
        if (s == null) return null
        return try {
            s.split(":").map { it.toInt(16).toByte() }.toByteArray()
        } catch (e: Exception) { null }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel),
            NotificationManager.IMPORTANCE_LOW
        )
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        return _buildMediaNotification()
    }

    private fun promoteToForeground() {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        )
        foregroundStarted = true
    }

    private fun shouldLaunchOnConnect(): Boolean {
        return prefs[Prefs.LAUNCH_ON_CONNECT]
    }

    private fun _buildMediaNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pi = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        val info = _trackInfo.value
        val isAudio = _audioOnly.value && info.title.isNotEmpty()

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(pi)
            .setOngoing(true)

        if (isAudio) {
            builder.setContentTitle(info.title).setContentText(info.artist).setSubText(info.album)
            info.coverArt?.let { builder.setLargeIcon(it) }
            mediaSession?.sessionToken?.let { token ->
                builder.setStyle(
                    MediaNotificationCompat.MediaStyle()
                        .setMediaSession(token)
                        .setShowActionsInCompactView(0, 1, 2)
                )
                // transport action buttons
                builder.addAction(android.R.drawable.ic_media_previous, "Prev", _mediaAction(ACTION_PREV))
                builder.addAction(android.R.drawable.ic_media_pause, "Pause", _mediaAction(ACTION_PLAY_PAUSE))
                builder.addAction(android.R.drawable.ic_media_next, "Next", _mediaAction(ACTION_NEXT))
            }
        } else {
            builder.setContentTitle(getString(R.string.notification_title))
                .setContentText(getString(R.string.notification_text))
        }
        return builder.build()
    }

    private fun launchMainActivity() {
        Handler(Looper.getMainLooper()).post {
            val launchIntent = Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            try {
                startActivity(launchIntent)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to launch activity", e)
            }
            _endScreensaver()
        }
    }

    /** The screensaver stays on top of an activity started behind it. A TV that is asleep is left alone. */
    private fun _endScreensaver() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!pm.isInteractive) return
        try {
            // the only flags that wake the screen from a service; a no-op without a screensaver
            @Suppress("DEPRECATION")
            pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "airplay:screensaver")
                .acquire(SCREENSAVER_WAKE_MS)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to end the screensaver", e)
        }
    }

    private fun _mediaAction(action: String): PendingIntent {
        val intent = Intent(action).setPackage(packageName)
        return PendingIntent.getBroadcast(
            this,
            action.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun _updateMediaNotification() {
        if (_serverState.value != ServerState.RUNNING) return
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, _buildMediaNotification())
    }

    enum class ServerState {
        STOPPED,
        RUNNING,
        ERROR
    }

    companion object {
        private const val SCREENSAVER_WAKE_MS = 1_000L
        private const val TAG = "AirPlayService"
        private const val CLIENT_VOL_EPS = 0.033f
        private const val CLIENT_VOL_MAX_STEPS = 32
        private const val CLIENT_VOL_TIMEOUT_MS = 800L
        private const val CHANNEL_ID = "airplay_service"
        private const val NOTIFICATION_ID = 1
        const val ACTION_PLAY_PAUSE = "io.github.brunogonzalezlla.faro.PLAY_PAUSE"
        const val ACTION_NEXT = "io.github.brunogonzalezlla.faro.NEXT"
        const val ACTION_PREV = "io.github.brunogonzalezlla.faro.PREV"
        const val ACTION_START_SERVER = "io.github.brunogonzalezlla.faro.START_SERVER"
        // shared with dpad/double-tap seeks
        const val VIDEO_SEEK_STEP_MS = 10_000L
        const val VIDEO_POLL_PENDING_TIMEOUT_MS = 3_000L
        private const val COVER_WAIT_MS = 3_000L
        // a cover this recent came just ahead of its track's names
        private const val COVER_AHEAD_MS = 1_000L

        private const val AUDIO_CONFIG_DEBOUNCE_MS = 500L
        private const val SERVER_RESTART_DEBOUNCE_MS = 500L

        // airplay volume is linear in dB along sender slider
        private fun _dbToFrac(db: Float) = if (db <= -144f) 0f else ((db + 30f) / 30f).coerceIn(0f, 1f)
        private fun _fracToDb(frac: Float) = if (frac <= 0f) -144f else -30f + 30f * frac
        private fun _clientGain(frac: Float) = if (frac <= 0f) 0f else 10f.pow(_fracToDb(frac) / 20f)
    }
}
