# STEREO_VU_OVERLAY

A floating stereo VU meter that listens to **what the device itself is playing**
(speakers, wired, Bluetooth) and draws it as a physically-styled panel. A chrome
bat toggle on the panel flips each meter between

* **Analogue**: backlit-paper VU face, real 300 ms ballistics (2nd-order, ~1.5 % overshoot, pin-stop bounce)
* **LED**: 28-segment analogue-style LED arc (quasi-peak, peak hold, clip lamp)

One portable C core and one GLSL scene are shared by both ports.

```
shared/    vu_core (DSP) + vu_render (GL renderer) + shaders   -> both platforms
linux/     GTK4 app, PulseAudio/PipeWire capture
android/   Kotlin app + JNI, AudioPlaybackCapture, overlay window
tools/     glyph table generator      tests/  DSP test + headless renderer
```

## Realism / GPU tiers
`AUTO` picks from the GL renderer, texture limits and RAM; override with `--quality` (Linux) or `VU_QUALITY`.

| tier | what you get |
|------|--------------|
| lite  | single pass, procedural scene |
| high  | static layers baked to 2x mip-mapped RGBA16F textures, 4x sub-pixel sampling for needle/LEDs |
| ultra | high + 1.5-2x supersampled HDR scene, emissive MRT, two-scale gaussian bloom |

0 VU = -18 dBFS RMS by default (`--ref`, or Android prefs).

## Linux
Needs GTK4, libepoxy, libpulse (PipeWire's pulse server works).
```
sudo apt install build-essential cmake ninja-build libgtk-4-dev libepoxy-dev libpulse-dev
cmake -S . -B build -G Ninja -DCMAKE_BUILD_TYPE=Release && cmake --build build
./build/linux/stereo-vu-overlay            # options: --led --quality=ultra --width=900 --sink=NAME --ref=-18
./build/linux/vu-probe --seconds=5          # headless level printer
```
It records `<default-sink>.monitor` and follows default-sink changes, so connecting a Bluetooth
speaker/headset and making it the output moves the meter with it.
Click the toggle (or T / Space / double-click) to flip modes; drag to move; scroll to resize; right-click for the menu.

Always-on-top needs X11, so the app uses XWayland by default (`--wayland` for native; Wayland cannot keep it on top).

## Android (10+)
Open `android/` in Android Studio (or `gradle assembleDebug` with the Gradle wrapper), install, press **Start meter**
and grant: *Display over other apps*, *Record audio*, and the screen-capture prompt (this is how Android
exposes playback capture; no video is recorded). Drag = move, pinch = resize, tap the toggle or double-tap = flip,
tilting the phone moves the glass reflections. Notification buttons flip modes or stop.
Capture happens before output routing, so Bluetooth outputs are metered. Apps that opt out of playback capture
(some DRM/streaming apps) cannot be metered.

## Status
Verified here: DSP unit tests, headless renders on GLES 3.2 and GL 4.5 (lite/high/ultra), live PulseAudio
capture incl. default-sink switching, GTK app under Xvfb including the toggle.
**Not verified**: Android build and run (SDK/Gradle hosts were unreachable from the build box, so only the JNI glue
was syntax-checked); real-GPU speed (tested on software rendering); window transparency under a real compositor.
