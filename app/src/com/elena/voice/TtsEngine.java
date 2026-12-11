package com.elena.voice;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.util.Log;

import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsKittenModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsMatchaModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsPocketModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsZipVoiceModelConfig;

import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Wraps sherpa-onnx OfflineTts: loads a voice folder, speaks text sentence by sentence. */
public final class TtsEngine {

    private static final String TAG = "ElenaVoice";

    public interface Listener {
        void onReady(int sampleRate, VoiceConfig config);

        void onSentence(int index, int total, String text);

        void onFinished(boolean stopped, int skipped);

        void onError(String message);
    }

    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private volatile OfflineTts tts;
    private volatile AudioTrack currentTrack;
    private volatile boolean stopRequested;
    private volatile boolean loaded;

    public boolean isLoaded() {
        return loaded && tts != null;
    }

    public void loadAsync(final File dir, final File userLexicon, final Listener l) {
        exec.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final VoiceConfig cfg = VoiceConfig.load(dir);
                    OfflineTts t = build(dir, cfg, userLexicon);
                    OfflineTts old;
                    synchronized (TtsEngine.this) {
                        old = tts;
                        tts = t;
                        loaded = true;
                    }
                    if (old != null) {
                        try {
                            old.release();
                        } catch (Throwable ignored) {
                        }
                    }
                    final int sr = t.sampleRate();
                    l.onReady(sr, cfg);
                } catch (Throwable e) {
                    Log.e(TAG, "load failed", e);
                    l.onError(describe(e));
                }
            }
        });
    }

    private static OfflineTts build(File dir, VoiceConfig c, File userLexicon) {
        String lex = lexiconChain(nz(c.resolve(dir, c.lexicon)), userLexicon);
        OfflineTtsKokoroModelConfig kokoro = new OfflineTtsKokoroModelConfig(
                nz(c.resolve(dir, c.model)), nz(c.resolve(dir, c.voices)), nz(c.resolve(dir, c.tokens)),
                nz(c.resolve(dir, c.dataDir)), lex, c.lang,
                nz(c.resolve(dir, c.dictDir)), c.lengthScale);
        OfflineTtsMatchaModelConfig matcha = new OfflineTtsMatchaModelConfig(
                nz(c.resolve(dir, c.acousticModel)), nz(c.resolve(dir, c.vocoder)), lex,
                nz(c.resolve(dir, c.tokens)), nz(c.resolve(dir, c.dataDir)), nz(c.resolve(dir, c.dictDir)),
                0.667f, c.lengthScale);
        OfflineTtsVitsModelConfig vits = new OfflineTtsVitsModelConfig(
                nz(c.resolve(dir, c.model)), lex, nz(c.resolve(dir, c.tokens)),
                nz(c.resolve(dir, c.dataDir)), nz(c.resolve(dir, c.dictDir)), 0.667f, 0.8f, c.lengthScale);
        OfflineTtsModelConfig model = new OfflineTtsModelConfig(
                vits, matcha, kokoro,
                new OfflineTtsZipVoiceModelConfig(), new OfflineTtsKittenModelConfig(),
                new OfflineTtsPocketModelConfig(), new OfflineTtsSupertonicModelConfig(),
                Math.max(1, c.numThreads), false, "cpu");
        OfflineTtsConfig config = new OfflineTtsConfig(model, "", "", 1, 0.2f);
        return new OfflineTts(null, config);
    }

    private static String nz(File f) {
        return f == null ? "" : f.getAbsolutePath();
    }

    /**
     * The engine accepts several lexicons separated by commas; later files win. The voice's own
     * lexicon comes first and the user's custom words are layered on top, so a name the model's
     * dictionary does not know can still be spoken.
     */
    static String lexiconChain(String voiceLexicon, File userLexicon) {
        boolean hasUser = userLexicon != null && userLexicon.isFile() && userLexicon.length() > 0;
        if (!hasUser) {
            return voiceLexicon == null ? "" : voiceLexicon;
        }
        String user = userLexicon.getAbsolutePath();
        if (voiceLexicon == null || voiceLexicon.trim().isEmpty()) {
            return user;
        }
        return voiceLexicon + "," + user;
    }

    public void speakAsync(String text, final Listener l) {
        final List<String> sentences = SentenceSplitter.split(text);
        exec.execute(new Runnable() {
            @Override
            public void run() {
                OfflineTts t = tts;
                if (t == null) {
                    l.onError("The voice is not ready yet.");
                    return;
                }
                stopRequested = false;
                int skipped = 0;
                for (int i = 0; i < sentences.size(); i++) {
                    if (stopRequested) {
                        break;
                    }
                    String s = sentences.get(i);
                    l.onSentence(i, sentences.size(), s);
                    try {
                        GeneratedAudio audio = t.generate(s, speakerId, 1.0f);
                        float[] samples = audio == null ? null : audio.getSamples();
                        if (samples == null || samples.length == 0) {
                            skipped++;
                            continue;
                        }
                        if (stopRequested) {
                            break;
                        }
                        play(samples, audio.getSampleRate());
                    } catch (Throwable e) {
                        Log.e(TAG, "sentence failed: " + s, e);
                        skipped++;
                    }
                }
                l.onFinished(stopRequested, skipped);
            }
        });
    }

    private volatile int speakerId = 0;

    public void setSpeaker(int id) {
        speakerId = id;
    }

    private void play(float[] samples, int sampleRate) {
        int sr = sampleRate > 0 ? sampleRate : 24000;
        int minBuf = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int bufSize = Math.max(minBuf > 0 ? minBuf : 16384, 16384);
        AudioTrack track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sr)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build())
                .setBufferSizeInBytes(bufSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        currentTrack = track;
        try {
            track.play();
            short[] pcm = toPcm16(samples);
            int idx = 0;
            while (idx < pcm.length && !stopRequested) {
                int n = Math.min(4096, pcm.length - idx);
                track.write(pcm, idx, n);
                idx += n;
            }
        } catch (Throwable e) {
            Log.e(TAG, "playback failed", e);
        } finally {
            try {
                track.stop();
            } catch (Throwable ignored) {
            }
            try {
                track.release();
            } catch (Throwable ignored) {
            }
            currentTrack = null;
        }
    }

    /**
     * Converts the engine's float samples, which already sit around 0.3 peak, to 16-bit PCM.
     * Clamped only: no extra gain, so the model's own level is what leaves the speaker.
     */
    public static short[] toPcm16(float[] samples) {
        short[] out = new short[samples.length];
        for (int i = 0; i < samples.length; i++) {
            float v = samples[i];
            if (v > 1f) {
                v = 1f;
            } else if (v < -1f) {
                v = -1f;
            }
            out[i] = (short) (v * 32767f);
        }
        return out;
    }

    public void stop() {
        stopRequested = true;
        AudioTrack t = currentTrack;
        if (t != null) {
            try {
                t.pause();
                t.flush();
            } catch (Throwable ignored) {
            }
        }
    }

    public void release() {
        stop();
        exec.shutdownNow();
        OfflineTts t = tts;
        tts = null;
        loaded = false;
        if (t != null) {
            try {
                t.release();
            } catch (Throwable ignored) {
            }
        }
    }

    private static String describe(Throwable e) {
        String m = e.getMessage();
        if (m == null || m.trim().isEmpty()) {
            m = e.getClass().getSimpleName();
        }
        return m;
    }
}
