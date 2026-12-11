package com.roymnel.stereovu;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

final class NativeDeck {
    private static final int RATE = 48000;
    private static final int STEREO = AudioFormat.CHANNEL_OUT_STEREO;
    private static final int PCM = AudioFormat.ENCODING_PCM_16BIT;
    private final Handler main = new Handler(Looper.getMainLooper());
    volatile boolean paused;
    volatile boolean closed;
    volatile int position;
    volatile int song;
    volatile int songs;

    interface Listener {
        void finished(String error);
    }

    private static native long open(String path, boolean sid, int song) throws IOException;
    private static native int info(long handle, boolean count);
    private static native int render(long handle, short[] samples);
    private static native void close(long handle);

    NativeDeck(Context context, Uri uri, String format, int subtune, int resume, Listener listener) {
        song = subtune;
        position = resume;
        new Thread(() -> play(context.getApplicationContext(), uri, format, subtune, resume, listener),
                "Studio Rack decoder").start();
    }

    private void play(Context context, Uri uri, String format, int subtune, int resume, Listener listener) {
        File file = null;
        long handle = 0;
        AudioTrack output = null;
        String error = null;
        try {
            System.loadLibrary("studio_decoders");
            file = File.createTempFile("track-", "." + format, context.getCacheDir());
            try (InputStream source = context.getContentResolver().openInputStream(uri)) {
                if (source == null) throw new IOException("The selected file could not be opened.");
                Files.copy(source, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            if (closed) return;
            handle = open(file.getAbsolutePath(), format.equals("sid"), subtune);
            if (handle == 0) throw new IOException("Could not initialize the decoder.");
            song = info(handle, false);
            songs = info(handle, true);
            short[] samples = new short[1920];
            long skippedFrames = 0;
            long resumeFrames = resume * (long) RATE / 1000;
            int remaining = 0;
            int first = 0;
            while (!closed && skippedFrames < resumeFrames) {
                int count = render(handle, samples);
                if (count <= 0) break;
                long skip = Math.min(count / 2L, resumeFrames - skippedFrames);
                skippedFrames += skip;
                first = (int) skip * 2;
                remaining = count - first;
            }
            if (closed) return;
            output = new AudioTrack.Builder()
                    .setAudioAttributes(studioAudio())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE)
                            .setChannelMask(STEREO).setEncoding(PCM).build())
                    .setBufferSizeInBytes(Math.max(7680, AudioTrack.getMinBufferSize(RATE, STEREO, PCM)))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            long writtenFrames = 0;
            boolean ended = false;
            while (!closed) {
                position = (int) Math.min(Integer.MAX_VALUE,
                        (skippedFrames + Integer.toUnsignedLong(output.getPlaybackHeadPosition())) * 1000 / RATE);
                if (paused) {
                    if (output.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) output.pause();
                    SystemClock.sleep(20);
                    continue;
                }
                if (output.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) output.play();
                if (remaining == 0) {
                    first = 0;
                    remaining = ended ? 0 : render(handle, samples);
                    if (remaining < 0) throw new IOException("Decoder stopped unexpectedly.");
                    if (remaining == 0) {
                        ended = true;
                        if (Integer.toUnsignedLong(output.getPlaybackHeadPosition()) >= writtenFrames) break;
                        SystemClock.sleep(10);
                        continue;
                    }
                }
                int count = output.write(samples, first, remaining, AudioTrack.WRITE_NON_BLOCKING);
                if (count < 0) throw new IOException("Android could not play the decoded audio.");
                first += count;
                remaining -= count;
                writtenFrames += count / 2;
                if (count == 0) SystemClock.sleep(5);
            }
        } catch (IOException | RuntimeException | LinkageError exception) {
            error = exception.getLocalizedMessage();
            if (error == null) error = "Could not play the selected file.";
        } finally {
            if (output != null) output.release();
            if (handle != 0) close(handle);
            if (file != null) file.delete();
        }
        String message = error;
        if (!closed) main.post(() -> { if (!closed) listener.finished(message); });
    }

    static AudioAttributes studioAudio() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_ALL).build();
    }
}
