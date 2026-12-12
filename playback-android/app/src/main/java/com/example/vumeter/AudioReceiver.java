package com.example.vumeter;

import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.util.Log;

final class AudioReceiver {
    private static final int CHANNELS = AudioFormat.CHANNEL_IN_STEREO;
    private static final int FORMAT = AudioFormat.ENCODING_PCM_16BIT;
    private static final int[] SAMPLE_RATES = {48000, 44100};

    private final AudioPlaybackCaptureConfiguration captureConfig;
    private final AudioReceiverListener listener;
    private final Object captureLock = new Object();
    private boolean stopped;
    private AudioRecord activeRecorder;

    AudioReceiver(AudioPlaybackCaptureConfiguration captureConfig, AudioReceiverListener listener) {
        this.captureConfig = captureConfig;
        this.listener = listener;
    }

    void start() {
        new Thread(this::capture, "Stereo playback capture").start();
    }

    void stop() {
        synchronized (captureLock) {
            stopped = true;
            if (activeRecorder != null
                    && activeRecorder.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                activeRecorder.stop();
            }
        }
    }

    private void capture() {
        for (int rate : SAMPLE_RATES) {
            if (isStopped()) {
                return;
            }
            try {
                if (captureAtRate(rate)) {
                    break;
                }
            } catch (RuntimeException exception) {
                Log.w("StereoPlaybackVU", "Playback capture failed at " + rate + " Hz", exception);
            }
        }
        if (!isStopped()) {
            listener.onCaptureUnavailable();
        }
    }

    private boolean captureAtRate(int rate) {
        short[] samples = new short[2 * (rate / 50)];
        // This is a playback-mix record. Size its buffer for five 20 ms stereo reads.
        AudioRecord recorder = new AudioRecord.Builder()
                .setAudioPlaybackCaptureConfig(captureConfig)
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(FORMAT)
                        .setSampleRate(rate)
                        .setChannelMask(CHANNELS)
                        .build())
                .setBufferSizeInBytes(samples.length * Short.BYTES * 5)
                .build();
        try {
            synchronized (captureLock) {
                if (stopped) {
                    return true;
                }
                if (recorder.getState() != AudioRecord.STATE_INITIALIZED
                        || recorder.getChannelCount() != 2) {
                    return false;
                }
                recorder.startRecording();
                if (recorder.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                    return false;
                }
                activeRecorder = recorder;
            }

            boolean receivedAudio = false;
            while (!isStopped()) {
                int count = recorder.read(samples, 0, samples.length);
                if (count < 2) {
                    return receivedAudio;
                }
                synchronized (captureLock) {
                    if (stopped) {
                        return true;
                    }
                    publishLevels(samples, count);
                }
                receivedAudio = true;
            }
            return true;
        } finally {
            synchronized (captureLock) {
                activeRecorder = null;
                recorder.release();
            }
        }
    }

    private boolean isStopped() {
        synchronized (captureLock) {
            return stopped;
        }
    }

    private void publishLevels(short[] samples, int count) {
        long leftSquares = 0;
        long rightSquares = 0;
        int leftPeak = 0;
        int rightPeak = 0;
        int frames = count / 2;
        for (int frame = 0; frame < frames; frame++) {
            int left = samples[2 * frame];
            int right = samples[2 * frame + 1];
            leftSquares += left * left;
            rightSquares += right * right;
            leftPeak = Math.max(leftPeak, Math.abs(left));
            rightPeak = Math.max(rightPeak, Math.abs(right));
        }
        listener.onUpdateRMS((int) Math.sqrt((double) leftSquares / frames), leftPeak,
                (int) Math.sqrt((double) rightSquares / frames), rightPeak);
    }
}
