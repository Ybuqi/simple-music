# 简听 SimpleMusic

**中文** | [English](README.en.md)

为 Android 2.3.5（API 10）老手机（如 BROR S9）开发的极简本地音乐播放器。
纯 Java、零第三方依赖、不用 AndroidX，UI 纯代码构建，APK 约 110 KB。

包名：`com.kenji.simplemusic`，minSdkVersion=10，targetSdkVersion=10。
当前版本：v0.20（versionCode 20）。

## 功能

- 歌曲扫描与缓存：首次打开全量扫描内存卡（外置存储）递归查找
  `.mp3` / `.m4a` / `.ogg` / `.wav` 并缓存列表，之后打开直接读缓存不再扫描；
  新增/删除歌曲后，点歌曲页或「我的」页的「扫描」手动更新，可全量扫描，
  也可选择某个文件夹扫描（合并更新，只刷新该文件夹、其他歌曲保留）。
  扫描跳过隐藏目录和根目录 `Android` 文件夹，后台扫描并显示进度。
  后台提取 ID3 歌名/歌手/时长并缓存，文件名也支持「歌手 - 歌名」格式。
- 底部页签「歌曲 / 歌单 / 我的」+ 常驻迷你播放条；点歌曲进入正在播放页，
  点封面在封面与歌词之间切换，可查看播放队列、收藏（我喜欢）、添加到歌单。
- 自定义歌单：新建 / 重命名 / 删除、播放全部、长按歌曲添加；另有
  「我喜欢」「最近播放」。歌曲页支持搜索过滤。
- 批量加入歌单：歌曲页和歌单详情页点「多选」（或长按歌曲选「批量选择」）
  可勾选多首、全选（搜索时只选搜索结果），一次加入某个歌单或新建歌单，
  已在歌单里的自动跳过；歌单详情页点「添加歌曲」可从全部歌曲里批量勾选
  加入当前歌单，已添加的会标出来不能重复勾。
- 播放控制：播放/暂停、上一首/下一首、进度条拖动、当前/总时长、
  顺序 / 单曲循环 / 随机三种模式。
- 歌词：读取与 MP3 同目录同名的 `.lrc` 文件，支持 `[mm:ss]`、`[mm:ss.xx]`、
  一行多个时间戳和 `[offset:]`；编码先按 UTF-8、失败回退 GB18030/GBK；
  带时间戳的同步高亮并自动滚动，无时间戳的纯文本歌词静态全文显示、手动滚动。
- 后台播放：Service 持有 MediaPlayer，旧版通知栏（API 10 写法），
  点通知回到播放界面；WakeLock 保熄屏播放；申请音频焦点，
  来电/其他应用抢占时暂停。
- 记住上次播放的歌曲、进度和播放模式，下次打开恢复（不自动播放）。
- 局域网更新：「我的 → 局域网更新」，从同一 WiFi 下的电脑下载新版覆盖安装
  （见下方说明）。联网权限仅用于此功能。

## 安装方法

1. 把 APK（如 `SimpleMusic-v0.20.apk`）拷到手机内存卡里。
2. 手机上打开「设置 → 应用程序」，勾选「未知来源」。
3. 用文件管理器点这个 APK 安装。

## 歌词用法

把歌词文件改成和歌曲同名、放在同一文件夹，例如：

```
内存卡/Music/林俊杰 - 美人鱼.mp3
内存卡/Music/林俊杰 - 美人鱼.lrc
```

## 已知限制

- 只扫描内存卡（系统认定的外置存储目录），请把歌曲放到内存卡。
- 不支持 FLAC / APE 等格式（老 CPU 解码也吃力），以 MP3 为主。
- 拔耳机不会自动暂停（Android 2.3 没有可靠的系统通知机制可供本应用使用）。
- 通知栏只有点击回到界面，没有上一首/暂停等按钮（API 10 通知不支持按钮）。
- 界面符号只使用 Android 2.3.5 字体确认存在的字形，避免方框乱码。

## 构建

需要 JDK 17 和 Android SDK（platform android-19 的 android.jar + build-tools 34）。
官方仓库已无 android-10 平台包，故用 android-19 的 android.jar 编译，
源码严格只使用 API≤10 的 API，Manifest 声明 min/target=10。

```bash
./build.sh
```

脚本默认使用同级目录 `../toolchain/jdk17` 和 `../toolchain/android-sdk`，
可用环境变量 `JAVA_HOME` / `ANDROID_HOME` 覆盖。构建流程：
javac（-source 7 -target 7）→ d8 --min-api 10 → aapt2 compile/link →
加入 classes.dex → zipalign → apksigner 只启用 v1 签名
（Android 2.3.5 只认 v1 签名）。

签名使用自生成的 debug 密钥（`debug.keystore`，不入库），
首次构建时自动生成。注意：如果换一台机器重新构建生成了新密钥，
新 APK 无法覆盖安装旧版，需先卸载旧版。

## 源码结构

- `src/com/kenji/simplemusic/MainActivity.java` — 主界面（歌曲/歌单/我的、正在播放、扫描）
- `src/com/kenji/simplemusic/MusicService.java` — 后台播放服务
- `src/com/kenji/simplemusic/LrcParser.java` — LRC 歌词解析
- `src/com/kenji/simplemusic/PlaylistStore.java` — 自定义歌单存储
- `src/com/kenji/simplemusic/SongCache.java` — 歌曲列表缓存（首次扫描后保存，打开直接读）
- `src/com/kenji/simplemusic/LanUpdater.java` — 局域网更新
- `src/com/kenji/simplemusic/Song.java` — 歌曲模型
- `tools/serve_update.py` — 电脑端更新服务器脚本
- `AndroidManifest.xml`、`res/drawable-*/ic_launcher.png`（图标）、`build.sh`

## 局域网更新（v0.3 起）

不用再拷内存卡。电脑和手机连同一 WiFi，电脑上运行（需 Python 3）：

```bash
python3 tools/serve_update.py SimpleMusic-v0.20.apk 20 0.20 "更新说明"
```

手机打开简听，进「我的 → 局域网更新」，填脚本打印出的电脑地址
（如 `192.168.1.10:8000`，会记住），即可检查版本、下载并调起安装。
覆盖安装时系统会校验新 APK 与旧版同签名。

第一次安装也可以走局域网：电脑运行上面的脚本后，手机浏览器打开
`http://电脑IP:8000/SimpleMusic-latest.apk` 下载安装（需已开启「未知来源」）。

注：Android 2.3.5 不支持 TLS 1.2，无法直接从 Gitee 等 HTTPS 站点在线更新，
故更新走局域网明文 HTTP。文件互传功能已拆为独立应用「简传」。
