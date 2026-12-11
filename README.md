# STEREO_VU_OVERLAY

Stereo VU Probe is the first Android build for the Musicolet overlay. It measures internal left/right playback from Musicolet on Android 10 or newer. Samples stay in memory, and the app never opens the microphone or records the screen.

## Install and test

1. Open GitHub Actions, select a successful **Debug APK** run for this branch, and download **stereo-vu-probe**. Unzip and install **app-debug.apk**. A local build uses JDK 17, Gradle 8.9 and Android SDK 35. Run `gradle :app:assembleDebug` in the repo root.
2. Play a local MP3 in Musicolet. A known left/right stereo test track helps verify channel separation.
3. Open **Stereo VU**, tap **Start capture**, and approve Android's prompts. If Android offers an app or screen choice, select the entire screen. The app uses the capture grant for audio only.
4. Check for moving left/right needles. Pause Musicolet using its media controls and check that both needles return to rest. With Musicolet paused, play something in another app and check that the needles stay idle. The capture session continues while you switch apps. Android split screen is useful if available.
5. Tap **Stop capture** in the app or its notification.

Silence can mean playback is paused, Musicolet is in a different Android profile, or the source does not permit third-party capture. The session message latches once any nonzero sample is detected. The analog dials are calibrated to 0 VU at −18 dBFS. The readout shows live RMS levels in dBFS.

## Analog behavior

The scale and spring settings follow the RMS VU meter in [michael-hatz/VU-Meter](https://github.com/michael-hatz/VU-Meter). This app applies those settings to two independent stereo PCM channels. It uses a fixed −18 dBFS reference and solves the damped motion for the time elapsed between frames.
