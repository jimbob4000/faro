package io.github.brunogonzalezlla.faro.bridge

import java.nio.ByteBuffer

interface RaopCallbackHandler {
    fun onVideoData(data: ByteArray, ntpTimeNs: Long, isH265: Boolean)
    fun onAudioFormat(ct: Int, spf: Int, usingScreen: Boolean)
    fun onVideoSize(srcW: Float, srcH: Float, w: Float, h: Float)
    // airplay volume in dB: -30..0, -144 = mute
    fun onClientVolume(db: Float)
    // /info initialVolume
    fun onClientVolumeQuery(): Float
    fun onAudioTeardown()
    fun onConnectionInit()
    fun onConnectionDestroy()
    fun onConnectionReset(reason: Int)
    fun onDisplayPin(pin: String)
    fun onMetadata(data: ByteArray)
    fun onCoverArt(data: ByteArray)
    // sound started or stopped coming in; after onAudioFormat it is stopped
    fun onAudioPlaying(playing: Boolean)
    // rtp times. a paused sender reports too (playing = false), but its position is mostly
    // wrong: then reliable = false
    fun onProgress(start: Long, curr: Long, end: Long, playing: Boolean, reliable: Boolean)
    fun onDacpId(dacpId: String, activeRemote: String)
    fun onMirrorRunning(running: Boolean)
    // video (hls), distinct from mirroring and raop audio
    fun onVideoPlay(location: String, startPositionSeconds: Float)
    // a whole video the sending app handed over; data is only valid during the call
    fun onVideoFile(data: ByteBuffer, startPositionSeconds: Float)
    // bundle id of the sending app, delivered right before its onVideoPlay
    fun onVideoSenderApp(bundleId: String)
    // one /setProperty?selectedMediaArray entry, raw (see renderer.senderSelectionOf); nulls when absent
    fun onVideoMediaSelection(groupType: String?, optionType: String?, languageCode: String?, name: String?)
    fun onVideoScrub(positionSeconds: Float)
    fun onVideoRate(rate: Float)
    fun onVideoStop()
    // fired per sender GET /playback-info poll; polling starts before /play
    fun onVideoSessionPoll()
}
