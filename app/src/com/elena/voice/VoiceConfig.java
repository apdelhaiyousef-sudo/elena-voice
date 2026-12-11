package com.elena.voice;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;

/** Describes where a voice's files live. Read from voice.json when present, else inferred from the folder. */
public final class VoiceConfig {

    public static final String FILE_NAME = "voice.json";

    public String engine = "kokoro";
    public String model;
    public String acousticModel;
    public String vocoder;
    public String voices;
    public String tokens;
    public String lexicon;
    public String dataDir;
    public String dictDir;
    public String lang = "en-us";
    public String displayName = "Elena";
    public String speakerName = "af_heart";
    public int defaultSpeaker = 0;
    public int numThreads = 2;
    public float lengthScale = 1.0f;

    public static VoiceConfig load(File dir) throws Exception {
        VoiceConfig c = new VoiceConfig();
        File json = new File(dir, FILE_NAME);
        if (json.isFile()) {
            JSONObject o = new JSONObject(readAll(json));
            c.engine = o.optString("engine", c.engine).toLowerCase();
            c.model = opt(o, "model");
            c.acousticModel = opt(o, "acousticModel");
            c.vocoder = opt(o, "vocoder");
            c.voices = opt(o, "voices");
            c.tokens = opt(o, "tokens");
            c.lexicon = opt(o, "lexicon");
            c.dataDir = opt(o, "dataDir");
            c.dictDir = opt(o, "dictDir");
            c.lang = o.optString("lang", c.lang);
            c.displayName = o.optString("displayName", c.displayName);
            c.speakerName = o.optString("speakerName", c.speakerName);
            c.defaultSpeaker = o.optInt("defaultSpeaker", c.defaultSpeaker);
            c.numThreads = o.optInt("numThreads", c.numThreads);
            c.lengthScale = (float) o.optDouble("lengthScale", c.lengthScale);
        }
        c.fillDefaults(dir);
        return c;
    }

    private static String opt(JSONObject o, String key) {
        String v = o.optString(key, "");
        return v.isEmpty() ? null : v;
    }

    /** Fill in whatever the JSON did not say, using files that are actually present. */
    private void fillDefaults(File dir) {
        if (model == null) {
            if (new File(dir, "model.int8.onnx").isFile()) {
                model = "model.int8.onnx";
            } else if (new File(dir, "model.onnx").isFile()) {
                model = "model.onnx";
            }
        }
        if (acousticModel == null && "matcha".equals(engine) && new File(dir, "model.onnx").isFile()) {
            acousticModel = "model.onnx";
        }
        if (voices == null && new File(dir, "voices.bin").isFile()) {
            voices = "voices.bin";
        }
        if (tokens == null && new File(dir, "tokens.txt").isFile()) {
            tokens = "tokens.txt";
        }
        if (lexicon == null) {
            if (new File(dir, "lexicon-us-en.txt").isFile()) {
                lexicon = "lexicon-us-en.txt";
            } else if (new File(dir, "lexicon.txt").isFile()) {
                lexicon = "lexicon.txt";
            }
        }
        if (dataDir == null && new File(dir, "espeak-ng-data").isDirectory()) {
            dataDir = "espeak-ng-data";
        }
        if (dictDir == null && new File(dir, "dict").isDirectory()) {
            dictDir = "dict";
        }
    }

    public File resolve(File dir, String rel) {
        if (rel == null) {
            return null;
        }
        File f = new File(rel);
        return f.isAbsolute() ? f : new File(dir, rel);
    }

    public boolean isComplete(File dir) {
        if (tokens == null || !resolve(dir, tokens).isFile()) {
            return false;
        }
        if ("matcha".equals(engine)) {
            return acousticModel != null && resolve(dir, acousticModel).isFile()
                    && vocoder != null && resolve(dir, vocoder).isFile();
        }
        if ("vits".equals(engine)) {
            return model != null && resolve(dir, model).isFile();
        }
        return model != null && resolve(dir, model).isFile()
                && voices != null && resolve(dir, voices).isFile();
    }

    private static String readAll(File f) throws Exception {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) > 0) {
                bos.write(buf, 0, r);
            }
            return new String(bos.toByteArray(), "UTF-8");
        }
    }
}
