package android.print;

import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;

/** Lives in android.print because LayoutResultCallback / WriteResultCallback have package-private constructors: lets the app write the report PDF to a file with no print dialog. */
public final class PdfOut {
    public interface Done { void end(boolean ok); }
    public static void write(PrintDocumentAdapter a, PrintAttributes at, ParcelFileDescriptor fd, Done d) {
        a.onLayout(null, at, new CancellationSignal(), new PrintDocumentAdapter.LayoutResultCallback() {
            @Override public void onLayoutFinished(PrintDocumentInfo info, boolean changed) {
                a.onWrite(new PageRange[]{PageRange.ALL_PAGES}, fd, new CancellationSignal(), new PrintDocumentAdapter.WriteResultCallback() {
                    @Override public void onWriteFinished(PageRange[] pages) { d.end(true); }
                    @Override public void onWriteFailed(CharSequence e) { d.end(false); }
                });
            }
            @Override public void onLayoutFailed(CharSequence e) { d.end(false); }
        }, null);
    }
}
