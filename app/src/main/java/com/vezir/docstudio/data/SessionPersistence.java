package com.vezir.docstudio.data;

import android.content.Context;
import android.net.Uri;
import com.vezir.docstudio.engine.SessionCodec;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.SourceFile;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Surec olumune (process death) karsi oturum anlik goruntusunu filesDir/session_state.json
 * icinde saklar (JSON serilestirme saf Java SessionCodec uzerinden, parola saklanmaz)
 * ve yetim cache dosyalarini temizler.
 */
public final class SessionPersistence {

    private static final String STATE_FILE = "session_state.json";

    private SessionPersistence() {
    }

    public static void save(Context ctx) {
        if (ctx == null) return;
        try {
            List<SourceFile> files = StudioSession.get().getFiles();
            List<PageItem> pages = StudioSession.get().getPages();
            File stateFile = new File(ctx.getFilesDir(), STATE_FILE);
            if (files.isEmpty()) {
                if (stateFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    stateFile.delete();
                }
                return;
            }

            String json = SessionCodec.encode(files, pages);
            File tmp = new File(ctx.getFilesDir(), STATE_FILE + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(json.getBytes(StandardCharsets.UTF_8));
            }
            if (!tmp.renameTo(stateFile)) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        } catch (Exception ignored) {
        }
    }

    public static void restoreIfEmpty(Context ctx) {
        if (ctx == null || !StudioSession.get().getFiles().isEmpty()) return;
        File stateFile = new File(ctx.getFilesDir(), STATE_FILE);
        if (!stateFile.exists() || stateFile.length() == 0) return;

        try {
            byte[] buf = new byte[(int) stateFile.length()];
            try (FileInputStream fis = new FileInputStream(stateFile)) {
                int read = 0;
                while (read < buf.length) {
                    int n = fis.read(buf, read, buf.length - read);
                    if (n < 0) break;
                    read += n;
                }
            }
            String json = new String(buf, StandardCharsets.UTF_8);
            SessionCodec.SessionSnapshot snap = SessionCodec.decode(json, SessionPersistence::localPathExists);
            if (!snap.files.isEmpty()) {
                StudioSession.get().restoreState(snap.files, snap.pages);
            }
        } catch (Exception ignored) {
        }
    }

    public static void clear(Context ctx) {
        if (ctx == null) return;
        File stateFile = new File(ctx.getFilesDir(), STATE_FILE);
        if (stateFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            stateFile.delete();
        }
    }

    /**
     * StudioSession tarafindan referans verilmeyen yetim imports/edited_pages/camera dosyalarini siler.
     */
    public static void cleanupOrphanCache(Context ctx) {
        if (ctx == null) return;
        try {
            Set<String> keepPaths = new HashSet<>();
            for (SourceFile sf : StudioSession.get().getFiles()) {
                if (sf.uriString != null) {
                    Uri u = Uri.parse(sf.uriString);
                    if ("file".equalsIgnoreCase(u.getScheme()) && u.getPath() != null) {
                        keepPaths.add(new File(u.getPath()).getCanonicalPath());
                    }
                }
            }
            for (PageItem p : StudioSession.get().getPages()) {
                if (p.editedImagePath != null) {
                    keepPaths.add(new File(p.editedImagePath).getCanonicalPath());
                }
            }
            long now = System.currentTimeMillis();
            for (String dirName : new String[]{"imports", "edited_pages", "camera"}) {
                File dir = new File(ctx.getCacheDir(), dirName);
                if (!dir.exists() || !dir.isDirectory()) continue;
                File[] children = dir.listFiles();
                if (children == null) continue;
                for (File f : children) {
                    if (!f.isFile()) continue;
                    // Son 10 dk icinde olusturulan dosyalari (aktif kamera/ice aktarma) koru
                    if (now - f.lastModified() < 10 * 60 * 1000L) continue;
                    if (!keepPaths.contains(f.getCanonicalPath())) {
                        //noinspection ResultOfMethodCallIgnored
                        f.delete();
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static boolean localPathExists(String uriOrPath) {
        if (uriOrPath == null || uriOrPath.isEmpty()) return false;
        try {
            Uri u = Uri.parse(uriOrPath);
            if ("file".equalsIgnoreCase(u.getScheme()) && u.getPath() != null) {
                File f = new File(u.getPath());
                return f.exists() && f.length() > 0;
            }
            File direct = new File(uriOrPath);
            return direct.exists() && direct.length() > 0;
        } catch (Exception e) {
            return false;
        }
    }
}
