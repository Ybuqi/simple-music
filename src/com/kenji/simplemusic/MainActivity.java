package com.kenji.simplemusic;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 「简听」主界面：歌单列表 / 歌词两个页签 + 底部播放控制。
 * 纯代码构建 UI，零第三方依赖，只用 API 10 及以下的方法，适配小屏老手机。
 */
public class MainActivity extends Activity implements MusicService.Listener {

    private static final int COLOR_BG = 0xFF121212;
    private static final int COLOR_PANEL = 0xFF1C1C1C;
    private static final int COLOR_TEXT = 0xFFFFFFFF;
    private static final int COLOR_SUB = 0xFFAAAAAA;
    private static final int COLOR_ACCENT = 0xFFFFB300;
    private static final int COLOR_HIGHLIGHT_BG = 0xFF263238;
    private static final int MAX_SONGS = 5000;
    private static final int MAX_DEPTH = 10;

    private MusicService service;
    private boolean bound = false;

    private List<Song> songs = new ArrayList<Song>();
    private List<Integer> filtered = new ArrayList<Integer>();
    private String query = "";
    private boolean scanning = false;
    private boolean showingLyrics = false;

    private List<LrcParser.Line> lyricLines = new ArrayList<LrcParser.Line>();
    private int currentLyricIndex = -1;
    private String lyricSongPath = null;

    private TextView statusView;
    private EditText searchView;
    private Button tabListButton;
    private Button tabLyricsButton;
    private ListView songListView;
    private FrameLayout lyricsFrame;
    private ListView lyricListView;
    private TextView lyricEmptyView;
    private TextView nowTitleView;
    private TextView nowArtistView;
    private SeekBar seekBar;
    private TextView curTimeView;
    private TextView totalTimeView;
    private Button playButton;
    private Button modeButton;

    private SongAdapter songAdapter;
    private LyricAdapter lyricAdapter;
    private boolean draggingSeek = false;
    private int tickCount = 0;

    private final Handler handler = new Handler();
    private final Runnable ticker = new Runnable() {
        public void run() {
            updateProgress();
            handler.postDelayed(this, 500);
        }
    };

    private final ServiceConnection connection = new ServiceConnection() {
        public void onServiceConnected(ComponentName name, IBinder binder) {
            service = ((MusicService.LocalBinder) binder).getService();
            service.setListener(MainActivity.this);
            bound = true;
            if (service.getPlaylist().size() > 0) {
                // 从通知栏回来：沿用服务里的歌单，不重新扫描
                songs = service.getPlaylist();
                rebuildFilter();
                Song cur = service.getCurrentSong();
                if (cur != null) {
                    loadLyrics(cur);
                }
                syncUi();
            } else {
                scanSongs();
            }
        }

        public void onServiceDisconnected(ComponentName name) {
            bound = false;
            service = null;
        }
    };

    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        Intent intent = new Intent(this, MusicService.class);
        startService(intent);
        bindService(intent, connection, Context.BIND_AUTO_CREATE);
    }

    protected void onResume() {
        super.onResume();
        handler.post(ticker);
        syncUi();
    }

    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
        if (service != null) {
            service.saveState();
        }
    }

    protected void onDestroy() {
        if (service != null) {
            service.setListener(null);
            if (!service.isPlaying() && service.getCurrentSong() == null) {
                stopService(new Intent(this, MusicService.class));
            }
        }
        if (bound) {
            unbindService(connection);
            bound = false;
        }
        super.onDestroy();
    }

    // ---------- UI 构建 ----------

    private int dp(int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    private Button makeButton(String text, float textSizeSp) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp);
        b.setTextColor(COLOR_TEXT);
        b.setBackgroundDrawable(buttonBackground(0xFF2A2A2A, 0xFF3D3D3D));
        b.setPadding(dp(6), dp(10), dp(6), dp(10));
        return b;
    }

    private StateListDrawable buttonBackground(int normal, int pressed) {
        GradientDrawable n = new GradientDrawable();
        n.setColor(normal);
        n.setCornerRadius(dp(6));
        GradientDrawable p = new GradientDrawable();
        p.setColor(pressed);
        p.setCornerRadius(dp(6));
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, p);
        s.addState(new int[]{}, n);
        return s;
    }

    private TextView makeText(String text, float sizeSp, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        t.setTextColor(color);
        return t;
    }

    private LinearLayout.LayoutParams weightParams(int width, int height, float weight) {
        return new LinearLayout.LayoutParams(width, height, weight);
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(COLOR_BG);
        // 根布局可获焦，避免启动时搜索框抢焦点弹输入法
        root.setFocusable(true);
        root.setFocusableInTouchMode(true);

        // 标题行：应用名 + 状态 + 重新扫描
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.setPadding(dp(12), dp(8), dp(8), dp(4));
        TextView appName = makeText("简听", 22, COLOR_ACCENT);
        appName.setTypeface(Typeface.DEFAULT_BOLD);
        titleRow.addView(appName);
        statusView = makeText("正在准备…", 13, COLOR_SUB);
        statusView.setPadding(dp(10), 0, dp(6), 0);
        titleRow.addView(statusView, weightParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button updateButton = makeButton("更新", 14);
        updateButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                new LanUpdater(MainActivity.this).showDialog();
            }
        });
        titleRow.addView(updateButton);
        Button rescanButton = makeButton("重新扫描", 14);
        rescanButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                scanSongs();
            }
        });
        titleRow.addView(rescanButton);
        root.addView(titleRow);

        // 搜索框
        searchView = new EditText(this);
        searchView.setHint("搜索歌名或歌手");
        searchView.setSingleLine(true);
        searchView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        searchView.setTextColor(COLOR_TEXT);
        searchView.setHintTextColor(0xFF777777);
        searchView.setBackgroundColor(0xFF222222);
        searchView.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchParams.setMargins(dp(8), dp(4), dp(8), dp(4));
        root.addView(searchView, searchParams);
        searchView.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { }
            public void afterTextChanged(Editable s) {
                query = s.toString().trim().toLowerCase();
                rebuildFilter();
            }
        });

        // 页签：歌单 / 歌词
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setPadding(dp(8), dp(2), dp(8), dp(2));
        tabListButton = makeButton("歌单", 17);
        tabLyricsButton = makeButton("歌词", 17);
        tabListButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showTab(false); }
        });
        tabLyricsButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showTab(true); }
        });
        LinearLayout.LayoutParams tabParams = weightParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tabParams.setMargins(dp(2), 0, dp(2), 0);
        tabRow.addView(tabListButton, tabParams);
        LinearLayout.LayoutParams tabParams2 = weightParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tabParams2.setMargins(dp(2), 0, dp(2), 0);
        tabRow.addView(tabLyricsButton, tabParams2);
        root.addView(tabRow);

        // 内容区
        FrameLayout content = new FrameLayout(this);
        songListView = new ListView(this);
        songListView.setBackgroundColor(COLOR_BG);
        songListView.setCacheColorHint(Color.TRANSPARENT);
        songListView.setDivider(new ColorDrawable(0xFF2E2E2E));
        songListView.setDividerHeight(1);
        songAdapter = new SongAdapter();
        songListView.setAdapter(songAdapter);
        songListView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (service == null || position < 0 || position >= filtered.size()) {
                    return;
                }
                int index = filtered.get(position).intValue();
                hideKeyboard();
                service.setPlaylist(songs);
                service.loadTrack(index, true, 0);
            }
        });
        content.addView(songListView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        lyricsFrame = new FrameLayout(this);
        lyricListView = new ListView(this);
        lyricListView.setBackgroundColor(COLOR_BG);
        lyricListView.setCacheColorHint(Color.TRANSPARENT);
        lyricListView.setDivider(null);
        lyricAdapter = new LyricAdapter();
        lyricListView.setAdapter(lyricAdapter);
        lyricsFrame.addView(lyricListView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        lyricEmptyView = makeText("暂无歌词\n（把同名 .lrc 放到歌曲同一文件夹）", 17, COLOR_SUB);
        lyricEmptyView.setGravity(Gravity.CENTER);
        lyricsFrame.addView(lyricEmptyView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        lyricsFrame.setVisibility(View.GONE);
        content.addView(lyricsFrame, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(content, weightParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        // 底部播放区
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setBackgroundColor(COLOR_PANEL);
        bottom.setPadding(dp(12), dp(8), dp(12), dp(10));

        nowTitleView = makeText("未选择歌曲", 20, COLOR_TEXT);
        nowTitleView.setTypeface(Typeface.DEFAULT_BOLD);
        nowTitleView.setSingleLine(true);
        bottom.addView(nowTitleView);
        nowArtistView = makeText("点歌单里的歌曲开始播放", 14, COLOR_SUB);
        nowArtistView.setSingleLine(true);
        bottom.addView(nowArtistView);

        LinearLayout seekRow = new LinearLayout(this);
        seekRow.setOrientation(LinearLayout.HORIZONTAL);
        seekRow.setGravity(Gravity.CENTER_VERTICAL);
        curTimeView = makeText("0:00", 14, COLOR_SUB);
        totalTimeView = makeText("0:00", 14, COLOR_SUB);
        seekBar = new SeekBar(this);
        seekBar.setMax(1000);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser && service != null && service.getDuration() > 0) {
                    int ms = (int) ((long) progress * service.getDuration() / 1000);
                    curTimeView.setText(formatTime(ms));
                }
            }
            public void onStartTrackingTouch(SeekBar sb) {
                draggingSeek = true;
            }
            public void onStopTrackingTouch(SeekBar sb) {
                draggingSeek = false;
                if (service != null && service.getDuration() > 0) {
                    int ms = (int) ((long) sb.getProgress() * service.getDuration() / 1000);
                    service.seekTo(ms);
                    updateLyricHighlight(ms, true);
                }
            }
        });
        seekRow.addView(curTimeView);
        seekRow.addView(seekBar, weightParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        seekRow.addView(totalTimeView);
        bottom.addView(seekRow);

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        Button prevButton = makeButton("上一首", 16);
        playButton = makeButton("播放", 19);
        Button nextButton = makeButton("下一首", 16);
        modeButton = makeButton("顺序", 16);
        prevButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (service != null) service.previous();
            }
        });
        playButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (service == null) return;
                if (service.getCurrentSong() == null && songs.size() > 0) {
                    service.setPlaylist(songs);
                    service.loadTrack(0, true, 0);
                } else {
                    service.togglePlayPause();
                }
            }
        });
        nextButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (service != null) service.next(false);
            }
        });
        modeButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (service == null) return;
                int nextMode = (service.getMode() + 1) % 3;
                service.setMode(nextMode);
                updateModeButton();
                Toast.makeText(MainActivity.this,
                        "播放模式：" + modeName(nextMode), Toast.LENGTH_SHORT).show();
            }
        });
        controls.addView(prevButton, controlParams());
        controls.addView(playButton, controlParams());
        controls.addView(nextButton, controlParams());
        controls.addView(modeButton, controlParams());
        bottom.addView(controls);

        root.addView(bottom);
        setContentView(root);
        root.requestFocus();
        showTab(false);
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null && searchView != null) {
            imm.hideSoftInputFromWindow(searchView.getWindowToken(), 0);
            searchView.clearFocus();
        }
    }

    private LinearLayout.LayoutParams controlParams() {
        LinearLayout.LayoutParams p = weightParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        p.setMargins(dp(3), dp(4), dp(3), 0);
        return p;
    }

    private void showTab(boolean lyrics) {
        showingLyrics = lyrics;
        songListView.setVisibility(lyrics ? View.GONE : View.VISIBLE);
        lyricsFrame.setVisibility(lyrics ? View.VISIBLE : View.GONE);
        tabListButton.setBackgroundDrawable(buttonBackground(
                lyrics ? 0xFF2A2A2A : 0xFF00695C, 0xFF3D3D3D));
        tabLyricsButton.setBackgroundDrawable(buttonBackground(
                lyrics ? 0xFF00695C : 0xFF2A2A2A, 0xFF3D3D3D));
        if (lyrics && currentLyricIndex >= 0) {
            lyricListView.setSelection(Math.max(0, currentLyricIndex - 2));
        }
    }

    private String modeName(int mode) {
        if (mode == MusicService.MODE_LOOP_ONE) return "单曲循环";
        if (mode == MusicService.MODE_SHUFFLE) return "随机";
        return "顺序";
    }

    private void updateModeButton() {
        if (service != null && modeButton != null) {
            modeButton.setText(modeName(service.getMode()));
        }
    }

    // ---------- 扫描 ----------

    private void scanSongs() {
        if (scanning) {
            return;
        }
        String state = Environment.getExternalStorageState();
        if (!Environment.MEDIA_MOUNTED.equals(state)
                && !Environment.MEDIA_MOUNTED_READ_ONLY.equals(state)) {
            statusView.setText("内存卡未挂载");
            Toast.makeText(this, "没有检测到内存卡，请先插入内存卡",
                    Toast.LENGTH_LONG).show();
            return;
        }
        scanning = true;
        statusView.setText("正在扫描内存卡…");
        Thread thread = new Thread(new Runnable() {
            public void run() {
                final List<Song> found = new ArrayList<Song>();
                File root = Environment.getExternalStorageDirectory();
                if (root != null) {
                    scanDir(root, 0, found, true);
                }
                Collections.sort(found, new Comparator<Song>() {
                    public int compare(Song a, Song b) {
                        return a.path.compareToIgnoreCase(b.path);
                    }
                });
                handler.post(new Runnable() {
                    public void run() {
                        scanning = false;
                        songs = found;
                        if (service != null) {
                            service.setPlaylist(songs);
                        }
                        rebuildFilter();
                        if (songs.size() == 0) {
                            statusView.setText("内存卡里没找到歌曲");
                            Toast.makeText(MainActivity.this,
                                    "没找到歌曲：请把 MP3 放到内存卡里，再点重新扫描",
                                    Toast.LENGTH_LONG).show();
                        } else if (songs.size() >= MAX_SONGS) {
                            statusView.setText("共 " + songs.size() + " 首（已达上限）");
                        } else {
                            statusView.setText("共 " + songs.size() + " 首");
                        }
                        restoreLastSong();
                        syncUi();
                    }
                });
            }
        });
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    private void scanDir(File dir, int depth, List<Song> found, boolean isRoot) {
        if (depth > MAX_DEPTH || found.size() >= MAX_SONGS) {
            return;
        }
        File[] files;
        try {
            files = dir.listFiles();
        } catch (Exception e) {
            return;
        }
        if (files == null) {
            return;
        }
        for (int i = 0; i < files.length; i++) {
            if (found.size() >= MAX_SONGS) {
                return;
            }
            File f = files[i];
            String name = f.getName();
            if (name.startsWith(".")) {
                continue; // 跳过隐藏文件/目录
            }
            if (f.isDirectory()) {
                if (isRoot && "Android".equals(name)) {
                    continue; // 跳过系统数据目录，加快扫描
                }
                scanDir(f, depth + 1, found, false);
            } else if (isAudioFile(name)) {
                found.add(new Song(f));
                if (found.size() % 200 == 0) {
                    final int count = found.size();
                    handler.post(new Runnable() {
                        public void run() {
                            statusView.setText("正在扫描…已找到 " + count + " 首");
                        }
                    });
                }
            }
        }
    }

    private boolean isAudioFile(String name) {
        String lower = name.toLowerCase();
        return lower.endsWith(".mp3") || lower.endsWith(".m4a")
                || lower.endsWith(".ogg") || lower.endsWith(".wav");
    }

    private void restoreLastSong() {
        if (service == null || service.getCurrentSong() != null || songs.size() == 0) {
            return;
        }
        SharedPreferences prefs = getSharedPreferences("simplemusic", Context.MODE_PRIVATE);
        String lastPath = prefs.getString("lastPath", null);
        int lastPos = prefs.getInt("lastPos", 0);
        int idx = service.indexOfPath(lastPath);
        if (idx >= 0) {
            // 恢复到上次的歌曲和进度，但不自动播放
            service.loadTrack(idx, false, lastPos);
            int posInFiltered = filtered.indexOf(Integer.valueOf(idx));
            if (posInFiltered >= 0) {
                songListView.setSelection(posInFiltered);
            }
        }
    }

    // ---------- 列表与过滤 ----------

    private void rebuildFilter() {
        filtered.clear();
        for (int i = 0; i < songs.size(); i++) {
            Song s = songs.get(i);
            if (query.length() == 0
                    || s.title.toLowerCase().indexOf(query) >= 0
                    || s.artist.toLowerCase().indexOf(query) >= 0) {
                filtered.add(Integer.valueOf(i));
            }
        }
        if (songAdapter != null) {
            songAdapter.notifyDataSetChanged();
        }
        if (!scanning && songs.size() > 0) {
            if (query.length() > 0) {
                statusView.setText("找到 " + filtered.size() + " 首");
            } else {
                statusView.setText("共 " + songs.size() + " 首");
            }
        }
    }

    private class SongHolder {
        TextView title;
        TextView artist;
    }

    private class SongAdapter extends BaseAdapter {
        public int getCount() {
            return filtered.size();
        }

        public Object getItem(int position) {
            return songs.get(filtered.get(position).intValue());
        }

        public long getItemId(int position) {
            return filtered.get(position).intValue();
        }

        public View getView(int position, View convertView, ViewGroup parent) {
            SongHolder holder;
            LinearLayout row;
            if (convertView == null) {
                row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(12), dp(9), dp(12), dp(9));
                holder = new SongHolder();
                holder.title = makeText("", 18, COLOR_TEXT);
                holder.title.setSingleLine(true);
                holder.artist = makeText("", 14, COLOR_SUB);
                holder.artist.setSingleLine(true);
                row.addView(holder.title);
                row.addView(holder.artist);
                row.setTag(holder);
            } else {
                row = (LinearLayout) convertView;
                holder = (SongHolder) row.getTag();
            }
            int index = filtered.get(position).intValue();
            Song song = songs.get(index);
            boolean isCurrent = service != null && index == service.getCurrentIndex()
                    && service.getCurrentSong() != null
                    && song.path.equals(service.getCurrentSong().path);
            holder.title.setText((isCurrent ? "\u00BB " : "") + song.title);
            holder.title.setTextColor(isCurrent ? COLOR_ACCENT : COLOR_TEXT);
            holder.artist.setText(song.displayArtist());
            row.setBackgroundColor(isCurrent ? COLOR_HIGHLIGHT_BG : COLOR_BG);
            return row;
        }
    }

    private class LyricAdapter extends BaseAdapter {
        public int getCount() {
            return lyricLines.size();
        }

        public Object getItem(int position) {
            return lyricLines.get(position);
        }

        public long getItemId(int position) {
            return position;
        }

        public View getView(int position, View convertView, ViewGroup parent) {
            TextView t;
            if (convertView == null) {
                t = new TextView(MainActivity.this);
                t.setGravity(Gravity.CENTER);
                t.setPadding(dp(12), dp(7), dp(12), dp(7));
            } else {
                t = (TextView) convertView;
            }
            boolean isCurrent = position == currentLyricIndex;
            String text = lyricLines.get(position).text;
            t.setText(text.length() > 0 ? text : " ");
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, isCurrent ? 21 : 17);
            t.setTextColor(isCurrent ? COLOR_ACCENT : 0xFFCCCCCC);
            t.setTypeface(isCurrent ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            t.setBackgroundColor(isCurrent ? COLOR_HIGHLIGHT_BG : COLOR_BG);
            return t;
        }
    }

    // ---------- 歌词 ----------

    private void loadLyrics(final Song song) {
        lyricSongPath = song.path;
        lyricLines = new ArrayList<LrcParser.Line>();
        currentLyricIndex = -1;
        lyricAdapter.notifyDataSetChanged();
        updateLyricEmptyVisibility();
        Thread thread = new Thread(new Runnable() {
            public void run() {
                final List<LrcParser.Line> lines = LrcParser.parse(song.lrcFile());
                handler.post(new Runnable() {
                    public void run() {
                        if (!song.path.equals(lyricSongPath)) {
                            return; // 已经切歌，丢弃旧结果
                        }
                        lyricLines = lines;
                        currentLyricIndex = -1;
                        lyricAdapter.notifyDataSetChanged();
                        updateLyricEmptyVisibility();
                        if (service != null) {
                            updateLyricHighlight(service.getPosition(), true);
                        }
                    }
                });
            }
        });
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    private void updateLyricEmptyVisibility() {
        boolean empty = lyricLines.size() == 0;
        lyricEmptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
        lyricListView.setVisibility(empty ? View.GONE : View.VISIBLE);
    }

    private void updateLyricHighlight(int positionMs, boolean force) {
        if (lyricLines.size() == 0) {
            return;
        }
        if (lyricLines.get(0).timeMs < 0) {
            // 纯文本歌词（无时间戳）：静态展示，不高亮、不自动滚动
            if (currentLyricIndex != -1) {
                currentLyricIndex = -1;
                lyricAdapter.notifyDataSetChanged();
            }
            return;
        }
        int idx = -1;
        int lo = 0;
        int hi = lyricLines.size() - 1;
        while (lo <= hi) {
            int mid = (lo + hi) / 2;
            if (lyricLines.get(mid).timeMs <= positionMs) {
                idx = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        if (idx != currentLyricIndex || force) {
            currentLyricIndex = idx;
            lyricAdapter.notifyDataSetChanged();
            if (idx >= 0 && showingLyrics) {
                lyricListView.setSelection(Math.max(0, idx - 2));
            }
        }
    }

    // ---------- 播放状态同步 ----------

    public void onTrackChanged(int index) {
        Song cur = service != null ? service.getCurrentSong() : null;
        if (cur != null) {
            loadLyrics(cur);
        }
        if (songAdapter != null) {
            songAdapter.notifyDataSetChanged();
        }
        syncUi();
    }

    public void onStateChanged() {
        syncUi();
    }

    public void onError(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private void syncUi() {
        if (nowTitleView == null) {
            return;
        }
        Song cur = service != null ? service.getCurrentSong() : null;
        if (cur != null) {
            nowTitleView.setText(cur.title);
            nowArtistView.setText(cur.displayArtist());
        } else {
            nowTitleView.setText("未选择歌曲");
            nowArtistView.setText(songs.size() > 0
                    ? "点歌单里的歌曲开始播放" : "内存卡里没找到歌曲");
        }
        boolean playing = service != null && service.isPlaying();
        playButton.setText(playing ? "暂停" : "播放");
        updateModeButton();
        updateProgress();
    }

    private void updateProgress() {
        if (service == null || seekBar == null) {
            return;
        }
        int duration = service.getDuration();
        int position = service.getPosition();
        totalTimeView.setText(formatTime(duration));
        if (!draggingSeek) {
            curTimeView.setText(formatTime(position));
            if (duration > 0) {
                seekBar.setProgress((int) ((long) position * 1000 / duration));
            } else {
                seekBar.setProgress(0);
            }
        }
        if (service.isPlaying()) {
            updateLyricHighlight(position, false);
            tickCount++;
            if (tickCount % 10 == 0) {
                service.saveState(); // 每 5 秒记住一次进度
            }
        }
        // 播放/暂停按钮状态可能被音频焦点等外部事件改变，保持同步
        boolean playing = service.isPlaying();
        String expected = playing ? "暂停" : "播放";
        if (!expected.equals(playButton.getText().toString())) {
            playButton.setText(expected);
        }
    }

    private String formatTime(int ms) {
        if (ms < 0) ms = 0;
        int totalSec = ms / 1000;
        int h = totalSec / 3600;
        int m = (totalSec % 3600) / 60;
        int s = totalSec % 60;
        if (h > 0) {
            return h + ":" + pad2(m) + ":" + pad2(s);
        }
        return m + ":" + pad2(s);
    }

    private String pad2(int v) {
        return v < 10 ? "0" + v : String.valueOf(v);
    }
}
