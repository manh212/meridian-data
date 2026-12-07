package vn.ghiam.cuocgoi;

import com.google.android.libraries.accessibility.utils.log.LogUtils;
import java.util.Arrays;

public final class RecorderDiagnosticsTest {
    private static int passed;

    public static void main(String[] args) {
        journalFollowsOnlyTheHostSwitch();
        exceptionMessagesAreNotExported();
        disabledLoggingDoesNotRetainEvents();
        enabledEventsSurviveDisablingForExport();
        identifiersAndPathsAreRedacted();
        multilineEventsCannotForgeLogEntries();
        oldestEventsAreEvictedWithinTheLimit();
        oversizedEventsStayWithinTheLimit();
        silentPcmDiffersFromNoSamples();
        fullScaleSignedSamplesDoNotOverflowOrChangeAudio();
        sourcesHaveIndependentSignalStatistics();
        partialReadsDoNotIncludeOldBufferContents();
        System.out.println("Recorder diagnostics: " + passed + " tests passed");
    }

    private static void journalFollowsOnlyTheHostSwitch() {
        LogUtils.entries.clear();
        LogUtils.setEnabled(false);
        DebugJournal.event("host.disabled", "ignored");
        equal(0, LogUtils.entries.size());
        require(!DebugJournal.enabled());
        LogUtils.setEnabled(true);
        DebugJournal.event("host.enabled", "source=6");
        equal(1, LogUtils.entries.size());
        require(DebugJournal.enabled());
        require(LogUtils.entries.get(0).contains("MeridianRecorder"));
        String retained = DebugJournal.diagnostics();
        require(retained.contains("host.enabled source=6"));
        LogUtils.setEnabled(false);
        DebugJournal.event("host.disabled.again", "ignored");
        equal(1, LogUtils.entries.size());
        equal(retained, DebugJournal.diagnostics());
        passed++;
    }

    private static void exceptionMessagesAreNotExported() {
        LogUtils.setEnabled(true);
        DebugJournal.failure("capture", new IllegalStateException("Private caller name and filename"));
        String retained = DebugJournal.diagnostics();
        require(retained.contains("error.capture java.lang.IllegalStateException"));
        require(!retained.contains("Private caller name and filename"));
        LogUtils.setEnabled(false);
        passed++;
    }

    private static void disabledLoggingDoesNotRetainEvents() {
        RecorderLogBuffer buffer = new RecorderLogBuffer(256);
        equal(null, buffer.append(false, 1, "audio.input", "peak=99"));
        equal("", buffer.snapshot());
        passed++;
    }

    private static void enabledEventsSurviveDisablingForExport() {
        RecorderLogBuffer buffer = new RecorderLogBuffer(256);
        String first = buffer.append(true, 1, "capture.open", "rate=16000");
        buffer.append(false, 2, "capture.finish", "saved=1");
        equal(first + "\n", buffer.snapshot());
        buffer.append(true, 3, "audio.input", "peak=0");
        require(buffer.snapshot().contains("3 audio.input peak=0"));
        passed++;
    }

    private static void identifiersAndPathsAreRedacted() {
        RecorderLogBuffer buffer = new RecorderLogBuffer(1024);
        String line = buffer.append(true, 1, "error.capture", "file:///storage/emulated/0/private.wav "
                + "content://media/external/audio/123 /data/user/0/private.wav "
                + "973720bf-ca34-6c35-ae44-123456789012");
        require(!line.contains("private.wav") && !line.contains("973720bf"));
        require(line.contains("[uri]") && line.contains("[path]") && line.contains("[id]"));
        passed++;
    }

    private static void multilineEventsCannotForgeLogEntries() {
        RecorderLogBuffer buffer = new RecorderLogBuffer(256);
        String line = buffer.append(true, 1, "capture\nfinish", "saved=1\r\nforged");
        require(!line.contains("\n") && !line.contains("\r"));
        equal(1L, buffer.snapshot().chars().filter(value -> value == '\n').count());
        passed++;
    }

    private static void oldestEventsAreEvictedWithinTheLimit() {
        RecorderLogBuffer buffer = new RecorderLogBuffer(128);
        for (int i = 0; i < 100; i++) buffer.append(true, i, "audio.input", "peak=0; samples=80000");
        String snapshot = buffer.snapshot();
        require(snapshot.length() <= 128 && !snapshot.contains("0 audio.input"));
        require(snapshot.contains("99 audio.input"));
        passed++;
    }

    private static void oversizedEventsStayWithinTheLimit() {
        RecorderLogBuffer buffer = new RecorderLogBuffer(128);
        char[] detail = new char[5000];
        Arrays.fill(detail, 'x');
        buffer.append(true, 1, "long.event", new String(detail));
        require(buffer.snapshot().length() <= 128);
        passed++;
    }

    private static void silentPcmDiffersFromNoSamples() {
        AudioSignalStats stats = new AudioSignalStats();
        equal("samples=0; nonzero=0; peak=0", stats.summary());
        stats.add(new byte[8], 8);
        equal("samples=4; nonzero=0; peak=0", stats.summary());
        stats.reset();
        equal("samples=0; nonzero=0; peak=0", stats.summary());
        passed++;
    }

    private static void fullScaleSignedSamplesDoNotOverflowOrChangeAudio() {
        byte[] pcm = {0, (byte) 128, (byte) 255, 127, (byte) 255, (byte) 255, 0, 0};
        byte[] original = pcm.clone();
        AudioSignalStats stats = new AudioSignalStats();
        stats.add(pcm, pcm.length);
        equal("samples=4; nonzero=3; peak=32768", stats.summary());
        require(Arrays.equals(original, pcm));
        passed++;
    }

    private static void sourcesHaveIndependentSignalStatistics() {
        AudioSignalStats microphone = new AudioSignalStats();
        AudioSignalStats playback = new AudioSignalStats();
        microphone.add(new byte[]{1, 0, 2, 0}, 4);
        playback.add(new byte[4], 4);
        equal("samples=2; nonzero=2; peak=2", microphone.summary());
        equal("samples=2; nonzero=0; peak=0", playback.summary());
        passed++;
    }

    private static void partialReadsDoNotIncludeOldBufferContents() {
        AudioSignalStats stats = new AudioSignalStats();
        stats.add(new byte[]{0, 0, 127, 127}, 3);
        stats.add(new byte[]{127, 127}, -1);
        equal("samples=1; nonzero=0; peak=0", stats.summary());
        passed++;
    }

    private static void equal(Object expected, Object actual) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }

    private static void require(boolean condition) {
        if (!condition) throw new AssertionError("Condition failed");
    }
}
