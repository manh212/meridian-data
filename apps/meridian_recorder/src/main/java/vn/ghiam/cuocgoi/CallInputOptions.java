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

    static int[] directSources(boolean cellular, boolean privileged) {
        return cellular && privileged ? new int[]{4, 3} : new int[0];
    }

    // The WAV header is fixed for the session, including time spent on the earpiece.
    static int[] microphoneRates() { return new int[]{48000, 44100, 16000}; }
    static final int MIC = 1, NATIVE_MIC = -1;

    interface Stream {
        void stop();
        void close();
    }

    interface Opener<T extends Stream> {
        T open(int source, int rate, boolean speaker) throws java.io.IOException;
    }

    /** Only the capture worker changes streams. Stop may arrive while Android is probing. */
    static final class AutoMic<T extends Stream> {
        private final Opener<T> opener;
        private volatile T current;
        private volatile boolean stopped;
        private int source, rate;
        private boolean speaker, lastRoute;

        AutoMic(Opener<T> opener, boolean loud) throws java.io.IOException {
            this.opener = opener;
            for (int hz : microphoneRates()) {
                if (select(loud, hz)) return;
            }
            if (loud) throw new java.io.IOException("Không mở được micro cho loa ngoài");
            install(NATIVE_MIC, 16000, false);
        }

        private boolean select(boolean loud, int hz) throws java.io.IOException {
            for (int candidate : loud ? new int[]{MIC} : new int[]{6, MIC, 7}) {
                if (stopped) return false;
                try {
                    install(candidate, hz, loud);
                    return true;
                } catch (java.io.IOException unavailable) {
                    // The opener logs and releases each rejected Android source.
                }
            }
            return false;
        }

        private void install(int id, int hz, boolean loud) throws java.io.IOException {
            T next = opener.open(id, hz, loud);
            synchronized (this) {
                if (!stopped) {
                    current = next;
                    source = id;
                    rate = hz;
                    speaker = lastRoute = loud;
                    return;
                }
            }
            next.close();
        }

        boolean route(boolean loud) throws java.io.IOException {
            if (stopped || loud == lastRoute) return false;
            lastRoute = loud;
            if (speaker == loud) return false;
            // Avoid competing AudioRecord clients. Release before opening the next source.
            close();
            if (!select(loud, rate) && !stopped) {
                install(source, rate, speaker);
                lastRoute = loud; // Do not reopen on every buffer after a rejected change.
            }
            return !stopped;
        }

        synchronized void stop() {
            stopped = true;
            if (current != null) current.stop();
        }

        void close() {
            T previous;
            synchronized (this) {
                previous = current;
                current = null;
            }
            if (previous != null) previous.close();
        }

        T input() { return current; }
        boolean speaker() { return speaker; }
        int rate() { return rate; }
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
