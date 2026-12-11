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

strings = main / "res/values/studio_rack_strings.xml"
strings.write_text("""<resources>
    <string name="studio_rack_meters">VU meters</string>
    <string name="studio_rack_back_to_player">Back to player</string>
    <string name="studio_rack_browse_storage">Browse device folders</string>
    <item type="id" name="action_studio_rack_browse_storage"/>
</resources>
""")

player = java / "ui/component/base/AbsPlayerFragment.kt"
replace(player, """            NowPlayingAction.Lyrics -> {
                if (coverFragment?.isAllowedToLoadLyrics == true) {
                    coverFragment?.toggleLyrics()
                } else {
                    if (currentFragment(R.id.fragment_container) is LyricsFragment) {
                        (activity as? MainActivity)?.collapsePanel()
                    } else {
                        goToDestination(requireActivity(), R.id.nav_lyrics)
                    }
                }
                true
            }""", """            NowPlayingAction.Lyrics -> {
                goToDestination(requireActivity(), R.id.nav_lyrics)
                true
            }""")
replace(player, "import com.mardous.booming.ui.screen.lyrics.LyricsFragment\n", "")
replace(player, "        view.setOnClickListener { onQuickActionEvent(action) }",
        "        if (action == NowPlayingAction.Lyrics) {\n"
        "            view.contentDescription = getString(R.string.studio_rack_meters)\n"
        "        }\n"
        "        view.setOnClickListener { onQuickActionEvent(action) }")

now_playing_menu = main / "res/menu/menu_now_playing.xml"
replace(now_playing_menu, '@string/action_show_lyrics"', '@string/studio_rack_meters"')

lyrics = java / "ui/screen/lyrics/LyricsFragment.kt"
original = lyrics.read_text()
view_start = original.index("        return ComposeView")
view_end = original.index("\n    override fun onDestroyView()", view_start)
lyrics.write_text(original[:view_start] + """        return com.mardous.booming.studiorack.RackPanel.create(
            requireContext(), requireActivity().findViewById<View>(R.id.mini_player_container)
        ) {
            findNavController().popBackStack()
        }.also {
            materialSharedAxis(it)
        }
    }
""" + original[view_end:])

folders = java / "ui/screen/library/folders/FoldersListFragment.kt"
replace(folders, "import android.annotation.SuppressLint", """import android.annotation.SuppressLint
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext""")
replace(folders, "    override val titleRes: Int = R.string.folders_label", """    private val openStorageAudio = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val context = requireContext().applicationContext
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
                // Some providers only grant access for the current session.
            }
            viewLifecycleOwner.lifecycleScope.launch {
                val title = withContext(Dispatchers.IO) {
                    runCatching { DocumentFile.fromSingleUri(context, uri)?.name }.getOrNull()
                }
                playerViewModel.playMediaItem(
                    MediaItem.Builder()
                        .setMediaId(uri.toString())
                        .setUri(uri)
                        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
                        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
                        .build()
                )
            }
        }
    }

    override val titleRes: Int = R.string.folders_label""")
replace(folders, "        inflater.inflate(R.menu.menu_folders, menu)",
        """        inflater.inflate(R.menu.menu_folders, menu)
        menu.add(Menu.NONE, R.id.action_studio_rack_browse_storage, Menu.NONE, R.string.studio_rack_browse_storage)
            .setIcon(R.drawable.icon_folder)
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)""")
replace(folders, "    override fun onMenuItemSelected(item: MenuItem): Boolean {",
        """    override fun onMenuItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.action_studio_rack_browse_storage) {
            openStorageAudio.launch(arrayOf("audio/*", "application/ogg"))
            return true
        }""")

# The media-session transport can carry the request URI even if it omits local configuration.
replace(service, "            var resolvedMediaItems: MediaItemsWithStartPosition? = null",
        """            if (controller.packageName == packageName && mediaItems.size == 1) {
                val item = mediaItems.single()
                val uri = item.requestMetadata.mediaUri
                if (item.localConfiguration == null && uri?.scheme == "content") {
                    return@future MediaItemsWithStartPosition(
                        listOf(item.buildUpon().setUri(uri).build()), startIndex, startPositionMs
                    )
                }
            }
            var resolvedMediaItems: MediaItemsWithStartPosition? = null""")

replace(upstream / "app/build.gradle.kts", "applicationId = namespace",
        'applicationId = "com.roymnel.studiorack"')
replace(main / "AndroidManifest.xml", 'android:label="@string/app_name"',
        'android:label="Studio Rack Music"')
