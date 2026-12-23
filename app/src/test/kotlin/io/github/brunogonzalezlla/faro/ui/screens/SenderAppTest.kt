package io.github.brunogonzalezlla.faro.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SenderAppTest {
    @Test fun youtube() = assertEquals("YouTube", senderAppLabel("com.google.ios.youtube"))
    @Test fun safari() = assertEquals("Safari", senderAppLabel("com.apple.mobilesafari"))
    @Test fun x() = assertEquals("X", senderAppLabel("com.atebits.Tweetie2"))
    @Test fun unknownAppHasNoLabel() = assertNull(senderAppLabel("com.example.someapp"))
    @Test fun missingBundleHasNoLabel() = assertNull(senderAppLabel(null))
    @Test fun blankBundleHasNoLabel() = assertNull(senderAppLabel(""))
    @Test fun onlyAPlayerHasAVideoList() {
        assertEquals(true, senderHasVideoList("com.aplayer.private"))
        assertEquals(false, senderHasVideoList("com.apple.mobileslideshow"))
        assertEquals(false, senderHasVideoList(""))
    }
}
