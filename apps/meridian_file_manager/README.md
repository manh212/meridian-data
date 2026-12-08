# Quản lý tệp Meridian (`meridian_file_manager`)

Mã nguồn gói plugin `.mpk` cho Kho ứng dụng Meridian (`meridian-data/apps/meridian_file_manager/`).

## Những nâng cấp đã hoàn thành
1. **Kiến trúc plugin `.mpk` chuẩn Meridian**:
   - `FileManagerPlugin` triển khai `PluginAppHost`, bọc `FileActivity` (đã chuyển từ `extends Activity` sang `extends ContextWrapper`).
   - `FileManagerServiceHost` triển khai `PluginServiceHost`, ghép kênh (`multiplex`) cho cả `FileOpService` (sao chép/di chuyển/nén nền) và `WifiShareService` (máy chủ chép tệp qua Wi-Fi) chạy chung trong `PluginProxyService` của Meridian.
   - `FmUri` thay thế hoàn toàn `FmProvider`, dùng chung `androidx.core.content.FileProvider` (`${applicationId}.providers.FileProvider`) của Meridian.
   - `FmLog` thay thế `FmInit`, bỏ `Thread.setDefaultUncaughtExceptionHandler` để không chiếm quyền bắt crash của trình đọc màn hình.
2. **Tối ưu trợ năng & tương thích Meridian**:
   - Thêm `CollectionInfo` cho `ListView`, `CollectionItemInfo` và `StateDescription` (API 30+) cho từng dòng danh sách.
   - Thêm `setAccessibilityPaneTitle` (API 28+) khi chuyển thư mục và khóa `focusRestorePending` chống nhảy tiêu điểm.
   - Gỡ bỏ `ShortcutManager.setDynamicShortcuts()` để không ghi đè lối tắt của Meridian; chuyển `shortcutIntent()` trỏ về `PluginAppActivity` với `plugin_id=meridian_file_manager`.
   - Thêm lối tắt nhanh tới thư mục `Bản ghi âm Meridian` (`Recordings/Meridian` hoặc `Meridian/Recordings`).
   - Định tuyến phím tắt bàn phím ngoài qua `onKeyDown` của `PluginAppHost`.
3. **Tích hợp hệ sinh thái Meridian**:
   - `FileManagerQuickCommand` (`PluginCommandHost`): gắn lệnh mở nhanh Quản lý tệp vào cử chỉ hoặc danh sách lệnh Meridian.
   - `AssistantTools` (`PluginToolProvider`): cung cấp 6 công cụ cho Trợ lý giọng nói Meridian (`fm_search_files`, `fm_list_dir`, `fm_storage_info`, `fm_delete_to_trash`, `fm_open_folder`, `fm_wifi_share`).
4. **Đã giữ nguyên toàn bộ bản vá lỗi & bảo mật trước đó**:
   - Sửa lỗi treo `WifiShareService`, chống Path Traversal khi tải lên/tải xuống qua Wi-Fi, sửa lọc ký tự đặc biệt trong tên tệp, bảo vệ `Zip Slip` trong `FmZip`/`FmArchive`, đóng luồng an toàn trong `FmApk`/`FmViewers`/`FmSound`/`FileOps`.

## Cách đóng gói `.mpk`
Đặt thư mục này vào `meridian-data/apps/meridian_file_manager/` và chạy:
```bash
ANDROID_HOME=/path/to/android-sdk VERSION_CODE=1 VERSION_NAME=1.0.0 \
  ./build_mpk.sh /path/to/meridian-host-stubs.jar
```
