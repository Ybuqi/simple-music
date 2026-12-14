package com.kenji.simplemusic;

import android.content.Context;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import android.os.Handler;

/**
 * 本地热点（LocalOnlyHotspot，Android 8.0/API 26+）：快牙式互传用的热点。
 * 与手动开的「个人热点」（网络共享）不同，本地热点专为局域网互传设计，
 * 连进来的设备可以访问主机自己开的端口，不被共享热点的防火墙挡。
 *
 * 本类引用了 API 26 的类，只能在 SDK>=26 的设备上加载（MainActivity 里已判断）；
 * 编译时单独用 android-34 的 android.jar，见 build.sh。
 */
public class LocalHotspot {

    public interface Listener {
        void onStarted(String ssid, String password);
        void onFailed(int reason);
        void onStopped();
    }

    private final Context context;
    private WifiManager.LocalOnlyHotspotReservation reservation;

    public LocalHotspot(Context context) {
        this.context = context.getApplicationContext();
    }

    public boolean isRunning() {
        return reservation != null;
    }

    public void start(final Listener listener, Handler handler) {
        WifiManager wifi = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
        if (wifi == null) {
            listener.onFailed(-1);
            return;
        }
        try {
            wifi.startLocalOnlyHotspot(new WifiManager.LocalOnlyHotspotCallback() {
                @Override
                public void onStarted(WifiManager.LocalOnlyHotspotReservation res) {
                    reservation = res;
                    WifiConfiguration config = res.getWifiConfiguration();
                    String ssid = config != null ? config.SSID : "";
                    String password = config != null ? config.preSharedKey : "";
                    listener.onStarted(ssid, password);
                }

                @Override
                public void onStopped() {
                    reservation = null;
                    listener.onStopped();
                }

                @Override
                public void onFailed(int reason) {
                    reservation = null;
                    listener.onFailed(reason);
                }
            }, handler);
        } catch (Exception e) {
            listener.onFailed(-2);
        }
    }

    public void stop() {
        if (reservation != null) {
            try {
                reservation.close();
            } catch (Exception ignored) {
            }
            reservation = null;
        }
    }
}
