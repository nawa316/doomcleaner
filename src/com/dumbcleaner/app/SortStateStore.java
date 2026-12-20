package com.dumbcleaner.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

public class SortStateStore {
    private static final String PREFS_NAME = "dumbcleaner_state_v1";
    private static final String KEY_KEPT_IDS = "kept_ids";
    private static final String KEY_FILTER_MODE = "filter_mode";
    private static final String KEY_SORT_ORDER = "sort_order";
    private static final String KEY_HIDE_KEPT = "hide_kept";
    private static final String KEY_VIDEO_MUTED = "video_muted";

    private final SharedPreferences prefs;
    private final Set<String> keptKeys;

    public SortStateStore(Context context) {
        this.prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        Set<String> saved = prefs.getStringSet(KEY_KEPT_IDS, null);
        this.keptKeys = saved != null ? new HashSet<>(saved) : new HashSet<String>();
    }

    public boolean isKept(MediaItem item) {
        return keptKeys.contains(item.uniqueKey());
    }

    public void markKept(MediaItem item) {
        keptKeys.add(item.uniqueKey());
        saveKeptSet();
    }

    public void unmarkKept(MediaItem item) {
        if (keptKeys.remove(item.uniqueKey())) {
            saveKeptSet();
        }
    }

    public int getKeptCount() {
        return keptKeys.size();
    }

    public void clearKeptHistory() {
        keptKeys.clear();
        saveKeptSet();
    }

    private void saveKeptSet() {
        prefs.edit().putStringSet(KEY_KEPT_IDS, new HashSet<>(keptKeys)).apply();
    }

    public MediaRepository.FilterMode getFilterMode() {
        String val = prefs.getString(KEY_FILTER_MODE, MediaRepository.FilterMode.MIXED.name());
        try {
            return MediaRepository.FilterMode.valueOf(val);
        } catch (Exception e) {
            return MediaRepository.FilterMode.MIXED;
        }
    }

    public void setFilterMode(MediaRepository.FilterMode mode) {
        prefs.edit().putString(KEY_FILTER_MODE, mode.name()).apply();
    }

    public MediaRepository.SortOrder getSortOrder() {
        String val = prefs.getString(KEY_SORT_ORDER, MediaRepository.SortOrder.NEWEST.name());
        try {
            return MediaRepository.SortOrder.valueOf(val);
        } catch (Exception e) {
            return MediaRepository.SortOrder.NEWEST;
        }
    }

    public void setSortOrder(MediaRepository.SortOrder order) {
        prefs.edit().putString(KEY_SORT_ORDER, order.name()).apply();
    }

    public boolean isHideKept() {
        return prefs.getBoolean(KEY_HIDE_KEPT, true);
    }

    public void setHideKept(boolean hideKept) {
        prefs.edit().putBoolean(KEY_HIDE_KEPT, hideKept).apply();
    }

    public boolean isVideoMuted() {
        return prefs.getBoolean(KEY_VIDEO_MUTED, false);
    }

    public void setVideoMuted(boolean muted) {
        prefs.edit().putBoolean(KEY_VIDEO_MUTED, muted).apply();
    }
}
