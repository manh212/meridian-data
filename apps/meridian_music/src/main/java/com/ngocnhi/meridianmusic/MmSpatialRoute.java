package com.ngocnhi.meridianmusic;

/** Admission for the original host effects; never treats an online ID or URL as decoded media. */
final class MmSpatialRoute {
    private MmSpatialRoute() {}

    static boolean requiresCompleteCopy(String mode) {
        return "FULL_MIX".equals(mode) || "BRIR_ROOM".equals(mode) || "MULTI_LAYER".equals(mode)
                || "MULTI_SPEAKER".equals(mode) || "ENVIRONMENT_3D".equals(mode);
    }

    static boolean buffer(boolean global, boolean enabled, String mode, boolean online) {
        return global && enabled && online && requiresCompleteCopy(mode);
    }

    static boolean completeSource(String source) {
        return source != null && (source.startsWith("/") || source.startsWith("content://"));
    }

    static String notice(String reason) {
        if (reason == null) return "";
        switch (reason) {
            case "source_unavailable": return "Không mở được nguồn nhạc trực tuyến.";
            case "buffer_unsupported": return "Luồng này không hỗ trợ đệm cả bài cho hiệu ứng. Đang phát thường.";
            case "buffer_limit": return "Bài này vượt giới hạn khối lượng hoặc thời gian đệm. Đang phát thường.";
            case "buffer_failed": return "Không đệm đủ bài cho hiệu ứng. Đang phát thường.";
            case "waiting_stems": return "Bài hiện tại chưa có lớp nhạc phù hợp. Đang phát thường.";
            case "brir_unavailable": return "Không nạp được dữ liệu phòng BRIR. Đang phát thường.";
            case "hrtf_unavailable": return "Không nạp được dữ liệu HRTF. Đang phát thường.";
            case "speaker_source": return "Không giải mã được nguồn cho Phòng nhiều loa. Đang phát thường.";
            case "stem_source": return "Không nạp được lớp nhạc đã tách. Đang phát thường.";
            case "room_unavailable": return "Không tìm thấy cấu hình Phòng ảo. Đang phát thường.";
            case "room_source": return "Không giải mã được bài cho Phòng ảo. Đang phát thường.";
            case "room_native": return "Bộ xử lý Phòng ảo chưa mở được. Đang phát thường.";
            case "room_output": return "Đầu ra Phòng ảo không phát được. Đang phát thường.";
            case "room_timeout": return "Phòng ảo nạp âm thanh quá lâu. Đang phát thường.";
            case "effect_timeout": return "Hiệu ứng nạp âm thanh quá lâu. Đang phát thường.";
            case "effect_source": return "Không giải mã được bài cho hiệu ứng. Đang phát thường.";
            case "effect_output": return "Không phát được với hiệu ứng đã chọn. Đang phát thường.";
            default: return "";
        }
    }
}
