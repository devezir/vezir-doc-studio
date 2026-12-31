package com.vezir.docstudio.engine;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TreeSet;

/**
 * Saf Java sayfa araligi ayristiricisi (orn. "1-5, 8, 12-15").
 * 1-tabanli kullanici girdisini 0-tabanli sirali indeks kumesine donusturur.
 */
public final class PageRangeParser {

    private PageRangeParser() {
    }

    public static Set<Integer> parse0Based(String expr, int totalPages) {
        if (expr == null || totalPages <= 0) {
            throw new IllegalArgumentException("Invalid range expression or page count");
        }
        String trimmed = expr.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("Empty range expression");
        }

        TreeSet<Integer> sorted = new TreeSet<>();
        String[] tokens = trimmed.split(",");
        for (String raw : tokens) {
            String token = raw.trim();
            if (token.isEmpty()) {
                throw new IllegalArgumentException("Empty token in range expression");
            }
            int dash = token.indexOf('-');
            if (dash >= 0) {
                if (token.indexOf('-', dash + 1) >= 0) {
                    throw new IllegalArgumentException("Malformed range token: " + token);
                }
                int start = parsePositiveInt(token.substring(0, dash).trim());
                int end = parsePositiveInt(token.substring(dash + 1).trim());
                if (start > end) {
                    int tmp = start;
                    start = end;
                    end = tmp;
                }
                for (int p = start; p <= end; p++) {
                    if (p >= 1 && p <= totalPages) {
                        sorted.add(p - 1);
                    }
                }
            } else {
                int p = parsePositiveInt(token);
                if (p >= 1 && p <= totalPages) {
                    sorted.add(p - 1);
                }
            }
        }

        if (sorted.isEmpty()) {
            throw new IllegalArgumentException("No pages match range within 1.." + totalPages);
        }
        return new LinkedHashSet<>(sorted);
    }

    private static int parsePositiveInt(String s) {
        if (s.isEmpty()) {
            throw new IllegalArgumentException("Missing page number");
        }
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isDigit(s.charAt(i))) {
                throw new IllegalArgumentException("Invalid page number: " + s);
            }
        }
        int val = Integer.parseInt(s);
        if (val <= 0) {
            throw new IllegalArgumentException("Page number must be >= 1");
        }
        return val;
    }
}
