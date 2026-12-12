package com.example.vumeter;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

public final class PlaybackCaptureService extends Service {
    static final String CONSENT = "capture_consent";
    private static final String CHANNEL = "playback_capture";
    private static final String STOP = "stop_capture";

    // Service lifecycle runs on the main thread. The audio reader publishes the latest sample.
    static boolean active;
    static boolean failed;
    static volatile long levels;

    private MediaProjection projection;
    private AudioReceiver receiver;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final MediaProjection.Callback projectionCallback = new MediaProjection.Callback() {
        @Override
        public void onStop() {
            stopSelf();
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (projection != null) {
            return START_NOT_STICKY;
        }
        Intent consent = intent.getParcelableExtra(CONSENT);
        failed = false;
        try {
            startForeground(1, createNotification());
            MediaProjectionManager manager = getSystemService(MediaProjectionManager.class);
            projection = manager.getMediaProjection(Activity.RESULT_OK, consent);
            if (projection == null) {
                failed = true;
                stopSelf();
                return START_NOT_STICKY;
            }
            projection.registerCallback(projectionCallback, mainHandler);
            AudioPlaybackCaptureConfiguration config =
                    new AudioPlaybackCaptureConfiguration.Builder(projection)
                            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                            .addMatchingUsage(AudioAttributes.USAGE_GAME)
                            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                            .build();
            receiver = new AudioReceiver(config, new AudioReceiverListener() {
                @Override
                public void onUpdateRMS(int leftRms, int leftPeak, int rightRms, int rightPeak) {
                    levels = ((long) leftRms << 48) | ((long) leftPeak << 32)
                            | ((long) rightRms << 16) | rightPeak;
                }

                @Override
                public void onCaptureUnavailable() {
                    mainHandler.post(() -> {
                        if (receiver != null) {
                            failed = true;
                            stopSelf();
                        }
                    });
                }
            });
            active = true;
            receiver.start();
        } catch (RuntimeException exception) {
            Log.e("StereoPlaybackVU", "Could not start playback capture", exception);
            failed = true;
            stopSelf();
        }

        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        if (receiver != null) {
            receiver.stop();
            receiver = null;
        }
        if (projection != null) {
            projection.unregisterCallback(projectionCallback);
            projection.stop();
            projection = null;
        }
        levels = 0;
        active = false;
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    private Notification createNotification() {
        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(
                CHANNEL, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW));
        PendingIntent openMeters = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stopCapture = PendingIntent.getService(this, 0,
                new Intent(this, PlaybackCaptureService.class).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.capture_active))
                .setContentIntent(openMeters)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(
                        null, getString(R.string.stop_capture), stopCapture).build())
                .build();
    }
}
