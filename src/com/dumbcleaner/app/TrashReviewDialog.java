package com.dumbcleaner.app;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.List;

public class TrashReviewDialog {

    public interface Listener {
        void onRestoreItem(MediaItem item);
        void onRestoreAll();
        void onConfirmTrash(List<MediaItem> items);
        void onConfirmPermanentDelete(List<MediaItem> items);
        void onDismissed();
    }

    public static void show(
            final Context context,
            final List<MediaItem> trashQueue,
            final MediaThumbnailCache thumbCache,
            final Listener listener
    ) {
        final Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(UiUtils.roundedRectBorder(
                UiUtils.COLOR_SURFACE, UiUtils.COLOR_BORDER, UiUtils.dp(context, 1), UiUtils.dp(context, 20)
        ));
        root.setPadding(UiUtils.dp(context, 16), UiUtils.dp(context, 16), UiUtils.dp(context, 16), UiUtils.dp(context, 16));

        // Header row
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleBox = new LinearLayout(context);
        titleBox.setOrientation(LinearLayout.VERTICAL);

        final TextView titleTv = new TextView(context);
        titleTv.setTextColor(UiUtils.COLOR_TEXT_PRIMARY);
        titleTv.setTextSize(17f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleBox.addView(titleTv);

        final TextView subtitleTv = new TextView(context);
        subtitleTv.setTextColor(UiUtils.COLOR_TEXT_SECONDARY);
        subtitleTv.setTextSize(12.5f);
        titleBox.addView(subtitleTv);

        header.addView(titleBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView closeBtn = new ImageView(context);
        closeBtn.setImageResource(R.drawable.ic_close);
        closeBtn.setColorFilter(UiUtils.COLOR_TEXT_SECONDARY);
        int cp = UiUtils.dp(context, 8);
        closeBtn.setPadding(cp, cp, cp, cp);
        closeBtn.setBackground(UiUtils.ovalBorder(UiUtils.COLOR_SURFACE_ELEVATED, 0, 0));
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        header.addView(closeBtn, new LinearLayout.LayoutParams(UiUtils.dp(context, 36), UiUtils.dp(context, 36)));
        root.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Helper to refresh summary header
        final Runnable updateHeader = new Runnable() {
            @Override
            public void run() {
                long totalBytes = 0L;
                int photoCount = 0;
                int videoCount = 0;
                for (MediaItem m : trashQueue) {
                    totalBytes += m.sizeBytes;
                    if (m.isVideo) videoCount++;
                    else photoCount++;
                }
                titleTv.setText("Antrean Hapus (" + trashQueue.size() + ")");
                subtitleTv.setText(photoCount + " foto · " + videoCount + " video · Hemat " + MediaItem.formatSize(totalBytes));
            }
        };
        updateHeader.run();

        // Divider
        View div = new View(context);
        div.setBackgroundColor(UiUtils.COLOR_BORDER);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiUtils.dp(context, 1));
        divLp.topMargin = UiUtils.dp(context, 12);
        divLp.bottomMargin = UiUtils.dp(context, 8);
        root.addView(div, divLp);

        // ListView of queued items
        final ListView listView = new ListView(context);
        listView.setDivider(new ColorDrawable(0xFF1F2736));
        listView.setDividerHeight(UiUtils.dp(context, 1));
        listView.setVerticalScrollBarEnabled(true);

        final BaseAdapter[] adapterHolder = new BaseAdapter[1];
        adapterHolder[0] = new BaseAdapter() {
            @Override
            public int getCount() {
                return trashQueue.size();
            }

            @Override
            public Object getItem(int position) {
                return trashQueue.get(position);
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                final MediaItem item = trashQueue.get(position);

                LinearLayout row = new LinearLayout(context);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, UiUtils.dp(context, 8), 0, UiUtils.dp(context, 8));

                final ImageView thumb = new ImageView(context);
                thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                thumb.setBackground(UiUtils.roundedRect(0xFF0A0D13, UiUtils.dp(context, 10)));
                UiUtils.clipRounded(thumb, UiUtils.dp(context, 10));
                final String key = MediaThumbnailCache.makeKey(item, 220);
                thumb.setTag(key);
                Bitmap cached = thumbCache.getCached(item, 220);
                if (cached != null && !cached.isRecycled()) {
                    thumb.setImageBitmap(cached);
                } else {
                    thumbCache.load(context, item, 220, new MediaThumbnailCache.Callback() {
                        @Override
                        public void onBitmapLoaded(String cacheKey, Bitmap bitmap) {
                            if (key.equals(thumb.getTag()) && bitmap != null && !bitmap.isRecycled()) {
                                thumb.setImageBitmap(bitmap);
                            }
                        }
                    });
                }
                LinearLayout.LayoutParams thumbLp = new LinearLayout.LayoutParams(UiUtils.dp(context, 52), UiUtils.dp(context, 52));
                thumbLp.rightMargin = UiUtils.dp(context, 12);
                row.addView(thumb, thumbLp);

                LinearLayout info = new LinearLayout(context);
                info.setOrientation(LinearLayout.VERTICAL);

                TextView nameTv = new TextView(context);
                nameTv.setText(item.displayName);
                nameTv.setTextColor(UiUtils.COLOR_TEXT_PRIMARY);
                nameTv.setTextSize(13.5f);
                nameTv.setTypeface(Typeface.DEFAULT_BOLD);
                nameTv.setSingleLine(true);
                nameTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                info.addView(nameTv);

                TextView metaTv = new TextView(context);
                String tag = item.isVideo ? "VIDEO" : "FOTO";
                metaTv.setText(tag + " · " + item.bucketName + " · " + MediaItem.formatSize(item.sizeBytes));
                metaTv.setTextColor(UiUtils.COLOR_TEXT_SECONDARY);
                metaTv.setTextSize(11.5f);
                metaTv.setSingleLine(true);
                metaTv.setEllipsize(TextUtils.TruncateAt.END);
                info.addView(metaTv);

                row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView restoreBtn = new TextView(context);
                restoreBtn.setText("Batal");
                restoreBtn.setTextColor(UiUtils.COLOR_KEEP);
                restoreBtn.setTextSize(12f);
                restoreBtn.setTypeface(Typeface.DEFAULT_BOLD);
                restoreBtn.setBackground(UiUtils.roundedRectBorder(
                        UiUtils.COLOR_KEEP_BG, UiUtils.COLOR_KEEP, UiUtils.dp(context, 1), UiUtils.dp(context, 999)
                ));
                restoreBtn.setPadding(UiUtils.dp(context, 12), UiUtils.dp(context, 6), UiUtils.dp(context, 12), UiUtils.dp(context, 6));
                restoreBtn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        listener.onRestoreItem(item);
                        if (trashQueue.isEmpty()) {
                            dialog.dismiss();
                        } else {
                            updateHeader.run();
                            adapterHolder[0].notifyDataSetChanged();
                        }
                    }
                });
                LinearLayout.LayoutParams resLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                );
                resLp.leftMargin = UiUtils.dp(context, 8);
                row.addView(restoreBtn, resLp);

                return row;
            }
        };
        listView.setAdapter(adapterHolder[0]);

        int maxListHeight = (int) (context.getResources().getDisplayMetrics().heightPixels * 0.44f);
        root.addView(listView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxListHeight));

        // Bottom actions
        LinearLayout actionsCol = new LinearLayout(context);
        actionsCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams actColLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        actColLp.topMargin = UiUtils.dp(context, 12);

        if (Build.VERSION.SDK_INT >= 30) {
            TextView trashBtn = makeActionButton(
                    context,
                    "Pindah ke Sampah (Bisa Dipulihkan 30 Hari)",
                    0xFF1E293B,
                    0xFFF59E0B,
                    0xFFFBBF24
            );
            trashBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dialog.dismiss();
                    listener.onConfirmTrash(trashQueue);
                }
            });
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            );
            tLp.bottomMargin = UiUtils.dp(context, 8);
            actionsCol.addView(trashBtn, tLp);
        }

        LinearLayout bottomRow = new LinearLayout(context);
        bottomRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView clearAllBtn = makeActionButton(
                context,
                "Batalkan Semua",
                UiUtils.COLOR_SURFACE_ELEVATED,
                UiUtils.COLOR_BORDER,
                UiUtils.COLOR_TEXT_SECONDARY
        );
        clearAllBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                listener.onRestoreAll();
            }
        });
        LinearLayout.LayoutParams clrLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clrLp.rightMargin = UiUtils.dp(context, 8);
        bottomRow.addView(clearAllBtn, clrLp);

        TextView permDeleteBtn = makeActionButton(
                context,
                "Hapus Permanen",
                UiUtils.COLOR_DELETE,
                UiUtils.COLOR_DELETE,
                0xFFFFFFFF
        );
        permDeleteBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                listener.onConfirmPermanentDelete(trashQueue);
            }
        });
        bottomRow.addView(permDeleteBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.25f));

        actionsCol.addView(bottomRow);
        root.addView(actionsCol, actColLp);

        dialog.setContentView(root);
        Window win = dialog.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int w = (int) (context.getResources().getDisplayMetrics().widthPixels * 0.92f);
            win.setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface d) {
                listener.onDismissed();
            }
        });
        dialog.show();
    }

    private static TextView makeActionButton(Context ctx, String label, int bgColor, int strokeColor, int textColor) {
        TextView btn = new TextView(ctx);
        btn.setText(label);
        btn.setTextColor(textColor);
        btn.setTextSize(13f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setBackground(UiUtils.roundedRectBorder(bgColor, strokeColor, UiUtils.dp(ctx, 1), UiUtils.dp(ctx, 12)));
        btn.setPadding(UiUtils.dp(ctx, 12), UiUtils.dp(ctx, 12), UiUtils.dp(ctx, 12), UiUtils.dp(ctx, 12));
        return btn;
    }
}
