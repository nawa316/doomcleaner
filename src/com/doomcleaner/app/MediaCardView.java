package com.doomcleaner.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

public class MediaCardView extends FrameLayout implements TextureView.SurfaceTextureListener {

    public interface MuteToggleListener {
        void onMuteToggled(boolean muted);
    }

    private final ImageView imageView;
    private final TextureView textureView;
    private final ProgressBar loadingBar;
    private final FrameLayout pauseBadge;
    private final TextView typeBadge;
    private final ImageView muteButton;
    private final View videoProgressTrack;
    private final View videoProgressFill;
    private final TextView titleText;
    private final TextView subtitleText;

    private final View swipeTintOverlay;
    private final TextView keepStamp;
    private final TextView deleteStamp;

    private MediaItem currentItem;
    private String expectedCacheKey;
    private boolean activeCard;
    private boolean muted;
    private boolean userPaused;
    private boolean photoCropMode;

    private MediaPlayer mediaPlayer;
    private Surface videoSurface;
    private boolean playerPrepared;
    private int videoWidth;
    private int videoHeight;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private MuteToggleListener muteToggleListener;

    private final Runnable progressTicker = new Runnable() {
        @Override
        public void run() {
            if (mediaPlayer != null && playerPrepared) {
                try {
                    int dur = mediaPlayer.getDuration();
                    int pos = mediaPlayer.getCurrentPosition();
                    if (dur > 0 && videoProgressTrack.getWidth() > 0) {
                        float frac = Math.max(0f, Math.min(1f, (float) pos / (float) dur));
                        ViewGroup.LayoutParams lp = videoProgressFill.getLayoutParams();
                        lp.width = Math.round(videoProgressTrack.getWidth() * frac);
                        videoProgressFill.setLayoutParams(lp);
                    }
                    if (mediaPlayer.isPlaying()) {
                        uiHandler.postDelayed(this, 80);
                    }
                } catch (Exception ignored) {
                }
            }
        }
    };

    public MediaCardView(Context context) {
        super(context);
        int r22 = UiUtils.dp(context, 22);
        setBackground(UiUtils.roundedRectBorder(0xFF0E131D, UiUtils.COLOR_BORDER, UiUtils.dp(context, 1), r22));
        UiUtils.clipRounded(this, r22);
        setElevation(UiUtils.dp(context, 10));

        // 1. Photo / Video thumbnail image layer
        imageView = new ImageView(context);
        imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        imageView.setBackgroundColor(0xFF0A0D13);
        addView(imageView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // 2. Video TextureView layer (rotates & clips smoothly during swipe!)
        textureView = new TextureView(context);
        textureView.setSurfaceTextureListener(this);
        textureView.setVisibility(GONE);
        addView(textureView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // 3. Loading spinner
        loadingBar = new ProgressBar(context);
        loadingBar.setIndeterminate(true);
        loadingBar.setVisibility(GONE);
        LayoutParams loadLp = new LayoutParams(UiUtils.dp(context, 36), UiUtils.dp(context, 36));
        loadLp.gravity = Gravity.CENTER;
        addView(loadingBar, loadLp);

        // 4. Center pause/play indicator for videos
        pauseBadge = new FrameLayout(context);
        pauseBadge.setBackground(UiUtils.ovalBorder(0xAA0B0E14, 0x55FFFFFF, UiUtils.dp(context, 1.5f)));
        pauseBadge.setVisibility(GONE);
        ImageView playIcon = new ImageView(context);
        playIcon.setImageResource(R.drawable.ic_play);
        playIcon.setColorFilter(0xFFFFFFFF);
        LayoutParams playIconLp = new LayoutParams(UiUtils.dp(context, 32), UiUtils.dp(context, 32));
        playIconLp.gravity = Gravity.CENTER;
        pauseBadge.addView(playIcon, playIconLp);
        LayoutParams pauseLp = new LayoutParams(UiUtils.dp(context, 68), UiUtils.dp(context, 68));
        pauseLp.gravity = Gravity.CENTER;
        addView(pauseBadge, pauseLp);

        // 5. Top subtle scrim for badges
        View topScrim = new View(context);
        topScrim.setBackground(UiUtils.verticalGradient(0x88000000, 0x00000000));
        LayoutParams topScrimLp = new LayoutParams(LayoutParams.MATCH_PARENT, UiUtils.dp(context, 72));
        topScrimLp.gravity = Gravity.TOP;
        addView(topScrim, topScrimLp);

        // 6. Top-left media type badge (FOTO / VIDEO · 0:18)
        typeBadge = new TextView(context);
        typeBadge.setTextColor(0xFFFFFFFF);
        typeBadge.setTextSize(11.5f);
        typeBadge.setTypeface(Typeface.DEFAULT_BOLD);
        typeBadge.setPadding(UiUtils.dp(context, 10), UiUtils.dp(context, 5), UiUtils.dp(context, 10), UiUtils.dp(context, 5));
        LayoutParams badgeLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        badgeLp.gravity = Gravity.TOP | Gravity.START;
        badgeLp.setMargins(UiUtils.dp(context, 14), UiUtils.dp(context, 14), 0, 0);
        addView(typeBadge, badgeLp);

        // 7. Top-right mute toggle button (for video)
        muteButton = new ImageView(context);
        muteButton.setBackground(UiUtils.ovalBorder(0x990B0E14, 0x44FFFFFF, UiUtils.dp(context, 1)));
        int mp = UiUtils.dp(context, 9);
        muteButton.setPadding(mp, mp, mp, mp);
        muteButton.setImageResource(R.drawable.ic_volume_on);
        muteButton.setVisibility(GONE);
        muteButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                setMuted(!muted);
                if (muteToggleListener != null) {
                    muteToggleListener.onMuteToggled(muted);
                }
            }
        });
        LayoutParams muteLp = new LayoutParams(UiUtils.dp(context, 40), UiUtils.dp(context, 40));
        muteLp.gravity = Gravity.TOP | Gravity.END;
        muteLp.setMargins(0, UiUtils.dp(context, 12), UiUtils.dp(context, 14), 0);
        addView(muteButton, muteLp);

        // 8. Bottom metadata gradient panel
        LinearLayout bottomPanel = new LinearLayout(context);
        bottomPanel.setOrientation(LinearLayout.VERTICAL);
        bottomPanel.setBackground(UiUtils.verticalGradient(0x00000000, 0xE6070A10));
        bottomPanel.setPadding(UiUtils.dp(context, 16), UiUtils.dp(context, 38), UiUtils.dp(context, 16), UiUtils.dp(context, 14));
        LayoutParams bottomLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        bottomLp.gravity = Gravity.BOTTOM;
        addView(bottomPanel, bottomLp);

        // Video progress bar
        FrameLayout progressHolder = new FrameLayout(context);
        videoProgressTrack = progressHolder;
        progressHolder.setBackground(UiUtils.roundedRect(0x44FFFFFF, UiUtils.dp(context, 2)));
        videoProgressFill = new View(context);
        videoProgressFill.setBackground(UiUtils.roundedRect(UiUtils.COLOR_ACCENT, UiUtils.dp(context, 2)));
        progressHolder.addView(videoProgressFill, new LayoutParams(0, LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams progLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, UiUtils.dp(context, 3.5f)
        );
        progLp.bottomMargin = UiUtils.dp(context, 10);
        progressHolder.setVisibility(GONE);
        bottomPanel.addView(progressHolder, progLp);

        titleText = new TextView(context);
        titleText.setTextColor(UiUtils.COLOR_TEXT_PRIMARY);
        titleText.setTextSize(15f);
        titleText.setTypeface(Typeface.DEFAULT_BOLD);
        titleText.setSingleLine(true);
        titleText.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        bottomPanel.addView(titleText);

        subtitleText = new TextView(context);
        subtitleText.setTextColor(0xFFCBD5E1);
        subtitleText.setTextSize(12f);
        subtitleText.setSingleLine(true);
        subtitleText.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT
        );
        subLp.topMargin = UiUtils.dp(context, 3);
        bottomPanel.addView(subtitleText, subLp);

        // 9. Swipe color tint overlay
        swipeTintOverlay = new View(context);
        swipeTintOverlay.setAlpha(0f);
        addView(swipeTintOverlay, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // 10. SIMPAN stamp (shown when swiping toward right corner)
        keepStamp = new TextView(context);
        keepStamp.setText("SIMPAN");
        keepStamp.setTextColor(UiUtils.COLOR_KEEP);
        keepStamp.setTextSize(26f);
        keepStamp.setTypeface(Typeface.DEFAULT_BOLD);
        keepStamp.setLetterSpacing(0.08f);
        keepStamp.setBackground(UiUtils.roundedRectBorder(0xCC06281E, UiUtils.COLOR_KEEP, UiUtils.dp(context, 3), UiUtils.dp(context, 10)));
        keepStamp.setPadding(UiUtils.dp(context, 16), UiUtils.dp(context, 6), UiUtils.dp(context, 16), UiUtils.dp(context, 6));
        keepStamp.setRotation(-14f);
        keepStamp.setAlpha(0f);
        LayoutParams keepStampLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        keepStampLp.gravity = Gravity.TOP | Gravity.START;
        keepStampLp.setMargins(UiUtils.dp(context, 22), UiUtils.dp(context, 56), 0, 0);
        addView(keepStamp, keepStampLp);

        // 11. HAPUS stamp (shown when swiping toward left corner)
        deleteStamp = new TextView(context);
        deleteStamp.setText("HAPUS");
        deleteStamp.setTextColor(UiUtils.COLOR_DELETE);
        deleteStamp.setTextSize(26f);
        deleteStamp.setTypeface(Typeface.DEFAULT_BOLD);
        deleteStamp.setLetterSpacing(0.08f);
        deleteStamp.setBackground(UiUtils.roundedRectBorder(0xCC2C0B0E, UiUtils.COLOR_DELETE, UiUtils.dp(context, 3), UiUtils.dp(context, 10)));
        deleteStamp.setPadding(UiUtils.dp(context, 16), UiUtils.dp(context, 6), UiUtils.dp(context, 16), UiUtils.dp(context, 6));
        deleteStamp.setRotation(14f);
        deleteStamp.setAlpha(0f);
        LayoutParams delStampLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        delStampLp.gravity = Gravity.TOP | Gravity.END;
        delStampLp.setMargins(0, UiUtils.dp(context, 56), UiUtils.dp(context, 22), 0);
        addView(deleteStamp, delStampLp);
    }

    public void setMuteToggleListener(MuteToggleListener listener) {
        this.muteToggleListener = listener;
    }

    public MediaItem getCurrentItem() {
        return currentItem;
    }

    public void bind(MediaItem item, MediaThumbnailCache cache, boolean isActive, boolean isMuted) {
        releaseVideo();
        this.currentItem = item;
        this.activeCard = isActive;
        this.muted = isMuted;
        this.userPaused = false;
        this.photoCropMode = false;
        this.imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);

        updateSwipeFeedback(0f);
        pauseBadge.setVisibility(GONE);

        if (item == null) {
            expectedCacheKey = null;
            imageView.setImageBitmap(null);
            textureView.setVisibility(GONE);
            videoProgressTrack.setVisibility(GONE);
            muteButton.setVisibility(GONE);
            loadingBar.setVisibility(GONE);
            titleText.setText("");
            subtitleText.setText("");
            return;
        }

        // Media type badge
        if (item.isVideo) {
            String dur = item.durationMs > 0 ? " · " + MediaItem.formatDuration(item.durationMs) : "";
            typeBadge.setText("VIDEO" + dur);
            typeBadge.setBackground(UiUtils.roundedRect(0xCC6D28D9, UiUtils.dp(getContext(), 999)));
            muteButton.setVisibility(isActive ? VISIBLE : GONE);
            updateMuteIcon();
            videoProgressTrack.setVisibility(isActive ? VISIBLE : GONE);
            resetProgressFill();
        } else {
            typeBadge.setText("FOTO");
            typeBadge.setBackground(UiUtils.roundedRect(0xCC0284C7, UiUtils.dp(getContext(), 999)));
            muteButton.setVisibility(GONE);
            videoProgressTrack.setVisibility(GONE);
        }

        // Metadata
        titleText.setText(item.displayName);
        StringBuilder sub = new StringBuilder();
        sub.append(item.bucketName)
           .append(" · ")
           .append(MediaItem.formatSize(item.sizeBytes));
        String date = item.formatDate();
        if (!date.isEmpty()) {
            sub.append(" · ").append(date);
        }
        String res = item.formatResolution();
        if (!res.isEmpty()) {
            sub.append(" · ").append(res);
        }
        subtitleText.setText(sub.toString());

        // Load high-res image or instant video frame preview
        int targetSize = isActive ? 1280 : 720;
        final String key = MediaThumbnailCache.makeKey(item, targetSize);
        expectedCacheKey = key;

        Bitmap cached = cache.getCached(item, targetSize);
        if (cached != null && !cached.isRecycled()) {
            imageView.setImageBitmap(cached);
            loadingBar.setVisibility(GONE);
        } else {
            // Check if smaller cached preview exists to avoid blank flash
            Bitmap fallback = cache.getCached(item, 720);
            if (fallback != null && !fallback.isRecycled()) {
                imageView.setImageBitmap(fallback);
                loadingBar.setVisibility(GONE);
            } else {
                imageView.setImageBitmap(null);
                loadingBar.setVisibility(VISIBLE);
            }
            cache.load(getContext(), item, targetSize, new MediaThumbnailCache.Callback() {
                @Override
                public void onBitmapLoaded(String cacheKey, Bitmap bitmap) {
                    if (key.equals(expectedCacheKey)) {
                        loadingBar.setVisibility(GONE);
                        if (bitmap != null && !bitmap.isRecycled()) {
                            imageView.setImageBitmap(bitmap);
                        }
                    }
                }
            });
        }

        // Start video playback if active video card
        if (item.isVideo && isActive) {
            textureView.setAlpha(0f);
            textureView.setVisibility(VISIBLE);
            if (textureView.isAvailable()) {
                startVideoOnSurface(textureView.getSurfaceTexture());
            }
        } else {
            textureView.setVisibility(GONE);
        }
    }

    public void updateSwipeFeedback(float progress) {
        // progress in [-1f, +1f]: negative = left (HAPUS), positive = right (SIMPAN)
        float clamped = Math.max(-1f, Math.min(1f, progress));
        float abs = Math.abs(clamped);

        if (clamped > 0.04f) {
            float stampAlpha = Math.min(1f, (clamped - 0.04f) / 0.55f);
            keepStamp.setAlpha(stampAlpha);
            keepStamp.setScaleX(0.88f + 0.14f * stampAlpha);
            keepStamp.setScaleY(0.88f + 0.14f * stampAlpha);
            deleteStamp.setAlpha(0f);
            swipeTintOverlay.setBackgroundColor(UiUtils.COLOR_KEEP);
            swipeTintOverlay.setAlpha(abs * 0.22f);
        } else if (clamped < -0.04f) {
            float stampAlpha = Math.min(1f, (abs - 0.04f) / 0.55f);
            deleteStamp.setAlpha(stampAlpha);
            deleteStamp.setScaleX(0.88f + 0.14f * stampAlpha);
            deleteStamp.setScaleY(0.88f + 0.14f * stampAlpha);
            keepStamp.setAlpha(0f);
            swipeTintOverlay.setBackgroundColor(UiUtils.COLOR_DELETE);
            swipeTintOverlay.setAlpha(abs * 0.24f);
        } else {
            keepStamp.setAlpha(0f);
            deleteStamp.setAlpha(0f);
            swipeTintOverlay.setAlpha(0f);
        }
    }

    public void handleTap() {
        if (currentItem == null) return;
        if (currentItem.isVideo && activeCard) {
            togglePlayPause();
        } else {
            // Toggle photo fit-center vs center-crop on tap
            photoCropMode = !photoCropMode;
            imageView.setScaleType(photoCropMode ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
        }
    }

    public boolean isPointOnMuteButton(float x, float y) {
        if (muteButton.getVisibility() != VISIBLE) return false;
        return x >= muteButton.getLeft() - UiUtils.dp(getContext(), 8)
                && x <= muteButton.getRight() + UiUtils.dp(getContext(), 8)
                && y >= muteButton.getTop() - UiUtils.dp(getContext(), 8)
                && y <= muteButton.getBottom() + UiUtils.dp(getContext(), 8);
    }

    public void togglePlayPause() {
        if (mediaPlayer == null || !playerPrepared) return;
        try {
            if (mediaPlayer.isPlaying()) {
                mediaPlayer.pause();
                userPaused = true;
                pauseBadge.setVisibility(VISIBLE);
                uiHandler.removeCallbacks(progressTicker);
            } else {
                mediaPlayer.start();
                userPaused = false;
                pauseBadge.setVisibility(GONE);
                uiHandler.post(progressTicker);
            }
        } catch (Exception ignored) {
        }
    }

    public void setMuted(boolean muted) {
        this.muted = muted;
        updateMuteIcon();
        if (mediaPlayer != null && playerPrepared) {
            try {
                float vol = muted ? 0f : 1f;
                mediaPlayer.setVolume(vol, vol);
            } catch (Exception ignored) {
            }
        }
    }

    private void updateMuteIcon() {
        muteButton.setImageResource(muted ? R.drawable.ic_volume_off : R.drawable.ic_volume_on);
        muteButton.setColorFilter(muted ? 0xFFFCA5A5 : 0xFFFFFFFF);
    }

    public void pauseVideo() {
        uiHandler.removeCallbacks(progressTicker);
        if (mediaPlayer != null && playerPrepared) {
            try {
                if (mediaPlayer.isPlaying()) {
                    mediaPlayer.pause();
                }
            } catch (Exception ignored) {
            }
        }
    }

    public void resumeVideo() {
        if (activeCard && currentItem != null && currentItem.isVideo && !userPaused) {
            if (mediaPlayer != null && playerPrepared) {
                try {
                    if (!mediaPlayer.isPlaying()) {
                        mediaPlayer.start();
                        uiHandler.post(progressTicker);
                    }
                } catch (Exception ignored) {
                }
            } else if (textureView.isAvailable()) {
                startVideoOnSurface(textureView.getSurfaceTexture());
            }
        }
    }

    public void releaseVideo() {
        uiHandler.removeCallbacks(progressTicker);
        playerPrepared = false;
        videoWidth = 0;
        videoHeight = 0;
        if (mediaPlayer != null) {
            try {
                mediaPlayer.setOnPreparedListener(null);
                mediaPlayer.setOnVideoSizeChangedListener(null);
                mediaPlayer.setOnErrorListener(null);
                mediaPlayer.setSurface(null);
                mediaPlayer.stop();
            } catch (Exception ignored) {
            }
            try {
                mediaPlayer.release();
            } catch (Exception ignored) {
            }
            mediaPlayer = null;
        }
        if (videoSurface != null) {
            try {
                videoSurface.release();
            } catch (Exception ignored) {
            }
            videoSurface = null;
        }
    }

    private void resetProgressFill() {
        ViewGroup.LayoutParams lp = videoProgressFill.getLayoutParams();
        lp.width = 0;
        videoProgressFill.setLayoutParams(lp);
    }

    private void startVideoOnSurface(SurfaceTexture surfaceTexture) {
        if (!activeCard || currentItem == null || !currentItem.isVideo || surfaceTexture == null) {
            return;
        }
        releaseVideo();
        final MediaItem boundItem = currentItem;
        try {
            videoSurface = new Surface(surfaceTexture);
            final MediaPlayer mp = new MediaPlayer();
            mediaPlayer = mp;
            mp.setDataSource(getContext().getApplicationContext(), boundItem.uri);
            mp.setSurface(videoSurface);
            mp.setLooping(true);
            mp.setOnVideoSizeChangedListener(new MediaPlayer.OnVideoSizeChangedListener() {
                @Override
                public void onVideoSizeChanged(MediaPlayer player, int width, int height) {
                    if (player != mediaPlayer) return;
                    videoWidth = width;
                    videoHeight = height;
                    adjustVideoAspectRatio();
                }
            });
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer player) {
                    if (player != mediaPlayer || currentItem != boundItem) {
                        return;
                    }
                    playerPrepared = true;
                    videoWidth = player.getVideoWidth();
                    videoHeight = player.getVideoHeight();
                    adjustVideoAspectRatio();
                    float vol = muted ? 0f : 1f;
                    try {
                        player.setVolume(vol, vol);
                        if (!userPaused) {
                            player.start();
                            textureView.animate().alpha(1f).setDuration(140).start();
                            uiHandler.post(progressTicker);
                        }
                    } catch (Exception ignored) {
                    }
                }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer player, int what, int extra) {
                    textureView.setAlpha(0f);
                    return true;
                }
            });
            mp.prepareAsync();
        } catch (Exception ignored) {
            releaseVideo();
        }
    }

    private void adjustVideoAspectRatio() {
        int viewW = textureView.getWidth();
        int viewH = textureView.getHeight();
        if (viewW <= 0 || viewH <= 0 || videoWidth <= 0 || videoHeight <= 0) {
            return;
        }

        float viewAspect = (float) viewW / (float) viewH;
        float videoAspect = (float) videoWidth / (float) videoHeight;

        float scaleX = 1f;
        float scaleY = 1f;
        if (videoAspect > viewAspect) {
            // Video is wider than card: fit width, letterbox vertically
            scaleY = viewAspect / videoAspect;
        } else {
            // Video is taller than card: fit height, pillarbox horizontally
            scaleX = videoAspect / viewAspect;
        }

        Matrix matrix = new Matrix();
        matrix.setScale(scaleX, scaleY, viewW / 2f, viewH / 2f);
        textureView.setTransform(matrix);
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
        if (activeCard && currentItem != null && currentItem.isVideo) {
            startVideoOnSurface(surface);
        }
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
        adjustVideoAspectRatio();
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
        releaseVideo();
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture surface) {
    }
}
