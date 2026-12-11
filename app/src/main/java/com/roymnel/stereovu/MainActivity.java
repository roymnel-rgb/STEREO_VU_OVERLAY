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
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.TextView;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int AUDIO_PERMISSION = 1;
    private static final int PROJECTION_CONSENT = 2;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView status;
    private TextView levels;
    private StereoDialView dials;
    private Button capture;
    private boolean captureActive;
    private String notice;

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            CaptureService.Reading reading = CaptureService.reading;
            String message = reading.status();
            status.setText(notice != null ? notice :
                    message.equals("Ready to test Musicolet.") ? "Ready for Musicolet" : message);
            levels.setText(String.format(Locale.US, "L  %5.1f     R  %5.1f dBFS",
                    reading.left(), reading.right()));
            if (captureActive != reading.active()) dials.invalidate();
            captureActive = reading.active();
            capture.setText(captureActive ? "Stop capture" : "Start capture");
            handler.postDelayed(this, 100);
        }
    };

    @Override
    protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int inset = dp(18);
        content.setPadding(inset, dp(12), inset, dp(12));
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xff27231f, 0xff111110}));
        content.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(inset + insets.getSystemWindowInsetLeft(),
                    dp(12) + insets.getSystemWindowInsetTop(),
                    inset + insets.getSystemWindowInsetRight(),
                    dp(12) + insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        setContentView(content);

        TextView title = line(content, 30, 0xffffe1ae, Typeface.create("sans-serif-condensed", Typeface.BOLD));
        title.setLetterSpacing(0.05f);
        title.setText("Stereo VU");

        dials = new StereoDialView(this);
        content.addView(dials, new LinearLayout.LayoutParams(-1, 0, 1f));
        status = line(content, 14, 0xffedd7b8, Typeface.DEFAULT);
        levels = line(content, 13, 0xffcba576, Typeface.MONOSPACE);

        capture = new Button(this);
        capture.setText("Start capture");
        capture.setAllCaps(false);
        capture.setTextColor(0xff211911);
        capture.setBackgroundTintList(ColorStateList.valueOf(0xffe9bd80));
        capture.setOnClickListener(view -> {
            if (captureActive) {
                notice = null;
                stopService(new Intent(this, CaptureService.class));
            } else {
                startCapture();
            }
        });
        content.addView(capture, new LinearLayout.LayoutParams(dp(184), dp(52)));
    }

    private TextView line(LinearLayout content, int size, int color, Typeface font) {
        TextView label = new TextView(this);
        label.setGravity(Gravity.CENTER);
        label.setTextSize(size);
        label.setTextColor(color);
        label.setTypeface(font);
        content.addView(label, new LinearLayout.LayoutParams(-1, -2));
        return label;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private int findMusicoletUid() {
        try {
            return getPackageManager().getApplicationInfo("in.krosbits.musicolet", 0).uid;
        } catch (PackageManager.NameNotFoundException exception) {
            notice = "Install Musicolet in this Android profile to use playback capture.";
            return -1;
        }
    }

    private void startCapture() {
        if (findMusicoletUid() < 0) return;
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
        int musicoletUid = findMusicoletUid();
        if (musicoletUid < 0) return;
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
