# Meridian Music (`meridian_music`)

Trình phát nhạc chuyên sâu tích hợp vào Kho ứng dụng Meridian dưới dạng gói `.mpk`, sử dụng hoàn toàn hệ thống quyền và dịch vụ chạy nền của Meridian Host:

- `MusicPlugin` (`PluginAppHost`): điểm vào ứng dụng và 4 lệnh nhanh hệ thống (`TogglePlayback`, `NextTrack`, `PrevTrack`, `StopPlayback`).
- `MusicActivity` (`MmBase` / `PluginActivityHost`): chạy trong `PluginProxyActivity`, kiểm tra và xin quyền bộ nhớ/thông báo qua `PluginHostBridge.hasPermission` và `host.requestPermissions`.
- `MusicService` (`PluginServiceHost`): chạy trong `MusicPlaybackService` (`foregroundServiceType="mediaPlayback"`, cùng tiến trình với Meridian); chỉ host cũ mới dùng `PluginProxyService`, dùng kênh thông báo riêng `meridian_music_playback` và ID `17101`.
- Thư viện giải mã FFmpeg (`libs/ffmpeg-mediaplayer-core.jar` + `src/main/jniLibs/arm64-v8a/*.so`) được đóng gói trực tiếp vào `.mpk` và nạp tự động bởi `PluginManager`.

## 1.2.5: spatial bridge and legacy reproducer

The host's internal spatial activity and MediaPlayer adapter must both be present. Older
hosts retain the legacy controls and can play previously separated tracks. New
separations always use the original host registry and engine. A host with no
matching spatialContract() must be updated to separate a new song. Only original
model files matching a registry SHA-256 and byte count are accepted. The full editor handles multi-source scenes; its exported
files can be returned to the existing queue. Only Full Mix and BRIR directly process
a local single song. Existing application data is not removed.

The MPK requires its own FFmpeg 4.2.2 libraries, not FFmpegKit from the host.
The native wrappers use FFmpegMediaPlayer 1.0.5 (William Seemann, Apache-2.0)
and SDL 2.0.4 (Sam Lantinga, zlib) from the exact tree below, with a 16 KiB link
and the Android NDK native-window header supplied when compiling SDL_egl.c.
The existing FFmpeg shared objects, OpenSSL and the Java wrapper are unchanged.
Build on Linux x86_64 with a pristine checkout and NDK 27.3.13750724:

    src=$(mktemp -d)
    git clone --filter=blob:none --no-checkout https://github.com/wseemann/FFmpegMediaPlayer.git "$src/upstream"
    git -C "$src/upstream" sparse-checkout set native/src/main/jni/player native/src/main/jni/SDL/src native/src/main/jni/SDL/include native/src/main/jni/ffmpeg/ffmpeg/arm64-v8a/include
    git -C "$src/upstream" checkout --detach 788ca8bbd30c0d6dfcd05b7b00c5f72219318366
    python3 rebuild-legacy-player.py "$ANDROID_HOME/ndk/27.3.13750724" src/main/jniLibs/arm64-v8a "$src/build" "$src/upstream"
    for name in libSDL2.so libffmpeg_mediaplayer_jni.so; do cmp "$src/build/$name" "src/main/jniLibs/arm64-v8a/$name"; done

Source: https://github.com/wseemann/FFmpegMediaPlayer/tree/788ca8bbd30c0d6dfcd05b7b00c5f72219318366
