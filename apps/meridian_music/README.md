# Meridian Music (`meridian_music`)

Trình phát nhạc chuyên sâu tích hợp vào Kho ứng dụng Meridian dưới dạng gói `.mpk`, sử dụng hoàn toàn hệ thống quyền và dịch vụ chạy nền của Meridian Host:

- `MusicPlugin` (`PluginAppHost`): điểm vào ứng dụng và 4 lệnh nhanh hệ thống (`TogglePlayback`, `NextTrack`, `PrevTrack`, `StopPlayback`).
- `MusicActivity` (`MmBase` / `PluginActivityHost`): chạy trong `PluginProxyActivity`, kiểm tra và xin quyền bộ nhớ/thông báo qua `PluginHostBridge.hasPermission` và `host.requestPermissions`.
- `MusicService` (`PluginServiceHost`): chạy trong `PluginProxyService` (`foregroundServiceType="mediaPlayback"`), dùng kênh thông báo riêng `meridian_music_playback` và ID `17101`.
- Thư viện giải mã FFmpeg (`libs/ffmpeg-mediaplayer-core.jar` + `src/main/jniLibs/arm64-v8a/*.so`) được đóng gói trực tiếp vào `.mpk` và nạp tự động bởi `PluginManager`.
