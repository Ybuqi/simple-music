package com.kenji.simplemusic;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.MediaMetadataRetriever;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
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

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 「简听」主界面（P0 骨架改造，按原型）：
 * 底部三页签（歌曲 / 歌单 / 我的）+ 常驻迷你播放条 + 全屏正在播放页（封面 ⇄ 歌词）。
 * 纯代码构建 UI，零第三方依赖，只用 API 10 及以下的方法，适配小屏老手机。
 */
public class MainActivity extends Activity implements MusicService.Listener {

    private static final int COLOR_BG = 0xFF121212;
    private static final int COLOR_SURFACE = 0xFF1E1E1E;
    private static final int COLOR_PRESSED = 0xFF2A2A2A;
    private static final int COLOR_DIVIDER = 0xFF2E2E2E;
    private static final int COLOR_TEXT = 0xFFFFFFFF;
    private static final int COLOR_SUB = 0xFFB3B3B3;
    private static final int COLOR_FAINT = 0xFF757575;
    private static final int COLOR_ACCENT = 0xFFFFB300;
    private static final int[] COVER_COLORS = {
            0xFF5D4037, 0xFF455A64, 0xFF33691E, 0xFF4A148C,
            0xFF880E4F, 0xFF01579B, 0xFFBF360C, 0xFF006064
    };
    private static final int MAX_SONGS = 5000;
    private static final int MAX_DEPTH = 10;

    private static final int TAB_SONGS = 0;
    private static final int TAB_PLAYLISTS = 1;
    private static final int TAB_MINE = 2;

    private MusicService service;
    private boolean bound = false;

    private List<Song> songs = new ArrayList<Song>();
    /** 当前列表实际展示的歌曲（全部/搜索结果/歌单详情）。 */
    private List<Song> displaySongs = new ArrayList<Song>();
    private String query = "";
    private boolean scanning = false;
    /** 上次扫描时间（毫秒），0 表示还没扫过。 */
    private long lastScanAt = 0;
    private int currentTab = TAB_SONGS;
    private boolean nowPlayingOpen = false;
    private boolean showingLyrics = false;
    private boolean searchOpen = false;

    private List<PlaylistStore.Playlist> playlists =
            new ArrayList<PlaylistStore.Playlist>();
    private PlaylistStore.Playlist openPlaylist = null;
    private boolean openPlaylistVirtual = false;
    private List<String> favorites = new ArrayList<String>();
    private List<String> recent = new ArrayList<String>();

    private List<LrcParser.Line> lyricLines = new ArrayList<LrcParser.Line>();
    private int currentLyricIndex = -1;
    private String lyricSongPath = null;

    // 页面与控件
    private LinearLayout songsPage;
    private LinearLayout playlistsPage;
    private LinearLayout detailPage;
    private View minePage;
    private LinearLayout nowPlayingPage;
    private LinearLayout fullLyricsPage;
    private ListView fullLyricListView;
    private LyricAdapter fullLyricAdapter;
    private TextView fullLyricTitleView;
    private PlayPauseView fullPlayView;
    private boolean fullLyricsOpen = false;
    private TextView songCountView;
    private LinearLayout searchBar;
    private EditText searchView;
    private ListView songListView;
    private ListView detailListView;
    private ListView playlistListView;
    private TextView playlistEmptyView;
    private TextView detailCoverView;
    private TextView detailNameView;
    private TextView detailCountView;
    private TextView mineRecentSub;
    private TextView mineFavSub;
    private TextView mineScanSub;
    private Button[] tabButtons = new Button[3];

    // 迷你播放条
    private TextView miniCoverView;
    private TextView miniTitleView;
    private TextView miniArtistView;
    private PlayPauseView miniPlayView;
    private View miniProgressFill;
    private FrameLayout miniProgressTrack;

    // 正在播放页
    private TextView npFromView;
    private TextView bigCoverView;
    private FrameLayout lyricsFrame;
    private ListView lyricListView;
    private TextView lyricEmptyView;
    private TextView npTitleView;
    private TextView npArtistView;
    private Button likeButton;
    private SeekBar seekBar;
    private TextView curTimeView;
    private TextView totalTimeView;
    private PlayPauseView npPlayView;
    private Button modeButton;

    private SongAdapter songAdapter;
    private PlaylistAdapter playlistAdapter;
    private LyricAdapter lyricAdapter;
    private boolean draggingSeek = false;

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
                songs = service.getPlaylist();
                rebuildDisplay();
                Song cur = service.getCurrentSong();
                if (cur != null) {
                    loadLyrics(cur);
                }
                syncUi();
                loadScanTimeOnly();
            } else {
                loadCacheOrScan();
            }
        }

        public void onServiceDisconnected(ComponentName name) {
            bound = false;
            service = null;
        }
    };

    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        playlists = PlaylistStore.load(this);
        favorites = loadPathList("favorites");
        recent = loadPathList("recent");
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
        // 分享服务不随界面销毁关闭，避免切到浏览器就被停掉；手动点关闭才停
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

    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (fullLyricsOpen) {
                closeFullLyrics();
                return true;
            }
            if (nowPlayingOpen) {
                closeNowPlaying();
                return true;
            }
            if (searchOpen) {
                toggleSearch(false);
                return true;
            }
            if (openPlaylist != null) {
                closePlaylist();
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    // ---------- 通用小工具 ----------

    private int dp(int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    private TextView makeText(String text, float sizeSp, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        t.setTextColor(color);
        return t;
    }

    private LinearLayout.LayoutParams weightParams(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private StateListDrawable buttonBackground(int normal, int pressed, int radiusDp) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, rounded(pressed, radiusDp));
        s.addState(new int[]{}, rounded(normal, radiusDp));
        return s;
    }

    private Button makeButton(String text, float sizeSp) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        b.setTextColor(COLOR_TEXT);
        b.setBackgroundDrawable(buttonBackground(COLOR_PRESSED, 0xFF3D3D3D, 8));
        b.setPadding(dp(8), dp(9), dp(8), dp(9));
        return b;
    }

    private Button makeIconButton(String text, float sizeSp) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        b.setTextColor(0xFFDDDDDD);
        b.setBackgroundDrawable(buttonBackground(Color.TRANSPARENT, COLOR_PRESSED, 20));
        b.setPadding(dp(6), dp(6), dp(6), dp(6));
        return b;
    }

    private int coverColor(Song song) {
        String key = song.artist.length() > 0 ? song.artist : song.title;
        int hash = 0;
        for (int i = 0; i < key.length(); i++) {
            hash = hash * 31 + key.charAt(i);
        }
        return COVER_COLORS[Math.abs(hash) % COVER_COLORS.length];
    }

    private String coverLetter(Song song) {
        String key = song.artist.length() > 0 ? song.artist : song.title;
        return key.length() > 0 ? key.substring(0, 1) : "♪";
    }

    private TextView makeCover(int sizeDp, float textSp) {
        TextView t = new TextView(this);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(Color.WHITE);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp);
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return t;
    }

    private void styleCover(TextView cover, Song song, int radiusDp) {
        if (song == null) {
            cover.setText("♪");
            cover.setBackgroundDrawable(rounded(0xFF37474F, radiusDp));
        } else {
            cover.setText(coverLetter(song));
            cover.setBackgroundDrawable(rounded(coverColor(song), radiusDp));
        }
    }

    private String formatTime(int ms) {
        if (ms < 0) ms = 0;
        int sec = ms / 1000;
        int min = sec / 60;
        sec = sec % 60;
        return min + ":" + (sec < 10 ? "0" : "") + sec;
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null && searchView != null) {
            imm.hideSoftInputFromWindow(searchView.getWindowToken(), 0);
            searchView.clearFocus();
        }
    }

    // ---------- UI 构建 ----------

    private LinearLayout pageLayout() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(COLOR_BG);
        page.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        return page;
    }

    private LinearLayout appBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(14), dp(6), dp(8), dp(6));
        return bar;
    }

    private ListView makeList() {
        ListView list = new ListView(this);
        list.setBackgroundColor(COLOR_BG);
        list.setCacheColorHint(Color.TRANSPARENT);
        list.setDivider(new ColorDrawable(0xFF232323));
        list.setDividerHeight(1);
        return list;
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(COLOR_BG);
        root.setFocusable(true);
        root.setFocusableInTouchMode(true);

        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);
        main.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout content = new FrameLayout(this);
        songsPage = buildSongsPage();
        playlistsPage = buildPlaylistsPage();
        detailPage = buildDetailPage();
        minePage = buildMinePage();
        content.addView(songsPage);
        content.addView(playlistsPage);
        content.addView(detailPage);
        content.addView(minePage);
        main.addView(content, weightParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        main.addView(buildMiniBar());
        main.addView(buildTabBar());
        root.addView(main);

        nowPlayingPage = buildNowPlayingPage();
        nowPlayingPage.setVisibility(View.GONE);
        root.addView(nowPlayingPage);

        fullLyricsPage = buildFullLyricsPage();
        fullLyricsPage.setVisibility(View.GONE);
        root.addView(fullLyricsPage);

        setContentView(root);
        root.requestFocus();
        showTab(TAB_SONGS);
        syncUi();
    }

    private LinearLayout buildSongsPage() {
        LinearLayout page = pageLayout();
        LinearLayout bar = appBar();
        TextView logo = makeText("简听", 21, COLOR_ACCENT);
        logo.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(logo);
        songCountView = makeText("正在准备…", 12, COLOR_FAINT);
        songCountView.setPadding(dp(10), 0, 0, 0);
        bar.addView(songCountView, weightParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button scanButton = makeIconButton("扫描", 15);
        scanButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showScanDialog(); }
        });
        bar.addView(scanButton);
        Button searchButton = makeIconButton("搜索", 15);
        searchButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { toggleSearch(!searchOpen); }
        });
        bar.addView(searchButton);
        page.addView(bar);

        searchBar = new LinearLayout(this);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setPadding(dp(12), 0, dp(12), dp(10));
        searchView = new EditText(this);
        searchView.setHint("搜索歌名或歌手");
        searchView.setSingleLine(true);
        searchView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        searchView.setTextColor(COLOR_TEXT);
        searchView.setHintTextColor(COLOR_FAINT);
        searchView.setBackgroundDrawable(rounded(0xFF222222, 10));
        searchView.setPadding(dp(14), dp(11), dp(14), dp(11));
        searchView.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) {
                query = s.toString().trim().toLowerCase();
                rebuildDisplay();
            }
        });
        searchBar.addView(searchView, matchWrap());
        searchBar.setVisibility(View.GONE);
        page.addView(searchBar);

        songListView = makeList();
        songAdapter = new SongAdapter();
        songListView.setAdapter(songAdapter);
        attachSongListListeners(songListView);
        page.addView(songListView, weightParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        return page;
    }

    private void toggleSearch(boolean open) {
        searchOpen = open;
        searchBar.setVisibility(open ? View.VISIBLE : View.GONE);
        if (open) {
            searchView.requestFocus();
            InputMethodManager imm =
                    (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(searchView, InputMethodManager.SHOW_IMPLICIT);
            }
        } else {
            searchView.setText("");
            query = "";
            hideKeyboard();
            rebuildDisplay();
        }
    }

    private LinearLayout buildPlaylistsPage() {
        LinearLayout page = pageLayout();
        LinearLayout bar = appBar();
        TextView title = makeText("歌单", 21, COLOR_ACCENT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(title);
        page.addView(bar);

        Button newButton = new Button(this);
        newButton.setText("＋ 新建歌单");
        newButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        newButton.setTextColor(COLOR_ACCENT);
        GradientDrawable border = new GradientDrawable();
        border.setColor(COLOR_SURFACE);
        border.setCornerRadius(dp(12));
        border.setStroke(dp(1), 0xFF444444);
        newButton.setBackgroundDrawable(border);
        newButton.setPadding(dp(8), dp(12), dp(8), dp(12));
        newButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showCreatePlaylistDialog(null); }
        });
        LinearLayout.LayoutParams newParams = matchWrap();
        newParams.setMargins(dp(14), dp(6), dp(14), dp(12));
        page.addView(newButton, newParams);

        FrameLayout frame = new FrameLayout(this);
        playlistListView = makeList();
        playlistAdapter = new PlaylistAdapter();
        playlistListView.setAdapter(playlistAdapter);
        playlistListView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int pos, long id) {
                if (pos >= 0 && pos < playlists.size()) {
                    openPlaylist(playlists.get(pos), false);
                }
            }
        });
        playlistListView.setOnItemLongClickListener(
                new AdapterView.OnItemLongClickListener() {
                    public boolean onItemLongClick(AdapterView<?> parent, View view,
                                                   int pos, long id) {
                        if (pos < 0 || pos >= playlists.size()) return false;
                        showPlaylistMenu(playlists.get(pos));
                        return true;
                    }
                });
        frame.addView(playlistListView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        playlistEmptyView = makeText("还没有歌单\n点上面「新建歌单」，或长按歌曲添加到歌单",
                15, COLOR_FAINT);
        playlistEmptyView.setGravity(Gravity.CENTER);
        frame.addView(playlistEmptyView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        page.addView(frame, weightParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        return page;
    }

    private LinearLayout buildDetailPage() {
        LinearLayout page = pageLayout();
        LinearLayout bar = appBar();
        bar.setPadding(dp(6), dp(6), dp(8), dp(6));
        Button back = makeIconButton("返回", 15);
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { closePlaylist(); }
        });
        bar.addView(back);
        TextView title = makeText("歌单", 16, COLOR_TEXT);
        bar.addView(title, weightParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button more = makeIconButton("···", 18);
        more.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (openPlaylist != null && !openPlaylistVirtual) {
                    showPlaylistMenu(openPlaylist);
                } else {
                    toast("系统歌单不能重命名或删除");
                }
            }
        });
        bar.addView(more);
        page.addView(bar);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(16), dp(10), dp(16), dp(14));
        head.setBackgroundDrawable(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF263238, COLOR_BG}));
        detailCoverView = makeCover(74, 30);
        detailCoverView.setText("♪");
        head.addView(detailCoverView);
        LinearLayout headText = new LinearLayout(this);
        headText.setOrientation(LinearLayout.VERTICAL);
        headText.setPadding(dp(14), 0, 0, 0);
        detailNameView = makeText("", 20, COLOR_TEXT);
        detailNameView.setTypeface(Typeface.DEFAULT_BOLD);
        detailNameView.setSingleLine(true);
        headText.addView(detailNameView);
        detailCountView = makeText("", 12, COLOR_SUB);
        detailCountView.setPadding(0, dp(5), 0, 0);
        headText.addView(detailCountView);
        head.addView(headText, weightParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        page.addView(head);

        Button playAll = new Button(this);
        playAll.setText("播放全部");
        playAll.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        playAll.setTypeface(Typeface.DEFAULT_BOLD);
        playAll.setTextColor(COLOR_BG);
        playAll.setBackgroundDrawable(buttonBackground(COLOR_ACCENT, 0xFFFF8F00, 22));
        playAll.setPadding(dp(8), dp(11), dp(8), dp(11));
        playAll.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { playDisplayAt(0); }
        });
        LinearLayout.LayoutParams playAllParams = matchWrap();
        playAllParams.setMargins(dp(14), dp(4), dp(14), dp(10));
        page.addView(playAll, playAllParams);

        detailListView = makeList();
        detailListView.setAdapter(songAdapter);
        attachSongListListeners(detailListView);
        page.addView(detailListView, weightParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        return page;
    }

    private View buildMinePage() {
        LinearLayout page = pageLayout();
        page.setLayoutParams(new android.widget.ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(dp(16), dp(20), dp(16), dp(12));
        TextView title = makeText("我的", 22, COLOR_TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title);
        TextView sub = makeText("本地音乐 · 内存卡", 13, COLOR_FAINT);
        sub.setPadding(0, dp(6), 0, 0);
        head.addView(sub);
        page.addView(head);

        mineRecentSub = addMenuRow(page, "★", "最近播放", "听过的歌都在这里",
                new View.OnClickListener() {
                    public void onClick(View v) { openVirtualPlaylist("最近播放", recent); }
                });
        mineFavSub = addMenuRow(page, "♡", "我喜欢", "点 ♡ 收藏的歌曲",
                new View.OnClickListener() {
                    public void onClick(View v) { openVirtualPlaylist("我喜欢", favorites); }
                });
        mineScanSub = addMenuRow(page, "●", "扫描歌曲",
                "全量扫描，或选择文件夹扫描",
                new View.OnClickListener() {
                    public void onClick(View v) { showScanDialog(); }
                });
        addMenuRow(page, "▲", "局域网更新", "当前版本 v0.19 · 连电脑或手机检查新版",
                new View.OnClickListener() {
                    public void onClick(View v) {
                        new LanUpdater(MainActivity.this).showDialog();
                    }
                });
        addMenuRow(page, "♥", "关于简听", "版本 v0.19 · 为老手机做的本地播放器",
                new View.OnClickListener() {
                    public void onClick(View v) {
                        toast("简听 v0.19 · Android 2.3.5 本地音乐播放器");
                    }
                });
        android.widget.ScrollView scroll =
                new android.widget.ScrollView(this);
        scroll.setBackgroundColor(COLOR_BG);
        scroll.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        scroll.addView(page);
        return scroll;
    }

    /** 返回副标题 TextView，方便刷新计数。 */
    private TextView addMenuRow(LinearLayout page, String icon, String title,
                                String sub, View.OnClickListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(14), dp(16), dp(14));
        row.setBackgroundDrawable(buttonBackground(Color.TRANSPARENT, COLOR_PRESSED, 0));
        row.setOnClickListener(listener);
        TextView iconView = makeText(icon, 19, COLOR_SUB);
        iconView.setGravity(Gravity.CENTER);
        iconView.setLayoutParams(new LinearLayout.LayoutParams(dp(30),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(iconView);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(12), 0, 0, 0);
        texts.addView(makeText(title, 16, 0xFFEEEEEE));
        TextView subView = makeText(sub, 12, COLOR_FAINT);
        subView.setPadding(0, dp(3), 0, 0);
        texts.addView(subView);
        row.addView(texts, weightParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row.addView(makeText("›", 18, 0xFF666666));
        page.addView(row);
        View divider = new View(this);
        divider.setBackgroundColor(0xFF232323);
        divider.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        page.addView(divider);
        return subView;
    }

    private LinearLayout buildMiniBar() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(COLOR_SURFACE);

        miniProgressTrack = new FrameLayout(this);
        miniProgressTrack.setBackgroundColor(COLOR_DIVIDER);
        miniProgressTrack.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(2)));
        miniProgressFill = new View(this);
        miniProgressFill.setBackgroundColor(COLOR_ACCENT);
        miniProgressFill.setLayoutParams(new FrameLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT));
        miniProgressTrack.addView(miniProgressFill);
        wrap.addView(miniProgressTrack);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(8), dp(12), dp(8));
        bar.setBackgroundDrawable(buttonBackground(COLOR_SURFACE, COLOR_PRESSED, 0));
        bar.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openNowPlaying(); }
        });
        miniCoverView = makeCover(42, 17);
        bar.addView(miniCoverView);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(11), 0, dp(8), 0);
        miniTitleView = makeText("未选择歌曲", 15, COLOR_TEXT);
        miniTitleView.setSingleLine(true);
        texts.addView(miniTitleView);
        miniArtistView = makeText("点歌曲开始播放", 12, COLOR_SUB);
        miniArtistView.setSingleLine(true);
        miniArtistView.setPadding(0, dp(2), 0, 0);
        texts.addView(miniArtistView);
        bar.addView(texts, weightParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        miniPlayView = new PlayPauseView(this, dp(42), true);
        miniPlayView.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { togglePlay(); }
        });
        bar.addView(miniPlayView);
        wrap.addView(bar);
        return wrap;
    }

    private LinearLayout buildTabBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(0xFF181818);
        String[] icons = {"♪", "★", "●"};
        String[] labels = {"歌曲", "歌单", "我的"};
        for (int i = 0; i < 3; i++) {
            final int tab = i;
            Button b = new Button(this);
            b.setText(icons[i] + "\n" + labels[i]);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            b.setBackgroundDrawable(buttonBackground(Color.TRANSPARENT, COLOR_PRESSED, 0));
            b.setPadding(0, dp(7), 0, dp(7));
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { showTab(tab); }
            });
            tabButtons[i] = b;
            bar.addView(b, weightParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        return bar;
    }

    /** 全屏歌词页：大字号歌词占满屏幕，底部保留播放控制。 */
    private LinearLayout buildFullLyricsPage() {
        LinearLayout page = pageLayout();

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(6), dp(6), dp(8), dp(2));
        Button back = makeIconButton("返回", 15);
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { closeFullLyrics(); }
        });
        top.addView(back);
        fullLyricTitleView = makeText("", 16, COLOR_TEXT);
        fullLyricTitleView.setGravity(Gravity.CENTER);
        fullLyricTitleView.setSingleLine(true);
        top.addView(fullLyricTitleView, weightParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button spacerBtn = makeIconButton("返回", 15);
        spacerBtn.setVisibility(View.INVISIBLE);
        top.addView(spacerBtn);
        page.addView(top);

        fullLyricListView = makeList();
        fullLyricListView.setDivider(null);
        fullLyricAdapter = new LyricAdapter(true);
        fullLyricListView.setAdapter(fullLyricAdapter);
        page.addView(fullLyricListView, weightParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        controls.setPadding(dp(10), dp(8), dp(10), dp(20));
        SkipView prev = new SkipView(this, dp(48), false);
        prev.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (service != null) service.previous();
            }
        });
        controls.addView(prev);
        fullPlayView = new PlayPauseView(this, dp(58), true);
        fullPlayView.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { togglePlay(); }
        });
        LinearLayout.LayoutParams playParams =
                new LinearLayout.LayoutParams(dp(58), dp(58));
        playParams.setMargins(dp(18), 0, dp(18), 0);
        controls.addView(fullPlayView, playParams);
        SkipView next = new SkipView(this, dp(48), true);
        next.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (service != null) service.next(false);
            }
        });
        controls.addView(next);
        page.addView(controls);
        return page;
    }

    private void openFullLyrics() {
        fullLyricsOpen = true;
        Song cur = service != null ? service.getCurrentSong() : null;
        fullLyricTitleView.setText(cur != null
                ? cur.title + " · " + cur.displayArtist() : "歌词");
        fullLyricsPage.setVisibility(View.VISIBLE);
        fullLyricAdapter.notifyDataSetChanged();
        if (currentLyricIndex >= 0) {
            fullLyricListView.setSelection(
                    Math.max(0, currentLyricIndex - 3));
        }
        syncUi();
    }

    private void closeFullLyrics() {
        fullLyricsOpen = false;
        fullLyricsPage.setVisibility(View.GONE);
    }

    private LinearLayout buildNowPlayingPage() {
        LinearLayout page = pageLayout();

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(6), dp(6), dp(8), dp(2));
        Button down = makeIconButton("收起", 15);
        down.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { closeNowPlaying(); }
        });
        top.addView(down);
        LinearLayout from = new LinearLayout(this);
        from.setOrientation(LinearLayout.VERTICAL);
        from.setGravity(Gravity.CENTER);
        TextView fromLabel = makeText("正在播放", 11, COLOR_FAINT);
        fromLabel.setGravity(Gravity.CENTER);
        from.addView(fromLabel);
        npFromView = makeText("全部歌曲", 13, 0xFFDDDDDD);
        npFromView.setGravity(Gravity.CENTER);
        npFromView.setSingleLine(true);
        from.addView(npFromView);
        top.addView(from, weightParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button more = makeIconButton("···", 18);
        more.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Song cur = service != null ? service.getCurrentSong() : null;
                if (cur != null) {
                    showSongMenu(cur);
                }
            }
        });
        top.addView(more);
        page.addView(top);

        // 封面 / 歌词区
        FrameLayout body = new FrameLayout(this);
        LinearLayout coverWrap = new LinearLayout(this);
        coverWrap.setOrientation(LinearLayout.VERTICAL);
        coverWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        coverWrap.setPadding(dp(28), dp(10), dp(28), 0);
        bigCoverView = new TextView(this);
        bigCoverView.setGravity(Gravity.CENTER);
        bigCoverView.setTextColor(Color.WHITE);
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int coverSize = Math.min(dp(224),
                Math.min((int) (screenW * 0.62), (int) (screenH * 0.32)));
        bigCoverView.setLayoutParams(
                new LinearLayout.LayoutParams(coverSize, coverSize));
        bigCoverView.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { setShowingLyrics(true); }
        });
        coverWrap.addView(bigCoverView);
        body.addView(coverWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        lyricsFrame = new FrameLayout(this);
        lyricListView = makeList();
        lyricListView.setDivider(null);
        lyricAdapter = new LyricAdapter();
        lyricListView.setAdapter(lyricAdapter);
        lyricListView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int pos, long id) {
                openFullLyrics();
            }
        });
        lyricsFrame.addView(lyricListView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        lyricEmptyView = makeText("暂无歌词\n（把同名 .lrc 放到歌曲同一文件夹）\n点这里全屏查看",
                15, COLOR_FAINT);
        lyricEmptyView.setGravity(Gravity.CENTER);
        lyricEmptyView.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openFullLyrics(); }
        });
        lyricsFrame.addView(lyricEmptyView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        lyricsFrame.setVisibility(View.GONE);
        body.addView(lyricsFrame, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        page.addView(body, weightParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        npTitleView = makeText("未选择歌曲", 21, COLOR_TEXT);
        npTitleView.setTypeface(Typeface.DEFAULT_BOLD);
        npTitleView.setGravity(Gravity.CENTER);
        npTitleView.setSingleLine(true);
        npTitleView.setPadding(dp(24), dp(14), dp(24), 0);
        page.addView(npTitleView);
        npArtistView = makeText("", 14, COLOR_SUB);
        npArtistView.setGravity(Gravity.CENTER);
        npArtistView.setSingleLine(true);
        npArtistView.setPadding(dp(24), dp(5), dp(24), 0);
        page.addView(npArtistView);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        actions.setPadding(0, dp(10), 0, 0);
        likeButton = makeIconButton("♡", 22);
        likeButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { toggleFavorite(); }
        });
        actions.addView(likeButton);
        Button addButton = makeIconButton("＋", 22);
        addButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Song cur = service != null ? service.getCurrentSong() : null;
                if (cur != null) {
                    showAddToPlaylistDialog(cur);
                }
            }
        });
        actions.addView(addButton);
        Button queueButton = makeIconButton("★", 20);
        queueButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showQueueDialog(); }
        });
        actions.addView(queueButton);
        Button fullButton = makeIconButton("全屏歌词", 14);
        fullButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openFullLyrics(); }
        });
        actions.addView(fullButton);
        page.addView(actions);

        LinearLayout seekWrap = new LinearLayout(this);
        seekWrap.setOrientation(LinearLayout.VERTICAL);
        seekWrap.setPadding(dp(26), dp(12), dp(26), 0);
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
                    int ms = (int) ((long) sb.getProgress()
                            * service.getDuration() / 1000);
                    service.seekTo(ms);
                    updateLyricHighlight(ms, true);
                }
            }
        });
        seekWrap.addView(seekBar, matchWrap());
        LinearLayout times = new LinearLayout(this);
        times.setOrientation(LinearLayout.HORIZONTAL);
        curTimeView = makeText("0:00", 12, COLOR_FAINT);
        times.addView(curTimeView, weightParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        totalTimeView = makeText("0:00", 12, COLOR_FAINT);
        times.addView(totalTimeView);
        seekWrap.addView(times);
        page.addView(seekWrap);

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setPadding(dp(10), dp(8), dp(10), dp(24));
        modeButton = makeButton("顺序", 13);
        modeButton.setBackgroundDrawable(
                buttonBackground(Color.TRANSPARENT, COLOR_PRESSED, 18));
        modeButton.setTextColor(COLOR_SUB);
        modeButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (service == null) return;
                int nextMode = (service.getMode() + 1) % 3;
                service.setMode(nextMode);
                updateModeButton();
                toast("播放模式：" + modeName(nextMode));
            }
        });
        controls.addView(modeButton, weightParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        SkipView prev = new SkipView(this, dp(52), false);
        prev.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (service != null) service.previous();
            }
        });
        controls.addView(prev);
        npPlayView = new PlayPauseView(this, dp(66), true);
        npPlayView.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { togglePlay(); }
        });
        LinearLayout.LayoutParams playParams =
                new LinearLayout.LayoutParams(dp(66), dp(66));
        playParams.setMargins(dp(14), 0, dp(14), 0);
        controls.addView(npPlayView, playParams);
        SkipView next = new SkipView(this, dp(52), true);
        next.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (service != null) service.next(false);
            }
        });
        controls.addView(next);
        Button timer = makeButton("定时", 13);
        timer.setBackgroundDrawable(
                buttonBackground(Color.TRANSPARENT, COLOR_PRESSED, 18));
        timer.setTextColor(COLOR_SUB);
        timer.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { toast("睡眠定时下个版本加上"); }
        });
        controls.addView(timer, weightParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        page.addView(controls);
        return page;
    }

    // ---------- 导航 ----------

    private void showTab(int tab) {
        if (tab == TAB_SONGS && openPlaylist != null) {
            openPlaylist = null;
            rebuildDisplay();
        }
        currentTab = tab;
        boolean inDetail = openPlaylist != null;
        songsPage.setVisibility(tab == TAB_SONGS && !inDetail
                ? View.VISIBLE : View.GONE);
        playlistsPage.setVisibility(tab == TAB_PLAYLISTS && !inDetail
                ? View.VISIBLE : View.GONE);
        detailPage.setVisibility(inDetail ? View.VISIBLE : View.GONE);
        minePage.setVisibility(tab == TAB_MINE && !inDetail
                ? View.VISIBLE : View.GONE);
        for (int i = 0; i < 3; i++) {
            tabButtons[i].setTextColor(i == tab ? COLOR_ACCENT : 0xFF999999);
        }
        if (tab == TAB_PLAYLISTS && !inDetail) {
            refreshPlaylistList();
        }
        if (tab == TAB_MINE) {
            refreshMineCounts();
        }
    }

    private void openNowPlaying() {
        if (service == null || service.getCurrentSong() == null) {
            toast("先点一首歌开始播放");
            return;
        }
        nowPlayingOpen = true;
        nowPlayingPage.setVisibility(View.VISIBLE);
        syncUi();
        if (showingLyrics && currentLyricIndex >= 0) {
            lyricListView.setSelection(Math.max(0, currentLyricIndex - 2));
        }
    }

    private void closeNowPlaying() {
        nowPlayingOpen = false;
        nowPlayingPage.setVisibility(View.GONE);
    }

    private void setShowingLyrics(boolean show) {
        showingLyrics = show;
        lyricsFrame.setVisibility(show ? View.VISIBLE : View.GONE);
        bigCoverView.setVisibility(show ? View.GONE : View.VISIBLE);
        if (show && currentLyricIndex >= 0) {
            lyricListView.setSelection(Math.max(0, currentLyricIndex - 2));
        }
    }

    private void togglePlay() {
        if (service == null) return;
        if (service.getCurrentSong() == null && displaySongs.size() > 0) {
            playDisplayAt(0);
        } else {
            service.togglePlayPause();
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
            modeButton.setTextColor(service.getMode() == MusicService.MODE_SEQUENCE
                    ? COLOR_SUB : COLOR_ACCENT);
        }
    }

    // ---------- 扫描与元数据 ----------

    /** 打开应用：有缓存直接用缓存（不再扫描），没缓存才首次全量扫描。 */
    private void loadCacheOrScan() {
        songCountView.setText("正在读取歌曲列表…");
        Thread thread = new Thread(new Runnable() {
            public void run() {
                final SongCache.Cached cached = SongCache.load(MainActivity.this);
                handler.post(new Runnable() {
                    public void run() {
                        if (cached == null) {
                            // 首次进入（或缓存损坏）：全量扫描后写缓存
                            scanFull();
                            return;
                        }
                        songs = cached.songs;
                        lastScanAt = cached.scannedAt;
                        if (service != null && !service.isPlaying()) {
                            service.setPlaylist(songs);
                        }
                        rebuildDisplay();
                        refreshPlaylistList();
                        updateScanSub();
                        if (songs.size() == 0) {
                            songCountView.setText("还没有歌曲，点「扫描」添加");
                        } else {
                            songCountView.setText("共 " + songs.size() + " 首");
                        }
                        restoreLastSong();
                        syncUi();
                        extractMetadataAsync();
                    }
                });
            }
        });
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    /** 服务里已有播放列表时，只补读上次扫描时间给「我的」页副标题。 */
    private void loadScanTimeOnly() {
        Thread thread = new Thread(new Runnable() {
            public void run() {
                final SongCache.Cached cached =
                        SongCache.load(MainActivity.this);
                if (cached == null) {
                    return;
                }
                handler.post(new Runnable() {
                    public void run() {
                        lastScanAt = cached.scannedAt;
                        updateScanSub();
                    }
                });
            }
        });
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    /** 扫描入口（歌曲页和「我的」页共用）：全量扫描 / 选择文件夹扫描。 */
    private void showScanDialog() {
        if (scanning) {
            toast("正在扫描，稍等一下");
            return;
        }
        String[] items = {"全量扫描", "选择文件夹扫描"};
        new AlertDialog.Builder(this)
                .setTitle("扫描歌曲")
                .setItems(items, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            scanFull();
                        } else {
                            showFolderPicker();
                        }
                    }
                })
                .show();
    }

    /** 选择要扫描的文件夹：从内存卡根目录逐级进入，扫当前文件夹（含子文件夹）。 */
    private void showFolderPicker() {
        final File root = Environment.getExternalStorageDirectory();
        if (root == null || !isStorageMounted()) {
            toast("没有检测到内存卡，请先插入内存卡");
            return;
        }
        final File[] current = new File[]{root};
        final List<File> subDirs = new ArrayList<File>();

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(16), dp(10), dp(16), 0);
        final TextView pathView = makeText("", 13, COLOR_ACCENT);
        layout.addView(pathView);
        final ListView listView = makeList();
        layout.addView(listView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(240)));

        final BaseAdapter adapter = new BaseAdapter() {
            public int getCount() {
                // 第一行是「上一级」（根目录时不显示）
                return subDirs.size()
                        + (current[0].equals(root) ? 0 : 1);
            }
            public Object getItem(int position) { return position; }
            public long getItemId(int position) { return position; }
            public View getView(int position, View convertView,
                                ViewGroup parent) {
                TextView row = convertView instanceof TextView
                        ? (TextView) convertView
                        : makeText("", 16, COLOR_TEXT);
                row.setPadding(dp(6), dp(12), dp(6), dp(12));
                if (!current[0].equals(root) && position == 0) {
                    row.setText("上一级");
                    row.setTextColor(COLOR_SUB);
                } else {
                    int idx = current[0].equals(root)
                            ? position : position - 1;
                    row.setText(subDirs.get(idx).getName() + "  ›");
                    row.setTextColor(COLOR_TEXT);
                }
                return row;
            }
        };
        listView.setAdapter(adapter);

        final Runnable refresh = new Runnable() {
            public void run() {
                subDirs.clear();
                File[] files = null;
                try {
                    files = current[0].listFiles();
                } catch (Exception e) {
                    files = null;
                }
                if (files != null) {
                    for (int i = 0; i < files.length; i++) {
                        File f = files[i];
                        String name = f.getName();
                        if (!f.isDirectory() || name.startsWith(".")) {
                            continue;
                        }
                        if (current[0].equals(root)
                                && "Android".equals(name)) {
                            continue;
                        }
                        subDirs.add(f);
                    }
                }
                Collections.sort(subDirs, new Comparator<File>() {
                    public int compare(File a, File b) {
                        return a.getName().compareToIgnoreCase(b.getName());
                    }
                });
                String path = current[0].getAbsolutePath();
                String rootPath = root.getAbsolutePath();
                pathView.setText("内存卡"
                        + (path.length() > rootPath.length()
                                ? path.substring(rootPath.length()) : ""));
                adapter.notifyDataSetChanged();
            }
        };
        listView.setOnItemClickListener(
                new AdapterView.OnItemClickListener() {
                    public void onItemClick(AdapterView<?> parent, View view,
                                            int position, long id) {
                        if (!current[0].equals(root) && position == 0) {
                            File parentDir = current[0].getParentFile();
                            if (parentDir != null) {
                                current[0] = parentDir;
                            }
                        } else {
                            int idx = current[0].equals(root)
                                    ? position : position - 1;
                            if (idx < 0 || idx >= subDirs.size()) {
                                return;
                            }
                            current[0] = subDirs.get(idx);
                        }
                        refresh.run();
                    }
                });
        refresh.run();

        new AlertDialog.Builder(this)
                .setTitle("选择文件夹")
                .setView(layout)
                .setPositiveButton("扫描此文件夹",
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface dialog,
                                                int which) {
                                scanFolder(current[0]);
                            }
                        })
                .setNegativeButton("取消", null)
                .show();
    }

    private boolean isStorageMounted() {
        String state = Environment.getExternalStorageState();
        return Environment.MEDIA_MOUNTED.equals(state)
                || Environment.MEDIA_MOUNTED_READ_ONLY.equals(state);
    }

    /** 全量扫描整张内存卡，刷新全部歌曲并更新缓存。 */
    private void scanFull() {
        File root = Environment.getExternalStorageDirectory();
        scanAsync(root, false);
    }

    /** 只扫描所选文件夹，合并更新：刷新该文件夹的歌，其他歌保留。 */
    private void scanFolder(File dir) {
        scanAsync(dir, true);
    }

    private void scanAsync(final File scanRoot, final boolean merge) {
        if (scanning) {
            return;
        }
        if (scanRoot == null || !isStorageMounted()) {
            songCountView.setText("内存卡未挂载");
            Toast.makeText(this, "没有检测到内存卡，请先插入内存卡",
                    Toast.LENGTH_LONG).show();
            return;
        }
        scanning = true;
        final String folderName = scanRoot.getName();
        songCountView.setText(merge
                ? "正在扫描「" + folderName + "」…"
                : "正在扫描内存卡…");
        final List<Song> previous = songs;
        Thread thread = new Thread(new Runnable() {
            public void run() {
                final List<Song> found = new ArrayList<Song>();
                File cardRoot = Environment.getExternalStorageDirectory();
                boolean isCardRoot = cardRoot != null
                        && scanRoot.getAbsolutePath().equals(
                                cardRoot.getAbsolutePath());
                scanDir(scanRoot, 0, found, isCardRoot);
                // 已有歌曲的时长/歌名/歌手按路径带过来，不用重新提取
                Map<String, Song> oldByPath = new HashMap<String, Song>();
                for (int i = 0; i < previous.size(); i++) {
                    oldByPath.put(previous.get(i).path, previous.get(i));
                }
                for (int i = 0; i < found.size(); i++) {
                    Song s = found.get(i);
                    Song old = oldByPath.get(s.path);
                    if (old != null && old.fileSize == s.fileSize) {
                        s.metaTried = old.metaTried;
                        if (s.durationMs == 0) {
                            s.durationMs = old.durationMs;
                        }
                        if (s.artist.length() == 0
                                && old.artist.length() > 0) {
                            s.title = old.title;
                            s.artist = old.artist;
                        }
                    }
                }
                final List<Song> result = new ArrayList<Song>();
                if (merge) {
                    // 合并更新：先保留所选文件夹之外的歌，再加入这次扫到的
                    String prefix = scanRoot.getAbsolutePath() + "/";
                    for (int i = 0; i < previous.size(); i++) {
                        Song s = previous.get(i);
                        if (!s.path.startsWith(prefix)) {
                            result.add(s);
                        }
                    }
                }
                result.addAll(found);
                dedupeSongs(result);
                Collections.sort(result, new Comparator<Song>() {
                    public int compare(Song a, Song b) {
                        return a.path.compareToIgnoreCase(b.path);
                    }
                });
                applyDurationCache(result);
                final long now = System.currentTimeMillis();
                SongCache.save(MainActivity.this, result, now);
                final int foundCount = found.size();
                handler.post(new Runnable() {
                    public void run() {
                        scanning = false;
                        songs = result;
                        lastScanAt = now;
                        if (service != null && !service.isPlaying()) {
                            service.setPlaylist(songs);
                        }
                        rebuildDisplay();
                        refreshPlaylistList();
                        updateScanSub();
                        if (songs.size() == 0) {
                            songCountView.setText("没找到歌曲");
                            Toast.makeText(MainActivity.this,
                                    merge
                                            ? "「" + folderName
                                                    + "」里没找到歌曲"
                                            : "没找到歌曲：请把 MP3 放到内存卡里，再点扫描",
                                    Toast.LENGTH_LONG).show();
                        } else {
                            songCountView.setText(query.length() > 0
                                    ? "找到 " + displaySongs.size() + " 首"
                                    : "共 " + songs.size() + " 首");
                            toast(merge
                                    ? "已更新「" + folderName + "」："
                                            + foundCount + " 首，共 "
                                            + songs.size() + " 首"
                                    : "扫描完成，共 " + songs.size() + " 首");
                        }
                        restoreLastSong();
                        syncUi();
                        extractMetadataAsync();
                    }
                });
            }
        });
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    /** 去重：同一首歌在多个文件夹各有一份时只显示一份（保留先出现的那份）。 */
    private void dedupeSongs(List<Song> list) {
        java.util.Set<String> seen = new java.util.HashSet<String>();
        java.util.Iterator<Song> it = list.iterator();
        while (it.hasNext()) {
            Song s = it.next();
            String key = s.title + "|" + s.artist + "|" + s.fileSize;
            if (!seen.add(key)) {
                it.remove();
            }
        }
    }

    /** 「我的」页扫描入口的副标题：共多少首 · 上次扫描日期。 */
    private void updateScanSub() {
        if (mineScanSub == null) {
            return;
        }
        if (lastScanAt > 0) {
            java.text.SimpleDateFormat fmt =
                    new java.text.SimpleDateFormat("M月d日 HH:mm");
            mineScanSub.setText("共 " + songs.size() + " 首 · 上次扫描 "
                    + fmt.format(new java.util.Date(lastScanAt)));
        } else {
            mineScanSub.setText("全量扫描，或选择文件夹扫描");
        }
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
                continue;
            }
            if (f.isDirectory()) {
                if (isRoot && "Android".equals(name)) {
                    continue;
                }
                scanDir(f, depth + 1, found, false);
            } else if (isAudioFile(name)) {
                found.add(new Song(f));
                if (found.size() % 200 == 0) {
                    final int count = found.size();
                    handler.post(new Runnable() {
                        public void run() {
                            songCountView.setText("正在扫描…已找到 " + count + " 首");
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

    private void applyDurationCache(List<Song> list) {
        SharedPreferences prefs = getSharedPreferences("simplemusic", MODE_PRIVATE);
        String json = prefs.getString("durations", null);
        if (json == null) {
            return;
        }
        try {
            JSONObject obj = new JSONObject(json);
            for (int i = 0; i < list.size(); i++) {
                Song s = list.get(i);
                int cached = obj.optInt(s.path, 0);
                if (s.durationMs == 0 && cached > 0) {
                    s.durationMs = cached;
                }
            }
        } catch (Exception e) {
            // 缓存损坏忽略
        }
    }

    /** 后台提取时长和 ID3 歌名/歌手（修正文件名解析），结果缓存到 SharedPreferences。 */
    /** 粗判 ID3 文本是否乱码（含替换符或大量生僻字）。 */
    private boolean looksGarbled(String text) {
        int rare = 0;
        int cjk = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\uFFFD') return true;
            if (c >= 0x4E00 && c <= 0x9FFF) {
                cjk++;
                if (c >= 0x8000) rare++;
            }
        }
        return cjk >= 2 && rare * 2 >= cjk;
    }

    private void extractMetadataAsync() {
        final List<Song> snapshot = new ArrayList<Song>(songs);
        Thread thread = new Thread(new Runnable() {
            public void run() {
                Map<String, Integer> durations = new HashMap<String, Integer>();
                int extracted = 0;
                for (int i = 0; i < snapshot.size() && extracted < 300; i++) {
                    Song s = snapshot.get(i);
                    if (s.metaTried
                            || (s.durationMs > 0 && s.artist.length() > 0)) {
                        if (s.durationMs > 0) {
                            durations.put(s.path,
                                    Integer.valueOf(s.durationMs));
                        }
                        continue;
                    }
                    s.metaTried = true;
                    MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                    try {
                        retriever.setDataSource(s.path);
                        String dur = retriever.extractMetadata(
                                MediaMetadataRetriever.METADATA_KEY_DURATION);
                        if (dur != null) {
                            s.durationMs = Integer.parseInt(dur);
                        }
                        String title = retriever.extractMetadata(
                                MediaMetadataRetriever.METADATA_KEY_TITLE);
                        String artist = retriever.extractMetadata(
                                MediaMetadataRetriever.METADATA_KEY_ARTIST);
                        // 文件名已解析出歌名/歌手时不让 ID3 覆盖：
                        // 老歌 ID3 多为 GBK 编码，系统读出来常是乱码
                        if (s.artist.length() == 0 && title != null
                                && title.trim().length() > 0
                                && !looksGarbled(title)) {
                            s.title = title.trim();
                        }
                        if (s.artist.length() == 0 && artist != null
                                && artist.trim().length() > 0
                                && !looksGarbled(artist)) {
                            s.artist = artist.trim();
                        }
                        extracted++;
                    } catch (Exception e) {
                        // 单个文件提取失败跳过
                    } finally {
                        try { retriever.release(); } catch (Exception e) { }
                    }
                    if (s.durationMs > 0) {
                        durations.put(s.path, Integer.valueOf(s.durationMs));
                    }
                }
                try {
                    JSONObject obj = new JSONObject();
                    for (Map.Entry<String, Integer> e : durations.entrySet()) {
                        obj.put(e.getKey(), e.getValue().intValue());
                    }
                    getSharedPreferences("simplemusic", MODE_PRIVATE).edit()
                            .putString("durations", obj.toString()).commit();
                } catch (Exception e) {
                    // 缓存保存失败忽略
                }
                // 提取到的歌名/歌手/时长写回歌曲缓存，下次打开直接用；
                // 提取期间若已重新扫描（列表换了）则不覆盖新缓存
                if (songs.size() == snapshot.size()) {
                    boolean same = true;
                    for (int i = 0; i < snapshot.size(); i++) {
                        if (!songs.get(i).path.equals(snapshot.get(i).path)) {
                            same = false;
                            break;
                        }
                    }
                    if (same) {
                        SongCache.save(MainActivity.this, snapshot, lastScanAt);
                    }
                }
                handler.post(new Runnable() {
                    public void run() {
                        if (songAdapter != null) {
                            songAdapter.notifyDataSetChanged();
                        }
                        syncUi();
                    }
                });
            }
        });
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    private void restoreLastSong() {
        if (service == null || service.getCurrentSong() != null || songs.size() == 0) {
            return;
        }
        SharedPreferences prefs = getSharedPreferences("simplemusic", MODE_PRIVATE);
        String lastPath = prefs.getString("lastPath", null);
        int lastPos = prefs.getInt("lastPos", 0);
        service.setPlaylist(songs);
        int idx = service.indexOfPath(lastPath);
        if (idx >= 0) {
            service.loadTrack(idx, false, lastPos);
        }
    }

    // ---------- 列表数据 ----------

    private Song findSong(String path) {
        for (int i = 0; i < songs.size(); i++) {
            if (songs.get(i).path.equals(path)) {
                return songs.get(i);
            }
        }
        return null;
    }

    private void rebuildDisplay() {
        displaySongs.clear();
        if (openPlaylist != null) {
            for (int i = 0; i < openPlaylist.paths.size(); i++) {
                Song s = findSong(openPlaylist.paths.get(i));
                if (s != null) {
                    displaySongs.add(s);
                }
            }
            detailNameView.setText(openPlaylist.name);
            detailCountView.setText(displaySongs.size() + " 首歌 · 本地歌单");
            detailCoverView.setText("♪");
            detailCoverView.setBackgroundDrawable(new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{0xFF880E4F, 0xFF4A148C}));
            ((GradientDrawable) detailCoverView.getBackground())
                    .setCornerRadius(dp(12));
        } else {
            for (int i = 0; i < songs.size(); i++) {
                Song s = songs.get(i);
                if (query.length() == 0
                        || s.title.toLowerCase().indexOf(query) >= 0
                        || s.artist.toLowerCase().indexOf(query) >= 0) {
                    displaySongs.add(s);
                }
            }
            if (!scanning && songs.size() > 0) {
                songCountView.setText(query.length() > 0
                        ? "找到 " + displaySongs.size() + " 首"
                        : "共 " + songs.size() + " 首");
            }
        }
        if (songAdapter != null) {
            songAdapter.notifyDataSetChanged();
        }
    }

    private void attachSongListListeners(ListView list) {
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int pos, long id) {
                hideKeyboard();
                playDisplayAt(pos);
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> parent, View view,
                                           int pos, long id) {
                if (pos < 0 || pos >= displaySongs.size()) {
                    return false;
                }
                showSongMenu(displaySongs.get(pos));
                return true;
            }
        });
    }

    /** 播放当前展示列表的第 pos 首，队列即当前列表（歌单/全部/搜索结果）。 */
    private void playDisplayAt(int pos) {
        if (pos < 0 || pos >= displaySongs.size()) {
            return;
        }
        if (service == null) {
            toast("播放服务还没就绪，稍等再点");
            return;
        }
        List<Song> queue;
        int queueIndex;
        if (openPlaylist != null || query.length() > 0) {
            queue = new ArrayList<Song>(displaySongs);
            queueIndex = pos;
        } else {
            queue = songs;
            queueIndex = songs.indexOf(displaySongs.get(pos));
        }
        if (queueIndex < 0) {
            return;
        }
        service.setPlaylist(queue);
        service.loadTrack(queueIndex, true, 0);
    }

    private class SongHolder {
        TextView cover;
        TextView title;
        TextView artist;
        TextView duration;
        TextView eq;
    }

    private class SongAdapter extends BaseAdapter {
        public int getCount() {
            return displaySongs.size();
        }

        public Object getItem(int position) {
            return displaySongs.get(position);
        }

        public long getItemId(int position) {
            return position;
        }

        public View getView(int position, View convertView, ViewGroup parent) {
            SongHolder holder;
            LinearLayout row;
            if (convertView == null) {
                row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(8), dp(6), dp(8));
                holder = new SongHolder();
                holder.cover = makeCover(45, 18);
                row.addView(holder.cover);
                LinearLayout texts = new LinearLayout(MainActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setPadding(dp(12), 0, dp(8), 0);
                holder.title = makeText("", 16, COLOR_TEXT);
                holder.title.setSingleLine(true);
                texts.addView(holder.title);
                holder.artist = makeText("", 12, COLOR_SUB);
                holder.artist.setSingleLine(true);
                holder.artist.setPadding(0, dp(3), 0, 0);
                texts.addView(holder.artist);
                row.addView(texts, weightParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                holder.eq = makeText("♪", 15, COLOR_ACCENT);
                holder.eq.setPadding(0, 0, dp(6), 0);
                row.addView(holder.eq);
                holder.duration = makeText("", 12, COLOR_FAINT);
                row.addView(holder.duration);
                Button dots = makeIconButton("···", 16);
                dots.setFocusable(false);
                dots.setTag(holder);
                dots.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        SongHolder h = (SongHolder) v.getTag();
                        if (h.title.getTag() instanceof Song) {
                            showSongMenu((Song) h.title.getTag());
                        }
                    }
                });
                row.addView(dots);
                row.setTag(holder);
            } else {
                row = (LinearLayout) convertView;
                holder = (SongHolder) row.getTag();
            }
            Song song = displaySongs.get(position);
            holder.title.setTag(song);
            final int pos = position;
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    hideKeyboard();
                    playDisplayAt(pos);
                }
            });
            boolean isCurrent = service != null
                    && service.getCurrentSong() != null
                    && song.path.equals(service.getCurrentSong().path);
            styleCover(holder.cover, song, 8);
            holder.title.setText(song.title);
            holder.title.setTextColor(isCurrent ? COLOR_ACCENT : COLOR_TEXT);
            holder.artist.setText(song.displayArtist());
            holder.eq.setVisibility(isCurrent ? View.VISIBLE : View.INVISIBLE);
            holder.duration.setText(song.durationMs > 0
                    ? formatTime(song.durationMs) : "");
            row.setBackgroundColor(isCurrent ? COLOR_SURFACE : COLOR_BG);
            return row;
        }
    }

    // ---------- 歌单 / 收藏 / 最近 ----------

    private List<String> loadPathList(String key) {
        List<String> result = new ArrayList<String>();
        String json = getSharedPreferences("simplemusic", MODE_PRIVATE)
                .getString(key, null);
        if (json == null) {
            return result;
        }
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                result.add(arr.getString(i));
            }
        } catch (Exception e) {
            // 损坏数据返回空
        }
        return result;
    }

    private void savePathList(String key, List<String> paths) {
        JSONArray arr = new JSONArray();
        for (int i = 0; i < paths.size(); i++) {
            arr.put(paths.get(i));
        }
        getSharedPreferences("simplemusic", MODE_PRIVATE).edit()
                .putString(key, arr.toString()).commit();
    }

    private int countExisting(List<String> paths) {
        int count = 0;
        for (int i = 0; i < paths.size(); i++) {
            if (findSong(paths.get(i)) != null) {
                count++;
            }
        }
        return count;
    }

    private void refreshPlaylistList() {
        if (playlistAdapter != null) {
            playlistAdapter.notifyDataSetChanged();
        }
        if (playlistEmptyView != null) {
            playlistEmptyView.setVisibility(
                    playlists.size() == 0 ? View.VISIBLE : View.GONE);
        }
    }

    private void refreshMineCounts() {
        if (mineRecentSub != null) {
            mineRecentSub.setText(recent.size() == 0
                    ? "听过的歌都在这里"
                    : countExisting(recent) + " 首 · 最近听过的歌");
        }
        if (mineFavSub != null) {
            mineFavSub.setText(favorites.size() == 0
                    ? "点 ♡ 收藏的歌曲"
                    : countExisting(favorites) + " 首 · 点 ♡ 收藏的歌曲");
        }
    }

    private void openPlaylist(PlaylistStore.Playlist playlist, boolean virtual) {
        openPlaylist = playlist;
        openPlaylistVirtual = virtual;
        rebuildDisplay();
        showTab(currentTab);
        if (displaySongs.size() == 0) {
            toast("这个歌单还是空的，长按歌曲添加到歌单");
        }
    }

    private void openVirtualPlaylist(String name, List<String> paths) {
        PlaylistStore.Playlist virtual = new PlaylistStore.Playlist(name);
        virtual.paths.addAll(paths);
        openPlaylist(virtual, true);
    }

    private void closePlaylist() {
        openPlaylist = null;
        openPlaylistVirtual = false;
        rebuildDisplay();
        showTab(currentTab);
    }

    private class PlaylistAdapter extends BaseAdapter {
        public int getCount() {
            return playlists.size();
        }

        public Object getItem(int position) {
            return playlists.get(position);
        }

        public long getItemId(int position) {
            return position;
        }

        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            TextView cover;
            TextView name;
            TextView count;
            if (convertView == null) {
                row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(9), dp(14), dp(9));
                row.setBackgroundColor(COLOR_BG);
                cover = makeCover(51, 21);
                cover.setText("♪");
                row.addView(cover);
                LinearLayout texts = new LinearLayout(MainActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setPadding(dp(12), 0, 0, 0);
                name = makeText("", 16, COLOR_TEXT);
                name.setSingleLine(true);
                texts.addView(name);
                count = makeText("", 12, COLOR_SUB);
                count.setPadding(0, dp(3), 0, 0);
                texts.addView(count);
                row.addView(texts, weightParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                row.addView(makeText("›", 18, 0xFF666666));
                row.setTag(new TextView[]{cover, name, count});
            } else {
                row = (LinearLayout) convertView;
                TextView[] views = (TextView[]) row.getTag();
                cover = views[0];
                name = views[1];
                count = views[2];
            }
            PlaylistStore.Playlist playlist = playlists.get(position);
            int color = COVER_COLORS[position % COVER_COLORS.length];
            GradientDrawable gradient = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{color, COLOR_BG});
            gradient.setCornerRadius(dp(10));
            cover.setBackgroundDrawable(gradient);
            name.setText(playlist.name);
            count.setText(countExisting(playlist.paths) + " 首歌");
            return row;
        }
    }

    private void savePlaylists() {
        PlaylistStore.save(this, playlists);
        refreshPlaylistList();
        if (openPlaylist != null) {
            rebuildDisplay();
        }
    }

    private PlaylistStore.Playlist findPlaylist(String name) {
        for (int i = 0; i < playlists.size(); i++) {
            if (playlists.get(i).name.equals(name)) {
                return playlists.get(i);
            }
        }
        return null;
    }

    private void showCreatePlaylistDialog(final Song songToAdd) {
        final EditText input = new EditText(this);
        input.setHint("歌单名称，如：开车听");
        input.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("新建歌单")
                .setView(input)
                .setPositiveButton("创建", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        String name = input.getText().toString().trim();
                        if (name.length() == 0) {
                            toast("歌单名称不能为空");
                            return;
                        }
                        if (findPlaylist(name) != null) {
                            toast("已经有同名歌单了");
                            return;
                        }
                        PlaylistStore.Playlist playlist =
                                new PlaylistStore.Playlist(name);
                        playlists.add(playlist);
                        if (songToAdd != null) {
                            playlist.paths.add(songToAdd.path);
                            toast("已添加到歌单「" + name + "」");
                        }
                        savePlaylists();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showAddToPlaylistDialog(final Song song) {
        String[] items = new String[playlists.size() + 1];
        for (int i = 0; i < playlists.size(); i++) {
            PlaylistStore.Playlist p = playlists.get(i);
            items[i] = p.name + (p.paths.contains(song.path) ? "（已在歌单中）" : "");
        }
        items[playlists.size()] = "＋ 新建歌单并添加";
        new AlertDialog.Builder(this)
                .setTitle("添加到歌单：" + song.title)
                .setItems(items, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == playlists.size()) {
                            showCreatePlaylistDialog(song);
                            return;
                        }
                        PlaylistStore.Playlist p = playlists.get(which);
                        if (p.paths.contains(song.path)) {
                            toast("这首歌已经在「" + p.name + "」里了");
                        } else {
                            p.paths.add(song.path);
                            savePlaylists();
                            toast("已添加到歌单「" + p.name + "」");
                        }
                    }
                })
                .show();
    }

    private void showSongMenu(final Song song) {
        final boolean inOpenPlaylist = openPlaylist != null
                && openPlaylist.paths.contains(song.path);
        final boolean isFavorite = favorites.contains(song.path);
        List<String> items = new ArrayList<String>();
        items.add("添加到歌单…");
        items.add(isFavorite ? "取消喜欢" : "我喜欢");
        if (inOpenPlaylist && !openPlaylistVirtual) {
            items.add("从当前歌单移除");
        }
        items.add("歌曲信息");
        new AlertDialog.Builder(this)
                .setTitle(song.title)
                .setItems(items.toArray(new String[items.size()]),
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface dialog, int which) {
                                if (which == 0) {
                                    showAddToPlaylistDialog(song);
                                } else if (which == 1) {
                                    toggleFavorite(song);
                                } else if (inOpenPlaylist && !openPlaylistVirtual
                                        && which == 2) {
                                    openPlaylist.paths.remove(song.path);
                                    savePlaylists();
                                    toast("已从歌单移除（文件还在内存卡里）");
                                } else {
                                    showSongInfo(song);
                                }
                            }
                        })
                .show();
    }

    private void showSongInfo(Song song) {
        String info = "歌名：" + song.title
                + "\n歌手：" + song.displayArtist()
                + (song.durationMs > 0
                        ? "\n时长：" + formatTime(song.durationMs) : "")
                + "\n文件：" + song.path
                + "\n歌词：" + (song.lrcFile() != null
                        ? song.lrcFile().getName() : "未找到同名 .lrc");
        new AlertDialog.Builder(this)
                .setTitle("歌曲信息")
                .setMessage(info)
                .setPositiveButton("知道了", null)
                .show();
    }

    private void showPlaylistMenu(final PlaylistStore.Playlist playlist) {
        String[] items = {"播放全部", "重命名", "删除歌单"};
        new AlertDialog.Builder(this)
                .setTitle(playlist.name)
                .setItems(items, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            openPlaylist(playlist, false);
                            playDisplayAt(0);
                        } else if (which == 1) {
                            showRenamePlaylistDialog(playlist);
                        } else {
                            new AlertDialog.Builder(MainActivity.this)
                                    .setTitle("删除歌单「" + playlist.name + "」？")
                                    .setMessage("只删歌单，内存卡里的歌曲文件不会被删除。")
                                    .setPositiveButton("删除",
                                            new DialogInterface.OnClickListener() {
                                                public void onClick(
                                                        DialogInterface d, int w) {
                                                    playlists.remove(playlist);
                                                    if (openPlaylist == playlist) {
                                                        openPlaylist = null;
                                                        rebuildDisplay();
                                                        showTab(currentTab);
                                                    }
                                                    savePlaylists();
                                                    toast("歌单已删除");
                                                }
                                            })
                                    .setNegativeButton("取消", null)
                                    .show();
                        }
                    }
                })
                .show();
    }

    private void showRenamePlaylistDialog(final PlaylistStore.Playlist playlist) {
        final EditText input = new EditText(this);
        input.setText(playlist.name);
        input.setSingleLine(true);
        input.setSelection(playlist.name.length());
        new AlertDialog.Builder(this)
                .setTitle("重命名歌单")
                .setView(input)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        String name = input.getText().toString().trim();
                        if (name.length() == 0) {
                            toast("歌单名称不能为空");
                            return;
                        }
                        PlaylistStore.Playlist existing = findPlaylist(name);
                        if (existing != null && existing != playlist) {
                            toast("已经有同名歌单了");
                            return;
                        }
                        playlist.name = name;
                        savePlaylists();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void toggleFavorite() {
        Song cur = service != null ? service.getCurrentSong() : null;
        if (cur != null) {
            toggleFavorite(cur);
        }
    }

    private void toggleFavorite(Song song) {
        if (favorites.contains(song.path)) {
            favorites.remove(song.path);
            toast("已取消喜欢");
        } else {
            favorites.add(0, song.path);
            toast("已加入我喜欢");
        }
        savePathList("favorites", favorites);
        refreshMineCounts();
        updateLikeButton();
        if (openPlaylistVirtual && openPlaylist != null
                && "我喜欢".equals(openPlaylist.name)) {
            openPlaylist.paths.clear();
            openPlaylist.paths.addAll(favorites);
            rebuildDisplay();
        }
    }

    private void updateLikeButton() {
        Song cur = service != null ? service.getCurrentSong() : null;
        boolean liked = cur != null && favorites.contains(cur.path);
        likeButton.setText(liked ? "♥" : "♡");
        likeButton.setTextColor(liked ? COLOR_ACCENT : 0xFFDDDDDD);
    }

    private void showQueueDialog() {
        if (service == null || service.getPlaylist().size() == 0) {
            toast("播放队列是空的");
            return;
        }
        final List<Song> queue = service.getPlaylist();
        String[] items = new String[queue.size()];
        for (int i = 0; i < queue.size(); i++) {
            Song s = queue.get(i);
            items[i] = (i == service.getCurrentIndex() ? "♪ " : "")
                    + s.title + " - " + s.displayArtist();
        }
        new AlertDialog.Builder(this)
                .setTitle("播放队列（" + queue.size() + " 首）")
                .setItems(items, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        service.loadTrack(which, true, 0);
                    }
                })
                .show();
    }

    // ---------- 歌词 ----------

    private void loadLyrics(final Song song) {
        lyricSongPath = song.path;
        lyricLines = new ArrayList<LrcParser.Line>();
        currentLyricIndex = -1;
        if (lyricAdapter != null) {
            lyricAdapter.notifyDataSetChanged();
        }
        updateLyricEmpty();
        File lrc = song.lrcFile();
        if (lrc == null) {
            return;
        }
        final File lrcFile = lrc;
        Thread thread = new Thread(new Runnable() {
            public void run() {
                final List<LrcParser.Line> parsed = LrcParser.parse(lrcFile);
                handler.post(new Runnable() {
                    public void run() {
                        if (!song.path.equals(lyricSongPath)) {
                            return;
                        }
                        lyricLines = parsed;
                        currentLyricIndex = -1;
                        lyricAdapter.notifyDataSetChanged();
                        updateLyricEmpty();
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

    private void updateLyricEmpty() {
        if (lyricEmptyView != null) {
            lyricEmptyView.setVisibility(
                    lyricLines.size() == 0 ? View.VISIBLE : View.GONE);
            lyricListView.setVisibility(
                    lyricLines.size() == 0 ? View.GONE : View.VISIBLE);
        }
    }

    private void updateLyricHighlight(int positionMs, boolean force) {
        if (lyricLines.size() == 0 || lyricLines.get(0).timeMs < 0) {
            return;
        }
        int index = -1;
        for (int i = 0; i < lyricLines.size(); i++) {
            if (lyricLines.get(i).timeMs <= positionMs) {
                index = i;
            } else {
                break;
            }
        }
        if (index != currentLyricIndex || force) {
            currentLyricIndex = index;
            lyricAdapter.notifyDataSetChanged();
            if (fullLyricAdapter != null) {
                fullLyricAdapter.notifyDataSetChanged();
            }
            if (index >= 0 && nowPlayingOpen && showingLyrics) {
                lyricListView.smoothScrollToPosition(
                        Math.min(lyricLines.size() - 1, index + 2));
            }
            if (index >= 0 && fullLyricsOpen) {
                fullLyricListView.smoothScrollToPosition(
                        Math.min(lyricLines.size() - 1, index + 3));
            }
        }
    }

    private class LyricAdapter extends BaseAdapter {
        private final boolean large;

        LyricAdapter() { this(false); }

        LyricAdapter(boolean large) { this.large = large; }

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
            TextView text;
            if (convertView == null) {
                text = new TextView(MainActivity.this);
                text.setGravity(Gravity.CENTER);
                text.setPadding(dp(24), dp(large ? 13 : 9),
                        dp(24), dp(large ? 13 : 9));
            } else {
                text = (TextView) convertView;
            }
            LrcParser.Line line = lyricLines.get(position);
            text.setText(line.text.length() > 0 ? line.text : " ");
            if (line.timeMs >= 0 && position == currentLyricIndex) {
                text.setTextColor(COLOR_ACCENT);
                text.setTextSize(TypedValue.COMPLEX_UNIT_SP,
                        large ? 24 : 19);
                text.setTypeface(Typeface.DEFAULT_BOLD);
            } else {
                text.setTextColor(0xFF8A8A8A);
                text.setTextSize(TypedValue.COMPLEX_UNIT_SP,
                        large ? 20 : 16);
                text.setTypeface(Typeface.DEFAULT);
            }
            return text;
        }
    }

    // ---------- 状态同步 ----------

    private void syncUi() {
        if (miniTitleView == null) {
            return;
        }
        Song cur = service != null ? service.getCurrentSong() : null;
        boolean playing = service != null && service.isPlaying();
        if (cur == null) {
            miniTitleView.setText("未选择歌曲");
            miniArtistView.setText("点歌曲开始播放");
            styleCover(miniCoverView, null, 8);
            npTitleView.setText("未选择歌曲");
            npArtistView.setText("");
            bigCoverView.setText("♪");
            bigCoverView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 64);
            bigCoverView.setBackgroundDrawable(rounded(0xFF37474F, 16));
        } else {
            miniTitleView.setText(cur.title);
            miniArtistView.setText(cur.displayArtist());
            styleCover(miniCoverView, cur, 8);
            npTitleView.setText(cur.title);
            npArtistView.setText(cur.displayArtist());
            bigCoverView.setText("♪\n" + cur.displayArtist() + "\n点封面看歌词");
            bigCoverView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
            GradientDrawable gradient = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{coverColor(cur), COLOR_BG});
            gradient.setCornerRadius(dp(16));
            bigCoverView.setBackgroundDrawable(gradient);
        }
        npFromView.setText(openPlaylist != null ? openPlaylist.name : "全部歌曲");
        miniPlayView.setPlaying(playing);
        if (fullPlayView != null) {
            fullPlayView.setPlaying(playing);
        }
        npPlayView.setPlaying(playing);
        updateModeButton();
        updateLikeButton();
        if (songAdapter != null) {
            songAdapter.notifyDataSetChanged();
        }
        updateProgress();
    }

    private void updateProgress() {
        if (service == null || seekBar == null) {
            return;
        }
        int duration = service.getDuration();
        int position = service.getPosition();
        if (!draggingSeek) {
            seekBar.setProgress(duration > 0
                    ? (int) ((long) position * 1000 / duration) : 0);
            curTimeView.setText(formatTime(position));
        }
        totalTimeView.setText(formatTime(duration));
        int trackWidth = miniProgressTrack.getWidth();
        if (trackWidth > 0) {
            int fillWidth = duration > 0
                    ? (int) ((long) trackWidth * position / duration) : 0;
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                    fillWidth, ViewGroup.LayoutParams.MATCH_PARENT);
            miniProgressFill.setLayoutParams(params);
        }
        boolean playing = service.isPlaying();
        miniPlayView.setPlaying(playing);
        if (fullPlayView != null) {
            fullPlayView.setPlaying(playing);
        }
        npPlayView.setPlaying(playing);
        updateLyricHighlight(position, false);
    }

    // ---------- MusicService.Listener ----------

    public void onTrackChanged(int index) {
        handler.post(new Runnable() {
            public void run() {
                Song cur = service != null ? service.getCurrentSong() : null;
                if (cur != null) {
                    loadLyrics(cur);
                    recent.remove(cur.path);
                    recent.add(0, cur.path);
                    while (recent.size() > 50) {
                        recent.remove(recent.size() - 1);
                    }
                    savePathList("recent", recent);
                    refreshMineCounts();
                    if (openPlaylistVirtual && openPlaylist != null
                            && "最近播放".equals(openPlaylist.name)) {
                        openPlaylist.paths.clear();
                        openPlaylist.paths.addAll(recent);
                        rebuildDisplay();
                    }
                }
                setShowingLyrics(false);
                syncUi();
            }
        });
    }

    public void onStateChanged() {
        handler.post(new Runnable() {
            public void run() {
                syncUi();
            }
        });
    }

    public void onError(final String message) {
        handler.post(new Runnable() {
            public void run() {
                Toast.makeText(MainActivity.this, message,
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    // ---------- 自绘播放/切歌按钮（不依赖字体字形） ----------

    private class PlayPauseView extends View {
        private final boolean filled;
        private boolean playing = false;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        PlayPauseView(Context context, int sizePx, boolean filled) {
            super(context);
            this.filled = filled;
            setLayoutParams(new LinearLayout.LayoutParams(sizePx, sizePx));
            setBackgroundDrawable(buttonBackground(
                    Color.TRANSPARENT, COLOR_PRESSED, 40));
        }

        void setPlaying(boolean playing) {
            if (this.playing != playing) {
                this.playing = playing;
                invalidate();
            }
        }

        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            float cx = w / 2f;
            float cy = h / 2f;
            float r = Math.min(w, h) / 2f - dp(1);
            if (filled) {
                paint.setColor(COLOR_ACCENT);
                canvas.drawCircle(cx, cy, r, paint);
                paint.setColor(COLOR_BG);
            } else {
                paint.setColor(COLOR_TEXT);
            }
            float icon = r * 0.52f;
            if (playing) {
                float barW = icon * 0.36f;
                float gap = icon * 0.34f;
                canvas.drawRect(cx - gap - barW, cy - icon,
                        cx - gap, cy + icon, paint);
                canvas.drawRect(cx + gap, cy - icon,
                        cx + gap + barW, cy + icon, paint);
            } else {
                Path path = new Path();
                path.moveTo(cx - icon * 0.72f, cy - icon);
                path.lineTo(cx - icon * 0.72f, cy + icon);
                path.lineTo(cx + icon * 0.95f, cy);
                path.close();
                canvas.drawPath(path, paint);
            }
        }
    }

    private class SkipView extends View {
        private final boolean next;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        SkipView(Context context, int sizePx, boolean next) {
            super(context);
            this.next = next;
            setLayoutParams(new LinearLayout.LayoutParams(sizePx, sizePx));
            setBackgroundDrawable(buttonBackground(
                    Color.TRANSPARENT, COLOR_PRESSED, 30));
        }

        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float icon = dp(11);
            paint.setColor(0xFFEEEEEE);
            float dir = next ? 1f : -1f;
            Path path = new Path();
            path.moveTo(cx - dir * icon * 0.95f, cy - icon);
            path.lineTo(cx - dir * icon * 0.95f, cy + icon);
            path.lineTo(cx + dir * icon * 0.45f, cy);
            path.close();
            canvas.drawPath(path, paint);
            float barX = cx + dir * icon * 0.62f;
            canvas.drawRect(Math.min(barX, barX + dir * dp(3)), cy - icon,
                    Math.max(barX, barX + dir * dp(3)), cy + icon, paint);
        }
    }
}
