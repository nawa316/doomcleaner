package com.doomcleaner.app;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.util.Size;

import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MediaThumbnailCache {

    public interface Callback {
        void onBitmapLoaded(String cacheKey, Bitmap bitmap);
    }

    private final LruCache<String, Bitmap> memoryCache;
    private final ExecutorService executor;
    private final Handler mainHandler;

    public MediaThumbnailCache() {
        long maxMemoryKb = Runtime.getRuntime().maxMemory() / 1024L;
        int cacheSizeKb = (int) Math.min(maxMemoryKb / 6L, 48 * 1024L);
        cacheSizeKb = Math.max(cacheSizeKb, 8 * 1024);

        memoryCache = new LruCache<String, Bitmap>(cacheSizeKb) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
        };
        executor = Executors.newFixedThreadPool(3);
        mainHandler = new Handler(Looper.getMainLooper());
    }

    public static String makeKey(MediaItem item, int targetSize) {
        return item.uniqueKey() + "_" + targetSize;
    }

    public Bitmap getCached(MediaItem item, int targetSize) {
        return memoryCache.get(makeKey(item, targetSize));
    }

    public void load(final Context context, final MediaItem item, final int targetSize, final Callback callback) {
        final String key = makeKey(item, targetSize);
        Bitmap cached = memoryCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            if (callback != null) {
                callback.onBitmapLoaded(key, cached);
            }
            return;
        }

        final Context appCtx = context.getApplicationContext();
        executor.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap bmp = decodeMedia(appCtx, item, targetSize);
                if (bmp != null) {
                    memoryCache.put(key, bmp);
                }
                final Bitmap result = bmp;
                if (callback != null) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onBitmapLoaded(key, result);
                        }
                    });
                }
            }
        });
    }

    public void preload(Context context, MediaItem item, int targetSize) {
        if (item == null) return;
        load(context, item, targetSize, null);
    }

    public void clear() {
        memoryCache.evictAll();
    }

    public void shutdown() {
        executor.shutdownNow();
        memoryCache.evictAll();
    }

    private Bitmap decodeMedia(Context context, MediaItem item, int maxDim) {
        if (item.isVideo) {
            return decodeVideoThumb(context, item, maxDim);
        }
        return decodePhoto(context, item, maxDim);
    }

    private Bitmap decodeVideoThumb(Context context, MediaItem item, int maxDim) {
        // Prefer ContentResolver.loadThumbnail on API 29+ for fast, orientation-correct frames
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                int dim = Math.min(maxDim, 960);
                Bitmap b = context.getContentResolver().loadThumbnail(item.uri, new Size(dim, dim), null);
                if (b != null) {
                    return b;
                }
            } catch (Exception ignored) {
            }
        }

        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(context, item.uri);
            Bitmap frame = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (frame == null) {
                frame = retriever.getFrameAtTime();
            }
            if (frame != null) {
                return scaleDownIfNeeded(frame, maxDim);
            }
        } catch (Exception ignored) {
        } finally {
            try {
                retriever.release();
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private Bitmap decodePhoto(Context context, MediaItem item, int maxDim) {
        ContentResolver resolver = context.getContentResolver();
        InputStream boundsStream = null;
        InputStream decodeStream = null;
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            boundsStream = resolver.openInputStream(item.uri);
            if (boundsStream == null) return null;
            BitmapFactory.decodeStream(boundsStream, null, opts);
            boundsStream.close();
            boundsStream = null;

            if (opts.outWidth <= 0 || opts.outHeight <= 0) {
                return null;
            }

            int sample = 1;
            int halfW = opts.outWidth / 2;
            int halfH = opts.outHeight / 2;
            while ((halfW / sample) >= maxDim || (halfH / sample) >= maxDim) {
                sample *= 2;
            }

            BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
            decodeOpts.inSampleSize = sample;
            decodeOpts.inPreferredConfig = Bitmap.Config.ARGB_8888;

            decodeStream = resolver.openInputStream(item.uri);
            if (decodeStream == null) return null;
            Bitmap raw = BitmapFactory.decodeStream(decodeStream, null, decodeOpts);
            decodeStream.close();
            decodeStream = null;
            if (raw == null) return null;

            int rotation = readExifRotation(resolver, item);
            Bitmap oriented = applyRotation(raw, rotation);
            return scaleDownIfNeeded(oriented, maxDim);
        } catch (OutOfMemoryError oom) {
            memoryCache.evictAll();
            return null;
        } catch (Exception ignored) {
            return null;
        } finally {
            closeQuietly(boundsStream);
            closeQuietly(decodeStream);
        }
    }

    private int readExifRotation(ContentResolver resolver, MediaItem item) {
        if (Build.VERSION.SDK_INT < 24) {
            return 0;
        }
        InputStream in = null;
        try {
            in = resolver.openInputStream(item.uri);
            if (in == null) return 0;
            ExifInterface exif = new ExifInterface(in);
            int orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
            );
            switch (orientation) {
                case ExifInterface.ORIENTATION_ROTATE_90:
                    return 90;
                case ExifInterface.ORIENTATION_ROTATE_180:
                    return 180;
                case ExifInterface.ORIENTATION_ROTATE_270:
                    return 270;
                default:
                    return 0;
            }
        } catch (Exception ignored) {
            return 0;
        } finally {
            closeQuietly(in);
        }
    }

    private Bitmap applyRotation(Bitmap src, int degrees) {
        if (degrees == 0) return src;
        Matrix m = new Matrix();
        m.postRotate(degrees);
        try {
            Bitmap rotated = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
            if (rotated != src) {
                src.recycle();
            }
            return rotated;
        } catch (OutOfMemoryError e) {
            return src;
        }
    }

    private Bitmap scaleDownIfNeeded(Bitmap src, int maxDim) {
        int w = src.getWidth();
        int h = src.getHeight();
        int largest = Math.max(w, h);
        if (largest <= maxDim || largest <= 0) {
            return src;
        }
        float ratio = (float) maxDim / (float) largest;
        int newW = Math.max(1, Math.round(w * ratio));
        int newH = Math.max(1, Math.round(h * ratio));
        try {
            Bitmap scaled = Bitmap.createScaledBitmap(src, newW, newH, true);
            if (scaled != src) {
                src.recycle();
            }
            return scaled;
        } catch (OutOfMemoryError e) {
            return src;
        }
    }

    private void closeQuietly(InputStream in) {
        if (in != null) {
            try {
                in.close();
            } catch (Exception ignored) {
            }
        }
    }
}
