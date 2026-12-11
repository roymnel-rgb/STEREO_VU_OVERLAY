package com.roymnel.stereovu;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

public final class CaptureService extends Service {
    private static final String CHANNEL = "playback-capture";
    private static final String STOP = "com.roymnel.stereovu.STOP";
    private static final int SAMPLE_RATE = 48000;
    private static final double FLOOR = -90;
    record Reading(String status, double left, double right, double peakLeft, double peakRight, boolean active) {}
    static volatile Reading reading = idle("Ready to test Musicolet.");
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MediaProjection.Callback projectionCallback = new MediaProjection.Callback() {
        @Override
        public void onStop() {
            finish("Android ended playback capture.");
        }
    };
    private MediaProjection projection;
    private volatile boolean running;
    private final Object readingLock = new Object();
    private String endStatus = "Capture stopped.";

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
        if (running) return START_NOT_STICKY;
        startForeground(1, notification());
        reading = new Reading("Starting playback capture…", FLOOR, FLOOR, FLOOR, FLOOR, true);
        try {
            Intent consent = intent.getParcelableExtra("consent");
            int uid = intent.getIntExtra("uid", -1);
            if (consent == null || uid < 0) throw new IllegalArgumentException("Missing capture consent or UID");
            projection = getSystemService(MediaProjectionManager.class)
                    .getMediaProjection(Activity.RESULT_OK, consent);
            if (projection == null) throw new IllegalStateException("Playback capture was not granted");
            projection.registerCallback(projectionCallback, main);
            AudioPlaybackCaptureConfiguration.Builder filter =
                    new AudioPlaybackCaptureConfiguration.Builder(projection).addMatchingUid(uid);
            int musicolet = intent.getIntExtra("musicolet", -1);
            if (musicolet >= 0 && musicolet != uid) filter.addMatchingUid(musicolet);
            AudioPlaybackCaptureConfiguration configuration = filter.build();
            running = true;
            new Thread(() -> measure(configuration), "Stereo PCM capture").start();
        } catch (RuntimeException exception) {
            finish("Could not start playback capture. Start again and allow Android’s capture prompt.");
        }
        return START_NOT_STICKY;
    }

    private Notification notification() {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "Internal audio capture", NotificationManager.IMPORTANCE_LOW));
        int flags = PendingIntent.FLAG_IMMUTABLE;
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), flags);
        PendingIntent stop = PendingIntent.getService(this, 0, new Intent(this, CaptureService.class).setAction(STOP), flags);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Stereo VU Probe")
                .setContentText("Measuring internal playback")
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
                .setOngoing(true)
                .build();
    }

    private void measure(AudioPlaybackCaptureConfiguration configuration) {
        AudioRecord recorder = null;
        try {
            int minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            if (minimum <= 0) throw new IllegalStateException("Stereo format unavailable");
            recorder = new AudioRecord.Builder()
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build())
                    .setBufferSizeInBytes(Math.max(minimum, 19200))
                    .setAudioPlaybackCaptureConfig(configuration)
                    .build();
            if (!running) return;
            recorder.startRecording();
            short[] pcm = new short[1024];
            double leftEnergy = 0;
            double rightEnergy = 0;
            double leftPeak = 0;
            double rightPeak = 0;
            int frames = 0;
            boolean heardAudio = false;
            while (running) {
                int count = recorder.read(pcm, 0, pcm.length, AudioRecord.READ_NON_BLOCKING);
                if (count < 0) throw new IllegalStateException("AudioRecord read error " + count);
                if (count == 0) {
                    SystemClock.sleep(10);
                    continue;
                }
                for (int index = 0; index + 1 < count; index += 2) {
                    double left = pcm[index] / 32768.0;
                    double right = pcm[index + 1] / 32768.0;
                    leftEnergy += left * left;
                    rightEnergy += right * right;
                    leftPeak = Math.max(leftPeak, Math.abs(left));
                    rightPeak = Math.max(rightPeak, Math.abs(right));
                    frames++;
                }
                if (frames >= 512) {
                    heardAudio |= leftEnergy > 0 || rightEnergy > 0;
                    String status = heardAudio ? "Internal audio detected during this session."
                            : "Waiting for internal audio. Play a local track.";
                    Reading sample = new Reading(status, db(leftEnergy / frames), db(rightEnergy / frames),
                            db(leftPeak * leftPeak), db(rightPeak * rightPeak), true);
                    synchronized (readingLock) {
                        if (running) reading = sample;
                    }
                    leftPeak = 0;
                    rightPeak = 0;
                    frames = 0;
                    leftEnergy = 0;
                    rightEnergy = 0;
                }
            }
        } catch (RuntimeException exception) {
            main.post(() -> {
                if (running) finish("Could not read stereo playback on this device.");
            });
        } finally {
            if (recorder != null) recorder.release();
        }
    }

    private static double db(double meanSquare) {
        return Math.max(FLOOR, 10 * Math.log10(meanSquare));
    }

    private static Reading idle(String status) {
        return new Reading(status, FLOOR, FLOOR, FLOOR, FLOOR, false);
    }

    private void finish(String status) {
        endStatus = status;
        stopSelf();
    }

    @Override
    public void onDestroy() {
        synchronized (readingLock) {
            running = false;
            reading = idle(endStatus);
        }
        if (projection != null) {
            projection.unregisterCallback(projectionCallback);
            projection.stop();
        }
        super.onDestroy();
    }
}
