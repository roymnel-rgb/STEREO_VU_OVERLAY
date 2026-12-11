# Studio Rack

An Android 10+ offline deck for local files and an internal-audio visualizer for Musicolet.

- Use **Add files** to pick MP3, FLAC, WAV, Ogg, Opus, M4A, AAC, SID, MOD or XM files. Standard audio formats use Android's decoders. SID uses libsidplayfp and reSIDfp. MOD/XM use libxmp.
- **Queues** creates and switches named queues. Each remembers its track, playback position and SID subtune. **Tracks** opens the active queue's list. Use **New queue** to make a named playlist, import one folder, or group the current queue’s tagged tracks by album or artist. File and folder selection use Android’s picker.
- Select **Subtunes** during multi-song SID playback. SID files usually need song-length metadata for automatic advance, so the deck leaves them playing until you skip or switch tracks. ROM-dependent RSID files can require proprietary C64 ROM data that is not bundled.
- Opening the app requests permission to start internal audio metering. Android approves each new projection session. On Android 14+ the app requests the default display configuration. It measures Studio Rack and Musicolet audio, creates no video stream and never opens the microphone. Pause one player before starting the other if you want to meter only one.
- GitHub Actions builds the debug APK for arm64 and x86-64. For a Linux build use JDK 17, Gradle 8.9, Android SDK 35, NDK 28.2.13676358, CMake, autoconf-archive, libtool and xa65. Run `bash tools/build-decoders.sh` with `ANDROID_NDK_HOME` set, then `gradle :app:assembleDebug`.

## Decoder sources and license

This build is provided under GPL-2.0-or-later. The corresponding decoder sources can be retrieved with the pinned upstream tags in the build script.

- [libsidplayfp v2.15.0](https://github.com/libsidplayfp/libsidplayfp/tree/v2.15.0), including its pinned submodules.
- [libxmp 4.6.3](https://github.com/libxmp/libxmp/tree/libxmp-4.6.3).
- [Reference VU behavior](https://github.com/michael-hatz/VU-Meter/blob/main/app/src/main/java/net/schmalenstroer/vumeter/viz/AnalogVu.kt).

The brushed-silver deck uses blue-lit analog RMS meters and a separate stereo peak display. The LEDs show the latest capture block on each display frame with no smoothing or peak hold.

Studio Rack 0.6 places the stereo peak strip directly beneath the instrument bank. Its playback policy follows [BoomingMusic’s playback service](https://github.com/mardous/BoomingMusic/blob/master/app/src/main/java/com/mardous/booming/playback/PlaybackService.kt) for audio focus, routing changes, and media-session transport integration. Studio Rack implements the policy with Android platform APIs so Android formats, SID, MOD and XM use the same controls.
