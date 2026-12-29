package com.vezir.docstudio.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import com.vezir.docstudio.engine.BitmapFilterUtils;
import com.vezir.docstudio.engine.PdfRenderEngine;
import com.vezir.docstudio.engine.TiffReader;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.SourceFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Calisma oturumu boyunca eklenen kaynak dosyalari ve sayfa ogelerini tutar.
 */
public final class StudioSession {

    private static final StudioSession INSTANCE = new StudioSession();

    private final List<SourceFile> files = new ArrayList<>();
    private final List<PageItem> pages = new ArrayList<>();
    private int fileCounter = 0;
    private int pageCounter = 0;

    private StudioSession() {
    }

    public static StudioSession get() {
        return INSTANCE;
    }

    public synchronized List<SourceFile> getFiles() {
        return new ArrayList<>(files);
    }

    public synchronized List<PageItem> getPages() {
        return new ArrayList<>(pages);
    }

    public synchronized SourceFile findFileById(String id) {
        for (SourceFile f : files) {
            if (f.id.equals(id)) return f;
        }
        return null;
    }

    public synchronized SourceFile addFile(String uriStr, String displayName,
                                           long sizeBytes, boolean isPdf, boolean isTiff) {
        String id = "f_" + (++fileCounter);
        SourceFile sf = new SourceFile(id, uriStr, displayName, sizeBytes, isPdf, isTiff);
        if (!isPdf && !isTiff) {
            sf.pageCount = 1;
            sf.status = SourceFile.Status.READY;
        }
        files.add(sf);
        return sf;
    }

    public synchronized void removeFile(String fileId) {
        for (int i = files.size() - 1; i >= 0; i--) {
            SourceFile sf = files.get(i);
            if (sf.id.equals(fileId)) {
                deleteImportedFile(sf);
                files.remove(i);
            }
        }
        for (int i = pages.size() - 1; i >= 0; i--) {
            if (pages.get(i).sourceFileId.equals(fileId)) {
                deleteEditedFile(pages.get(i));
                pages.remove(i);
            }
        }
    }

    public synchronized void moveFile(int index, int delta) {
        int target = index + delta;
        if (index < 0 || index >= files.size() || target < 0 || target >= files.size()) return;
        Collections.swap(files, index, target);
        if (!pages.isEmpty()) {
            reorderPagesByFileOrder();
        }
    }

    private void reorderPagesByFileOrder() {
        Map<String, List<PageItem>> byFile = new HashMap<>();
        for (PageItem p : pages) {
            List<PageItem> list = byFile.get(p.sourceFileId);
            if (list == null) {
                list = new ArrayList<>();
                byFile.put(p.sourceFileId, list);
            }
            list.add(p);
        }
        List<PageItem> reordered = new ArrayList<>(pages.size());
        for (SourceFile sf : files) {
            List<PageItem> list = byFile.remove(sf.id);
            if (list != null) {
                reordered.addAll(list);
            }
        }
        for (List<PageItem> rem : byFile.values()) {
            reordered.addAll(rem);
        }
        pages.clear();
        pages.addAll(reordered);
    }

    public synchronized void clearAll() {
        for (PageItem p : pages) {
            deleteEditedFile(p);
        }
        for (SourceFile sf : files) {
            deleteImportedFile(sf);
        }
        files.clear();
        pages.clear();
    }

    public synchronized boolean hasAnalyzingFiles() {
        for (SourceFile sf : files) {
            if (sf.status == SourceFile.Status.ANALYZING) {
                return true;
            }
        }
        return false;
    }

    /**
     * Henuz page listesine eklenmemis ve READY durumundaki dosyalardan PageItem ogelerini olusturur.
     * ANALYZING veya ERROR dosyalari atlanir (sahte 1 sayfa olusmasini onler).
     */
    public synchronized void ensurePagesBuilt() {
        for (SourceFile sf : files) {
            if (sf.status != SourceFile.Status.READY) {
                continue;
            }
            boolean exists = false;
            for (PageItem p : pages) {
                if (p.sourceFileId.equals(sf.id)) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                int count = Math.max(1, sf.pageCount);
                for (int i = 1; i <= count; i++) {
                    PageItem item = new PageItem("p_" + (++pageCounter), sf.id, i);
                    float[] sz = sf.getPageSizePt(i - 1);
                    item.sourceWidthPt = sz[0];
                    item.sourceHeightPt = sz[1];
                    item.textLayerKind = sf.getPageTextKind(i - 1);
                    pages.add(item);
                }
            }
        }
    }

    /**
     * En az bir silinmemis sayfasi kalan dosya sayisini dondurur (Batch sayaci icin).
     */
    public synchronized int countNonEmptyFiles() {
        if (files.isEmpty()) return 0;
        if (pages.isEmpty()) return files.size();
        Set<String> present = new HashSet<>();
        for (PageItem p : pages) {
            present.add(p.sourceFileId);
        }
        int count = 0;
        for (SourceFile sf : files) {
            if (present.contains(sf.id)) {
                count++;
            }
        }
        return count;
    }

    public synchronized void removePage(int index) {
        if (index >= 0 && index < pages.size()) {
            deleteEditedFile(pages.remove(index));
        }
    }

    public synchronized void replacePages(List<PageItem> updated) {
        Set<String> keptIds = new HashSet<>();
        Set<String> keptFileIds = new HashSet<>();
        for (PageItem p : updated) {
            keptIds.add(p.id);
            keptFileIds.add(p.sourceFileId);
        }
        for (PageItem old : pages) {
            if (!keptIds.contains(old.id)) {
                deleteEditedFile(old);
            }
        }
        pages.clear();
        pages.addAll(updated);

        // Tum sayfalari silinen dosyalari files listesinden de kaldir
        for (int i = files.size() - 1; i >= 0; i--) {
            SourceFile sf = files.get(i);
            if (!keptFileIds.contains(sf.id)) {
                deleteImportedFile(sf);
                files.remove(i);
            }
        }
    }

    public static Bitmap loadFullBitmap(Context ctx, PageItem page) throws IOException {
        if (page.isEditedRaster()) {
            Bitmap b = BitmapFilterUtils.decodeSampledFile(
                    new File(page.editedImagePath), BitmapFilterUtils.DEFAULT_MAX_PIXELS);
            if (b != null) {
                Bitmap rot = BitmapFilterUtils.rotateIfNeeded(b, page.rotationDegrees);
                if (rot != b) b.recycle();
                return rot;
            }
        }
        SourceFile sf = get().findFileById(page.sourceFileId);
        if (sf == null) return null;
        Uri uri = Uri.parse(sf.uriString);

        if (sf.isPdf) {
            PdfRenderEngine.RenderedPage rp = PdfRenderEngine.renderPageAtDpi(
                    ctx, uri, Math.max(0, page.pageIndex1Based - 1), 300);
            Bitmap rot = BitmapFilterUtils.rotateIfNeeded(rp.bitmap, page.rotationDegrees);
            if (rot != rp.bitmap) rp.bitmap.recycle();
            return rot;
        }
        if (sf.isTiff) {
            Bitmap b = TiffReader.readSinglePage(ctx, uri, Math.max(0, page.pageIndex1Based - 1));
            Bitmap rot = BitmapFilterUtils.rotateIfNeeded(b, page.rotationDegrees);
            if (rot != b && b != null) b.recycle();
            return rot;
        }
        Bitmap b = BitmapFilterUtils.decodeSampledBitmap(ctx, uri, BitmapFilterUtils.DEFAULT_MAX_PIXELS);
        if (b == null) return null;
        Bitmap rot = BitmapFilterUtils.rotateIfNeeded(b, page.rotationDegrees);
        if (rot != b) b.recycle();
        return rot;
    }

    public static String saveTempEditedBitmap(Context ctx, PageItem page, Bitmap bitmap) throws IOException {
        File dir = new File(ctx.getCacheDir(), "edited_pages");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        File out = new File(dir, page.id + "_" + System.currentTimeMillis() + ".png");
        File tmp = new File(dir, out.getName() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos);
        }
        if (!tmp.renameTo(out)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("Could not rename edited page temp file");
        }
        deleteEditedFile(page);
        page.editedImagePath = out.getAbsolutePath();
        return page.editedImagePath;
    }

    /**
     * content:// baglantisini tek seferde uygulamanin yerel onbellegine (cacheDir/imports) kopyalar.
     * Tek seferlik stream ve suresi dolan URI izinlerinden kaynaklanan 0-bayt EOF hatalarini onler.
     */
    public static File copySourceToLocalCache(Context ctx, SourceFile sf) throws IOException {
        Uri uri = Uri.parse(sf.uriString);
        if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getPath() != null) {
            File existing = new File(uri.getPath());
            if (existing.exists() && existing.length() > 0) {
                return existing;
            }
        }

        File dir = new File(ctx.getCacheDir(), "imports");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        String ext = sf.isPdf ? ".pdf" : (sf.isTiff ? ".tif" : ".img");
        File out = new File(dir, sf.id + "_" + System.currentTimeMillis() + ext);
        File tmp = new File(dir, out.getName() + ".tmp");

        long total = 0L;
        try (InputStream is = ctx.getContentResolver().openInputStream(uri);
             FileOutputStream fos = new FileOutputStream(tmp)) {
            if (is == null) {
                throw new IOException("Cannot open input stream for imported file");
            }
            byte[] buf = new byte[16384];
            int n;
            while ((n = is.read(buf)) != -1) {
                fos.write(buf, 0, n);
                total += n;
            }
        }
        if (total == 0L) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("Imported file is empty (0 bytes)");
        }
        if (!tmp.renameTo(out)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("Could not finalize imported cache file");
        }
        sf.uriString = Uri.fromFile(out).toString();
        if (sf.sizeBytes <= 0L) {
            sf.sizeBytes = total;
        }
        return out;
    }

    private static void deleteImportedFile(SourceFile sf) {
        if (sf == null || sf.uriString == null) return;
        try {
            Uri uri = Uri.parse(sf.uriString);
            if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getPath() != null) {
                File f = new File(uri.getPath());
                String path = f.getAbsolutePath().toLowerCase(Locale.US);
                if (path.contains("imports") && f.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static void deleteEditedFile(PageItem p) {
        if (p != null && p.editedImagePath != null) {
            File f = new File(p.editedImagePath);
            if (f.exists()) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
            p.editedImagePath = null;
        }
    }
}
