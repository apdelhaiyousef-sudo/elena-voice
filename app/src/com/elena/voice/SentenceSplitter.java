package com.elena.voice;

import java.util.ArrayList;
import java.util.List;

/** Splits text into speakable chunks so audio can start before the whole text is synthesised. */
public final class SentenceSplitter {

    private static final int MAX_CHUNK = 220;
    private static final String[] ABBREV = {
            "mr.", "mrs.", "ms.", "dr.", "prof.", "st.", "vs.", "etc.", "jr.", "sr.", "no.", "e.g.", "i.e.", "fig."
    };

    private SentenceSplitter() {
    }

    public static List<String> split(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        String t = text.replace("\r\n", "\n").replace('\r', '\n');
        StringBuilder cur = new StringBuilder();
        int n = t.length();
        for (int i = 0; i < n; i++) {
            char c = t.charAt(i);
            cur.append(c);
            boolean end = false;
            if (c == '\n') {
                end = true;
            } else if (c == '.' || c == '!' || c == '?' || c == ';' || c == '\u2026') {
                int j = i + 1;
                while (j < n && isCloser(t.charAt(j))) {
                    cur.append(t.charAt(j));
                    j++;
                }
                if (j >= n || Character.isWhitespace(t.charAt(j))) {
                    if (!isAbbreviation(cur)) {
                        end = true;
                    }
                    i = j - 1;
                }
            }
            if (cur.length() >= MAX_CHUNK) {
                int cut = lastBreak(cur);
                if (cut > 0) {
                    add(out, cur.substring(0, cut));
                    String rest = cur.substring(cut);
                    cur.setLength(0);
                    cur.append(rest);
                }
            }
            if (end) {
                add(out, cur.toString());
                cur.setLength(0);
            }
        }
        add(out, cur.toString());
        return out;
    }

    private static boolean isCloser(char c) {
        return c == '"' || c == '\'' || c == ')' || c == ']' || c == '\u201d' || c == '\u2019';
    }

    private static boolean isAbbreviation(CharSequence s) {
        String w = s.toString().trim().toLowerCase();
        for (String a : ABBREV) {
            if (w.endsWith(a)) {
                return true;
            }
        }
        return false;
    }

    private static int lastBreak(CharSequence s) {
        for (int i = s.length() - 1; i > 0; i--) {
            char c = s.charAt(i);
            if (c == ' ' || c == ',' || c == '\n' || c == ';' || c == ':') {
                return i + 1;
            }
        }
        return -1;
    }

    private static void add(List<String> out, String s) {
        String v = s.trim();
        if (!v.isEmpty()) {
            out.add(v);
        }
    }
}
