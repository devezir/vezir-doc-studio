package com.vezir.docstudio.data.export;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import com.vezir.docstudio.data.ErrorLogStore;
import com.vezir.docstudio.data.ExportOrchestrator;
import com.vezir.docstudio.model.ExportFormat;
import com.vezir.docstudio.model.PageItem;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Activity yasam dongusunden bagimsiz tekil disa aktarma calistiricisi.
 * Ekran dondurme veya arka planda bitme durumunda PendingOutcome tamponu sayesinde
 * sonuc kaybolmaz; sifre gerektiginde parola istemi ve yeniden deneme desteklenir.
 */
public final class ExportRunner {

    public interface Listener {
        void onProgress(int current, int total, boolean isOcrStage);
        void onSuccess(Uri targetUri, ExportFormat format, boolean isFolder);
        void onCancelled();
        void onPasswordRequired(String sourceFileId, String displayName);
        void onError(String shortError);
    }

    private enum OutcomeKind {
        SUCCESS,
        CANCELLED,
        PASSWORD_REQUIRED,
        ERROR
    }

    private static final class PendingOutcome {
        final OutcomeKind kind;
        final Uri targetUri;
        final ExportFormat format;
        final boolean isFolder;
        final String sourceFileId;
        final String displayName;
        final String shortError;

        PendingOutcome(OutcomeKind kind, Uri targetUri, ExportFormat format, boolean isFolder,
                       String sourceFileId, String displayName, String shortError) {
            this.kind = kind;
            this.targetUri = targetUri;
            this.format = format;
            this.isFolder = isFolder;
            this.sourceFileId = sourceFileId;
            this.displayName = displayName;
            this.shortError = shortError;
        }
    }

    private static final class LastRequest {
        final List<PageItem> pages;
        final ExportFormat format;
        final ExportOptions opts;
        final Uri targetUri;
        final boolean isFolder;

        LastRequest(List<PageItem> pages, ExportFormat format, ExportOptions opts,
                    Uri targetUri, boolean isFolder) {
            this.pages = new ArrayList<>(pages);
            this.format = format;
            this.opts = opts;
            this.targetUri = targetUri;
            this.isFolder = isFolder;
        }
    }

    private static final ExportRunner INSTANCE = new ExportRunner();

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private volatile boolean exporting = false;
    private volatile AtomicBoolean cancelToken = new AtomicBoolean(false);
    private volatile int progressCur = 0;
    private volatile int progressTotal = 0;
    private volatile boolean progressIsOcr = false;
    private volatile Listener listener;
    private volatile PendingOutcome pendingOutcome;
    private volatile LastRequest lastRequest;

    private ExportRunner() {
    }

    public static ExportRunner get() {
        return INSTANCE;
    }

    public boolean isExporting() {
        return exporting;
    }

    public void cancel() {
        AtomicBoolean token = cancelToken;
        if (token != null) {
            token.set(true);
        }
    }

    public void attachListener(Listener l) {
        this.listener = l;
        if (l == null) return;
        if (!exporting && pendingOutcome != null) {
            final PendingOutcome outcome = pendingOutcome;
            pendingOutcome = null;
            mainHandler.post(() -> {
                if (listener == l) {
                    dispatchOutcome(l, outcome);
                }
            });
            return;
        }
        if (exporting && progressTotal > 0) {
            final int c = progressCur;
            final int t = progressTotal;
            final boolean o = progressIsOcr;
            mainHandler.post(() -> {
                if (listener == l && exporting) {
                    l.onProgress(c, t, o);
                }
            });
        }
    }

    public void detachListener(Listener l) {
        if (this.listener == l) {
            this.listener = null;
        }
    }

    public boolean retryLastExport(Context ctx) {
        LastRequest req = lastRequest;
        if (req == null || exporting) {
            return false;
        }
        ExportOptions freshOpts = new ExportOptions(
                req.opts.overrideFilter,
                req.opts.overrideSize,
                req.opts.overrideOcr,
                req.opts.skipDigitalTextOnOcr,
                req.opts.ocrLangSpec,
                req.opts.pdfPassword,
                new AtomicBoolean(false),
                req.opts.targetDpi,
                req.opts.watermarkText,
                req.opts.addPageNumbers,
                req.opts.fileNamePrefix,
                req.opts.addDatePrefix,
                req.opts.stripMetadata,
                req.opts.pageResizeEnabled,
                req.opts.nupMode
        );
        return startExport(ctx, req.pages, req.format, freshOpts, req.targetUri, req.isFolder);
    }

    public boolean startExport(Context ctx, List<PageItem> pages,
                               ExportFormat format, ExportOptions opts,
                               Uri targetUri, boolean isFolder) {
        if (exporting) {
            return false;
        }
        final Context appCtx = ctx.getApplicationContext();
        final AtomicBoolean token = opts.cancelled;
        this.cancelToken = token;
        this.exporting = true;
        this.pendingOutcome = null;
        this.lastRequest = new LastRequest(pages, format, opts, targetUri, isFolder);
        this.progressCur = 0;
        this.progressTotal = Math.max(1, pages.size());
        this.progressIsOcr = false;

        ExportService.start(appCtx, progressTotal);

        final Listener startListener = this.listener;
        if (startListener != null) {
            mainHandler.post(() -> {
                if (listener != null && exporting) {
                    listener.onProgress(0, progressTotal, false);
                }
            });
        }

        executor.execute(() -> {
            try {
                ProgressListener pl = (cur, total, isOcr) -> {
                    progressCur = cur;
                    progressTotal = total;
                    progressIsOcr = isOcr;
                    ExportService.updateProgress(appCtx, cur, total, isOcr);
                    mainHandler.post(() -> {
                        Listener active = listener;
                        if (active != null) {
                            active.onProgress(cur, total, isOcr);
                        }
                    });
                };
                if (isFolder) {
                    ExportOrchestrator.exportToFolder(appCtx, pages, format, opts, targetUri, pl);
                } else {
                    ExportOrchestrator.exportSingleTarget(appCtx, pages, format, opts, targetUri, pl);
                }
                completeWithOutcome(appCtx, true, new PendingOutcome(
                        OutcomeKind.SUCCESS, targetUri, format, isFolder, null, null, null));
            } catch (ExportCancelledException cancelled) {
                if (!isFolder) {
                    try {
                        DocumentsContract.deleteDocument(appCtx.getContentResolver(), targetUri);
                    } catch (Exception ignored) {
                    }
                }
                completeWithOutcome(appCtx, true, new PendingOutcome(
                        OutcomeKind.CANCELLED, null, format, isFolder, null, null, null));
            } catch (SourcePasswordRequiredException pwdEx) {
                completeWithOutcome(appCtx, false, new PendingOutcome(
                        OutcomeKind.PASSWORD_REQUIRED, null, format, isFolder,
                        pwdEx.sourceFileId, pwdEx.displayName, null));
            } catch (Exception e) {
                String modeTag = opts.overrideFilter != null ? opts.overrideFilter.name() : "PER_PAGE";
                ErrorLogStore.record(appCtx, "EXPORT_" + format.name() + " [" + modeTag + "]", e);
                final String shortErr = ErrorLogStore.formatShortError(e);
                completeWithOutcome(appCtx, true, new PendingOutcome(
                        OutcomeKind.ERROR, null, format, isFolder, null, null, shortErr));
            }
        });
        return true;
    }

    private void completeWithOutcome(Context appCtx, boolean clearRequest, PendingOutcome outcome) {
        ExportService.stop(appCtx);
        mainHandler.post(() -> {
            exporting = false;
            if (clearRequest) {
                lastRequest = null;
            }
            Listener active = listener;
            if (active != null) {
                pendingOutcome = null;
                dispatchOutcome(active, outcome);
            } else {
                pendingOutcome = outcome;
            }
        });
    }

    private static void dispatchOutcome(Listener l, PendingOutcome outcome) {
        switch (outcome.kind) {
            case SUCCESS:
                l.onSuccess(outcome.targetUri, outcome.format, outcome.isFolder);
                break;
            case CANCELLED:
                l.onCancelled();
                break;
            case PASSWORD_REQUIRED:
                l.onPasswordRequired(outcome.sourceFileId, outcome.displayName);
                break;
            case ERROR:
                l.onError(outcome.shortError);
                break;
        }
    }
}
