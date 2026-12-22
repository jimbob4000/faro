package io.github.brunogonzalezlla.faro.audio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackCoverTest {
    private val song = TrackInfo(title = "Song", artist = "Band", album = "Record")

    @Test fun theSameTrackSentAgainKeepsItsCover() =
        assertTrue(song.copy(durationMs = 1000).mayShareCoverWith(song))

    @Test fun anotherTrackOfTheAlbumKeepsTheCover() =
        assertTrue(song.copy(title = "Next song").mayShareCoverWith(song))

    @Test fun aTrackOfAnotherAlbumDoesNot() =
        assertFalse(TrackInfo("Other", "Band", "Other record").mayShareCoverWith(song))

    @Test fun aSameNamedAlbumOfAnotherArtistDoesNot() =
        assertFalse(TrackInfo("Other", "Someone", "Record").mayShareCoverWith(song))

    @Test fun aWebVideoWithoutAnAlbumDoesNot() =
        assertFalse(TrackInfo(title = "Video", artist = "Channel").mayShareCoverWith(song))

    @Test fun twoVideosWithoutAnAlbumDoNotShareOne() =
        assertFalse(TrackInfo("Second", "Channel").mayShareCoverWith(TrackInfo("First", "Channel")))
}
