package com.kenji.simplemusic;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 自定义歌单存储：歌单名 + 歌曲文件路径列表，JSON 存 SharedPreferences。
 * 歌曲被移动/删除后，路径对不上扫描结果的条目在展示时自动跳过，数据本身保留。
 */
public class PlaylistStore {

    public static class Playlist {
        public String name;
        public final List<String> paths = new ArrayList<String>();

        public Playlist(String name) {
            this.name = name;
        }

        public boolean contains(String path) {
            return paths.contains(path);
        }
    }

    private static final String PREFS = "simplemusic";
    private static final String KEY = "playlists_json";

    public static List<Playlist> load(Context context) {
        List<Playlist> result = new ArrayList<Playlist>();
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String json = prefs.getString(KEY, null);
        if (json == null || json.length() == 0) {
            return result;
        }
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.getJSONObject(i);
                Playlist playlist = new Playlist(obj.optString("name", "未命名歌单"));
                JSONArray paths = obj.optJSONArray("paths");
                if (paths != null) {
                    for (int j = 0; j < paths.length(); j++) {
                        playlist.paths.add(paths.getString(j));
                    }
                }
                result.add(playlist);
            }
        } catch (Exception e) {
            // 数据损坏时返回空列表，不让应用崩溃
            return new ArrayList<Playlist>();
        }
        return result;
    }

    public static void save(Context context, List<Playlist> playlists) {
        try {
            JSONArray array = new JSONArray();
            for (int i = 0; i < playlists.size(); i++) {
                Playlist playlist = playlists.get(i);
                JSONObject obj = new JSONObject();
                obj.put("name", playlist.name);
                JSONArray paths = new JSONArray();
                for (int j = 0; j < playlist.paths.size(); j++) {
                    paths.put(playlist.paths.get(j));
                }
                obj.put("paths", paths);
                array.put(obj);
            }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY, array.toString()).commit();
        } catch (Exception e) {
            // 保存失败静默处理，界面层已给出操作反馈
        }
    }
}
