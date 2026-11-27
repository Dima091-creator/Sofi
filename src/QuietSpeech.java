package dev.jarvis;

/** A bounded digital lift for quiet PCM16. One gain per utterance preserves syllable dynamics. */
final class QuietSpeech {
    private QuietSpeech() {}

    // Bench 2.4.1: target 12000 / max 12x cut WER of quiet speech in noise (uz 31→21%, ru 25→13%), clean speech unchanged.
    static volatile int target = 12000;
    static volatile double maxGain = 12.0;

    static double gain(int peak) {
        int goal = target;
        return peak < 32 || peak >= goal ? 1 : Math.min(maxGain, (double) goal / peak);
    }

    static void boost(byte[] pcm) {
        int peak = 0;
        for (int i = 0; i + 1 < pcm.length; i += 2) {
            int sample = (short) ((pcm[i] & 255) | pcm[i + 1] << 8);
            peak = Math.max(peak, Math.abs(sample));
        }
        double gain = gain(peak);
        if (gain == 1) return;
        for (int i = 0; i + 1 < pcm.length; i += 2) {
            int sample = (short) ((pcm[i] & 255) | pcm[i + 1] << 8);
            int value = (int) Math.round(sample * gain);
            pcm[i] = (byte) value;
            pcm[i + 1] = (byte) (value >> 8);
        }
    }

    /** Wake-word stream chunks: the earlier gentle lift (peak 4096, max 4x) so room noise is not amplified into "Sofi". */
    static void boostWake(short[] pcm, int count) {
        int peak = 0;
        for (int i = 0; i < count; i++) peak = Math.max(peak, Math.abs((int) pcm[i]));
        double gain = peak < 32 || peak >= 4096 ? 1 : Math.min(4.0, 4096.0 / peak);
        if (gain != 1) for (int i = 0; i < count; i++) pcm[i] = (short) Math.round(pcm[i] * gain);
    }

    static void boost(short[] pcm, int count) {
        int peak = 0;
        for (int i = 0; i < count; i++) peak = Math.max(peak, Math.abs((int) pcm[i]));
        double gain = gain(peak);
        if (gain != 1) for (int i = 0; i < count; i++) pcm[i] = (short) Math.round(pcm[i] * gain);
    }
}
