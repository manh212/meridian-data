package vn.ghiam.cuocgoi;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.os.Build;
import android.os.SystemClock;
import java.util.Arrays;

final class AudioDiagnostics {
    private final String role;
    private final AudioSignalStats signal = new AudioSignalStats();
    private long lastReport;
    private boolean reporting;

    AudioDiagnostics(String role) {
        this.role = role;
    }

    void read(byte[] pcm, int count, AudioRecord record) {
        if (!DebugJournal.enabled()) {
            signal.reset();
            reporting = false;
            return;
        }
        signal.add(pcm, count);
        long now = SystemClock.elapsedRealtime();
        if (reporting && now - lastReport < 5000) return;
        reporting = true;
        lastReport = now;
        String state = "";
        try {
            if (record != null) {
                state = "; state=" + record.getRecordingState() + "; rate=" + record.getSampleRate()
                        + "; input_type=" + deviceType(record.getRoutedDevice());
                if (Build.VERSION.SDK_INT >= 29) {
                    AudioRecordingConfiguration configuration = record.getActiveRecordingConfiguration();
                    state += "; silenced=" + (configuration == null ? "unknown"
                            : Boolean.toString(configuration.isClientSilenced()));
                }
            }
        } catch (RuntimeException error) {
            state += "; state_error=" + error.getClass().getSimpleName();
        }
        DebugJournal.event("audio.input", "role=" + role + "; read=" + count + "; "
                + signal.summary() + state + "; " + environment(DebugJournal.context()));
        signal.reset();
    }

    static AudioInputs.Input observe(AudioInputs.Input input, String role, AudioRecord record) {
        AudioDiagnostics diagnostics = new AudioDiagnostics(role);
        return new AudioInputs.Input() {
            public int read(byte[] pcm) throws Exception {
                int count = input.read(pcm);
                diagnostics.read(pcm, count, record);
                return count;
            }
            public void stop() { input.stop(); }
            public void close() { input.close(); }
            public int sampleRate() { return input.sampleRate(); }
            public boolean directCall() { return input.directCall(); }
            public String label() { return input.label(); }
        };
    }

    static String settings(Context context) {
        SharedPreferences preferences = context.getSharedPreferences("recorder", 0);
        String source = preferences.getString("source", "AUTO");
        if (!Arrays.asList(CallInputOptions.IDS).contains(source)) source = "UNKNOWN";
        return "call_source=" + source + "; audio_source_type="
                + preferences.getInt("audio_source_type", 0) + "; mic_source="
                + preferences.getInt("mic_source", 1) + "; " + environment(context);
    }

    private static int deviceType(AudioDeviceInfo device) {
        return device == null ? 0 : device.getType();
    }

    static String environment(Context context) {
        if (context == null) return "audio_environment=unavailable";
        try {
            AudioManager manager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            if (manager == null) return "audio_environment=unavailable";
            String result = "audio_mode=" + manager.getMode() + "; mic_muted=" + manager.isMicrophoneMute();
            if (Build.VERSION.SDK_INT >= 31) {
                result += "; communication_output_type=" + deviceType(manager.getCommunicationDevice());
            } else {
                result += "; speaker=" + manager.isSpeakerphoneOn() + "; bluetooth_sco=" + manager.isBluetoothScoOn();
            }
            return result;
        } catch (RuntimeException error) {
            return "audio_environment_error=" + error.getClass().getSimpleName();
        }
    }
}
