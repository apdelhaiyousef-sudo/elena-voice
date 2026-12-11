package com.elena.voice;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Downloads or unpacks a voice pack into app-private storage. */
public final class VoiceInstaller {

    /**
     * Where the app fetches the voice pack from: the same zip split into parts that fit the host's
     * upload limit. They are downloaded in order and joined before unpacking.
     */
    public static final String[] DEFAULT_URLS = {
            "https://drive.usercontent.google.com/download?id=1Ah2bbDA_HqOUlqbtol2yFdF6QcRQ7kGS&export=download&confirm=t",
            "https://drive.usercontent.google.com/download?id=1LJe74WV7FSp47GBB2xkjr60gmKAYTOAz&export=download&confirm=t",
            "https://drive.usercontent.google.com/download?id=1rMsMOTh1OHI_7RWoKjmDT5vREDKFlS4m&export=download&confirm=t",
            "https://drive.usercontent.google.com/download?id=1hqA-F4Lxx_w6jUYuT7bmp14QGhDfuTxK&export=download&confirm=t",
            "https://drive.usercontent.google.com/download?id=183LFOyXUTXSGlLzuxOYy7l8YLk-HvHVw&export=download&confirm=t",
            "https://drive.usercontent.google.com/download?id=1tELUvOw_QNxNozGbzORsA1HSck7mri2C&export=download&confirm=t",
    };
    public static final long DEFAULT_BYTES = 139412786L;
    public static final String DEFAULT_NAME = "Elena, Kokoro 82M int8";

    public interface Progress {
        void onMessage(String message);

        void onDone(File voiceDir);

        void onError(String message);
    }

    private VoiceInstaller() {
    }

    public static void download(String[] urls, File dest, Progress p) {
        //noinspection ResultOfMethodCallIgnored
        dest.delete();
        long done = 0;
        int lastPct = -1;
        for (int i = 0; i < urls.length; i++) {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(urls[i]).openConnection();
                conn.setConnectTimeout(30000);
                conn.setReadTimeout(60000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", "ElenaVoice/1.0 (Android)");
                int code = conn.getResponseCode();
                if (code != 200) {
                    throw new IOException("Server returned " + code + " for part " + (i + 1));
                }
                String type = conn.getContentType();
                if (type != null && type.startsWith("text/html")) {
                    throw new IOException("The download link returned a web page, not the voice file.");
                }
                InputStream in = new BufferedInputStream(conn.getInputStream(), 65536);
                OutputStream out = new BufferedOutputStream(new FileOutputStream(dest, i > 0), 65536);
                byte[] buf = new byte[65536];
                int r;
                while ((r = in.read(buf)) > 0) {
                    out.write(buf, 0, r);
                    done += r;
                    int pct = (int) (done * 100 / DEFAULT_BYTES);
                    if (pct >= lastPct + 5) {
                        lastPct = pct;
                        p.onMessage(String.format(Locale.US,
                                "Downloading the voice, %d percent. %d of %d megabytes, part %d of %d.",
                                pct, done / (1024 * 1024), DEFAULT_BYTES / (1024 * 1024), i + 1, urls.length));
                    }
                }
                out.flush();
                out.close();
                in.close();
            } catch (IOException e) {
                throw new RuntimeException(e);
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }
        if (done != DEFAULT_BYTES) {
            throw new RuntimeException(new IOException("The voice download is incomplete. Please try again."));
        }
    }

    /** Unpacks a zip into filesDir/voices and returns the installed voice folder. */
    public static File installZip(File zip, File filesDir) throws IOException {
        File root = VoiceStore.root(filesDir);
        File tmp = new File(filesDir, "install-tmp");
        VoiceStore.delete(tmp);
        if (!tmp.mkdirs()) {
            throw new IOException("Could not create a temporary folder");
        }
        long written = 0;
        try (ZipInputStream zin = new ZipInputStream(new BufferedInputStream(new java.io.FileInputStream(zip), 65536))) {
            ZipEntry e;
            byte[] buf = new byte[65536];
            while ((e = zin.getNextEntry()) != null) {
                File out = safeChild(tmp, e.getName());
                if (e.isDirectory()) {
                    if (!out.isDirectory() && !out.mkdirs()) {
                        throw new IOException("Could not create " + out.getName());
                    }
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                    throw new IOException("Could not create " + parent.getName());
                }
                try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out), 65536)) {
                    int r;
                    while ((r = zin.read(buf)) > 0) {
                        os.write(buf, 0, r);
                        written += r;
                    }
                }
            }
        }
        File voiceDir = findVoiceDir(tmp, 0);
        if (voiceDir == null) {
            VoiceStore.delete(tmp);
            throw new IOException("That file does not contain a voice. It needs a tokens.txt file.");
        }
        String name = sanitize(voiceDir.getName());
        File target = new File(root, name);
        // Replace any previous voice so storage is not filled with old models.
        File[] old = root.listFiles();
        if (old != null) {
            for (File o : old) {
                if (!o.equals(target)) {
                    VoiceStore.delete(o);
                }
            }
        }
        VoiceStore.delete(target);
        if (!voiceDir.renameTo(target)) {
            copyTree(voiceDir, target);
        }
        VoiceStore.delete(tmp);
        if (!VoiceStore.isVoiceDir(target)) {
            throw new IOException("The voice files are incomplete.");
        }
        writeJsonIfMissing(target);
        return target;
    }

    private static void writeJsonIfMissing(File dir) {
        File json = new File(dir, VoiceConfig.FILE_NAME);
        if (json.isFile()) {
            return;
        }
        try {
            VoiceConfig c = VoiceConfig.load(dir);
            JSONObject o = new JSONObject();
            o.put("engine", c.engine);
            if (c.model != null) {
                o.put("model", c.model);
            }
            if (c.voices != null) {
                o.put("voices", c.voices);
            }
            if (c.tokens != null) {
                o.put("tokens", c.tokens);
            }
            if (c.lexicon != null) {
                o.put("lexicon", c.lexicon);
            }
            if (c.dataDir != null) {
                o.put("dataDir", c.dataDir);
            }
            if (c.dictDir != null) {
                o.put("dictDir", c.dictDir);
            }
            o.put("lang", c.lang);
            o.put("displayName", c.displayName);
            o.put("speakerName", c.speakerName);
            o.put("defaultSpeaker", c.defaultSpeaker);
            o.put("numThreads", c.numThreads);
            try (FileOutputStream fos = new FileOutputStream(json)) {
                fos.write(o.toString(2).getBytes("UTF-8"));
            }
        } catch (Exception ignored) {
            // The folder still works without it; names are inferred from the files.
        }
    }

    private static File safeChild(File root, String name) throws IOException {
        File f = new File(root, name);
        String rootPath = root.getCanonicalPath();
        String path = f.getCanonicalPath();
        if (!path.equals(rootPath) && !path.startsWith(rootPath + File.separator)) {
            throw new IOException("Unsafe path in the voice file: " + name);
        }
        return f;
    }

    private static File findVoiceDir(File dir, int depth) {
        if (new File(dir, "tokens.txt").isFile()) {
            return dir;
        }
        if (depth >= 3) {
            return null;
        }
        File[] kids = dir.listFiles();
        if (kids == null) {
            return null;
        }
        for (File k : kids) {
            if (k.isDirectory()) {
                File found = findVoiceDir(k, depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static String sanitize(String name) {
        String s = name.replaceAll("[^A-Za-z0-9._-]", "_").trim();
        if (s.isEmpty() || s.equals(".") || s.equals("..")) {
            return "voice";
        }
        return s;
    }

    private static void copyTree(File from, File to) throws IOException {
        if (from.isDirectory()) {
            if (!to.isDirectory() && !to.mkdirs()) {
                throw new IOException("Could not create " + to.getName());
            }
            File[] kids = from.listFiles();
            if (kids != null) {
                for (File k : kids) {
                    copyTree(k, new File(to, k.getName()));
                }
            }
            return;
        }
        try (InputStream in = new BufferedInputStream(new java.io.FileInputStream(from));
             OutputStream out = new BufferedOutputStream(new FileOutputStream(to))) {
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) > 0) {
                out.write(buf, 0, r);
            }
        }
    }
}
