package vn.ghiam.cuocgoi;

final class CallInputOptions {
    static final String[] IDS = {"AUTO", "PROJECTION", "RECOGNITION", "MIC", "COMMUNICATION", "CALL", "NATIVE", "ADB", "ADB_SPLIT", "ADB_VOIP"};
    static final String[] LABELS = {
        "Tự động tìm đường thu hai chiều, dự phòng bằng micro",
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

    static final String SPEAKER_KEY = "auto_call_speaker";
    static final int ASK = 0, ALLOW = 1, NEVER = 2;
    static final String[] SPEAKER_LABELS = {"Hỏi một lần", "Tự động bật", "Không bật"};

    static int speakerPolicy(int choice, boolean active, boolean earpiece, boolean direct) {
        if (!active || !earpiece || direct) return NEVER;
        return choice == ASK || choice == ALLOW ? choice : NEVER;
    }

    static int[] candidates(boolean cellular, boolean privileged) {
        if (cellular && privileged) return new int[]{4, 3, 6, 1, 7};
        return new int[]{6, 1, 7};
    }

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
