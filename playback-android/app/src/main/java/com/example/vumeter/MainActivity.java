package com.example.vumeter;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {
    private static final int RECORD_AUDIO_REQUEST = 123;
    private static final int CAPTURE_REQUEST = 124;

    private VUMeterView leftMeter;
    private VUMeterView rightMeter;
    private StereoLedView leds;
    private TextView status;
    private Button captureButton;
    private int idleStatus = R.string.capture_idle;
    private final Runnable refreshMeters = new Runnable() {
        @Override
        public void run() {
            long levels = PlaybackCaptureService.levels;
            int leftPeak = (int) ((levels >>> 32) & 0xffff);
            int rightPeak = (int) (levels & 0xffff);
            leftMeter.setLevels((int) (levels >>> 48), leftPeak);
            rightMeter.setLevels((int) ((levels >>> 16) & 0xffff), rightPeak);
            leds.setPeaks(leftPeak, rightPeak);
            refreshControls();
            leds.postOnAnimation(this);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        leftMeter = findViewById(R.id.left_meter);
        rightMeter = findViewById(R.id.right_meter);
        leds = findViewById(R.id.led_meter);
        status = findViewById(R.id.capture_status);
        captureButton = findViewById(R.id.capture_button);
        captureButton.setOnClickListener(view -> toggleCapture());

        if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) {
            LinearLayout meters = findViewById(R.id.meters);
            meters.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < meters.getChildCount(); i++) {
                meters.getChildAt(i).setLayoutParams(new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.MATCH_PARENT, 1));
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        leftMeter.onResume();
        rightMeter.onResume();
        leds.postOnAnimation(refreshMeters);
    }

    @Override
    protected void onPause() {
        leds.removeCallbacks(refreshMeters);
        leftMeter.onPause();
        rightMeter.onPause();
        super.onPause();
    }

    private void toggleCapture() {
        if (PlaybackCaptureService.active) {
            stopService(new Intent(this, PlaybackCaptureService.class));
        } else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, RECORD_AUDIO_REQUEST);
        } else {
            requestCaptureConsent();
        }
    }

    private void requestCaptureConsent() {
        MediaProjectionManager manager = getSystemService(MediaProjectionManager.class);
        Intent consent = Build.VERSION.SDK_INT >= 34
                ? manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                : manager.createScreenCaptureIntent();
        startActivityForResult(consent, CAPTURE_REQUEST);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == RECORD_AUDIO_REQUEST) {
            if (results.length != 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                requestCaptureConsent();
            } else {
                idleStatus = R.string.permission_required;
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent result) {
        super.onActivityResult(requestCode, resultCode, result);
        if (requestCode != CAPTURE_REQUEST) {
            return;
        }
        if (resultCode == RESULT_OK && result != null) {
            idleStatus = R.string.capture_idle;
            try {
                startForegroundService(new Intent(this, PlaybackCaptureService.class)
                        .putExtra(PlaybackCaptureService.CONSENT, result));
            } catch (IllegalStateException | SecurityException exception) {
                idleStatus = R.string.capture_error;
            }
        } else {
            idleStatus = R.string.consent_cancelled;
        }
    }

    private void refreshControls() {
        boolean active = PlaybackCaptureService.active;
        int message = active ? R.string.capture_active : idleStatus;
        if (!active && PlaybackCaptureService.failed && idleStatus == R.string.capture_idle) {
            message = R.string.capture_error;
        }
        CharSequence messageText = getText(message);
        if (!messageText.equals(status.getText())) {
            status.setText(messageText);
            captureButton.setText(active ? R.string.stop_capture : R.string.start_capture);
        }
    }
}
