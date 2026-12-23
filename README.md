<p align="center">
  <img src="docs/images/hero.png" alt="Faro: an AirPlay-compatible receiver for Android TV" width="100%">
</p>

<p align="center">
  <a href="LICENSE"><img alt="License: GPL-3.0" src="https://img.shields.io/badge/license-GPL--3.0-blue"></a>
  <img alt="Platform: Android TV" src="https://img.shields.io/badge/platform-Android%20TV-3DDC84">
  <img alt="Android 6.0+" src="https://img.shields.io/badge/Android-6.0%2B-informational">
  <a href="https://github.com/brunogonzalezlla/faro/actions/workflows/ci.yml"><img alt="CI" src="https://github.com/brunogonzalezlla/faro/actions/workflows/ci.yml/badge.svg"></a>
</p>

**Faro** turns an Android TV into a receiver for your iPhone. Mirror your screen, send a
video from Safari or an app, or play music on the TV's speakers, all with the AirPlay button
you already use. No account, no ads, no tracking.

It is built for the remote: a calm home screen, a simple player and a short settings panel,
with a few advanced options for when a TV needs them. *Faro* is Spanish for lighthouse.

<p align="center">
  <img src="docs/images/home.png" alt="Home screen: the TV's name and 'Waiting for connection'" width="100%">
</p>
<p align="center">
  <img src="docs/images/settings.png" alt="Settings: name, open when the TV turns on, language, advanced" width="49%">
  <img src="docs/images/advanced.png" alt="Advanced settings: fit to screen, audio sync, volume from the iPhone, mirroring quality, videos while music plays, open when you send something, let another device take over" width="49%">
</p>
<p align="center">
  <img src="docs/images/player.png" alt="Video player, paused: progress bar with the buffered range and the sending app" width="49%">
  <img src="docs/images/music.png" alt="Music: cover art, title, artist, progress and the remote's controls" width="49%">
</p>

## Features

- **Screen mirroring** from Control Center, with sound, in H.264 or H.265.
- **Video**: send a video from Safari or from an app with an AirPlay button. The TV plays it
  itself, so your iPhone stays free and its battery lasts.
- **Keeps playing when you lock your iPhone.** Faro notices the phone has gone to sleep and
  carries on; send the same video again later and the iPhone takes control from where the TV is.
- **Subtitles and audio tracks**: pick them from the player with the remote.
- **Music**: cover art, title, artist and progress, with play, pause and skip from the remote and
  the buttons on screen showing what it does. Back pauses the music and goes home.
- **Music isn't interrupted by videos**: while it plays, the videos your iPhone's apps play
  (adverts that start on their own in a feed, say) stay on the phone instead of taking over the
  TV. Pause the music to send a video; you can turn this off in Settings → Advanced.
- **Made for the remote**: OK plays and pauses, left and right skip 10 seconds (a track, with
  music), Back exits (with music, it pauses and goes home). For apps with a list of videos that
  support it, down opens the previous and next buttons.
- **Volume from the iPhone**: its buttons change the TV's volume, or only what you send; you
  choose in Settings → Advanced. On a separate TV box, the TV's own volume stays the upper limit.
- **Opens on its own** when you send something, even while you are using another app.
- **Optional start when the TV turns on**, so it is always ready.
- **English and Spanish**, following the TV or chosen in Settings.
- **Advanced settings** for the odd TV: fit mirroring to a TV that crops the edges, shift the
  sound to match a soundbar, keep the iPhone off the TV's volume, fall back to H.264, let videos
  in while music plays, and choose whether Faro opens by itself or lets another device take over.

## What you can send

| From your iPhone | Works |
|---|---|
| Screen mirroring (Control Center) | ✅ |
| Videos in Safari | ✅ |
| Apps with an AirPlay button that send a plain video stream | ✅ |
| Music, podcasts and other audio | ✅ |
| Protected content (Netflix, Disney+, Apple TV app…) | ❌ needs Apple's DRM, which no third-party receiver has |
| Sites that only serve the video to a signed-in browser | ❌ the TV fetches the video itself, without your cookies |

## Requirements

- An Android TV or Google TV with Android 6.0 or later (ARM 32/64-bit or x86_64).
- An iPhone, iPad or Mac on the **same network** as the TV.

Faro is developed and tested on a Xiaomi Mi TV (Android 10) with an iPhone. Other TVs
should work, but hardware video decoders vary; Faro falls back to a software decoder when
the TV's own one refuses a stream.

## Install

1. Download the APK from the [latest release](https://github.com/brunogonzalezlla/faro/releases/latest).
2. Install it with [ADB](https://developer.android.com/tools/adb) over the network
   (turn on *Developer options → Network debugging* on the TV first):

   ```sh
   adb connect <tv-ip>:5555
   adb install faro-1.1.0.apk
   ```

   Or copy the APK to a USB stick and open it with a file manager on the TV.
3. Open **Faro** from the TV's apps. Give the TV a name; that's what your iPhone will show.

   <img src="docs/images/first-run.png" alt="First run: choose the TV's name from Living Room, Bedroom, Kitchen, Office or your own" width="70%">

4. On your iPhone, tap the AirPlay button and choose that name.

When Faro asks to *display over other apps*, allow it: that is what lets it come to the
front when you send something while the TV is showing another app. Some TVs (Xiaomi among
them) have no screen for this permission, so Faro can't ask; grant it once over ADB:

```sh
adb shell appops set io.github.brunogonzalezlla.faro SYSTEM_ALERT_WINDOW allow
```

## Known limitations

- **Locking the iPhone while a video plays.** Faro notices that the iPhone went to sleep and
  keeps the video playing on the TV; send it again when the iPhone wakes up and it carries on
  from where the TV is. If you lock the iPhone while Safari is already in the background, the
  video stays paused instead: Faro can't tell that pause from one you made on purpose.
- **YouTube and other apps that stream through the iPhone** are best effort: some videos or
  apps may refuse to play.
- **Local network permission (Android 17 and later).** Faro asks for it on first launch. If you
  deny it, the TV won't show up on your iPhone until you allow it in the TV's
  *Settings → Apps → Faro → Permissions*.

## Engine settings over ADB

Settings → Advanced covers what a TV usually needs. The engine underneath has more knobs
(audio buffering, decoders, resolution, frame rate…), meant for development and
troubleshooting; you can read and change them over ADB. The receiver requires the `DUMP`
permission, so other apps on the TV can't touch it.

```sh
# list every setting and its current value, as JSON
adb shell am broadcast -n io.github.brunogonzalezlla.faro/.SettingsReceiver \
  -a io.github.brunogonzalezlla.faro.LIST_SETTINGS

# change one
adb shell am broadcast -n io.github.brunogonzalezlla.faro/.SettingsReceiver \
  -a io.github.brunogonzalezlla.faro.SET_SETTING --es key server_name --es value "Living Room"
```

The full list, with defaults and valid values, is in [`Prefs.kt`](app/src/main/kotlin/io/github/brunogonzalezlla/faro/Prefs.kt).

## Build from source

You need JDK 21, the Android SDK and NDK `27.0.12077973`, and Git.

```sh
git clone --recurse-submodules https://github.com/brunogonzalezlla/faro.git
cd faro
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
```

The first build compiles OpenSSL, FFmpeg's ALAC decoder and UxPlay from the submodules, so it
takes a while. Before compiling, Gradle applies Faro's patches in
[`app/src/main/cpp/patches/UxPlay`](app/src/main/cpp/patches/UxPlay) to the UxPlay submodule.

| Command | What it does |
|---|---|
| `./gradlew testDebugUnitTest` | Kotlin unit tests |
| `./gradlew lintDebug` | Android lint |
| `scripts/native-test.sh` | host tests for the UxPlay patches and audio buffer |
| `./gradlew assembleDebug -PfaroAbis=armeabi-v7a` | faster build for a single ABI |
| `TV=<tv-ip>:5555 scripts/tv-smoke.sh` | installs on a TV, launches it and checks it advertises itself |
| `scripts/gradle.sh …` | runs Gradle with a toolchain under `~/Android` instead of a system one |

### Release builds

`./gradlew assembleRelease` signs the APK when `local.properties` names a keystore:

```properties
storeFile=/path/to/faro-release.jks
storePassword=…
keyAlias=faro
keyPassword=…
```

Keep the keystore and those passwords out of the repository.

## How it works

```mermaid
flowchart LR
    iPhone["iPhone<br/>(AirPlay sender)"]
    subgraph TV["Android TV"]
        UxPlay["UxPlay<br/>(C, via JNI)<br/>RAOP, mDNS, FairPlay, HLS"]
        Service["AirPlayService<br/>(Kotlin)"]
        Out["MediaCodec · ExoPlayer · Oboe"]
        UI["Compose UI"]
    end
    iPhone -- "mirroring, video URL, audio" --> UxPlay
    UxPlay --> Service
    Service --> Out
    Service --> UI
```

- **Native layer** (`app/src/main/cpp`): [UxPlay](https://github.com/FDH2/UxPlay) speaks the
  AirPlay protocol; a JNI bridge passes video frames, audio and playback requests to Kotlin.
- **Service** (`service/AirPlayService.kt`): a foreground service that owns the session,
  decodes mirroring with MediaCodec, plays URLs with ExoPlayer and outputs audio with Oboe.
- **UI** (`ui/`): Jetpack Compose screens for the home screen, settings, player and music.

## Credits

Faro stands on the work of others:

- [android-airplay-server](https://github.com/jqssun/android-airplay-server) by jqssun: the
  Android receiver Faro is forked from, with its JNI bridge, decoders and service. Faro is a
  modified version of it, forked at v0.0.36.
- [UxPlay](https://github.com/FDH2/UxPlay) by F. Duncan Hauser and contributors: the AirPlay
  protocol implementation, itself based on RPiPlay and shairplay.
- [libplist](https://github.com/libimobiledevice/libplist), [OpenSSL](https://www.openssl.org/),
  [FFmpeg](https://ffmpeg.org/), [Oboe](https://github.com/google/oboe) and
  [Media3 ExoPlayer](https://developer.android.com/media/media3/exoplayer).
- The [Outfit](https://fonts.google.com/specimen/Outfit) typeface in the TV banner.

## License

Faro is free software under the [GNU General Public License v3.0](LICENSE), like the projects
it builds on.

Faro is compatible with AirPlay but is not affiliated with or endorsed by Apple Inc.
AirPlay, iPhone, iPad, Mac and Safari are trademarks of Apple Inc. As UxPlay notes, the
legal status of the FairPlay code it includes is unclear in some jurisdictions.
