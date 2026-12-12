package com.nexaplay.video;

import java.util.ArrayList;
import java.util.Locale;

class VideoItem {
    public String id, title, path, folderName, vaultFileName;
    public String mimeType, videoCodec, audioCodec, containerFormat, safTreeUri;
    public long duration, size, dateAdded, dateModified;
    public int width, height, bitrate, audioChannels, audioSampleRate;
    public float frameRate;
    public boolean hasSrt, isVaultItem, isNetworkItem, orientationVerified, isAudioOnly;

    public boolean is4K() {
        return !isAudioOnly && (width >= 3800 || height >= 2100);
    }

    public boolean is1080pOrHigher() {
        return !isAudioOnly && Math.max(width, height) >= 1900;
    }

    public boolean isNew() {
        return dateAdded >= (System.currentTimeMillis() / 1000L) - 604800L;
    }

    public String getExtension() {
        if (title == null) return "";
        int dot = title.lastIndexOf('.');
        if (dot > 0 && dot < title.length() - 1) {
            return title.substring(dot + 1).toLowerCase(Locale.US);
        }
        return "";
    }

    public String getQualityBadge() {
        if (isAudioOnly) return "AUDIO";
        int minSide = Math.min(width, height);
        int maxSide = Math.max(width, height);
        if (maxSide >= 3800 || minSide >= 2100) return "4K";
        if (maxSide >= 2500 || minSide >= 1400) return "2K";
        if (maxSide >= 1900 || minSide >= 1060) return "1080p";
        if (maxSide >= 1260 || minSide >= 700) return "720p";
        if (minSide >= 460) return "480p";
        return "";
    }
}

class FolderItem {
    public String name;
    public String pathOrUri;
    public boolean isSafFolder;
    public ArrayList<VideoItem> videos = new ArrayList<>();

    public FolderItem(String name) {
        this.name = name;
    }
}

class BookmarkItem {
    public long positionMs;
    public String label;
    public long createdAt;

    public BookmarkItem(long positionMs, String label, long createdAt) {
        this.positionMs = positionMs;
        this.label = label;
        this.createdAt = createdAt;
    }
}

class CustomFolderEntry {
    public String treeUri;
    public String displayName;

    public CustomFolderEntry(String treeUri, String displayName) {
        this.treeUri = treeUri;
        this.displayName = displayName;
    }
}

class PlaylistHolder {
    public static ArrayList<VideoItem> currentList = new ArrayList<>();
    public static int currentIndex = 0;
    public static boolean startInBg = false;
    public static String lastPlayedPath = null;

    public static boolean moveItem(int from, int to) {
        if (currentList == null || from < 0 || to < 0 || from >= currentList.size() || to >= currentList.size() || from == to) {
            return false;
        }
        VideoItem item = currentList.remove(from);
        currentList.add(to, item);
        if (currentIndex == from) {
            currentIndex = to;
        } else if (from < currentIndex && to >= currentIndex) {
            currentIndex--;
        } else if (from > currentIndex && to <= currentIndex) {
            currentIndex++;
        }
        return true;
    }

    public static boolean removeItem(int index) {
        if (currentList == null || index < 0 || index >= currentList.size()) return false;
        currentList.remove(index);
        if (currentList.isEmpty()) {
            currentIndex = 0;
            return true;
        }
        if (index < currentIndex) {
            currentIndex--;
        } else if (currentIndex >= currentList.size()) {
            currentIndex = currentList.size() - 1;
        }
        return true;
    }
}
