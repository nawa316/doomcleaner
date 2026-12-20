package com.dumbcleaner.app;

import android.Manifest;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.app.RecoverableSecurityException;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final int REQ_PERMISSIONS = 1001;
    private static final int REQ_DELETE_CONFIRM = 1002;
    private static final int REQ_DELETE_RECOVERABLE = 1003;

    private static class SwipeAction {
        final MediaItem item;
        final boolean wasKeep;

        SwipeAction(MediaItem item, boolean wasKeep) {
            this.item = item;
            this.wasKeep = wasKeep;
        }
    }

    // Core state
    private SortStateStore stateStore;
    private MediaThumbnailCache thumbCache;
    private ExecutorService ioExecutor;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private MediaRepository.FilterMode currentMode = MediaRepository.FilterMode.MIXED;
    private MediaRepository.SortOrder currentSort = MediaRepository.SortOrder.NEWEST;
    private String selectedFolder = null; // null = Semua Folder

    private final List<MediaItem> rawLoadedItems = new ArrayList<>();
    private final Map<String, Integer> folderCounts = new LinkedHashMap<>();
    private final List<MediaItem> activeDeck = new ArrayList<>();
    private final List<MediaItem> trashQueue = new ArrayList<>();
    private final Set<String> trashKeys = new HashSet<>();
    private final Deque<SwipeAction> undoStack = new ArrayDeque<>();

    // Pending delete tracking
    private List<MediaItem> pendingDeleteBatch = new ArrayList<>();
    private final List<MediaItem> legacyDeletedItems = new ArrayList<>();
    private boolean pendingTrashMode = false;
    private int pendingRecoverableIndex = -1;

    // UI references
    private TextView counterPill;
    private TextView folderChip;
    private TextView sortChip;
    private TextView tabMixed;
    private TextView tabPhotos;
    private TextView tabVideos;

    private FrameLayout deckContainer;
    private LinearLayout leftCornerZone;
    private LinearLayout rightCornerZone;
    private TextView leftCornerText;
    private TextView rightCornerText;
    private MediaCardView backCard;
    private MediaCardView frontCard;

    private LinearLayout emptyStateView;
    private TextView emptyTitle;
    private TextView emptySubtitle;
    private TextView emptyActionBtn;
    private LinearLayout loadingOverlay;

    private FrameLayout btnDelete;
    private FrameLayout btnUndo;
    private FrameLayout btnKeep;
    private TextView trashBarButton;
    private TextView hintBanner;

    // Swipe gesture state
    private boolean isAnimatingSwipe = false;
    private boolean crossedThreshold = false;
    private float downRawX;
    private float downRawY;
    private float downLocalX;
    private float downLocalY;
    private boolean dragStarted = false;
    private boolean ignoreGesture = false;
    private int touchSlop;
    private VelocityTracker velocityTracker;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        stateStore = new SortStateStore(this);
        thumbCache = new MediaThumbnailCache();
        ioExecutor = Executors.newSingleThreadExecutor();
        touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();

        currentMode = stateStore.getFilterMode();
        currentSort = stateStore.getSortOrder();

        buildUi();
        updateModeTabsUi();
        updateSortChipUi();
        updateFolderChipUi();
        updateBottomControlsUi();

        if (hasMediaPermission()) {
            loadMediaAsync();
        } else {
            showPermissionState();
            requestMediaPermissions();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (frontCard != null && frontCard.getVisibility() == View.VISIBLE) {
            frontCard.resumeVideo();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (frontCard != null) {
            frontCard.pauseVideo();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (frontCard != null) frontCard.releaseVideo();
        if (backCard != null) backCard.releaseVideo();
        if (thumbCache != null) thumbCache.shutdown();
        if (ioExecutor != null) ioExecutor.shutdownNow();
    }

    // ==================== UI CONSTRUCTION ====================

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiUtils.COLOR_BG);
        root.setFitsSystemWindows(true);

        // 1. Top Header Bar
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(UiUtils.dp(this, 16), UiUtils.dp(this, 10), UiUtils.dp(this, 12), UiUtils.dp(this, 8));

        LinearLayout brandBox = new LinearLayout(this);
        brandBox.setOrientation(LinearLayout.HORIZONTAL);
        brandBox.setGravity(Gravity.CENTER_VERTICAL);

        TextView appTitle = new TextView(this);
        appTitle.setText("DumbCleaner");
        appTitle.setTextColor(UiUtils.COLOR_TEXT_PRIMARY);
        appTitle.setTextSize(20f);
        appTitle.setTypeface(Typeface.DEFAULT_BOLD);
        brandBox.addView(appTitle);

        counterPill = new TextView(this);
        counterPill.setTextColor(UiUtils.COLOR_ACCENT);
        counterPill.setTextSize(11.5f);
        counterPill.setTypeface(Typeface.DEFAULT_BOLD);
        counterPill.setBackground(UiUtils.roundedRect(0x2238BDF8, UiUtils.dp(this, 999)));
        counterPill.setPadding(UiUtils.dp(this, 9), UiUtils.dp(this, 3), UiUtils.dp(this, 9), UiUtils.dp(this, 3));
        counterPill.setText("0");
        LinearLayout.LayoutParams cntLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        cntLp.leftMargin = UiUtils.dp(this, 8);
        brandBox.addView(counterPill, cntLp);

        header.addView(brandBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Sort chip
        sortChip = new TextView(this);
        sortChip.setTextColor(UiUtils.COLOR_TEXT_SECONDARY);
        sortChip.setTextSize(11.5f);
        sortChip.setTypeface(Typeface.DEFAULT_BOLD);
        sortChip.setBackground(UiUtils.roundedRectBorder(
                UiUtils.COLOR_SURFACE, UiUtils.COLOR_BORDER, UiUtils.dp(this, 1), UiUtils.dp(this, 999)
        ));
        sortChip.setPadding(UiUtils.dp(this, 10), UiUtils.dp(this, 6), UiUtils.dp(this, 10), UiUtils.dp(this, 6));
        sortChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSortPicker();
            }
        });
        LinearLayout.LayoutParams sortLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        sortLp.rightMargin = UiUtils.dp(this, 6);
        header.addView(sortChip, sortLp);

        // Folder chip
        folderChip = new TextView(this);
        folderChip.setTextColor(UiUtils.COLOR_TEXT_PRIMARY);
        folderChip.setTextSize(11.5f);
        folderChip.setTypeface(Typeface.DEFAULT_BOLD);
        folderChip.setMaxWidth(UiUtils.dp(this, 118));
        folderChip.setSingleLine(true);
        folderChip.setBackground(UiUtils.roundedRectBorder(
                UiUtils.COLOR_SURFACE, UiUtils.COLOR_BORDER, UiUtils.dp(this, 1), UiUtils.dp(this, 999)
        ));
        folderChip.setPadding(UiUtils.dp(this, 10), UiUtils.dp(this, 6), UiUtils.dp(this, 10), UiUtils.dp(this, 6));
        folderChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showFolderPicker();
            }
        });
        LinearLayout.LayoutParams foldLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        foldLp.rightMargin = UiUtils.dp(this, 4);
        header.addView(folderChip, foldLp);

        // Overflow menu button
        final ImageView moreBtn = new ImageView(this);
        moreBtn.setImageResource(R.drawable.ic_more);
        moreBtn.setColorFilter(UiUtils.COLOR_TEXT_SECONDARY);
        int mp = UiUtils.dp(this, 6);
        moreBtn.setPadding(mp, mp, mp, mp);
        moreBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showOptionsMenu(moreBtn);
            }
        });
        header.addView(moreBtn, new LinearLayout.LayoutParams(UiUtils.dp(this, 34), UiUtils.dp(this, 34)));

        root.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 2. Mode Switcher Segmented Pill Bar (Campur | Foto | Video)
        LinearLayout modeBar = new LinearLayout(this);
        modeBar.setOrientation(LinearLayout.HORIZONTAL);
        modeBar.setBackground(UiUtils.roundedRectBorder(
                UiUtils.COLOR_SURFACE, UiUtils.COLOR_BORDER, UiUtils.dp(this, 1), UiUtils.dp(this, 999)
        ));
        int pad3 = UiUtils.dp(this, 3);
        modeBar.setPadding(pad3, pad3, pad3, pad3);

        tabMixed = createModeTab("Campur", MediaRepository.FilterMode.MIXED);
        tabPhotos = createModeTab("Foto", MediaRepository.FilterMode.PHOTOS);
        tabVideos = createModeTab("Video", MediaRepository.FilterMode.VIDEOS);

        modeBar.addView(tabMixed, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        modeBar.addView(tabPhotos, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        modeBar.addView(tabVideos, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams modeBarLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        modeBarLp.setMargins(UiUtils.dp(this, 16), UiUtils.dp(this, 2), UiUtils.dp(this, 16), UiUtils.dp(this, 8));
        root.addView(modeBar, modeBarLp);

        // 3. Corner Drop-Zone Strip (Top-Left = HAPUS, Top-Right = SIMPAN)
        LinearLayout cornerRow = new LinearLayout(this);
        cornerRow.setOrientation(LinearLayout.HORIZONTAL);
        cornerRow.setGravity(Gravity.CENTER_VERTICAL);
        cornerRow.setPadding(UiUtils.dp(this, 16), UiUtils.dp(this, 2), UiUtils.dp(this, 16), UiUtils.dp(this, 6));

        leftCornerZone = new LinearLayout(this);
        leftCornerZone.setOrientation(LinearLayout.HORIZONTAL);
        leftCornerZone.setGravity(Gravity.CENTER_VERTICAL);
        leftCornerZone.setPadding(UiUtils.dp(this, 12), UiUtils.dp(this, 6), UiUtils.dp(this, 12), UiUtils.dp(this, 6));
        leftCornerZone.setBackground(UiUtils.roundedRectBorder(
                UiUtils.COLOR_DELETE_BG, 0x66EF4444, UiUtils.dp(this, 1), UiUtils.dp(this, 999)
        ));
        ImageView leftIcon = new ImageView(this);
        leftIcon.setImageResource(R.drawable.ic_trash);
        leftIcon.setColorFilter(UiUtils.COLOR_DELETE);
        leftCornerZone.addView(leftIcon, new LinearLayout.LayoutParams(UiUtils.dp(this, 15), UiUtils.dp(this, 15)));
        leftCornerText = new TextView(this);
        leftCornerText.setText("  ↖ HAPUS");
        leftCornerText.setTextColor(0xFFFCA5A5);
        leftCornerText.setTextSize(11.5f);
        leftCornerText.setTypeface(Typeface.DEFAULT_BOLD);
        leftCornerZone.addView(leftCornerText);
        leftCornerZone.setAlpha(0.75f);

        View spacer = new View(this);

        rightCornerZone = new LinearLayout(this);
        rightCornerZone.setOrientation(LinearLayout.HORIZONTAL);
        rightCornerZone.setGravity(Gravity.CENTER_VERTICAL);
        rightCornerZone.setPadding(UiUtils.dp(this, 12), UiUtils.dp(this, 6), UiUtils.dp(this, 12), UiUtils.dp(this, 6));
        rightCornerZone.setBackground(UiUtils.roundedRectBorder(
                UiUtils.COLOR_KEEP_BG, 0x6610B981, UiUtils.dp(this, 1), UiUtils.dp(this, 999)
        ));
        rightCornerText = new TextView(this);
        rightCornerText.setText("SIMPAN ↗  ");
        rightCornerText.setTextColor(0xFF6EE7B7);
        rightCornerText.setTextSize(11.5f);
        rightCornerText.setTypeface(Typeface.DEFAULT_BOLD);
        rightCornerZone.addView(rightCornerText);
        ImageView rightIcon = new ImageView(this);
        rightIcon.setImageResource(R.drawable.ic_check);
        rightIcon.setColorFilter(UiUtils.COLOR_KEEP);
        rightCornerZone.addView(rightIcon, new LinearLayout.LayoutParams(UiUtils.dp(this, 15), UiUtils.dp(this, 15)));
        rightCornerZone.setAlpha(0.75f);

        cornerRow.addView(leftCornerZone);
        cornerRow.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        cornerRow.addView(rightCornerZone);

        root.addView(cornerRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 4. Center Swipe Deck Container
        deckContainer = new FrameLayout(this);
        deckContainer.setClipChildren(false);
        deckContainer.setClipToPadding(false);

        int cardMarginH = UiUtils.dp(this, 18);
        int cardMarginV = UiUtils.dp(this, 6);

        backCard = new MediaCardView(this);
        backCard.setScaleX(0.93f);
        backCard.setScaleY(0.93f);
        backCard.setAlpha(0.60f);
        backCard.setVisibility(View.GONE);
        FrameLayout.LayoutParams backLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        );
        backLp.setMargins(cardMarginH, cardMarginV, cardMarginH, cardMarginV);
        deckContainer.addView(backCard, backLp);

        frontCard = new MediaCardView(this);
        frontCard.setVisibility(View.GONE);
        frontCard.setMuteToggleListener(new MediaCardView.MuteToggleListener() {
            @Override
            public void onMuteToggled(boolean muted) {
                stateStore.setVideoMuted(muted);
            }
        });
        setupSwipeTouchListener(frontCard);
        FrameLayout.LayoutParams frontLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        );
        frontLp.setMargins(cardMarginH, cardMarginV, cardMarginH, cardMarginV);
        deckContainer.addView(frontCard, frontLp);

        // Empty / Permission state overlay
        emptyStateView = new LinearLayout(this);
        emptyStateView.setOrientation(LinearLayout.VERTICAL);
        emptyStateView.setGravity(Gravity.CENTER);
        emptyStateView.setPadding(UiUtils.dp(this, 32), UiUtils.dp(this, 24), UiUtils.dp(this, 32), UiUtils.dp(this, 24));
        emptyStateView.setBackground(UiUtils.roundedRectBorder(
                UiUtils.COLOR_SURFACE, UiUtils.COLOR_BORDER, UiUtils.dp(this, 1), UiUtils.dp(this, 22)
        ));
        emptyStateView.setVisibility(View.GONE);

        emptyTitle = new TextView(this);
        emptyTitle.setTextColor(UiUtils.COLOR_TEXT_PRIMARY);
        emptyTitle.setTextSize(18f);
        emptyTitle.setTypeface(Typeface.DEFAULT_BOLD);
        emptyTitle.setGravity(Gravity.CENTER);
        emptyStateView.addView(emptyTitle);

        emptySubtitle = new TextView(this);
        emptySubtitle.setTextColor(UiUtils.COLOR_TEXT_SECONDARY);
        emptySubtitle.setTextSize(13.5f);
        emptySubtitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams esLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        esLp.topMargin = UiUtils.dp(this, 8);
        esLp.bottomMargin = UiUtils.dp(this, 20);
        emptyStateView.addView(emptySubtitle, esLp);

        emptyActionBtn = new TextView(this);
        emptyActionBtn.setTextColor(0xFFFFFFFF);
        emptyActionBtn.setTextSize(14f);
        emptyActionBtn.setTypeface(Typeface.DEFAULT_BOLD);
        emptyActionBtn.setGravity(Gravity.CENTER);
        emptyActionBtn.setBackground(UiUtils.roundedRect(UiUtils.COLOR_KEEP, UiUtils.dp(this, 999)));
        emptyActionBtn.setPadding(UiUtils.dp(this, 24), UiUtils.dp(this, 12), UiUtils.dp(this, 24), UiUtils.dp(this, 12));
        emptyStateView.addView(emptyActionBtn);

        FrameLayout.LayoutParams emptyLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        emptyLp.gravity = Gravity.CENTER;
        emptyLp.setMargins(UiUtils.dp(this, 24), 0, UiUtils.dp(this, 24), 0);
        deckContainer.addView(emptyStateView, emptyLp);

        // Loading overlay
        loadingOverlay = new LinearLayout(this);
        loadingOverlay.setOrientation(LinearLayout.VERTICAL);
        loadingOverlay.setGravity(Gravity.CENTER);
        loadingOverlay.setVisibility(View.GONE);
        ProgressBar pb = new ProgressBar(this);
        loadingOverlay.addView(pb);
        TextView loadTxt = new TextView(this);
        loadTxt.setText("Memindai galeri...");
        loadTxt.setTextColor(UiUtils.COLOR_TEXT_SECONDARY);
        loadTxt.setTextSize(13.5f);
        LinearLayout.LayoutParams ltLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        ltLp.topMargin = UiUtils.dp(this, 12);
        loadingOverlay.addView(loadTxt, ltLp);
        deckContainer.addView(loadingOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ));

        root.addView(deckContainer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 5. Bottom Action Controls (Hapus | Undo | Simpan)
        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setGravity(Gravity.CENTER);
        actionRow.setPadding(UiUtils.dp(this, 16), UiUtils.dp(this, 10), UiUtils.dp(this, 16), UiUtils.dp(this, 8));

        btnDelete = createCircleButton(R.drawable.ic_trash, UiUtils.COLOR_DELETE, UiUtils.COLOR_DELETE_BG, 58, 25);
        btnDelete.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                triggerProgrammaticSwipe(false);
            }
        });

        btnUndo = createCircleButton(R.drawable.ic_undo, 0xFFFBBF24, UiUtils.COLOR_SURFACE_ELEVATED, 46, 21);
        btnUndo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                performUndo();
            }
        });

        btnKeep = createCircleButton(R.drawable.ic_check, UiUtils.COLOR_KEEP, UiUtils.COLOR_KEEP_BG, 58, 27);
        btnKeep.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                triggerProgrammaticSwipe(true);
            }
        });

        actionRow.addView(btnDelete);
        LinearLayout.LayoutParams undoLp = (LinearLayout.LayoutParams) btnUndo.getLayoutParams();
        undoLp.leftMargin = UiUtils.dp(this, 26);
        undoLp.rightMargin = UiUtils.dp(this, 26);
        actionRow.addView(btnUndo, undoLp);
        actionRow.addView(btnKeep);

        root.addView(actionRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 6. Bottom Trash Queue Bar / Swipe Hint
        FrameLayout bottomSlot = new FrameLayout(this);
        bottomSlot.setPadding(UiUtils.dp(this, 16), UiUtils.dp(this, 2), UiUtils.dp(this, 16), UiUtils.dp(this, 12));

        trashBarButton = new TextView(this);
        trashBarButton.setTextColor(0xFFFFFFFF);
        trashBarButton.setTextSize(13.5f);
        trashBarButton.setTypeface(Typeface.DEFAULT_BOLD);
        trashBarButton.setGravity(Gravity.CENTER);
        trashBarButton.setBackground(UiUtils.roundedRect(UiUtils.COLOR_DELETE, UiUtils.dp(this, 14)));
        trashBarButton.setPadding(UiUtils.dp(this, 16), UiUtils.dp(this, 12), UiUtils.dp(this, 16), UiUtils.dp(this, 12));
        trashBarButton.setVisibility(View.GONE);
        trashBarButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openTrashReviewDialog();
            }
        });
        bottomSlot.addView(trashBarButton, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        hintBanner = new TextView(this);
        hintBanner.setText("Geser ke pojok kiri untuk hapus · pojok kanan untuk simpan");
        hintBanner.setTextColor(UiUtils.COLOR_TEXT_MUTED);
        hintBanner.setTextSize(11.5f);
        hintBanner.setGravity(Gravity.CENTER);
        hintBanner.setPadding(UiUtils.dp(this, 8), UiUtils.dp(this, 10), UiUtils.dp(this, 8), UiUtils.dp(this, 10));
        bottomSlot.addView(hintBanner, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        root.addView(bottomSlot, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
    }

    private TextView createModeTab(String label, final MediaRepository.FilterMode mode) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(13f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(UiUtils.dp(this, 8), UiUtils.dp(this, 8), UiUtils.dp(this, 8), UiUtils.dp(this, 8));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (currentMode != mode) {
                    currentMode = mode;
                    stateStore.setFilterMode(mode);
                    selectedFolder = null;
                    updateModeTabsUi();
                    updateFolderChipUi();
                    if (hasMediaPermission()) {
                        loadMediaAsync();
                    }
                }
            }
        });
        return tv;
    }

    private FrameLayout createCircleButton(int iconRes, int tintColor, int bgColor, int sizeDp, int iconDp) {
        FrameLayout fl = new FrameLayout(this);
        fl.setBackground(UiUtils.ovalBorder(bgColor, UiUtils.withAlpha(tintColor, 140), UiUtils.dp(this, 1.5f)));
        fl.setElevation(UiUtils.dp(this, 4));
        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setColorFilter(tintColor);
        FrameLayout.LayoutParams ivLp = new FrameLayout.LayoutParams(UiUtils.dp(this, iconDp), UiUtils.dp(this, iconDp));
        ivLp.gravity = Gravity.CENTER;
        fl.addView(iv, ivLp);
        fl.setLayoutParams(new LinearLayout.LayoutParams(UiUtils.dp(this, sizeDp), UiUtils.dp(this, sizeDp)));
        return fl;
    }

    private void updateModeTabsUi() {
        styleTab(tabMixed, currentMode == MediaRepository.FilterMode.MIXED);
        styleTab(tabPhotos, currentMode == MediaRepository.FilterMode.PHOTOS);
        styleTab(tabVideos, currentMode == MediaRepository.FilterMode.VIDEOS);
    }

    private void styleTab(TextView tab, boolean active) {
        if (active) {
            tab.setTextColor(UiUtils.COLOR_TEXT_PRIMARY);
            tab.setBackground(UiUtils.roundedRectBorder(
                    0xFF1E293B, 0xFF38BDF8, UiUtils.dp(this, 1), UiUtils.dp(this, 999)
            ));
        } else {
            tab.setTextColor(UiUtils.COLOR_TEXT_SECONDARY);
            tab.setBackground(null);
        }
    }

    private void updateSortChipUi() {
        switch (currentSort) {
            case OLDEST:
                sortChip.setText("Terlama");
                break;
            case LARGEST:
                sortChip.setText("Terbesar");
                break;
            default:
                sortChip.setText("Terbaru");
                break;
        }
    }

    private void updateFolderChipUi() {
        if (selectedFolder == null) {
            folderChip.setText("Semua ▾");
        } else {
            folderChip.setText(selectedFolder + " ▾");
        }
    }

    private void updateBottomControlsUi() {
        boolean hasCards = !activeDeck.isEmpty();
        btnDelete.setEnabled(hasCards);
        btnDelete.setAlpha(hasCards ? 1f : 0.35f);
        btnKeep.setEnabled(hasCards);
        btnKeep.setAlpha(hasCards ? 1f : 0.35f);

        boolean canUndo = !undoStack.isEmpty();
        btnUndo.setEnabled(canUndo);
        btnUndo.setAlpha(canUndo ? 1f : 0.32f);

        counterPill.setText(activeDeck.size() + " sisa");

        if (trashQueue.isEmpty()) {
            trashBarButton.setVisibility(View.GONE);
            hintBanner.setVisibility(View.VISIBLE);
        } else {
            long totalBytes = 0L;
            for (MediaItem m : trashQueue) {
                totalBytes += m.sizeBytes;
            }
            trashBarButton.setText("Review & Hapus (" + trashQueue.size() + " file · " + MediaItem.formatSize(totalBytes) + ")");
            trashBarButton.setVisibility(View.VISIBLE);
            hintBanner.setVisibility(View.GONE);
        }
    }

    // ==================== SWIPE GESTURE & CORNER PHYSICS ====================

    private void setupSwipeTouchListener(final MediaCardView card) {
        card.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (isAnimatingSwipe || activeDeck.isEmpty()) {
                    return false;
                }

                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        if (card.isPointOnMuteButton(event.getX(), event.getY())) {
                            ignoreGesture = true;
                            return false;
                        }
                        ignoreGesture = false;
                        dragStarted = false;
                        crossedThreshold = false;
                        downRawX = event.getRawX();
                        downRawY = event.getRawY();
                        downLocalX = event.getX();
                        downLocalY = event.getY();
                        if (velocityTracker != null) {
                            velocityTracker.recycle();
                        }
                        velocityTracker = VelocityTracker.obtain();
                        velocityTracker.addMovement(event);
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        if (ignoreGesture) return false;
                        if (velocityTracker != null) {
                            velocityTracker.addMovement(event);
                        }
                        float dx = event.getRawX() - downRawX;
                        float dy = event.getRawY() - downRawY;
                        if (!dragStarted && Math.hypot(dx, dy) > touchSlop) {
                            dragStarted = true;
                        }
                        if (dragStarted) {
                            float cardW = Math.max(1f, card.getWidth());
                            float threshold = cardW * 0.27f;

                            // Smooth 2D corner drag
                            card.setTranslationX(dx);
                            card.setTranslationY(dy * 0.72f);
                            card.setRotation((dx / cardW) * 16f);

                            // Slight upward corner pull boost when dragging diagonally upward
                            float cornerBoost = (dy < 0f && Math.abs(dx) > touchSlop)
                                    ? Math.min(0.18f, Math.abs(dy) / (cardW * 2.5f))
                                    : 0f;
                            float rawProgress = dx / threshold;
                            float progress = rawProgress >= 0f
                                    ? Math.min(1f, rawProgress + (rawProgress > 0.1f ? cornerBoost : 0f))
                                    : Math.max(-1f, rawProgress - (rawProgress < -0.1f ? cornerBoost : 0f));

                            card.updateSwipeFeedback(progress);
                            updateCornerTargets(progress);
                            updateBackCardFollow(Math.abs(progress));

                            boolean nowCrossed = Math.abs(progress) >= 0.98f;
                            if (nowCrossed && !crossedThreshold) {
                                crossedThreshold = true;
                                UiUtils.hapticTick(MainActivity.this, 14);
                            } else if (!nowCrossed && crossedThreshold) {
                                crossedThreshold = false;
                            }
                        }
                        return true;

                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (ignoreGesture) {
                            ignoreGesture = false;
                            return false;
                        }
                        float totalDx = event.getRawX() - downRawX;
                        float totalDy = event.getRawY() - downRawY;
                        float vx = 0f;
                        if (velocityTracker != null) {
                            velocityTracker.computeCurrentVelocity(1000);
                            vx = velocityTracker.getXVelocity();
                            velocityTracker.recycle();
                            velocityTracker = null;
                        }

                        if (!dragStarted && Math.hypot(totalDx, totalDy) <= touchSlop * 1.5f) {
                            card.handleTap();
                            return true;
                        }

                        float w = Math.max(1f, card.getWidth());
                        float commitDist = w * 0.27f;

                        if (totalDx > commitDist || (totalDx > w * 0.12f && vx > 900f)) {
                            animateCardOutToCorner(true);
                        } else if (totalDx < -commitDist || (totalDx < -w * 0.12f && vx < -900f)) {
                            animateCardOutToCorner(false);
                        } else {
                            snapCardBackToCenter();
                        }
                        return true;
                }
                return false;
            }
        });
    }

    private void updateCornerTargets(float progress) {
        if (progress > 0.05f) {
            float p = Math.min(1f, progress);
            rightCornerZone.setAlpha(0.75f + 0.25f * p);
            rightCornerZone.setScaleX(1f + 0.16f * p);
            rightCornerZone.setScaleY(1f + 0.16f * p);
            rightCornerZone.setBackground(UiUtils.roundedRectBorder(
                    UiUtils.withAlpha(UiUtils.COLOR_KEEP, (int) (41 + 190 * p)),
                    UiUtils.COLOR_KEEP,
                    UiUtils.dp(this, 1.5f),
                    UiUtils.dp(this, 999)
            ));
            rightCornerText.setTextColor(p > 0.55f ? 0xFFFFFFFF : 0xFF6EE7B7);

            resetLeftCornerTarget();
        } else if (progress < -0.05f) {
            float p = Math.min(1f, -progress);
            leftCornerZone.setAlpha(0.75f + 0.25f * p);
            leftCornerZone.setScaleX(1f + 0.16f * p);
            leftCornerZone.setScaleY(1f + 0.16f * p);
            leftCornerZone.setBackground(UiUtils.roundedRectBorder(
                    UiUtils.withAlpha(UiUtils.COLOR_DELETE, (int) (41 + 195 * p)),
                    UiUtils.COLOR_DELETE,
                    UiUtils.dp(this, 1.5f),
                    UiUtils.dp(this, 999)
            ));
            leftCornerText.setTextColor(p > 0.55f ? 0xFFFFFFFF : 0xFFFCA5A5);

            resetRightCornerTarget();
        } else {
            resetLeftCornerTarget();
            resetRightCornerTarget();
        }
    }

    private void resetLeftCornerTarget() {
        leftCornerZone.setAlpha(0.75f);
        leftCornerZone.setScaleX(1f);
        leftCornerZone.setScaleY(1f);
        leftCornerZone.setBackground(UiUtils.roundedRectBorder(
                UiUtils.COLOR_DELETE_BG, 0x66EF4444, UiUtils.dp(this, 1), UiUtils.dp(this, 999)
        ));
        leftCornerText.setTextColor(0xFFFCA5A5);
    }

    private void resetRightCornerTarget() {
        rightCornerZone.setAlpha(0.75f);
        rightCornerZone.setScaleX(1f);
        rightCornerZone.setScaleY(1f);
        rightCornerZone.setBackground(UiUtils.roundedRectBorder(
                UiUtils.COLOR_KEEP_BG, 0x6610B981, UiUtils.dp(this, 1), UiUtils.dp(this, 999)
        ));
        rightCornerText.setTextColor(0xFF6EE7B7);
    }

    private void updateBackCardFollow(float absProgress) {
        if (backCard.getVisibility() != View.VISIBLE) return;
        float p = Math.max(0f, Math.min(1f, absProgress));
        float scale = 0.93f + 0.07f * p;
        backCard.setScaleX(scale);
        backCard.setScaleY(scale);
        backCard.setAlpha(0.60f + 0.40f * p);
    }

    private void snapCardBackToCenter() {
        frontCard.animate()
                .translationX(0f)
                .translationY(0f)
                .rotation(0f)
                .setDuration(240)
                .setInterpolator(new OvershootInterpolator(1.1f))
                .setListener(null)
                .start();
        frontCard.updateSwipeFeedback(0f);
        resetLeftCornerTarget();
        resetRightCornerTarget();
        if (backCard.getVisibility() == View.VISIBLE) {
            backCard.animate()
                    .scaleX(0.93f)
                    .scaleY(0.93f)
                    .alpha(0.60f)
                    .setDuration(200)
                    .start();
        }
    }

    private void triggerProgrammaticSwipe(boolean keep) {
        if (isAnimatingSwipe || activeDeck.isEmpty()) return;
        frontCard.updateSwipeFeedback(keep ? 1f : -1f);
        updateCornerTargets(keep ? 1f : -1f);
        UiUtils.hapticTick(this, 14);
        animateCardOutToCorner(keep);
    }

    private void animateCardOutToCorner(final boolean keep) {
        if (isAnimatingSwipe || activeDeck.isEmpty()) return;
        isAnimatingSwipe = true;
        frontCard.pauseVideo();

        float targetX = (keep ? 1f : -1f) * Math.max(deckContainer.getWidth(), 800) * 1.18f;
        float targetY = -Math.max(deckContainer.getHeight(), 800) * 0.42f;
        float targetRot = keep ? 24f : -24f;

        if (backCard.getVisibility() == View.VISIBLE) {
            backCard.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(210)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }

        frontCard.animate()
                .translationX(targetX)
                .translationY(targetY)
                .rotation(targetRot)
                .scaleX(0.72f)
                .scaleY(0.72f)
                .alpha(0f)
                .setDuration(220)
                .setInterpolator(new DecelerateInterpolator())
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        frontCard.animate().setListener(null);
                        onSwipeCommitted(keep);
                        isAnimatingSwipe = false;
                    }
                })
                .start();
    }

    private void onSwipeCommitted(boolean keep) {
        if (activeDeck.isEmpty()) return;
        MediaItem swiped = activeDeck.remove(0);

        if (keep) {
            stateStore.markKept(swiped);
        } else {
            if (!trashKeys.contains(swiped.uniqueKey())) {
                trashKeys.add(swiped.uniqueKey());
                trashQueue.add(swiped);
            }
        }
        undoStack.push(new SwipeAction(swiped, keep));

        resetFrontCardTransform();
        resetLeftCornerTarget();
        resetRightCornerTarget();
        renderDeck();
    }

    private void performUndo() {
        if (isAnimatingSwipe || undoStack.isEmpty()) return;
        SwipeAction last = undoStack.pop();
        if (last.wasKeep) {
            stateStore.unmarkKept(last.item);
        } else {
            trashKeys.remove(last.item.uniqueKey());
            for (int i = trashQueue.size() - 1; i >= 0; i--) {
                if (trashQueue.get(i).uniqueKey().equals(last.item.uniqueKey())) {
                    trashQueue.remove(i);
                    break;
                }
            }
        }

        boolean matchesMode = currentMode == MediaRepository.FilterMode.MIXED
                || (currentMode == MediaRepository.FilterMode.VIDEOS && last.item.isVideo)
                || (currentMode == MediaRepository.FilterMode.PHOTOS && !last.item.isVideo);
        boolean matchesFolder = selectedFolder == null || selectedFolder.equals(last.item.bucketName);

        if (matchesMode && matchesFolder) {
            // Put back at front of deck (avoid duplicates)
            for (int i = activeDeck.size() - 1; i >= 0; i--) {
                if (activeDeck.get(i).uniqueKey().equals(last.item.uniqueKey())) {
                    activeDeck.remove(i);
                }
            }
            activeDeck.add(0, last.item);
        } else {
            Toast.makeText(this, "Undo: " + last.item.displayName + " dikembalikan", Toast.LENGTH_SHORT).show();
        }

        UiUtils.hapticTick(this, 12);
        renderDeck();

        if (!matchesMode || !matchesFolder) {
            return;
        }

        // Subtle reverse entrance from the corner it came from
        float startX = (last.wasKeep ? 1f : -1f) * UiUtils.dp(this, 180);
        float startY = -UiUtils.dp(this, 90);
        frontCard.setTranslationX(startX);
        frontCard.setTranslationY(startY);
        frontCard.setRotation(last.wasKeep ? 12f : -12f);
        frontCard.setAlpha(0.2f);
        frontCard.animate()
                .translationX(0f)
                .translationY(0f)
                .rotation(0f)
                .alpha(1f)
                .setDuration(240)
                .setInterpolator(new DecelerateInterpolator())
                .setListener(null)
                .start();
    }

    private void resetFrontCardTransform() {
        frontCard.animate().cancel();
        frontCard.setTranslationX(0f);
        frontCard.setTranslationY(0f);
        frontCard.setRotation(0f);
        frontCard.setScaleX(1f);
        frontCard.setScaleY(1f);
        frontCard.setAlpha(1f);
        frontCard.updateSwipeFeedback(0f);
    }

    // ==================== DATA LOADING & DECK RENDERING ====================

    private void loadMediaAsync() {
        frontCard.releaseVideo();
        frontCard.setVisibility(View.GONE);
        backCard.setVisibility(View.GONE);
        emptyStateView.setVisibility(View.GONE);
        loadingOverlay.setVisibility(View.VISIBLE);

        final MediaRepository.FilterMode modeSnapshot = currentMode;
        final MediaRepository.SortOrder sortSnapshot = currentSort;

        ioExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final MediaRepository.LoadResult res = MediaRepository.loadAllMedia(
                        getApplicationContext(), modeSnapshot, sortSnapshot
                );
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        loadingOverlay.setVisibility(View.GONE);
                        rawLoadedItems.clear();
                        rawLoadedItems.addAll(res.allItems);
                        folderCounts.clear();
                        folderCounts.putAll(res.folderCounts);
                        if (selectedFolder != null && !folderCounts.containsKey(selectedFolder)) {
                            selectedFolder = null;
                            updateFolderChipUi();
                        }
                        rebuildActiveDeck();
                    }
                });
            }
        });
    }

    private void rebuildActiveDeck() {
        activeDeck.clear();
        boolean hideKept = stateStore.isHideKept();

        for (MediaItem item : rawLoadedItems) {
            if (selectedFolder != null && !selectedFolder.equals(item.bucketName)) {
                continue;
            }
            if (trashKeys.contains(item.uniqueKey())) {
                continue;
            }
            if (hideKept && stateStore.isKept(item)) {
                continue;
            }
            activeDeck.add(item);
        }

        renderDeck();
    }

    private void renderDeck() {
        updateBottomControlsUi();

        if (!hasMediaPermission()) {
            showPermissionState();
            return;
        }

        if (activeDeck.isEmpty()) {
            frontCard.releaseVideo();
            frontCard.setVisibility(View.GONE);
            backCard.setVisibility(View.GONE);
            showEmptyDeckState();
            return;
        }

        emptyStateView.setVisibility(View.GONE);
        resetFrontCardTransform();

        MediaItem top = activeDeck.get(0);
        frontCard.setVisibility(View.VISIBLE);
        frontCard.bind(top, thumbCache, true, stateStore.isVideoMuted());

        if (activeDeck.size() > 1) {
            MediaItem next = activeDeck.get(1);
            backCard.animate().cancel();
            backCard.setScaleX(0.93f);
            backCard.setScaleY(0.93f);
            backCard.setAlpha(0.60f);
            backCard.setVisibility(View.VISIBLE);
            backCard.bind(next, thumbCache, false, true);
        } else {
            backCard.setVisibility(View.GONE);
            backCard.bind(null, thumbCache, false, true);
        }

        // Preload upcoming 2 items in background for instant swiping
        for (int i = 1; i <= 2 && i < activeDeck.size(); i++) {
            thumbCache.preload(this, activeDeck.get(i), 1280);
        }
    }

    private void showPermissionState() {
        loadingOverlay.setVisibility(View.GONE);
        frontCard.releaseVideo();
        frontCard.setVisibility(View.GONE);
        backCard.setVisibility(View.GONE);
        emptyStateView.setVisibility(View.VISIBLE);

        emptyTitle.setText("Izin Akses Foto & Video");
        emptySubtitle.setText("DumbCleaner membutuhkan akses galeri agar bisa menampilkan preview foto dan video untuk disortir.");
        emptyActionBtn.setText("Berikan Izin");
        emptyActionBtn.setBackground(UiUtils.roundedRect(UiUtils.COLOR_ACCENT, UiUtils.dp(this, 999)));
        emptyActionBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestMediaPermissions();
            }
        });
    }

    private void showEmptyDeckState() {
        emptyStateView.setVisibility(View.VISIBLE);

        if (!trashQueue.isEmpty()) {
            emptyTitle.setText("Semua Media Sudah Disortir!");
            emptySubtitle.setText("Ada " + trashQueue.size() + " file di antrean hapus. Ketuk tombol di bawah untuk meninjau & menghapus.");
            emptyActionBtn.setText("Review & Hapus (" + trashQueue.size() + ")");
            emptyActionBtn.setBackground(UiUtils.roundedRect(UiUtils.COLOR_DELETE, UiUtils.dp(this, 999)));
            emptyActionBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openTrashReviewDialog();
                }
            });
        } else if (stateStore.isHideKept() && stateStore.getKeptCount() > 0 && !rawLoadedItems.isEmpty()) {
            emptyTitle.setText("Semua Media di Mode Ini Sudah Disimpan");
            emptySubtitle.setText("Kamu sudah menandai " + stateStore.getKeptCount() + " file sebagai Simpan. Ingin sortir ulang semuanya?");
            emptyActionBtn.setText("Reset Riwayat Simpan");
            emptyActionBtn.setBackground(UiUtils.roundedRect(UiUtils.COLOR_KEEP, UiUtils.dp(this, 999)));
            emptyActionBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    stateStore.clearKeptHistory();
                    rebuildActiveDeck();
                }
            });
        } else {
            String modeLabel = currentMode == MediaRepository.FilterMode.PHOTOS ? "foto"
                    : (currentMode == MediaRepository.FilterMode.VIDEOS ? "video" : "foto atau video");
            emptyTitle.setText("Tidak Ada Media");
            emptySubtitle.setText("Tidak ditemukan " + modeLabel + (selectedFolder != null ? " di folder " + selectedFolder : "") + ".");
            emptyActionBtn.setText("Muat Ulang");
            emptyActionBtn.setBackground(UiUtils.roundedRect(UiUtils.COLOR_ACCENT, UiUtils.dp(this, 999)));
            emptyActionBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectedFolder = null;
                    updateFolderChipUi();
                    loadMediaAsync();
                }
            });
        }
    }

    // ==================== DIALOGS & MENUS ====================

    private void showSortPicker() {
        final String[] labels = new String[]{"Terbaru dulu", "Terlama dulu", "Ukuran terbesar dulu"};
        final MediaRepository.SortOrder[] orders = new MediaRepository.SortOrder[]{
                MediaRepository.SortOrder.NEWEST,
                MediaRepository.SortOrder.OLDEST,
                MediaRepository.SortOrder.LARGEST
        };
        int checked = 0;
        for (int i = 0; i < orders.length; i++) {
            if (orders[i] == currentSort) checked = i;
        }
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Urutkan Media")
                .setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        currentSort = orders[which];
                        stateStore.setSortOrder(currentSort);
                        updateSortChipUi();
                        MediaRepository.sortItems(rawLoadedItems, currentSort);
                        rebuildActiveDeck();
                        dialog.dismiss();
                    }
                })
                .show();
    }

    private void showFolderPicker() {
        final List<String> names = new ArrayList<>();
        final List<String> displayLabels = new ArrayList<>();

        names.add(null);
        displayLabels.add("Semua Folder (" + rawLoadedItems.size() + ")");

        for (Map.Entry<String, Integer> entry : folderCounts.entrySet()) {
            names.add(entry.getKey());
            displayLabels.add(entry.getKey() + " (" + entry.getValue() + ")");
        }

        int checked = 0;
        if (selectedFolder != null) {
            for (int i = 1; i < names.size(); i++) {
                if (selectedFolder.equals(names.get(i))) {
                    checked = i;
                    break;
                }
            }
        }

        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Pilih Folder / Album")
                .setSingleChoiceItems(
                        displayLabels.toArray(new String[0]),
                        checked,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                selectedFolder = names.get(which);
                                updateFolderChipUi();
                                rebuildActiveDeck();
                                dialog.dismiss();
                            }
                        }
                )
                .show();
    }

    private void showOptionsMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        final int ID_HIDE_KEPT = 1;
        final int ID_RESET_KEPT = 2;
        final int ID_REFRESH = 3;

        MenuItem hideItem = popup.getMenu().add(0, ID_HIDE_KEPT, 0,
                (stateStore.isHideKept() ? "✓ " : "   ") + "Lewati yg sudah disimpan");
        popup.getMenu().add(0, ID_RESET_KEPT, 1, "Reset riwayat Simpan (" + stateStore.getKeptCount() + ")");
        popup.getMenu().add(0, ID_REFRESH, 2, "Muat ulang galeri");

        popup.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                int id = item.getItemId();
                if (id == ID_HIDE_KEPT) {
                    stateStore.setHideKept(!stateStore.isHideKept());
                    rebuildActiveDeck();
                    return true;
                } else if (id == ID_RESET_KEPT) {
                    stateStore.clearKeptHistory();
                    Toast.makeText(MainActivity.this, "Riwayat Simpan direset", Toast.LENGTH_SHORT).show();
                    rebuildActiveDeck();
                    return true;
                } else if (id == ID_REFRESH) {
                    thumbCache.clear();
                    loadMediaAsync();
                    return true;
                }
                return false;
            }
        });
        popup.show();
    }

    // ==================== TRASH QUEUE & DELETION FLOW ====================

    private void openTrashReviewDialog() {
        if (trashQueue.isEmpty()) return;
        frontCard.pauseVideo();

        TrashReviewDialog.show(this, trashQueue, thumbCache, new TrashReviewDialog.Listener() {
            @Override
            public void onRestoreItem(MediaItem item) {
                trashKeys.remove(item.uniqueKey());
                for (int i = trashQueue.size() - 1; i >= 0; i--) {
                    if (trashQueue.get(i).uniqueKey().equals(item.uniqueKey())) {
                        trashQueue.remove(i);
                        break;
                    }
                }
                rebuildActiveDeck();
            }

            @Override
            public void onRestoreAll() {
                trashQueue.clear();
                trashKeys.clear();
                rebuildActiveDeck();
            }

            @Override
            public void onConfirmTrash(List<MediaItem> items) {
                executeDeleteBatch(new ArrayList<>(items), true);
            }

            @Override
            public void onConfirmPermanentDelete(List<MediaItem> items) {
                executeDeleteBatch(new ArrayList<>(items), false);
            }

            @Override
            public void onDismissed() {
                if (frontCard != null && frontCard.getVisibility() == View.VISIBLE && pendingDeleteBatch.isEmpty()) {
                    frontCard.resumeVideo();
                }
            }
        });
    }

    private void executeDeleteBatch(List<MediaItem> items, boolean moveToTrash) {
        if (items == null || items.isEmpty()) return;
        pendingDeleteBatch = items;
        pendingTrashMode = moveToTrash;

        // Android 11+ (API 30+): Single system batch confirmation via MediaStore
        if (Build.VERSION.SDK_INT >= 30) {
            List<Uri> uris = new ArrayList<>();
            for (MediaItem m : items) {
                uris.add(m.uri);
            }
            try {
                PendingIntent pi = moveToTrash
                        ? MediaStore.createTrashRequest(getContentResolver(), uris, true)
                        : MediaStore.createDeleteRequest(getContentResolver(), uris);
                startIntentSenderForResult(pi.getIntentSender(), REQ_DELETE_CONFIRM, null, 0, 0, 0);
            } catch (Exception e) {
                Toast.makeText(this, "Gagal meminta konfirmasi hapus: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
            return;
        }

        // Android 10 (API 29) & older (API 21-28)
        // Ensure WRITE_EXTERNAL_STORAGE is granted before batch deleting
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestMediaPermissions();
            Toast.makeText(this, "Izinkan akses penyimpanan terlebih dahulu untuk hapus massal", Toast.LENGTH_LONG).show();
            return;
        }
        legacyDeletedItems.clear();
        deleteLegacyFromIndex(0);
    }

    private void deleteLegacyFromIndex(final int startIdx) {
        ioExecutor.execute(new Runnable() {
            @Override
            public void run() {
                boolean hasLegacyFs = Build.VERSION.SDK_INT < 29 || Environment.isExternalStorageLegacy();
                for (int i = startIdx; i < pendingDeleteBatch.size(); i++) {
                    MediaItem item = pendingDeleteBatch.get(i);
                    boolean deleted = false;
                    try {
                        int rows = getContentResolver().delete(item.uri, null, null);
                        if (rows > 0) {
                            deleted = true;
                        }
                    } catch (SecurityException secEx) {
                        if (hasLegacyFs && tryDirectFileDelete(item)) {
                            deleted = true;
                        } else if (Build.VERSION.SDK_INT >= 29 && secEx instanceof RecoverableSecurityException) {
                            final RecoverableSecurityException rse = (RecoverableSecurityException) secEx;
                            final int failedIdx = i;
                            mainHandler.post(new Runnable() {
                                @Override
                                public void run() {
                                    pendingRecoverableIndex = failedIdx;
                                    try {
                                        IntentSender sender = rse.getUserAction().getActionIntent().getIntentSender();
                                        startIntentSenderForResult(sender, REQ_DELETE_RECOVERABLE, null, 0, 0, 0);
                                    } catch (Exception e) {
                                        deleteLegacyFromIndex(failedIdx + 1);
                                    }
                                }
                            });
                            return;
                        }
                    } catch (Exception ignored) {
                    }

                    if (!deleted && hasLegacyFs && tryDirectFileDelete(item)) {
                        deleted = true;
                    }
                    if (deleted) {
                        legacyDeletedItems.add(item);
                    }
                }
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        finalizeDeletedBatch(new ArrayList<>(legacyDeletedItems));
                    }
                });
            }
        });
    }

    private boolean tryDirectFileDelete(MediaItem item) {
        if (item.filePath == null || item.filePath.isEmpty()) {
            return false;
        }
        try {
            File file = new File(item.filePath);
            boolean gone = !file.exists() || file.delete();
            if (gone) {
                try {
                    getContentResolver().delete(item.uri, null, null);
                } catch (Exception ignored) {
                }
                try {
                    MediaScannerConnection.scanFile(
                            getApplicationContext(),
                            new String[]{item.filePath},
                            null,
                            null
                    );
                } catch (Exception ignored) {
                }
                return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private void finalizeDeletedBatch(List<MediaItem> deletedItems) {
        if (deletedItems == null || deletedItems.isEmpty()) {
            pendingDeleteBatch = new ArrayList<>();
            legacyDeletedItems.clear();
            Toast.makeText(this, "Tidak ada file yang dihapus", Toast.LENGTH_SHORT).show();
            renderDeck();
            return;
        }
        long freedBytes = 0L;
        int count = deletedItems.size();
        Set<String> removedKeys = new HashSet<>();
        for (MediaItem m : deletedItems) {
            freedBytes += m.sizeBytes;
            removedKeys.add(m.uniqueKey());
        }

        for (int i = trashQueue.size() - 1; i >= 0; i--) {
            if (removedKeys.contains(trashQueue.get(i).uniqueKey())) {
                trashKeys.remove(trashQueue.get(i).uniqueKey());
                trashQueue.remove(i);
            }
        }
        for (int i = rawLoadedItems.size() - 1; i >= 0; i--) {
            if (removedKeys.contains(rawLoadedItems.get(i).uniqueKey())) {
                rawLoadedItems.remove(i);
            }
        }

        // Remove deleted entries from undo stack so undo won't bring back gone files
        Deque<SwipeAction> filteredUndo = new ArrayDeque<>();
        for (SwipeAction act : undoStack) {
            if (!removedKeys.contains(act.item.uniqueKey())) {
                filteredUndo.addLast(act);
            }
        }
        undoStack.clear();
        undoStack.addAll(filteredUndo);

        pendingDeleteBatch = new ArrayList<>();
        legacyDeletedItems.clear();
        String verb = pendingTrashMode ? "dipindah ke sampah" : "dihapus permanen";
        Toast.makeText(
                this,
                count + " file " + verb + " (" + MediaItem.formatSize(freedBytes) + ")",
                Toast.LENGTH_LONG
        ).show();
        renderDeck();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_DELETE_CONFIRM) {
            if (resultCode == RESULT_OK) {
                finalizeDeletedBatch(new ArrayList<>(pendingDeleteBatch));
            } else {
                pendingDeleteBatch = new ArrayList<>();
                Toast.makeText(this, "Penghapusan dibatalkan", Toast.LENGTH_SHORT).show();
                frontCard.resumeVideo();
            }
        } else if (requestCode == REQ_DELETE_RECOVERABLE) {
            int idx = pendingRecoverableIndex;
            pendingRecoverableIndex = -1;
            if (resultCode == RESULT_OK && idx >= 0 && idx < pendingDeleteBatch.size()) {
                deleteLegacyFromIndex(idx);
            } else if (idx >= 0) {
                deleteLegacyFromIndex(idx + 1);
            }
        }
    }

    // ==================== PERMISSIONS ====================

    private boolean hasMediaPermission() {
        if (Build.VERSION.SDK_INT < 23) {
            return true;
        }
        if (Build.VERSION.SDK_INT >= 33) {
            boolean imgs = checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED;
            boolean vids = checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED;
            if (imgs || vids) return true;
            if (Build.VERSION.SDK_INT >= 34) {
                return checkSelfPermission("android.permission.READ_MEDIA_VISUAL_USER_SELECTED") == PackageManager.PERMISSION_GRANTED;
            }
            return false;
        }
        if (Build.VERSION.SDK_INT >= 30) {
            return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        }
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestMediaPermissions() {
        if (Build.VERSION.SDK_INT < 23) {
            loadMediaAsync();
            return;
        }
        List<String> perms = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33) {
            perms.add(Manifest.permission.READ_MEDIA_IMAGES);
            perms.add(Manifest.permission.READ_MEDIA_VIDEO);
        } else if (Build.VERSION.SDK_INT >= 30) {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE);
        } else {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE);
            perms.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        }
        requestPermissions(perms.toArray(new String[0]), REQ_PERMISSIONS);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSIONS) {
            if (hasMediaPermission()) {
                loadMediaAsync();
            } else {
                showPermissionState();
                Toast.makeText(this, "Izin media diperlukan untuk membaca foto & video", Toast.LENGTH_LONG).show();
            }
        }
    }
}
