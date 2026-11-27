package dev.jarvis;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.stream.Stream;

/** Replay 16 kHz mono PCM through the capture endpoint, with the same pauses and levels in every build. */
public final class SofiCaptureChecks {
    private static final int FRAME = 320;

    public static void main(String[] args) throws Exception {
        boolean baseline = args.length > 0 && args[0].equals("baseline");
        short[] fan = new short[16000 * 9];
        for (int i = 0; i < fan.length; i++) fan[i] = (short) (130 * Math.sin(i * 0.10));
        boolean noiseRejected = capture(fan) == 0;
        System.out.println("Steady fan rejected: " + noiseRejected);
        if (!baseline && !noiseRejected) throw new AssertionError("Steady fan triggered capture");
        if (capture(new short[16000 * 9]) != 0) throw new AssertionError("Digital silence triggered capture");
        for (int arg = 1; arg < args.length; arg++) {
            Path directory = Paths.get(args[arg]);
            Path[] clips;
            try (Stream<Path> list = Files.list(directory)) {
                clips = list.filter(p -> p.toString().endsWith(".pcm")).sorted().toArray(Path[]::new);
            }
            if (clips.length == 0) throw new AssertionError("No audio fixtures");
            for (int peak : new int[]{0, 360, 180}) {
                int heard = 0;
                for (Path clip : clips) {
                    byte[] pcm = Files.readAllBytes(clip);
                    short[] samples = new short[pcm.length / 2 + 40000];
                    int max = 1;
                    for (int i = 0; i < pcm.length / 2; i++) {
                        short sample = (short) ((pcm[2*i] & 255) | pcm[2*i+1] << 8);
                        samples[8000+i] = sample;
                        max = Math.max(max, Math.abs((int) sample));
                    }
                    if (peak > 0) for (int i = 8000; i < samples.length - 32000; i++)
                        samples[i] = (short) Math.round(samples[i] * (double) peak / max);
                    int length = capture(samples);
                    if (length > 0) heard++;
                }
                System.out.println(directory.getFileName() + " " + (peak == 0 ? "original" : "peak " + peak)
                    + " detected " + heard + "/" + clips.length);
                if (!baseline && peak == 0 && heard != clips.length) throw new AssertionError("Normal speech lost");
            }
        }
    }

    private static int capture(short[] samples) {
        PhraseEndpoint endpoint = new PhraseEndpoint(16000);
        int end = 0;
        while (end < samples.length) {
            int count = Math.min(samples.length - end, FRAME);
            boolean done = endpoint.addShorts(samples, end, count);
            end += count;
            if (done) break;
        }
        return endpoint.trimSamples(Arrays.copyOf(samples, end), end);
    }
}
