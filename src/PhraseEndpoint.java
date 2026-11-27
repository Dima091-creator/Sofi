package dev.jarvis;

public final class PhraseEndpoint {
    private static final int MIN_SPEECH_MS = 160;
    private static final int BEGIN_WAIT_MS = 7500;
    private static final int FINAL_PAUSE_MS = 1550;
    private static final int PREROLL_MS = 480;
    private static final int TAIL_MS = 460;

    /** Threshold multiplier: below 1 hears quieter speech, above 1 ignores more background. Set from the microphone setup. */
    static volatile double sensitivity = 1.0;

    private final int rate;
    private double background = 28;
    private double initialLow = Double.MAX_VALUE;
    private double initialHigh;
    private int total;
    private int voiced;
    private int voiceStart = -1;
    private int voiceEnd;

    public PhraseEndpoint(int rate) {
        this.rate = rate;
    }

    public boolean addShorts(short[] pcm, int start, int count) {
        if (count <= 0) return false;
        long sum = 0;
        long squares = 0;
        for (int i = start; i < start + count; ++i) {
            int sample = pcm[i];
            sum += sample;
            squares += (long) sample * sample;
        }
        return accept(squares, sum, count);
    }

    public boolean addBytes(byte[] pcm) {
        long sum = 0;
        long squares = 0;
        for (int i = 0; i + 1 < pcm.length; i += 2) {
            int sample = (short) ((pcm[i] & 0xff) | pcm[i + 1] << 8);
            sum += sample;
            squares += (long) sample * sample;
        }
        return accept(squares, sum, pcm.length / 2);
    }

    private boolean accept(long squares, long sum, int count) {
        if (count <= 0) return false;
        double mean = (double) sum / count;
        double level = Math.sqrt(Math.max(0, (double) squares / count - mean * mean));
        int start = total;
        total += count;
        // A steady fan already running when the microphone opens is a noise floor, not a speech onset.
        if (start < samples(120)) {
            initialLow = Math.min(initialLow, level);
            initialHigh = Math.max(initialHigh, level);
            if (total >= samples(120) && initialHigh < initialLow * 1.30 && start > 0) {
                background = Math.max(background, initialLow);
                voiced = 0;
                voiceStart = -1;
                voiceEnd = 0;
            }
        }
        boolean recent = voiceStart >= 0 && start - voiceEnd <= samples(190);
        double scale = sensitivity;
        double threshold = Math.max((recent ? 24 : 36) * scale, background * Math.max(1.2, (recent ? 1.55 : 2.35) * Math.sqrt(scale)));
        if (level >= threshold) {
            if (voiceStart < 0) voiceStart = start;
            voiceEnd = total;
            voiced += count;
        } else {
            background = Math.max(10, 0.93 * background + 0.07 * level);
        }
        if (!hasSpeech() && total - voiceEnd > samples(620)) {
            voiceStart = -1;
            voiced = 0;
        }
        return hasSpeech() ? total - voiceEnd >= samples(FINAL_PAUSE_MS) : total >= samples(BEGIN_WAIT_MS);
    }

    public boolean hasSpeech() {
        return voiced >= samples(MIN_SPEECH_MS);
    }

    int firstSample() {
        return voiceStart < 0 ? 0 : Math.max(0, voiceStart - samples(PREROLL_MS));
    }

    int lastSample() {
        return Math.min(total, voiceEnd + samples(TAIL_MS));
    }

    int speechDurationMs() {
        return voiceStart < 0 ? 0 : (voiceEnd - voiceStart) * 1000 / rate;
    }

    byte[] trimBytes(byte[] audio) {
        if (!hasSpeech()) return new byte[0];
        byte[] phrase = java.util.Arrays.copyOfRange(audio, firstSample() * 2, Math.min(audio.length, lastSample() * 2));
        QuietSpeech.boost(phrase);
        return phrase;
    }

    public int trimSamples(short[] audio, int count) {
        int start = firstSample();
        int end = Math.min(count, lastSample());
        if (!hasSpeech() || end <= start) return 0;
        System.arraycopy(audio, start, audio, 0, end - start);
        QuietSpeech.boost(audio, end - start);
        return end - start;
    }

    private int samples(int milliseconds) {
        return milliseconds * rate / 1000;
    }
}
