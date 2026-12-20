package com.dumbcleaner.app;

import android.net.Uri;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MediaItem {
    public final long id;
    public final Uri uri;
    public final boolean isVideo;
    public final String displayName;
    public final String bucketName;
    public final long sizeBytes;
    public final long dateAddedSec;
    public final long durationMs;
    public final int width;
    public final int height;
    public final String filePath;

    public MediaItem(
            long id,
            Uri uri,
            boolean isVideo,
            String displayName,
            String bucketName,
            long sizeBytes,
            long dateAddedSec,
            long durationMs,
            int width,
            int height,
            String filePath
    ) {
        this.id = id;
        this.uri = uri;
        this.isVideo = isVideo;
        this.displayName = displayName != null ? displayName : (isVideo ? "Video" : "Foto");
        this.bucketName = (bucketName != null && !bucketName.trim().isEmpty()) ? bucketName : "Lainnya";
        this.sizeBytes = Math.max(0L, sizeBytes);
        this.dateAddedSec = dateAddedSec;
        this.durationMs = Math.max(0L, durationMs);
        this.width = width;
        this.height = height;
        this.filePath = filePath;
    }

    public String uniqueKey() {
        return (isVideo ? "v_" : "i_") + id;
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024.0) {
            return String.format(Locale.US, "%.0f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024.0) {
            return String.format(Locale.US, "%.1f MB", mb);
        }
        double gb = mb / 1024.0;
        return String.format(Locale.US, "%.2f GB", gb);
    }

    public static String formatDuration(long ms) {
        long totalSec = Math.max(0L, ms / 1000L);
        long hours = totalSec / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        long secs = totalSec % 60L;
        if (hours > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs);
        }
        return String.format(Locale.US, "%d:%02d", mins, secs);
    }

    public String formatDate() {
        if (dateAddedSec <= 0) {
            return "";
        }
        SimpleDateFormat sdf = new SimpleDateFormat("dd MMM yyyy · HH:mm", Locale.getDefault());
        return sdf.format(new Date(dateAddedSec * 1000L));
    }

    public String formatResolution() {
        if (width > 0 && height > 0) {
            return width + "×" + height;
        }
        return "";
    }
}
