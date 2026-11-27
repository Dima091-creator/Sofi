package dev.jarvis;

import android.content.Context;
import android.content.res.AssetManager;
import com.k2fsa.sherpa.onnx.OnlineModelConfig;
import com.k2fsa.sherpa.onnx.OnlineRecognizer;
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OnlineStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.Normalizer;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SofiUzbekRecognizer {
    private static final int RATE = 16000;
    private static final String[] FILES = {"encoder.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt"};
    private static final long[] SIZES = {90994145L, 2093080L, 1026462L, 3957L};
    private static final String ASSETS = "sofi-uz-zipformer/";
    private static final Pattern MARKERS = Pattern.compile(
        "\\b(?:menga|menda|nima|necha|qaysi|qanday|qachon|nega|uchun|bilan|bugun|hozir|emas|qilib|qila|"
            + "kerak|yoki|qani|bo'ldi|bo'ladi|qo'y|o'chir|yoq|ayt|taymer|chiroq|batareya|iltimos|"
            + "qo'shiq(?:qa|ni)?|kayfiyating|osmon|ovozini|pasaytir|ovqat|qilsam|kulgili|hazil|"
            + "tasodifiy|yangrayapti|gapirishni|to'xta|to'xtat|davom|ettir)\\b");
    private static final Pattern NONSPEECH = Pattern.compile("<(?:blk|sos/eos|noise|music|unk)>", Pattern.CASE_INSENSITIVE);
    private static boolean nativeUnavailable;

    private SofiUzbekRecognizer() {}

    private static OnlineRecognizer cached;

    /** Outside the economy mode the model stays loaded between phrases (loading costs about a second). */
    static synchronized String recognize(Context app, byte[] pcm, BooleanSupplier cancelled) {
        if (nativeUnavailable || cancelled.getAsBoolean()) return "";
        try {
            boolean keep = !SofiAssistantSettings.eco(app);
            OnlineRecognizer recognizer = keep ? cached : null;
            if (recognizer == null) {
                File model = install(app.getAssets(), app.getNoBackupFilesDir(), cancelled);
                if (model == null || cancelled.getAsBoolean()) return "";
                recognizer = open(null, model.getAbsolutePath() + "/", vocabulary(model));
            }
            try {
                return decode(recognizer, pcm, cancelled);
            } finally {
                if (keep) cached = recognizer;
                else {
                    recognizer.release();
                    if (cached != null) { cached.release(); cached = null; }
                }
            }
        } catch (LinkageError error) {
            nativeUnavailable = true;
            android.util.Log.w("SofiVoice", "Uzbek model library unavailable: " + error.getClass().getSimpleName());
            return "";
        } catch (IOException | RuntimeException error) {
            android.util.Log.w("SofiVoice", "Uzbek model could not decode this recording: " + error.getClass().getSimpleName());
            return "";
        }
    }

    static File install(AssetManager assets, File privateFiles, BooleanSupplier cancelled) throws IOException {
        File directory = new File(privateFiles, "sofi-uz-zipformer-060");
        Files.createDirectories(directory.toPath());
        byte[] buffer = new byte[64 * 1024];
        for (int i = 0; i < FILES.length; ++i) {
            if (cancelled.getAsBoolean()) return null;
            File target = new File(directory, FILES[i]);
            if (target.isFile() && target.length() == SIZES[i]) continue;
            Path partial = Files.createTempFile(directory.toPath(), FILES[i], ".part");
            try {
                long total = 0;
                try (InputStream in = assets.open(ASSETS + FILES[i], AssetManager.ACCESS_STREAMING);
                     OutputStream out = Files.newOutputStream(partial)) {
                    for (int length; (length = in.read(buffer)) != -1; ) {
                        if (cancelled.getAsBoolean()) return null;
                        out.write(buffer, 0, length);
                        total += length;
                    }
                }
                if (total != SIZES[i]) throw new IOException("Unexpected size of local Uzbek model");
                Files.move(partial, target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(partial);
            }
        }
        return directory;
    }

    static OnlineRecognizer open(AssetManager assets, String modelPrefix) { return open(assets, modelPrefix, null); }

    /** Command-word biasing (hotwords). Lab overrides allow measuring its effect on the same recordings. */
    static volatile boolean hotwordsEnabled = true;
    static volatile String labHotwords;
    static volatile float hotwordsScore = 1.5f;

    /** SentencePiece-style vocabulary ("piece score") derived from tokens.txt so hotwords can be split into BPE pieces. */
    static String vocabulary(File model) {
        try {
            File vocab = new File(model, "bpe.vocab");
            if (!vocab.isFile()) {
                StringBuilder out = new StringBuilder();
                for (String line : Files.readAllLines(new File(model, "tokens.txt").toPath(), java.nio.charset.StandardCharsets.UTF_8)) {
                    int space = line.lastIndexOf(' ');
                    if (space <= 0) continue;
                    int id = Integer.parseInt(line.substring(space + 1).trim());
                    String piece = line.substring(0, space);
                    out.append(piece).append(' ').append(piece.startsWith("<") ? "0" : String.valueOf(-id)).append('\n');
                }
                Path partial = Files.createTempFile(model.toPath(), "bpe", ".part");
                Files.write(partial, out.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                Files.move(partial, vocab.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            }
            return vocab.getAbsolutePath();
        } catch (IOException | RuntimeException unavailable) {
            return null;
        }
    }

    /** Bench diagnostics: which decoder configuration is really loaded. */
    static synchronized String describe() {
        if (cached == null) return "no cached recognizer";
        OnlineRecognizerConfig config = cached.getConfig();
        java.io.File vocab = new java.io.File(config.getModelConfig().getBpeVocab());
        return "unit=" + config.getModelConfig().getModelingUnit() + " vocab=" + vocab.getName() + ":" + vocab.length()
            + " score=" + config.getHotwordsScore() + " method=" + config.getDecodingMethod() + " paths=" + config.getMaxActivePaths();
    }

    static volatile boolean debug;

    static synchronized void reload() {
        if (cached != null) { cached.release(); cached = null; }
    }

    static OnlineRecognizer open(AssetManager assets, String modelPrefix, String bpeVocab) {
        OnlineRecognizerConfig config = new OnlineRecognizerConfig();
        config.getFeatConfig().setSampleRate(RATE);
        config.getFeatConfig().setFeatureDim(80);
        config.setEnableEndpoint(false);
        config.setDecodingMethod("modified_beam_search");
        config.setMaxActivePaths(4);
        OnlineModelConfig model = config.getModelConfig();
        model.setTokens(modelPrefix + "tokens.txt");
        model.setModelType("zipformer2");
        model.setNumThreads(2);
        model.setDebug(debug);
        model.getTransducer().setEncoder(modelPrefix + "encoder.onnx");
        model.getTransducer().setDecoder(modelPrefix + "decoder.onnx");
        model.getTransducer().setJoiner(modelPrefix + "joiner.onnx");
        if (bpeVocab != null) {
            model.setModelingUnit("bpe");
            model.setBpeVocab(bpeVocab);
            config.setHotwordsScore(hotwordsScore);
        }
        return new OnlineRecognizer(assets, config);
    }

    static String decode(OnlineRecognizer recognizer, byte[] pcm, BooleanSupplier cancelled) {
        String lab = labHotwords;
        boolean biased = !recognizer.getConfig().getModelConfig().getBpeVocab().isEmpty();
        OnlineStream stream = recognizer.createStream(!biased ? "" : lab != null ? lab : hotwordsEnabled ? SofiUzbekCommands.HOTWORDS : "");
        try {
            int samples = pcm.length / 2;
            float[] speech = new float[samples + RATE / 3];
            for (int i = 0; i < samples; ++i) {
                int offset = i * 2;
                short value = (short) ((pcm[offset] & 0xff) | (pcm[offset + 1] << 8));
                speech[i] = value / 32768f;
            }
            stream.acceptWaveform(speech, RATE);
            stream.inputFinished();
            while (!cancelled.getAsBoolean() && recognizer.isReady(stream)) recognizer.decode(stream);
            return cancelled.getAsBoolean() ? "" : normalize(recognizer.getResult(stream).getText());
        } finally {
            stream.release();
        }
    }

    public static String normalize(String raw) {
        String input = NONSPEECH.matcher(Normalizer.normalize(raw, Normalizer.Form.NFC)).replaceAll(" ");
        StringBuilder text = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); ++i) {
            char value = input.charAt(i);
            if (value >= 'А' && value <= 'я' || "ЁёЎўҚқҒғҲҳ".indexOf(value) >= 0) {
                String latin = DeviceCommand.uzbekLatin(String.valueOf(Character.toLowerCase(value)));
                if (Character.isUpperCase(value) && !latin.isEmpty()) {
                    latin = Character.toUpperCase(latin.charAt(0)) + latin.substring(1);
                }
                text.append(latin);
            } else {
                text.append(value == '▁' ? ' ' : value);
            }
        }
        return text.toString().replaceAll("[‘’ʻʼ\u0060´]", "'")
            .replaceAll("(?i)([og])'", "$1‘").replaceAll(" +", " ").trim();
    }

    static int markers(String text) {
        Matcher matcher = MARKERS.matcher(normalize(text).toLowerCase(Locale.ROOT).replace('‘', '\''));
        int matches = 0;
        while (matcher.find() && matches < 4) ++matches;
        return matches;
    }
}
