# 简听 v0.5

为 Android 2.3.5（API 10）老手机（如 BROR S9）开发的极简本地音乐播放器。
纯 Java、零第三方依赖、不用 AndroidX，UI 纯代码构建，APK 约 61 KB。

包名：`com.kenji.simplemusic`，minSdkVersion=10，targetSdkVersion=10。

## 功能

- 扫描内存卡（外置存储）递归查找 `.mp3` / `.m4a` / `.ogg` / `.wav`，
  跳过隐藏目录和根目录 `Android` 文件夹，深度上限 10 层、歌曲上限 5000 首，
  后台线程扫描并显示进度。歌名/歌手由文件名解析（支持「歌手 - 歌名」格式）。
- 歌单列表：点击播放、当前曲目高亮、顶部搜索过滤、「重新扫描」按钮。
- 播放控制：播放/暂停、上一首/下一首、进度条拖动、当前/总时长、
  顺序 / 单曲循环 / 随机三种模式，播完自动下一首（顺序模式播完最后一首停止）。
- 歌词：读取与 MP3 同目录同名的 `.lrc` 文件，支持 `[mm:ss]`、`[mm:ss.xx]`、
  一行多个时间戳和 `[offset:]`；编码先按 UTF-8、失败回退 GB18030/GBK；
  播放时同步高亮当前行并自动滚动。
- 后台播放：Service 持有 MediaPlayer，旧版通知栏（API 10 写法），
  点通知回到播放界面；WakeLock 保熄屏播放；申请音频焦点，
  来电/其他应用抢占时暂停，焦点回来自动恢复（瞬时失去时）。
- 记住上次播放的歌曲、进度和播放模式，下次打开恢复（不自动播放）。
- 权限只有 `WRITE_EXTERNAL_STORAGE`（读内存卡）和 `WAKE_LOCK`，无联网权限。

## 安装方法

1. 把 `简听-v0.3.apk` 拷到手机内存卡里。
2. 手机上打开「设置 → 应用程序」，勾选「未知来源」。
3. 用文件管理器点这个 APK 安装。

## 歌词用法

把歌词文件改成和歌曲同名、放在同一文件夹，例如：

```
内存卡/Music/林俊杰 - 美人鱼.mp3
内存卡/Music/林俊杰 - 美人鱼.lrc
```

播放时点顶部「歌词」页签即可看到同步滚动的歌词。
没有歌词文件时会显示「暂无歌词」提示。

歌曲建议按「歌手 - 歌名.mp3」命名，列表里歌手和歌名会分开显示；
直接用歌名命名也可以。

## 已知限制

- 只扫描内存卡（系统认定的外置存储目录），手机内置存储里的歌扫不到，
  请把歌曲放到内存卡。
- 不读 MP3 内嵌标签（ID3）里的歌名/歌手/歌词，只认文件名和同名 `.lrc`。
- 不支持 FLAC / APE 等格式（老 CPU 解码也吃力），以 MP3 为主。
- 拔耳机不会自动暂停（Android 2.3 没有可靠的系统通知机制可供本应用使用）。
- 通知栏只有点击回到界面，没有上一首/暂停等按钮（API 10 通知不支持按钮）。
- 未在真机上验证：安装、播放、歌词同步、后台保活都需在 BROR S9 上实测。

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

签名使用自生成的 debug 密钥（`debug.keystore`，密码 `android`），
首次构建时自动生成。注意：如果换一台机器重新构建生成了新密钥，
新 APK 无法覆盖安装旧版，需先卸载旧版。

## 源码结构

- `src/com/kenji/simplemusic/MainActivity.java` — 主界面（歌单/歌词/播放控制、扫描）
- `src/com/kenji/simplemusic/MusicService.java` — 后台播放服务
- `src/com/kenji/simplemusic/LrcParser.java` — LRC 歌词解析
- `src/com/kenji/simplemusic/Song.java` — 歌曲模型（文件名解析、同名歌词定位）
- `AndroidManifest.xml`、`res/drawable-*/ic_launcher.png`（图标）、`build.sh`

## 局域网更新（v0.3 起）

不用再拷内存卡。电脑和手机连同一 WiFi，电脑上运行（需 Python 3）：

```bash
python3 tools/serve_update.py SimpleMusic-v0.3.apk 3 0.3 "更新说明"
```

手机打开简听，点右上角「更新」，填脚本打印出的电脑地址（如 `192.168.1.10:8000`，会记住），即可检查版本、下载并调起安装。覆盖安装时系统会校验新 APK 与旧版同签名。

第一次装 v0.3 也可以走局域网：电脑运行上面的脚本后，手机浏览器打开 `http://电脑IP:8000/SimpleMusic-latest.apk` 下载安装（需已开启「未知来源」）。

- v0.4：无时间戳的纯文本 .lrc 也能显示（静态全文、手动滚动；带时间戳的仍同步高亮）。

- v0.5：自定义歌单（「歌单」页签新建/重命名/删除歌单，长按歌曲添加到歌单，歌单内播放全部/移除歌曲，返回键回歌单列表）。
