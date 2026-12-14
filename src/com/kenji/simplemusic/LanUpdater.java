package com.kenji.simplemusic;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.text.InputType;
import android.widget.EditText;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 局域网更新：电脑在同一 WiFi 下用 tools/serve_update.py 开一个 HTTP 服务，
 * 手机访问 http://电脑IP:8000/update.json 查版本，下载 APK 后调起系统安装。
 * 只用明文 HTTP，老系统（Android 2.3.5）也能连；覆盖安装时系统校验同签名。
 */
public class LanUpdater {

    private static final String PREFS = "simplemusic";
    private static final String KEY_HOST = "update_host";

    private final Activity activity;
    private final Handler handler = new Handler();

    public LanUpdater(Activity activity) {
        this.activity = activity;
    }

    public void showDialog() {
        SharedPreferences prefs = activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
        final EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setHint("如 192.168.1.10:8000");
        String saved = prefs.getString(KEY_HOST, "");
        input.setText(saved);
        input.setSelection(saved.length());

        new AlertDialog.Builder(activity)
                .setTitle("局域网更新")
                .setMessage("电脑和手机连同一 WiFi，电脑先运行 serve_update.py，"
                        + "再填电脑的局域网地址：")
                .setView(input)
                .setPositiveButton("检查更新", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        String host = normalize(input.getText().toString());
                        if (host.length() == 0) {
                            toast("请先填电脑地址");
                            return;
                        }
                        activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE)
                                .edit().putString(KEY_HOST, host).commit();
                        check(host);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private String normalize(String text) {
        String host = text.trim();
        if (host.startsWith("http://")) {
            host = host.substring(7);
        } else if (host.startsWith("https://")) {
            host = host.substring(8);
        }
        while (host.endsWith("/")) {
            host = host.substring(0, host.length() - 1);
        }
        if (host.length() > 0 && host.indexOf(':') < 0) {
            host = host + ":8000";
        }
        return host;
    }

    private void check(final String host) {
        final ProgressDialog progress = ProgressDialog.show(
                activity, null, "正在连接电脑…", true, false);
        new Thread(new Runnable() {
            public void run() {
                try {
                    String json = fetchText("http://" + host + "/update.json");
                    JSONObject obj = new JSONObject(json);
                    final int remoteCode = obj.optInt("versionCode", 0);
                    final String remoteName = obj.optString("versionName", "?");
                    final String apk = obj.optString("apk", "SimpleMusic-latest.apk");
                    final String notes = obj.optString("notes", "");
                    final int localCode = localVersionCode();
                    handler.post(new Runnable() {
                        public void run() {
                            progress.dismiss();
                            if (remoteCode > localCode) {
                                confirmDownload(host, apk, remoteName, notes);
                            } else {
                                new AlertDialog.Builder(activity)
                                        .setTitle("已是最新")
                                        .setMessage("电脑上的版本是 v" + remoteName
                                                + "，不比当前 v" + localVersionName() + " 新。")
                                        .setPositiveButton("好", null)
                                        .show();
                            }
                        }
                    });
                } catch (final Exception e) {
                    handler.post(new Runnable() {
                        public void run() {
                            progress.dismiss();
                            showError(host, e);
                        }
                    });
                }
            }
        }).start();
    }

    private void confirmDownload(final String host, final String apk,
                                 String remoteName, String notes) {
        String message = "发现新版本 v" + remoteName + "（当前 v" + localVersionName() + "）";
        if (notes.length() > 0) {
            message += "\n\n" + notes;
        }
        new AlertDialog.Builder(activity)
                .setTitle("有新版本")
                .setMessage(message)
                .setPositiveButton("下载并安装", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        download(host, apk);
                    }
                })
                .setNegativeButton("以后再说", null)
                .show();
    }

    private void download(final String host, final String apk) {
        final ProgressDialog progress = new ProgressDialog(activity);
        progress.setMessage("正在下载更新…");
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progress.setMax(100);
        progress.setCancelable(false);
        progress.show();
        new Thread(new Runnable() {
            public void run() {
                try {
                    File dir = new File(Environment.getExternalStorageDirectory(), "SimpleMusic");
                    if (!dir.exists()) {
                        dir.mkdirs();
                    }
                    final File target = new File(dir, "SimpleMusic-update.apk");
                    HttpURLConnection conn = open("http://" + host + "/" + apk);
                    int total = conn.getContentLength();
                    InputStream in = conn.getInputStream();
                    FileOutputStream out = new FileOutputStream(target);
                    byte[] buffer = new byte[8192];
                    int done = 0;
                    int n;
                    while ((n = in.read(buffer)) > 0) {
                        out.write(buffer, 0, n);
                        done += n;
                        if (total > 0) {
                            final int percent = (int) (done * 100L / total);
                            handler.post(new Runnable() {
                                public void run() {
                                    progress.setProgress(percent);
                                }
                            });
                        }
                    }
                    out.flush();
                    out.close();
                    in.close();
                    conn.disconnect();
                    handler.post(new Runnable() {
                        public void run() {
                            progress.dismiss();
                            install(target);
                        }
                    });
                } catch (final Exception e) {
                    handler.post(new Runnable() {
                        public void run() {
                            progress.dismiss();
                            showError(host, e);
                        }
                    });
                }
            }
        }).start();
    }

    private void install(File apkFile) {
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(Uri.fromFile(apkFile),
                "application/vnd.android.package-archive");
        try {
            activity.startActivity(intent);
        } catch (Exception e) {
            toast("下载完成，但调不起安装，请到内存卡 SimpleMusic 文件夹手动点 APK");
        }
    }

    private HttpURLConnection open(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(30000);
        conn.setUseCaches(false);
        int code = conn.getResponseCode();
        if (code != 200) {
            conn.disconnect();
            throw new Exception("HTTP " + code);
        }
        return conn;
    }

    private String fetchText(String url) throws Exception {
        HttpURLConnection conn = open(url);
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(conn.getInputStream(), "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            sb.append(line);
        }
        reader.close();
        conn.disconnect();
        return sb.toString();
    }

    private int localVersionCode() {
        try {
            PackageInfo info = activity.getPackageManager()
                    .getPackageInfo(activity.getPackageName(), 0);
            return info.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    private String localVersionName() {
        try {
            PackageInfo info = activity.getPackageManager()
                    .getPackageInfo(activity.getPackageName(), 0);
            return info.versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private void showError(String host, Exception e) {
        new AlertDialog.Builder(activity)
                .setTitle("连不上电脑")
                .setMessage("访问 http://" + host + " 失败（" + e.getMessage() + "）。\n\n"
                        + "请确认：\n1. 电脑和手机在同一 WiFi\n"
                        + "2. 电脑上 serve_update.py 正在运行\n"
                        + "3. 地址和端口填对，电脑防火墙放行")
                .setPositiveButton("好", null)
                .show();
    }

    private void toast(String text) {
        Toast.makeText(activity, text, Toast.LENGTH_LONG).show();
    }
}
