package io.github.brunogonzalezlla.faro.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.brunogonzalezlla.faro.R
import io.github.brunogonzalezlla.faro.ui.components.softwareBlur
import io.github.brunogonzalezlla.faro.ui.requestFocusUntilLanded
import io.github.brunogonzalezlla.faro.ui.theme.FaroType
import io.github.brunogonzalezlla.faro.viewmodel.MainViewModel
import androidx.compose.foundation.layout.Arrangement

/** Audio from the iPhone: artwork, title, artist and a thin progress line over the blurred artwork. */
@Composable
fun NowPlayingScreen(viewModel: MainViewModel) {
    val track by viewModel.trackInfo.collectAsState()
    val positionMs by viewModel.musicPositionMs.collectAsState()
    val durationMs by viewModel.musicDurationMs.collectAsState()
    val art = track.coverArt
    val artImage = remember(art) { art?.asImageBitmap() }
    val blurredArt = remember(art) { art?.let { softwareBlur(it, downscale = 8, radius = 10).asImageBitmap() } }

    val focus = remember { FocusRequester() }
    // music can start behind the screensaver: take focus again once the window has it back
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(windowFocused) { if (windowFocused) focus.requestFocusUntilLanded() }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0B0D))
            .focusRequester(focus)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (musicKeyAction(event.nativeKeyEvent.keyCode)) {
                    MusicKeyAction.TOGGLE -> { viewModel.toggleMusicPlayPause(); true }
                    MusicKeyAction.NEXT -> { viewModel.nextTrack(); true }
                    MusicKeyAction.PREVIOUS -> { viewModel.previousTrack(); true }
                    MusicKeyAction.PASS -> false
                }
            }
            .focusable(),
        contentAlignment = Alignment.Center,
    ) {
        if (blurredArt != null) {
            Image(blurredArt, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
        }
        val artSize = maxHeight * 0.4f
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(artSize)
                    .shadow(24.dp, RoundedCornerShape(14.dp))
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center,
            ) {
                if (artImage != null) {
                    Image(artImage, stringResource(R.string.cd_cover_art), Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    Icon(Icons.Rounded.MusicNote, null, Modifier.size(artSize * 0.3f), tint = Color.White.copy(alpha = 0.35f))
                }
            }
            Spacer(Modifier.height(28.dp))
            Text(
                track.title.ifEmpty { stringResource(R.string.unknown_track) },
                style = FaroType.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center, modifier = Modifier.width(560.dp),
            )
            if (track.artist.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    track.artist, style = FaroType.body, color = Color.White.copy(alpha = 0.7f), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.width(560.dp),
                )
            }
            if (durationMs > 0) {
                Spacer(Modifier.height(24.dp))
                Column(Modifier.width(420.dp)) {
                    ProgressLine(fraction = positionMs.toFloat() / durationMs)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatPlaybackTime(positionMs.toNearestSecond()), style = FaroType.caption, color = Color.White.copy(alpha = 0.6f))
                        Text(formatPlaybackTime((durationMs - positionMs).toNearestSecond()).let { "-$it" }, style = FaroType.caption, color = Color.White.copy(alpha = 0.6f))
                    }
                }
            }
        }
    }
}
