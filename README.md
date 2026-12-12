# Stereo Playback VU

This branch builds the Android **Stereo Playback VU** app (package `com.example.vumeter.playback`). The original source is [ShoYamanishi/AndroidVUMeter](https://github.com/ShoYamanishi/AndroidVUMeter/tree/c97d3c6fe6d6f08e766f2014cc8929e888baaa86). GitHub Actions applies the internal-playback and meter changes in `playback-android/` to that pinned revision. The workflow publishes the APK and complete corresponding source.

Version 1.3 matches the Linux meter settings: 70 ms needle attack, 155 ms decay, +5 dB needle gain, 47 dB dial span and zero LED attack, decay or hold.
