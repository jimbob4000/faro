package io.github.brunogonzalezlla.faro.ui.screens

// The iPhone's /play carries the sending app's bundle id but never the video's title,
// so the player names the app instead ("From YouTube"). Unknown apps fall back to "From iPhone".
private const val APLAYER = "com.aplayer.private"

private val KNOWN_SENDER_APPS = mapOf(
    "com.apple.mobilesafari" to "Safari",
    "com.google.ios.youtube" to "YouTube",
    "com.atebits.Tweetie2" to "X",
    "com.burbn.instagram" to "Instagram",
    "com.zhiliaoapp.musically" to "TikTok",
    "tv.twitch" to "Twitch",
    "com.vimeo" to "Vimeo",
    "com.google.chrome.ios" to "Chrome",
    "org.mozilla.ios.Firefox" to "Firefox",
    "com.reddit.Reddit" to "Reddit",
    "com.apple.tv" to "Apple TV",
    APLAYER to "APlayer",
)

/** Whether the app has a list of videos, and changes the video when asked to over DACP. Others ignore it. */
fun senderHasVideoList(bundleId: String?): Boolean = bundleId == APLAYER

/** Display name of the app that sent the video, or null when it is unknown. */
fun senderAppLabel(bundleId: String?): String? = bundleId?.let { KNOWN_SENDER_APPS[it] }
