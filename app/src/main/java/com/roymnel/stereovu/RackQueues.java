package com.roymnel.stereovu;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;
import java.util.ArrayList;
import java.util.List;

final class RackQueues {
    record Track(Uri uri, String name) {
        String format() {
            return name.substring(name.lastIndexOf('.') + 1).toLowerCase(java.util.Locale.ROOT);
        }
    }

    static final class Queue {
        final String name;
        final List<Track> tracks = new ArrayList<>();
        int index;
        int time;
        int subtune;

        Queue(String name) { this.name = name; }
        Track track() { return tracks.isEmpty() ? null : tracks.get(index); }

        void select(int next) {
            index = next;
            time = 0;
            subtune = 0;
        }
    }

    final List<Queue> all = new ArrayList<>();
    int active;
    private final SharedPreferences preferences;

    RackQueues(Context context) {
        preferences = context.getSharedPreferences("rack_queues", Context.MODE_PRIVATE);
        try {
            JSONArray saved = new JSONArray(preferences.getString("queues", "[]"));
            for (int i = 0; i < saved.length(); i++) {
                JSONObject object = saved.getJSONObject(i);
                Queue queue = new Queue(object.getString("name"));
                JSONArray entries = object.getJSONArray("tracks");
                for (int j = 0; j < entries.length(); j++) {
                    JSONArray track = entries.getJSONArray(j);
                    queue.tracks.add(new Track(Uri.parse(track.getString(0)), track.getString(1)));
                }
                queue.index = Math.max(0, Math.min(queue.tracks.size() - 1, object.optInt("index")));
                queue.time = Math.max(0, object.optInt("time"));
                queue.subtune = Math.max(0, object.optInt("subtune"));
                all.add(queue);
            }
        } catch (JSONException ignored) {
            // Keep any intact queues read before a corrupt entry.
        }
        if (all.isEmpty()) all.add(new Queue("Local files"));
        active = Math.max(0, Math.min(all.size() - 1, preferences.getInt("active", 0)));
    }

    Queue current() { return all.get(active); }

    void save() {
        JSONArray saved = new JSONArray();
        try {
            for (Queue queue : all) {
                JSONArray entries = new JSONArray();
                for (Track track : queue.tracks) {
                    entries.put(new JSONArray().put(track.uri().toString()).put(track.name()));
                }
                saved.put(new JSONObject().put("name", queue.name).put("tracks", entries)
                        .put("index", queue.index).put("time", queue.time).put("subtune", queue.subtune));
            }
        } catch (JSONException exception) {
            throw new IllegalStateException(exception);
        }
        preferences.edit().putString("queues", saved.toString()).putInt("active", active).apply();
    }
}
