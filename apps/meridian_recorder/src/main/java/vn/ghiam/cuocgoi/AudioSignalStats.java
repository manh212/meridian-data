package vn.ghiam.cuocgoi;

final class AudioSignalStats {
    private long samples;
    private long nonzero;
    private int peak;

    void add(byte[] pcm, int count) {
        int end = Math.min(Math.max(count, 0), pcm.length) & ~1;
        for (int offset = 0; offset < end; offset += 2) {
            int value = (short) ((pcm[offset] & 255) | (pcm[offset + 1] << 8));
            samples++;
            if (value != 0) nonzero++;
            peak = Math.max(peak, Math.abs(value));
        }
    }

    String summary() {
        return "samples=" + samples + "; nonzero=" + nonzero + "; peak=" + peak;
    }

    void reset() {
        samples = nonzero = 0;
        peak = 0;
    }
}
