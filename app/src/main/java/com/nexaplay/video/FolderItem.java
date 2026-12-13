package com.nexaplay.video;

import java.util.ArrayList;

public class FolderItem {
    public String name;
    public String pathOrUri;
    public boolean isSafFolder;
    public ArrayList<VideoItem> videos = new ArrayList<>();

    public FolderItem(String name) {
        this.name = name;
    }
}
