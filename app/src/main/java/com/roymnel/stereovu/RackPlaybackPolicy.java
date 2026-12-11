package com.roymnel.stereovu;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

/** Common platform playback controls for both the Android and native decoders. */
final class RackPlaybackPolicy {
    interface Transport {
        void play();
        void pause();
        void interrupt();
        void previous();
        void next();
    }

    private final Context context;
    private final AudioManager audio;
    private final AudioFocusRequest request;
    private final MediaSession session;
    private final Transport controls;
    private boolean focused;
    private boolean resumeOnGain;
    private String title;

    private final BroadcastReceiver disconnect = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction()) && (focused || resumeOnGain)) {
                controls.pause();
            }
        }
    };

    RackPlaybackPolicy(Context context, Transport controls) {
        this.context = context;
        this.controls = controls;
        Handler main = new Handler(Looper.getMainLooper());
        audio = context.getSystemService(AudioManager.class);
        request = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(NativeDeck.studioAudio())
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(this::onFocus, main)
                .build();
        session = new MediaSession(context, "Studio Rack");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { controls.play(); }
            @Override public void onPause() { controls.pause(); }
            @Override public void onStop() { controls.pause(); }
            @Override public void onSkipToPrevious() { controls.previous(); }
            @Override public void onSkipToNext() { controls.next(); }
        }, main);
        IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(disconnect, filter, Context.RECEIVER_NOT_EXPORTED);
        else context.registerReceiver(disconnect, filter);
    }

    boolean acquire() {
        if (focused) return true;
        resumeOnGain = false;
        focused = audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        return focused;
    }

    void abandon() {
        resumeOnGain = false;
        focused = false;
        audio.abandonAudioFocusRequest(request);
    }

    private void onFocus(int change) {
        if (change == AudioManager.AUDIOFOCUS_GAIN) {
            if (resumeOnGain) {
                resumeOnGain = false;
                focused = true;
                controls.play();
            }
        } else if (change == AudioManager.AUDIOFOCUS_LOSS) {
            controls.pause();
        } else if (focused && (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)) {
            focused = false;
            controls.interrupt();
            // Keep the request registered so the system can signal when playback may resume.
            resumeOnGain = true;
        }
    }

    void publish(String currentTitle, boolean playing, int position, boolean hasPrevious, boolean hasNext) {
        if (!java.util.Objects.equals(title, currentTitle)) {
            title = currentTitle;
            session.setMetadata(title == null ? null : new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title).build());
        }
        session.setActive(title != null);
        long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                | PlaybackState.ACTION_STOP;
        if (hasPrevious) actions |= PlaybackState.ACTION_SKIP_TO_PREVIOUS;
        if (hasNext) actions |= PlaybackState.ACTION_SKIP_TO_NEXT;
        session.setPlaybackState(new PlaybackState.Builder().setActions(actions)
                .setState(title == null ? PlaybackState.STATE_NONE
                        : playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                        position, playing ? 1 : 0).build());
    }

    void release() {
        abandon();
        context.unregisterReceiver(disconnect);
        session.release();
    }
}
