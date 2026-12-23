package io.github.brunogonzalezlla.faro.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DirectDacpAddressTest {
    @Test fun readsTheAddress() = assertEquals("10.0.0.7" to 58967, directDacpAddress("1A2B3C4D5E6F7A8B@10.0.0.7:58967"))
    @Test fun plainIdsAreLookedUp() = assertNull(directDacpAddress("1A2B3C4D5E6F7A8B"))
    @Test fun ignoresAnythingElse() {
        assertNull(directDacpAddress("1A2B@10.0.0.300:80"))
        assertNull(directDacpAddress("1A2B@10.0.0.7:70000"))
        assertNull(directDacpAddress("1A2B@example.com:80"))
        assertNull(directDacpAddress("1A2B@10.0.0.7:80/path"))
        assertNull(directDacpAddress(""))
    }
}
