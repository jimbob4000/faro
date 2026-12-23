package io.github.brunogonzalezlla.faro.ui.screens

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerKeysTest {
    @Test fun centerTogglesPlay() = assertEquals(PlayerAction.TOGGLE_PLAY, playerAction(KeyEvent.KEYCODE_DPAD_CENTER))
    @Test fun enterTogglesPlay() = assertEquals(PlayerAction.TOGGLE_PLAY, playerAction(KeyEvent.KEYCODE_ENTER))
    @Test fun mediaPlayPauseTogglesPlay() = assertEquals(PlayerAction.TOGGLE_PLAY, playerAction(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
    @Test fun leftSeeksBack() = assertEquals(PlayerAction.SEEK_BACK, playerAction(KeyEvent.KEYCODE_DPAD_LEFT))
    @Test fun rewindSeeksBack() = assertEquals(PlayerAction.SEEK_BACK, playerAction(KeyEvent.KEYCODE_MEDIA_REWIND))
    @Test fun rightSeeksForward() = assertEquals(PlayerAction.SEEK_FORWARD, playerAction(KeyEvent.KEYCODE_DPAD_RIGHT))
    @Test fun fastForwardSeeksForward() = assertEquals(PlayerAction.SEEK_FORWARD, playerAction(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD))
    @Test fun backExits() = assertEquals(PlayerAction.EXIT, playerAction(KeyEvent.KEYCODE_BACK))
    @Test fun upIsUp() = assertEquals(PlayerAction.UP, playerAction(KeyEvent.KEYCODE_DPAD_UP))
    @Test fun downIsDown() = assertEquals(PlayerAction.DOWN, playerAction(KeyEvent.KEYCODE_DPAD_DOWN))
    @Test fun mediaPlayPlays() = assertEquals(PlayerAction.PLAY, playerAction(KeyEvent.KEYCODE_MEDIA_PLAY))
    @Test fun mediaPausePauses() = assertEquals(PlayerAction.PAUSE, playerAction(KeyEvent.KEYCODE_MEDIA_PAUSE))
    @Test fun unknownKeyReturnsNull() = assertNull(playerAction(KeyEvent.KEYCODE_VOLUME_UP))
    @Test fun seekStepIsTenSeconds() = assertEquals(10_000L, PLAYER_SEEK_STEP_MS)
    @Test fun mediaNextIsNext() = assertEquals(PlayerAction.NEXT, playerAction(KeyEvent.KEYCODE_MEDIA_NEXT))
    @Test fun mediaPreviousIsPrevious() = assertEquals(PlayerAction.PREVIOUS, playerAction(KeyEvent.KEYCODE_MEDIA_PREVIOUS))
}
