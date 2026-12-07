package vn.ghiam.cuocgoi;

final class CallInputOptions {
    static final String[] IDS = {"AUTO", "PROJECTION", "RECOGNITION", "MIC", "COMMUNICATION", "CALL", "NATIVE", "ADB", "ADB_SPLIT", "ADB_VOIP"};
    static final String[] LABELS = {
        "Tự động: nhận dạng giọng nói và micro",
        "Âm thanh thiết bị và micro: chia sẻ toàn bộ màn hình mỗi cuộc gọi",
        "Micro nhận dạng giọng nói Android",
        "Micro thông thường",
        "Micro giao tiếp giọng nói",
        "Cuộc gọi trực tiếp: cần quyền hệ thống",
        "Bộ ghi tương thích theo thiết bị",
        "ADB hoặc Shizuku: tự chọn nguồn theo cuộc gọi",
        "ADB hoặc Shizuku: thu riêng hai chiều cuộc gọi SIM",
        "ADB hoặc Shizuku: luồng phát thoại và micro cho VoIP"
    };

    static int index(String source) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(source)) return i;
        return 0;
    }

    static boolean remote(String source) {
        return "ADB".equals(source) || "ADB_SPLIT".equals(source) || "ADB_VOIP".equals(source);
    }

    static int remoteSource(String source, int audioMode) {
        if ("ADB_SPLIT".equals(source)) return 1001;
        if ("ADB_VOIP".equals(source) || audioMode == 3) return 1002;
        return 4;
    }
}
