from pathlib import Path
import shutil
import sys

upstream = Path(sys.argv[1])
overlay = Path(__file__).resolve().parent
main = upstream / "app/src/main"
java = main / "java/com/mardous/booming"


def replace(path, old, new):
    text = path.read_text()
    if text.count(old) != 1:
        raise ValueError(f"{path}: expected one occurrence of {old!r}")
    path.write_text(text.replace(old, new))


shutil.copytree(overlay / "src", main / "java", dirs_exist_ok=True)
shutil.copytree(overlay / "test", upstream / "app/src/test/java", dirs_exist_ok=True)

renderer = java / "playback/renderer/BoomingMusicRenderersFactory.kt"
replace(renderer, "import androidx.media3.exoplayer.audio.DefaultAudioSink",
        "import androidx.media3.exoplayer.audio.DefaultAudioSink\n"
        "import androidx.media3.exoplayer.audio.TeeAudioProcessor\n"
        "import com.mardous.booming.playback.processor.StudioMeterSink")
replace(renderer, "arrayOf(balanceProcessor, replayGainProcessor)",
        "arrayOf(balanceProcessor, replayGainProcessor, TeeAudioProcessor(StudioMeterSink()))")
# The sink's direct float path skips custom PCM processors.
replace(renderer, ".setEnableFloatOutput(enableFloatOutput)", ".setEnableFloatOutput(false)")

service = java / "playback/PlaybackService.kt"
replace(service, "override fun onIsPlayingChanged(isPlaying: Boolean) {",
        "override fun onIsPlayingChanged(isPlaying: Boolean) {\n"
        "        com.mardous.booming.studiorack.RackSignal.setPlaying(isPlaying)")
replace(service, "if (audioOffloadingEnabled)\n"
        "                                    AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED\n"
        "                                else AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED",
        "AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED")

replace(service, "override fun onPlayerError(error: PlaybackException) {",
        "override fun onPlayerError(error: PlaybackException) {\n"
        '        android.util.Log.e("StudioRackPlayback", error.errorCodeName, error)')

menu = main / "res/menu/menu_now_playing.xml"
text = menu.read_text()
entry = """    <item android:id="@+id/action_studio_rack_meters"
        android:title="@string/studio_rack_meters"
        app:showAsAction="never"/>
"""
end = text.rindex("</menu>")
menu.write_text(text[:end] + entry + text[end:])
strings = main / "res/values/studio_rack_strings.xml"
strings.write_text('<resources><string name="studio_rack_meters">Studio Rack meters</string></resources>\n')

player = java / "ui/component/base/AbsPlayerFragment.kt"
replace(player, "return when (menuItem.itemId) {\n            R.id.action_playing_queue",
        "return when (menuItem.itemId) {\n"
        "            R.id.action_studio_rack_meters -> {\n"
        "                com.mardous.booming.studiorack.RackDialog.show(requireContext())\n"
        "                true\n"
        "            }\n\n"
        "            R.id.action_playing_queue")

replace(upstream / "app/build.gradle.kts", "applicationId = namespace",
        'applicationId = "com.roymnel.studiorack"')
replace(main / "AndroidManifest.xml", 'android:label="@string/app_name"',
        'android:label="Studio Rack Music"')
