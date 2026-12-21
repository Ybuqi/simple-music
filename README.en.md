# SimpleMusic （简听）

[中文](README.md) | **English**

A minimalist local music player built for old Android 2.3.5 (API 10) phones
(such as the BROR S9). Pure Java, zero third-party dependencies, no AndroidX,
UI built entirely in code, APK about 110 KB.

Package: `com.kenji.simplemusic`, minSdkVersion=10, targetSdkVersion=10.
Current version: v0.20 (versionCode 20).

## Features

- Song scanning and caching: the first launch scans the whole SD card
  (external storage) recursively for `.mp3` / `.m4a` / `.ogg` / `.wav` and
  caches the list; later launches load the cache without rescanning. After
  adding or removing songs, tap Scan on the Songs or Mine page to refresh
  manually — either a full scan or a chosen-folder scan (merge update: only
  that folder is refreshed, other songs are kept). Hidden folders and the
  root `Android` folder are skipped, with background scanning and progress.
  ID3 title/artist/duration are extracted in the background and cached;
  "Artist - Title" filenames are also supported.
- Bottom tabs (Songs / Playlists / Mine) plus a persistent mini player.
  Tap a song for the now-playing page; tap the cover to switch between
  cover and lyrics; view the play queue, favorite songs, add to playlists.
- Custom playlists: create / rename / delete, play all, long-press a song
  to add it; plus Favorites and Recently Played. Search filter on the
  Songs page.
- Batch add to playlists: tap Multi-select on the Songs page or a playlist
  detail page (or long-press a song and choose Batch select) to check many
  songs at once — Select all covers just the search results when searching —
  and add them to a playlist or a new one, skipping songs already in it.
  On a playlist detail page, Add songs lets you batch-pick from all songs
  into the current playlist; songs already added are marked and cannot be
  checked again.
- Playback controls: play/pause, previous/next, seek bar, elapsed/total
  time, sequential / repeat-one / shuffle modes.
- Lyrics: reads the same-named `.lrc` file next to the MP3, supporting
  `[mm:ss]`, `[mm:ss.xx]`, multiple timestamps per line and `[offset:]`;
  UTF-8 first with GB18030/GBK fallback. Timestamped lyrics highlight and
  auto-scroll in sync; plain-text lyrics without timestamps are shown in
  full with manual scrolling.
- Background playback: a Service holds the MediaPlayer, old-style
  notification (API 10), tap to return to the player; WakeLock keeps
  playing with the screen off; audio focus handling pauses on calls or
  when another app takes focus.
- Remembers the last song, position and play mode; restored on next
  launch (no auto-play).
- LAN update: "Mine → LAN Update" downloads a new version from a computer
  on the same WiFi and installs it over the old one (see below). The
  INTERNET permission is used only for this.

## Installation

1. Copy the APK (e.g. `SimpleMusic-v0.20.apk`) to the phone's SD card.
2. On the phone, enable "Settings → Applications → Unknown sources".
3. Tap the APK in a file manager to install.

## Lyrics

Name the lyrics file exactly like the song and put it in the same folder:

```
SD card/Music/JJ Lin - Mermaid.mp3
SD card/Music/JJ Lin - Mermaid.lrc
```

## Known limitations

- Only scans the SD card (the system's external storage directory); put
  your songs there.
- No FLAC / APE support (old CPUs struggle to decode them anyway); MP3
  is the main format.
- Unplugging earphones does not auto-pause (Android 2.3 has no reliable
  system notification mechanism for this).
- The notification only opens the app; no previous/pause buttons
  (API 10 notifications don't support actions).
- UI symbols use only glyphs confirmed to exist in the Android 2.3.5
  font, avoiding tofu boxes.

## Building

Requires JDK 17 and the Android SDK (platform android-19 android.jar +
build-tools 34). The official repository no longer ships the android-10
platform, so it compiles against the android-19 android.jar while the
source strictly uses API ≤ 10 and the manifest declares min/target=10.

```bash
./build.sh
```

The script defaults to `../toolchain/jdk17` and `../toolchain/android-sdk`
next to the project; override with `JAVA_HOME` / `ANDROID_HOME`. Pipeline:
javac (-source 7 -target 7) → d8 --min-api 10 → aapt2 compile/link →
add classes.dex → zipalign → apksigner with v1 signing only
(Android 2.3.5 only understands v1 signatures).

Signing uses a self-generated debug key (`debug.keystore`, not in the
repo), created on first build. Note: if you rebuild on another machine
and a new key is generated, the new APK cannot install over the old one;
uninstall the old version first.

## Source layout

- `src/com/kenji/simplemusic/MainActivity.java` — main UI (songs/playlists/mine, now playing, scanning)
- `src/com/kenji/simplemusic/MusicService.java` — background playback service
- `src/com/kenji/simplemusic/LrcParser.java` — LRC lyrics parser
- `src/com/kenji/simplemusic/PlaylistStore.java` — custom playlist storage
- `src/com/kenji/simplemusic/SongCache.java` — song list cache (saved after first scan, loaded on launch)
- `src/com/kenji/simplemusic/LanUpdater.java` — LAN update
- `src/com/kenji/simplemusic/Song.java` — song model
- `tools/serve_update.py` — update server script for the computer
- `AndroidManifest.xml`, `res/drawable-*/ic_launcher.png` (icon), `build.sh`

## LAN update (since v0.3)

No more copying to the SD card. Connect the computer and phone to the
same WiFi and run on the computer (Python 3 required):

```bash
python3 tools/serve_update.py SimpleMusic-v0.20.apk 20 0.20 "release notes"
```

Open SimpleMusic on the phone, go to "Mine → LAN Update", enter the
computer address printed by the script (e.g. `192.168.1.10:8000`, it is
remembered), then check, download and install. Android verifies the new
APK is signed with the same key for overlay installs.

First-time install can also go over LAN: after running the script, open
`http://<computer-IP>:8000/SimpleMusic-latest.apk` in the phone browser
("Unknown sources" must be enabled).

Note: Android 2.3.5 does not support TLS 1.2, so it cannot update
directly from HTTPS sites such as Gitee/GitHub; updates use plain HTTP
over the LAN instead. File transfer lives in the companion app
SimpleTransfer （简传）.
