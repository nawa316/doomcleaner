package com.dumbcleaner.app;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class MediaRepository {

    public enum FilterMode {
        MIXED,
        PHOTOS,
        VIDEOS
    }

    public enum SortOrder {
        NEWEST,
        OLDEST,
        LARGEST
    }

    public static class LoadResult {
        public final List<MediaItem> allItems;
        public final Map<String, Integer> folderCounts;

        public LoadResult(List<MediaItem> allItems, Map<String, Integer> folderCounts) {
            this.allItems = allItems;
            this.folderCounts = folderCounts;
        }
    }

    public static LoadResult loadAllMedia(Context context, FilterMode mode, SortOrder sortOrder) {
        List<MediaItem> items = new ArrayList<>();
        ContentResolver resolver = context.getContentResolver();

        if (mode == FilterMode.MIXED || mode == FilterMode.PHOTOS) {
            queryMedia(resolver, false, items);
        }
        if (mode == FilterMode.MIXED || mode == FilterMode.VIDEOS) {
            queryMedia(resolver, true, items);
        }

        sortItems(items, sortOrder);

        Map<String, Integer> rawCounts = new LinkedHashMap<>();
        for (MediaItem item : items) {
            Integer cur = rawCounts.get(item.bucketName);
            rawCounts.put(item.bucketName, cur == null ? 1 : cur + 1);
        }

        // Sort folders by item count descending
        List<Map.Entry<String, Integer>> entries = new ArrayList<>(rawCounts.entrySet());
        Collections.sort(entries, new Comparator<Map.Entry<String, Integer>>() {
            @Override
            public int compare(Map.Entry<String, Integer> a, Map.Entry<String, Integer> b) {
                int cmp = Integer.compare(b.getValue(), a.getValue());
                if (cmp != 0) return cmp;
                return a.getKey().compareToIgnoreCase(b.getKey());
            }
        });

        Map<String, Integer> sortedCounts = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : entries) {
            sortedCounts.put(e.getKey(), e.getValue());
        }

        return new LoadResult(items, sortedCounts);
    }

    public static void sortItems(List<MediaItem> items, SortOrder sortOrder) {
        if (sortOrder == SortOrder.OLDEST) {
            Collections.sort(items, new Comparator<MediaItem>() {
                @Override
                public int compare(MediaItem a, MediaItem b) {
                    int cmp = Long.compare(a.dateAddedSec, b.dateAddedSec);
                    if (cmp != 0) return cmp;
                    return Long.compare(a.id, b.id);
                }
            });
        } else if (sortOrder == SortOrder.LARGEST) {
            Collections.sort(items, new Comparator<MediaItem>() {
                @Override
                public int compare(MediaItem a, MediaItem b) {
                    int cmp = Long.compare(b.sizeBytes, a.sizeBytes);
                    if (cmp != 0) return cmp;
                    return Long.compare(b.dateAddedSec, a.dateAddedSec);
                }
            });
        } else {
            // NEWEST
            Collections.sort(items, new Comparator<MediaItem>() {
                @Override
                public int compare(MediaItem a, MediaItem b) {
                    int cmp = Long.compare(b.dateAddedSec, a.dateAddedSec);
                    if (cmp != 0) return cmp;
                    return Long.compare(b.id, a.id);
                }
            });
        }
    }

    private static void queryMedia(ContentResolver resolver, boolean isVideo, List<MediaItem> out) {
        Uri collection = isVideo
                ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;

        List<String> cols = new ArrayList<>();
        cols.add(MediaStore.MediaColumns._ID);
        cols.add(MediaStore.MediaColumns.DISPLAY_NAME);
        cols.add(MediaStore.MediaColumns.SIZE);
        cols.add(MediaStore.MediaColumns.DATE_ADDED);
        cols.add(MediaStore.MediaColumns.DATE_MODIFIED);
        cols.add(MediaStore.MediaColumns.WIDTH);
        cols.add(MediaStore.MediaColumns.HEIGHT);
        cols.add(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME);
        cols.add(MediaStore.MediaColumns.DATA);
        if (isVideo) {
            cols.add(MediaStore.Video.VideoColumns.DURATION);
        }

        String selection = null;
        if (Build.VERSION.SDK_INT >= 30) {
            selection = MediaStore.MediaColumns.IS_PENDING + " = 0 AND " + MediaStore.MediaColumns.IS_TRASHED + " = 0";
        } else if (Build.VERSION.SDK_INT >= 29) {
            selection = MediaStore.MediaColumns.IS_PENDING + " = 0";
        }

        String[] projection = cols.toArray(new String[0]);
        Cursor cursor = null;
        try {
            cursor = resolver.query(
                    collection,
                    projection,
                    selection,
                    null,
                    MediaStore.MediaColumns.DATE_ADDED + " DESC"
            );
            if (cursor == null) {
                return;
            }
            int idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID);
            int nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME);
            int sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE);
            int addedIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED);
            int modIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED);
            int widthIdx = cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH);
            int heightIdx = cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT);
            int bucketIdx = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME);
            int dataIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA);
            int durIdx = isVideo ? cursor.getColumnIndex(MediaStore.Video.VideoColumns.DURATION) : -1;

            while (cursor.moveToNext()) {
                if (idIdx < 0) continue;
                long id = cursor.getLong(idIdx);
                long size = sizeIdx >= 0 ? cursor.getLong(sizeIdx) : 0L;
                if (size <= 0L) {
                    // Skip broken/zero-byte placeholders
                    continue;
                }
                String name = nameIdx >= 0 ? cursor.getString(nameIdx) : null;
                long added = addedIdx >= 0 ? cursor.getLong(addedIdx) : 0L;
                long modified = modIdx >= 0 ? cursor.getLong(modIdx) : 0L;
                long effectiveDate = added > 0 ? added : modified;
                int width = widthIdx >= 0 ? cursor.getInt(widthIdx) : 0;
                int height = heightIdx >= 0 ? cursor.getInt(heightIdx) : 0;
                String bucket = bucketIdx >= 0 ? cursor.getString(bucketIdx) : null;
                String filePath = dataIdx >= 0 ? cursor.getString(dataIdx) : null;
                long duration = (isVideo && durIdx >= 0) ? cursor.getLong(durIdx) : 0L;

                Uri itemUri = ContentUris.withAppendedId(collection, id);
                out.add(new MediaItem(id, itemUri, isVideo, name, bucket, size, effectiveDate, duration, width, height, filePath));
            }
        } catch (Exception ignored) {
            // Permission or provider edge case handled safely
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception ignored) {
                }
            }
        }
    }
}
