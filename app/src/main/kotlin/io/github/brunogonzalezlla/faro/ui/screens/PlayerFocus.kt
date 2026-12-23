package io.github.brunogonzalezlla.faro.ui.screens

/** Round buttons right of the title, in screen order. */
enum class PlayerButton { PREVIOUS, NEXT, SUBTITLES, AUDIO }

/** Where focus lands when it reaches the buttons: on Next when there is one. */
fun entryButton(buttons: List<PlayerButton>): PlayerButton? =
    PlayerButton.NEXT.takeIf { it in buttons } ?: buttons.firstOrNull()

/**
 * Where remote keys go, bottom to top: the scrubber (default), the track buttons above it,
 * and the play/pause button in the centre of the screen; or a track button's open menu.
 */
sealed interface PlayerFocus {
    data object Bar : PlayerFocus
    data object Center : PlayerFocus
    data class Button(val button: PlayerButton) : PlayerFocus
    data class Popover(val button: PlayerButton, val row: Int) : PlayerFocus
}

/** What the screen must do after a key, besides moving focus. */
sealed interface PlayerKeyEffect {
    data object None : PlayerKeyEffect
    data object TogglePlay : PlayerKeyEffect
    data class SetPlaying(val playing: Boolean) : PlayerKeyEffect
    data class Seek(val back: Boolean) : PlayerKeyEffect
    data class Skip(val next: Boolean) : PlayerKeyEffect
    data class Pick(val button: PlayerButton, val row: Int) : PlayerKeyEffect
    /** Back on the bar: first hides the controls, then ends playback (BackHandler decides) */
    data object HideOrExit : PlayerKeyEffect
}

/**
 * Remote navigation of the player. [buttons] are the ones currently shown; [rowsOf] and [currentRowOf]
 * give each button's menu size and the row now in use, so a menu opens on the current choice.
 */
fun reducePlayerFocus(
    focus: PlayerFocus,
    action: PlayerAction,
    buttons: List<PlayerButton>,
    rowsOf: (PlayerButton) -> Int,
    currentRowOf: (PlayerButton) -> Int,
): Pair<PlayerFocus, PlayerKeyEffect> {
    when (action) {
        PlayerAction.PLAY -> return focus to PlayerKeyEffect.SetPlaying(true)
        PlayerAction.PAUSE -> return focus to PlayerKeyEffect.SetPlaying(false)
        PlayerAction.NEXT, PlayerAction.PREVIOUS -> return focus to
            if (PlayerButton.NEXT in buttons) PlayerKeyEffect.Skip(next = action == PlayerAction.NEXT) else PlayerKeyEffect.None
        else -> Unit
    }
    // a button that disappeared (tracks changed) hands focus back to the bar
    val current = when (focus) {
        is PlayerFocus.Button -> if (focus.button in buttons) focus else PlayerFocus.Bar
        is PlayerFocus.Popover -> if (focus.button in buttons) focus else PlayerFocus.Bar
        PlayerFocus.Bar, PlayerFocus.Center -> focus
    }
    return when (current) {
        PlayerFocus.Bar -> when (action) {
            PlayerAction.TOGGLE_PLAY -> current to PlayerKeyEffect.TogglePlay
            PlayerAction.SEEK_BACK -> current to PlayerKeyEffect.Seek(back = true)
            PlayerAction.SEEK_FORWARD -> current to PlayerKeyEffect.Seek(back = false)
            PlayerAction.UP -> (entryButton(buttons)?.let { PlayerFocus.Button(it) } ?: PlayerFocus.Center) to PlayerKeyEffect.None
            // nothing lies below the bar, so ▼ is a shortcut to Next
            PlayerAction.DOWN -> (if (PlayerButton.NEXT in buttons) PlayerFocus.Button(PlayerButton.NEXT) else current) to PlayerKeyEffect.None
            PlayerAction.EXIT -> current to PlayerKeyEffect.HideOrExit
            else -> current to PlayerKeyEffect.None
        }
        is PlayerFocus.Button -> {
            val index = buttons.indexOf(current.button)
            val skips = current.button == PlayerButton.PREVIOUS || current.button == PlayerButton.NEXT
            when (action) {
                PlayerAction.SEEK_BACK -> PlayerFocus.Button(buttons[(index - 1).coerceAtLeast(0)]) to PlayerKeyEffect.None
                PlayerAction.SEEK_FORWARD -> PlayerFocus.Button(buttons[(index + 1).coerceAtMost(buttons.lastIndex)]) to PlayerKeyEffect.None
                PlayerAction.UP -> PlayerFocus.Center to PlayerKeyEffect.None
                // one press opened the controls on Next, so one press closes them
                PlayerAction.EXIT -> if (skips) current to PlayerKeyEffect.HideOrExit else PlayerFocus.Bar to PlayerKeyEffect.None
                PlayerAction.DOWN -> PlayerFocus.Bar to PlayerKeyEffect.None
                PlayerAction.TOGGLE_PLAY ->
                    if (skips) current to PlayerKeyEffect.Skip(next = current.button == PlayerButton.NEXT)
                    else PlayerFocus.Popover(current.button, currentRowOf(current.button)) to PlayerKeyEffect.None
                else -> current to PlayerKeyEffect.None
            }
        }
        // the top stop
        PlayerFocus.Center -> when (action) {
            PlayerAction.TOGGLE_PLAY -> current to PlayerKeyEffect.TogglePlay
            PlayerAction.DOWN -> (entryButton(buttons)?.let { PlayerFocus.Button(it) } ?: PlayerFocus.Bar) to PlayerKeyEffect.None
            PlayerAction.EXIT -> PlayerFocus.Bar to PlayerKeyEffect.None
            else -> current to PlayerKeyEffect.None
        }
        is PlayerFocus.Popover -> {
            val last = (rowsOf(current.button) - 1).coerceAtLeast(0)
            when (action) {
                PlayerAction.UP -> current.copy(row = (current.row - 1).coerceIn(0, last)) to PlayerKeyEffect.None
                PlayerAction.DOWN -> current.copy(row = (current.row + 1).coerceIn(0, last)) to PlayerKeyEffect.None
                PlayerAction.TOGGLE_PLAY -> PlayerFocus.Button(current.button) to PlayerKeyEffect.Pick(current.button, current.row)
                PlayerAction.EXIT, PlayerAction.SEEK_BACK, PlayerAction.SEEK_FORWARD ->
                    PlayerFocus.Button(current.button) to PlayerKeyEffect.None
                else -> current to PlayerKeyEffect.None
            }
        }
    }
}

/** Idle controls fade away, except while a track menu is open (the viewer is choosing). */
fun controlsAutoHide(focus: PlayerFocus): Boolean = focus !is PlayerFocus.Popover

/** Resuming a paused video clears the screen at once, leaving only the video. */
fun hideControlsAfter(effect: PlayerKeyEffect, wasPlaying: Boolean): Boolean = !wasPlaying && when (effect) {
    PlayerKeyEffect.TogglePlay -> true
    is PlayerKeyEffect.SetPlaying -> effect.playing
    else -> false
}
