package com.kenji.simplemusic;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Binder;
import android.os.IBinder;
import android.os.PowerManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 后台播放服务：持有 MediaPlayer，负责播放模式、音频焦点、WakeLock 和旧版通知栏。
 * 只使用 Android 2.3.5（API 10）及以下存在的 API。
 */
public class MusicService extends Service {

    public static final int MODE_SEQUENCE = 0;
    public static final int MODE_LOOP_ONE = 1;
    public static final int MODE_SHUFFLE = 2;

    private static final int NOTIFICATION_ID = 1;
    private static final String PREFS = "simplemusic";

    public interface Listener {
        void onTrackChanged(int index);
        void onStateChanged();
        void onError(String message);
    }

    public class LocalBinder extends Binder {
        public MusicService getService() {
            return MusicService.this;
        }
    }

    private final IBinder binder = new LocalBinder();
    private final Random random = new Random();

    private MediaPlayer player;
    private AudioManager audioManager;
    private NotificationManager notificationManager;
    private PowerManager.WakeLock wakeLock;

    private List<Song> playlist = new ArrayList<Song>();
    private int currentIndex = -1;
    private int mode = MODE_SEQUENCE;
    private boolean prepared = false;
    private boolean wantPlay = false;
    private int pendingSeekMs = 0;
    private boolean resumeAfterFocusGain = false;
    private Listener listener;

    private final AudioManager.OnAudioFocusChangeListener focusListener =
            new AudioManager.OnAudioFocusChangeListener() {
                public void onAudioFocusChange(int focusChange) {
                    if (focusChange == AudioManager.AUDIOFOCUS_LOSS) {
                        resumeAfterFocusGain = false;
                        pause();
                    } else if (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                        if (isPlaying()) {
                            resumeAfterFocusGain = true;
                            pause();
                        }
                    } else if (focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                        if (player != null) {
                            player.setVolume(0.3f, 0.3f);
                        }
                    } else if (focusChange == AudioManager.AUDIOFOCUS_GAIN) {
                        if (player != null) {
                            player.setVolume(1.0f, 1.0f);
                        }
                        if (resumeAfterFocusGain) {
                            resumeAfterFocusGain = false;
                            play();
                        }
                    }
                }
            };

    public void onCreate() {
        super.onCreate();
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SimpleMusic:playback");
        wakeLock.setReferenceCounted(false);
        mode = getPrefs().getInt("mode", MODE_SEQUENCE);
        createPlayer();
    }

    private void createPlayer() {
        player = new MediaPlayer();
        player.setAudioStreamType(AudioManager.STREAM_MUSIC);
        player.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            public void onPrepared(MediaPlayer mp) {
                prepared = true;
                if (pendingSeekMs > 0) {
                    mp.seekTo(pendingSeekMs);
                    pendingSeekMs = 0;
                }
                if (wantPlay) {
                    startPlayback();
                }
                notifyStateChanged();
                updateNotification();
            }
        });
        player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            public void onCompletion(MediaPlayer mp) {
                handleCompletion();
            }
        });
        player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            public boolean onError(MediaPlayer mp, int what, int extra) {
                prepared = false;
                wantPlay = false;
                releaseWakeLock();
                stopForeground(true);
                if (listener != null) {
                    listener.onError("这首歌播放失败，可能文件已损坏");
                    listener.onStateChanged();
                }
                return true;
            }
        });
    }

    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    public IBinder onBind(Intent intent) {
        return binder;
    }

    public void onDestroy() {
        saveState();
        releaseWakeLock();
        if (audioManager != null) {
            audioManager.abandonAudioFocus(focusListener);
        }
        stopForeground(true);
        if (player != null) {
            player.release();
            player = null;
        }
        super.onDestroy();
    }

    // ---------- 对外接口 ----------

    public void setListener(Listener l) {
        listener = l;
    }

    public List<Song> getPlaylist() {
        return playlist;
    }

    public int getCurrentIndex() {
        return currentIndex;
    }

    public Song getCurrentSong() {
        if (currentIndex >= 0 && currentIndex < playlist.size()) {
            return playlist.get(currentIndex);
        }
        return null;
    }

    public int getMode() {
        return mode;
    }

    public void setMode(int m) {
        mode = m;
        getPrefs().edit().putInt("mode", m).commit();
    }

    public boolean isPrepared() {
        return prepared;
    }

    public boolean isPlaying() {
        try {
            return player != null && prepared && player.isPlaying();
        } catch (IllegalStateException e) {
            return false;
        }
    }

    public int getPosition() {
        try {
            if (player != null && prepared) {
                return player.getCurrentPosition();
            }
        } catch (IllegalStateException e) {
            // 忽略，返回 0
        }
        return 0;
    }

    public int getDuration() {
        try {
            if (player != null && prepared) {
                int d = player.getDuration();
                return d > 0 ? d : 0;
            }
        } catch (IllegalStateException e) {
            // 忽略
        }
        return 0;
    }

    /** 设置歌单；若当前歌曲还在新歌单里，保持其下标不变。 */
    public void setPlaylist(List<Song> songs) {
        Song cur = getCurrentSong();
        playlist = songs != null ? songs : new ArrayList<Song>();
        if (cur != null) {
            int idx = indexOfPath(cur.path);
            if (idx >= 0) {
                currentIndex = idx;
            } else if (!isPlaying()) {
                currentIndex = -1;
            }
            // 正在播放但歌曲已不在新歌单：保留下标指向旧位置，播完按新歌单继续
        }
    }

    public int indexOfPath(String path) {
        if (path == null) return -1;
        for (int i = 0; i < playlist.size(); i++) {
            if (path.equals(playlist.get(i).path)) {
                return i;
            }
        }
        return -1;
    }

    /** 加载并（可选）播放指定下标的歌曲，可带恢复进度。 */
    public void loadTrack(int index, boolean autoPlay, int seekMs) {
        if (index < 0 || index >= playlist.size() || player == null) {
            return;
        }
        currentIndex = index;
        wantPlay = autoPlay;
        pendingSeekMs = seekMs;
        prepared = false;
        Song song = playlist.get(index);
        try {
            player.reset();
            player.setAudioStreamType(AudioManager.STREAM_MUSIC);
            player.setDataSource(song.path);
            player.prepareAsync();
        } catch (Exception e) {
            prepared = false;
            wantPlay = false;
            if (listener != null) {
                listener.onError("无法打开这首歌：" + song.title);
            }
        }
        saveState();
        if (listener != null) {
            listener.onTrackChanged(index);
            listener.onStateChanged();
        }
        updateNotification();
    }

    public void play() {
        if (player == null) return;
        if (currentIndex < 0 && playlist.size() > 0) {
            loadTrack(0, true, 0);
            return;
        }
        wantPlay = true;
        if (prepared) {
            startPlayback();
            notifyStateChanged();
            updateNotification();
        }
        // 未 prepared 时，onPrepared 里会根据 wantPlay 自动开始
    }

    public void pause() {
        wantPlay = false;
        try {
            if (player != null && prepared && player.isPlaying()) {
                player.pause();
            }
        } catch (IllegalStateException e) {
            // 忽略
        }
        releaseWakeLock();
        saveState();
        notifyStateChanged();
        updateNotification();
    }

    public void togglePlayPause() {
        if (isPlaying()) {
            pause();
        } else {
            play();
        }
    }

    public void next(boolean fromCompletion) {
        if (playlist.size() == 0) return;
        int idx;
        if (mode == MODE_SHUFFLE && playlist.size() > 1) {
            do {
                idx = random.nextInt(playlist.size());
            } while (idx == currentIndex);
        } else {
            idx = currentIndex + 1;
            if (idx >= playlist.size()) {
                if (fromCompletion && mode == MODE_SEQUENCE) {
                    // 顺序播放到最后一首结束：停下并回到开头
                    wantPlay = false;
                    releaseWakeLock();
                    try {
                        if (prepared) player.seekTo(0);
                    } catch (IllegalStateException e) {
                        // 忽略
                    }
                    saveState();
                    notifyStateChanged();
                    updateNotification();
                    return;
                }
                idx = 0;
            }
        }
        loadTrack(idx, true, 0);
    }

    public void previous() {
        if (playlist.size() == 0) return;
        // 播放超过 3 秒时按上一首，先回到本曲开头（常见播放器习惯）
        if (prepared && getPosition() > 3000) {
            seekTo(0);
            return;
        }
        int idx = currentIndex - 1;
        if (idx < 0) {
            idx = playlist.size() - 1;
        }
        loadTrack(idx, true, 0);
    }

    public void seekTo(int ms) {
        if (player == null) return;
        if (prepared) {
            try {
                player.seekTo(ms);
            } catch (IllegalStateException e) {
                // 忽略
            }
        } else {
            pendingSeekMs = ms;
        }
    }

    public void saveState() {
        Song cur = getCurrentSong();
        SharedPreferences.Editor e = getPrefs().edit();
        if (cur != null) {
            e.putString("lastPath", cur.path);
            e.putInt("lastPos", getPosition());
        }
        e.putInt("mode", mode);
        e.commit();
    }

    // ---------- 内部 ----------

    private void handleCompletion() {
        if (mode == MODE_LOOP_ONE) {
            try {
                player.seekTo(0);
                startPlayback();
            } catch (IllegalStateException e) {
                next(true);
            }
            notifyStateChanged();
            updateNotification();
        } else {
            next(true);
        }
    }

    private void startPlayback() {
        if (audioManager != null) {
            audioManager.requestAudioFocus(focusListener,
                    AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        }
        try {
            player.start();
            if (wakeLock != null && !wakeLock.isHeld()) {
                wakeLock.acquire();
            }
        } catch (IllegalStateException e) {
            // 忽略
        }
        saveState();
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Exception e) {
            // 忽略
        }
    }

    private void notifyStateChanged() {
        if (listener != null) {
            listener.onStateChanged();
        }
    }

    private SharedPreferences getPrefs() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** API 10 可用的旧版通知写法（不用 Notification.Builder，那是 API 11+）。 */
    private void updateNotification() {
        Song cur = getCurrentSong();
        if (cur == null) {
            stopForeground(true);
            return;
        }
        Intent intent = new Intent(this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT);
        String stateText = isPlaying() ? "正在播放" : "已暂停";
        Notification n = new Notification(
                android.R.drawable.stat_sys_headset, cur.title, System.currentTimeMillis());
        n.flags |= Notification.FLAG_ONGOING_EVENT;
        n.setLatestEventInfo(this, cur.title,
                stateText + " · " + cur.displayArtist(), pi);
        if (isPlaying()) {
            startForeground(NOTIFICATION_ID, n);
        } else {
            // 暂停时保留通知，点通知可回到播放界面继续
            stopForeground(false);
            notificationManager.notify(NOTIFICATION_ID, n);
        }
    }
}
