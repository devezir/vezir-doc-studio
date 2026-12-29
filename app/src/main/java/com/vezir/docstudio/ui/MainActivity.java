package com.vezir.docstudio.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import com.vezir.docstudio.BuildConfig;
import com.vezir.docstudio.R;
import com.vezir.docstudio.data.AppPrefs;
import com.vezir.docstudio.data.ErrorLogStore;
import com.vezir.docstudio.data.ExportOrchestrator;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.data.TempImageProvider;
import com.vezir.docstudio.data.ThemeHelper;
import com.vezir.docstudio.engine.BitmapFilterUtils;
import com.vezir.docstudio.engine.PdfRenderEngine;
import com.vezir.docstudio.engine.TessdataManager;
import com.vezir.docstudio.engine.TiffReader;
import com.vezir.docstudio.model.ExportFormat;
import com.vezir.docstudio.model.FilterMode;
import com.vezir.docstudio.model.OcrAction;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.PageSizeSpec;
import com.vezir.docstudio.model.PaperSize;
import com.vezir.docstudio.model.SourceFile;
import com.vezir.docstudio.model.TextLayerKind;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Asama 1: Dosyalar ekrani.
 * Kompakt ust bar (Logo + Baslik + Ayarlar), Dosya Ekle/Kamera ve 5 kapali akordiyon bolumu:
 * Eklenen Dosyalar, Boyut, Filtreler, Metin Tanima (OCR) ve Cikti (PDF / G4 TIFF / JPG / PNG / TXT).
 */
public class MainActivity extends Activity {

    private static final int REQ_OPEN_FILES = 101;
    private static final int REQ_CAMERA = 102;
    private static final int REQ_SAVE_PDF = 103;
    private static final int REQ_SAVE_TIFF = 104;
    private static final int REQ_SAVE_FOLDER = 105;
    private static final int REQ_SAVE_TXT = 106;

    private static final int SIZE_ID_KEEP = 50;
    private static final int SIZE_ID_RESIZE = 51;

    private static final int MODE_ID_KEEP = 10;
    private static final int MODE_ID_ORIGINAL = 11;
    private static final int MODE_ID_MAGIC = 12;
    private static final int MODE_ID_BW = 13;
    private static final int MODE_ID_FAX = 14;

    private static final int OCR_ID_KEEP = 60;
    private static final int OCR_ID_RE_ALL = 61;
    private static final int OCR_ID_REMOVE_ALL = 62;

    private static final int SCOPE_SINGLE = 21;
    private static final int SCOPE_PER_FILE = 22;
    private static final int SCOPE_PER_PAGE = 23;

    private static final int FMT_PDF = 31;
    private static final int FMT_TIFF = 32;
    private static final int FMT_JPG = 33;
    private static final int FMT_PNG = 34;
    private static final int FMT_TXT = 35;

    private static final PaperSize[] PRESET_SIZES = new PaperSize[]{
            PaperSize.A5, PaperSize.A4, PaperSize.A3, PaperSize.A2,
            PaperSize.A1, PaperSize.A0, PaperSize.LETTER, PaperSize.LEGAL
    };

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private static final String[] OCR_LANG_CODES = new String[]{"tur+eng", "tur", "eng", "deu", "spa", "fra", "ara", "rus"};
    private static final String[] OCR_LANG_LABELS = new String[]{
            "TR + EN", "Türkçe (tur)", "English (eng)", "Deutsch (deu)",
            "Español (spa)", "Français (fra)", "العربية (ara)", "Русский (rus)"
    };

    private TextView statusText;

    // Akordiyon 1: Eklenen Dosyalar
    private TextView filesHeaderTitle;
    private TextView filesHeaderSummary;
    private LinearLayout fileListContainer;

    // Akordiyon 2: Boyut
    private TextView sizeHeaderSummary;
    private RadioGroup sizeRadioGroup;
    private LinearLayout sizeControlsPanel;
    private EditText customWidthInput;
    private EditText customHeightInput;
    private final Button[] presetSizeButtons = new Button[PRESET_SIZES.length];
    private PageSizeSpec globalTargetSize = PageSizeSpec.ofPreset(PaperSize.A4);

    // Akordiyon 3: Filtreler
    private TextView filtersHeaderSummary;
    private RadioGroup modeRadioGroup;

    // Akordiyon 4: Metin Tanima (OCR)
    private TextView ocrHeaderSummary;
    private RadioGroup ocrRadioGroup;
    private Spinner ocrLangSpinner;
    private CheckBox skipDigitalCheck;

    // Akordiyon 5: Cikti
    private TextView exportHeaderSummary;
    private RadioGroup scopeRadioGroup;
    private RadioGroup formatRadioGroup;
    private TextView exportInfoNote;
    private Button exportActionBtn;

    private File pendingCameraFile;
    private ExportFormat pendingFolderFormat;
    private volatile boolean isExporting = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ErrorLogStore.installCrashHandler(this);
        ThemeHelper.applyTheme(this);
        super.onCreate(savedInstanceState);
        buildUi();
        handleIncomingIntent(getIntent());
        refreshAllSummaries();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshAllSummaries();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }

    private void buildUi() {
        int bgColor = ThemeHelper.resolveColor(this, R.attr.dsBgColor);
        int pad = ThemeHelper.dp(this, 14);

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(bgColor);

        // Ust Baslik Bari
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(pad, ThemeHelper.dp(this, 10), pad, ThemeHelper.dp(this, 8));

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_launcher);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setContentDescription(getString(R.string.app_name));
        int logoSize = ThemeHelper.dp(this, 36);
        logo.setLayoutParams(new LinearLayout.LayoutParams(logoSize, logoSize));
        header.addView(logo);

        TextView appTitle = UiKit.makeText(this, getString(R.string.app_name), 16.5f, false);
        appTitle.setTypeface(null, Typeface.BOLD);
        appTitle.setTextColor(ThemeHelper.resolveColor(this, R.attr.dsPrimaryColor));
        appTitle.setPadding(ThemeHelper.dp(this, 10), 0, ThemeHelper.dp(this, 8), 0);
        appTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(appTitle);

        Button settingsBtn = UiKit.makeCompactButton(this, getString(R.string.btn_settings), false);
        settingsBtn.setOnClickListener(v -> showSettingsDialog());
        header.addView(settingsBtn);
        outer.addView(header);

        // Kaydirilabilir icerik
        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(pad, ThemeHelper.dp(this, 4), pad, pad);

        // Dosya Ekle & Kamera
        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        Button addBtn = UiKit.makeButton(this, getString(R.string.btn_add_files), true);
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f);
        addLp.setMarginEnd(ThemeHelper.dp(this, 8));
        addBtn.setLayoutParams(addLp);
        addBtn.setOnClickListener(v -> openDocumentPicker());
        actionRow.addView(addBtn);

        Button camBtn = UiKit.makeButton(this, getString(R.string.btn_take_photo), false);
        camBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        camBtn.setOnClickListener(v -> openCamera());
        actionRow.addView(camBtn);
        content.addView(actionRow);

        // Durum satiri
        statusText = UiKit.makeText(this, getString(R.string.status_ready), 12.5f, true);
        statusText.setPadding(ThemeHelper.dp(this, 4), ThemeHelper.dp(this, 10),
                ThemeHelper.dp(this, 4), ThemeHelper.dp(this, 10));
        content.addView(statusText);

        // Akordiyon 1: Eklenen Dosyalar
        LinearLayout filesBody = new LinearLayout(this);
        filesBody.setOrientation(LinearLayout.VERTICAL);
        filesBody.setPadding(0, ThemeHelper.dp(this, 10), 0, 0);

        fileListContainer = new LinearLayout(this);
        fileListContainer.setOrientation(LinearLayout.VERTICAL);
        filesBody.addView(fileListContainer);

        LinearLayout fileActionsRow = new LinearLayout(this);
        fileActionsRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams farLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        farLp.topMargin = ThemeHelper.dp(this, 8);
        fileActionsRow.setLayoutParams(farLp);

        Button editPagesBtn = UiKit.makeButton(this, getString(R.string.btn_edit_pages), true);
        LinearLayout.LayoutParams epLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f);
        epLp.setMarginEnd(ThemeHelper.dp(this, 8));
        editPagesBtn.setLayoutParams(epLp);
        editPagesBtn.setOnClickListener(v -> {
            if (isExporting) {
                return;
            }
            if (StudioSession.get().getFiles().isEmpty()) {
                setStatus(getString(R.string.status_no_files));
                return;
            }
            if (StudioSession.get().hasAnalyzingFiles()) {
                setStatus(getString(R.string.status_analyzing));
                return;
            }
            StudioSession.get().ensurePagesBuilt();
            startActivity(new Intent(MainActivity.this, PagesActivity.class));
        });
        fileActionsRow.addView(editPagesBtn);

        Button clearBtn = UiKit.makeButton(this, getString(R.string.btn_clear_all), false);
        clearBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        clearBtn.setOnClickListener(v -> {
            if (isExporting) {
                return;
            }
            StudioSession.get().clearAll();
            refreshAllSummaries();
            setStatus(getString(R.string.status_ready));
        });
        fileActionsRow.addView(clearBtn);
        filesBody.addView(fileActionsRow);

        AccordionRefs filesAcc = buildAccordion(getString(R.string.stage_files_title, 0),
                getString(R.string.summary_files_empty), filesBody);
        filesHeaderTitle = filesAcc.title;
        filesHeaderSummary = filesAcc.summary;
        content.addView(filesAcc.card);

        // Akordiyon 2: Boyut
        LinearLayout sizeBody = buildSizeAccordionBody();
        AccordionRefs sizeAcc = buildAccordion(getString(R.string.accordion_size_title),
                getString(R.string.size_summary_keep), sizeBody);
        sizeHeaderSummary = sizeAcc.summary;
        content.addView(sizeAcc.card);

        // Akordiyon 3: Filtreler
        LinearLayout filtersBody = new LinearLayout(this);
        filtersBody.setOrientation(LinearLayout.VERTICAL);
        filtersBody.setPadding(0, ThemeHelper.dp(this, 8), 0, 0);

        modeRadioGroup = new RadioGroup(this);
        modeRadioGroup.setOrientation(RadioGroup.VERTICAL);
        addRadio(modeRadioGroup, MODE_ID_KEEP, getString(R.string.mode_keep_per_page), true);
        addRadio(modeRadioGroup, MODE_ID_ORIGINAL, getString(R.string.mode_original), false);
        addRadio(modeRadioGroup, MODE_ID_MAGIC, getString(R.string.mode_magic), false);
        addRadio(modeRadioGroup, MODE_ID_BW, getString(R.string.mode_bw), false);
        addRadio(modeRadioGroup, MODE_ID_FAX, getString(R.string.mode_fax_300), false);
        filtersBody.addView(modeRadioGroup);

        modeRadioGroup.setOnCheckedChangeListener((group, checkedId) -> updateFilterSummary());

        AccordionRefs filtersAcc = buildAccordion(getString(R.string.accordion_filters_title),
                getString(R.string.summary_keep_per_page), filtersBody);
        filtersHeaderSummary = filtersAcc.summary;
        content.addView(filtersAcc.card);

        // Akordiyon 4: Metin Tanima (OCR)
        LinearLayout ocrBody = buildOcrAccordionBody();
        AccordionRefs ocrAcc = buildAccordion(getString(R.string.accordion_ocr_title),
                getString(R.string.ocr_summary_keep, 0), ocrBody);
        ocrHeaderSummary = ocrAcc.summary;
        content.addView(ocrAcc.card);

        // Akordiyon 5: Cikti
        LinearLayout exportBody = new LinearLayout(this);
        exportBody.setOrientation(LinearLayout.VERTICAL);
        exportBody.setPadding(0, ThemeHelper.dp(this, 10), 0, 0);

        TextView scopeLabel = UiKit.makeText(this, getString(R.string.export_scope_label), 12.5f, true);
        scopeLabel.setTypeface(null, Typeface.BOLD);
        exportBody.addView(scopeLabel);

        scopeRadioGroup = new RadioGroup(this);
        scopeRadioGroup.setOrientation(RadioGroup.VERTICAL);
        addRadio(scopeRadioGroup, SCOPE_SINGLE, getString(R.string.export_scope_single), true);
        addRadio(scopeRadioGroup, SCOPE_PER_FILE, getString(R.string.export_scope_per_file), false);
        addRadio(scopeRadioGroup, SCOPE_PER_PAGE, getString(R.string.export_scope_per_page), false);
        exportBody.addView(scopeRadioGroup);

        TextView formatLabel = UiKit.makeText(this, getString(R.string.export_format_label), 12.5f, true);
        formatLabel.setTypeface(null, Typeface.BOLD);
        formatLabel.setPadding(0, ThemeHelper.dp(this, 8), 0, 0);
        exportBody.addView(formatLabel);

        formatRadioGroup = new RadioGroup(this);
        formatRadioGroup.setOrientation(RadioGroup.VERTICAL);
        exportBody.addView(formatRadioGroup);

        exportInfoNote = UiKit.makeText(this, "", 11.5f, false);
        exportInfoNote.setTextColor(ThemeHelper.resolveColor(this, R.attr.dsPrimaryColor));
        exportInfoNote.setPadding(0, ThemeHelper.dp(this, 6), 0, ThemeHelper.dp(this, 2));
        exportInfoNote.setVisibility(View.GONE);
        exportBody.addView(exportInfoNote);

        exportActionBtn = UiKit.makeButton(this, getString(R.string.btn_export_action), true);
        LinearLayout.LayoutParams exLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        exLp.topMargin = ThemeHelper.dp(this, 10);
        exportActionBtn.setLayoutParams(exLp);
        exportActionBtn.setOnClickListener(v -> triggerSelectedExport());
        exportBody.addView(exportActionBtn);

        scopeRadioGroup.setOnCheckedChangeListener((group, checkedId) -> {
            rebuildFormatOptions(checkedId);
            updateExportSummary();
        });
        formatRadioGroup.setOnCheckedChangeListener((group, checkedId) -> updateExportSummary());

        AccordionRefs exportAcc = buildAccordion(getString(R.string.accordion_export_title), "", exportBody);
        exportHeaderSummary = exportAcc.summary;
        content.addView(exportAcc.card);

        rebuildFormatOptions(SCOPE_SINGLE);

        scroll.addView(content);
        outer.addView(scroll);
        setContentView(outer);
        UiKit.applySystemBarInsets(outer);
    }

    private LinearLayout buildSizeAccordionBody() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, ThemeHelper.dp(this, 8), 0, 0);

        sizeRadioGroup = new RadioGroup(this);
        sizeRadioGroup.setOrientation(RadioGroup.VERTICAL);
        addRadio(sizeRadioGroup, SIZE_ID_KEEP, getString(R.string.size_keep_per_page), true);
        addRadio(sizeRadioGroup, SIZE_ID_RESIZE, getString(R.string.size_resize_all), false);
        body.addView(sizeRadioGroup);

        sizeControlsPanel = new LinearLayout(this);
        sizeControlsPanel.setOrientation(LinearLayout.VERTICAL);
        sizeControlsPanel.setVisibility(View.GONE);
        sizeControlsPanel.setPadding(0, ThemeHelper.dp(this, 6), 0, 0);

        // Hazir boyut butonlari (2 satir x 4 buton)
        for (int row = 0; row < 2; row++) {
            LinearLayout presetRow = new LinearLayout(this);
            presetRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            prLp.bottomMargin = ThemeHelper.dp(this, 6);
            presetRow.setLayoutParams(prLp);

            for (int col = 0; col < 4; col++) {
                final int btnIdx = row * 4 + col;
                final PaperSize ps = PRESET_SIZES[btnIdx];
                Button b = UiKit.makeCompactButton(this, ps.label, false);
                presetSizeButtons[btnIdx] = b;
                LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (col > 0) bLp.setMarginStart(ThemeHelper.dp(this, 4));
                b.setLayoutParams(bLp);
                b.setOnClickListener(v -> {
                    globalTargetSize = PageSizeSpec.ofPreset(ps);
                    customWidthInput.setText(String.format(Locale.US, "%.1f", ps.widthCm));
                    customHeightInput.setText(String.format(Locale.US, "%.1f", ps.heightCm));
                    updatePresetButtonStyles();
                    updateSizeSummary();
                });
                presetRow.addView(b);
            }
            sizeControlsPanel.addView(presetRow);
        }

        // Elle cm girisi
        LinearLayout customRow = new LinearLayout(this);
        customRow.setOrientation(LinearLayout.HORIZONTAL);
        customRow.setGravity(Gravity.CENTER_VERTICAL);

        customWidthInput = new EditText(this);
        customWidthInput.setHint(R.string.size_width_cm);
        customWidthInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        customWidthInput.setText("21.0");
        customWidthInput.setTextColor(ThemeHelper.resolveColor(this, R.attr.dsTextMainColor));
        customWidthInput.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        customRow.addView(customWidthInput);

        TextView timesTv = UiKit.makeText(this, " × ", 14f, true);
        customRow.addView(timesTv);

        customHeightInput = new EditText(this);
        customHeightInput.setHint(R.string.size_height_cm);
        customHeightInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        customHeightInput.setText("29.7");
        customHeightInput.setTextColor(ThemeHelper.resolveColor(this, R.attr.dsTextMainColor));
        customHeightInput.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        customRow.addView(customHeightInput);

        Button applyCustomBtn = UiKit.makeCompactButton(this, getString(R.string.btn_apply), true);
        LinearLayout.LayoutParams acLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        acLp.setMarginStart(ThemeHelper.dp(this, 6));
        applyCustomBtn.setLayoutParams(acLp);
        applyCustomBtn.setOnClickListener(v -> applyCustomGlobalSize());
        customRow.addView(applyCustomBtn);

        sizeControlsPanel.addView(customRow);
        body.addView(sizeControlsPanel);

        sizeRadioGroup.setOnCheckedChangeListener((group, checkedId) -> {
            sizeControlsPanel.setVisibility(checkedId == SIZE_ID_RESIZE ? View.VISIBLE : View.GONE);
            updatePresetButtonStyles();
            updateSizeSummary();
        });
        updatePresetButtonStyles();
        return body;
    }

    private void updatePresetButtonStyles() {
        int primary = ThemeHelper.resolveColor(this, R.attr.dsPrimaryColor);
        int cardBg = ThemeHelper.resolveColor(this, R.attr.dsCardBgColor);
        int border = ThemeHelper.resolveColor(this, R.attr.dsCardBorderColor);
        int textMain = ThemeHelper.resolveColor(this, R.attr.dsTextMainColor);
        int darkFg = android.graphics.Color.parseColor("#0F172A");
        int radius = ThemeHelper.dp(this, 8);
        int stroke = ThemeHelper.dp(this, 1);

        for (int i = 0; i < PRESET_SIZES.length; i++) {
            Button b = presetSizeButtons[i];
            if (b == null) continue;
            boolean active = (globalTargetSize != null && globalTargetSize.preset == PRESET_SIZES[i]);
            b.setTextColor(active ? darkFg : textMain);
            b.setBackground(UiKit.roundedBg(active ? primary : cardBg, active ? primary : border, radius, stroke));
        }
    }

    private void syncCustomSizeInputsSilently() {
        if (customWidthInput == null || customHeightInput == null) return;
        try {
            float cw = Float.parseFloat(customWidthInput.getText().toString().trim().replace(',', '.'));
            float ch = Float.parseFloat(customHeightInput.getText().toString().trim().replace(',', '.'));
            if (cw > 0f && ch > 0f && cw <= 500f && ch <= 500f) {
                PaperSize match = PaperSize.matchPreset(PaperSize.cmToPt(cw), PaperSize.cmToPt(ch));
                globalTargetSize = (match != null && Math.abs(match.widthCm - cw) < 0.05f && Math.abs(match.heightCm - ch) < 0.05f)
                        ? PageSizeSpec.ofPreset(match)
                        : PageSizeSpec.ofCustomCm(cw, ch);
                updatePresetButtonStyles();
            }
        } catch (Exception ignored) {
        }
    }

    private void applyCustomGlobalSize() {
        try {
            float cw = Float.parseFloat(customWidthInput.getText().toString().trim().replace(',', '.'));
            float ch = Float.parseFloat(customHeightInput.getText().toString().trim().replace(',', '.'));
            if (cw <= 0f || ch <= 0f || cw > 500f || ch > 500f) {
                setStatus(getString(R.string.size_invalid_cm));
                return;
            }
            PaperSize match = PaperSize.matchPreset(PaperSize.cmToPt(cw), PaperSize.cmToPt(ch));
            globalTargetSize = (match != null && Math.abs(match.widthCm - cw) < 0.05f && Math.abs(match.heightCm - ch) < 0.05f)
                    ? PageSizeSpec.ofPreset(match)
                    : PageSizeSpec.ofCustomCm(cw, ch);
            updatePresetButtonStyles();
            updateSizeSummary();
            setStatus(getString(R.string.status_ready));
        } catch (Exception e) {
            setStatus(getString(R.string.size_invalid_cm));
        }
    }

    private LinearLayout buildOcrAccordionBody() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, ThemeHelper.dp(this, 8), 0, 0);

        ocrRadioGroup = new RadioGroup(this);
        ocrRadioGroup.setOrientation(RadioGroup.VERTICAL);
        addRadio(ocrRadioGroup, OCR_ID_KEEP, getString(R.string.ocr_keep_per_page), true);
        addRadio(ocrRadioGroup, OCR_ID_RE_ALL, getString(R.string.ocr_re_ocr_all), false);
        addRadio(ocrRadioGroup, OCR_ID_REMOVE_ALL, getString(R.string.ocr_remove_all), false);
        body.addView(ocrRadioGroup);

        LinearLayout langRow = new LinearLayout(this);
        langRow.setOrientation(LinearLayout.HORIZONTAL);
        langRow.setGravity(Gravity.CENTER_VERTICAL);
        langRow.setPadding(ThemeHelper.dp(this, 4), ThemeHelper.dp(this, 6), 0, 0);
        langRow.addView(UiKit.makeText(this, getString(R.string.ocr_lang_label) + ": ", 13f, true));
        ocrLangSpinner = new Spinner(this);
        ArrayAdapter<String> langAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, OCR_LANG_LABELS);
        ocrLangSpinner.setAdapter(langAdapter);
        langRow.addView(ocrLangSpinner);
        body.addView(langRow);

        skipDigitalCheck = new CheckBox(this);
        skipDigitalCheck.setText(R.string.ocr_skip_digital);
        skipDigitalCheck.setChecked(true);
        skipDigitalCheck.setTextColor(ThemeHelper.resolveColor(this, R.attr.dsTextMainColor));
        skipDigitalCheck.setOnCheckedChangeListener((btn, checked) -> {
            updateOcrSummary();
            updateExportSummary();
        });
        body.addView(skipDigitalCheck);

        TextView digitalNote = UiKit.makeText(this, getString(R.string.ocr_digital_note), 11f, true);
        digitalNote.setPadding(ThemeHelper.dp(this, 4), ThemeHelper.dp(this, 2), 0, 0);
        body.addView(digitalNote);

        ocrRadioGroup.setOnCheckedChangeListener((group, checkedId) -> {
            updateOcrSummary();
            updateExportSummary();
        });
        return body;
    }

    private static final class AccordionRefs {
        final LinearLayout card;
        final TextView title;
        final TextView summary;

        AccordionRefs(LinearLayout card, TextView title, TextView summary) {
            this.card = card;
            this.title = title;
            this.summary = summary;
        }
    }

    private AccordionRefs buildAccordion(String titleText, String summaryText, final LinearLayout body) {
        LinearLayout card = UiKit.makeCard(this);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = ThemeHelper.dp(this, 10);
        card.setLayoutParams(cLp);

        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setMinimumHeight(ThemeHelper.dp(this, 44));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView titleTv = UiKit.makeText(this, titleText, 15f, false);
        titleTv.setTypeface(null, Typeface.BOLD);
        textCol.addView(titleTv);

        TextView summaryTv = UiKit.makeText(this, summaryText, 12f, true);
        summaryTv.setPadding(0, ThemeHelper.dp(this, 2), 0, 0);
        textCol.addView(summaryTv);
        headerRow.addView(textCol);

        final TextView chevron = UiKit.makeText(this, "▸", 16f, true);
        chevron.setPadding(ThemeHelper.dp(this, 10), 0, ThemeHelper.dp(this, 2), 0);
        headerRow.addView(chevron);

        body.setVisibility(View.GONE);
        headerRow.setOnClickListener(v -> {
            boolean willOpen = (body.getVisibility() != View.VISIBLE);
            body.setVisibility(willOpen ? View.VISIBLE : View.GONE);
            chevron.setText(willOpen ? "▾" : "▸");
        });

        card.addView(headerRow);
        card.addView(body);
        return new AccordionRefs(card, titleTv, summaryTv);
    }

    private void addRadio(RadioGroup group, int id, String label, boolean checked) {
        RadioButton rb = new RadioButton(this);
        rb.setId(id);
        rb.setText(label);
        rb.setTextColor(ThemeHelper.resolveColor(this, R.attr.dsTextMainColor));
        rb.setMinHeight(ThemeHelper.dp(this, 40));
        rb.setChecked(checked);
        group.addView(rb);
    }

    private void rebuildFormatOptions(int scopeId) {
        if (formatRadioGroup == null) return;
        formatRadioGroup.removeAllViews();
        if (scopeId == SCOPE_PER_PAGE) {
            addRadio(formatRadioGroup, FMT_PDF, getString(R.string.format_pdf), true);
            addRadio(formatRadioGroup, FMT_JPG, getString(R.string.format_jpg), false);
            addRadio(formatRadioGroup, FMT_PNG, getString(R.string.format_png), false);
            addRadio(formatRadioGroup, FMT_TXT, getString(R.string.format_txt), false);
        } else {
            addRadio(formatRadioGroup, FMT_PDF, getString(R.string.format_pdf), true);
            addRadio(formatRadioGroup, FMT_TIFF, getString(R.string.format_tiff_g4), false);
            addRadio(formatRadioGroup, FMT_TXT, getString(R.string.format_txt), false);
        }
    }

    private PageSizeSpec getSelectedOverrideSize() {
        if (sizeRadioGroup == null || sizeRadioGroup.getCheckedRadioButtonId() != SIZE_ID_RESIZE) {
            return null;
        }
        syncCustomSizeInputsSilently();
        return globalTargetSize;
    }

    private FilterMode getSelectedOverrideMode() {
        int id = modeRadioGroup.getCheckedRadioButtonId();
        if (id == MODE_ID_ORIGINAL) return FilterMode.ORIGINAL;
        if (id == MODE_ID_MAGIC) return FilterMode.MAGIC_COLOR;
        if (id == MODE_ID_BW) return FilterMode.BW_ADAPTIVE;
        if (id == MODE_ID_FAX) return FilterMode.FAX_300DPI_G4;
        return null;
    }

    private OcrAction getSelectedOverrideOcr() {
        if (ocrRadioGroup == null) return null;
        int id = ocrRadioGroup.getCheckedRadioButtonId();
        if (id == OCR_ID_RE_ALL) return OcrAction.RE_OCR;
        if (id == OCR_ID_REMOVE_ALL) return OcrAction.REMOVE_OCR;
        return null;
    }

    private ExportFormat getSelectedExportFormat() {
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

    private void triggerSelectedExport() {
        ExportFormat fmt = getSelectedExportFormat();
        if (fmt == ExportFormat.PDF_SINGLE) {
            launchSaveFile(REQ_SAVE_PDF, "application/pdf", "vezir_evrak.pdf");
        } else if (fmt == ExportFormat.TIFF_MULTIPAGE_G4) {
            launchSaveFile(REQ_SAVE_TIFF, "image/tiff", "vezir_evrak_300dpi_g4.tif");
        } else if (fmt == ExportFormat.TXT_SINGLE) {
            launchSaveFile(REQ_SAVE_TXT, "text/plain", "vezir_evrak.txt");
        } else {
            launchSaveFolder(fmt);
        }
    }

    private String getSelectedOcrLang() {
        if (ocrLangSpinner == null) return "tur+eng";
        int idx = ocrLangSpinner.getSelectedItemPosition();
        if (idx >= 0 && idx < OCR_LANG_CODES.length) {
            return OCR_LANG_CODES[idx];
        }
        return "tur+eng";
    }

    private void refreshAllSummaries() {
        renderFileList();
        updateSizeSummary();
        updateFilterSummary();
        updateOcrSummary();
        updateExportSummary();
    }

    private void updateSizeSummary() {
        if (sizeHeaderSummary == null) return;
        PageSizeSpec override = getSelectedOverrideSize();
        if (override != null) {
            sizeHeaderSummary.setText(getString(R.string.size_summary_all, override.getShortLabel()));
            return;
        }
        int resized = 0;
        for (PageItem p : StudioSession.get().getPages()) {
            if (p.targetSize != null) resized++;
        }
        if (resized > 0) {
            sizeHeaderSummary.setText(getString(R.string.size_summary_keep_custom, resized));
        } else {
            sizeHeaderSummary.setText(getString(R.string.size_summary_keep));
        }
    }

    private void updateFilterSummary() {
        if (filtersHeaderSummary == null) return;
        FilterMode override = getSelectedOverrideMode();
        if (override == null) {
            int customCount = 0;
            for (PageItem p : StudioSession.get().getPages()) {
                if (p.filterMode != FilterMode.ORIGINAL || p.isEditedRaster()) {
                    customCount++;
                }
            }
            if (customCount > 0) {
                filtersHeaderSummary.setText(getString(R.string.summary_mixed_pages, customCount));
            } else {
                filtersHeaderSummary.setText(getString(R.string.summary_keep_per_page));
            }
        } else {
            String label;
            if (override == FilterMode.ORIGINAL) label = getString(R.string.mode_original);
            else if (override == FilterMode.MAGIC_COLOR) label = getString(R.string.mode_magic);
            else if (override == FilterMode.BW_ADAPTIVE) label = getString(R.string.mode_bw);
            else label = getString(R.string.mode_fax_300);
            filtersHeaderSummary.setText(getString(R.string.summary_all_mode, label));
        }
    }

    private void updateOcrSummary() {
        if (ocrHeaderSummary == null) return;
        OcrAction override = getSelectedOverrideOcr();
        if (override == OcrAction.RE_OCR) {
            ocrHeaderSummary.setText(getString(R.string.ocr_summary_re_all));
            return;
        }
        if (override == OcrAction.REMOVE_OCR) {
            ocrHeaderSummary.setText(getString(R.string.ocr_summary_remove_all));
            return;
        }
        int withText = 0;
        int pending = 0;
        List<PageItem> pages = StudioSession.get().getPages();
        if (!pages.isEmpty()) {
            for (PageItem p : pages) {
                if (p.textLayerKind != TextLayerKind.NONE) withText++;
                if (p.ocrAction != OcrAction.KEEP
                        || (p.geometryModified && p.textLayerKind != TextLayerKind.NONE)) {
                    pending++;
                }
            }
        } else {
            for (SourceFile sf : StudioSession.get().getFiles()) {
                withText += sf.textLayerPages.size();
            }
        }
        if (pending > 0) {
            ocrHeaderSummary.setText(getString(R.string.ocr_summary_keep_pending, pending));
        } else {
            ocrHeaderSummary.setText(getString(R.string.ocr_summary_keep, withText));
        }
    }

    private void updateExportSummary() {
        if (exportHeaderSummary == null || exportActionBtn == null || exportInfoNote == null) return;
        int fileCount = StudioSession.get().countNonEmptyFiles();
        int pageCount = countEffectivePages();
        int scope = scopeRadioGroup.getCheckedRadioButtonId();
        int fmt = formatRadioGroup.getCheckedRadioButtonId();

        String fmtLabel;
        if (fmt == FMT_TIFF) fmtLabel = getString(R.string.format_tiff_g4);
        else if (fmt == FMT_JPG) fmtLabel = getString(R.string.format_jpg);
        else if (fmt == FMT_PNG) fmtLabel = getString(R.string.format_png);
        else if (fmt == FMT_TXT) fmtLabel = getString(R.string.format_txt);
        else fmtLabel = getString(R.string.format_pdf);

        String btnText;
        String summary;
        if (scope == SCOPE_PER_FILE) {
            btnText = getString(R.string.export_btn_batch, fileCount, fmtLabel);
            summary = getString(R.string.export_scope_per_file) + " • " + fmtLabel;
        } else if (scope == SCOPE_PER_PAGE) {
            btnText = getString(R.string.export_btn_split, pageCount, fmtLabel);
            summary = getString(R.string.export_scope_per_page) + " • " + fmtLabel;
        } else {
            btnText = getString(R.string.export_btn_single, fmtLabel);
            summary = getString(R.string.export_scope_single) + " • " + fmtLabel;
        }
        exportHeaderSummary.setText(summary);
        exportActionBtn.setText(btnText);

        // Baglamsal bilgi notu
        if (fmt == FMT_TIFF) {
            exportInfoNote.setText(R.string.export_note_tiff);
            exportInfoNote.setVisibility(View.VISIBLE);
        } else if (fmt == FMT_TXT) {
            exportInfoNote.setText(R.string.export_note_txt);
            exportInfoNote.setVisibility(View.VISIBLE);
        } else if ((fmt == FMT_JPG || fmt == FMT_PNG) && hasAnyPendingOcr()) {
            exportInfoNote.setText(R.string.export_note_image_ocr);
            exportInfoNote.setVisibility(View.VISIBLE);
        } else {
            exportInfoNote.setVisibility(View.GONE);
        }
    }

    private boolean hasAnyPendingOcr() {
        if (getSelectedOverrideOcr() == OcrAction.RE_OCR) return true;
        for (PageItem p : StudioSession.get().getPages()) {
            if (p.ocrAction == OcrAction.RE_OCR
                    || (p.geometryModified && p.textLayerKind != TextLayerKind.NONE)) {
                return true;
            }
        }
        return false;
    }

    private int countEffectivePages() {
        List<PageItem> pages = StudioSession.get().getPages();
        if (!pages.isEmpty()) return pages.size();
        int total = 0;
        for (SourceFile sf : StudioSession.get().getFiles()) {
            total += Math.max(1, sf.pageCount);
        }
        return total;
    }

    private void showSettingsDialog() {
        final String[] items = new String[]{
                getString(R.string.theme_label),
                getString(R.string.error_log_title),
                getString(R.string.settings_about)
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.settings_title)
                .setItems(items, (dialog, which) -> {
                    if (which == 0) {
                        showThemeDialog();
                    } else if (which == 1) {
                        showErrorLogDialog();
                    } else {
                        showAboutDialog();
                    }
                })
                .setNegativeButton(R.string.btn_close, null)
                .show();
    }

    private void showAboutDialog() {
        String msg = getString(R.string.about_message, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE);
        new AlertDialog.Builder(this)
                .setTitle(R.string.settings_about)
                .setMessage(msg)
                .setPositiveButton(R.string.btn_close, null)
                .show();
    }

    private void showErrorLogDialog() {
        String logs = ErrorLogStore.readAllFormatted(this);
        if (logs.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.error_log_title)
                    .setMessage(R.string.error_log_empty)
                    .setPositiveButton(R.string.btn_close, null)
                    .show();
            return;
        }

        ScrollView sv = new ScrollView(this);
        int p = ThemeHelper.dp(this, 14);
        sv.setPadding(p, p, p, p);

        TextView tv = UiKit.makeText(this, logs, 11.5f, false);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        sv.addView(tv);

        final String reportText = logs;
        new AlertDialog.Builder(this)
                .setTitle(R.string.error_log_title)
                .setView(sv)
                .setPositiveButton(R.string.btn_send_email, (d, w) -> {
                    Intent mail = ErrorLogStore.buildEmailIntent(MainActivity.this, reportText);
                    try {
                        startActivity(Intent.createChooser(mail, getString(R.string.btn_send_email)));
                    } catch (Exception e) {
                        setStatus(getString(R.string.status_email_unavailable));
                    }
                })
                .setNeutralButton(R.string.btn_copy, (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("Vezir Error Log", reportText));
                        setStatus(getString(R.string.status_copied));
                    }
                })
                .setNegativeButton(R.string.btn_clear_logs, (d, w) -> {
                    ErrorLogStore.clear(MainActivity.this);
                    setStatus(getString(R.string.status_logs_cleared));
                })
                .show();
    }

    private void showThemeDialog() {
        final String[] items = new String[]{
                getString(R.string.theme_system),
                getString(R.string.theme_dark),
                getString(R.string.theme_light)
        };
        int cur = AppPrefs.getThemeMode(this);
        new AlertDialog.Builder(this)
                .setTitle(R.string.theme_label)
                .setSingleChoiceItems(items, cur, (dialog, which) -> {
                    AppPrefs.setThemeMode(MainActivity.this, which);
                    dialog.dismiss();
                    recreate();
                })
                .show();
    }

    private void openDocumentPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/pdf", "image/*", "image/tiff"});
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, REQ_OPEN_FILES);
    }

    private void openCamera() {
        Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        if (intent.resolveActivity(getPackageManager()) == null) {
            setStatus(getString(R.string.status_camera_unavailable));
            return;
        }
        File dir = new File(getCacheDir(), "camera");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        pendingCameraFile = new File(dir, "scan_" + System.currentTimeMillis() + ".jpg");
        Uri photoUri = TempImageProvider.getUriForFile(pendingCameraFile);
        intent.putExtra(MediaStore.EXTRA_OUTPUT, photoUri);
        intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivityForResult(intent, REQ_CAMERA);
    }

    private void launchSaveFile(int reqCode, String mime, String suggestedName) {
        if (isExporting) {
            return;
        }
        if (StudioSession.get().getFiles().isEmpty()) {
            setStatus(getString(R.string.status_no_files));
            return;
        }
        if (StudioSession.get().hasAnalyzingFiles()) {
            setStatus(getString(R.string.status_analyzing));
            return;
        }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(mime);
        intent.putExtra(Intent.EXTRA_TITLE, suggestedName);
        startActivityForResult(intent, reqCode);
    }

    private void launchSaveFolder(ExportFormat fmt) {
        if (isExporting) {
            return;
        }
        if (StudioSession.get().getFiles().isEmpty()) {
            setStatus(getString(R.string.status_no_files));
            return;
        }
        if (StudioSession.get().hasAnalyzingFiles()) {
            setStatus(getString(R.string.status_analyzing));
            return;
        }
        pendingFolderFormat = fmt;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        startActivityForResult(intent, REQ_SAVE_FOLDER);
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_SEND.equals(action)) {
            Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri != null) addUri(uri);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            ArrayList<Uri> uris = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (uris != null) {
                for (Uri u : uris) addUri(u);
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK) return;

        if (requestCode == REQ_OPEN_FILES && data != null) {
            ClipData clip = data.getClipData();
            if (clip != null) {
                for (int i = 0; i < clip.getItemCount(); i++) {
                    Uri u = clip.getItemAt(i).getUri();
                    tryPersistPermission(u);
                    addUri(u);
                }
            } else if (data.getData() != null) {
                Uri u = data.getData();
                tryPersistPermission(u);
                addUri(u);
            }
        } else if (requestCode == REQ_CAMERA && pendingCameraFile != null && pendingCameraFile.exists()) {
            Uri uri = Uri.fromFile(pendingCameraFile);
            final SourceFile sf = StudioSession.get().addFile(uri.toString(), pendingCameraFile.getName(),
                    pendingCameraFile.length(), false, false);
            probeImageSourceSize(sf, uri);
            StudioSession.get().ensurePagesBuilt();
            refreshAllSummaries();
        } else if (requestCode == REQ_SAVE_PDF && data != null && data.getData() != null) {
            runExport(ExportFormat.PDF_SINGLE, data.getData(), false);
        } else if (requestCode == REQ_SAVE_TIFF && data != null && data.getData() != null) {
            runExport(ExportFormat.TIFF_MULTIPAGE_G4, data.getData(), false);
        } else if (requestCode == REQ_SAVE_TXT && data != null && data.getData() != null) {
            runExport(ExportFormat.TXT_SINGLE, data.getData(), false);
        } else if (requestCode == REQ_SAVE_FOLDER && data != null && data.getData() != null && pendingFolderFormat != null) {
            runExport(pendingFolderFormat, data.getData(), true);
        }
    }

    private void tryPersistPermission(Uri uri) {
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
        }
    }

    private void probeImageSourceSize(SourceFile sf, Uri uri) {
        sf.pageSizesPt.clear();
        sf.pageTextKinds.clear();
        int[] dims = BitmapFilterUtils.probeImageDimensions(this, uri);
        boolean landscape = dims[0] > dims[1];
        float[] a4 = PageSizeSpec.ofPreset(PaperSize.A4).resolveForOrientation(landscape);
        sf.pageSizesPt.add(a4);
        sf.pageTextKinds.add(TextLayerKind.NONE);
        sf.pageCount = 1;
        sf.status = SourceFile.Status.READY;
    }

    private void addUri(Uri uri) {
        String name = queryDisplayName(uri);
        long size = querySize(uri);
        String lower = name.toLowerCase();
        String mime = getContentResolver().getType(uri);
        boolean isPdf = lower.endsWith(".pdf") || "application/pdf".equalsIgnoreCase(mime);
        boolean isTiff = lower.endsWith(".tif") || lower.endsWith(".tiff") || "image/tiff".equalsIgnoreCase(mime);

        final SourceFile sf = StudioSession.get().addFile(uri.toString(), name, size, isPdf, isTiff);
        sf.status = SourceFile.Status.ANALYZING;
        refreshAllSummaries();
        setStatus(getString(R.string.status_analyzing));

        executor.execute(() -> {
            try {
                StudioSession.copySourceToLocalCache(MainActivity.this, sf);
                Uri localUri = Uri.parse(sf.uriString);
                if (isPdf) {
                    PdfRenderEngine.analyzePdfMetadata(MainActivity.this, sf);
                } else if (isTiff) {
                    List<TiffReader.TiffPageInfo> infos = TiffReader.readPageInfos(MainActivity.this, localUri);
                    sf.pageSizesPt.clear();
                    sf.pageTextKinds.clear();
                    if (!infos.isEmpty()) {
                        for (TiffReader.TiffPageInfo info : infos) {
                            sf.pageSizesPt.add(new float[]{info.widthPt(), info.heightPt()});
                            sf.pageTextKinds.add(TextLayerKind.NONE);
                        }
                        sf.pageCount = infos.size();
                    } else {
                        try {
                            sf.pageCount = Math.max(1, TiffReader.getPageCount(MainActivity.this, localUri));
                        } catch (Exception e) {
                            sf.pageCount = 1;
                        }
                        for (int k = 0; k < sf.pageCount; k++) {
                            sf.pageSizesPt.add(new float[]{PaperSize.A4.widthPt(), PaperSize.A4.heightPt()});
                            sf.pageTextKinds.add(TextLayerKind.NONE);
                        }
                    }
                    sf.status = SourceFile.Status.READY;
                } else {
                    probeImageSourceSize(sf, localUri);
                }
            } catch (Exception e) {
                sf.status = SourceFile.Status.ERROR;
                sf.errorMessage = ErrorLogStore.formatShortError(e);
                ErrorLogStore.record(MainActivity.this, "IMPORT_FILE [" + (isPdf ? "PDF" : (isTiff ? "TIFF" : "IMG")) + "]", e);
            }
            mainHandler.post(() -> {
                if (sf.status == SourceFile.Status.READY) {
                    StudioSession.get().ensurePagesBuilt();
                }
                refreshAllSummaries();
                if (sf.status == SourceFile.Status.ERROR) {
                    setStatus(getString(R.string.status_error, sf.errorMessage));
                } else if (StudioSession.get().hasAnalyzingFiles()) {
                    setStatus(getString(R.string.status_analyzing));
                } else {
                    setStatus(getString(R.string.status_ready));
                }
            });
        });
    }

    private void runExport(final ExportFormat format, final Uri targetUri, final boolean isFolder) {
        if (isExporting) {
            return;
        }
        if (StudioSession.get().hasAnalyzingFiles()) {
            setStatus(getString(R.string.status_analyzing));
            return;
        }
        StudioSession.get().ensurePagesBuilt();
        final List<PageItem> pages = StudioSession.get().getPages();
        if (pages.isEmpty()) {
            setStatus(getString(R.string.status_no_files));
            return;
        }
        final ExportOrchestrator.ExportOptions opts = new ExportOrchestrator.ExportOptions(
                getSelectedOverrideMode(),
                getSelectedOverrideSize(),
                getSelectedOverrideOcr(),
                skipDigitalCheck == null || skipDigitalCheck.isChecked(),
                getSelectedOcrLang()
        );

        boolean needsOcrLang = false;
        boolean supportsText = (format == ExportFormat.PDF_SINGLE
                || format == ExportFormat.PDF_PER_FILE
                || format == ExportFormat.PDF_PER_PAGE
                || format == ExportFormat.TXT_SINGLE
                || format == ExportFormat.TXT_PER_FILE
                || format == ExportFormat.TXT_PER_PAGE);
        if (supportsText) {
            for (PageItem p : pages) {
                OcrAction act = ExportOrchestrator.resolveEffectiveOcr(p, opts);
                if (act == OcrAction.RE_OCR) {
                    needsOcrLang = true;
                    break;
                }
                if ((format == ExportFormat.TXT_SINGLE
                        || format == ExportFormat.TXT_PER_FILE
                        || format == ExportFormat.TXT_PER_PAGE)
                        && act == OcrAction.KEEP
                        && (p.textLayerKind == TextLayerKind.NONE || p.geometryModified)) {
                    needsOcrLang = true;
                    break;
                }
            }
        }
        if (needsOcrLang) {
            List<String> missing = TessdataManager.getMissingLanguages(this, opts.ocrLangSpec);
            if (!missing.isEmpty()) {
                final String langToDownload = missing.get(0);
                new AlertDialog.Builder(this)
                        .setTitle(R.string.ocr_download_title)
                        .setMessage(getString(R.string.ocr_download_msg, langToDownload))
                        .setNegativeButton(R.string.btn_cancel, null)
                        .setPositiveButton(R.string.btn_download, (d, w) -> {
                            setStatus(getString(R.string.status_downloading_lang, langToDownload));
                            executor.execute(() -> {
                                try {
                                    TessdataManager.downloadLanguage(MainActivity.this, langToDownload);
                                    mainHandler.post(() -> runExport(format, targetUri, isFolder));
                                } catch (Exception e) {
                                    ErrorLogStore.record(MainActivity.this, "OCR_DOWNLOAD [" + langToDownload + "]", e);
                                    mainHandler.post(() -> setStatus(getString(R.string.status_error, ErrorLogStore.formatShortError(e))));
                                }
                            });
                        })
                        .show();
                return;
            }
        }

        isExporting = true;
        executor.execute(() -> {
            try {
                ExportOrchestrator.ProgressListener listener = (cur, total, isOcr) ->
                        mainHandler.post(() -> setStatus(getString(
                                isOcr ? R.string.status_ocr_progress : R.string.status_exporting,
                                cur, total)));
                if (isFolder) {
                    ExportOrchestrator.exportToFolder(MainActivity.this, pages, format, opts, targetUri, listener);
                } else {
                    ExportOrchestrator.exportSingleTarget(MainActivity.this, pages, format, opts, targetUri, listener);
                }
                mainHandler.post(() -> setStatus(getString(R.string.status_export_done)));
            } catch (Exception e) {
                String modeTag = opts.overrideFilter != null ? opts.overrideFilter.name() : "PER_PAGE";
                ErrorLogStore.record(MainActivity.this, "EXPORT_" + format.name() + " [" + modeTag + "]", e);
                mainHandler.post(() -> setStatus(getString(R.string.status_export_error, ErrorLogStore.formatShortError(e))));
            } finally {
                mainHandler.post(() -> isExporting = false);
            }
        });
    }

    private void renderFileList() {
        if (fileListContainer == null || filesHeaderTitle == null || filesHeaderSummary == null) return;
        fileListContainer.removeAllViews();
        List<SourceFile> list = StudioSession.get().getFiles();
        filesHeaderTitle.setText(getString(R.string.stage_files_title, list.size()));

        if (list.isEmpty()) {
            filesHeaderSummary.setText(getString(R.string.summary_files_empty));
            TextView empty = UiKit.makeText(this, getString(R.string.stage_files_empty), 13f, true);
            empty.setPadding(0, ThemeHelper.dp(this, 6), 0, ThemeHelper.dp(this, 6));
            fileListContainer.addView(empty);
            return;
        }

        int totalPages = countEffectivePages();
        filesHeaderSummary.setText(getString(R.string.summary_files_count, list.size(), totalPages));

        for (int i = 0; i < list.size(); i++) {
            final int idx = i;
            final SourceFile sf = list.get(i);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            int p = ThemeHelper.dp(this, 8);
            row.setPadding(p, p, p, p);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = ThemeHelper.dp(this, 6);
            row.setLayoutParams(rLp);
            row.setBackground(UiKit.roundedBg(
                    ThemeHelper.resolveColor(this, R.attr.dsBgColor),
                    ThemeHelper.resolveColor(this, R.attr.dsCardBorderColor),
                    ThemeHelper.dp(this, 8), ThemeHelper.dp(this, 1)));

            // Dosya adi tamami gorunecek sekilde
            TextView nameTv = UiKit.makeText(this, sf.displayName + " (" + UiKit.formatSize(sf.sizeBytes) + ")", 13.5f, false);
            row.addView(nameTv);

            LinearLayout bottomRow = new LinearLayout(this);
            bottomRow.setOrientation(LinearLayout.HORIZONTAL);
            bottomRow.setGravity(Gravity.CENTER_VERTICAL);
            bottomRow.setPadding(0, ThemeHelper.dp(this, 4), 0, 0);

            String meta;
            if (sf.status == SourceFile.Status.ANALYZING) {
                meta = getString(R.string.status_analyzing);
            } else if (sf.status == SourceFile.Status.ERROR) {
                meta = getString(R.string.file_meta_error);
            } else if (sf.isPdf) {
                meta = sf.hasTextLayer()
                        ? getString(R.string.file_meta_pages_ocr, sf.pageCount, sf.textLayerPages.size())
                        : getString(R.string.file_meta_pages_no_ocr, sf.pageCount);
            } else if (sf.isTiff) {
                meta = getString(R.string.file_meta_pages_no_ocr, Math.max(1, sf.pageCount));
            } else {
                meta = getString(R.string.file_meta_image);
            }
            TextView metaTv = UiKit.makeText(this, meta, 11.5f, true);
            metaTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            bottomRow.addView(metaTv);

            Button up = UiKit.makeCompactButton(this, "▲", false);
            up.setOnClickListener(v -> {
                if (isExporting) return;
                StudioSession.get().moveFile(idx, -1);
                refreshAllSummaries();
            });
            bottomRow.addView(up);

            Button down = UiKit.makeCompactButton(this, "▼", false);
            down.setOnClickListener(v -> {
                if (isExporting) return;
                StudioSession.get().moveFile(idx, 1);
                refreshAllSummaries();
            });
            bottomRow.addView(down);

            Button del = UiKit.makeCompactButton(this, "✕", false);
            del.setTextColor(ThemeHelper.resolveColor(this, R.attr.dsDangerColor));
            del.setOnClickListener(v -> {
                if (isExporting) return;
                StudioSession.get().removeFile(sf.id);
                refreshAllSummaries();
            });
            bottomRow.addView(del);

            row.addView(bottomRow);
            fileListContainer.addView(row);
        }
    }

    private void setStatus(String msg) {
        if (statusText != null) statusText.setText(msg);
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.isEmpty()) return n;
            }
        } catch (Exception ignored) {
        }
        String last = uri.getLastPathSegment();
        return last != null ? last : "document";
    }

    private long querySize(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getLong(0);
        } catch (Exception ignored) {
        }
        return 0L;
    }
}
