package io.github.brunogonzalezlla.faro.service

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoTitleTest {
    @Test fun `the title its app sent comes first`() =
        assertEquals("Holiday", videoTitle(sent = "Holiday", stream = "encoded", track = "Song", trackBefore = ""))

    @Test fun `then the stream's own`() =
        assertEquals("Trailer", videoTitle(sent = "", stream = "Trailer", track = "Song", trackBefore = "Song"))

    @Test fun `music from before the video never names it`() =
        assertEquals("", videoTitle(sent = "", stream = "", track = "Song", trackBefore = "Song"))

    @Test fun `a title that came with the video's sound does`() =
        assertEquals("Clip", videoTitle(sent = "", stream = "", track = "Clip", trackBefore = "Song"))
}
