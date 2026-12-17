package com.kenji.simplemusic;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 歌曲列表缓存：首次全量扫描后把列表存到应用内部存储，
 * 之后打开应用直接读缓存，不再扫描内存卡；
 * 新增/删除歌曲后由用户手动全量扫描或选文件夹扫描刷新。
 * 缓存文件存在（含扫到 0 首）就不再自动扫描；文件不存在或损坏返回 null。
 */
public class SongCache {

    public static class Cached {
        public final List<Song> songs;
        public final long scannedAt;

        Cached(List<Song> songs, long scannedAt) {
            this.songs = songs;
            this.scannedAt = scannedAt;
        }
    }

    private static final String FILE_NAME = "songs_cache.json";

    /** 读取缓存；无缓存或缓存损坏返回 null（调用方做首次全量扫描）。 */
    public static Cached load(Context context) {
        File file = new File(context.getFilesDir(), FILE_NAME);
        if (!file.exists()) {
            return null;
        }
        try {
            FileInputStream in = new FileInputStream(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            in.close();
            JSONObject root = new JSONObject(out.toString("UTF-8"));
            JSONArray array = root.getJSONArray("songs");
            List<Song> songs = new ArrayList<Song>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.getJSONObject(i);
                String path = obj.optString("path", "");
                if (path.length() == 0) {
                    continue;
                }
                Song song = new Song(path,
                        obj.optString("title", ""),
                        obj.optString("artist", ""),
                        obj.optInt("duration", 0),
                        obj.optLong("size", 0));
                song.metaTried = obj.optInt("meta", 0) == 1;
                songs.add(song);
            }
            return new Cached(songs, root.optLong("scannedAt", 0));
        } catch (Exception e) {
            return null;
        }
    }

    /** 保存缓存（先写临时文件再改名，避免写一半被杀导致缓存损坏）。 */
    public static void save(Context context, List<Song> songs, long scannedAt) {
        try {
            JSONArray array = new JSONArray();
            for (int i = 0; i < songs.size(); i++) {
                Song s = songs.get(i);
                JSONObject obj = new JSONObject();
                obj.put("path", s.path);
                obj.put("title", s.title);
                obj.put("artist", s.artist);
                obj.put("duration", s.durationMs);
                obj.put("size", s.fileSize);
                obj.put("meta", s.metaTried ? 1 : 0);
                array.put(obj);
            }
            JSONObject root = new JSONObject();
            root.put("version", 1);
            root.put("scannedAt", scannedAt);
            root.put("songs", array);
            File tmp = new File(context.getFilesDir(), FILE_NAME + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            out.write(root.toString().getBytes("UTF-8"));
            out.close();
            File file = new File(context.getFilesDir(), FILE_NAME);
            if (!tmp.renameTo(file)) {
                // 改名失败时直接覆盖写
                FileOutputStream direct = new FileOutputStream(file);
                direct.write(root.toString().getBytes("UTF-8"));
                direct.close();
                tmp.delete();
            }
        } catch (Exception e) {
            // 缓存保存失败不影响本次使用，下次打开会重新扫描
        }
    }
}
