package com.elena.voice;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A small lexicon the user owns, layered on top of the voice's own dictionary.
 *
 * The Kokoro dictionary has no entry for "Elena" or "Yousef", and the engine drops words it
 * cannot look up, so the app keeps its own file of extra words and hands both files to the
 * engine (it accepts a comma separated list, later files win).
 *
 * Each line is "word phoneme phoneme ..." in the voice's own symbol set, which is espeak style:
 * A = the vowel in "day", I = "my", O = "go", W = "how", Y = "boy", u = "you", i = "see",
 * plus æ ɛ ɪ ɑ ʌ ʊ ə ɜ ɝ and ordinary consonants. "ˈ" marks the stressed vowel.
 */
public final class CustomWords {

    public static final String FILE_NAME = "custom-words.txt";

    private static final String DEFAULTS =
            "elena \u02c8 \u025b l \u0259 n \u0259\n"
                    + "yousef j \u02c8 u s \u025b f\n";

    private static final String VOWELS = "AIOWYaeiou\u00e6\u0251\u0254\u025b\u025c\u026a\u028c\u028a\u0259";
    private static final String ALLOWED =
            "abdefghijklmnoprstuvwxyz\u00e6\u0251\u0254\u0259\u025b\u025c\u026a\u028a\u028c\u0252\u0268"
                    + "\u00f0\u014b\u0283\u0292\u02a7\u02a4\u03b8\u0279\u0261AIOWY\u02c8\u02cc\u02d0";

    private CustomWords() {
    }

    public static File file(File filesDir) {
        return new File(filesDir, FILE_NAME);
    }

    public static void ensureDefaults(File filesDir) {
        File f = file(filesDir);
        if (!f.isFile() || f.length() == 0) {
            write(filesDir, DEFAULTS);
        }
    }

    public static String read(File filesDir) {
        File f = file(filesDir);
        if (!f.isFile()) {
            return "";
        }
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) > 0) {
                bos.write(buf, 0, r);
            }
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    public static boolean write(File filesDir, String text) {
        try (FileOutputStream out = new FileOutputStream(file(filesDir))) {
            out.write(text.getBytes("UTF-8"));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Adds or replaces one word. Returns the line that was written, or null if it could not be made. */
    public static String put(File filesDir, String word, String respelling) {
        String w = word == null ? "" : word.trim().toLowerCase(Locale.US);
        if (w.isEmpty()) {
            return null;
        }
        String phonemes = toPhonemes(respelling);
        if (phonemes.isEmpty()) {
            return null;
        }
        String line = w + " " + phonemes;
        StringBuilder sb = new StringBuilder();
        for (String old : read(filesDir).split("\n")) {
            String t = old.trim();
            if (t.isEmpty()) {
                continue;
            }
            if (t.split("\\s+")[0].equalsIgnoreCase(w)) {
                continue;
            }
            sb.append(t).append('\n');
        }
        sb.append(line).append('\n');
        return write(filesDir, sb.toString()) ? line : null;
    }

    /** How many words are in the file. */
    public static int count(File filesDir) {
        int n = 0;
        for (String line : read(filesDir).split("\n")) {
            if (!line.trim().isEmpty()) {
                n++;
            }
        }
        return n;
    }

    /**
     * Turns an ordinary respelling such as "yoo-SEF" or "eh-LEH-na" into the voice's symbols.
     * Capital letters mark the stressed syllable. This is an approximation, not a dictionary:
     * it is here so a name can be added from a phone keyboard without knowing any phonetics.
     */
    public static String toPhonemes(String respelling) {
        if (respelling == null) {
            return "";
        }
        String s = respelling.trim();
        if (s.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (String raw : s.split("[-\\s,]+")) {
            if (raw.isEmpty()) {
                continue;
            }
            boolean stressed = false;
            for (int i = 0; i < raw.length(); i++) {
                if (Character.isUpperCase(raw.charAt(i))) {
                    stressed = true;
                    break;
                }
            }
            String lower = raw.toLowerCase(Locale.US).replaceAll("[^a-z']", "");
            if (lower.isEmpty()) {
                continue;
            }
            List<String> ph = syllable(lower);
            if (ph.isEmpty()) {
                continue;
            }
            if (stressed) {
                int at = 0;
                for (int i = 0; i < ph.size(); i++) {
                    if (VOWELS.contains(ph.get(i))) {
                        at = i;
                        break;
                    }
                }
                ph.add(at, "\u02c8");
            }
            if (out.length() > 0) {
                out.append(' ');
            }
            for (int i = 0; i < ph.size(); i++) {
                if (i > 0) {
                    out.append(' ');
                }
                out.append(ph.get(i));
            }
        }
        return clean(out.toString());
    }

    private static List<String> syllable(String w) {
        List<String> out = new ArrayList<>();
        boolean magicE = w.length() >= 3 && w.endsWith("e") && countVowels(w.substring(0, w.length() - 1)) == 1;
        String body = magicE ? w.substring(0, w.length() - 1) : w;
        int i = 0;
        int n = body.length();
        while (i < n) {
            if (i + 3 <= n) {
                String p = map3(body.substring(i, i + 3));
                if (p != null) {
                    add(out, p);
                    i += 3;
                    continue;
                }
            }
            if (i + 2 <= n) {
                String p = map2(body.substring(i, i + 2), i == 0);
                if (p != null) {
                    add(out, p);
                    i += 2;
                    continue;
                }
            }
            add(out, map1(body.charAt(i), i == 0, magicE));
            i++;
        }
        // A word ending in a bare "a" is nearly always a schwa, as in Elena.
        if (body.length() > 1 && body.endsWith("a") && !out.isEmpty()
                && "\u00e6".equals(out.get(out.size() - 1))) {
            out.set(out.size() - 1, "\u0259");
        }
        return out;
    }

    private static String map3(String t) {
        if (t.equals("igh")) {
            return "I";
        }
        if (t.equals("tch")) {
            return "\u02a7";
        }
        if (t.equals("dge")) {
            return "\u02a4";
        }
        return null;
    }

    private static String map2(String t, boolean atStart) {
        switch (t) {
            case "ee": case "ea": case "ie":
                return "i";
            case "uh":
                return "\u028c";
            case "ah":
                return "\u0251";
            case "oh":
                return "O";
            case "eh":
                return "\u025b";
            case "ih":
                return "\u026a";
            case "oo":
                return "u";
            case "ou":
                return "W";
            case "ow": case "oa": case "oe":
                return "O";
            case "oi": case "oy":
                return "Y";
            case "ai": case "ay": case "ei": case "ey":
                return "A";
            case "au": case "aw":
                return "\u0254";
            case "ue": case "ew": case "eu": case "ui":
                return "u";
            case "ar":
                return "\u0251 \u0279";
            case "er": case "ir": case "ur":
                return "\u025c \u0279";
            case "or":
                return "\u0254 \u0279";
            case "sh":
                return "\u0283";
            case "ch":
                return "\u02a7";
            case "th":
                return "\u03b8";
            case "ph":
                return "f";
            case "wh":
                return "w";
            case "ck": case "cc":
                return "k";
            case "ng":
                return "\u014b";
            case "qu":
                return "k w";
            case "gh":
                return "";
            case "kn":
                return atStart ? "n" : "k n";
            case "wr":
                return atStart ? "\u0279" : "w \u0279";
            case "ss": case "zz":
                return t.substring(0, 1);
            case "ll": case "tt": case "dd": case "ff": case "mm": case "nn": case "pp":
            case "rr": case "bb": case "gg":
                return t.substring(0, 1);
            default:
                return null;
        }
    }

    private static String map1(char c, boolean atStart, boolean magicE) {
        switch (c) {
            case 'a':
                return magicE ? "A" : "\u00e6";
            case 'e':
                return magicE ? "i" : "\u025b";
            case 'i':
                return magicE ? "I" : "\u026a";
            case 'o':
                return magicE ? "O" : "\u0251";
            case 'u':
                return magicE ? "u" : "\u028c";
            case 'y':
                return atStart ? "j" : "i";
            case 'c':
                return "k";
            case 'x':
                return "k s";
            case 'q':
                return "k";
            case 'r':
                return "\u0279";
            case 'g':
                return "\u0261";
            case 'j':
                return "\u02a4";
            case '\'':
                return "";
            default:
                return String.valueOf(c);
        }
    }

    private static void add(List<String> out, String phonemes) {
        if (phonemes == null) {
            return;
        }
        for (String p : phonemes.split(" ")) {
            if (!p.isEmpty()) {
                out.add(p);
            }
        }
    }

    private static int countVowels(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            if ("aeiou".indexOf(s.charAt(i)) >= 0) {
                n++;
            }
        }
        return n;
    }

    /** Drops anything the voice has no symbol for, so a bad line cannot stop the engine loading. */
    private static String clean(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ' ') {
                sb.append(' ');
            } else if (ALLOWED.indexOf(c) >= 0) {
                sb.append(c);
            }
        }
        String out = sb.toString().replaceAll("\\s+", " ").trim();
        return out;
    }
}
