package com.nexaplay.video;

import android.content.ContentUris;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.media.MediaMetadataRetriever;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.LruCache;
import android.util.Size;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

class FolderAdapter extends RecyclerView.Adapter<FolderAdapter.VH> {
    interface OnFolderClick {
        void onClick(FolderItem f);
        void onMore(FolderItem f, View anchor);
        default void onToggleSelect(FolderItem f) {}
    }

    private final ArrayList<FolderItem> items;
    private final HashSet<String> selectedFolderNames;
    private final PrefsManager prefs;
    private final boolean isGrid;
    private final OnFolderClick listener;
    private Set<String> watchedSet;
    private int accentColor;
    private boolean darkMode;

    FolderAdapter(ArrayList<FolderItem> items, PrefsManager prefs, boolean isGrid, OnFolderClick l) {
        this(items, null, prefs, isGrid, l);
    }

    FolderAdapter(ArrayList<FolderItem> items, HashSet<String> selectedFolderNames, PrefsManager prefs, boolean isGrid, OnFolderClick l) {
        this.items = items;
        this.selectedFolderNames = selectedFolderNames;
        this.prefs = prefs;
        this.isGrid = isGrid;
        this.listener = l;
        refreshPrefs();
    }

    void refreshPrefs() {
        this.watchedSet = prefs.getWatchedSnapshot();
        this.accentColor = prefs.getAccentColor();
        this.darkMode = prefs.isDarkMode();
    }

    @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup p, int vt) {
        int layout = isGrid ? R.layout.item_folder_grid : R.layout.item_folder;
        return new VH(LayoutInflater.from(p.getContext()).inflate(layout, p, false));
    }

    @Override public void onBindViewHolder(@NonNull VH h, int pos) {
        Context ctx = h.itemView.getContext();
        FolderItem f = items.get(pos);
        h.tvName.setText(f.name);
        h.tvName.setTypeface(NexaTheme.inter(ctx, 600));
        h.tvCount.setTypeface(NexaTheme.inter(ctx, 400));

        int newCount = 0;
        long latestTs = 0L;
        long totalBytes = 0L;
        for (VideoItem v : f.videos) {
            if (v.isNew() && (v.path == null || !watchedSet.contains(v.path))) newCount++;
            long ts = v.dateModified > 0 ? v.dateModified : v.dateAdded;
            if (ts > latestTs) latestTs = ts;
            totalBytes += Math.max(0L, v.size);
        }

        StringBuilder meta = new StringBuilder();
        if (f.isSafFolder) meta.append("SAF • ");
        meta.append(f.videos.size()).append(f.videos.size() == 1 ? " video" : " videos");
        if (totalBytes > 0L) {
            meta.append(" • ").append(VideoAdapter.formatBytesCompact(totalBytes));
        }
        String dateStr = formatDisplayDate(latestTs);
        if (!dateStr.isEmpty()) {
            meta.append(" • ").append(dateStr);
        }
        h.tvCount.setText(meta.toString());
        h.tvCount.setTextColor(NexaTheme.inkSecondary(darkMode));

        boolean isExcluded = f.name != null && prefs.isFolderExcluded(f.name);
        if (h.tvFolderDate != null) {
            if (isExcluded) {
                h.tvFolderDate.setText("VAULT");
                h.tvFolderDate.setTextColor(NexaTheme.inkSecondary(darkMode));
                h.tvFolderDate.setBackground(NexaTheme.roundedShape(NexaTheme.pillBg(darkMode), UiHelper.dp(ctx, 6)));
                h.tvFolderDate.setVisibility(View.VISIBLE);
            } else {
                h.tvFolderDate.setVisibility(View.GONE);
            }
        }

        boolean highlighted = newCount > 0 || f.isSafFolder;
        if (h.ivFolderIcon != null) {
            h.ivFolderIcon.setImageTintList(null);
            h.ivFolderIcon.setImageDrawable(new NexaTheme.FolderIconDrawable(darkMode, highlighted, accentColor));
        }

        if (h.tvNewCount != null) {
            if (newCount > 0) {
                h.tvNewCount.setText(newCount > 99 ? "99+" : String.valueOf(newCount));
                h.tvNewCount.setBackground(NexaTheme.ovalShape(accentColor));
                h.tvNewCount.setVisibility(View.VISIBLE);
            } else {
                h.tvNewCount.setVisibility(View.GONE);
            }
        }
        h.tvName.setTextColor(NexaTheme.inkPrimary(darkMode));
        h.btnMore.setImageTintList(ColorStateList.valueOf(NexaTheme.inkSecondary(darkMode)));

        boolean selectionMode = selectedFolderNames != null && !selectedFolderNames.isEmpty();
        boolean isSelected = selectedFolderNames != null && f.name != null && selectedFolderNames.contains(f.name);

        if (h.ivSelectCheck != null) {
            if (selectionMode) {
                h.ivSelectCheck.setVisibility(View.VISIBLE);
                if (isSelected) {
                    h.ivSelectCheck.setImageResource(R.drawable.ic_select_checked);
                    h.ivSelectCheck.setImageTintList(ColorStateList.valueOf(accentColor));
                } else {
                    h.ivSelectCheck.setImageResource(R.drawable.bg_select_unchecked);
                    h.ivSelectCheck.setImageTintList(ColorStateList.valueOf(NexaTheme.inkSecondary(darkMode)));
                }
            } else {
                h.ivSelectCheck.setVisibility(View.GONE);
            }
        }
        h.btnMore.setVisibility(selectionMode ? View.GONE : View.VISIBLE);

        if (h.root != null) {
            if (isSelected) {
                h.root.setBackgroundColor(NexaTheme.surfaceHover(darkMode));
            } else {
                h.root.setBackgroundResource(R.drawable.bg_row_ripple_gray);
            }
        }
        if (h.divider != null) {
            h.divider.setBackgroundColor(NexaTheme.lineSubtle(darkMode));
            h.divider.setVisibility(pos == items.size() - 1 ? View.INVISIBLE : View.VISIBLE);
        }

        h.itemView.setOnClickListener(v -> {
            if (selectionMode) listener.onToggleSelect(f);
            else listener.onClick(f);
        });
        h.btnMore.setOnClickListener(v -> listener.onMore(f, v));
        h.itemView.setOnLongClickListener(v -> {
            if (selectedFolderNames != null) listener.onToggleSelect(f);
            else listener.onMore(f, h.btnMore);
            return true;
        });
    }

    static String formatDisplayDate(long rawTs) {
        if (rawTs <= 0L) return "";
        long ms = rawTs > 1_000_000_000_000L ? rawTs : rawTs * 1000L;
        return new SimpleDateFormat("MMM d, yyyy", Locale.US).format(new Date(ms));
    }

    static String formatShortDate(long rawTs) {
        if (rawTs <= 0L) return "";
        long ms = rawTs > 1_000_000_000_000L ? rawTs : rawTs * 1000L;
        return new SimpleDateFormat("M/d/yy", Locale.US).format(new Date(ms));
    }

    @Override public int getItemCount() { return items.size(); }

    static class VH extends RecyclerView.ViewHolder {
        View root, divider;
        TextView tvName, tvCount, tvNewCount, tvFolderDate;
        ImageView btnMore, ivFolderIcon, ivSelectCheck;
        VH(View v) {
            super(v);
            root = v.findViewById(R.id.folderRowRoot);
            divider = v.findViewById(R.id.folderDivider);
            tvName = v.findViewById(R.id.tvFolderName);
            tvCount = v.findViewById(R.id.tvVideoCount);
            tvFolderDate = v.findViewById(R.id.tvFolderDate);
            btnMore = v.findViewById(R.id.btnMoreFolder);
            ivFolderIcon = v.findViewById(R.id.ivFolderIcon);
            tvNewCount = v.findViewById(R.id.tvFolderNewCount);
            ivSelectCheck = v.findViewById(R.id.ivSelectCheck);
        }
    }
}

class VideoAdapter extends RecyclerView.Adapter<VideoAdapter.VH> {
    interface OnVideoAction { void onPlay(int pos); void onMore(VideoItem item, View anchor); void onToggleSelect(VideoItem item); }
    private final ArrayList<VideoItem> items;
    private final HashSet<String> selectedPaths;
    private final PrefsManager prefs;
    private final boolean pickerMode;
    private final boolean isGrid;
    private final OnVideoAction listener;
    private Set<String> watchedSet, favSet, completedSet;
    private int accentColor;
    private boolean darkMode, showBadges, showExt;
    private String activeResumePath = null;
    private static final ExecutorService EXEC = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(20 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap v) { return v.getByteCount(); }
    };

    VideoAdapter(ArrayList<VideoItem> items, HashSet<String> selected, PrefsManager prefs, boolean pickerMode, boolean isGrid, OnVideoAction l) {
        this.items = items;
        this.selectedPaths = selected;
        this.prefs = prefs;
        this.pickerMode = pickerMode;
        this.isGrid = isGrid;
        this.listener = l;
        refreshPrefs();
    }

    void setActiveResumePath(String path) {
        this.activeResumePath = path;
    }

    void refreshPrefs() {
        this.watchedSet = prefs.getWatchedSnapshot();
        this.favSet = prefs.getFavorites();
        this.completedSet = prefs.getCompletedSnapshot();
        this.accentColor = prefs.getAccentColor();
        this.darkMode = prefs.isDarkMode();
        this.showBadges = prefs.isShowVideoBadges();
        this.showExt = prefs.isShowExt();
    }

    public static void loadThumbnail(Context ctx, VideoItem item, ImageView iv) {
        loadThumbnail(ctx, item, iv, null);
    }

    public static void loadThumbnail(Context ctx, VideoItem item, ImageView iv, View placeholder) {
        if (ctx == null || item == null || iv == null) return;
        if (item.isVaultItem || item.path == null) {
            iv.setTag(null);
            iv.setImageBitmap(null);
            if (placeholder != null) placeholder.setVisibility(View.VISIBLE);
            return;
        }
        final String key = item.path;
        iv.setTag(key);
        Bitmap cached = cache.get(key);
        if (cached != null) {
            iv.setImageBitmap(cached);
            if (placeholder != null) placeholder.setVisibility(View.GONE);
            return;
        }
        iv.setImageBitmap(null);
        if (placeholder != null) placeholder.setVisibility(View.VISIBLE);
        final Context appCtx = ctx.getApplicationContext();
        EXEC.execute(() -> {
            Bitmap b = null;
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && item.id != null) {
                    b = appCtx.getContentResolver().loadThumbnail(
                            ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, Long.parseLong(item.id)),
                            new Size(240, 170), null);
                }
            } catch (Exception ignored) {}
            if (b == null && !key.startsWith("content://")) {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        b = ThumbnailUtils.createVideoThumbnail(new File(key), new Size(240, 170), null);
                    } else {
                        b = ThumbnailUtils.createVideoThumbnail(key, MediaStore.Images.Thumbnails.MINI_KIND);
                    }
                } catch (Exception ignored) {}
            }
            if (b == null) {
                MediaMetadataRetriever mmr = new MediaMetadataRetriever();
                try {
                    if (key.startsWith("content://")) mmr.setDataSource(appCtx, Uri.parse(key));
                    else mmr.setDataSource(key);
                    Bitmap frame = mmr.getFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                    if (frame != null) {
                        b = Bitmap.createScaledBitmap(frame, 240, 170, true);
                        if (b != frame) frame.recycle();
                    }
                } catch (Exception ignored) {} finally {
                    try { mmr.release(); } catch (Exception ignored) {}
                }
            }
            if (b != null) {
                cache.put(key, b);
                final Bitmap fb = b;
                MAIN.post(() -> {
                    if (key.equals(iv.getTag())) {
                        iv.setImageBitmap(fb);
                        if (placeholder != null) placeholder.setVisibility(View.GONE);
                    }
                });
            }
        });
    }

    @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup p, int vt) {
        int layout = isGrid ? R.layout.item_video_grid : R.layout.item_video;
        return new VH(LayoutInflater.from(p.getContext()).inflate(layout, p, false));
    }

    @Override public void onBindViewHolder(@NonNull VH h, int pos) {
        Context ctx = h.itemView.getContext();
        VideoItem item = items.get(pos);
        String name = item.title != null ? item.title : "Video";
        if (!showExt && name.contains(".")) name = name.substring(0, name.lastIndexOf('.'));
        h.tvTitle.setText(name);
        h.tvTitle.setTypeface(NexaTheme.inter(ctx, 600));
        h.tvMeta.setTypeface(NexaTheme.inter(ctx, 400));

        long saved = !item.isVaultItem && item.path != null ? prefs.getPosition(item.path) : 0;
        boolean hasProgress = saved > 1000 && item.duration > 0;
        boolean isActiveResume = activeResumePath != null && activeResumePath.equals(item.path);
        h.tvTitle.setTextColor(isActiveResume ? accentColor : NexaTheme.inkPrimary(darkMode));

        boolean isWatched = item.path != null && watchedSet.contains(item.path);
        boolean isCompleted = item.path != null && completedSet != null && completedSet.contains(item.path);
        boolean isFav = item.path != null && favSet.contains(item.path);

        if (h.thumbContainer != null) {
            h.thumbContainer.setBackgroundColor(NexaTheme.thumbBg(darkMode));
        }
        if (h.tvBadgeNew != null) {
            h.tvBadgeNew.setVisibility(showBadges && item.isNew() && !item.isVaultItem && !isWatched && !isCompleted ? View.VISIBLE : View.GONE);
        }
        if (h.ivFavStar != null) {
            h.ivFavStar.setVisibility(!item.isVaultItem && isFav ? View.VISIBLE : View.GONE);
        }

        if (hasProgress) {
            h.thumbProgressTrack.setVisibility(View.VISIBLE);
            h.thumbProgressFill.setBackgroundColor(accentColor);
            float ratio = Math.max(0.04f, Math.min(1f, saved / (float) item.duration));
            h.thumbProgressFill.setPivotX(0f);
            h.thumbProgressFill.setScaleX(ratio);
        } else if (isCompleted && item.duration > 0) {
            h.thumbProgressTrack.setVisibility(View.VISIBLE);
            h.thumbProgressFill.setBackgroundColor(accentColor);
            h.thumbProgressFill.setPivotX(0f);
            h.thumbProgressFill.setScaleX(1f);
        } else {
            h.thumbProgressTrack.setVisibility(View.GONE);
        }

        StringBuilder meta = new StringBuilder();
        meta.append(fmt(item.duration));
        if (item.isVaultItem) {
            meta.append(" • Encrypted");
        } else {
            if (item.size > 0L) meta.append(" • ").append(formatBytesCompact(item.size));
            if (item.folderName != null && !item.folderName.trim().isEmpty()) {
                meta.append(" • ").append(item.folderName.trim());
            }
        }
        h.tvMeta.setText(meta.toString());
        h.tvMeta.setTextColor(isActiveResume ? accentColor : NexaTheme.inkSecondary(darkMode));
        h.btnMore.setImageTintList(ColorStateList.valueOf(NexaTheme.inkSecondary(darkMode)));

        boolean selectionMode = pickerMode || !selectedPaths.isEmpty();
        boolean isSelected = selectedPaths.contains(item.path);
        if (h.ivSelectCheck != null) {
            if (selectionMode) {
                h.ivSelectCheck.setVisibility(View.VISIBLE);
                if (isSelected) {
                    h.ivSelectCheck.setImageResource(R.drawable.ic_select_checked);
                    h.ivSelectCheck.setImageTintList(ColorStateList.valueOf(accentColor));
                } else {
                    h.ivSelectCheck.setImageResource(R.drawable.bg_select_unchecked);
                    h.ivSelectCheck.setImageTintList(ColorStateList.valueOf(NexaTheme.inkSecondary(darkMode)));
                }
            } else {
                h.ivSelectCheck.setVisibility(View.GONE);
            }
        }
        if (h.root != null) {
            if (isSelected) {
                h.root.setBackgroundColor(NexaTheme.surfaceHover(darkMode));
            } else {
                h.root.setBackgroundResource(R.drawable.bg_row_ripple_gray);
            }
        }
        if (h.divider != null) {
            h.divider.setBackgroundColor(NexaTheme.lineSubtle(darkMode));
            h.divider.setVisibility(pos == items.size() - 1 ? View.INVISIBLE : View.VISIBLE);
        }
        h.btnMore.setVisibility(selectionMode ? View.GONE : View.VISIBLE);
        loadThumbnail(ctx, item, h.ivThumb, h.ivAudioPlaceIcon);

        h.itemView.setOnClickListener(v -> {
            if (selectionMode) listener.onToggleSelect(item);
            else {
                int p = h.getBindingAdapterPosition();
                if (p != RecyclerView.NO_POSITION) listener.onPlay(p);
            }
        });
        h.itemView.setOnLongClickListener(v -> { listener.onToggleSelect(item); return true; });
        h.btnMore.setOnClickListener(v -> listener.onMore(item, v));
    }

    @Override public int getItemCount() { return items.size(); }

    static String formatBytesCompact(long bytes) {
        if (bytes <= 0L) return "0 MB";
        double mb = bytes / (1024.0 * 1024.0);
        if (mb >= 1024.0) return String.format(Locale.US, "%.2f GB", mb / 1024.0);
        return String.format(Locale.US, "%d MB", Math.max(1, Math.round(mb)));
    }

    private String fmt(long ms) {
        if (ms <= 0) return "00:00";
        long s = ms / 1000, hr = s / 3600, m = (s % 3600) / 60, sc = s % 60;
        return hr > 0 ? String.format(Locale.US, "%d:%02d:%02d", hr, m, sc) : String.format(Locale.US, "%02d:%02d", m, sc);
    }

    static class VH extends RecyclerView.ViewHolder {
        View root, thumbProgressTrack, thumbProgressFill, thumbContainer, divider;
        ImageView ivThumb, ivAudioPlaceIcon, btnMore, ivFavStar, ivCompletedBadge, ivSelectCheck;
        TextView tvTitle, tvBadgeNew, tvBadgeSrt, tvBadge4k, tvMeta, tvThumbDuration, tvVideoDate;
        VH(View v) {
            super(v);
            root = v.findViewById(R.id.videoRowRoot);
            divider = v.findViewById(R.id.videoDivider);
            thumbContainer = v.findViewById(R.id.thumbContainer);
            if (thumbContainer != null) {
                final float radius = 10f * v.getResources().getDisplayMetrics().density;
                thumbContainer.setOutlineProvider(new ViewOutlineProvider() {
                    @Override public void getOutline(View view, Outline outline) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
                    }
                });
                thumbContainer.setClipToOutline(true);
            }
            ivThumb = v.findViewById(R.id.ivThumb);
            ivAudioPlaceIcon = v.findViewById(R.id.ivAudioPlaceIcon);
            btnMore = v.findViewById(R.id.btnMoreVideo);
            ivSelectCheck = v.findViewById(R.id.ivSelectCheck);
            tvTitle = v.findViewById(R.id.tvVideoTitle);
            tvBadgeNew = v.findViewById(R.id.tvBadgeNew);
            tvBadgeSrt = v.findViewById(R.id.tvBadgeSrt);
            tvBadge4k = v.findViewById(R.id.tvBadge4k);
            tvMeta = v.findViewById(R.id.tvVideoMeta);
            tvThumbDuration = v.findViewById(R.id.tvThumbDuration);
            tvVideoDate = v.findViewById(R.id.tvVideoDate);
            ivFavStar = v.findViewById(R.id.ivFavStar);
            ivCompletedBadge = v.findViewById(R.id.ivCompletedBadge);
            thumbProgressTrack = v.findViewById(R.id.thumbProgressTrack);
            thumbProgressFill = v.findViewById(R.id.thumbProgressFill);
            if (thumbProgressFill != null) {
                ViewGroup.LayoutParams lp = thumbProgressFill.getLayoutParams();
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                thumbProgressFill.setLayoutParams(lp);
                thumbProgressFill.setPivotX(0f);
            }
        }
    }
}
