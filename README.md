# Studio Rack Music

A modified build of [BoomingMusic](https://github.com/mardous/BoomingMusic), pinned to commit `9d7ba64df20faadcf41e7e7b7cdc3d7da74cd6a7`. In Now Playing, tap the button beside the heart to open the full-screen VU meters. The analog needles sit above the full-width stereo LED strip. The meter processor reads decoded PCM inside the playback service and leaves the PCM bytes unchanged. This edition does not use Android MediaProjection or microphone capture.

This branch builds a separate Android app from the original Studio Rack prototype. Its playback formats are those of upstream BoomingMusic. The native SID and tracker decoders from the prototype are not part of this build. Audio offload and direct float output are disabled so the meter processor can see PCM.

## Source and license

BoomingMusic source, assets and copyright notices belong to their respective authors and are distributed in this modified build under GPL-3.0-or-later where covered by the upstream GPL. The Studio Rack meter additions in this branch are provided under GPL-3.0-or-later. See [COPYING](COPYING) and the original upstream notices. The workflow publishes the patched source tree alongside the APK.

To reproduce the source tree, check out the pinned upstream revision and run `python3 booming-fork/apply.py /path/to/BoomingMusic`. The workflow then runs `bash gradlew :app:assembleFdroidDebug` in that tree.

Use **Folders → Browse device folders** to open audio files from Android’s picker, including supported storage providers and folders outside the indexed library. Android controls which locations are visible.

PCM observation uses Media3’s read-only tee. Meter failures are isolated from playback and detailed playback exceptions are logged under `StudioRackPlayback`.
