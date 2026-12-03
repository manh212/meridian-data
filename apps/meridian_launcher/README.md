# Meridian Launcher Plugin (`.mpk`)

Dự án plugin `.mpk` chuyển đổi từ `MERIDIAN Launcher.zip` để chạy trên host `MeridianLauncherActivity` / `MeridianLauncherHost` của Meridian (mô hình giống `vnspeak_tts`).

## Cách biên dịch ra `meridian_launcher.mpk`

1. Tải `meridian-host-stubs.jar` từ release `host-sdk-v1` trên `manh212/meridian-data`.
2. Đảm bảo đã cài Android SDK (`ANDROID_HOME`) và JDK 17+.
3. Chạy:
   ```bash
   ./build_mpk.sh /duong/dan/toi/meridian-host-stubs.jar
   ```
4. Tệp `meridian_launcher.mpk` sinh ra dùng `id: "meridian_launcher"`, `type: "app"` và yêu cầu Meridian hỗ trợ API 11. Biên dịch với JAR của bản Meridian hỗ trợ API 11.

GitHub Actions biên dịch từ thư mục này và đăng tệp MPK có số phiên bản cùng mã nguồn ZIP vào release `plugins-v1`.
