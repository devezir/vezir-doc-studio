package com.vezir.docstudio.ui.main;

import android.content.Context;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;
import com.vezir.docstudio.R;
import com.vezir.docstudio.data.AppPrefs;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.data.ThemeHelper;
import com.vezir.docstudio.data.export.ExportOptions;
import com.vezir.docstudio.model.ExportFormat;
import com.vezir.docstudio.model.FilterMode;
import com.vezir.docstudio.model.OcrAction;
import com.vezir.docstudio.model.PageSizeSpec;
import com.vezir.docstudio.model.StudioModule;
import com.vezir.docstudio.ui.UiKit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Ana ekrandaki Cikti akordiyonunun UI ve durum kontrolcusu:
 * kapsam, format, DPI secici, serbest filigran, sayfa numarasi, toplu adlandirma ve PDF sifreleme.
 */
public final class ExportAccordionController {

    public interface Callback {
        int countEffectivePages();
        boolean hasAnyPendingOcr();
        void onExportRequested();
    }

    public static final int SCOPE_SINGLE = 21;
    public static final int SCOPE_PER_FILE = 22;
    public static final int SCOPE_PER_PAGE = 23;

    public static final int FMT_PDF = 31;
    public static final int FMT_TIFF = 32;
    public static final int FMT_JPG = 33;
    public static final int FMT_PNG = 34;
    public static final int FMT_TXT = 35;

    private static final int[] DPI_VALUES = new int[]{150, 200, 300};
    private static final String[] DPI_LABELS = new String[]{"150 DPI", "200 DPI", "300 DPI"};
    private static final int[] QUALITY_VALUES = new int[]{90, 75, 55};
    private static final int[] NUP_VALUES = new int[]{1, 2, 4};

    private final Context ctx;
    private final Callback callback;
    private final LinearLayout body;
    private final RadioGroup scopeRadioGroup;
    private final RadioGroup formatRadioGroup;

    private final LinearLayout dpiRow;
    private final Spinner dpiSpinner;

    private final LinearLayout qualityRow;
    private final Spinner qualitySpinner;

    private final LinearLayout nupRow;
    private final Spinner nupSpinner;

    private final LinearLayout pdfOverlayPanel;
    private final EditText watermarkInput;
    private final CheckBox pageNumbersCheck;

    private final LinearLayout batchNamingPanel;
    private final EditText prefixInput;
    private final CheckBox datePrefixCheck;

    private final CheckBox encryptPdfCheck;
    private final EditText exportPasswordInput;
    private final CheckBox stripMetadataCheck;
    private final TextView exportInfoNote;
    private final Button exportActionBtn;

    private TextView headerSummary;
    private boolean restoringPrefs = false;

    public ExportAccordionController(Context ctx, Callback callback) {
        this.ctx = ctx;
        this.callback = callback;

        body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, ThemeHelper.dp(ctx, 10), 0, 0);

        TextView scopeLabel = UiKit.makeText(ctx, ctx.getString(R.string.export_scope_label), 12.5f, true);
        scopeLabel.setTypeface(null, Typeface.BOLD);
        body.addView(scopeLabel);

        scopeRadioGroup = new RadioGroup(ctx);
        scopeRadioGroup.setOrientation(RadioGroup.VERTICAL);
        addRadio(scopeRadioGroup, SCOPE_SINGLE, ctx.getString(R.string.export_scope_single), true);
        addRadio(scopeRadioGroup, SCOPE_PER_FILE, ctx.getString(R.string.export_scope_per_file), false);
        addRadio(scopeRadioGroup, SCOPE_PER_PAGE, ctx.getString(R.string.export_scope_per_page), false);
        body.addView(scopeRadioGroup);

        TextView formatLabel = UiKit.makeText(ctx, ctx.getString(R.string.export_format_label), 12.5f, true);
        formatLabel.setTypeface(null, Typeface.BOLD);
        formatLabel.setPadding(0, ThemeHelper.dp(ctx, 8), 0, 0);
        body.addView(formatLabel);

        formatRadioGroup = new RadioGroup(ctx);
        formatRadioGroup.setOrientation(RadioGroup.VERTICAL);
        body.addView(formatRadioGroup);

        // DPI secici (TXT disindaki tum formatlarda gorunur)
        dpiRow = new LinearLayout(ctx);
        dpiRow.setOrientation(LinearLayout.HORIZONTAL);
        dpiRow.setGravity(Gravity.CENTER_VERTICAL);
        dpiRow.setPadding(ThemeHelper.dp(ctx, 4), ThemeHelper.dp(ctx, 6), 0, 0);
        dpiRow.addView(UiKit.makeText(ctx, ctx.getString(R.string.export_dpi_label) + ": ", 13f, true));
        dpiSpinner = new Spinner(ctx);
        dpiSpinner.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item, DPI_LABELS));
        dpiRow.addView(dpiSpinner);
        body.addView(dpiRow);

        // Cikti JPEG kalitesi / sikistirma (DPI_CONTROL aciksa, PDF/JPG icin)
        qualityRow = new LinearLayout(ctx);
        qualityRow.setOrientation(LinearLayout.HORIZONTAL);
        qualityRow.setGravity(Gravity.CENTER_VERTICAL);
        qualityRow.setPadding(ThemeHelper.dp(ctx, 4), ThemeHelper.dp(ctx, 4), 0, 0);
        qualityRow.addView(UiKit.makeText(ctx, ctx.getString(R.string.export_quality_label) + ": ", 13f, true));
        qualitySpinner = new Spinner(ctx);
        String[] qualityLabels = new String[]{
                ctx.getString(R.string.quality_high),
                ctx.getString(R.string.quality_balanced),
                ctx.getString(R.string.quality_small)
        };
        qualitySpinner.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item, qualityLabels));
        qualityRow.addView(qualitySpinner);
        body.addView(qualityRow);

        // N-Up sayfa yerlesimi secici (NUP_LAYOUT modulu aciksa ve PDF ise gorunur)
        nupRow = new LinearLayout(ctx);
        nupRow.setOrientation(LinearLayout.HORIZONTAL);
        nupRow.setGravity(Gravity.CENTER_VERTICAL);
        nupRow.setPadding(ThemeHelper.dp(ctx, 4), ThemeHelper.dp(ctx, 4), 0, 0);
        nupRow.addView(UiKit.makeText(ctx, ctx.getString(R.string.export_nup_label) + ": ", 13f, true));
        nupSpinner = new Spinner(ctx);
        String[] nupLabels = new String[]{
                ctx.getString(R.string.nup_1),
                ctx.getString(R.string.nup_2),
                ctx.getString(R.string.nup_4)
        };
        nupSpinner.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item, nupLabels));
        nupRow.addView(nupSpinner);
        body.addView(nupRow);

        // Serbest filigran + sayfa numarasi (PDF icin)
        pdfOverlayPanel = new LinearLayout(ctx);
        pdfOverlayPanel.setOrientation(LinearLayout.VERTICAL);
        pdfOverlayPanel.setPadding(0, ThemeHelper.dp(ctx, 6), 0, 0);

        watermarkInput = new EditText(ctx);
        watermarkInput.setHint(R.string.export_watermark_hint);
        watermarkInput.setSingleLine(true);
        watermarkInput.setTextColor(ThemeHelper.resolveColor(ctx, R.attr.dsTextMainColor));
        pdfOverlayPanel.addView(watermarkInput);

        pageNumbersCheck = new CheckBox(ctx);
        pageNumbersCheck.setText(R.string.export_page_numbers);
        pageNumbersCheck.setTextColor(ThemeHelper.resolveColor(ctx, R.attr.dsTextMainColor));
        pdfOverlayPanel.addView(pageNumbersCheck);
        body.addView(pdfOverlayPanel);

        // Toplu dosya adlandirma (Dosya Basi / Sayfa Basi icin)
        batchNamingPanel = new LinearLayout(ctx);
        batchNamingPanel.setOrientation(LinearLayout.VERTICAL);
        batchNamingPanel.setPadding(0, ThemeHelper.dp(ctx, 4), 0, 0);

        prefixInput = new EditText(ctx);
        prefixInput.setHint(R.string.export_prefix_hint);
        prefixInput.setSingleLine(true);
        prefixInput.setTextColor(ThemeHelper.resolveColor(ctx, R.attr.dsTextMainColor));
        batchNamingPanel.addView(prefixInput);

        datePrefixCheck = new CheckBox(ctx);
        datePrefixCheck.setText(R.string.export_date_prefix);
        datePrefixCheck.setTextColor(ThemeHelper.resolveColor(ctx, R.attr.dsTextMainColor));
        batchNamingPanel.addView(datePrefixCheck);
        body.addView(batchNamingPanel);

        // PDF sifreleme
        encryptPdfCheck = new CheckBox(ctx);
        encryptPdfCheck.setText(R.string.export_encrypt_pdf);
        encryptPdfCheck.setTextColor(ThemeHelper.resolveColor(ctx, R.attr.dsTextMainColor));
        body.addView(encryptPdfCheck);

        exportPasswordInput = new EditText(ctx);
        exportPasswordInput.setHint(R.string.export_pdf_password_hint);
        exportPasswordInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        exportPasswordInput.setTextColor(ThemeHelper.resolveColor(ctx, R.attr.dsTextMainColor));
        exportPasswordInput.setVisibility(View.GONE);
        body.addView(exportPasswordInput);

        stripMetadataCheck = new CheckBox(ctx);
        stripMetadataCheck.setText(R.string.export_strip_metadata);
        stripMetadataCheck.setTextColor(ThemeHelper.resolveColor(ctx, R.attr.dsTextMainColor));
        body.addView(stripMetadataCheck);

        exportInfoNote = UiKit.makeText(ctx, "", 11.5f, false);
        exportInfoNote.setTextColor(ThemeHelper.resolveColor(ctx, R.attr.dsPrimaryColor));
        exportInfoNote.setPadding(0, ThemeHelper.dp(ctx, 6), 0, ThemeHelper.dp(ctx, 2));
        exportInfoNote.setVisibility(View.GONE);
        body.addView(exportInfoNote);

        exportActionBtn = UiKit.makeButton(ctx, ctx.getString(R.string.btn_export_action), true);
        LinearLayout.LayoutParams exLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        exLp.topMargin = ThemeHelper.dp(ctx, 10);
        exportActionBtn.setLayoutParams(exLp);
        exportActionBtn.setOnClickListener(v -> callback.onExportRequested());
        body.addView(exportActionBtn);

        // Kayitli tercihleri geri yukle
        restoringPrefs = true;
        int savedScope = AppPrefs.getLastScopeId(ctx, SCOPE_SINGLE);
        if (savedScope != SCOPE_SINGLE && savedScope != SCOPE_PER_FILE && savedScope != SCOPE_PER_PAGE) {
            savedScope = SCOPE_SINGLE;
        }
        scopeRadioGroup.check(savedScope);
        rebuildFormatOptions(savedScope);
        int savedFormat = AppPrefs.getLastFormatId(ctx, FMT_PDF);
        if (formatRadioGroup.findViewById(savedFormat) != null) {
            formatRadioGroup.check(savedFormat);
        }
        int savedDpi = AppPrefs.getExportDpi(ctx);
        dpiSpinner.setSelection(dpiToIndex(savedDpi));
        qualitySpinner.setSelection(qualityToIndex(AppPrefs.getJpegQuality(ctx)));
        nupSpinner.setSelection(nupToIndex(AppPrefs.getNupMode(ctx)));
        pageNumbersCheck.setChecked(AppPrefs.getAddPageNumbers(ctx));
        datePrefixCheck.setChecked(AppPrefs.getAddDatePrefix(ctx));
        restoringPrefs = false;

        // Dinleyiciler
        scopeRadioGroup.setOnCheckedChangeListener((group, checkedId) -> {
            if (!restoringPrefs) AppPrefs.setLastScopeId(ctx, checkedId);
            rebuildFormatOptions(checkedId);
            updateSummary();
        });
        formatRadioGroup.setOnCheckedChangeListener((group, checkedId) -> {
            if (!restoringPrefs) AppPrefs.setLastFormatId(ctx, checkedId);
            updateSummary();
        });
        dpiSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (!restoringPrefs && position >= 0 && position < DPI_VALUES.length) {
                    AppPrefs.setExportDpi(ctx, DPI_VALUES[position]);
                    updateSummary();
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        qualitySpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (!restoringPrefs && position >= 0 && position < QUALITY_VALUES.length) {
                    AppPrefs.setJpegQuality(ctx, QUALITY_VALUES[position]);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        nupSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (!restoringPrefs && position >= 0 && position < NUP_VALUES.length) {
                    AppPrefs.setNupMode(ctx, NUP_VALUES[position]);
                    updateSummary();
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        pageNumbersCheck.setOnCheckedChangeListener((btn, checked) -> {
            if (!restoringPrefs) AppPrefs.setAddPageNumbers(ctx, checked);
        });
        datePrefixCheck.setOnCheckedChangeListener((btn, checked) -> {
            if (!restoringPrefs) AppPrefs.setAddDatePrefix(ctx, checked);
        });
        encryptPdfCheck.setOnCheckedChangeListener((btn, checked) ->
                exportPasswordInput.setVisibility(checked ? View.VISIBLE : View.GONE));
    }

    public LinearLayout getBodyView() {
        return body;
    }

    public void attachSummaryView(TextView summary) {
        this.headerSummary = summary;
    }

    public void applyPreset(int scopeId, int fmtId, int dpi) {
        applyPreset(scopeId, fmtId, dpi, 90, 1);
    }

    public void applyPreset(int scopeId, int fmtId, int dpi, int jpegQuality, int nupMode) {
        scopeRadioGroup.check(scopeId);
        rebuildFormatOptions(scopeId);
        if (formatRadioGroup.findViewById(fmtId) != null) {
            formatRadioGroup.check(fmtId);
        }
        dpiSpinner.setSelection(dpiToIndex(dpi));
        qualitySpinner.setSelection(qualityToIndex(jpegQuality));
        nupSpinner.setSelection(nupToIndex(nupMode));
        updateSummary();
    }

    public int getSelectedScopeId() {
        return scopeRadioGroup.getCheckedRadioButtonId();
    }

    public int getSelectedFormatId() {
        return formatRadioGroup.getCheckedRadioButtonId();
    }

    public int getSelectedDpi() {
        int idx = dpiSpinner.getSelectedItemPosition();
        return (idx >= 0 && idx < DPI_VALUES.length) ? DPI_VALUES[idx] : 300;
    }

    public int getSelectedQuality() {
        int idx = qualitySpinner.getSelectedItemPosition();
        return (idx >= 0 && idx < QUALITY_VALUES.length) ? QUALITY_VALUES[idx] : 90;
    }

    public int getSelectedNup() {
        int idx = nupSpinner.getSelectedItemPosition();
        return (idx >= 0 && idx < NUP_VALUES.length) ? NUP_VALUES[idx] : 1;
    }

    public ExportFormat getSelectedExportFormat() {
        int scope = scopeRadioGroup.getCheckedRadioButtonId();
        int fmt = formatRadioGroup.getCheckedRadioButtonId();
        if (scope == SCOPE_PER_FILE) {
            if (fmt == FMT_TIFF) return ExportFormat.TIFF_PER_FILE;
            if (fmt == FMT_TXT) return ExportFormat.TXT_PER_FILE;
            return ExportFormat.PDF_PER_FILE;
        }
        if (scope == SCOPE_PER_PAGE) {
            if (fmt == FMT_JPG) return ExportFormat.JPG_FOLDER;
            if (fmt == FMT_PNG) return ExportFormat.PNG_FOLDER;
            if (fmt == FMT_TXT) return ExportFormat.TXT_PER_PAGE;
            return ExportFormat.PDF_PER_PAGE;
        }
        if (fmt == FMT_TIFF) return ExportFormat.TIFF_MULTIPAGE_G4;
        if (fmt == FMT_TXT) return ExportFormat.TXT_SINGLE;
        return ExportFormat.PDF_SINGLE;
    }

    public ExportOptions buildExportOptions(ExportFormat format, FilterMode overrideFilter,
                                            PageSizeSpec overrideSize, OcrAction overrideOcr,
                                            boolean skipDigital, String ocrLang,
                                            AtomicBoolean cancelToken) {
        boolean isPdf = (format == ExportFormat.PDF_SINGLE
                || format == ExportFormat.PDF_PER_FILE
                || format == ExportFormat.PDF_PER_PAGE);
        String outPassword = null;
        if (isPdf && encryptPdfCheck.isChecked()) {
            String candidate = exportPasswordInput.getText().toString();
            if (!candidate.isEmpty()) outPassword = candidate;
        }
        int dpiIdx = dpiSpinner.getSelectedItemPosition();
        int targetDpi = (dpiIdx >= 0 && dpiIdx < DPI_VALUES.length) ? DPI_VALUES[dpiIdx] : 300;
        String wm = isPdf ? watermarkInput.getText().toString() : null;
        boolean pageNums = isPdf && pageNumbersCheck.isChecked();
        String prefix = prefixInput.getText().toString();
        boolean datePrefix = datePrefixCheck.isChecked();
        boolean stripMeta = isPdf && stripMetadataCheck.isChecked();
        boolean modPageResize = AppPrefs.isModuleEnabled(ctx, StudioModule.PAGE_RESIZE);
        boolean modNup = AppPrefs.isModuleEnabled(ctx, StudioModule.NUP_LAYOUT);
        int nupIdx = nupSpinner.getSelectedItemPosition();
        int nupMode = (isPdf && nupIdx >= 0 && nupIdx < NUP_VALUES.length) ? NUP_VALUES[nupIdx] : 1;
        int qIdx = qualitySpinner.getSelectedItemPosition();
        int jpegQuality = (qIdx >= 0 && qIdx < QUALITY_VALUES.length) ? QUALITY_VALUES[qIdx] : 90;
        ExportOptions raw = new ExportOptions(overrideFilter, overrideSize, overrideOcr, skipDigital,
                ocrLang, outPassword, cancelToken, targetDpi, wm, pageNums, prefix, datePrefix,
                stripMeta, modPageResize, nupMode, jpegQuality);
        return ExportOptions.applyModuleMask(
                raw,
                modPageResize,
                AppPrefs.isModuleEnabled(ctx, StudioModule.DPI_CONTROL),
                AppPrefs.isModuleEnabled(ctx, StudioModule.WATERMARK_PAGENUM),
                AppPrefs.isModuleEnabled(ctx, StudioModule.PDF_PRIVACY),
                AppPrefs.isModuleEnabled(ctx, StudioModule.BATCH_NAMING),
                modNup);
    }

    public void updateSummary() {
        if (headerSummary == null) return;
        int fileCount = StudioSession.get().countNonEmptyFiles();
        int pageCount = callback.countEffectivePages();
        int scope = scopeRadioGroup.getCheckedRadioButtonId();
        int fmt = formatRadioGroup.getCheckedRadioButtonId();

        String fmtLabel;
        if (fmt == FMT_TIFF) fmtLabel = ctx.getString(R.string.format_tiff_g4);
        else if (fmt == FMT_JPG) fmtLabel = ctx.getString(R.string.format_jpg);
        else if (fmt == FMT_PNG) fmtLabel = ctx.getString(R.string.format_png);
        else if (fmt == FMT_TXT) fmtLabel = ctx.getString(R.string.format_txt);
        else fmtLabel = ctx.getString(R.string.format_pdf);

        String btnText;
        String summary;
        if (scope == SCOPE_PER_FILE) {
            btnText = ctx.getString(R.string.export_btn_batch, fileCount, fmtLabel);
            summary = ctx.getString(R.string.export_scope_per_file) + " • " + fmtLabel;
        } else if (scope == SCOPE_PER_PAGE) {
            btnText = ctx.getString(R.string.export_btn_split, pageCount, fmtLabel);
            summary = ctx.getString(R.string.export_scope_per_page) + " • " + fmtLabel;
        } else {
            btnText = ctx.getString(R.string.export_btn_single, fmtLabel);
            summary = ctx.getString(R.string.export_scope_single) + " • " + fmtLabel;
        }
        headerSummary.setText(summary);
        exportActionBtn.setText(btnText);

        boolean isPdfFmt = (fmt == FMT_PDF);
        boolean isTxtFmt = (fmt == FMT_TXT);
        boolean isBatchScope = (scope == SCOPE_PER_FILE || scope == SCOPE_PER_PAGE);

        boolean modDpi = AppPrefs.isModuleEnabled(ctx, StudioModule.DPI_CONTROL);
        boolean modNup = AppPrefs.isModuleEnabled(ctx, StudioModule.NUP_LAYOUT);
        boolean modWm = AppPrefs.isModuleEnabled(ctx, StudioModule.WATERMARK_PAGENUM);
        boolean modPrivacy = AppPrefs.isModuleEnabled(ctx, StudioModule.PDF_PRIVACY);
        boolean modNaming = AppPrefs.isModuleEnabled(ctx, StudioModule.BATCH_NAMING);

        dpiRow.setVisibility(modDpi && !isTxtFmt ? View.VISIBLE : View.GONE);
        qualityRow.setVisibility(modDpi && !isTxtFmt && fmt != FMT_TIFF && fmt != FMT_PNG ? View.VISIBLE : View.GONE);
        nupRow.setVisibility(modNup && isPdfFmt ? View.VISIBLE : View.GONE);
        pdfOverlayPanel.setVisibility(modWm && isPdfFmt ? View.VISIBLE : View.GONE);
        batchNamingPanel.setVisibility(modNaming && isBatchScope ? View.VISIBLE : View.GONE);
        encryptPdfCheck.setVisibility(modPrivacy && isPdfFmt ? View.VISIBLE : View.GONE);
        exportPasswordInput.setVisibility(modPrivacy && isPdfFmt && encryptPdfCheck.isChecked() ? View.VISIBLE : View.GONE);
        stripMetadataCheck.setVisibility(modPrivacy && isPdfFmt ? View.VISIBLE : View.GONE);

        if (fmt == FMT_TIFF) {
            exportInfoNote.setText(R.string.export_note_tiff);
            exportInfoNote.setVisibility(View.VISIBLE);
        } else if (fmt == FMT_TXT) {
            exportInfoNote.setText(R.string.export_note_txt);
            exportInfoNote.setVisibility(View.VISIBLE);
        } else if ((fmt == FMT_JPG || fmt == FMT_PNG) && callback.hasAnyPendingOcr()) {
            exportInfoNote.setText(R.string.export_note_image_ocr);
            exportInfoNote.setVisibility(View.VISIBLE);
        } else {
            exportInfoNote.setVisibility(View.GONE);
        }
    }

    private void rebuildFormatOptions(int scopeId) {
        formatRadioGroup.removeAllViews();
        if (scopeId == SCOPE_PER_PAGE) {
            addRadio(formatRadioGroup, FMT_PDF, ctx.getString(R.string.format_pdf), true);
            addRadio(formatRadioGroup, FMT_JPG, ctx.getString(R.string.format_jpg), false);
            addRadio(formatRadioGroup, FMT_PNG, ctx.getString(R.string.format_png), false);
            addRadio(formatRadioGroup, FMT_TXT, ctx.getString(R.string.format_txt), false);
        } else {
            addRadio(formatRadioGroup, FMT_PDF, ctx.getString(R.string.format_pdf), true);
            addRadio(formatRadioGroup, FMT_TIFF, ctx.getString(R.string.format_tiff_g4), false);
            addRadio(formatRadioGroup, FMT_TXT, ctx.getString(R.string.format_txt), false);
        }
    }

    private static int dpiToIndex(int dpi) {
        for (int i = 0; i < DPI_VALUES.length; i++) {
            if (DPI_VALUES[i] == dpi) return i;
        }
        return 2; // 300 DPI
    }

    private static int nupToIndex(int nup) {
        for (int i = 0; i < NUP_VALUES.length; i++) {
            if (NUP_VALUES[i] == nup) return i;
        }
        return 0; // 1 sayfa / yaprak
    }

    private static int qualityToIndex(int q) {
        for (int i = 0; i < QUALITY_VALUES.length; i++) {
            if (QUALITY_VALUES[i] == q) return i;
        }
        return 0; // 90 (yuksek)
    }

    private void addRadio(RadioGroup group, int id, String label, boolean checked) {
        RadioButton rb = new RadioButton(ctx);
        rb.setId(id);
        rb.setText(label);
        rb.setTextColor(ThemeHelper.resolveColor(ctx, R.attr.dsTextMainColor));
        rb.setMinHeight(ThemeHelper.dp(ctx, 40));
        rb.setChecked(checked);
        group.addView(rb);
    }
}
