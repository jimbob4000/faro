package io.github.brunogonzalezlla.faro.ui.screens

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.brunogonzalezlla.faro.R
import io.github.brunogonzalezlla.faro.renderer.TrackKind
import io.github.brunogonzalezlla.faro.renderer.showAudioButton
import io.github.brunogonzalezlla.faro.renderer.showSubtitlesButton
import io.github.brunogonzalezlla.faro.renderer.trackDisplayName
import io.github.brunogonzalezlla.faro.ui.VideoSurfaceView
import io.github.brunogonzalezlla.faro.ui.theme.FaroType
import io.github.brunogonzalezlla.faro.viewmodel.MainViewModel
import java.util.Locale
import kotlinx.coroutines.delay

private const val CONTROLS_HIDE_MS = 5_000L
// the rest of the controls follow soon after Previous and Next have slid away
private const val CONTROLS_HIDE_AFTER_REVEAL_MS = 2_000L
// just clears the times, which can pass above the buttons
private val VideoButtonsHeight = 36.dp
private val PopoverShape = RoundedCornerShape(18.dp)
private val PopoverFill = Color(0xFF28282E).copy(alpha = 0.88f)
private val Hairline = Color.White.copy(alpha = 0.12f)

/** The pause badge belongs to a started video that is neither playing nor loading (the spinner covers that). */
fun showPausedIndicator(active: Boolean, playing: Boolean, buffering: Boolean): Boolean =
    active && !playing && !buffering

/** One row of a track menu: the name and an optional grey tag ("original", "dubbed", "auto"). */
private data class MenuRow(val name: String, val tag: String?)

/** Full-screen video from the sender, with Apple TV-style controls that fade away. */
@Composable
fun VideoPlayerScreen(viewModel: MainViewModel) {
    val aspect by viewModel.videoPlaybackAspect.collectAsState()
    val positionMs by viewModel.videoPositionMs.collectAsState()
    val durationMs by viewModel.videoDurationMs.collectAsState()
    val bufferedMs by viewModel.videoBufferedMs.collectAsState()
    val buffering by viewModel.videoBuffering.collectAsState()
    val pending by viewModel.videoSessionPending.collectAsState()
    val active by viewModel.videoPlaybackActive.collectAsState()
    val playing by viewModel.videoPlaying.collectAsState()
    val title by viewModel.videoTitle.collectAsState()
    val senderLabel by viewModel.videoSenderLabel.collectAsState()
    val senderTick by viewModel.videoOverlayTick.collectAsState()
    val tracks by viewModel.videoTracks.collectAsState()
    val subtitle by viewModel.videoSubtitle.collectAsState()
    val hasList by viewModel.videoHasList.collectAsState()
    val skipping by viewModel.videoSkipping.collectAsState()

    var controlsVisible by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    var focus by remember { mutableStateOf<PlayerFocus>(PlayerFocus.Bar) }
    var slidAway by remember { mutableStateOf(false) }
    fun showControls() { controlsVisible = true; slidAway = false; interaction++ }
    // starts late enough to be seen when the controls are only just fading in
    val reveal by animateFloatAsState(
        if (controlsVisible && revealsVideoButtons(focus)) 1f else 0f,
        tween(durationMillis = 420, delayMillis = if (controlsVisible) 160 else 0),
        label = "reveal",
    )

    val buttons = buildList {
        if (hasList) {
            add(PlayerButton.PREVIOUS)
            add(PlayerButton.NEXT)
        }
        if (showSubtitlesButton(tracks)) add(PlayerButton.SUBTITLES)
        if (showAudioButton(tracks)) add(PlayerButton.AUDIO)
    }
    val offLabel = stringResource(R.string.player_subtitles_off)
    val tagOriginal = stringResource(R.string.player_track_original)
    val tagDubbed = stringResource(R.string.player_track_dubbed)
    val tagAuto = stringResource(R.string.player_track_auto)
    fun rowsOf(button: PlayerButton): List<MenuRow> = when (button) {
        PlayerButton.SUBTITLES -> listOf(MenuRow(offLabel, null)) + tracks.text.map {
            MenuRow(trackDisplayName(it, ::languageName), if (it.isAutoGenerated) tagAuto else null)
        }
        PlayerButton.AUDIO -> tracks.audio.map {
            MenuRow(trackDisplayName(it, ::languageName), when (it.isOriginal) { true -> tagOriginal; false -> tagDubbed; null -> null })
        }
        PlayerButton.PREVIOUS, PlayerButton.NEXT -> emptyList()
    }
    fun currentRowOf(button: PlayerButton): Int = when (button) {
        PlayerButton.SUBTITLES -> tracks.text.indexOfFirst { it.id == tracks.selectedTextId } + 1
        PlayerButton.AUDIO -> tracks.audio.indexOfFirst { it.id == tracks.selectedAudioId }.coerceAtLeast(0)
        PlayerButton.PREVIOUS, PlayerButton.NEXT -> 0
    }
    fun pick(button: PlayerButton, row: Int) = when (button) {
        PlayerButton.SUBTITLES -> viewModel.chooseVideoTrack(TrackKind.TEXT, tracks.text.getOrNull(row - 1)?.id)
        PlayerButton.AUDIO -> tracks.audio.getOrNull(row)?.let { viewModel.chooseVideoTrack(TrackKind.AUDIO, it.id) } ?: Unit
        PlayerButton.PREVIOUS, PlayerButton.NEXT -> Unit
    }

    // fade after a few seconds without a key press (a paused video keeps its pause mark)
    // and stay up while another video loads, ready for a second press
    LaunchedEffect(interaction, focus, skipping) {
        if (controlsAutoHide(focus) && !skipping) {
            delay(if (slidAway) CONTROLS_HIDE_AFTER_REVEAL_MS else CONTROLS_HIDE_MS)
            if (revealsVideoButtons(focus)) {
                slidAway = true
                focus = PlayerFocus.Bar
            } else {
                controlsVisible = false
            }
        }
    }
    LaunchedEffect(controlsVisible) { if (!controlsVisible) focus = PlayerFocus.Bar }
    LaunchedEffect(senderTick) { if (senderTick > 0) showControls() }

    // Back closes a menu, then leaves the buttons, then hides the controls, then ends playback.
    // It is handled only here: the key event itself is left to the activity (see onPreviewKeyEvent).
    BackHandler {
        if (!controlsVisible) {
            viewModel.stopVideoPlayback()
            return@BackHandler
        }
        val (next, effect) = reducePlayerFocus(focus, PlayerAction.EXIT, buttons, { rowsOf(it).size }, ::currentRowOf)
        if (effect == PlayerKeyEffect.HideOrExit) {
            controlsVisible = false
        } else {
            focus = next
            showControls()
        }
    }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val keyCode = event.nativeKeyEvent.keyCode
                val action = playerAction(keyCode) ?: return@onPreviewKeyEvent false
                if (keyCode == AndroidKeyEvent.KEYCODE_BACK) return@onPreviewKeyEvent false
                if (keyCode == AndroidKeyEvent.KEYCODE_MEDIA_STOP) {
                    viewModel.stopVideoPlayback()
                    return@onPreviewKeyEvent true
                }
                if (!controlsVisible && (action == PlayerAction.UP || action == PlayerAction.DOWN)) {
                    if (action == PlayerAction.DOWN && PlayerButton.NEXT in buttons) focus = PlayerFocus.Button(PlayerButton.NEXT)
                    showControls()
                    return@onPreviewKeyEvent true
                }
                val (next, effect) = reducePlayerFocus(focus, action, buttons, { rowsOf(it).size }, ::currentRowOf)
                focus = next
                val wasPlaying = playing
                when (effect) {
                    PlayerKeyEffect.TogglePlay -> viewModel.toggleVideoPlayPause()
                    is PlayerKeyEffect.SetPlaying -> viewModel.setVideoPlaying(effect.playing)
                    is PlayerKeyEffect.Seek -> viewModel.seekVideoBy(if (effect.back) -PLAYER_SEEK_STEP_MS else PLAYER_SEEK_STEP_MS)
                    is PlayerKeyEffect.Skip -> viewModel.skipVideo(effect.next)
                    is PlayerKeyEffect.Pick -> pick(effect.button, effect.row)
                    PlayerKeyEffect.HideOrExit, PlayerKeyEffect.None -> Unit
                }
                if (hideControlsAfter(effect, wasPlaying)) {
                    controlsVisible = false
                    focus = PlayerFocus.Bar
                } else {
                    showControls()
                }
                true
            },
        contentAlignment = Alignment.Center,
    ) {
        VideoSurfaceView(
            onSurfaceAvailable = { viewModel.onVideoPlaybackSurfaceAvailable(it) },
            onSurfaceDestroyed = { viewModel.onVideoPlaybackSurfaceDestroyed(it) },
            aspectRatio = aspect,
        )

        // the pause mark doubles as the centre play/pause button, the top focus stop
        val centerFocused = controlsVisible && focus == PlayerFocus.Center
        AnimatedVisibility(
            visible = showPausedIndicator(active = active, playing = playing, buffering = buffering || skipping) || centerFocused,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CenterMark(playing = playing, focused = centerFocused)
            }
        }

        if (buffering || skipping || (pending && !active)) {
            CircularProgressIndicator(
                modifier = Modifier.size(44.dp),
                color = Color.White.copy(alpha = 0.85f),
                strokeWidth = 2.dp,
            )
        }

        // subtitles sit under the controls (a menu covers them) and rise above the bar while it shows
        val subtitleBottom by animateDpAsState(if (controlsVisible) 190.dp else 64.dp, label = "subtitleBottom")
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                modifier = Modifier.align(Alignment.BottomCenter).padding(start = 96.dp, end = 96.dp, bottom = subtitleBottom + VideoButtonsHeight * reveal),
                style = TextStyle(
                    color = Color.White,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    shadow = Shadow(Color.Black.copy(alpha = 0.9f), offset = Offset(0f, 2f), blurRadius = 6f),
                ),
            )
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.55f)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.80f)))),
                )
                TransportBar(
                    from = senderLabel?.let { stringResource(R.string.player_from_app, it) } ?: stringResource(R.string.player_from_iphone),
                    title = title,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    bufferedMs = bufferedMs,
                    buttons = buttons,
                    focused = (focus as? PlayerFocus.Button)?.button ?: (focus as? PlayerFocus.Popover)?.button,
                    scrubberFocused = focus == PlayerFocus.Bar,
                    reveal = reveal,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 64.dp, vertical = 44.dp)
                        .fillMaxWidth(),
                )
                (focus as? PlayerFocus.Popover)?.let { open ->
                    TrackMenu(
                        title = stringResource(if (open.button == PlayerButton.SUBTITLES) R.string.player_subtitles else R.string.player_audio),
                        rows = rowsOf(open.button),
                        checkedRow = currentRowOf(open.button),
                        focusedRow = open.row,
                        // just above the track glyphs, whose top sits ~148dp above the screen edge
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 64.dp, bottom = 160.dp),
                    )
                }
            }
        }

    }
}

private fun languageName(tag: String): String {
    val locale = Locale.forLanguageTag(tag)
    val name = locale.getDisplayName(Locale.getDefault())
    return if (name.isBlank() || name == tag) tag else name.replaceFirstChar { it.titlecase(Locale.getDefault()) }
}

@Composable
private fun TransportBar(
    from: String,
    title: String,
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    buttons: List<PlayerButton>,
    focused: PlayerButton?,
    scrubberFocused: Boolean,
    reveal: Float,
    modifier: Modifier,
) {
    val knob by animateDpAsState(if (scrubberFocused) 22.dp else 12.dp, label = "knob")
    Column(modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(
                    from.uppercase(),
                    style = FaroType.caption.copy(letterSpacing = 1.2.sp, fontWeight = FontWeight.SemiBold),
                    color = Color.White.copy(alpha = 0.70f),
                )
                if (title.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        title,
                        style = FaroType.title.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                buttons.filter { !it.changesVideo }.forEach { RoundButton(it, focused = it == focused) }
            }
        }
        Spacer(Modifier.height(18.dp))
        if (durationMs > 0) {
            val fraction = (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val full = maxWidth
                Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.CenterStart) {
                    ProgressLine(fraction = fraction, bufferedFraction = bufferedMs.toFloat() / durationMs)
                    // the knob is the scrubber's focus mark: large with a halo while ◀▶ seek
                    Box(
                        Modifier
                            .offset(x = full * fraction - knob / 2)
                            .size(knob)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = if (scrubberFocused) 0.35f else 0f))
                            .padding(if (scrubberFocused) 5.dp else 0.dp)
                            .clip(CircleShape)
                            .background(Color.White),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val elapsedX = (maxWidth * fraction - 24.dp).coerceIn(0.dp, (maxWidth - 140.dp).coerceAtLeast(0.dp))
                Text(
                    formatPlaybackTime(positionMs),
                    style = FaroType.caption,
                    color = Color.White.copy(alpha = 0.80f),
                    modifier = Modifier.offset(x = elapsedX),
                )
                Text(
                    formatRemaining(positionMs, durationMs),
                    style = FaroType.caption,
                    color = Color.White.copy(alpha = 0.80f),
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        } else {
            Text(formatPlaybackTime(positionMs), style = FaroType.caption, color = Color.White.copy(alpha = 0.80f))
        }
        // growing from nothing, this lifts everything above it
        if (reveal > 0f) {
            Box(
                Modifier.fillMaxWidth().height(VideoButtonsHeight * reveal).alpha(reveal),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Row(Modifier.requiredHeight(46.dp), horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                    buttons.filter { it.changesVideo }.forEach { RoundButton(it, focused = it == focused) }
                }
            }
        }
    }
}

/** Bare white glyph: translucent at rest, opaque and slightly larger when focused. */
@Composable
private fun RoundButton(button: PlayerButton, focused: Boolean) {
    val scale by animateFloatAsState(if (focused) MARK_FOCUSED_SCALE else 1f, label = "buttonScale")
    val alpha by animateFloatAsState(if (focused) 1f else MARK_IDLE_ALPHA, label = "buttonAlpha")
    val glyph = Color.White.copy(alpha = alpha)
    Box(
        modifier = Modifier
            .scale(scale)
            .size(46.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(22.dp)) {
            val stroke = Stroke(width = size.width * 0.09f, cap = StrokeCap.Round)
            when (button) {
                PlayerButton.PREVIOUS, PlayerButton.NEXT -> {
                    val next = button == PlayerButton.NEXT
                    fun x(fraction: Float) = size.width * (if (next) fraction else 1f - fraction)
                    val triangle = Path().apply {
                        moveTo(x(0.12f), size.height * 0.16f)
                        lineTo(x(0.76f), size.height * 0.50f)
                        lineTo(x(0.12f), size.height * 0.84f)
                        close()
                    }
                    drawPath(triangle, glyph)
                    drawLine(glyph, Offset(x(0.86f), size.height * 0.20f), Offset(x(0.86f), size.height * 0.80f), stroke.width * 1.3f, StrokeCap.Round)
                }
                PlayerButton.SUBTITLES -> {
                    drawRoundRect(glyph, topLeft = Offset(size.width * 0.06f, size.height * 0.18f),
                        size = Size(size.width * 0.88f, size.height * 0.64f), cornerRadius = CornerRadius(size.width * 0.14f), style = stroke)
                    drawLine(glyph, Offset(size.width * 0.26f, size.height * 0.44f), Offset(size.width * 0.44f, size.height * 0.44f), stroke.width, StrokeCap.Round)
                    drawLine(glyph, Offset(size.width * 0.56f, size.height * 0.44f), Offset(size.width * 0.74f, size.height * 0.44f), stroke.width, StrokeCap.Round)
                    drawLine(glyph, Offset(size.width * 0.26f, size.height * 0.60f), Offset(size.width * 0.62f, size.height * 0.60f), stroke.width, StrokeCap.Round)
                }
                PlayerButton.AUDIO -> {
                    val speaker = Path().apply {
                        moveTo(size.width * 0.10f, size.height * 0.38f)
                        lineTo(size.width * 0.28f, size.height * 0.38f)
                        lineTo(size.width * 0.50f, size.height * 0.18f)
                        lineTo(size.width * 0.50f, size.height * 0.82f)
                        lineTo(size.width * 0.28f, size.height * 0.62f)
                        lineTo(size.width * 0.10f, size.height * 0.62f)
                        close()
                    }
                    drawPath(speaker, glyph)
                    drawArc(glyph, startAngle = -50f, sweepAngle = 100f, useCenter = false,
                        topLeft = Offset(size.width * 0.38f, size.height * 0.26f), size = Size(size.width * 0.40f, size.height * 0.48f), style = stroke)
                    drawArc(glyph, startAngle = -50f, sweepAngle = 100f, useCenter = false,
                        topLeft = Offset(size.width * 0.36f, size.height * 0.10f), size = Size(size.width * 0.62f, size.height * 0.80f), style = stroke)
                }
            }
        }
    }
}

/** Small frosted menu above the buttons; ✓ marks the track in use, white fill marks the focused row. */
@Composable
private fun TrackMenu(title: String, rows: List<MenuRow>, checkedRow: Int, focusedRow: Int, modifier: Modifier) {
    Column(
        modifier = modifier
            .width(340.dp)
            .clip(PopoverShape)
            .background(PopoverFill)
            .border(1.dp, Hairline, PopoverShape)
            .padding(10.dp),
    ) {
        Text(
            title.uppercase(),
            style = FaroType.caption.copy(letterSpacing = 1.2.sp, fontWeight = FontWeight.SemiBold),
            color = Color.White.copy(alpha = 0.60f),
            modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 8.dp),
        )
        // keep the focused row in view on long lists (YouTube offers many dubs)
        val window = 7
        val first = (focusedRow - window / 2).coerceIn(0, (rows.size - window).coerceAtLeast(0))
        rows.drop(first).take(window).forEachIndexed { offset, row ->
            val index = first + offset
            val isFocused = index == focusedRow
            val ink = if (isFocused) Color(0xFF111111) else Color.White
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isFocused) Color.White.copy(alpha = 0.95f) else Color.Transparent)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (index == checkedRow) "✓" else "", style = FaroType.body, color = ink, modifier = Modifier.width(24.dp))
                Text(row.name, style = FaroType.body, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                row.tag?.let { Text(it, style = FaroType.caption, color = ink.copy(alpha = 0.55f), modifier = Modifier.padding(start = 8.dp)) }
            }
        }
    }
}

// unfocused marks are translucent; focus makes them opaque and a little larger (no disc, per owner)
private const val MARK_IDLE_ALPHA = 0.55f
private const val MARK_FOCUSED_SCALE = 1.12f

/**
 * Centre mark: pause bars on a paused video; focused, it is the play/pause button and shows what OK
 * will do (▶ when paused). A soft shadow keeps it legible on bright frames.
 */
@Composable
private fun CenterMark(playing: Boolean, focused: Boolean) {
    val alpha by animateFloatAsState(if (focused) 1f else MARK_IDLE_ALPHA, label = "centerAlpha")
    val scale by animateFloatAsState(if (focused) MARK_FOCUSED_SCALE else 1f, label = "centerScale")
    val showPlay = focused && !playing
    Canvas(Modifier.size(40.dp).scale(scale)) {
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb((alpha * 255).toInt(), 255, 255, 255)
            setShadowLayer(size.width * 0.18f, 0f, size.width * 0.03f, android.graphics.Color.argb((alpha * 140).toInt(), 0, 0, 0))
        }
        drawIntoCanvas { canvas ->
            if (showPlay) {
                val triangle = android.graphics.Path().apply {
                    moveTo(size.width * 0.22f, 0f)
                    lineTo(size.width * 0.95f, size.height / 2)
                    lineTo(size.width * 0.22f, size.height)
                    close()
                }
                canvas.nativeCanvas.drawPath(triangle, paint)
            } else {
                val bar = size.width * 0.26f
                val radius = bar * 0.30f
                listOf(size.width * 0.16f, size.width * 0.58f).forEach { left ->
                    canvas.nativeCanvas.drawRoundRect(left, 0f, left + bar, size.height, radius, radius, paint)
                }
            }
        }
    }
}

/** Thin Apple-style progress line: played (white), loaded (grey), rest (faint). */
@Composable
fun ProgressLine(fraction: Float, bufferedFraction: Float = 0f, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(2.dp)
    Box(
        modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(shape)
            .background(Color.White.copy(alpha = 0.18f)),
    ) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(bufferedFraction.coerceIn(0f, 1f)).background(Color.White.copy(alpha = 0.32f)))
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(Color.White))
    }
}
