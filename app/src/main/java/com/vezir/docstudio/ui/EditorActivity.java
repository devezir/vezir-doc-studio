package com.vezir.docstudio.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.vezir.docstudio.R;
import com.vezir.docstudio.data.AppPrefs;
import com.vezir.docstudio.data.ErrorLogStore;
import com.vezir.docstudio.data.SessionPersistence;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.data.ThemeHelper;
import com.vezir.docstudio.data.export.ExportResources;
import com.vezir.docstudio.engine.BitmapFilterUtils;
import com.vezir.docstudio.engine.CornerDetector;
import com.vezir.docstudio.engine.DeskewEngine;
import com.vezir.docstudio.engine.OcrEngine;
import com.vezir.docstudio.engine.PdfRenderEngine;
import com.vezir.docstudio.engine.PerspectiveWarper;
import com.vezir.docstudio.engine.TessdataManager;
import com.vezir.docstudio.engine.ToneAdjuster;
import com.vezir.docstudio.model.CornerPoint;
import com.vezir.docstudio.model.FilterMode;
import com.vezir.docstudio.model.OcrWord;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.SourceFile;
import com.vezir.docstudio.model.StudioModule;
import com.vezir.docstudio.model.TextLayerKind;
import com.vezir.docstudio.ui.editor.EditorSessionState;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Asama 3: Tam ekran editor.
 * Buyutecli 4-kose + 4-kenar ortasi secimi, OpenCV otomatik kose bulma, perspektif duzeltme,
 * leke silici firca + geri al, yikici olmayan filtre onizlemesi ve onceki/sonraki sayfa gecisi.
 */
public class EditorActivity extends Activity {

    public static final String EXTRA_PAGE_INDEX = "page_index";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private int pageIndex;
    private Bitmap originalLoadedBitmap;
    private Bitmap cleanWorkingBitmap;
    private boolean previewFilterShowing = false;
    private boolean rasterDirty = false;
    private boolean geometryDirty = false;
    private int editorRotatedDeg = 0;
    private FilterMode pendingFilterMode = FilterMode.ORIGINAL;

    private CornerCropView cropView;
    private TextView titleText;
    private TextView statusText;
    private Button eraserBtn;
    private Button eraserSizeBtn;
    private int eraserSizeIdx = 1; // 0=kucuk(18), 1=orta(32), 2=buyuk(56)

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.applyTheme(this);
        super.onCreate(savedInstanceState);
        pageIndex = getIntent().getIntExtra(EXTRA_PAGE_INDEX, 0);
        buildUi();
        loadCurrentPage();
    }

    @Override
    protected void onPause() {
        super.onPause();
        SessionPersistence.save(this);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
        if (cropView != null) {
            cropView.release();
        }
        recycleSafe(cleanWorkingBitmap);
        cleanWorkingBitmap = null;
        recycleSafe(originalLoadedBitmap);
        originalLoadedBitmap = null;
    }

    private static void recycleSafe(Bitmap b) {
        if (b != null && !b.isRecycled()) {
            b.recycle();
        }
    }

    private void buildUi() {
        int bg = ThemeHelper.resolveColor(this, R.attr.dsBgColor);
        int pad = ThemeHelper.dp(this, 8);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);

        // Ust bar: Sadece Kapat (sol) ve Kaydet (sag)
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(pad, pad, pad, pad);

        Button backBtn = UiKit.makeCompactButton(this, "✕", false);
        backBtn.setMinWidth(ThemeHelper.dp(this, 44));
        backBtn.setMinimumWidth(ThemeHelper.dp(this, 44));
        backBtn.setOnClickListener(v -> confirmLeaveIfDirty(this::finish));
        top.addView(backBtn);

        View topSpacer = new View(this);
        topSpacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        top.addView(topSpacer);

        Button saveBtn = UiKit.makeCompactButton(this, getString(R.string.btn_save), true);
        saveBtn.setOnClickListener(v -> savePage(null));
        top.addView(saveBtn);
        root.addView(top);

        statusText = UiKit.makeText(this, "", 11.5f, true);
        statusText.setPadding(pad, 0, pad, ThemeHelper.dp(this, 4));
        root.addView(statusText);

        // Ana canvas
        cropView = new CornerCropView(this);
        cropView.setOnEraseListener(() -> rasterDirty = true);
        cropView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(cropView);

        // Alt panel: 1) Sayfa X / Y -> 2) Onceki / Sonraki -> 3) Arac cubugu
        LinearLayout bottomPanel = new LinearLayout(this);
        bottomPanel.setOrientation(LinearLayout.VERTICAL);
        bottomPanel.setBackgroundColor(ThemeHelper.resolveColor(this, R.attr.dsCardBgColor));
        bottomPanel.setPadding(0, ThemeHelper.dp(this, 6), 0, 0);

        titleText = UiKit.makeText(this, "", 13.5f, false);
        titleText.setGravity(Gravity.CENTER);
        titleText.setTypeface(null, android.graphics.Typeface.BOLD);
        titleText.setPadding(pad, 0, pad, ThemeHelper.dp(this, 4));
        bottomPanel.addView(titleText);

        LinearLayout navRow = new LinearLayout(this);
        navRow.setOrientation(LinearLayout.HORIZONTAL);
        navRow.setGravity(Gravity.CENTER);
        navRow.setPadding(pad, 0, pad, ThemeHelper.dp(this, 4));

        Button prevBtn = UiKit.makeCompactButton(this, "◀", false);
        prevBtn.setMinWidth(ThemeHelper.dp(this, 56));
        prevBtn.setMinimumWidth(ThemeHelper.dp(this, 56));
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLp.setMarginEnd(ThemeHelper.dp(this, 12));
        prevBtn.setLayoutParams(pLp);
        prevBtn.setOnClickListener(v -> navigate(-1));
        navRow.addView(prevBtn);

        Button nextBtn = UiKit.makeCompactButton(this, "▶", false);
        nextBtn.setMinWidth(ThemeHelper.dp(this, 56));
        nextBtn.setMinimumWidth(ThemeHelper.dp(this, 56));
        nextBtn.setOnClickListener(v -> navigate(1));
        navRow.addView(nextBtn);
        bottomPanel.addView(navRow);

        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setPadding(pad, ThemeHelper.dp(this, 4), pad, pad);

        boolean advancedTools = AppPrefs.isModuleEnabled(this, StudioModule.ADVANCED_TOOLS);
        addTool(tools, getString(R.string.btn_auto_corners), v -> autoDetect());
        addTool(tools, getString(R.string.btn_warp_crop), v -> applyWarp());
        if (advancedTools) {
            addTool(tools, getString(R.string.btn_deskew), v -> applyDeskew());
        }
        addTool(tools, getString(R.string.btn_reset_corners), v -> cropView.resetCorners());
        addTool(tools, getString(R.string.btn_rotate), v -> rotateCurrent());

        eraserBtn = UiKit.makeCompactButton(this, getString(R.string.btn_eraser), false);
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eLp.setMarginEnd(ThemeHelper.dp(this, 6));
        eraserBtn.setLayoutParams(eLp);
        eraserBtn.setOnClickListener(v -> toggleEraser());
        tools.addView(eraserBtn);

        eraserSizeBtn = UiKit.makeCompactButton(this, getString(R.string.sig_size_medium), false);
        LinearLayout.LayoutParams esLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        esLp.setMarginEnd(ThemeHelper.dp(this, 6));
        eraserSizeBtn.setLayoutParams(esLp);
        eraserSizeBtn.setVisibility(View.GONE);
        eraserSizeBtn.setOnClickListener(v -> cycleEraserSize());
        tools.addView(eraserSizeBtn);

        addTool(tools, getString(R.string.btn_undo), v -> {
            if (cropView.undo()) {
                previewFilterShowing = false;
                snapshotCleanIfShowing();
                if (pendingFilterMode != FilterMode.ORIGINAL) {
                    showFilterPreviewAsync(pendingFilterMode, null);
                }
            }
        });
        addTool(tools, getString(R.string.btn_apply_magic), v -> applyFilterPreview(FilterMode.MAGIC_COLOR));
        addTool(tools, getString(R.string.btn_apply_bw), v -> applyFilterPreview(FilterMode.BW_ADAPTIVE));
        addTool(tools, getString(R.string.btn_apply_orig), v -> applyFilterPreview(FilterMode.ORIGINAL));
        if (advancedTools) {
            addTool(tools, getString(R.string.btn_tone_adjust), v -> showToneAdjustDialog());
            addTool(tools, getString(R.string.btn_view_text), v -> extractAndShowPageText());
        }
        if (AppPrefs.isModuleEnabled(this, StudioModule.SIGNATURE_DRAW)) {
            addTool(tools, getString(R.string.btn_add_signature), v -> showSignatureDialog());
        }

        scroll.addView(tools);
        bottomPanel.addView(scroll);
        root.addView(bottomPanel);
        setContentView(root);
        UiKit.applySystemBarInsets(root);
    }

    private void addTool(LinearLayout bar, String text, View.OnClickListener l) {
        Button b = UiKit.makeCompactButton(this, text, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(ThemeHelper.dp(this, 6));
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        bar.addView(b);
    }

    @Override
    public void onBackPressed() {
        confirmLeaveIfDirty(super::onBackPressed);
    }

    private boolean hasUnsavedChanges() {
        List<PageItem> pages = StudioSession.get().getPages();
        FilterMode savedFilter = (pageIndex >= 0 && pageIndex < pages.size())
                ? pages.get(pageIndex).filterMode : FilterMode.ORIGINAL;
        return rasterDirty
                || geometryDirty
                || editorRotatedDeg != 0
                || (cropView != null && cropView.hasModifiedCorners())
                || pendingFilterMode != savedFilter;
    }

    private void confirmLeaveIfDirty(final Runnable onProceed) {
        if (!hasUnsavedChanges()) {
            onProceed.run();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.editor_unsaved_title)
                .setMessage(R.string.editor_unsaved_msg)
                .setPositiveButton(R.string.btn_save, (d, w) -> savePage(onProceed))
                .setNeutralButton(R.string.btn_discard, (d, w) -> onProceed.run())
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    private void navigate(int delta) {
        final int total = StudioSession.get().getPages().size();
        final int next = pageIndex + delta;
        if (next >= 0 && next < total) {
            confirmLeaveIfDirty(() -> {
                pageIndex = next;
                loadCurrentPage();
            });
        }
    }

    private void loadCurrentPage() {
        List<PageItem> pages = StudioSession.get().getPages();
        if (pageIndex < 0 || pageIndex >= pages.size()) {
            finish();
            return;
        }
        final PageItem page = pages.get(pageIndex);
        pendingFilterMode = page.filterMode;
        previewFilterShowing = false;
        rasterDirty = false;
        geometryDirty = false;
        editorRotatedDeg = 0;
        cropView.setEraserMode(false);
        eraserBtn.setTextColor(ThemeHelper.resolveColor(this, R.attr.dsTextMainColor));
        if (eraserSizeBtn != null) eraserSizeBtn.setVisibility(View.GONE);

        titleText.setText(getString(R.string.editor_title, pageIndex + 1, pages.size()));
        statusText.setText(getString(R.string.status_analyzing));

        executor.execute(() -> {
            try {
                Bitmap full = StudioSession.loadFullBitmap(EditorActivity.this, page);
                mainHandler.post(() -> {
                    recycleSafe(cleanWorkingBitmap);
                    cleanWorkingBitmap = null;
                    recycleSafe(originalLoadedBitmap);
                    originalLoadedBitmap = full;
                    cropView.setBitmap(full, page.corners);
                    if (pendingFilterMode != FilterMode.ORIGINAL && full != null) {
                        showFilterPreviewAsync(pendingFilterMode);
                    } else {
                        statusText.setText(getString(R.string.status_ready));
                    }
                });
            } catch (Exception e) {
                ErrorLogStore.record(EditorActivity.this, "EDITOR_LOAD", e);
                mainHandler.post(() -> statusText.setText(getString(R.string.status_error, ErrorLogStore.formatShortError(e))));
            }
        });
    }

    private void snapshotCleanIfShowing() {
        if (!previewFilterShowing && cropView.getBitmap() != null) {
            Bitmap snap = cropView.getBitmap().copy(Bitmap.Config.ARGB_8888, true);
            recycleSafe(cleanWorkingBitmap);
            cleanWorkingBitmap = snap;
        }
    }

    private Bitmap getCleanSource() {
        if (!previewFilterShowing && cropView.getBitmap() != null) {
            return cropView.getBitmap();
        }
        if (cleanWorkingBitmap != null && !cleanWorkingBitmap.isRecycled()) {
            return cleanWorkingBitmap;
        }
        return originalLoadedBitmap;
    }

    private void autoDetect() {
        Bitmap bmp = getCleanSource();
        if (bmp == null) return;
        statusText.setText(getString(R.string.status_analyzing));
        executor.execute(() -> {
            CornerPoint[] detected = CornerDetector.detectDocumentCorners(bmp);
            mainHandler.post(() -> {
                if (detected != null) {
                    cropView.setCorners(detected);
                    statusText.setText(getString(R.string.status_corners_detected));
                }
            });
        });
    }

    private void applyWarp() {
        snapshotCleanIfShowing();
        Bitmap src = getCleanSource();
        CornerPoint[] pts = cropView.getCorners();
        if (src == null || pts == null) return;
        statusText.setText(getString(R.string.status_analyzing));
        final Bitmap srcCopy = src.copy(Bitmap.Config.ARGB_8888, false);
        executor.execute(() -> {
            Bitmap warped = PerspectiveWarper.warp(srcCopy, pts);
            if (warped != srcCopy) {
                srcCopy.recycle();
            }
            mainHandler.post(() -> {
                recycleSafe(cleanWorkingBitmap);
                cleanWorkingBitmap = warped;
                previewFilterShowing = false;
                rasterDirty = true;
                geometryDirty = true;
                cropView.setBitmap(warped, null);
                if (pendingFilterMode != FilterMode.ORIGINAL) {
                    showFilterPreviewAsync(pendingFilterMode);
                } else {
                    statusText.setText(getString(R.string.status_ready));
                }
            });
        });
    }

    private void applyDeskew() {
        snapshotCleanIfShowing();
        Bitmap src = getCleanSource();
        if (src == null) return;
        statusText.setText(getString(R.string.status_analyzing));
        final Bitmap srcCopy = src.copy(Bitmap.Config.ARGB_8888, false);
        executor.execute(() -> {
            Bitmap deskewed = DeskewEngine.deskew(srcCopy);
            final boolean changed = (deskewed != srcCopy);
            srcCopy.recycle();
            mainHandler.post(() -> {
                if (!changed) {
                    statusText.setText(getString(R.string.status_deskew_none));
                    return;
                }
                recycleSafe(cleanWorkingBitmap);
                cleanWorkingBitmap = deskewed;
                previewFilterShowing = false;
                rasterDirty = true;
                geometryDirty = true;
                cropView.setBitmap(deskewed, null);
                if (pendingFilterMode != FilterMode.ORIGINAL) {
                    showFilterPreviewAsync(pendingFilterMode, getString(R.string.status_deskew_done));
                } else {
                    statusText.setText(getString(R.string.status_deskew_done));
                }
            });
        });
    }

    private static final String[] QUICK_OCR_LANGS = new String[]{"tur+eng", "tur", "eng", "deu", "spa", "fra", "ara", "rus"};

    private void extractAndShowPageText() {
        List<PageItem> pages = StudioSession.get().getPages();
        if (pageIndex < 0 || pageIndex >= pages.size()) return;
        final PageItem page = pages.get(pageIndex);
        snapshotCleanIfShowing();
        final Bitmap clean = getCleanSource();
        final Bitmap bmpCopy = (clean != null && !clean.isRecycled())
                ? clean.copy(Bitmap.Config.ARGB_8888, false) : null;

        int langIdx = AppPrefs.getOcrLangIndex(this);
        String chosenLang = (langIdx >= 0 && langIdx < QUICK_OCR_LANGS.length)
                ? QUICK_OCR_LANGS[langIdx] : "tur+eng";
        final String effectiveLang = TessdataManager.getMissingLanguages(this, chosenLang).isEmpty()
                ? chosenLang : "tur+eng";

        statusText.setText(getString(R.string.status_analyzing));
        executor.execute(() -> {
            String extracted = "";
            try {
                SourceFile sf = StudioSession.get().findFileById(page.sourceFileId);
                if (sf != null && sf.isPdf && !page.isEditedRaster()
                        && !page.geometryModified && page.textLayerKind != TextLayerKind.NONE) {
                    try (ExportResources res = new ExportResources()) {
                        PDDocument doc = res.getOrOpenPdf(EditorActivity.this, sf);
                        List<OcrWord> words = PdfRenderEngine.extractPageWords(
                                doc, Math.max(0, page.pageIndex1Based - 1));
                        extracted = OcrEngine.wordsToPlainText(words);
                    }
                } else if (bmpCopy != null) {
                    try (OcrEngine.Session ocr = new OcrEngine.Session(EditorActivity.this, effectiveLang)) {
                        List<OcrWord> words = ocr.recognizeWords(bmpCopy);
                        extracted = OcrEngine.wordsToPlainText(words);
                    }
                }
            } catch (Exception e) {
                ErrorLogStore.record(EditorActivity.this, "EDITOR_OCR_VIEW", e);
                final String err = ErrorLogStore.formatShortError(e);
                mainHandler.post(() -> statusText.setText(getString(R.string.status_error, err)));
                return;
            } finally {
                recycleSafe(bmpCopy);
            }

            final String resultText = extracted.trim();
            mainHandler.post(() -> {
                if (resultText.isEmpty()) {
                    statusText.setText(getString(R.string.status_no_text_found));
                    return;
                }
                statusText.setText(getString(R.string.status_ready));
                showPageTextDialog(resultText);
            });
        });
    }

    private void showPageTextDialog(final String text) {
        ScrollView sv = new ScrollView(this);
        int p = ThemeHelper.dp(this, 14);
        sv.setPadding(p, p, p, p);
        TextView tv = UiKit.makeText(this, text, 13f, false);
        tv.setTextIsSelectable(true);
        sv.addView(tv);

        new AlertDialog.Builder(this)
                .setTitle(R.string.text_viewer_title)
                .setView(sv)
                .setPositiveButton(R.string.btn_copy, (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("Vezir OCR", text));
                        statusText.setText(getString(R.string.status_copied));
                    }
                })
                .setNeutralButton(R.string.btn_share_file, (d, w) -> {
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("text/plain");
                    share.putExtra(Intent.EXTRA_TEXT, text);
                    try {
                        startActivity(Intent.createChooser(share, getString(R.string.btn_share_file)));
                    } catch (Exception e) {
                        statusText.setText(getString(R.string.status_no_app_to_open));
                    }
                })
                .setNegativeButton(R.string.btn_close, null)
                .show();
    }

    private void rotateCurrent() {
        snapshotCleanIfShowing();
        Bitmap src = getCleanSource();
        if (src == null) return;
        Bitmap rot = BitmapFilterUtils.rotateIfNeeded(src, 90);
        if (rot != src) {
            recycleSafe(cleanWorkingBitmap);
            cleanWorkingBitmap = rot;
        }
        previewFilterShowing = false;
        editorRotatedDeg = (editorRotatedDeg + 90) % 360;
        cropView.setBitmap(cleanWorkingBitmap, null);
        if (pendingFilterMode != FilterMode.ORIGINAL) {
            showFilterPreviewAsync(pendingFilterMode);
        }
    }

    private void toggleEraser() {
        boolean next = !cropView.isEraserMode();
        if (next && previewFilterShowing) {
            // Silici temiz (filtresiz) pikseller uzerinde calisir
            Bitmap clean = getCleanSource();
            previewFilterShowing = false;
            cropView.setBitmap(clean, cropView.getCorners());
        }
        cropView.setEraserMode(next);
        eraserBtn.setTextColor(ThemeHelper.resolveColor(this,
                next ? R.attr.dsPrimaryColor : R.attr.dsTextMainColor));
        if (eraserSizeBtn != null) {
            eraserSizeBtn.setVisibility(next ? View.VISIBLE : View.GONE);
        }
        if (next) {
            applyCurrentEraserSize();
        }
    }

    private void cycleEraserSize() {
        eraserSizeIdx = (eraserSizeIdx + 1) % 3;
        applyCurrentEraserSize();
    }

    private void applyCurrentEraserSize() {
        float radius = eraserSizeIdx == 0 ? 18f : (eraserSizeIdx == 2 ? 56f : 32f);
        int labelRes = eraserSizeIdx == 0
                ? R.string.sig_size_small
                : (eraserSizeIdx == 2 ? R.string.sig_size_large : R.string.sig_size_medium);
        cropView.setBrushSize(radius);
        if (eraserSizeBtn != null) {
            eraserSizeBtn.setText(getString(labelRes));
        }
    }

    private void applyFilterPreview(FilterMode mode) {
        snapshotCleanIfShowing();
        pendingFilterMode = mode;
        cropView.setEraserMode(false);
        eraserBtn.setTextColor(ThemeHelper.resolveColor(this, R.attr.dsTextMainColor));
        if (eraserSizeBtn != null) eraserSizeBtn.setVisibility(View.GONE);

        if (mode == FilterMode.ORIGINAL) {
            Bitmap clean = getCleanSource();
            previewFilterShowing = false;
            if (clean != null) {
                cropView.replacePreviewBitmapPreserveState(clean);
            }
            statusText.setText(getString(R.string.status_ready));
            return;
        }
        showFilterPreviewAsync(mode);
    }

    private void showFilterPreviewAsync(FilterMode mode) {
        showFilterPreviewAsync(mode, null);
    }

    private void showFilterPreviewAsync(FilterMode mode, final String doneStatusOverride) {
        Bitmap clean = getCleanSource();
        if (clean == null) return;
        statusText.setText(getString(R.string.status_analyzing));
        final Bitmap copy = clean.copy(Bitmap.Config.ARGB_8888, false);
        executor.execute(() -> {
            Bitmap filtered = BitmapFilterUtils.applyFilterCopy(copy, mode);
            copy.recycle();
            mainHandler.post(() -> {
                previewFilterShowing = true;
                cropView.replacePreviewBitmapPreserveState(filtered);
                recycleSafe(filtered);
                statusText.setText(doneStatusOverride != null
                        ? doneStatusOverride
                        : getString(R.string.status_ready));
            });
        });
    }

    private void showToneAdjustDialog() {
        snapshotCleanIfShowing();
        Bitmap clean = getCleanSource();
        if (clean == null) return;

        int pad = ThemeHelper.dp(this, 16);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad / 2);

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.HORIZONTAL);
        TextView darkTv = UiKit.makeText(this, getString(R.string.tone_darker), 12f, true);
        darkTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        labels.addView(darkTv);
        TextView lightTv = UiKit.makeText(this, getString(R.string.tone_lighter), 12f, true);
        labels.addView(lightTv);
        box.addView(labels);

        final SeekBar bar = new SeekBar(this);
        bar.setMax(60);
        bar.setProgress(30);
        box.addView(bar);

        new AlertDialog.Builder(this)
                .setTitle(R.string.tone_dialog_title)
                .setView(box)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.btn_apply, (d, w) -> {
                    final int delta = bar.getProgress() - 30;
                    if (delta == 0) return;
                    final Bitmap srcCopy = getCleanSource().copy(Bitmap.Config.ARGB_8888, true);
                    statusText.setText(getString(R.string.status_analyzing));
                    executor.execute(() -> {
                        int cw = srcCopy.getWidth();
                        int ch = srcCopy.getHeight();
                        int[] pixels = new int[cw * ch];
                        srcCopy.getPixels(pixels, 0, cw, 0, 0, cw, ch);
                        ToneAdjuster.applyBrightnessContrastInPlace(pixels, cw, ch, delta);
                        srcCopy.setPixels(pixels, 0, cw, 0, 0, cw, ch);
                        mainHandler.post(() -> {
                            recycleSafe(cleanWorkingBitmap);
                            cleanWorkingBitmap = srcCopy;
                            previewFilterShowing = false;
                            rasterDirty = true;
                            cropView.setBitmap(srcCopy, cropView.getCorners());
                            if (pendingFilterMode != FilterMode.ORIGINAL) {
                                showFilterPreviewAsync(pendingFilterMode, getString(R.string.status_tone_applied));
                            } else {
                                statusText.setText(getString(R.string.status_tone_applied));
                            }
                        });
                    });
                })
                .show();
    }

    private void showSignatureDialog() {
        snapshotCleanIfShowing();
        if (getCleanSource() == null) return;

        int pad = ThemeHelper.dp(this, 12);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad / 2);

        final SignaturePadView padView = new SignaturePadView(this);
        LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(this, 170));
        padView.setLayoutParams(pvLp);
        padView.setBackground(UiKit.roundedBg(
                Color.WHITE,
                ThemeHelper.resolveColor(this, R.attr.dsCardBorderColor),
                ThemeHelper.dp(this, 6), ThemeHelper.dp(this, 1)));
        box.addView(padView);

        LinearLayout inkRow = new LinearLayout(this);
        inkRow.setOrientation(LinearLayout.HORIZONTAL);
        inkRow.setPadding(0, ThemeHelper.dp(this, 8), 0, ThemeHelper.dp(this, 4));
        Button blackBtn = UiKit.makeCompactButton(this, getString(R.string.sig_ink_black), false);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bLp.setMarginEnd(ThemeHelper.dp(this, 6));
        blackBtn.setLayoutParams(bLp);
        blackBtn.setOnClickListener(v -> padView.setInkColor(Color.BLACK));
        inkRow.addView(blackBtn);

        Button navyBtn = UiKit.makeCompactButton(this, getString(R.string.sig_ink_navy), false);
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nLp.setMarginEnd(ThemeHelper.dp(this, 6));
        navyBtn.setLayoutParams(nLp);
        navyBtn.setOnClickListener(v -> padView.setInkColor(0xFF102A6B));
        inkRow.addView(navyBtn);

        Button clearBtn = UiKit.makeCompactButton(this, getString(R.string.btn_clear_signature), false);
        clearBtn.setOnClickListener(v -> padView.clear());
        inkRow.addView(clearBtn);
        box.addView(inkRow);

        final Spinner posSpinner = new Spinner(this);
        posSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{
                        getString(R.string.sig_pos_bottom_right),
                        getString(R.string.sig_pos_bottom_left),
                        getString(R.string.sig_pos_bottom_center)
                }));
        box.addView(posSpinner);

        final Spinner sizeSpinner = new Spinner(this);
        sizeSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{
                        getString(R.string.sig_size_small),
                        getString(R.string.sig_size_medium),
                        getString(R.string.sig_size_large)
                }));
        sizeSpinner.setSelection(1);
        box.addView(sizeSpinner);

        new AlertDialog.Builder(this)
                .setTitle(R.string.signature_dialog_title)
                .setView(box)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.btn_apply, (d, w) -> {
                    Bitmap sig = padView.renderCroppedBitmap();
                    if (sig == null) return;
                    Bitmap base = getCleanSource();
                    if (base == null) {
                        sig.recycle();
                        return;
                    }
                    Bitmap merged = base.copy(Bitmap.Config.ARGB_8888, true);
                    Canvas c = new Canvas(merged);
                    int sizeIdx = sizeSpinner.getSelectedItemPosition();
                    float frac = sizeIdx == 0 ? 0.22f : (sizeIdx == 2 ? 0.44f : 0.32f);
                    float targetW = merged.getWidth() * frac;
                    float targetH = targetW * ((float) sig.getHeight() / Math.max(1, sig.getWidth()));
                    float marginX = merged.getWidth() * 0.06f;
                    float marginY = merged.getHeight() * 0.05f;
                    int posIdx = posSpinner.getSelectedItemPosition();
                    float left;
                    if (posIdx == 1) left = marginX;
                    else if (posIdx == 2) left = (merged.getWidth() - targetW) * 0.5f;
                    else left = merged.getWidth() - targetW - marginX;
                    float top = Math.max(marginY, merged.getHeight() - targetH - marginY);
                    c.drawBitmap(sig, null,
                            new android.graphics.RectF(left, top, left + targetW, top + targetH), null);
                    sig.recycle();

                    recycleSafe(cleanWorkingBitmap);
                    cleanWorkingBitmap = merged;
                    previewFilterShowing = false;
                    rasterDirty = true;
                    cropView.setBitmap(merged, cropView.getCorners());
                    if (pendingFilterMode != FilterMode.ORIGINAL) {
                        showFilterPreviewAsync(pendingFilterMode, getString(R.string.status_signature_added));
                    } else {
                        statusText.setText(getString(R.string.status_signature_added));
                    }
                })
                .show();
    }

    private void savePage(final Runnable onSaved) {
        List<PageItem> pages = StudioSession.get().getPages();
        if (pageIndex < 0 || pageIndex >= pages.size()) {
            if (onSaved != null) onSaved.run();
            return;
        }
        final PageItem page = pages.get(pageIndex);
        page.filterMode = pendingFilterMode;

        final boolean cornersModified = cropView.hasModifiedCorners();
        final CornerPoint[] pts = cornersModified ? cropView.getCorners() : null;
        final boolean needRasterSave = EditorSessionState.needsRasterSave(rasterDirty, cornersModified);

        if (!needRasterSave) {
            // Yalnizca filtre ve/veya dondurme degistiyse vektor PDF (veya mevcut PNG) yeniden yazilmadan korunur
            if (editorRotatedDeg != 0) {
                page.rotationDegrees = EditorSessionState.applyNonRasterRotation(page.rotationDegrees, editorRotatedDeg);
                editorRotatedDeg = 0;
            }
            page.corners = null;
            statusText.setText(getString(R.string.status_saved));
            if (onSaved != null) onSaved.run();
            return;
        }

        snapshotCleanIfShowing();
        Bitmap clean = getCleanSource();
        if (clean == null) {
            if (onSaved != null) onSaved.run();
            return;
        }
        final Bitmap toProcess = clean.copy(Bitmap.Config.ARGB_8888, false);
        statusText.setText(getString(R.string.status_analyzing));

        executor.execute(() -> {
            Bitmap finalBmp = toProcess;
            try {
                if (cornersModified && pts != null) {
                    Bitmap warped = PerspectiveWarper.warp(toProcess, pts);
                    if (warped != toProcess) {
                        toProcess.recycle();
                    }
                    finalBmp = warped;
                    page.geometryModified = true;
                } else if (geometryDirty) {
                    page.geometryModified = true;
                }

                // Fiziksel boyutu koru (90/270 dondurmede en/boy takasi; kirpmada yeni oran)
                float[] nextDims = EditorSessionState.computeBakedDimensions(
                        page.getEffectiveSourceWidthPt(),
                        page.getEffectiveSourceHeightPt(),
                        editorRotatedDeg,
                        cornersModified || geometryDirty,
                        finalBmp.getWidth(),
                        finalBmp.getHeight());
                page.sourceWidthPt = nextDims[0];
                page.sourceHeightPt = nextDims[1];
                page.bakedRotationDegrees = EditorSessionState.applyBakedRotation(
                        page.bakedRotationDegrees, page.rotationDegrees, editorRotatedDeg);
                page.rotationDegrees = 0; // Kaydedilen PNG zaten dondurulmus durumda
                page.corners = null;

                StudioSession.saveTempEditedBitmap(EditorActivity.this, page, finalBmp);
                final Bitmap savedSnap = finalBmp.copy(Bitmap.Config.ARGB_8888, true);
                finalBmp.recycle();

                mainHandler.post(() -> {
                    recycleSafe(cleanWorkingBitmap);
                    cleanWorkingBitmap = savedSnap;
                    rasterDirty = false;
                    geometryDirty = false;
                    editorRotatedDeg = 0;
                    previewFilterShowing = false;
                    cropView.setBitmap(savedSnap, null);
                    if (onSaved != null) {
                        onSaved.run();
                        return;
                    }
                    if (pendingFilterMode != FilterMode.ORIGINAL) {
                        showFilterPreviewAsync(pendingFilterMode, getString(R.string.status_saved));
                    } else {
                        statusText.setText(getString(R.string.status_saved));
                    }
                });
            } catch (Exception e) {
                recycleSafe(finalBmp);
                ErrorLogStore.record(EditorActivity.this, "EDITOR_SAVE", e);
                mainHandler.post(() -> statusText.setText(getString(R.string.status_error, ErrorLogStore.formatShortError(e))));
            }
        });
    }
}
