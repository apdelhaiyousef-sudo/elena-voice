package com.elena.voice;

import java.io.File;

/** Where voices live: app-private storage, one folder per voice, so it can be replaced without a new APK. */
public final class VoiceStore {

    private VoiceStore() {
    }

    public static File root(File filesDir) {
        File f = new File(filesDir, "voices");
        if (!f.isDirectory() && !f.mkdirs()) {
            // fall through: callers treat a missing dir as "no voice installed"
        }
        return f;
    }

    /** The installed, complete voice folder, or null. */
    public static File current(File filesDir) {
        File[] kids = root(filesDir).listFiles();
        if (kids == null) {
            return null;
        }
        for (File d : kids) {
            if (d.isDirectory() && isVoiceDir(d)) {
                return d;
            }
        }
        return null;
    }

    public static boolean isVoiceDir(File d) {
        try {
            return VoiceConfig.load(d).isComplete(d);
        } catch (Exception e) {
            return false;
        }
    }

    public static VoiceConfig config(File dir) throws Exception {
        return VoiceConfig.load(dir);
    }

    public static long sizeOf(File dir) {
        long total = 0;
        File[] kids = dir.listFiles();
        if (kids == null) {
            return 0;
        }
        for (File k : kids) {
            total += k.isDirectory() ? sizeOf(k) : k.length();
        }
        return total;
    }

    public static void delete(File f) {
        if (f == null || !f.exists()) {
            return;
        }
        File[] kids = f.listFiles();
        if (kids != null) {
            for (File k : kids) {
                delete(k);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
