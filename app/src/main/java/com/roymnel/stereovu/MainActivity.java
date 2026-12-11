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
import android.media.MediaPlayer;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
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
    private static final int AMBER = 0xffffcf87;
    private static final int GREEN = 0xffade98b;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private RackQueues queues;
    private StereoDialView dials;
    private RackLedView leds;
    private TextView display;
    private TextView status;
    private Button queueButton;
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
        buildRack();
        if (state == null && !CaptureService.reading.active()) {
            getWindow().getDecorView().post(this::requestCapture);
        }
    }

    private void buildRack() {
        LinearLayout rack = new LinearLayout(this);
        rack.setOrientation(LinearLayout.VERTICAL);
        rack.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xff30302e, 0xff121413}));
        rack.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(dp(10) + insets.getSystemWindowInsetLeft(),
                    dp(4) + insets.getSystemWindowInsetTop(),
                    dp(10) + insets.getSystemWindowInsetRight(),
                    dp(4) + insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        setContentView(rack);

        TextView title = text("STUDIO RACK", 16, AMBER);
        title.setLetterSpacing(0.18f);
        rack.addView(title);
        dials = new StereoDialView(this);
        rack.addView(dials, new LinearLayout.LayoutParams(-1, 0, 1));

        ScrollView controls = new ScrollView(this);
        rack.addView(controls, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        controls.addView(panel);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        panel.addView(row);
        leds = new RackLedView(this);
        row.addView(leds, new LinearLayout.LayoutParams(0, dp(46), 1));
        queueButton = addButton(row, "Queues", this::showQueues);
        addButton(row, "Add files", this::chooseFiles);

        display = text("", 14, GREEN);
        display.setBackgroundColor(0xff080f0a);
        display.setMaxLines(1);
        display.setEllipsize(android.text.TextUtils.TruncateAt.END);
        panel.addView(display, new LinearLayout.LayoutParams(-1, dp(30)));

        LinearLayout transport = new LinearLayout(this);
        panel.addView(transport);
        addButton(transport, "Prev", () -> stepTrack(-1));
        playButton = addButton(transport, "Play", this::togglePlayback);
        addButton(transport, "Next", () -> stepTrack(1));
        subtunes = addButton(transport, "Subtunes", this::showSubtunes);
        capture = addButton(transport, "Meters", this::toggleCapture);
        status = text("", 12, 0xffc2bfb5);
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
        button.setTextColor(AMBER);
        button.setBackgroundTintList(ColorStateList.valueOf(0xff3a3b36));
        button.setOnClickListener(view -> action.run());
        row.addView(button, new LinearLayout.LayoutParams(0, dp(48), 1));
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
        queueButton.setText("Queues (" + queues.all.size() + ")");
        playButton.setText(isPlaying() ? "Pause" : "Play");
        subtunes.setEnabled(nativeDeck != null && nativeDeck.songs > 1);
        CaptureService.Reading reading = CaptureService.reading;
        if (captureActive != reading.active()) dials.invalidate();
        captureActive = reading.active();
        leds.setLevels(reading.left(), reading.right());
        capture.setText(captureActive ? "Meters on" : "Meters off");
        status.setText(playbackError != null ? playbackError : captureNotice != null ? captureNotice
                : queue.name + "  •  " + (captureActive ? "Internal audio" : "Meters off"));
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
        switch (track.format()) {
            case "mp3", "flac", "wav", "ogg", "opus", "m4a", "aac", "sid", "mod", "xm" -> {
                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                if (!queues.current().tracks.contains(track)) queues.current().tracks.add(track);
            }
            default -> playbackError = "Unsupported file: " + name;
        }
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
                .setPositiveButton("New queue", (dialog, which) -> newQueue())
                .setNegativeButton("Close", null).show();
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
        if (nativeDeck != null) nativeDeck.paused = !nativeDeck.paused;
        else if (media != null && prepared) {
            if (media.isPlaying()) media.pause();
            else media.start();
        } else if (media == null) {
            if (queues.current().track() == null) chooseFiles();
            else loadTrack();
        }
        updateScreen();
    }

    private void loadTrack() {
        RackQueues.Queue queue = queues.current();
        RackQueues.Track track = queue.track();
        if (track == null) return;
        playbackError = null;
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
                        prepared = true;
                        if (queue.time > 0 && queue.time < player.getDuration()) {
                            player.setOnSeekCompleteListener(MediaPlayer::start);
                            player.seekTo(queue.time, MediaPlayer.SEEK_CLOSEST);
                        } else player.start();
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
        if (result != RESULT_OK || data == null) return;
        if (request == PICK_FILES) {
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
        super.onDestroy();
    }
}
