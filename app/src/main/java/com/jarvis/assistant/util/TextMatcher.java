package com.jarvis.assistant.util;

import java.util.Locale;

/**
 * Bilingual text helpers: everything is normalised once so the command
 * handlers can match keywords in English <em>and</em> Bangla without
 * repeating themselves.
 */
public final class TextMatcher {

    private TextMatcher() {
    }

    /** Lower-cases, converts Bengali digits (০-৯) to ASCII and collapses spaces. */
    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String s = text.toLowerCase(Locale.ROOT);
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '\u09E6' && c <= '\u09EF') {          // ০..৯
                out.append((char) ('0' + (c - '\u09E6')));
            } else {
                out.append(c);
            }
        }
        return out.toString().replaceAll("\\s+", " ").trim();
    }

    /** @return true when the normalised text contains any of the keywords. */
    public static boolean containsAny(String normalized, String... keywords) {
        if (normalized == null || keywords == null) {
            return false;
        }
        for (String k : keywords) {
            if (k != null && !k.isEmpty() && normalized.contains(k)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Extracts the first integer mentioned in the text.
     *
     * @return the number, or {@code fallback} when there is none
     */
    public static int extractNumber(String normalized, int fallback) {
        if (normalized == null) {
            return fallback;
        }
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (c >= '0' && c <= '9') {
                digits.append(c);
            } else if (digits.length() > 0) {
                break;
            }
        }
        if (digits.length() == 0) {
            return fallback;
        }
        try {
            return Math.min(1000, Integer.parseInt(digits.toString()));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** Words common enough to ignore when scoring a match. */
    public static boolean isNoise(String word) {
        return word == null || word.length() < 3;
    }
}
