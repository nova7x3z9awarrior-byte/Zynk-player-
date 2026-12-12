package com.nexaplay.video;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Set;

public final class MediaLibraryScanner {
    private static final String CACHE_FILE = "library_cache_v2.json";

    public static final int SORT_NAME = 0;       // Name A-Z / Z-A via sortAsc
    public static final int SORT_DATE_ADDED = 1; // Date Added
    public static final int SORT_DURATION = 2;   // Duration
    public static final int SORT_SIZE = 3;       // Size
    public static final int SORT_DATE_MOD = 4;   // Date Modified
    public static final int SORT_LAST_PLAYED = 5;// Last Played

    public static final int FILTER_TYPE_ALL = 0;
    public static final int FILTER_TYPE_VIDEO = 1;

    public static final int FILTER_DUR_ALL = 0;
    public static final int FILTER_DUR_SHORT = 1;   // < 1 min
    public static final int FILTER_DUR_MEDIUM = 2;  // 1 - 20 min
    public static final int FILTER_DUR_LONG = 3;    // > 20 min

    public static final int FILTER_RES_ALL = 0;
    public static final int FILTER_RES_4K = 1;
    public static final int FILTER_RES_1080 = 2;
    public static final int FILTER_RES_720_DOWN = 3;

    public static final class FilterSpec {
        public int mediaType = FILTER_TYPE_ALL;
        public int durationBucket = FILTER_DUR_ALL;
        public int resolutionBucket = FILTER_RES_ALL;
        public long minSizeBytes = 0L;

        public boolean isActive() {
            return mediaType != FILTER_TYPE_ALL
                    || durationBucket != FILTER_DUR_ALL
                    || resolutionBucket != FILTER_RES_ALL
                    || minSizeBytes > 0L;
        }

        public void reset() {
            mediaType = FILTER_TYPE_ALL;
            durationBucket = FILTER_DUR_ALL;
            resolutionBucket = FILTER_RES_ALL;
            minSizeBytes = 0L;
        }
    }

    public static final class ScanResult {
        public final ArrayList<VideoItem> allMedia;
        public final ArrayList<FolderItem> folders;
        public final boolean needsRefresh;

        public ScanResult(ArrayList<VideoItem> allMedia, ArrayList<FolderItem> folders, boolean needsRefresh) {
            this.allMedia = allMedia;
            this.folders = folders;
            this.needsRefresh = needsRefresh;
        }
    }

    private MediaLibraryScanner() {}

    public static ScanResult scanDevice(Context ctx, PrefsManager prefs) {
        ArrayList<VideoItem> scanned = new ArrayList<>();
        LinkedHashMap<String, FolderItem> folderMap = new LinkedHashMap<>();
        HashSet<String> seenKeys = new HashSet<>();
        HashMap<String, Boolean> nomediaCache = new HashMap<>();
        HashMap<String, HashSet<String>> dirFilesCache = new HashMap<>();

        Set<String> excluded = prefs.getExcludedFolders();
        boolean showHidden = prefs.isShowHidden();

        // 1. Scan MediaStore Videos
        boolean hasOrient = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q;
        String[] videoProj = hasOrient
                ? new String[]{
                        MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME,
                        MediaStore.Video.Media.DATA, MediaStore.Video.Media.DURATION,
                        MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DATE_ADDED,
                        MediaStore.Video.Media.DATE_MODIFIED, MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
                        MediaStore.Video.Media.WIDTH, MediaStore.Video.Media.HEIGHT,
                        MediaStore.Video.Media.MIME_TYPE, MediaStore.Video.Media.ORIENTATION}
                : new String[]{
                        MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME,
                        MediaStore.Video.Media.DATA, MediaStore.Video.Media.DURATION,
                        MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DATE_ADDED,
                        MediaStore.Video.Media.DATE_MODIFIED, MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
                        MediaStore.Video.Media.WIDTH, MediaStore.Video.Media.HEIGHT,
                        MediaStore.Video.Media.MIME_TYPE};

        try (Cursor c = ctx.getContentResolver().query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                videoProj, null, null, MediaStore.Video.Media.DATE_ADDED + " DESC")) {
            if (c != null) {
                while (c.moveToNext()) {
                    String path = c.getString(2);
                    if (path == null || path.isEmpty()) continue;
                    File f = new File(path);
                    String folderName = c.getString(7) != null ? c.getString(7) : "Storage";
                    if (shouldSkipFile(f, folderName, excluded, showHidden, nomediaCache, dirFilesCache)) continue;
                    if (!seenKeys.add(dedupKey(path, f.getName(), c.getLong(4)))) continue;

                    VideoItem v = new VideoItem();
                    v.id = c.getString(0);
                    v.title = c.getString(1) != null ? c.getString(1) : f.getName();
                    v.path = path;
                    v.duration = Math.max(0L, c.getLong(3));
                    v.size = Math.max(0L, c.getLong(4));
                    v.dateAdded = Math.max(0L, c.getLong(5));
                    v.dateModified = Math.max(0L, c.getLong(6));
                    v.folderName = folderName;
                    int vw = c.getInt(8);
                    int vh = c.getInt(9);
                    v.mimeType = c.getString(10);
                    int orient = hasOrient ? c.getInt(11) : 0;
                    if (orient == 90 || orient == 270) {
                        int tmp = vw;
                        vw = vh;
                        vh = tmp;
                    }
                    v.width = vw;
                    v.height = vh;
                    v.isAudioOnly = false;
                    v.hasSrt = hasLocalSubtitle(path, dirFilesCache);

                    addToFolderMap(scanned, folderMap, v, null, false);
                }
            }
        } catch (Exception ignored) {}

        // 2. Scan Persisted SAF Custom Folders (video files only)
        ArrayList<CustomFolderEntry> safEntries = prefs.getSafFolders();
        for (CustomFolderEntry entry : safEntries) {
            try {
                Uri treeUri = Uri.parse(entry.treeUri);
                String rootDocId = DocumentsContract.getTreeDocumentId(treeUri);
                scanSafDirectoryRecursive(ctx, treeUri, rootDocId, entry.displayName,
                        excluded, showHidden, seenKeys, scanned, folderMap, 0);
            } catch (Exception ignored) {}
        }

        ArrayList<FolderItem> folders = new ArrayList<>(folderMap.values());
        saveCacheToDisk(ctx, scanned);
        return new ScanResult(scanned, folders, false);
    }

    private static void scanSafDirectoryRecursive(
            Context ctx,
            Uri treeUri,
            String parentDocId,
            String folderDisplayName,
            Set<String> excluded,
            boolean showHidden,
            HashSet<String> seenKeys,
            ArrayList<VideoItem> scanned,
            LinkedHashMap<String, FolderItem> folderMap,
            int depth) {
        if (depth > 3) return;
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId);
        String[] proj = new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
        };
        try (Cursor c = ctx.getContentResolver().query(childrenUri, proj, null, null, null)) {
            if (c == null) return;
            while (c.moveToNext()) {
                String docId = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                long size = Math.max(0L, c.getLong(3));
                long modMs = Math.max(0L, c.getLong(4));
                if (docId == null || name == null) continue;
                if (!showHidden && (name.startsWith(".") || ".nomedia".equalsIgnoreCase(name))) continue;

                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    if (!excluded.contains(name)) {
                        scanSafDirectoryRecursive(ctx, treeUri, docId, name, excluded, showHidden, seenKeys, scanned, folderMap, depth + 1);
                    }
                    continue;
                }

                if (!isVideoFileNameOrMime(name, mime)) continue;
                if (excluded.contains(folderDisplayName)) continue;

                Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                String uriStr = docUri.toString();
                if (!seenKeys.add(dedupKey(uriStr, name, size))) continue;

                VideoItem item = new VideoItem();
                item.id = null;
                item.title = name;
                item.path = uriStr;
                item.safTreeUri = treeUri.toString();
                item.folderName = folderDisplayName;
                item.mimeType = mime;
                item.size = size;
                item.dateModified = modMs / 1000L;
                item.dateAdded = item.dateModified;
                item.isAudioOnly = false;

                addToFolderMap(scanned, folderMap, item, treeUri.toString(), true);
            }
        } catch (Exception ignored) {}
    }

    private static void addToFolderMap(
            ArrayList<VideoItem> scanned,
            LinkedHashMap<String, FolderItem> folderMap,
            VideoItem item,
            String pathOrUri,
            boolean isSaf) {
        scanned.add(item);
        FolderItem fi = folderMap.get(item.folderName);
        if (fi == null) {
            fi = new FolderItem(item.folderName);
            fi.pathOrUri = pathOrUri;
            fi.isSafFolder = isSaf;
            folderMap.put(item.folderName, fi);
        }
        fi.videos.add(item);
    }

    private static final HashSet<String> DIR_UNLISTABLE = new HashSet<>();

    static boolean shouldSkipFile(File f, String folderName, Set<String> excluded, boolean showHidden, HashMap<String, Boolean> nomediaCache) {
        return shouldSkipFile(f, folderName, excluded, showHidden, nomediaCache, null);
    }

    static boolean shouldSkipFile(File f, String folderName, Set<String> excluded, boolean showHidden,
                                  HashMap<String, Boolean> nomediaCache, HashMap<String, HashSet<String>> dirFilesCache) {
        if (excluded != null && excluded.contains(folderName)) return true;
        if (!showHidden) {
            if (folderName != null && folderName.startsWith(".")) return true;
            if (f.getName().startsWith(".")) return true;
            File parent = f.getParentFile();
            if (parent != null) {
                String pKey = parent.getAbsolutePath();
                Boolean hasNoMedia = nomediaCache.get(pKey);
                if (hasNoMedia == null) {
                    if (dirFilesCache != null) {
                        HashSet<String> files = getDirFilesLower(parent, dirFilesCache);
                        hasNoMedia = files != DIR_UNLISTABLE
                                ? files.contains(".nomedia")
                                : new File(parent, ".nomedia").exists();
                    } else {
                        hasNoMedia = new File(parent, ".nomedia").exists();
                    }
                    nomediaCache.put(pKey, hasNoMedia);
                }
                if (hasNoMedia) return true;
            }
        }
        return false;
    }

    private static HashSet<String> getDirFilesLower(File parent, HashMap<String, HashSet<String>> dirFilesCache) {
        String key = parent.getAbsolutePath();
        HashSet<String> cached = dirFilesCache.get(key);
        if (cached != null) return cached;
        String[] names = parent.list();
        if (names == null) {
            dirFilesCache.put(key, DIR_UNLISTABLE);
            return DIR_UNLISTABLE;
        }
        HashSet<String> set = new HashSet<>(Math.max(16, names.length * 2));
        for (String n : names) {
            if (n != null) set.add(n.toLowerCase(Locale.US));
        }
        dirFilesCache.put(key, set);
        return set;
    }

    static String dedupKey(String pathOrUri, String fileName, long sizeBytes) {
        if (pathOrUri != null && !pathOrUri.startsWith("content://")) {
            return "p:" + pathOrUri;
        }
        String cleanName = fileName == null ? "" : fileName.toLowerCase(Locale.US);
        if (!cleanName.isEmpty() && sizeBytes > 0) {
            return "ns:" + cleanName + ":" + sizeBytes;
        }
        return "u:" + pathOrUri;
    }

    static boolean isVideoFileNameOrMime(String name, String mime) {
        if (mime != null && mime.startsWith("video/")) return true;
        String low = name.toLowerCase(Locale.US);
        return low.endsWith(".mp4") || low.endsWith(".mkv") || low.endsWith(".webm")
                || low.endsWith(".avi") || low.endsWith(".mov") || low.endsWith(".flv")
                || low.endsWith(".ts") || low.endsWith(".m4v") || low.endsWith(".3gp") || low.endsWith(".wmv");
    }

    static boolean hasLocalSubtitle(String path) {
        return hasLocalSubtitle(path, null);
    }

    static boolean hasLocalSubtitle(String path, HashMap<String, HashSet<String>> dirFilesCache) {
        if (path == null || path.startsWith("content://")) return false;
        File f = new File(path);
        if (dirFilesCache != null) {
            File parent = f.getParentFile();
            if (parent != null) {
                HashSet<String> files = getDirFilesLower(parent, dirFilesCache);
                if (files != DIR_UNLISTABLE) {
                    String name = f.getName();
                    int nameDot = name.lastIndexOf('.');
                    String baseLower = (nameDot > 0 ? name.substring(0, nameDot) : name).toLowerCase(Locale.US);
                    for (String ext : new String[]{".srt", ".ass", ".ssa", ".vtt", ".sub"}) {
                        if (files.contains(baseLower + ext)) return true;
                    }
                    return false;
                }
            }
        }
        int dot = path.lastIndexOf('.');
        String base = dot > 0 ? path.substring(0, dot) : path;
        for (String ext : new String[]{".srt", ".ass", ".ssa", ".vtt", ".sub"}) {
            if (new File(base + ext).exists()) return true;
        }
        return false;
    }

    public static void sortVideos(ArrayList<VideoItem> list, int sortMode, boolean asc, PrefsManager prefs) {
        Collections.sort(list, (a, b) -> {
            int c;
            switch (sortMode) {
                case SORT_DATE_ADDED:
                    c = Long.compare(a.dateAdded, b.dateAdded);
                    break;
                case SORT_DURATION:
                    c = Long.compare(a.duration, b.duration);
                    break;
                case SORT_SIZE:
                    c = Long.compare(a.size, b.size);
                    break;
                case SORT_DATE_MOD:
                    c = Long.compare(Math.max(a.dateModified, a.dateAdded), Math.max(b.dateModified, b.dateAdded));
                    break;
                case SORT_LAST_PLAYED:
                    long la = prefs != null ? prefs.getLastPlayedEpoch(a.path) : 0L;
                    long lb = prefs != null ? prefs.getLastPlayedEpoch(b.path) : 0L;
                    c = Long.compare(la, lb);
                    break;
                case SORT_NAME:
                default:
                    String ta = a.title != null ? a.title : "";
                    String tb = b.title != null ? b.title : "";
                    c = ta.compareToIgnoreCase(tb);
                    break;
            }
            return asc ? c : -c;
        });
    }

    public static ArrayList<VideoItem> filterVideos(ArrayList<VideoItem> src, String query, FilterSpec spec) {
        String low = query == null ? "" : query.trim().toLowerCase(Locale.US);
        ArrayList<VideoItem> out = new ArrayList<>();
        for (VideoItem v : src) {
            if (v.isAudioOnly) continue;
            if (!low.isEmpty()) {
                String t = v.title != null ? v.title.toLowerCase(Locale.US) : "";
                String fn = v.folderName != null ? v.folderName.toLowerCase(Locale.US) : "";
                if (!t.contains(low) && !fn.contains(low)) continue;
            }
            if (spec != null) {
                if (spec.durationBucket == FILTER_DUR_SHORT && v.duration >= 60_000L) continue;
                if (spec.durationBucket == FILTER_DUR_MEDIUM && (v.duration < 60_000L || v.duration > 1_200_000L)) continue;
                if (spec.durationBucket == FILTER_DUR_LONG && v.duration <= 1_200_000L) continue;

                int maxDim = Math.max(v.width, v.height);
                if (spec.resolutionBucket == FILTER_RES_4K && !v.is4K()) continue;
                if (spec.resolutionBucket == FILTER_RES_1080 && maxDim < 1900) continue;
                if (spec.resolutionBucket == FILTER_RES_720_DOWN && maxDim >= 1900) continue;

                if (spec.minSizeBytes > 0L && v.size < spec.minSizeBytes) continue;
            }
            out.add(v);
        }
        return out;
    }

    public static void saveCacheToDisk(Context ctx, ArrayList<VideoItem> list) {
        try {
            JSONArray arr = new JSONArray();
            for (VideoItem v : list) {
                JSONObject o = new JSONObject();
                o.put("id", v.id);
                o.put("t", v.title);
                o.put("p", v.path);
                o.put("f", v.folderName);
                o.put("d", v.duration);
                o.put("s", v.size);
                o.put("da", v.dateAdded);
                o.put("dm", v.dateModified);
                o.put("w", v.width);
                o.put("h", v.height);
                o.put("mt", v.mimeType);
                o.put("ao", v.isAudioOnly);
                o.put("srt", v.hasSrt);
                o.put("saf", v.safTreeUri);
                o.put("rf", true);
                arr.put(o);
            }
            try (FileOutputStream fos = new FileOutputStream(new File(ctx.getFilesDir(), CACHE_FILE))) {
                fos.write(arr.toString().getBytes("UTF-8"));
            }
        } catch (Exception ignored) {}
    }

    public static ScanResult loadCacheFromDisk(Context ctx) {
        File file = new File(ctx.getFilesDir(), CACHE_FILE);
        if (!file.isFile()) {
            // Check legacy cache too for smooth upgrade without blank screen on first launch
            File legacy = new File(ctx.getFilesDir(), "library_cache.json");
            if (!legacy.isFile()) return null;
            file = legacy;
        }
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] data = new byte[(int) file.length()];
            int r = 0;
            while (r < data.length) {
                int n = fis.read(data, r, data.length - r);
                if (n < 0) break;
                r += n;
            }
            JSONArray arr = new JSONArray(new String(data, "UTF-8"));
            LinkedHashMap<String, FolderItem> map = new LinkedHashMap<>();
            ArrayList<VideoItem> list = new ArrayList<>();
            boolean needsRefresh = false;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                VideoItem v = new VideoItem();
                v.id = o.optString("id", null);
                v.title = o.optString("t");
                v.path = o.optString("p");
                v.folderName = o.optString("f", "Storage");
                v.duration = o.optLong("d");
                v.size = o.optLong("s");
                v.dateAdded = o.optLong("da");
                v.dateModified = o.optLong("dm", v.dateAdded);
                v.width = o.optInt("w");
                v.height = o.optInt("h");
                v.mimeType = o.optString("mt", null);
                v.isAudioOnly = o.optBoolean("ao", false);
                v.hasSrt = o.optBoolean("srt", false);
                v.safTreeUri = o.optString("saf", null);
                if (v.isAudioOnly) { needsRefresh = true; continue; }
                if (!o.optBoolean("rf", false)) needsRefresh = true;

                // Remove stale missing disk entries automatically from cache
                if (v.path != null && !v.path.startsWith("content://")) {
                    if (!new File(v.path).exists()) {
                        needsRefresh = true;
                        continue;
                    }
                }
                addToFolderMap(list, map, v, v.safTreeUri, v.safTreeUri != null);
            }
            return new ScanResult(list, new ArrayList<>(map.values()), needsRefresh);
        } catch (Exception ignored) {
            return null;
        }
    }
}
