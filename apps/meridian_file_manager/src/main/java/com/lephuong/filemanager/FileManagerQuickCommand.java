package com.lephuong.filemanager;

import android.content.Context;
import android.os.Environment;

import com.google.android.accessibility.talkback.appstore.PluginCommandHost;

import java.io.File;

/**
 * Bộ 6 lệnh nhanh cho phép gắn trực tiếp vào cử chỉ, lệnh giọng nói hoặc Menu Meridian:
 *  - FileManagerQuickCommand: Mở Quản lý tệp
 *  - OpenRecent: Mở Tệp gần đây (7 ngày qua)
 *  - QuickSearch: Mở tìm kiếm tệp ngay
 *  - ToggleWifiShare: Bật/tắt Chép tệp qua Wi-Fi
 *  - OpenDownloads: Mở thẳng thư mục Tải xuống
 *  - ReadStorage: Đọc nhanh dung lượng bộ nhớ còn trống
 */
public final class FileManagerQuickCommand implements PluginCommandHost {

    @Override
    public String execute(Context context, String focusedText, String clipboardText) {
        return launch(context, null, null, "Đã mở Quản lý tệp");
    }

    public static final class OpenRecent implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            return launch(context, null, "recent", "Đã mở Tệp gần đây");
        }
    }

    public static final class QuickSearch implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            return launch(context, null, "search", "Đã mở tìm kiếm tệp");
        }
    }

    public static final class ToggleWifiShare implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            try {
                if (WifiShareService.running(context)) {
                    WifiShareService.stop(context);
                    return "Đã tắt Chép tệp qua Wi-Fi";
                }
                if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
                if (WifiShareService.localIp() == null) {
                    return "Điện thoại chưa kết nối Wi-Fi";
                }
                WifiShareService.start(context, Fm.internalRoot());
                return "Đã bật Chép tệp qua Wi-Fi";
            } catch (Exception e) {
                FmLog.log(context, "QuickCommand.ToggleWifi", FmLog.stack(e), false);
                return "Không đổi được trạng thái Chép qua Wi-Fi";
            }
        }
    }

    public static final class OpenDownloads implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            return openDownloads(context,
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS));
        }

        static String openDownloads(Context context, File dl) {
            if (dl == null || !dl.isDirectory() || !dl.canRead()) {
                return "Không tìm thấy hoặc không đọc được thư mục Tải xuống";
            }
            return launch(context, dl.getAbsolutePath(), null, "Đang mở thư mục Tải xuống");
        }
    }

    public static final class ReadStorage implements PluginCommandHost {
        @Override
        public String execute(Context context, String focusedText, String clipboardText) {
            try {
                StringBuilder sb = new StringBuilder();
                for (Fm.Volume v : Fm.volumes(context)) {
                    if (sb.length() > 0) sb.append(". ");
                    sb.append(v.label)
                            .append(" còn trống ")
                            .append(Fm.size(v.root.getUsableSpace()))
                            .append(" trên ")
                            .append(Fm.size(v.root.getTotalSpace()));
                }
                return sb.length() == 0 ? "Không đọc được dung lượng bộ nhớ" : sb.toString();
            } catch (Exception e) {
                return "Không đọc được dung lượng bộ nhớ";
            }
        }
    }

    private static String launch(Context context, String path, String action, String okMsg) {
        try {
            context.startActivity(FmUri.launcherIntent(context, path, action));
            return okMsg;
        } catch (Exception e) {
            FmLog.log(context, "QuickCommand", FmLog.stack(e), false);
            return "Không mở được Quản lý tệp";
        }
    }
}
