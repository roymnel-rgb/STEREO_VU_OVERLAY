# Realistic VUMeterView for Android with OpenGL

![alt text](docs/Screenshot.png "Screen Shot")

# Stereo internal playback capture

Install the playback APK on Android 10 or newer. Open Stereo Playback VU, tap
**Start internal audio**, and accept Android's audio and capture permission prompts.
Play audio in another app and return to the meters. Capture continues while you
switch apps and ends when you tap **Stop capture** or revoke the session in Android.

The app reads stereo PCM from Android's AudioPlaybackCapture API and calculates
the RMS and peak of each channel independently. It uses the PCM only to update
the meters. Android permits capture of eligible media and game audio that the
source app allows to be captured.

To build the source project, use JDK 17 or newer and Android SDK 35, then run
`./gradlew :app:assembleDebug` or open the project in Android Studio.

# Code

* [VUMeterView](app/src/main/java/com/example/vumeter/VUMeterView.java): GLSurfaceView that displays the image on the screen. Not much in it other than interaction with Android View protocol and instantiation of the Renderer.

* [VUMeterRenderer](app/src/main/java/com/example/vumeter/VUMeterRenderer.java): OpenGL renderer. It uses GLES2.0

* [VUMeterModel](app/src/main/java/com/example/vumeter/VUMeterModel.java): The model geometry, the texture, and the shaders are handled here.

* [AudioReceiver](app/src/main/java/com/example/vumeter/AudioReceiver.java) : configures AudioRecord for stereo playback capture and reports per-channel RMS and peak values to the foreground capture service.


# Dependencies

The image of the VU meter is taken from the following in Wikipedia.
It is provided under Creative Commons BY 2.5.

>   https://en.wikipedia.org/wiki/VU_meter#/media/File:VU_Meter.jpg
>   Iainf 05:15, 12 August 2006 (UTC) - Own work CC BY 2.5

# Contact

For technical and commercial inquiries, please contact: Shoichiro Yamanishi

yamanishi72@gmail.com

## Stereo Playback VU 1.3

Needle response follows Stereo VU Meter 1.2 for Linux: 70 ms attack, 155 ms
decay, +5 dB needle gain and a 47 dB dial span. The independent stereo LED
strip follows each channel's raw peak with 0 ms attack, decay and peak hold.
The app reads 20 ms stereo PCM blocks and displays the latest available levels.
