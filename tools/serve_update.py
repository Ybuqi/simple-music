#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""简听局域网更新服务（电脑端，Mac / Windows 通用，Python 3）。

用法：
    python3 serve_update.py <APK路径> <versionCode> <versionName> [更新说明] [端口]

例：
    python3 serve_update.py SimpleMusic-v0.3.apk 3 0.3 "修复打开弹输入法，新增局域网更新"

然后手机（与电脑同一 WiFi）打开简听，点右上角「更新」，
填脚本打印出的地址（如 192.168.1.10:8000），即可检查并下载安装。
Ctrl+C 停止服务。
"""

import functools
import http.server
import json
import os
import shutil
import socket
import sys


def lan_ip():
    # 优先挑真正的局域网地址（192.168 / 10 / 172.16-31），
    # 避开 VPN/TUN 虚拟网卡的 198.18.x.x 和 WSL 的虚拟网段误判。
    candidates = []
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ip = info[4][0]
            if ip not in candidates:
                candidates.append(ip)
    except OSError:
        pass

    def score(ip):
        if ip.startswith("192.168."):
            return 0
        if ip.startswith("10."):
            return 1
        parts = ip.split(".")
        if len(parts) == 4 and parts[0] == "172" and parts[1].isdigit() \
                and 16 <= int(parts[1]) <= 31:
            return 2
        return 9

    candidates = [ip for ip in candidates if score(ip) < 9]
    if candidates:
        candidates.sort(key=score)
        return candidates[0]

    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("8.8.8.8", 80))
        return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"
    finally:
        s.close()


def main():
    if len(sys.argv) < 4:
        print(__doc__)
        return 1
    apk_path = sys.argv[1]
    version_code = int(sys.argv[2])
    version_name = sys.argv[3]
    notes = sys.argv[4] if len(sys.argv) > 4 else ""
    port = int(sys.argv[5]) if len(sys.argv) > 5 else 8000

    if not os.path.isfile(apk_path):
        print("找不到 APK 文件：%s" % apk_path)
        return 1

    serve_dir = os.path.join(os.path.dirname(os.path.abspath(__file__)), "update_server")
    os.makedirs(serve_dir, exist_ok=True)
    shutil.copyfile(apk_path, os.path.join(serve_dir, "SimpleMusic-latest.apk"))
    with open(os.path.join(serve_dir, "update.json"), "w", encoding="utf-8") as f:
        json.dump(
            {
                "versionCode": version_code,
                "versionName": version_name,
                "apk": "SimpleMusic-latest.apk",
                "notes": notes,
            },
            f,
            ensure_ascii=False,
        )

    handler = functools.partial(http.server.SimpleHTTPRequestHandler, directory=serve_dir)
    handler.extensions_map = dict(http.server.SimpleHTTPRequestHandler.extensions_map)
    handler.extensions_map[".apk"] = "application/vnd.android.package-archive"
    handler.extensions_map[".json"] = "application/json"

    ip = lan_ip()
    print("简听 v%s 更新服务已启动" % version_name)
    print("手机打开简听 -> 点「更新」-> 填： %s:%d" % (ip, port))
    print("（第一次装也可以用手机浏览器打开 http://%s:%d/SimpleMusic-latest.apk 下载）" % (ip, port))
    if not ip.startswith(("192.168.", "10.")):
        print("注意：上面地址若不是家里局域网的，请改用 ipconfig 里以太网/WLAN 的 IPv4 地址，端口不变。")
    print("Ctrl+C 停止")
    with http.server.ThreadingHTTPServer(("0.0.0.0", port), handler) as server:
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            print("\n已停止")
    return 0


if __name__ == "__main__":
    sys.exit(main())
