package com.vezir.docstudio.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.vezir.docstudio.R;
import com.vezir.docstudio.data.AppPrefs;
import com.vezir.docstudio.data.SessionPersistence;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.data.ThemeHelper;
import com.vezir.docstudio.data.export.ExportOptions;
import com.vezir.docstudio.data.export.ExportRunner;
import com.vezir.docstudio.engine.BitmapFilterUtils;
import com.vezir.docstudio.engine.BlankPageDetector;
import com.vezir.docstudio.engine.PdfRenderEngine;
import com.vezir.docstudio.engine.TiffReader;
import com.vezir.docstudio.model.ExportFormat;
import com.vezir.docstudio.model.FilterMode;
import com.vezir.docstudio.model.OcrAction;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.PageSizeSpec;
import com.vezir.docstudio.model.PaperSize;
import com.vezir.docstudio.model.SourceFile;
import com.vezir.docstudio.model.StudioModule;
import com.vezir.docstudio.model.TextLayerKind;
import com.vezir.docstudio.ui.pages.PageDialogs;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Asama 2: Sayfalar Izgarasi.
 * Sade 6 butonlu arac cubugu (Secim, Dondur, Filtre, Boyut, Metin, Sil) ve
 * boyut/filtre/metin katmani etiketli onizleme kartlari.
 */
public class PagesActivity extends Activity {

    private static final int REQ_EXPORT_SEL_PDF = 201;
    private static final int REQ_EXPORT_SEL_TIFF = 202;

    private static final PaperSize[] PRESET_SIZES = new PaperSize[]{
            PaperSize.A5, PaperSize.A4, PaperSize.A3, PaperSize.A2,
            PaperSize.A1, PaperSize.A0, PaperSize.LETTER, PaperSize.LEGAL
    };

    private final ExecutorService thumbExecutor = Executors.newFixedThreadPool(2);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> thumbCache = new LruCache<>(40);

    private TextView headerTitle;
    private TextView statusText;
    private Button sizeToolBtn;
    private PageAdapter adapter;

    private final ExportRunner.Listener exportListener = new ExportRunner.Listener() {
        @Override
        public void onProgress(int current, int total, boolean isOcrStage) {
            if (current > 0) {
                statusText.setText(getString(
                        isOcrStage ? R.string.status_ocr_progress : R.string.status_exporting,
                        current, total));
            }
        }

        @Override
        public void onSuccess(Uri targetUri, ExportFormat format, boolean isFolder) {
            statusText.setText(getString(R.string.status_export_done));
            if (!isFolder && targetUri != null) {
                showExportDoneDialog(targetUri, format);
            }
        }

        @Override
        public void onCancelled() {
            statusText.setText(getString(R.string.status_export_cancelled));
        }

        @Override
        public void onPasswordRequired(String sourceFileId, String displayName) {
            promptExportPassword(sourceFileId, displayName);
        }

        @Override
        public void onError(String shortError) {
            statusText.setText(getString(R.string.status_export_error, shortError));
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeHelper.applyTheme(this);
        super.onCreate(savedInstanceState);
        buildUi();
    }

    @Override
    protected void onStart() {
        super.onStart();
        ExportRunner.get().attachListener(exportListener);
    }

    @Override
    protected void onStop() {
        ExportRunner.get().detachListener(exportListener);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (sizeToolBtn != null) {
            sizeToolBtn.setVisibility(AppPrefs.isModuleEnabled(this, StudioModule.PAGE_RESIZE)
                    ? View.VISIBLE : View.GONE);
        }
        thumbCache.evictAll();
        refresh();
    }

    @Override
    protected void onPause() {
        super.onPause();
        SessionPersistence.save(this);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            thumbCache.evictAll();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        thumbExecutor.shutdownNow();
        thumbCache.evictAll();
    }

    private void buildUi() {
        int bg = ThemeHelper.resolveColor(this, R.attr.dsBgColor);
        int pad = ThemeHelper.dp(this, 10);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);

        // Ust bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(pad, pad, pad, ThemeHelper.dp(this, 6));

        Button backBtn = UiKit.makeCompactButton(this, getString(R.string.btn_back), false);
        backBtn.setOnClickListener(v -> finish());
        topBar.addView(backBtn);

        headerTitle = UiKit.makeText(this, "", 15.5f, false);
        headerTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        headerTitle.setPadding(ThemeHelper.dp(this, 10), 0, 0, 0);
        headerTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topBar.addView(headerTitle);
        root.addView(topBar);

        // Sade 6 butonlu arac cubugu (2x3 veya tek satir esit paylasim — yatay kaydirmasiz)
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setPadding(pad, ThemeHelper.dp(this, 2), pad, ThemeHelper.dp(this, 4));
        addEqualToolBtn(row1, R.string.btn_selection_menu, false, v -> showSelectionMenu());
        addEqualToolBtn(row1, R.string.btn_rotate, false, v -> rotateSelected());
        addEqualToolBtn(row1, R.string.btn_filter_menu, false, v -> showFilterMenu());
        root.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setPadding(pad, 0, pad, ThemeHelper.dp(this, 6));
        sizeToolBtn = addEqualToolBtn(row2, R.string.btn_size_menu, false, v -> showSizeMenu());
        sizeToolBtn.setVisibility(AppPrefs.isModuleEnabled(this, StudioModule.PAGE_RESIZE)
                ? View.VISIBLE : View.GONE);
        addEqualToolBtn(row2, R.string.btn_text_menu, false, v -> showTextMenu());
        addEqualToolBtn(row2, R.string.btn_delete, true, v -> deleteSelected());
        root.addView(row2);

        statusText = UiKit.makeText(this, getString(R.string.status_ready), 12f, true);
        statusText.setPadding(pad, 0, pad, ThemeHelper.dp(this, 4));
        root.addView(statusText);

        // Izgara
        GridView grid = new GridView(this);
        grid.setNumColumns(2);
        grid.setHorizontalSpacing(ThemeHelper.dp(this, 10));
        grid.setVerticalSpacing(ThemeHelper.dp(this, 10));
        grid.setPadding(pad, ThemeHelper.dp(this, 4), pad, pad);
        grid.setClipToPadding(false);
        grid.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        adapter = new PageAdapter();
        grid.setAdapter(adapter);
        root.addView(grid);

        // Alt bar: Secilileri Disa Aktar + Tamam
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setPadding(pad, ThemeHelper.dp(this, 8), pad, pad);
        bottom.setBackgroundColor(ThemeHelper.resolveColor(this, R.attr.dsCardBgColor));

        Button exportSelBtn = UiKit.makeButton(this, getString(R.string.btn_export_selected), false);
        LinearLayout.LayoutParams esLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f);
        esLp.setMarginEnd(ThemeHelper.dp(this, 8));
        exportSelBtn.setLayoutParams(esLp);
        exportSelBtn.setOnClickListener(v -> showExportSelectedDialog());
        bottom.addView(exportSelBtn);

        Button doneBtn = UiKit.makeButton(this, getString(R.string.btn_done), true);
        doneBtn.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        doneBtn.setOnClickListener(v -> finish());
        bottom.addView(doneBtn);
        root.addView(bottom);

        setContentView(root);
        UiKit.applySystemBarInsets(root);
    }

    private Button addEqualToolBtn(LinearLayout bar, int textRes, boolean danger, View.OnClickListener l) {
        Button b = UiKit.makeCompactButton(this, getString(textRes), false);
        if (danger) {
            b.setTextColor(ThemeHelper.resolveColor(this, R.attr.dsDangerColor));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (bar.getChildCount() > 0) {
            lp.setMarginStart(ThemeHelper.dp(this, 6));
        }
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        bar.addView(b);
        return b;
    }

    private void refresh() {
        List<PageItem> pages = StudioSession.get().getPages();
        int sel = 0;
        for (PageItem p : pages) if (p.selected) sel++;
        headerTitle.setText(getString(R.string.pages_title, sel, pages.size()));
        adapter.notifyDataSetChanged();
    }

    private boolean requireSelection() {
        if (getSelectedPages().isEmpty()) {
            statusText.setText(getString(R.string.status_no_pages_selected));
            return false;
        }
        statusText.setText(getString(R.string.status_ready));
        return true;
    }

    private final PageDialogs.Callback dialogCallback = new PageDialogs.Callback() {
        @Override
        public void onChanged(boolean clearThumbCache) {
            if (clearThumbCache) thumbCache.evictAll();
            refresh();
        }

        @Override
        public void onStatus(String message) {
            statusText.setText(message);
        }

        @Override
        public void onSelectBlankPages() {
            scanAndSelectBlankPages();
        }

        @Override
        public void onDuplicateSelected() {
            if (!requireSelection()) return;
            int count = StudioSession.get().duplicateSelectedPages(PagesActivity.this);
            SessionPersistence.save(PagesActivity.this);
            thumbCache.evictAll();
            statusText.setText(getString(R.string.status_duplicated_pages, count));
            refresh();
        }

        @Override
        public void onInsertBlankPage() {
            if (StudioSession.get().insertBlankSeparatorPage(PagesActivity.this)) {
                SessionPersistence.save(PagesActivity.this);
                thumbCache.evictAll();
                statusText.setText(getString(R.string.status_blank_page_added));
                refresh();
            }
        }
    };

    private void showExportSelectedDialog() {
        if (ExportRunner.get().isExporting() || !requireSelection()) return;
        final String[] items = new String[]{
                getString(R.string.format_pdf),
                getString(R.string.format_tiff_g4)
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.export_selected_title)
                .setItems(items, (d, which) -> {
                    Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    if (which == 1) {
                        intent.setType("image/tiff");
                        intent.putExtra(Intent.EXTRA_TITLE, "vezir_secili_g4.tif");
                        startActivityForResult(intent, REQ_EXPORT_SEL_TIFF);
                    } else {
                        intent.setType("application/pdf");
                        intent.putExtra(Intent.EXTRA_TITLE, "vezir_secili.pdf");
                        startActivityForResult(intent, REQ_EXPORT_SEL_PDF);
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode == REQ_EXPORT_SEL_PDF || requestCode == REQ_EXPORT_SEL_TIFF) {
            List<PageItem> selected = getSelectedPages();
            if (selected.isEmpty()) {
                statusText.setText(getString(R.string.status_no_pages_selected));
                return;
            }
            ExportFormat fmt = (requestCode == REQ_EXPORT_SEL_TIFF)
                    ? ExportFormat.TIFF_MULTIPAGE_G4
                    : ExportFormat.PDF_SINGLE;
            boolean isPdf = (fmt == ExportFormat.PDF_SINGLE);
            String[] langCodes = new String[]{"tur+eng", "tur", "eng", "deu", "spa", "fra", "ara", "rus"};
            int langIdx = AppPrefs.getOcrLangIndex(this);
            String lang = (langIdx >= 0 && langIdx < langCodes.length) ? langCodes[langIdx] : "tur+eng";
            ExportOptions raw = new ExportOptions(
                    null,
                    null,
                    null,
                    AppPrefs.getSkipDigitalOcr(this),
                    lang,
                    null,
                    new AtomicBoolean(false),
                    AppPrefs.getExportDpi(this),
                    null,
                    isPdf && AppPrefs.getAddPageNumbers(this),
                    null,
                    false,
                    false,
                    AppPrefs.isModuleEnabled(this, StudioModule.PAGE_RESIZE),
                    isPdf ? AppPrefs.getNupMode(this) : 1
            );
            ExportOptions opts = ExportOptions.applyModuleMask(
                    raw,
                    AppPrefs.isModuleEnabled(this, StudioModule.PAGE_RESIZE),
                    AppPrefs.isModuleEnabled(this, StudioModule.DPI_CONTROL),
                    AppPrefs.isModuleEnabled(this, StudioModule.WATERMARK_PAGENUM),
                    AppPrefs.isModuleEnabled(this, StudioModule.PDF_PRIVACY),
                    AppPrefs.isModuleEnabled(this, StudioModule.BATCH_NAMING),
                    AppPrefs.isModuleEnabled(this, StudioModule.NUP_LAYOUT));
            ExportRunner.get().startExport(this, selected, fmt, opts, data.getData(), false);
        }
    }

    private void showExportDoneDialog(final Uri fileUri, final ExportFormat format) {
        final String mime = (format == ExportFormat.TIFF_MULTIPAGE_G4) ? "image/tiff" : "application/pdf";
        new AlertDialog.Builder(this)
                .setTitle(R.string.export_done_title)
                .setMessage(R.string.status_export_done)
                .setPositiveButton(R.string.btn_open_file, (d, w) -> {
                    Intent view = new Intent(Intent.ACTION_VIEW);
                    view.setDataAndType(fileUri, mime);
                    view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try {
                        startActivity(view);
                    } catch (Exception e) {
                        statusText.setText(getString(R.string.status_no_app_to_open));
                    }
                })
                .setNeutralButton(R.string.btn_share_file, (d, w) -> {
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType(mime);
                    share.putExtra(Intent.EXTRA_STREAM, fileUri);
                    share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try {
                        startActivity(Intent.createChooser(share, getString(R.string.btn_share_file)));
                    } catch (Exception e) {
                        statusText.setText(getString(R.string.status_no_app_to_open));
                    }
                })
                .setNegativeButton(R.string.btn_close, null)
                .show();
    }

    private void promptExportPassword(final String sourceFileId, final String displayName) {
        final SourceFile sf = StudioSession.get().findFileById(sourceFileId);
        if (sf == null) {
            statusText.setText(getString(R.string.status_export_error, displayName));
            return;
        }
        final EditText input = new EditText(this);
        input.setHint(R.string.pdf_password_hint);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        int pad = ThemeHelper.dp(this, 16);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle(R.string.pdf_password_prompt_title)
                .setMessage(getString(R.string.export_password_retry_msg, displayName))
                .setView(box)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.btn_apply, (d, w) -> {
                    sf.pdfPassword = input.getText().toString();
                    sf.passwordRequired = false;
                    ExportRunner.get().retryLastExport(PagesActivity.this);
                })
                .show();
    }

    private void scanAndSelectBlankPages() {
        final List<PageItem> pages = StudioSession.get().getPages();
        if (pages.isEmpty()) return;
        statusText.setText(getString(R.string.status_scanning_blank));
        thumbExecutor.execute(() -> {
            int found = 0;
            for (PageItem p : pages) {
                Bitmap b = loadThumb(p);
                boolean blank = false;
                if (b != null) {
                    blank = BlankPageDetector.isBlankBitmap(b);
                }
                p.selected = blank;
                if (blank) found++;
            }
            final int totalFound = found;
            mainHandler.post(() -> {
                statusText.setText(getString(R.string.status_blank_pages_found, totalFound));
                refresh();
            });
        });
    }

    private void showSelectionMenu() {
        PageDialogs.showSelectionMenu(this, dialogCallback);
    }

    private void showFilterMenu() {
        if (!requireSelection()) return;
        PageDialogs.showFilterMenu(this, dialogCallback);
    }

    private void showSizeMenu() {
        if (!requireSelection()) return;
        PageDialogs.showSizeMenu(this, dialogCallback);
    }

    private void showTextMenu() {
        if (!requireSelection()) return;
        PageDialogs.showTextMenu(this, dialogCallback);
    }

    private void rotateSelected() {
        if (!requireSelection()) return;
        for (PageItem p : StudioSession.get().getPages()) {
            if (p.selected) p.rotationDegrees = (p.rotationDegrees + 90) % 360;
        }
        thumbCache.evictAll();
        refresh();
    }

    private void deleteSelected() {
        if (!requireSelection()) return;
        List<PageItem> kept = new ArrayList<>();
        for (PageItem p : StudioSession.get().getPages()) {
            if (!p.selected) kept.add(p);
        }
        StudioSession.get().replacePages(kept);
        thumbCache.evictAll();
        refresh();
    }

    private List<PageItem> getSelectedPages() {
        List<PageItem> out = new ArrayList<>();
        for (PageItem p : StudioSession.get().getPages()) {
            if (p.selected) out.add(p);
        }
        return out;
    }

    private static final class PageHolder {
        ImageView thumb;
        CheckBox checkBox;
        TextView tagTv;
        TextView sizeTv;
        TextView ocrTv;
        Button movePrevBtn;
        Button moveNextBtn;
    }

    private class PageAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return StudioSession.get().getPages().size();
        }

        @Override
        public PageItem getItem(int position) {
            return StudioSession.get().getPages().get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(final int position, View convertView, ViewGroup parent) {
            final PageItem page = getItem(position);
            LinearLayout card;
            PageHolder holder;

            if (convertView == null) {
                card = UiKit.makeCard(PagesActivity.this);
                int cp = ThemeHelper.dp(PagesActivity.this, 8);
                card.setPadding(cp, cp, cp, cp);

                holder = new PageHolder();
                holder.thumb = new ImageView(PagesActivity.this);
                holder.thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
                holder.thumb.setBackgroundColor(ThemeHelper.resolveColor(PagesActivity.this, R.attr.dsBgColor));
                holder.thumb.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ThemeHelper.dp(PagesActivity.this, 180)));
                card.addView(holder.thumb);

                LinearLayout footer = new LinearLayout(PagesActivity.this);
                footer.setOrientation(LinearLayout.HORIZONTAL);
                footer.setGravity(Gravity.CENTER_VERTICAL);
                footer.setPadding(0, ThemeHelper.dp(PagesActivity.this, 4), 0, 0);

                holder.checkBox = new CheckBox(PagesActivity.this);
                holder.checkBox.setTextColor(ThemeHelper.resolveColor(PagesActivity.this, R.attr.dsTextMainColor));
                holder.checkBox.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                footer.addView(holder.checkBox);

                holder.tagTv = UiKit.makeText(PagesActivity.this, "", 10f, false);
                holder.tagTv.setTextColor(ThemeHelper.resolveColor(PagesActivity.this, R.attr.dsAccentColor));
                footer.addView(holder.tagTv);
                card.addView(footer);

                holder.sizeTv = UiKit.makeText(PagesActivity.this, "", 10.5f, true);
                card.addView(holder.sizeTv);

                holder.ocrTv = UiKit.makeText(PagesActivity.this, "", 10.5f, true);
                card.addView(holder.ocrTv);

                LinearLayout orderRow = new LinearLayout(PagesActivity.this);
                orderRow.setOrientation(LinearLayout.HORIZONTAL);
                orderRow.setGravity(Gravity.END);
                orderRow.setPadding(0, ThemeHelper.dp(PagesActivity.this, 4), 0, 0);

                holder.movePrevBtn = UiKit.makeCompactButton(PagesActivity.this, "◀", false);
                LinearLayout.LayoutParams mpLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                mpLp.setMarginEnd(ThemeHelper.dp(PagesActivity.this, 4));
                holder.movePrevBtn.setLayoutParams(mpLp);
                orderRow.addView(holder.movePrevBtn);

                holder.moveNextBtn = UiKit.makeCompactButton(PagesActivity.this, "▶", false);
                orderRow.addView(holder.moveNextBtn);
                card.addView(orderRow);

                card.setTag(holder);
            } else {
                card = (LinearLayout) convertView;
                holder = (PageHolder) card.getTag();
            }

            final ImageView iv = holder.thumb;
            String cacheKey = page.id + "_" + page.rotationDegrees + "_" + page.filterMode + "_" + page.editedImagePath;
            iv.setTag(cacheKey);
            Bitmap cached = thumbCache.get(cacheKey);
            if (cached != null && !cached.isRecycled()) {
                iv.setImageBitmap(cached);
            } else {
                iv.setImageDrawable(null);
                thumbExecutor.execute(() -> {
                    Bitmap b = loadThumb(page);
                    if (b != null) {
                        thumbCache.put(cacheKey, b);
                        mainHandler.post(() -> {
                            if (cacheKey.equals(iv.getTag())) {
                                iv.setImageBitmap(b);
                            }
                        });
                    }
                });
            }

            holder.checkBox.setOnCheckedChangeListener(null);
            holder.checkBox.setChecked(page.selected);
            holder.checkBox.setText(getString(R.string.page_card_label, position + 1));
            holder.checkBox.setOnCheckedChangeListener((buttonView, isChecked) -> {
                page.selected = isChecked;
                headerTitle.setText(getString(R.string.pages_title, getSelectedPages().size(), getCount()));
            });

            String tag = buildFilterTag(page);
            if (!tag.isEmpty()) {
                holder.tagTv.setText(tag);
                holder.tagTv.setVisibility(View.VISIBLE);
            } else {
                holder.tagTv.setText("");
                holder.tagTv.setVisibility(View.GONE);
            }

            holder.sizeTv.setText(buildSizeLabel(page));

            holder.ocrTv.setText(buildTextLabel(page));
            boolean pendingOcr = page.ocrAction != OcrAction.KEEP
                    || (page.geometryModified && page.textLayerKind != TextLayerKind.NONE);
            holder.ocrTv.setTextColor(ThemeHelper.resolveColor(PagesActivity.this,
                    pendingOcr ? R.attr.dsPrimaryColor : R.attr.dsTextMutedColor));

            iv.setOnClickListener(v -> {
                Intent i = new Intent(PagesActivity.this, EditorActivity.class);
                i.putExtra(EditorActivity.EXTRA_PAGE_INDEX, position);
                startActivity(i);
            });

            holder.movePrevBtn.setEnabled(position > 0);
            holder.movePrevBtn.setOnClickListener(v -> {
                StudioSession.get().movePage(position, -1);
                refresh();
            });
            holder.moveNextBtn.setEnabled(position < getCount() - 1);
            holder.moveNextBtn.setOnClickListener(v -> {
                StudioSession.get().movePage(position, 1);
                refresh();
            });

            return card;
        }
    }

    private String buildFilterTag(PageItem p) {
        if (p.filterMode == FilterMode.FAX_300DPI_G4) return getString(R.string.page_tag_fax);
        if (p.filterMode == FilterMode.BW_ADAPTIVE) return getString(R.string.page_tag_bw);
        if (p.filterMode == FilterMode.MAGIC_COLOR) return getString(R.string.page_tag_magic);
        if (p.isEditedRaster()) return getString(R.string.page_tag_edited);
        return "";
    }

    private String buildSizeLabel(PageItem p) {
        float wPt = p.getEffectiveSourceWidthPt();
        float hPt = p.getEffectiveSourceHeightPt();
        String srcPreset = PaperSize.matchPresetName(wPt, hPt);
        String orient = getString(wPt > hPt ? R.string.page_orient_landscape : R.string.page_orient_portrait);
        float wCm = PaperSize.ptToCm(wPt);
        float hCm = PaperSize.ptToCm(hPt);
        String srcText = (srcPreset != null)
                ? String.format(Locale.US, "%s %s • %.1f×%.1f cm", srcPreset, orient, wCm, hCm)
                : String.format(Locale.US, "%s • %.1f×%.1f cm", getString(R.string.page_size_custom_label), wCm, hCm);
        if (p.targetSize != null) {
            String srcShort = srcPreset != null ? srcPreset : getString(R.string.page_size_custom_label);
            return srcShort + " → " + p.targetSize.getShortLabel();
        }
        return srcText;
    }

    private String buildTextLabel(PageItem p) {
        String base;
        if (p.textLayerKind == TextLayerKind.INVISIBLE_OCR) {
            base = getString(R.string.page_text_ocr);
        } else if (p.textLayerKind == TextLayerKind.DIGITAL_TEXT) {
            base = getString(R.string.page_text_digital);
        } else {
            base = getString(R.string.page_text_none);
        }

        if (p.ocrAction == OcrAction.RE_OCR) {
            return base + " " + getString(R.string.page_ocr_pending_re);
        }
        if (p.ocrAction == OcrAction.REMOVE_OCR && p.textLayerKind != TextLayerKind.DIGITAL_TEXT) {
            return base + " " + getString(R.string.page_ocr_pending_remove);
        }
        if (p.geometryModified && p.textLayerKind != TextLayerKind.NONE) {
            return base + " " + getString(R.string.page_ocr_pending_re_cropped);
        }
        return base;
    }

    private Bitmap loadThumb(PageItem page) {
        try {
            Bitmap raw;
            if (page.isEditedRaster()) {
                raw = BitmapFilterUtils.decodeSampledFile(new File(page.editedImagePath), 400_000L);
                if (raw == null) return null;
                Bitmap rot = BitmapFilterUtils.rotateIfNeeded(raw, page.rotationDegrees);
                if (rot != raw) raw.recycle();
                if (page.filterMode != FilterMode.ORIGINAL) {
                    Bitmap filt = BitmapFilterUtils.applyFilterCopy(rot, page.filterMode);
                    rot.recycle();
                    return filt;
                }
                return rot;
            }
            SourceFile sf = StudioSession.get().findFileById(page.sourceFileId);
            if (sf == null) return null;
            Uri uri = Uri.parse(sf.uriString);
            if (sf.isPdf) {
                raw = PdfRenderEngine.renderThumbnail(this, uri, Math.max(0, page.pageIndex1Based - 1), 320, sf.pdfPassword);
            } else if (sf.isTiff) {
                raw = TiffReader.readSinglePage(this, uri, Math.max(0, page.pageIndex1Based - 1));
            } else {
                raw = BitmapFilterUtils.decodeSampledBitmap(this, uri, 400_000L);
            }
            if (raw == null) return null;
            Bitmap rot = BitmapFilterUtils.rotateIfNeeded(raw, page.rotationDegrees);
            if (rot != raw) raw.recycle();
            if (page.filterMode != FilterMode.ORIGINAL) {
                Bitmap filt = BitmapFilterUtils.applyFilterCopy(rot, page.filterMode);
                rot.recycle();
                return filt;
            }
            return rot;
        } catch (Exception e) {
            return null;
        }
    }
}
