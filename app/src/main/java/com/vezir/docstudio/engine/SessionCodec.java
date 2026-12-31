package com.vezir.docstudio.engine;

import com.vezir.docstudio.model.FilterMode;
import com.vezir.docstudio.model.OcrAction;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.PageSizeSpec;
import com.vezir.docstudio.model.PaperSize;
import com.vezir.docstudio.model.SourceFile;
import com.vezir.docstudio.model.TextLayerKind;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Saf Java oturum JSON serilestirici/cozumleyici (Android ve org.json bagimsiz).
 * Guvenlik geregi pdfPassword hicbir zaman diske yazilmaz.
 */
public final class SessionCodec {

    public interface FileExistsCheck {
        boolean exists(String uriOrPath);
    }

    public static final class SessionSnapshot {
        public final List<SourceFile> files;
        public final List<PageItem> pages;

        public SessionSnapshot(List<SourceFile> files, List<PageItem> pages) {
            this.files = files;
            this.pages = pages;
        }
    }

    private SessionCodec() {
    }

    public static String encode(List<SourceFile> files, List<PageItem> pages) {
        StringBuilder sb = new StringBuilder(1024);
        sb.append("{\"files\":[");
        boolean firstFile = true;
        if (files != null) {
            for (SourceFile sf : files) {
                if (sf == null || sf.status != SourceFile.Status.READY) continue;
                if (!firstFile) sb.append(',');
                firstFile = false;
                sb.append('{');
                appendKv(sb, "id", sf.id); sb.append(',');
                appendKv(sb, "uri", sf.uriString); sb.append(',');
                appendKv(sb, "name", sf.displayName); sb.append(',');
                appendKey(sb, "size"); sb.append(sf.sizeBytes).append(',');
                appendKey(sb, "isPdf"); sb.append(sf.isPdf).append(',');
                appendKey(sb, "isTiff"); sb.append(sf.isTiff).append(',');
                appendKey(sb, "pageCount"); sb.append(sf.pageCount).append(',');
                appendKey(sb, "textAnalysisComplete"); sb.append(sf.textAnalysisComplete).append(',');

                appendKey(sb, "textLayerPages");
                sb.append('[');
                for (int i = 0; i < sf.textLayerPages.size(); i++) {
                    if (i > 0) sb.append(',');
                    sb.append(sf.textLayerPages.get(i));
                }
                sb.append("],");

                appendKey(sb, "pageSizesPt");
                sb.append('[');
                for (int i = 0; i < sf.pageSizesPt.size(); i++) {
                    if (i > 0) sb.append(',');
                    float[] pair = sf.pageSizesPt.get(i);
                    sb.append('[').append(pair[0]).append(',').append(pair[1]).append(']');
                }
                sb.append("],");

                appendKey(sb, "pageTextKinds");
                sb.append('[');
                for (int i = 0; i < sf.pageTextKinds.size(); i++) {
                    if (i > 0) sb.append(',');
                    appendStr(sb, sf.pageTextKinds.get(i).name());
                }
                sb.append(']');
                sb.append('}');
            }
        }
        sb.append("],\"pages\":[");
        boolean firstPage = true;
        if (pages != null) {
            for (PageItem p : pages) {
                if (p == null) continue;
                if (!firstPage) sb.append(',');
                firstPage = false;
                sb.append('{');
                appendKv(sb, "id", p.id); sb.append(',');
                appendKv(sb, "sourceFileId", p.sourceFileId); sb.append(',');
                appendKey(sb, "pageIndex1Based"); sb.append(p.pageIndex1Based).append(',');
                appendKey(sb, "rotationDegrees"); sb.append(p.rotationDegrees).append(',');
                appendKey(sb, "bakedRotationDegrees"); sb.append(p.bakedRotationDegrees).append(',');
                appendKv(sb, "filterMode", p.filterMode.name()); sb.append(',');
                appendKey(sb, "sourceWidthPt"); sb.append(p.sourceWidthPt).append(',');
                appendKey(sb, "sourceHeightPt"); sb.append(p.sourceHeightPt).append(',');
                if (p.targetSize != null) {
                    appendKey(sb, "targetSize");
                    sb.append('{');
                    appendKv(sb, "preset", p.targetSize.preset.name()); sb.append(',');
                    appendKey(sb, "wCm"); sb.append(p.targetSize.widthCm).append(',');
                    appendKey(sb, "hCm"); sb.append(p.targetSize.heightCm);
                    sb.append("},");
                }
                appendKv(sb, "textLayerKind", p.textLayerKind.name()); sb.append(',');
                appendKv(sb, "ocrAction", p.ocrAction.name()); sb.append(',');
                appendKey(sb, "geometryModified"); sb.append(p.geometryModified);
                if (p.editedImagePath != null) {
                    sb.append(',');
                    appendKv(sb, "editedImagePath", p.editedImagePath);
                }
                sb.append('}');
            }
        }
        sb.append("]}");
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    public static SessionSnapshot decode(String json, FileExistsCheck existsCheck) {
        List<SourceFile> restoredFiles = new ArrayList<>();
        List<PageItem> restoredPages = new ArrayList<>();
        if (json == null || json.trim().isEmpty()) {
            return new SessionSnapshot(restoredFiles, restoredPages);
        }
        Object parsed = new JsonParser(json).parseValue();
        if (!(parsed instanceof Map)) {
            return new SessionSnapshot(restoredFiles, restoredPages);
        }
        Map<String, Object> root = (Map<String, Object>) parsed;
        Object filesObj = root.get("files");
        if (!(filesObj instanceof List)) {
            return new SessionSnapshot(restoredFiles, restoredPages);
        }
        Set<String> validFileIds = new HashSet<>();
        for (Object item : (List<Object>) filesObj) {
            if (!(item instanceof Map)) continue;
            Map<String, Object> o = (Map<String, Object>) item;
            String uriStr = optStr(o, "uri", "");
            if (existsCheck != null && !existsCheck.exists(uriStr)) continue;
            String id = optStr(o, "id", null);
            if (id == null || id.isEmpty()) continue;

            SourceFile sf = new SourceFile(
                    id, uriStr, optStr(o, "name", "document"),
                    optLong(o, "size", 0L),
                    optBool(o, "isPdf", false),
                    optBool(o, "isTiff", false));
            sf.pageCount = Math.max(1, (int) optLong(o, "pageCount", 1L));
            sf.textAnalysisComplete = optBool(o, "textAnalysisComplete", true);

            Object tlObj = o.get("textLayerPages");
            if (tlObj instanceof List) {
                for (Object n : (List<Object>) tlObj) {
                    if (n instanceof Number) sf.textLayerPages.add(((Number) n).intValue());
                }
            }
            Object szObj = o.get("pageSizesPt");
            if (szObj instanceof List) {
                for (Object pairObj : (List<Object>) szObj) {
                    if (pairObj instanceof List) {
                        List<Object> pair = (List<Object>) pairObj;
                        if (pair.size() >= 2 && pair.get(0) instanceof Number && pair.get(1) instanceof Number) {
                            sf.pageSizesPt.add(new float[]{
                                    ((Number) pair.get(0)).floatValue(),
                                    ((Number) pair.get(1)).floatValue()
                            });
                        }
                    }
                }
            }
            Object tkObj = o.get("pageTextKinds");
            if (tkObj instanceof List) {
                for (Object s : (List<Object>) tkObj) {
                    if (s instanceof String) {
                        sf.pageTextKinds.add(parseEnum(TextLayerKind.class, (String) s, TextLayerKind.NONE));
                    }
                }
            }
            sf.status = SourceFile.Status.READY;
            restoredFiles.add(sf);
            validFileIds.add(id);
        }
        if (restoredFiles.isEmpty()) {
            return new SessionSnapshot(restoredFiles, restoredPages);
        }

        Object pagesObj = root.get("pages");
        if (pagesObj instanceof List) {
            for (Object item : (List<Object>) pagesObj) {
                if (!(item instanceof Map)) continue;
                Map<String, Object> o = (Map<String, Object>) item;
                String sfId = optStr(o, "sourceFileId", "");
                if (!validFileIds.contains(sfId)) continue;
                String id = optStr(o, "id", null);
                if (id == null || id.isEmpty()) continue;

                PageItem p = new PageItem(id, sfId, (int) optLong(o, "pageIndex1Based", 1L));
                p.rotationDegrees = (int) optLong(o, "rotationDegrees", 0L);
                p.bakedRotationDegrees = (int) optLong(o, "bakedRotationDegrees", 0L);
                p.filterMode = parseEnum(FilterMode.class, optStr(o, "filterMode", null), FilterMode.ORIGINAL);
                p.sourceWidthPt = (float) optDouble(o, "sourceWidthPt", PaperSize.A4.widthPt());
                p.sourceHeightPt = (float) optDouble(o, "sourceHeightPt", PaperSize.A4.heightPt());

                Object tsObj = o.get("targetSize");
                if (tsObj instanceof Map) {
                    Map<String, Object> ts = (Map<String, Object>) tsObj;
                    PaperSize ps = parseEnum(PaperSize.class, optStr(ts, "preset", null), PaperSize.A4);
                    if (ps == PaperSize.CUSTOM) {
                        p.targetSize = PageSizeSpec.ofCustomCm(
                                (float) optDouble(ts, "wCm", 21.0),
                                (float) optDouble(ts, "hCm", 29.7));
                    } else {
                        p.targetSize = PageSizeSpec.ofPreset(ps);
                    }
                }
                p.textLayerKind = parseEnum(TextLayerKind.class, optStr(o, "textLayerKind", null), TextLayerKind.NONE);
                p.ocrAction = parseEnum(OcrAction.class, optStr(o, "ocrAction", null), OcrAction.KEEP);
                p.geometryModified = optBool(o, "geometryModified", false);
                String editedPath = optStr(o, "editedImagePath", null);
                if (editedPath != null && !editedPath.isEmpty()
                        && (existsCheck == null || existsCheck.exists(editedPath))) {
                    p.editedImagePath = editedPath;
                }
                restoredPages.add(p);
            }
        }
        return new SessionSnapshot(restoredFiles, restoredPages);
    }

    private static void appendKey(StringBuilder sb, String key) {
        appendStr(sb, key);
        sb.append(':');
    }

    private static void appendKv(StringBuilder sb, String key, String value) {
        appendKey(sb, key);
        appendStr(sb, value);
    }

    private static void appendStr(StringBuilder sb, String s) {
        if (s == null) {
            sb.append("null");
            return;
        }
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        String hex = Integer.toHexString(c);
                        sb.append("\\u");
                        for (int k = hex.length(); k < 4; k++) sb.append('0');
                        sb.append(hex);
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
    }

    private static String optStr(Map<String, Object> m, String k, String def) {
        Object v = m.get(k);
        return (v instanceof String) ? (String) v : def;
    }

    private static long optLong(Map<String, Object> m, String k, long def) {
        Object v = m.get(k);
        return (v instanceof Number) ? ((Number) v).longValue() : def;
    }

    private static double optDouble(Map<String, Object> m, String k, double def) {
        Object v = m.get(k);
        return (v instanceof Number) ? ((Number) v).doubleValue() : def;
    }

    private static boolean optBool(Map<String, Object> m, String k, boolean def) {
        Object v = m.get(k);
        return (v instanceof Boolean) ? (Boolean) v : def;
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> cls, String name, E fallback) {
        if (name == null || name.isEmpty()) return fallback;
        try {
            return Enum.valueOf(cls, name);
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    /**
     * Kucuk, bagimsiz RFC 8259 JSON cozumleyici (org.json bagimliligini kaldirmak icin).
     */
    private static final class JsonParser {
        private final String s;
        private int pos = 0;

        JsonParser(String s) {
            this.s = s;
        }

        Object parseValue() {
            skipWs();
            if (pos >= s.length()) return null;
            char c = s.charAt(pos);
            if (c == '{') return parseObject();
            if (c == '[') return parseArray();
            if (c == '"') return parseString();
            if (c == 't' && s.startsWith("true", pos)) { pos += 4; return Boolean.TRUE; }
            if (c == 'f' && s.startsWith("false", pos)) { pos += 5; return Boolean.FALSE; }
            if (c == 'n' && s.startsWith("null", pos)) { pos += 4; return null; }
            return parseNumber();
        }

        private Map<String, Object> parseObject() {
            Map<String, Object> map = new HashMap<>();
            pos++; // '{'
            skipWs();
            if (pos < s.length() && s.charAt(pos) == '}') { pos++; return map; }
            while (pos < s.length()) {
                skipWs();
                if (pos >= s.length() || s.charAt(pos) != '"') break;
                String key = parseString();
                skipWs();
                if (pos >= s.length() || s.charAt(pos) != ':') break;
                pos++;
                Object val = parseValue();
                map.put(key, val);
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ',') {
                    pos++;
                    continue;
                }
                if (pos < s.length() && s.charAt(pos) == '}') {
                    pos++;
                }
                break;
            }
            return map;
        }

        private List<Object> parseArray() {
            List<Object> list = new ArrayList<>();
            pos++; // '['
            skipWs();
            if (pos < s.length() && s.charAt(pos) == ']') { pos++; return list; }
            while (pos < s.length()) {
                list.add(parseValue());
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ',') {
                    pos++;
                    continue;
                }
                if (pos < s.length() && s.charAt(pos) == ']') {
                    pos++;
                }
                break;
            }
            return list;
        }

        private String parseString() {
            pos++; // '"'
            StringBuilder sb = new StringBuilder();
            while (pos < s.length()) {
                char c = s.charAt(pos++);
                if (c == '"') return sb.toString();
                if (c == '\\' && pos < s.length()) {
                    char e = s.charAt(pos++);
                    switch (e) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u':
                            if (pos + 4 <= s.length()) {
                                int cp = Integer.parseInt(s.substring(pos, pos + 4), 16);
                                sb.append((char) cp);
                                pos += 4;
                            }
                            break;
                        default: sb.append(e);
                    }
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }

        private Number parseNumber() {
            int start = pos;
            if (pos < s.length() && s.charAt(pos) == '-') pos++;
            while (pos < s.length() && Character.isDigit(s.charAt(pos))) pos++;
            boolean isFloat = false;
            if (pos < s.length() && s.charAt(pos) == '.') {
                isFloat = true;
                pos++;
                while (pos < s.length() && Character.isDigit(s.charAt(pos))) pos++;
            }
            if (pos < s.length() && (s.charAt(pos) == 'e' || s.charAt(pos) == 'E')) {
                isFloat = true;
                pos++;
                if (pos < s.length() && (s.charAt(pos) == '+' || s.charAt(pos) == '-')) pos++;
                while (pos < s.length() && Character.isDigit(s.charAt(pos))) pos++;
            }
            String token = s.substring(start, pos);
            try {
                if (isFloat) return Double.parseDouble(token);
                return Long.parseLong(token);
            } catch (NumberFormatException e) {
                return 0L;
            }
        }

        private void skipWs() {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') pos++;
                else break;
            }
        }
    }
}
