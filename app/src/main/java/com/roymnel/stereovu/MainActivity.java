package com.roymnel.stereovu;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.MediaPlayer;
import android.media.MediaMetadataRetriever;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.provider.DocumentsContract;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int AUDIO_PERMISSION = 1;
    private static final int PROJECTION_CONSENT = 2;
    private static final int PICK_FILES = 3;
    private static final int PICK_FOLDER = 4;
    private static final int AMBER = 0xffffcf87;
    private static final int INK = 0xff222424;
    private static final int SILVER = 0xffdeded9;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private RackQueues queues;
    private RackPlaybackPolicy playbackPolicy;
    private boolean playRequested;
    private StereoDialView dials;
    private RackLedView leds;
    private TextView display;
    private TextView status;
    private Button queueButton;
    private TextView queueReadout;
    private Button playButton;
    private Button subtunes;
    private Button capture;
    private MediaPlayer media;
    private boolean prepared;
    private NativeDeck nativeDeck;
    private boolean captureActive;
    private String playbackError;
    private String captureNotice;
    private int refreshCount;

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            updateScreen();
            if (++refreshCount % 4 == 0 && isPlaying()) queues.save();
            handler.postDelayed(this, 250);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        queues = new RackQueues(this);
        playbackPolicy = new RackPlaybackPolicy(this, new RackPlaybackPolicy.Transport() {
            @Override public void play() { resumePlayback(); }
            @Override public void pause() { pausePlayback(); }
            @Override public void interrupt() { suspendPlayback(); }
            @Override public void previous() { stepTrack(-1); }
            @Override public void next() { stepTrack(1); }
        });
        buildRack();
        if (state == null && !CaptureService.reading.active()) {
            getWindow().getDecorView().post(this::requestCapture);
        }
    }

    private void buildRack() {
        LinearLayout rack = new LinearLayout(this);
        rack.setOrientation(LinearLayout.VERTICAL);
        rack.setBackground(new BrushedFaceplate());
        rack.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(dp(10) + insets.getSystemWindowInsetLeft(),
                    dp(4) + insets.getSystemWindowInsetTop(),
                    dp(10) + insets.getSystemWindowInsetRight(),
                    dp(4) + insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        setContentView(rack);

        TextView title = text("Studio Rack", 22, INK);
        title.setTypeface(Typeface.create("serif", Typeface.BOLD_ITALIC));
        rack.addView(title);

        boolean landscape = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        LinearLayout instruments = new LinearLayout(this);
        instruments.setGravity(Gravity.CENTER_VERTICAL);
        instruments.setOrientation(landscape ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        rack.addView(instruments, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout window = new LinearLayout(this);
        window.setOrientation(LinearLayout.VERTICAL);
        window.setGravity(Gravity.CENTER);
        window.setPadding(dp(10), dp(4), dp(10), dp(4));
        GradientDrawable glass = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xff303331, 0xff121514, 0xff21231f});
        glass.setCornerRadius(dp(3));
        glass.setStroke(dp(2), 0xff262929);
        window.setBackground(glass);

        queueReadout = text("", 12, SILVER);
        queueReadout.setSingleLine();
        queueReadout.setEllipsize(android.text.TextUtils.TruncateAt.END);
        window.addView(queueReadout, new LinearLayout.LayoutParams(-1, -2));
        display = text("", 14, AMBER);
        display.setSingleLine();
        display.setEllipsize(android.text.TextUtils.TruncateAt.END);
        window.addView(display, new LinearLayout.LayoutParams(-1, dp(32)));

        LinearLayout queueActions = new LinearLayout(this);
        window.addView(queueActions, new LinearLayout.LayoutParams(-1, -2));
        queueButton = addButton(queueActions, "Queues", this::showQueues);
        addButton(queueActions, "Add files", this::chooseFiles);

        LinearLayout meterBank = new LinearLayout(this);
        meterBank.setOrientation(LinearLayout.VERTICAL);
        meterBank.setGravity(Gravity.CENTER_HORIZONTAL);
        dials = new StereoDialView(this);
        meterBank.addView(dials, new LinearLayout.LayoutParams(-1, 0, 1));
        leds = new RackLedView(this);
        meterBank.addView(leds, new LinearLayout.LayoutParams(-1, dp(36)));
        dials.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop,
                oldRight, oldBottom) -> {
            int width = StereoDialView.instrumentWidth(right - left, bottom - top);
            if (width > 0 && leds.getLayoutParams().width != width) {
                leds.getLayoutParams().width = width;
                leds.requestLayout();
            }
        });
        if (landscape) {
            LinearLayout.LayoutParams windowSize = new LinearLayout.LayoutParams(0, -1, 2);
            windowSize.setMargins(dp(2), dp(10), dp(8), dp(10));
            instruments.addView(window, windowSize);
            instruments.addView(meterBank, new LinearLayout.LayoutParams(0, -1, 3));
        } else {
            instruments.addView(window, new LinearLayout.LayoutParams(-1, -2));
            instruments.addView(meterBank, new LinearLayout.LayoutParams(-1, 0, 1));
        }

        ScrollView controls = new ScrollView(this);
        rack.addView(controls, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        controls.addView(panel);

        LinearLayout transport = new LinearLayout(this);
        panel.addView(transport);
        addButton(transport, "Prev", () -> stepTrack(-1));
        playButton = addButton(transport, "Play", this::togglePlayback);
        addButton(transport, "Next", () -> stepTrack(1));
        subtunes = addButton(transport, "Subtunes", this::showSubtunes);
        capture = addButton(transport, "Meters", this::toggleCapture);
        status = text("", 12, INK);
        status.setMaxLines(2);
        panel.addView(status);
    }

    private TextView text(String value, int size, int color) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextSize(size);
        label.setGravity(Gravity.CENTER);
        label.setTextColor(color);
        label.setTypeface(Typeface.MONOSPACE);
        return label;
    }

    private Button addButton(LinearLayout row, String title, Runnable action) {
        Button button = new Button(this);
        button.setText(title);
        button.setAllCaps(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(2), 0, dp(2), 0);
        button.setSingleLine();
        button.setTextSize(12);
        button.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},
                new int[]{}}, new int[]{0xff686a6b, INK}));
        GradientDrawable metal = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xfff3f3ee, 0xffc2c3bf, 0xff9d9f9c, 0xff707372});
        metal.setCornerRadius(dp(4));
        metal.setStroke(dp(1), 0xff6d706d);
        button.setBackgroundTintList(null);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44353535), metal, null));
        button.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams key = new LinearLayout.LayoutParams(0, dp(44), 1);
        key.setMargins(dp(2), dp(3), dp(2), dp(3));
        row.addView(button, key);
        return button;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void updateScreen() {
        RackQueues.Queue queue = queues.current();
        RackQueues.Track track = queue.track();
        snapshot();
        String time = timeLabel(queue.time);
        String tune = nativeDeck != null && nativeDeck.songs > 0
                ? "  •  " + nativeDeck.song + "/" + nativeDeck.songs : "";
        display.setText(track == null ? "ADD LOCAL FILES" :
                track.name() + "  •  " + track.format().toUpperCase(Locale.ROOT) + tune + "  " + time);
        queueReadout.setText(queue.name + "  ·  " + (track == null ? "Empty" :
                (queue.index + 1) + "/" + queue.tracks.size() + "  ·  " + time));
        queueButton.setText("Queues (" + queues.all.size() + ")");
        playButton.setText(playRequested ? "Pause" : "Play");
        publishPlayback();
        subtunes.setEnabled(nativeDeck != null && nativeDeck.songs > 1);
        CaptureService.Reading reading = CaptureService.reading;
        if (captureActive != reading.active()) {
            dials.invalidate();
            leds.invalidate();
        }
        captureActive = reading.active();
        capture.setText(captureActive ? "Meters on" : "Meters off");
        status.setText(playbackError != null ? playbackError : captureNotice != null ? captureNotice
                : reading.status());
    }

    private static String timeLabel(int millis) {
        return String.format(Locale.US, "%02d:%02d", millis / 60000, millis / 1000 % 60);
    }

    private void chooseFiles() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(intent, PICK_FILES);
    }

    private void importFile(Uri uri) {
        String name = uri.getLastPathSegment();
        try (Cursor cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0);
        }
        if (name == null) return;
        RackQueues.Track track = new RackQueues.Track(uri, name);
        if (supported(track)) {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (!queues.current().tracks.contains(track)) queues.current().tracks.add(track);
        } else playbackError = "Unsupported file: " + name;
    }

    private static boolean supported(RackQueues.Track track) {
        return switch (track.format()) {
            case "mp3", "flac", "wav", "ogg", "opus", "m4a", "aac", "sid", "mod", "xm" -> true;
            default -> false;
        };
    }

    private void showQueues() {
        snapshot();
        queues.save();
        String[] labels = new String[queues.all.size()];
        for (int index = 0; index < labels.length; index++) {
            RackQueues.Queue queue = queues.all.get(index);
            labels[index] = queue.name + "  ·  " + queue.tracks.size() + " tracks"
                    + (queue.track() == null ? "" : "  ·  " + timeLabel(queue.time));
        }
        new AlertDialog.Builder(this).setTitle("Queues")
                .setSingleChoiceItems(labels, queues.active, (dialog, index) -> {
                    dialog.dismiss();
                    if (index != queues.active) {
                        closePlayer();
                        queues.active = index;
                        queues.save();
                        if (queues.current().track() != null) loadTrack();
                    } else showTracks();
                    updateScreen();
                }).setNeutralButton("Tracks", (dialog, which) -> showTracks())
                .setPositiveButton("New queue", (dialog, which) -> chooseQueueType())
                .setNegativeButton("Close", null).show();
    }

    private void chooseQueueType() {
        String[] choices = {"Named playlist", "From folder", "Group current tracks by album",
                "Group current tracks by artist"};
        new AlertDialog.Builder(this).setTitle("New queue")
                .setItems(choices, (dialog, index) -> {
                    switch (index) {
                        case 0 -> newQueue();
                        case 1 -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK_FOLDER);
                        case 2 -> groupTracks(MediaMetadataRetriever.METADATA_KEY_ALBUM, "Album");
                        case 3 -> groupTracks(MediaMetadataRetriever.METADATA_KEY_ARTIST, "Artist");
                        default -> { }
                    }
                }).show();
    }

    private void groupTracks(int metadataKey, String category) {
        List<RackQueues.Track> tracks = new ArrayList<>(queues.current().tracks);
        if (tracks.isEmpty()) {
            playbackError = "Add files to this queue first.";
            return;
        }
        new Thread(() -> {
            Map<String, List<RackQueues.Track>> groups = new LinkedHashMap<>();
            for (RackQueues.Track track : tracks) {
                try (MediaMetadataRetriever metadata = new MediaMetadataRetriever()) {
                    metadata.setDataSource(this, track.uri());
                    String value = metadata.extractMetadata(metadataKey);
                    if (value != null && !value.trim().isEmpty()) {
                        groups.computeIfAbsent(value, key -> new ArrayList<>()).add(track);
                    }
                } catch (IOException | RuntimeException ignored) {
                    // Tracker and SID files need not contain Android-readable tags.
                }
            }
            handler.post(() -> {
                if (isDestroyed() || isFinishing()) return;
                for (Map.Entry<String, List<RackQueues.Track>> group : groups.entrySet()) {
                    addGroupedQueue(category + " · " + group.getKey(), group.getValue());
                }
                queues.save();
                playbackError = groups.isEmpty() ? "No " + category.toLowerCase(Locale.ROOT)
                        + " tags found in this queue." : null;
                if (!groups.isEmpty()) showQueues();
            });
        }, "Studio Rack tag reader").start();
    }

    private int addGroupedQueue(String title, List<RackQueues.Track> tracks) {
        for (int i = 0; i < queues.all.size(); i++) {
            RackQueues.Queue existing = queues.all.get(i);
            if (existing.name.equals(title)) {
                for (RackQueues.Track track : tracks) {
                    if (!existing.tracks.contains(track)) existing.tracks.add(track);
                }
                return i;
            }
        }
        RackQueues.Queue queue = new RackQueues.Queue(title);
        queue.tracks.addAll(tracks);
        queues.all.add(queue);
        return queues.all.size() - 1;
    }

    private void importFolder(Uri tree) {
        List<RackQueues.Track> tracks = new ArrayList<>();
        String id = DocumentsContract.getTreeDocumentId(tree);
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id);
        String[] columns = {DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE};
        try {
            getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try (Cursor cursor = getContentResolver().query(children, columns, null, null, null)) {
                while (cursor != null && cursor.moveToNext()) {
                    if (DocumentsContract.Document.MIME_TYPE_DIR.equals(cursor.getString(2))) continue;
                    RackQueues.Track track = new RackQueues.Track(
                            DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0)),
                            cursor.getString(1));
                    if (supported(track)) tracks.add(track);
                }
            }
        } catch (RuntimeException exception) {
            playbackError = "Could not open the selected folder.";
            return;
        }
        if (tracks.isEmpty()) {
            playbackError = "No supported files found in the selected folder.";
            return;
        }
        tracks.sort((first, second) -> first.name().compareToIgnoreCase(second.name()));
        String title = id.substring(Math.max(id.lastIndexOf('/'), id.lastIndexOf(':')) + 1);
        closePlayer();
        queues.active = addGroupedQueue("Folder · " + (title.trim().isEmpty() ? "Local files" : title), tracks);
        loadTrack();
    }

    private void newQueue() {
        EditText name = new EditText(this);
        name.setSingleLine();
        name.setHint("Queue name");
        new AlertDialog.Builder(this).setTitle("New queue").setView(name)
                .setPositiveButton("Create", (dialog, which) -> {
                    String title = name.getText().toString().trim();
                    if (title.isEmpty()) return;
                    closePlayer();
                    queues.all.add(new RackQueues.Queue(title));
                    queues.active = queues.all.size() - 1;
                    queues.save();
                    chooseFiles();
                }).setNegativeButton("Cancel", null).show();
    }

    private void showTracks() {
        RackQueues.Queue queue = queues.current();
        if (queue.tracks.isEmpty()) {
            chooseFiles();
            return;
        }
        String[] titles = queue.tracks.stream().map(RackQueues.Track::name).toArray(String[]::new);
        new AlertDialog.Builder(this).setTitle(queue.name)
                .setSingleChoiceItems(titles, queue.index, (dialog, which) -> {
                    dialog.dismiss();
                    if (which != queue.index) {
                        closePlayer();
                        queue.select(which);
                        loadTrack();
                    } else if (media == null && nativeDeck == null) loadTrack();
                }).setNegativeButton("Close", null).show();
    }

    private void showSubtunes() {
        if (nativeDeck == null || nativeDeck.songs < 2) return;
        String[] tunes = new String[nativeDeck.songs];
        for (int i = 0; i < tunes.length; i++) tunes[i] = "Subtune " + (i + 1);
        new AlertDialog.Builder(this).setTitle("SID subtunes")
                .setSingleChoiceItems(tunes, nativeDeck.song - 1, (dialog, item) -> {
                    dialog.dismiss();
                    closePlayer();
                    queues.current().time = 0;
                    queues.current().subtune = item + 1;
                    loadTrack();
                }).setNegativeButton("Close", null).show();
    }

    private void stepTrack(int delta) {
        RackQueues.Queue queue = queues.current();
        int index = queue.index + delta;
        if (index < 0 || index >= queue.tracks.size()) return;
        closePlayer();
        queue.select(index);
        loadTrack();
    }

    private void advance() {
        RackQueues.Queue queue = queues.current();
        closePlayer();
        if (queue.index + 1 < queue.tracks.size()) {
            queue.select(queue.index + 1);
            loadTrack();
        } else {
            queue.time = 0;
            queues.save();
        }
    }

    private void togglePlayback() {
        if (playRequested) pausePlayback();
        else if (queues.current().track() == null) chooseFiles();
        else resumePlayback();
        updateScreen();
    }

    private boolean requestPlayback() {
        if (!playbackPolicy.acquire()) {
            playbackError = "Audio is busy. Try Play again.";
            return false;
        }
        playbackError = null;
        playRequested = true;
        return true;
    }

    private void resumePlayback() {
        if (playRequested || queues.current().track() == null) return;
        if (media == null && nativeDeck == null) {
            loadTrack();
        } else if (requestPlayback()) {
            if (nativeDeck != null) nativeDeck.paused = false;
            if (media != null && prepared) media.start();
        }
        publishPlayback();
    }

    private void suspendPlayback() {
        playRequested = false;
        if (nativeDeck != null) nativeDeck.paused = true;
        if (media != null && prepared && media.isPlaying()) media.pause();
        snapshot();
        queues.save();
        publishPlayback();
    }

    private void pausePlayback() {
        suspendPlayback();
        playbackPolicy.abandon();
    }

    private void publishPlayback() {
        RackQueues.Queue queue = queues.current();
        RackQueues.Track track = queue.track();
        playbackPolicy.publish(track == null ? null : track.name(), isPlaying(), queue.time,
                queue.index > 0, queue.index + 1 < queue.tracks.size());
    }

    private void startPrepared(MediaPlayer player) {
        if (player != media) return;
        prepared = true;
        if (playRequested) player.start();
        publishPlayback();
    }

    private void loadTrack() {
        RackQueues.Queue queue = queues.current();
        RackQueues.Track track = queue.track();
        if (track == null || !requestPlayback()) return;
        queues.save();
        switch (track.format()) {
            case "sid", "mod", "xm" -> nativeDeck = new NativeDeck(this, track.uri(), track.format(),
                    queue.subtune, queue.time, error -> {
                        if (error == null) advance();
                        else playbackFailed(error);
                    });
            default -> {
                media = new MediaPlayer();
                media.setAudioAttributes(NativeDeck.studioAudio());
                try {
                    media.setDataSource(this, track.uri());
                    media.setOnPreparedListener(player -> {
                        if (player != media) return;
                        if (queue.time > 0 && queue.time < player.getDuration()) {
                            player.setOnSeekCompleteListener(this::startPrepared);
                            player.seekTo(queue.time, MediaPlayer.SEEK_CLOSEST);
                        } else startPrepared(player);
                    });
                    media.setOnCompletionListener(player -> advance());
                    media.setOnErrorListener((player, what, extra) -> {
                        playbackFailed("Android could not decode " + track.name() + ".");
                        return true;
                    });
                    media.prepareAsync();
                } catch (IOException | RuntimeException exception) {
                    playbackFailed("Could not open " + track.name() + ".");
                }
            }
        }
    }

    private void playbackFailed(String message) {
        closePlayer();
        playbackError = message;
    }

    private boolean isPlaying() {
        return nativeDeck != null && !nativeDeck.paused || media != null && prepared && media.isPlaying();
    }

    private void snapshot() {
        RackQueues.Queue queue = queues.current();
        if (nativeDeck != null) {
            queue.time = nativeDeck.position;
            queue.subtune = nativeDeck.song;
        } else if (media != null && prepared) {
            queue.time = media.getCurrentPosition();
        }
    }

    private void closePlayer() {
        snapshot();
        playRequested = false;
        playbackPolicy.abandon();
        if (nativeDeck != null) {
            nativeDeck.closed = true;
            nativeDeck = null;
        }
        if (media != null) {
            media.release();
            media = null;
            prepared = false;
        }
        queues.save();
    }

    private void toggleCapture() {
        if (CaptureService.reading.active()) stopService(new Intent(this, CaptureService.class));
        else requestCapture();
    }

    private void requestCapture() {
        captureNotice = null;
        if (CaptureService.reading.active()) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, AUDIO_PERMISSION);
            return;
        }
        MediaProjectionManager manager = getSystemService(MediaProjectionManager.class);
        Intent consent = Build.VERSION.SDK_INT >= 34
                ? manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                : manager.createScreenCaptureIntent();
        startActivityForResult(consent, PROJECTION_CONSENT);
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (request == AUDIO_PERMISSION && grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) {
            requestCapture();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) {
            if (request == PROJECTION_CONSENT) captureNotice = "Meters are off. Tap Meters to enable.";
            return;
        }
        if (request == PICK_FOLDER && data.getData() != null) {
            importFolder(data.getData());
        } else if (request == PICK_FILES) {
            playbackError = null;
            try {
                if (data.getClipData() != null) {
                    for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                        importFile(data.getClipData().getItemAt(i).getUri());
                    }
                } else if (data.getData() != null) importFile(data.getData());
            } catch (RuntimeException exception) {
                playbackError = "Could not keep access to a selected file.";
            }
            queues.save();
            if (media == null && nativeDeck == null && queues.current().track() != null) loadTrack();
        } else if (request == PROJECTION_CONSENT) {
            int musicolet = -1;
            try {
                musicolet = getPackageManager().getApplicationInfo("in.krosbits.musicolet", 0).uid;
            } catch (PackageManager.NameNotFoundException ignored) {
                // The built-in deck can play and meter files without Musicolet installed.
            }
            startForegroundService(new Intent(this, CaptureService.class)
                    .putExtra("consent", data).putExtra("uid", getApplicationInfo().uid)
                    .putExtra("musicolet", musicolet));
        }
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        buildRack();
        updateScreen();
    }

    @Override protected void onResume() {
        super.onResume();
        handler.post(refresh);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(refresh);
        snapshot();
        queues.save();
        super.onPause();
    }

    @Override protected void onDestroy() {
        closePlayer();
        playbackPolicy.release();
        super.onDestroy();
    }
}
