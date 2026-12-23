package io.github.brunogonzalezlla.faro.ui.screens

import io.github.brunogonzalezlla.faro.ui.screens.PlayerButton.AUDIO
import io.github.brunogonzalezlla.faro.ui.screens.PlayerButton.SUBTITLES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerFocusTest {

    private val both = listOf(SUBTITLES, AUDIO)
    // subtitles: Off + 3 languages, current = row 2; audio: 5 tracks, current = row 0
    private val rows = { b: PlayerButton -> if (b == SUBTITLES) 4 else 5 }
    private val current = { b: PlayerButton -> if (b == SUBTITLES) 2 else 0 }

    private fun press(focus: PlayerFocus, action: PlayerAction, buttons: List<PlayerButton> = both) =
        reducePlayerFocus(focus, action, buttons, rows, current)

    // the buttons sit above the scrubber: ▲ climbs to them, ▼ comes back
    @Test fun upFromBarFocusesFirstButton() =
        assertEquals(PlayerFocus.Button(SUBTITLES) to PlayerKeyEffect.None, press(PlayerFocus.Bar, PlayerAction.UP))

    @Test fun upWithoutButtonsGoesToCenter() =
        assertEquals(PlayerFocus.Center to PlayerKeyEffect.None, press(PlayerFocus.Bar, PlayerAction.UP, emptyList()))

    @Test fun downOnBarStaysOnBar() =
        assertEquals(PlayerFocus.Bar to PlayerKeyEffect.None, press(PlayerFocus.Bar, PlayerAction.DOWN))

    @Test fun upFromButtonGoesToCenter() =
        assertEquals(PlayerFocus.Center to PlayerKeyEffect.None, press(PlayerFocus.Button(AUDIO), PlayerAction.UP))

    @Test fun upOnCenterIsTheTopStop() =
        assertEquals(PlayerFocus.Center to PlayerKeyEffect.None, press(PlayerFocus.Center, PlayerAction.UP))

    @Test fun okOnCenterTogglesPlay() =
        assertEquals(PlayerFocus.Center to PlayerKeyEffect.TogglePlay, press(PlayerFocus.Center, PlayerAction.TOGGLE_PLAY))

    @Test fun downFromCenterGoesToFirstButton() =
        assertEquals(PlayerFocus.Button(SUBTITLES) to PlayerKeyEffect.None, press(PlayerFocus.Center, PlayerAction.DOWN))

    @Test fun downFromCenterWithoutButtonsGoesToBar() =
        assertEquals(PlayerFocus.Bar to PlayerKeyEffect.None, press(PlayerFocus.Center, PlayerAction.DOWN, emptyList()))

    @Test fun leftRightIgnoredOnCenter() =
        assertEquals(PlayerFocus.Center to PlayerKeyEffect.None, press(PlayerFocus.Center, PlayerAction.SEEK_BACK))

    @Test fun backOnCenterReturnsToBar() =
        assertEquals(PlayerFocus.Bar to PlayerKeyEffect.None, press(PlayerFocus.Center, PlayerAction.EXIT))

    @Test fun controlsAutoHideExceptWithAMenuOpen() {
        assertTrue(controlsAutoHide(PlayerFocus.Bar))
        assertTrue(controlsAutoHide(PlayerFocus.Center))
        assertTrue(controlsAutoHide(PlayerFocus.Button(AUDIO)))
        assertFalse(controlsAutoHide(PlayerFocus.Popover(AUDIO, 0)))
    }

    @Test fun resumingHidesTheControls() {
        assertTrue(hideControlsAfter(PlayerKeyEffect.TogglePlay, wasPlaying = false))
        assertTrue(hideControlsAfter(PlayerKeyEffect.SetPlaying(true), wasPlaying = false))
        assertFalse(hideControlsAfter(PlayerKeyEffect.TogglePlay, wasPlaying = true))
        assertFalse(hideControlsAfter(PlayerKeyEffect.Seek(back = true), wasPlaying = false))
    }

    @Test fun leftRightMoveBetweenButtons() {
        assertEquals(PlayerFocus.Button(AUDIO) to PlayerKeyEffect.None, press(PlayerFocus.Button(SUBTITLES), PlayerAction.SEEK_FORWARD))
        assertEquals(PlayerFocus.Button(SUBTITLES) to PlayerKeyEffect.None, press(PlayerFocus.Button(AUDIO), PlayerAction.SEEK_BACK))
        assertEquals(PlayerFocus.Button(AUDIO) to PlayerKeyEffect.None, press(PlayerFocus.Button(AUDIO), PlayerAction.SEEK_FORWARD))
    }

    @Test fun leftRightOnBarSeek() {
        assertEquals(PlayerFocus.Bar to PlayerKeyEffect.Seek(back = true), press(PlayerFocus.Bar, PlayerAction.SEEK_BACK))
        assertEquals(PlayerFocus.Bar to PlayerKeyEffect.Seek(back = false), press(PlayerFocus.Bar, PlayerAction.SEEK_FORWARD))
    }

    @Test fun downFromButtonReturnsToBar() =
        assertEquals(PlayerFocus.Bar to PlayerKeyEffect.None, press(PlayerFocus.Button(AUDIO), PlayerAction.DOWN))

    @Test fun okOnButtonOpensPopoverOnCurrentRow() =
        assertEquals(PlayerFocus.Popover(SUBTITLES, 2) to PlayerKeyEffect.None, press(PlayerFocus.Button(SUBTITLES), PlayerAction.TOGGLE_PLAY))

    @Test fun upDownMoveInPopoverClamped() {
        assertEquals(PlayerFocus.Popover(SUBTITLES, 3), press(PlayerFocus.Popover(SUBTITLES, 2), PlayerAction.DOWN).first)
        assertEquals(PlayerFocus.Popover(SUBTITLES, 3), press(PlayerFocus.Popover(SUBTITLES, 3), PlayerAction.DOWN).first)
        assertEquals(PlayerFocus.Popover(SUBTITLES, 0), press(PlayerFocus.Popover(SUBTITLES, 0), PlayerAction.UP).first)
    }

    @Test fun leftRightCloseThePopover() {
        assertEquals(PlayerFocus.Button(AUDIO) to PlayerKeyEffect.None, press(PlayerFocus.Popover(AUDIO, 1), PlayerAction.SEEK_BACK))
        assertEquals(PlayerFocus.Button(AUDIO) to PlayerKeyEffect.None, press(PlayerFocus.Popover(AUDIO, 1), PlayerAction.SEEK_FORWARD))
    }

    @Test fun okInPopoverPicksAndCloses() =
        assertEquals(PlayerFocus.Button(AUDIO) to PlayerKeyEffect.Pick(AUDIO, 3), press(PlayerFocus.Popover(AUDIO, 3), PlayerAction.TOGGLE_PLAY))

    @Test fun backClosesPopoverFirst() =
        assertEquals(PlayerFocus.Button(SUBTITLES) to PlayerKeyEffect.None, press(PlayerFocus.Popover(SUBTITLES, 1), PlayerAction.EXIT))

    @Test fun backOnButtonReturnsToBar() =
        assertEquals(PlayerFocus.Bar to PlayerKeyEffect.None, press(PlayerFocus.Button(SUBTITLES), PlayerAction.EXIT))

    @Test fun backOnBarHidesOrExits() =
        assertEquals(PlayerFocus.Bar to PlayerKeyEffect.HideOrExit, press(PlayerFocus.Bar, PlayerAction.EXIT))

    @Test fun okOnBarTogglesPlay() =
        assertEquals(PlayerFocus.Bar to PlayerKeyEffect.TogglePlay, press(PlayerFocus.Bar, PlayerAction.TOGGLE_PLAY))

    @Test fun mediaKeysWorkEverywhere() {
        assertEquals(PlayerKeyEffect.SetPlaying(false), press(PlayerFocus.Popover(AUDIO, 0), PlayerAction.PAUSE).second)
        assertEquals(PlayerKeyEffect.SetPlaying(true), press(PlayerFocus.Button(AUDIO), PlayerAction.PLAY).second)
    }

    @Test fun vanishedButtonFallsBackToBar() =
        assertEquals(PlayerFocus.Bar to PlayerKeyEffect.Seek(back = true), press(PlayerFocus.Button(AUDIO), PlayerAction.SEEK_BACK, listOf(SUBTITLES)))

    private val list = listOf(SUBTITLES, AUDIO, PlayerButton.PREVIOUS, PlayerButton.NEXT)
    private val next = PlayerFocus.Button(PlayerButton.NEXT)
    private val previous = PlayerFocus.Button(PlayerButton.PREVIOUS)

    @Test fun downRevealsNextAndUpHidesIt() {
        assertEquals(next to PlayerKeyEffect.None, press(PlayerFocus.Bar, PlayerAction.DOWN, list))
        assertEquals(PlayerFocus.Bar to PlayerKeyEffect.None, press(next, PlayerAction.UP, list))
        assertEquals(next to PlayerKeyEffect.None, press(next, PlayerAction.DOWN, list))
    }

    @Test fun videoButtonsShowOnlyWhileFocused() {
        assertTrue(revealsVideoButtons(next))
        assertTrue(revealsVideoButtons(previous))
        assertFalse(revealsVideoButtons(PlayerFocus.Bar))
        assertFalse(revealsVideoButtons(PlayerFocus.Center))
        assertFalse(revealsVideoButtons(PlayerFocus.Button(AUDIO)))
    }

    @Test fun trackButtonsAreReachedAsBefore() {
        assertEquals(PlayerFocus.Button(SUBTITLES) to PlayerKeyEffect.None, press(PlayerFocus.Bar, PlayerAction.UP, list))
        assertEquals(PlayerFocus.Button(AUDIO) to PlayerKeyEffect.None, press(PlayerFocus.Button(AUDIO), PlayerAction.SEEK_FORWARD, list))
        assertEquals(PlayerFocus.Center to PlayerKeyEffect.None, press(PlayerFocus.Bar, PlayerAction.UP, list.takeLast(2)))
    }

    @Test fun leftAndRightMoveBetweenPreviousAndNext() {
        assertEquals(previous to PlayerKeyEffect.None, press(next, PlayerAction.SEEK_BACK, list))
        assertEquals(previous to PlayerKeyEffect.None, press(previous, PlayerAction.SEEK_BACK, list))
        assertEquals(next to PlayerKeyEffect.None, press(previous, PlayerAction.SEEK_FORWARD, list))
    }

    @Test fun okSkipsAndKeepsTheButtonSelected() {
        assertEquals(next to PlayerKeyEffect.Skip(next = true), press(next, PlayerAction.TOGGLE_PLAY, list))
        assertEquals(previous to PlayerKeyEffect.Skip(next = false), press(previous, PlayerAction.TOGGLE_PLAY, list))
    }

    @Test fun backOnASkipButtonClosesTheControls() =
        assertEquals(PlayerKeyEffect.HideOrExit, press(next, PlayerAction.EXIT, list).second)

    @Test fun leftAndRightStillSeekOnTheBar() =
        assertEquals(PlayerFocus.Bar to PlayerKeyEffect.Seek(back = false), press(PlayerFocus.Bar, PlayerAction.SEEK_FORWARD, list))

    @Test fun mediaKeysSkipOnlyWithAList() {
        assertEquals(PlayerKeyEffect.Skip(next = true), press(PlayerFocus.Bar, PlayerAction.NEXT, list).second)
        assertEquals(PlayerKeyEffect.Skip(next = false), press(PlayerFocus.Bar, PlayerAction.PREVIOUS, list).second)
        assertEquals(PlayerKeyEffect.None, press(PlayerFocus.Bar, PlayerAction.NEXT).second)
    }
}
