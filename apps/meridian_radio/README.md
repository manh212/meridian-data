# Radio Meridian (`meridian_radio`)

Gói ứng dụng `.mpk` (`type: "app"`) được chuyển đổi từ Radio 2.3.0 để chạy trọn vẹn trên khung ứng dụng chính Meridian.

## Tương thích với khung ứng dụng chính Meridian

- **Không khai báo quyền hay thành phần Android riêng**: `app/src/main/AndroidManifest.xml` chỉ giữ khai báo tối giản, toàn bộ hoạt động chạy qua:
  - `RadioPlugin` (`PluginAppHost`) → mở `RadioActivityDelegate` (`PluginActivityDelegate`) bên trong `PluginProxyActivity` (cùng tiến trình chính Meridian).
  - `RadioService` (`PluginServiceHost`) → chạy bên trong `PluginProxyService` (đã có `foregroundServiceType="mediaPlayback"`).
  - `RecordAlarmReceiver` (`PluginReceiverHost`) → nhận báo thức hẹn giờ ghi âm qua `PluginProxyReceiver`.
- **Dùng trực tiếp hạ tầng Meridian**:
  - Giọng đọc thông báo chuyển từ `android.speech.tts.TextToSpeech` sang `PluginHostBridge.speak(...)`.
  - Chia sẻ tệp ghi âm `.m4a` chuyển từ `FileProvider` riêng sang `PluginHostBridge.getUriForFile(...)`.
  - Kiểm tra quyền thông báo dùng `PluginHostBridge.hasPermission(...)`.
  - Gỡ bỏ `okhttp3` (chuyển sang `HttpURLConnection`), `androidx.core` và `media3-ui` để tránh xung đột thư viện với ứng dụng chính và thu gọn bằng R8 vào 1 tệp `classes.dex`.
- **Tích hợp lệnh nhanh & Trợ lý Meridian**:
  - 6 lệnh nhanh (`RadioQuickCommands`) khai báo trong `store-meta.json`.
  - 6 công cụ Trợ lý giọng nói (`RadioAssistantTools` cài đặt `PluginToolProvider`).

## Đóng gói trên kho `meridian-data`

Giải nén nội dung gói này vào thư mục `apps/meridian_radio/` của kho `manh212/meridian-data` (hoặc đăng lên release `plugin-sources-v1` với tên `meridian_radio-source.zip`). Workflow `.github/workflows/build-plugins.yml` sẽ tự động:
1. Sao chép `meridian-host-stubs.jar` vào `sdk/meridian-host-stubs.jar`.
2. Chạy `./gradlew assembleRelease --console=plain` (R8 tạo 1 `classes.dex` duy nhất).
3. Đóng gói `meridian_radio-<versionCode>.mpk` và cập nhật `catalog.json`.
