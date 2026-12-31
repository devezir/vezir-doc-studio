package com.vezir.docstudio.ui.main;

import android.content.Context;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.vezir.docstudio.R;
import com.vezir.docstudio.data.StudioSession;
import com.vezir.docstudio.data.ThemeHelper;
import com.vezir.docstudio.model.PageItem;
import com.vezir.docstudio.model.SourceFile;
import com.vezir.docstudio.model.TextLayerKind;
import com.vezir.docstudio.ui.UiKit;
import java.util.List;

/**
 * Ana ekrandaki Eklenen Dosyalar akordiyon icerigini (dosya adlari, kalan
 * sayfa/OCR sayaclari ve siralama/silme butonlari) olusturur.
 */
public final class FileListRenderer {

    public interface Actions {
        boolean isExporting();
        int countEffectivePages();
        void onChanged();
    }

    private FileListRenderer() {
    }

    public static void render(Context ctx,
                              LinearLayout container,
                              TextView headerTitle,
                              TextView headerSummary,
                              Actions actions) {
        if (container == null || headerTitle == null || headerSummary == null) return;
        container.removeAllViews();
        List<SourceFile> list = StudioSession.get().getFiles();
        headerTitle.setText(ctx.getString(R.string.stage_files_title, list.size()));

        if (list.isEmpty()) {
            headerSummary.setText(ctx.getString(R.string.summary_files_empty));
            TextView empty = UiKit.makeText(ctx, ctx.getString(R.string.stage_files_empty), 13f, true);
            empty.setPadding(0, ThemeHelper.dp(ctx, 6), 0, ThemeHelper.dp(ctx, 6));
            container.addView(empty);
            return;
        }

        int totalPages = actions.countEffectivePages();
        headerSummary.setText(ctx.getString(R.string.summary_files_count, list.size(), totalPages));
        List<PageItem> allPages = StudioSession.get().getPages();

        for (int i = 0; i < list.size(); i++) {
            final int idx = i;
            final SourceFile sf = list.get(i);

            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.VERTICAL);
            int p = ThemeHelper.dp(ctx, 8);
            row.setPadding(p, p, p, p);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = ThemeHelper.dp(ctx, 6);
            row.setLayoutParams(rLp);
            row.setBackground(UiKit.roundedBg(
                    ThemeHelper.resolveColor(ctx, R.attr.dsBgColor),
                    ThemeHelper.resolveColor(ctx, R.attr.dsCardBorderColor),
                    ThemeHelper.dp(ctx, 8), ThemeHelper.dp(ctx, 1)));

            String lockPrefix = ((sf.pdfPassword != null && !sf.pdfPassword.isEmpty()) || sf.passwordRequired)
                    ? "🔒 " : "";
            TextView nameTv = UiKit.makeText(ctx, lockPrefix + sf.displayName + " (" + UiKit.formatSize(sf.sizeBytes) + ")", 13.5f, false);
            row.addView(nameTv);

            LinearLayout bottomRow = new LinearLayout(ctx);
            bottomRow.setOrientation(LinearLayout.HORIZONTAL);
            bottomRow.setGravity(Gravity.CENTER_VERTICAL);
            bottomRow.setPadding(0, ThemeHelper.dp(ctx, 4), 0, 0);

            String meta = buildMetaLabel(ctx, sf, allPages);
            TextView metaTv = UiKit.makeText(ctx, meta, 11.5f, true);
            metaTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            bottomRow.addView(metaTv);

            Button up = UiKit.makeCompactButton(ctx, "▲", false);
            up.setOnClickListener(v -> {
                if (actions.isExporting()) return;
                StudioSession.get().moveFile(idx, -1);
                actions.onChanged();
            });
            bottomRow.addView(up);

            Button down = UiKit.makeCompactButton(ctx, "▼", false);
            down.setOnClickListener(v -> {
                if (actions.isExporting()) return;
                StudioSession.get().moveFile(idx, 1);
                actions.onChanged();
            });
            bottomRow.addView(down);

            Button del = UiKit.makeCompactButton(ctx, "✕", false);
            del.setTextColor(ThemeHelper.resolveColor(ctx, R.attr.dsDangerColor));
            del.setOnClickListener(v -> {
                if (actions.isExporting()) return;
                StudioSession.get().removeFile(sf.id);
                actions.onChanged();
            });
            bottomRow.addView(del);

            row.addView(bottomRow);
            container.addView(row);
        }
    }

    private static String buildMetaLabel(Context ctx, SourceFile sf, List<PageItem> allPages) {
        if (sf.status == SourceFile.Status.ANALYZING) {
            return ctx.getString(R.string.status_analyzing);
        }
        if (sf.status == SourceFile.Status.ERROR) {
            return ctx.getString(R.string.file_meta_error);
        }
        if (sf.isPdf || sf.isTiff) {
            int remPages = 0;
            int remTextPages = 0;
            if (!allPages.isEmpty()) {
                for (PageItem pi : allPages) {
                    if (pi.sourceFileId.equals(sf.id)) {
                        remPages++;
                        if (pi.textLayerKind != TextLayerKind.NONE) {
                            remTextPages++;
                        }
                    }
                }
            }
            int shownPages = (!allPages.isEmpty() && remPages > 0) ? remPages : Math.max(1, sf.pageCount);
            int shownText = (!allPages.isEmpty() && remPages > 0) ? remTextPages : sf.textLayerPages.size();
            if (sf.isPdf) {
                if (!sf.textAnalysisComplete) {
                    return ctx.getString(R.string.file_meta_pages_scanning, shownPages);
                }
                return shownText > 0
                        ? ctx.getString(R.string.file_meta_pages_ocr, shownPages, shownText)
                        : ctx.getString(R.string.file_meta_pages_no_ocr, shownPages);
            }
            return ctx.getString(R.string.file_meta_pages_no_ocr, shownPages);
        }
        return ctx.getString(R.string.file_meta_image);
    }
}
