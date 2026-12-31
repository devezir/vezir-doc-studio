package com.vezir.docstudio.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import com.vezir.docstudio.R;
import com.vezir.docstudio.data.AppPrefs;
import com.vezir.docstudio.data.ErrorLogStore;
import com.vezir.docstudio.data.ImportService;
import com.vezir.docstudio.data.SessionPersistence;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.data.TempImageProvider;
import com.vezir.docstudio.data.ThemeHelper;
import com.vezir.docstudio.data.export.ExportOptions;
import com.vezir.docstudio.data.export.ExportRunner;
import com.vezir.docstudio.engine.OcrPolicy;
import com.vezir.docstudio.engine.PdfRenderEngine;
import com.vezir.docstudio.engine.TessdataManager;
import com.vezir.docstudio.engine.UserPresetCodec;
import com.vezir.docstudio.model.ExportFormat;
import com.vezir.docstudio.model.OcrAction;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.PageSizeSpec;
import com.vezir.docstudio.model.PaperSize;
import com.vezir.docstudio.model.SourceFile;
import com.vezir.docstudio.model.StudioModule;
import com.vezir.docstudio.model.TextLayerKind;
import com.vezir.docstudio.model.UserPreset;
import com.vezir.docstudio.ui.main.ExportAccordionController;
import com.vezir.docstudio.ui.main.FileListRenderer;
import com.vezir.docstudio.ui.main.FilterAccordionController;
import com.vezir.docstudio.ui.main.OcrAccordionController;
import com.vezir.docstudio.ui.main.SettingsDialogs;
import com.vezir.docstudio.ui.main.SizeAccordionController;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Asama 1: Dosyalar ekrani.
 * Kompakt ust bar, Dosya Ekle/Kamera ve 5 kapali akordiyon bolumu.
 * Akordiyonlar kendi kontrolculerine, disa aktarma yasam dongusu ExportRunner'a devredilir.
 */
public class MainActivity extends Activity {

    private static final int REQ_OPEN_FILES = 101;
    private static final int REQ_CAMERA = 102;
    private static final int REQ_SAVE_PDF = 103;
    private static final int REQ_SAVE_TIFF = 104;
    private static final int REQ_SAVE_FOLDER = 105;
    private static final int REQ_SAVE_TXT = 106;

    private final ExecutorService importExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService textScanExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private TextView statusText;
    private LinearLayout exportProgressRow;
    private ProgressBar exportProgressBar;

    private TextView filesHeaderTitle;
    private TextView filesHeaderSummary;
    private LinearLayout fileListContainer;

    private Button presetsBtn;
    private LinearLayout sizeAccCard;
    private SizeAccordionController sizeController;
    private FilterAccordionController filterController;
    private OcrAccordionController ocrController;
    private ExportAccordionController exportController;

    private File pendingCameraFile;
    private ExportFormat pendingFolderFormat;

    private final ExportRunner.Listener exportListener = new ExportRunner.Listener() {
        @Override
        public void onProgress(int current, int total, boolean isOcrStage) {
            if (exportProgressRow != null) exportProgressRow.setVisibility(View.VISIBLE);
            if (exportProgressBar != null && total > 0) {
                exportProgressBar.setProgress(Math.min(100, (current * 100) / total));
            }
            if (current > 0) {
                setStatus(getString(
                        isOcrStage ? R.string.status_ocr_progress : R.string.status_exporting,
                        current, total));
            }
        }

        @Override
        public void onSuccess(Uri targetUri, ExportFormat format, boolean isFolder) {
            if (exportProgressRow != null) exportProgressRow.setVisibility(View.GONE);
            setStatus(getString(R.string.status_export_done));
            if (!isFolder && targetUri != null) {
                ExportUiHelper.showExportDoneDialog(MainActivity.this, targetUri, format, MainActivity.this::setStatus);
            }
        }

        @Override
        public void onCancelled() {
            if (exportProgressRow != null) exportProgressRow.setVisibility(View.GONE);
            setStatus(getString(R.string.status_export_cancelled));
        }

        @Override
        public void onPasswordRequired(String sourceFileId, String displayName) {
            if (exportProgressRow != null) exportProgressRow.setVisibility(View.GONE);
            ExportUiHelper.promptExportPassword(
                    MainActivity.this,
                    sourceFileId,
                    displayName,
                    () -> {
                        if (exportProgressBar != null) exportProgressBar.setProgress(0);
                        if (exportProgressRow != null) exportProgressRow.setVisibility(View.VISIBLE);
                    },
                    MainActivity.this::setStatus);
        }

        @Override
        public void onError(String shortError) {
            if (exportProgressRow != null) exportProgressRow.setVisibility(View.GONE);
            setStatus(getString(R.string.status_export_error, shortError));
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ErrorLogStore.installCrashHandler(this);
        ThemeHelper.applyTheme(this);
        super.onCreate(savedInstanceState);
        SessionPersistence.restoreIfEmpty(this);
        buildUi();
        handleIncomingIntent(getIntent());
        refreshAllSummaries();
        importExecutor.execute(() -> SessionPersistence.cleanupOrphanCache(getApplicationContext()));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    @Override
    protected void onStart() {
        super.onStart();
        ExportRunner.get().attachListener(exportListener);
        if (exportProgressRow != null) {
            exportProgressRow.setVisibility(ExportRunner.get().isExporting() ? View.VISIBLE : View.GONE);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyModuleVisibility();
    }

    @Override
    protected void onPause() {
        super.onPause();
        SessionPersistence.save(this);
    }

    @Override
    protected void onStop() {
        ExportRunner.get().detachListener(exportListener);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (pendingCameraFile != null && pendingCameraFile.exists()) {
            boolean referenced = false;
            String camPath = pendingCameraFile.getAbsolutePath();
            for (SourceFile sf : StudioSession.get().getFiles()) {
                if (sf.uriString != null && sf.uriString.contains(camPath)) {
                    referenced = true;
                    break;
                }
            }
            if (!referenced) {
                //noinspection ResultOfMethodCallIgnored
                pendingCameraFile.delete();
            }
        }
        importExecutor.shutdownNow();
        textScanExecutor.shutdownNow();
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

        presetsBtn = UiKit.makeCompactButton(this, getString(R.string.btn_presets), false);
        LinearLayout.LayoutParams prBtnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prBtnLp.setMarginEnd(ThemeHelper.dp(this, 6));
        presetsBtn.setLayoutParams(prBtnLp);
        presetsBtn.setOnClickListener(v -> showPresetsDialog());
        header.addView(presetsBtn);

        Button settingsBtn = UiKit.makeCompactButton(this, getString(R.string.btn_settings), false);
        settingsBtn.setOnClickListener(v -> SettingsDialogs.showSettings(this, this::setStatus, this::applyModuleVisibility));
        header.addView(settingsBtn);
        outer.addView(header);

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
                ThemeHelper.dp(this, 4), ThemeHelper.dp(this, 6));
        content.addView(statusText);

        // Disa aktarma ilerleme cubugu ve iptal butonu
        exportProgressRow = new LinearLayout(this);
        exportProgressRow.setOrientation(LinearLayout.HORIZONTAL);
        exportProgressRow.setGravity(Gravity.CENTER_VERTICAL);
        exportProgressRow.setVisibility(View.GONE);
        exportProgressRow.setPadding(ThemeHelper.dp(this, 4), 0,
                ThemeHelper.dp(this, 4), ThemeHelper.dp(this, 10));

        exportProgressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        exportProgressBar.setMax(100);
        exportProgressBar.setProgress(0);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        pbLp.setMarginEnd(ThemeHelper.dp(this, 8));
        exportProgressBar.setLayoutParams(pbLp);
        exportProgressRow.addView(exportProgressBar);

        Button cancelExportBtn = UiKit.makeCompactButton(this, getString(R.string.btn_cancel), false);
        cancelExportBtn.setTextColor(ThemeHelper.resolveColor(this, R.attr.dsDangerColor));
        cancelExportBtn.setOnClickListener(v -> ExportRunner.get().cancel());
        exportProgressRow.addView(cancelExportBtn);
        content.addView(exportProgressRow);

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
            if (ExportRunner.get().isExporting()) return;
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
            if (ExportRunner.get().isExporting()) return;
            StudioSession.get().clearAll();
            SessionPersistence.clear(MainActivity.this);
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
        sizeController = new SizeAccordionController(this, new SizeAccordionController.Callback() {
            @Override
            public void onChanged() {
                if (exportController != null) exportController.updateSummary();
            }

            @Override
            public void onStatus(String message) {
                setStatus(message);
            }
        });
        AccordionRefs sizeAcc = buildAccordion(getString(R.string.accordion_size_title),
                getString(R.string.size_summary_keep), sizeController.getBodyView());
        sizeController.attachSummaryView(sizeAcc.summary);
        sizeAccCard = sizeAcc.card;
        content.addView(sizeAccCard);

        // Akordiyon 3: Filtreler
        filterController = new FilterAccordionController(this);
        AccordionRefs filtersAcc = buildAccordion(getString(R.string.accordion_filters_title),
                getString(R.string.summary_keep_per_page), filterController.getBodyView());
        filterController.attachSummaryView(filtersAcc.summary);
        content.addView(filtersAcc.card);

        // Akordiyon 4: Metin Tanima (OCR)
        ocrController = new OcrAccordionController(this, () -> {
            if (exportController != null) exportController.updateSummary();
        });
        AccordionRefs ocrAcc = buildAccordion(getString(R.string.accordion_ocr_title),
                getString(R.string.ocr_summary_keep, 0), ocrController.getBodyView());
        ocrController.attachSummaryView(ocrAcc.summary);
        content.addView(ocrAcc.card);

        // Akordiyon 5: Cikti
        exportController = new ExportAccordionController(this, new ExportAccordionController.Callback() {
            @Override
            public int countEffectivePages() {
                return MainActivity.this.countEffectivePages();
            }

            @Override
            public boolean hasAnyPendingOcr() {
                return ocrController != null && ocrController.hasAnyPendingOcr();
            }

            @Override
            public void onExportRequested() {
                triggerSelectedExport();
            }
        });
        AccordionRefs exportAcc = buildAccordion(getString(R.string.accordion_export_title), "", exportController.getBodyView());
        exportController.attachSummaryView(exportAcc.summary);
        content.addView(exportAcc.card);

        scroll.addView(content);
        outer.addView(scroll);
        setContentView(outer);
        UiKit.applySystemBarInsets(outer);
        applyModuleVisibility();
    }

    private void applyModuleVisibility() {
        if (presetsBtn != null) {
            presetsBtn.setVisibility(AppPrefs.isModuleEnabled(this, StudioModule.QUICK_PRESETS)
                    ? View.VISIBLE : View.GONE);
        }
        if (sizeAccCard != null) {
            sizeAccCard.setVisibility(AppPrefs.isModuleEnabled(this, StudioModule.PAGE_RESIZE)
                    ? View.VISIBLE : View.GONE);
        }
        refreshAllSummaries();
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

    private void showPresetsDialog() {
        if (ExportRunner.get().isExporting()) return;
        final List<UserPreset> saved = UserPresetCodec.decode(AppPrefs.getUserPresetsRaw(this));
        List<String> labels = new ArrayList<>();
        labels.add(getString(R.string.preset_official_fax));
        labels.add(getString(R.string.preset_vector_merge));
        labels.add(getString(R.string.preset_batch_tiff));
        for (UserPreset up : saved) {
            labels.add("★ " + up.name);
        }
        final int saveIdx = labels.size();
        labels.add(getString(R.string.preset_save_current));
        final int manageIdx = saved.isEmpty() ? -1 : labels.size();
        if (!saved.isEmpty()) {
            labels.add(getString(R.string.preset_manage_saved));
        }
        final String[] items = labels.toArray(new String[0]);

        new AlertDialog.Builder(this)
                .setTitle(R.string.preset_title)
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        AppPrefs.setModuleEnabled(this, StudioModule.PAGE_RESIZE, true);
                        sizeController.applyPreset(PaperSize.A4);
                        filterController.checkMode(FilterAccordionController.MODE_ID_FAX);
                        ocrController.checkOcrAction(OcrAccordionController.OCR_ID_RE_ALL);
                        exportController.applyPreset(
                                ExportAccordionController.SCOPE_SINGLE,
                                ExportAccordionController.FMT_PDF, 300);
                        applyModuleVisibility();
                        setStatus(items[which]);
                    } else if (which == 1) {
                        sizeController.setKeepOriginal();
                        filterController.checkMode(FilterAccordionController.MODE_ID_ORIGINAL);
                        ocrController.checkOcrAction(OcrAccordionController.OCR_ID_KEEP);
                        exportController.applyPreset(
                                ExportAccordionController.SCOPE_SINGLE,
                                ExportAccordionController.FMT_PDF, 300);
                        applyModuleVisibility();
                        setStatus(items[which]);
                    } else if (which == 2) {
                        AppPrefs.setModuleEnabled(this, StudioModule.PAGE_RESIZE, true);
                        sizeController.applyPreset(PaperSize.A4);
                        filterController.checkMode(FilterAccordionController.MODE_ID_FAX);
                        ocrController.checkOcrAction(OcrAccordionController.OCR_ID_KEEP);
                        exportController.applyPreset(
                                ExportAccordionController.SCOPE_PER_FILE,
                                ExportAccordionController.FMT_TIFF, 300);
                        applyModuleVisibility();
                        setStatus(items[which]);
                    } else if (which == saveIdx) {
                        showSavePresetDialog(saved);
                    } else if (which == manageIdx) {
                        showManagePresetsDialog(saved);
                    } else {
                        UserPreset up = saved.get(which - 3);
                        applyUserPreset(up);
                    }
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    private void applyUserPreset(UserPreset up) {
        if (up.paperPresetName != null) {
            try {
                PaperSize ps = PaperSize.valueOf(up.paperPresetName);
                AppPrefs.setModuleEnabled(this, StudioModule.PAGE_RESIZE, true);
                sizeController.applyPreset(ps);
            } catch (IllegalArgumentException ignored) {
                sizeController.setKeepOriginal();
            }
        } else {
            sizeController.setKeepOriginal();
        }
        if (up.dpi != 300 || up.jpegQuality != 90) {
            AppPrefs.setModuleEnabled(this, StudioModule.DPI_CONTROL, true);
        }
        if (up.nupMode == 2 || up.nupMode == 4) {
            AppPrefs.setModuleEnabled(this, StudioModule.NUP_LAYOUT, true);
        }
        filterController.checkMode(up.filterId);
        ocrController.checkOcrAction(up.ocrId);
        exportController.applyPreset(up.scopeId, up.formatId, up.dpi, up.jpegQuality, up.nupMode);
        applyModuleVisibility();
        setStatus(up.name);
    }

    private void showSavePresetDialog(final List<UserPreset> existing) {
        final EditText input = new EditText(this);
        input.setHint(R.string.preset_save_hint);
        input.setSingleLine(true);
        int pad = ThemeHelper.dp(this, 16);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle(R.string.preset_save_current)
                .setView(box)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.btn_save, (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) return;
                    PageSizeSpec spec = sizeController.getSelectedOverrideSize();
                    String paperName = (spec != null && spec.preset != PaperSize.CUSTOM)
                            ? spec.preset.name() : null;
                    UserPreset up = new UserPreset(
                            name,
                            paperName,
                            filterController.getCheckedModeId(),
                            ocrController.getCheckedOcrId(),
                            exportController.getSelectedScopeId(),
                            exportController.getSelectedFormatId(),
                            exportController.getSelectedDpi(),
                            exportController.getSelectedQuality(),
                            exportController.getSelectedNup());
                    existing.add(up);
                    AppPrefs.setUserPresetsRaw(this, UserPresetCodec.encode(existing));
                    setStatus(getString(R.string.preset_saved_status, name));
                })
                .show();
    }

    private void showManagePresetsDialog(final List<UserPreset> saved) {
        String[] names = new String[saved.size()];
        for (int i = 0; i < saved.size(); i++) {
            names[i] = "✕ " + saved.get(i).name;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.preset_manage_saved)
                .setItems(names, (d, which) -> {
                    String removed = saved.remove(which).name;
                    AppPrefs.setUserPresetsRaw(this, UserPresetCodec.encode(saved));
                    setStatus(getString(R.string.preset_deleted_status, removed));
                })
                .setNegativeButton(R.string.btn_close, null)
                .show();
    }

    private void refreshAllSummaries() {
        renderFileList();
        if (sizeController != null) sizeController.updateSummary();
        if (filterController != null) filterController.updateSummary();
        if (ocrController != null) ocrController.updateSummary();
        if (exportController != null) exportController.updateSummary();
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

    private void triggerSelectedExport() {
        ExportFormat fmt = exportController.getSelectedExportFormat();
        if (fmt == ExportFormat.PDF_SINGLE) {
            launchSaveFile(REQ_SAVE_PDF, "application/pdf", "vezir_evrak.pdf");
        } else if (fmt == ExportFormat.TIFF_MULTIPAGE_G4) {
            launchSaveFile(REQ_SAVE_TIFF, "image/tiff", "vezir_evrak_g4.tif");
        } else if (fmt == ExportFormat.TXT_SINGLE) {
            launchSaveFile(REQ_SAVE_TXT, "text/plain", "vezir_evrak.txt");
        } else {
            launchSaveFolder(fmt);
        }
    }

    private void openDocumentPicker() {
        if (ExportRunner.get().isExporting()) return;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/pdf", "image/*", "image/tiff"});
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, REQ_OPEN_FILES);
    }

    private void openCamera() {
        if (ExportRunner.get().isExporting()) return;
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

    private boolean canStartExport() {
        if (ExportRunner.get().isExporting()) return false;
        if (StudioSession.get().getFiles().isEmpty()) {
            setStatus(getString(R.string.status_no_files));
            return false;
        }
        if (StudioSession.get().hasAnalyzingFiles()) {
            setStatus(getString(R.string.status_analyzing));
            return false;
        }
        return true;
    }

    private void launchSaveFile(int reqCode, String mime, String suggestedName) {
        if (!canStartExport()) return;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(mime);
        intent.putExtra(Intent.EXTRA_TITLE, suggestedName);
        startActivityForResult(intent, reqCode);
    }

    private void launchSaveFolder(ExportFormat fmt) {
        if (!canStartExport()) return;
        pendingFolderFormat = fmt;
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_SAVE_FOLDER);
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null || ExportRunner.get().isExporting()) return;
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
                    ImportService.tryPersistPermission(this, u);
                    addUri(u);
                }
            } else if (data.getData() != null) {
                Uri u = data.getData();
                ImportService.tryPersistPermission(this, u);
                addUri(u);
            }
        } else if (requestCode == REQ_CAMERA && pendingCameraFile != null && pendingCameraFile.exists()) {
            Uri uri = Uri.fromFile(pendingCameraFile);
            final SourceFile sf = StudioSession.get().addFile(uri.toString(), pendingCameraFile.getName(),
                    pendingCameraFile.length(), false, false);
            ImportService.probeImageSourceSize(this, sf, uri);
            StudioSession.get().ensurePagesBuilt();
            refreshAllSummaries();
            new AlertDialog.Builder(this)
                    .setTitle(R.string.camera_batch_title)
                    .setMessage(getString(R.string.camera_batch_msg, countEffectivePages()))
                    .setPositiveButton(R.string.btn_camera_next, (d, w) -> openCamera())
                    .setNegativeButton(R.string.btn_done, null)
                    .show();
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

    private void addUri(Uri uri) {
        String name = ImportService.queryDisplayName(this, uri);
        long size = ImportService.querySize(this, uri);
        String lower = name.toLowerCase();
        String mime = getContentResolver().getType(uri);
        boolean isPdf = lower.endsWith(".pdf") || "application/pdf".equalsIgnoreCase(mime);
        boolean isTiff = lower.endsWith(".tif") || lower.endsWith(".tiff") || "image/tiff".equalsIgnoreCase(mime);

        final SourceFile sf = StudioSession.get().addFile(uri.toString(), name, size, isPdf, isTiff);
        sf.status = SourceFile.Status.ANALYZING;
        refreshAllSummaries();
        setStatus(getString(R.string.status_analyzing));
        runImportAnalysis(sf, isPdf, isTiff);
    }

    private void runImportAnalysis(final SourceFile sf, final boolean isPdf, final boolean isTiff) {
        importExecutor.execute(() -> {
            try {
                ImportService.analyzeImportedFile(MainActivity.this, sf, isPdf, isTiff);
            } catch (Exception e) {
                sf.status = SourceFile.Status.ERROR;
                sf.errorMessage = ErrorLogStore.formatShortError(e);
                ErrorLogStore.record(MainActivity.this, "IMPORT_FILE [" + (isPdf ? "PDF" : (isTiff ? "TIFF" : "IMG")) + "]", e);
            }
            mainHandler.post(() -> {
                if (sf.status == SourceFile.Status.READY) {
                    StudioSession.get().ensurePagesBuilt();
                    if (isPdf && !sf.textAnalysisComplete) {
                        scheduleBackgroundTextScan(sf);
                    }
                }
                refreshAllSummaries();
                if (sf.passwordRequired) {
                    promptPdfPassword(sf);
                } else if (sf.status == SourceFile.Status.ERROR) {
                    setStatus(getString(R.string.status_error, sf.errorMessage));
                } else if (StudioSession.get().hasAnalyzingFiles()) {
                    setStatus(getString(R.string.status_analyzing));
                } else {
                    setStatus(getString(R.string.status_ready));
                }
            });
        });
    }

    private void scheduleBackgroundTextScan(final SourceFile sf) {
        textScanExecutor.execute(() -> {
            PdfRenderEngine.analyzeRemainingTextLayers(getApplicationContext(), sf);
            if (sf.textAnalysisComplete) {
                StudioSession.get().syncTextLayersFromSource(sf);
                mainHandler.post(this::refreshAllSummaries);
            }
        });
    }

    private void promptPdfPassword(final SourceFile sf) {
        ExportUiHelper.showPasswordDialog(this, sf.displayName, sf.displayName, pwd -> {
            sf.pdfPassword = pwd;
            sf.passwordRequired = false;
            sf.status = SourceFile.Status.ANALYZING;
            refreshAllSummaries();
            setStatus(getString(R.string.status_analyzing));
            runImportAnalysis(sf, true, false);
        });
    }

    private void runExport(final ExportFormat format, final Uri targetUri, final boolean isFolder) {
        if (!canStartExport()) return;
        StudioSession.get().ensurePagesBuilt();
        final List<PageItem> pages = StudioSession.get().getPages();
        if (pages.isEmpty()) {
            setStatus(getString(R.string.status_no_files));
            return;
        }
        final ExportOptions opts = exportController.buildExportOptions(
                format,
                filterController.getSelectedOverrideMode(),
                sizeController.getSelectedOverrideSize(),
                ocrController.getSelectedOverrideOcr(),
                ocrController.isSkipDigitalChecked(),
                ocrController.getSelectedOcrLang(),
                new AtomicBoolean(false));

        boolean needsOcrLang = false;
        boolean supportsText = (format == ExportFormat.PDF_SINGLE
                || format == ExportFormat.PDF_PER_FILE
                || format == ExportFormat.PDF_PER_PAGE
                || format == ExportFormat.TXT_SINGLE
                || format == ExportFormat.TXT_PER_FILE
                || format == ExportFormat.TXT_PER_PAGE);
        if (supportsText) {
            for (PageItem p : pages) {
                OcrAction act = OcrPolicy.resolveEffectiveOcr(
                        p.textLayerKind, p.ocrAction, opts.overrideOcr,
                        opts.skipDigitalTextOnOcr, p.geometryModified);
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
                            importExecutor.execute(() -> {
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

        ExportUiHelper.checkStorageBeforeExport(
                this, pages.size(), format, opts.targetDpi, opts.jpegQuality, () -> {
                    ExportUiHelper.requestNotificationsIfNeeded(this);
                    if (exportProgressBar != null) exportProgressBar.setProgress(0);
                    if (exportProgressRow != null) exportProgressRow.setVisibility(View.VISIBLE);
                    ExportRunner.get().startExport(this, pages, format, opts, targetUri, isFolder);
                });
    }

    private void renderFileList() {
        FileListRenderer.render(this, fileListContainer, filesHeaderTitle, filesHeaderSummary,
                new FileListRenderer.Actions() {
                    @Override
                    public boolean isExporting() {
                        return ExportRunner.get().isExporting();
                    }

                    @Override
                    public int countEffectivePages() {
                        return MainActivity.this.countEffectivePages();
                    }

                    @Override
                    public void onChanged() {
                        refreshAllSummaries();
                    }
                });
    }

    private void setStatus(String msg) {
        if (statusText != null) statusText.setText(msg);
    }
}
