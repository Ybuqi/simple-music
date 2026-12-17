package com.kenji.simplemusic;

import java.io.File;

/** 一首本地歌曲。歌名/歌手由文件名解析，不做昂贵的元数据提取。 */
public class Song {
    public final String path;
    public String title;
    public String artist;
    /** 时长毫秒，0 表示未知（后台提取 ID3/媒体信息后填充）。 */
    public int durationMs = 0;
    public final long fileSize;
    /** 是否已尝试提取 ID3/时长（避免每次打开都重复提取提不到的歌）。 */
    public boolean metaTried = false;

    public Song(File file) {
        this.path = file.getAbsolutePath();
        this.fileSize = file.length();
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        // 尝试解析 "歌手 - 歌名" 格式（也兼容全角破折号和下划线分隔的常见写法）
        String t = name;
        String a = "";
        int sep = name.indexOf(" - ");
        if (sep < 0) {
            sep = name.indexOf(" — ");
        }
        if (sep > 0 && sep + 3 < name.length()) {
            a = name.substring(0, sep).trim();
            t = name.substring(sep + 3).trim();
        } else {
            // 兼容 "歌名-歌手" 无空格写法（取最后一个连字符）
            int dash = name.lastIndexOf('-');
            if (dash > 0 && dash + 1 < name.length()) {
                t = name.substring(0, dash).trim();
                a = name.substring(dash + 1).trim();
            }
        }
        this.title = t.length() > 0 ? t : name;
        this.artist = a;
    }

    /** 从歌曲缓存恢复（不读文件，打开应用时秒出列表）。 */
    public Song(String path, String title, String artist,
                int durationMs, long fileSize) {
        this.path = path;
        this.title = title;
        this.artist = artist;
        this.durationMs = durationMs;
        this.fileSize = fileSize;
    }

    public String displayArtist() {
        return artist.length() > 0 ? artist : "未知歌手";
    }

    /** 同目录同名的 .lrc 文件（也尝试 .LRC）。 */
    public File lrcFile() {
        int dot = path.lastIndexOf('.');
        String base = dot > 0 ? path.substring(0, dot) : path;
        File f = new File(base + ".lrc");
        if (f.exists()) {
            return f;
        }
        File f2 = new File(base + ".LRC");
        if (f2.exists()) {
            return f2;
        }
        return null;
    }
}
