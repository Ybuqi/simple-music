package com.kenji.simplemusic;

import android.content.Context;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pGroup;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.Looper;

/**
 * WiFi 直连热点（Android 10/API 29+）：可自定义热点名和密码的本地热点。
 * 本地热点（LocalOnlyHotspot）的名字密码由系统随机生成、改不了；
 * WiFi 直连组支持自设名字密码，老手机把它当普通 WiFi 连即可。
 * 组主地址一般为 192.168.49.1。
 *
 * 本类引用 API 29 的类，只能在 SDK>=29 设备上加载；单独用 android-34 编译。
 */
public class WifiDirectHotspot {

    public interface Listener {
        void onStarted(String ssid, String password);
        void onFailed(int reason);
    }

    public static final String SSID = "DIRECT-JT";

    private final Context context;
    private WifiP2pManager manager;
    private WifiP2pManager.Channel channel;
    private boolean running;

    public WifiDirectHotspot(Context context) {
        this.context = context.getApplicationContext();
    }

    public boolean isRunning() {
        return running;
    }

    public void start(final String password, final Listener listener) {
        manager = (WifiP2pManager) context.getSystemService(Context.WIFI_P2P_SERVICE);
        if (manager == null) {
            listener.onFailed(-1);
            return;
        }
        channel = manager.initialize(context, Looper.getMainLooper(), null);
        // 先移除可能残留的旧组，再建新组
        manager.removeGroup(channel, new WifiP2pManager.ActionListener() {
            public void onSuccess() {
                createGroup(password, listener);
            }
            public void onFailure(int reason) {
                createGroup(password, listener);
            }
        });
    }

    private void createGroup(final String password, final Listener listener) {
        WifiP2pConfig config = new WifiP2pConfig.Builder()
                .setNetworkName(SSID)
                .setPassphrase(password)
                .setGroupOperatingBand(WifiP2pConfig.GROUP_OWNER_BAND_2GHZ)
                .build();
        manager.createGroup(channel, config, new WifiP2pManager.ActionListener() {
            public void onSuccess() {
                running = true;
                manager.requestGroupInfo(channel,
                        new WifiP2pManager.GroupInfoListener() {
                            public void onGroupInfoAvailable(WifiP2pGroup group) {
                                if (group != null) {
                                    listener.onStarted(group.getNetworkName(),
                                            group.getPassphrase());
                                } else {
                                    listener.onStarted(SSID, password);
                                }
                            }
                        });
            }
            public void onFailure(int reason) {
                running = false;
                listener.onFailed(reason);
            }
        });
    }

    public void stop() {
        if (manager != null && channel != null && running) {
            manager.removeGroup(channel, null);
        }
        running = false;
    }
}
