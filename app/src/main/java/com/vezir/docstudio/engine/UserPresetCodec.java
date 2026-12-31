package com.vezir.docstudio.engine;

import com.vezir.docstudio.model.UserPreset;
import java.util.ArrayList;
import java.util.List;

/**
 * Saf Java UserPreset liste serilestirici/cozumleyici (Android bagimsiz).
 * Kacisli satir bicimi kullanir; bozuk satirlar sessizce atlanir.
 */
public final class UserPresetCodec {

    private UserPresetCodec() {
    }

    public static String encode(List<UserPreset> presets) {
        if (presets == null || presets.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < presets.size(); i++) {
            UserPreset p = presets.get(i);
            if (p == null || p.name.isEmpty()) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(escape(p.name)).append('|')
                    .append(escape(p.paperPresetName != null ? p.paperPresetName : "")).append('|')
                    .append(p.filterId).append('|')
                    .append(p.ocrId).append('|')
                    .append(p.scopeId).append('|')
                    .append(p.formatId).append('|')
                    .append(p.dpi).append('|')
                    .append(p.jpegQuality).append('|')
                    .append(p.nupMode);
        }
        return sb.toString();
    }

    public static List<UserPreset> decode(String raw) {
        List<UserPreset> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        String[] lines = raw.split("\n");
        for (String line : lines) {
            if (line == null || line.isEmpty()) continue;
            List<String> cols = splitEscaped(line);
            if (cols.size() != 9) continue;
            String name = cols.get(0).trim();
            if (name.isEmpty()) continue;
            String paper = cols.get(1).trim();
            try {
                int filterId = Integer.parseInt(cols.get(2));
                int ocrId = Integer.parseInt(cols.get(3));
                int scopeId = Integer.parseInt(cols.get(4));
                int formatId = Integer.parseInt(cols.get(5));
                int dpi = Integer.parseInt(cols.get(6));
                int quality = Integer.parseInt(cols.get(7));
                int nup = Integer.parseInt(cols.get(8));
                out.add(new UserPreset(name, paper.isEmpty() ? null : paper,
                        filterId, ocrId, scopeId, formatId, dpi, quality, nup));
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    private static String escape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') sb.append("\\\\");
            else if (c == '|') sb.append("\\|");
            else if (c == '\n') sb.append("\\n");
            else if (c == '\r') sb.append("");
            else sb.append(c);
        }
        return sb.toString();
    }

    private static List<String> splitEscaped(String line) {
        List<String> cols = new ArrayList<>(9);
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\\' && i + 1 < line.length()) {
                char next = line.charAt(++i);
                if (next == 'n') cur.append('\n');
                else cur.append(next);
            } else if (c == '|') {
                cols.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        cols.add(cur.toString());
        return cols;
    }
}
