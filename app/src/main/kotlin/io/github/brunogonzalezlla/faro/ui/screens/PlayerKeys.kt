package io.github.brunogonzalezlla.faro.ui.screens

import android.view.KeyEvent

/** What a remote key does in the video player. */
enum class PlayerAction { TOGGLE_PLAY, PLAY, PAUSE, SEEK_BACK, SEEK_FORWARD, EXIT, UP, DOWN, NEXT, PREVIOUS }

const val PLAYER_SEEK_STEP_MS = 10_000L

/** Maps an Android key code to a player action; null for keys the player ignores (e.g. volume). */
fun playerAction(keyCode: Int): PlayerAction? = when (keyCode) {
    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> PlayerAction.TOGGLE_PLAY
    KeyEvent.KEYCODE_MEDIA_PLAY -> PlayerAction.PLAY
    KeyEvent.KEYCODE_MEDIA_PAUSE -> PlayerAction.PAUSE
    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> PlayerAction.SEEK_BACK
    KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> PlayerAction.SEEK_FORWARD
    KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MEDIA_STOP -> PlayerAction.EXIT
    KeyEvent.KEYCODE_MEDIA_NEXT -> PlayerAction.NEXT
    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> PlayerAction.PREVIOUS
    KeyEvent.KEYCODE_DPAD_UP -> PlayerAction.UP
    KeyEvent.KEYCODE_DPAD_DOWN -> PlayerAction.DOWN
    else -> null
}
