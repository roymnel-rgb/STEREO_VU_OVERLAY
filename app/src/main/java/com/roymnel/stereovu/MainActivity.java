package com.roymnel.stereovu;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int AUDIO_PERMISSION = 1;
    private static final int PROJECTION_CONSENT = 2;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView status;
    private TextView levels;
    private ProgressBar left;
    private ProgressBar right;
    private Button start;
    private int musicoletUid;
    private String notice;

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            CaptureService.Reading reading = CaptureService.reading;
            status.setText(notice == null ? reading.status() : notice);
            levels.setText(String.format(Locale.US, "Left %.1f dBFS    Right %.1f dBFS",
                    reading.left(), reading.right()));
            left.setProgress((int) Math.max(0, reading.left() + 60));
            right.setProgress((int) Math.max(0, reading.right() + 60));
            start.setEnabled(!reading.active());
            handler.postDelayed(this, 100);
        }
    };

    @Override
    protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (32 * getResources().getDisplayMetrics().density);
        content.setPadding(padding, padding * 2, padding, padding);
        setContentView(content);
        status = new TextView(this);
        status.setTextSize(18);
        content.addView(status);
        levels = new TextView(this);
        content.addView(levels);
        left = addMeter(content);
        right = addMeter(content);
        start = new Button(this);
        start.setText("Start Musicolet capture");
        start.setOnClickListener(view -> startCapture());
        content.addView(start);
        Button stop = new Button(this);
        stop.setText("Stop capture");
        stop.setOnClickListener(view -> {
            notice = null;
            stopService(new Intent(this, CaptureService.class));
        });
        content.addView(stop);
    }

    private ProgressBar addMeter(LinearLayout content) {
        ProgressBar meter = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        meter.setMax(60);
        content.addView(meter);
        return meter;
    }

    private void startCapture() {
        try {
            musicoletUid = getPackageManager().getApplicationInfo("in.krosbits.musicolet", 0).uid;
        } catch (PackageManager.NameNotFoundException exception) {
            notice = "Install Musicolet in the same Android profile to run this test.";
            return;
        }
        notice = null;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, AUDIO_PERMISSION);
            return;
        }
        MediaProjectionManager manager = getSystemService(MediaProjectionManager.class);
        startActivityForResult(manager.createScreenCaptureIntent(), PROJECTION_CONSENT);
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (request == AUDIO_PERMISSION) {
            if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) startCapture();
            else notice = "Android requires audio permission for playback capture.";
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PROJECTION_CONSENT) return;
        if (result != RESULT_OK || data == null) {
            notice = "Playback capture was canceled.";
            return;
        }
        if (musicoletUid == 0) {
            notice = "Tap Start again to select Musicolet.";
            return;
        }
        startForegroundService(new Intent(this, CaptureService.class)
                .putExtra("consent", data).putExtra("uid", musicoletUid));
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(refresh);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresh);
        super.onPause();
    }
}
