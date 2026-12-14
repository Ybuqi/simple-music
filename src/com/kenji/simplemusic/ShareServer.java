package com.kenji.simplemusic;

import android.content.Context;
import android.content.pm.PackageInfo;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Enumeration;

/**
 * 手机对手机分享更新：在本机开一个极简 HTTP 服务，
 * 把当前安装的简听 APK 本身分享出去，另一台手机在同一局域网即可更新/安装。
 * 兼容现有更新协议：/update.json + /SimpleMusic-latest.apk，根路径是下载页。
 */
public class ShareServer {

    public static final int PORT = 8000;

    private final Context context;
    private ServerSocket serverSocket;
    private Thread thread;
    private volatile boolean running = false;
    public volatile String lastError = "";
    public volatile int requestCount = 0;

    public ShareServer(Context context) {
        this.context = context.getApplicationContext();
    }

    public boolean isRunning() {
        return running;
    }

    /** 启动服务，成功返回 "IP:端口"，失败返回 null。 */
    public synchronized String start() {
        if (running) {
            return address();
        }
        try {
            serverSocket = new ServerSocket();
            serverSocket.setReuseAddress(true);
            serverSocket.bind(new java.net.InetSocketAddress(PORT));
        } catch (Exception e) {
            lastError = "启动失败：" + e;
            return null;
        }
        running = true;
        thread = new Thread(new Runnable() {
            public void run() {
                while (running) {
                    try {
                        final Socket socket = serverSocket.accept();
                        Thread worker = new Thread(new Runnable() {
                            public void run() {
                                handle(socket);
                            }
                        });
                        worker.setPriority(Thread.MIN_PRIORITY);
                        worker.start();
                    } catch (Exception e) {
                        lastError = "accept 失败：" + e;
                        if (!running) {
                            break;
                        }
                    }
                }
            }
        });
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
        return address();
    }

    public synchronized void stop() {
        running = false;
        try {
            if (serverSocket != null) {
                serverSocket.close();
            }
        } catch (Exception e) {
            // 忽略
        }
        serverSocket = null;
    }

    public String address() {
        String ip = localIp();
        return ip != null ? ip + ":" + PORT : null;
    }

    /** 本机所有局域网 IPv4 地址（WiFi 网卡 + 热点网卡），带端口。 */
    public java.util.List<String> addresses() {
        java.util.List<String> result = new java.util.ArrayList<String>();
        try {
            Enumeration<NetworkInterface> interfaces =
                    NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        String ip = addr.getHostAddress();
                        if (!ip.startsWith("169.254.")
                                && !result.contains(ip + ":" + PORT)) {
                            result.add(ip + ":" + PORT);
                        }
                    }
                }
            }
        } catch (Exception e) {
            // 忽略
        }
        return result;
    }

    /** 本机局域网 IPv4，优先 192.168.*。 */
    public static String localIp() {
        String fallback = null;
        try {
            Enumeration<NetworkInterface> interfaces =
                    NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        String ip = addr.getHostAddress();
                        if (ip.startsWith("192.168.")) {
                            return ip;
                        }
                        if (fallback == null && !ip.startsWith("169.254.")) {
                            fallback = ip;
                        }
                    }
                }
            }
        } catch (Exception e) {
            // 忽略
        }
        return fallback;
    }

    /** 本机自检：连自己的 127.0.0.1 取 update.json，返回结果说明。 */
    public String selfTest() {
        Socket socket = null;
        try {
            socket = new Socket();
            socket.connect(new java.net.InetSocketAddress("127.0.0.1", PORT), 3000);
            socket.setSoTimeout(3000);
            OutputStream out = socket.getOutputStream();
            out.write(("GET /update.json HTTP/1.1\r\nHost: 127.0.0.1\r\n"
                    + "Connection: close\r\n\r\n").getBytes("ISO-8859-1"));
            out.flush();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[512];
            int n;
            while ((n = reader.read(buf)) > 0) {
                sb.append(buf, 0, n);
                if (sb.length() > 1024) break;
            }
            String response = sb.toString();
            if (response.indexOf("versionCode") >= 0) {
                return "自检通过（服务正常，已处理 " + requestCount + " 个请求）";
            }
            return "自检异常：响应=" + response.substring(0,
                    Math.min(120, response.length()));
        } catch (Exception e) {
            return "自检失败：" + e + (lastError.length() > 0
                    ? "；" + lastError : "");
        } finally {
            try { if (socket != null) socket.close(); } catch (Exception e) { }
        }
    }

    private void handle(Socket socket) {
        requestCount++;
        try {
            socket.setSoTimeout(10000);
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), "ISO-8859-1"));
            String requestLine = reader.readLine();
            String path = "/";
            if (requestLine != null) {
                String[] parts = requestLine.split(" ");
                if (parts.length >= 2) {
                    path = parts[1];
                }
            }
            // 读完请求头
            String line;
            while ((line = reader.readLine()) != null && line.length() > 0) {
                // 丢弃
            }
            OutputStream out = socket.getOutputStream();
            if ("/update.json".equals(path)) {
                writeText(out, "application/json; charset=utf-8", updateJson());
            } else if ("/SimpleMusic-latest.apk".equals(path)) {
                writeApk(out);
            } else if ("/".equals(path) || "/index.html".equals(path)) {
                writeText(out, "text/html; charset=utf-8", indexHtml());
            } else {
                writeText(out, "text/plain; charset=utf-8", "404 Not Found");
            }
            out.flush();
        } catch (Exception e) {
            lastError = "处理请求失败：" + e;
        } finally {
            try { socket.close(); } catch (Exception e) { }
        }
    }

    private PackageInfo packageInfo() {
        try {
            return context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
        } catch (Exception e) {
            return null;
        }
    }

    private String updateJson() {
        PackageInfo info = packageInfo();
        int code = info != null ? info.versionCode : 0;
        String name = info != null ? info.versionName : "?";
        return "{\"versionCode\":" + code
                + ",\"versionName\":\"" + name + "\""
                + ",\"apk\":\"SimpleMusic-latest.apk\""
                + ",\"notes\":\"由另一台手机分享的更新\"}";
    }

    private String indexHtml() {
        PackageInfo info = packageInfo();
        String name = info != null ? info.versionName : "?";
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width\">"
                + "<title>简听</title></head>"
                + "<body style=\"font-family:sans-serif;text-align:center;"
                + "padding:40px 20px;background:#121212;color:#eee\">"
                + "<h1 style=\"color:#FFB300\">简听 v" + name + "</h1>"
                + "<p>点下面按钮下载安装（支持 Android 2.3.5）</p>"
                + "<p><a href=\"/SimpleMusic-latest.apk\" "
                + "style=\"display:inline-block;background:#FFB300;color:#121212;"
                + "padding:14px 36px;border-radius:24px;text-decoration:none;"
                + "font-size:18px;font-weight:bold\">下载简听</a></p>"
                + "</body></html>";
    }

    private void writeText(OutputStream out, String contentType, String body)
            throws Exception {
        byte[] bytes = body.getBytes("UTF-8");
        String header = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + bytes.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(header.getBytes("ISO-8859-1"));
        out.write(bytes);
    }

    private void writeApk(OutputStream out) throws Exception {
        String sourceDir = context.getApplicationInfo().sourceDir;
        File apk = new File(sourceDir);
        String header = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: application/vnd.android.package-archive\r\n"
                + "Content-Length: " + apk.length() + "\r\n"
                + "Content-Disposition: attachment; "
                + "filename=\"SimpleMusic-latest.apk\"\r\n"
                + "Connection: close\r\n\r\n";
        out.write(header.getBytes("ISO-8859-1"));
        FileInputStream in = new FileInputStream(apk);
        try {
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
        } finally {
            in.close();
        }
    }
}
