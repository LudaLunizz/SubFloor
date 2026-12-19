package tech.subfloor;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.print.PrintAttributes;
import android.print.PdfOut;
import android.util.Base64;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.MimeTypeMap;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class Main extends Activity implements Recorder.Sink {
    static final int PHOTOS = 2;
    WebView web, printing;
    Recorder rec;
    Thread thread;
    volatile String label = ""; // "" = not listening; else the folder (under files/) the next tap's WAV goes to
    volatile boolean feeding; // emulator test: keep listening after a tap
    String photoDir;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        migrate();
        rec = new Recorder(getSystemService(AudioManager.class), this);
        WebView w = new WebView(this);
        w.getSettings().setJavaScriptEnabled(true);
        w.getSettings().setDomStorageEnabled(true); // areas live in localStorage
        w.setWebChromeClient(new WebChromeClient()); // without it confirm()/alert() are silently dropped
        w.addJavascriptInterface(new Phone(), "Phone"); // only our own bundled page is loaded
        w.loadUrl("file:///android_asset/index.html");
        FrameLayout f = new FrameLayout(this);
        f.addView(w);
        // Android 15+ draws edge-to-edge: keep the page clear of the status and nav bar
        f.setOnApplyWindowInsetsListener((v, i) -> {
            v.setPadding(0, i.getSystemWindowInsetTop(), 0, i.getSystemWindowInsetBottom());
            return i.consumeSystemWindowInsets();
        });
        setContentView(f);
        web = w;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 0);
        // test: adb shell am start ... --es feed <name> [--ez once true]  analyses the float WAVs in Android/data/tech.subfloor/files/<name>; once = stop after each tap like a real one (Start again for the next)
        String feed = getIntent().getStringExtra("feed");
        if (b != null) photoDir = b.getString("photoDir"); // Android may kill the app while the photo picker is open
        if (feed != null) { feeding = !getIntent().getBooleanExtra("once", false); new Thread(() -> feed(getExternalFilesDir(feed))).start(); }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] r) {
        boolean ok = r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED;
        js("onMic(" + ok + ")");
        if (ok && !label.isEmpty()) start();
    }

    @Override protected void onSaveInstanceState(Bundle o) { super.onSaveInstanceState(o); o.putString("photoDir", photoDir); }

    // a tap is armed per press of Start: leaving the app disarms it (the page is told)
    @Override protected void onPause() { super.onPause(); label = ""; stop(); js("onArm(false)"); }

    void start() {
        if (thread != null && thread.isAlive()) {
            if (rec.run) return;
            try { thread.join(1000); } catch (InterruptedException e) { return; } // the last tap's recorder is still closing
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { fail(); return; }
        rec.run = true;
        thread = new Thread(rec, "mic");
        thread.start();
    }

    void stop() {
        rec.run = false;
        if (thread != null) try { thread.join(1000); } catch (InterruptedException e) { /* leaving anyway */ }
        thread = null;
    }

    void js(String code) { web.post(() -> web.evaluateJavascript(code, null)); }

    @Override
    public void tap(Dsp.Tap t, float[] x) {
        String l = label;
        if (l.isEmpty()) return;
        File dir = file(l.replaceAll("[^A-Za-z0-9_/-]", "_"));
        dir.mkdirs();
        String name = System.currentTimeMillis() + (t.ok ? "" : "-rejected") + ".wav";
        try { wav(new File(dir, name), x, rec.rate); } catch (IOException e) { Log.w("subfloor", "WAV not saved: " + name, e); } // the tap still counts
        if (!feeding) { label = ""; rec.run = false; } // one tap per press of Start
        try { js("onTap(" + json(t).put("wav", l + "/" + name).put("armed", !label.isEmpty()) + ")"); } catch (JSONException e) { throw new RuntimeException(e); }
    }

    @Override public void level(double db) { js("onLevel(" + Math.round(db) + ")"); }
    @Override public void ready() { js("onReady()"); }
    /** the mic did not start: without this the page would say "wait…" forever */
    @Override public void fail() { label = ""; js("onArm(false, 'microphone not available: busy in another app or no permission')"); }

    static Object num(double v) { return Double.isNaN(v) || Double.isInfinite(v) ? JSONObject.NULL : v; }

    static JSONObject json(Dsp.Tap t) throws JSONException {
        JSONArray s = new JSONArray(), d = new JSONArray();
        for (float v : t.spec) s.put(Math.round(v * 10) / 10.0);
        for (double[] p : t.decay) d.put(new JSONArray().put(Math.round(p[0] * 1e4) / 1e4).put(Math.round(p[1] * 10) / 10.0));
        return new JSONObject().put("ok", t.ok).put("why", t.why).put("on", t.on)
            .put("fPeak", num(t.fPeak)).put("rLf", num(t.rLf)).put("centroid", num(t.centroid))
            .put("t20", num(t.t20)).put("snr", num(t.snr)).put("peak", num(t.peak)).put("spec", s).put("decay", d);
    }

    /** 32-bit float WAV. */
    static void wav(File f, float[] x, int rate) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(44 + 4 * x.length).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + 4 * x.length).put("WAVEfmt ".getBytes()).putInt(16)
            .putShort((short) 3).putShort((short) 1).putInt(rate).putInt(rate * 4).putShort((short) 4).putShort((short) 32)
            .put("data".getBytes()).putInt(4 * x.length);
        for (float v : x) b.putFloat(v);
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(b.array()); o.getFD().sync(); } // on disk now: a crash or flat battery must not leave an empty file
    }

    /** Samples of a WAV written by wav(). */
    static float[] samples(byte[] raw) {
        ByteBuffer b = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        float[] x = new float[(raw.length - 44) / 4];
        b.position(44);
        for (int i = 0; i < x.length; i++) x[i] = b.getFloat();
        return x;
    }

    static int rate(byte[] raw) { return ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).getInt(24); }

    static String sha(byte[] b) {
        try {
            StringBuilder s = new StringBuilder();
            for (byte v : MessageDigest.getInstance("SHA-256").digest(b)) s.append(String.format("%02x", v));
            return s.toString();
        } catch (NoSuchAlgorithmException e) { throw new RuntimeException(e); }
    }

    /** 0.2.0 kept taps/<area>/ and photos/<area>/; now everything of an attempt sits in files/<folder>/{taps,photos}/ with its PDF and ZIP. */
    void migrate() {
        for (String top : new String[]{"taps", "photos"}) {
            File[] ids = file(top).listFiles();
            if (ids == null) continue;
            for (File d : ids) {
                File to = new File(file(d.getName()), top);
                if (to.exists() || !(file(d.getName()).isDirectory() || file(d.getName()).mkdirs()) || !d.renameTo(to)) Log.w("subfloor", "not moved: " + d);
            }
            file(top).delete(); // only succeeds when empty
        }
    }

    /** A file under Android/data/tech.subfloor/files; the page only names its own files, but never let a path climb out. */
    File file(String rel) {
        if (rel.contains("..") || rel.startsWith("/")) throw new IllegalArgumentException(rel);
        return new File(getExternalFilesDir(null), rel);
    }

    /** Test path: analyse WAVs written by wav() as if they were taps (the emulator has no floor to tap). */
    void feed(File dir) {
        File[] fs = dir.listFiles((d, n) -> n.endsWith(".wav"));
        Log.i("subfloor", "feed " + dir + ": " + (fs == null ? "unreadable" : fs.length + " WAVs"));
        if (fs == null) return;
        java.util.Arrays.sort(fs);
        for (File f : fs) {
            try {
                byte[] raw = Files.readAllBytes(f.toPath());
                float[] x = samples(raw);
                while (label.isEmpty()) Thread.sleep(200); // wait until the page is on Calibrate or Measure
                tap(Dsp.analyze(x, rate(raw)), x);
                Thread.sleep(400);
            } catch (IOException | InterruptedException e) { Log.w("subfloor", "feed stopped", e); return; }
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == PHOTOS) {
            String dir = photoDir;
            List<Uri> uris = new ArrayList<>();
            if (res == RESULT_OK && data != null) {
                if (data.getClipData() != null)
                    for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
                else if (data.getData() != null) uris.add(data.getData());
            }
            new Thread(() -> {
                JSONArray got = new JSONArray();
                for (Uri u : uris) {
                    String ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(getContentResolver().getType(u));
                    String rel = dir + "/photos/" + System.currentTimeMillis() + "-" + got.length() + "." + (ext == null ? "jpg" : ext);
                    File f = file(rel);
                    f.getParentFile().mkdirs();
                    // copied byte for byte: the original keeps its EXIF date (when the photo was taken)
                    try (InputStream in = getContentResolver().openInputStream(u); OutputStream o = new FileOutputStream(f)) {
                        byte[] buf = new byte[65536];
                        for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
                        got.put(rel);
                    } catch (IOException | NullPointerException e) { Log.w("subfloor", "photo not copied: " + u, e); }
                }
                js("onPhotos(\"" + dir + "\", " + got + ")");
            }).start();
            return;
        }
    }

    static boolean dirOk(String d) { return d.matches("[a-z0-9-]+"); }

    /** report.html + results.csv + project.json + every recording and photo of one area + SHA256SUMS.txt */
    void zip(OutputStream os, String html, String csv, String json, String dir) throws IOException {
        StringBuilder sums = new StringBuilder();
        ZipOutputStream z = new ZipOutputStream(os); // not closed here: the caller syncs the file, then closes it
        put(z, sums, "report.html", html.getBytes(StandardCharsets.UTF_8));
        put(z, sums, "results.csv", csv.getBytes(StandardCharsets.UTF_8));
        put(z, sums, "project.json", json.getBytes(StandardCharsets.UTF_8));
        File root = getExternalFilesDir(null);
        for (String top : new String[]{"/taps", "/photos"}) {
            File d = file(dir + top);
            if (!d.isDirectory()) continue;
            List<Path> fs;
            try (Stream<Path> s = Files.walk(d.toPath())) { fs = s.filter(Files::isRegularFile).sorted().collect(Collectors.toList()); }
            for (Path p : fs) put(z, sums, root.toPath().relativize(p).toString(), Files.readAllBytes(p));
        }
        put(z, null, "SHA256SUMS.txt", sums.toString().getBytes(StandardCharsets.UTF_8));
        z.finish();
        z.flush();
    }

    static void put(ZipOutputStream z, StringBuilder sums, String name, byte[] b) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        z.write(b);
        z.closeEntry();
        if (sums != null) sums.append(sha(b)).append("  ").append(name).append('\n');
    }

    class Phone {
        @JavascriptInterface
        public String info() {
            try {
                return new JSONObject().put("rate", rec.rate).put("source", rec.source())
                    .put("model", Build.MANUFACTURER + " " + Build.MODEL).put("android", Build.VERSION.RELEASE)
                    .put("version", getPackageManager().getPackageInfo(getPackageName(), 0).versionName)
                    .put("mic", checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                    .toString();
            } catch (JSONException | PackageManager.NameNotFoundException e) { throw new RuntimeException(e); }
        }

        /** label "" stops listening. */
        @JavascriptInterface
        public void listen(String l) {
            label = l;
            runOnUiThread(() -> { if (l.isEmpty()) stop(); else start(); });
        }

        /** ref, cell = JSON arrays of [rLf, fPeak, centroid, t20]; an empty ref gives only the cell's medians. */
        @JavascriptInterface
        public String score(String ref, String cell) {
            try {
                double[][] rr = rows(ref);
                Score.Result s = Score.cell(rr.length == 0 ? null : Score.ref(rr), rows(cell));
                return new JSONObject().put("label", s.label).put("why", s.why).put("score", num(s.score))
                    .put("agree", num(s.agree)).put("n", s.n)
                    .put("med", new JSONArray().put(num(s.med[0])).put(num(s.med[1])).put(num(s.med[2])).put(num(s.med[3])))
                    .toString();
            } catch (JSONException e) { throw new RuntimeException(e); }
        }

        /** Analysis of a saved tap, straight from its WAV (so the report's graphs come from the files it ships), + its SHA-256. null if the file is gone. */
        @JavascriptInterface
        public String tap(String rel) {
            try {
                byte[] raw = Files.readAllBytes(file(rel).toPath());
                return json(Dsp.analyze(samples(raw), rate(raw))).put("sha", sha(raw)).toString();
            } catch (IOException | JSONException | RuntimeException e) { return "null"; } // missing or broken file: the report says so
        }

        /** [[min, max], ...] of a saved tap, ms long from 1 ms before the onset. */
        @JavascriptInterface
        public String wave(String rel, int on, double ms, int bins) {
            try {
                byte[] raw = Files.readAllBytes(file(rel).toPath());
                JSONArray a = new JSONArray();
                for (double[] p : Dsp.wave(samples(raw), on, rate(raw), ms, bins))
                    a.put(new JSONArray().put(Math.round(p[0] * 1000) / 1000.0).put(Math.round(p[1] * 1000) / 1000.0));
                return a.toString();
            } catch (IOException | JSONException | RuntimeException e) { return "[]"; }
        }

        /** Plays a saved tap as recorded (no gain), so anyone can hear cell and reference on the spot. */
        @JavascriptInterface
        public void play(String rel) {
            try {
                byte[] raw = Files.readAllBytes(file(rel).toPath());
                float[] x = samples(raw);
                AudioTrack a = new AudioTrack.Builder()
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(rate(raw)).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(4 * x.length).build();
                a.write(x, 0, x.length, AudioTrack.WRITE_BLOCKING);
                a.play();
                web.postDelayed(a::release, 1000L * x.length / rate(raw) + 500);
            } catch (IOException | RuntimeException e) { Log.w("subfloor", "play failed: " + rel, e); }
        }

        /** Opens the gallery/file picker; copies go to files/<folder>/photos/, onPhotos(folder, [rel...]) when done. */
        @JavascriptInterface
        public void addPhotos(String area) { // area = its folder name
            if (!dirOk(area)) return;
            runOnUiThread(() -> {
                photoDir = area;
                startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
                    .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), PHOTOS);
            });
        }

        /** A photo as a JPEG data URL, longest side about px, turned upright. "" if it can't be read. */
        @JavascriptInterface
        public String photo(String rel, int px) {
            String path = file(rel).getPath();
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            o.inSampleSize = 1;
            while (Math.max(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= px) o.inSampleSize *= 2;
            o.inJustDecodeBounds = false;
            Bitmap bm = BitmapFactory.decodeFile(path, o);
            if (bm == null) return "";
            int deg = 0;
            try {
                switch (new ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                    case ExifInterface.ORIENTATION_ROTATE_90: deg = 90; break;
                    case ExifInterface.ORIENTATION_ROTATE_180: deg = 180; break;
                    case ExifInterface.ORIENTATION_ROTATE_270: deg = 270; break;
                }
            } catch (IOException e) { /* no EXIF: leave as is */ }
            if (deg != 0) { Matrix m = new Matrix(); m.postRotate(deg); bm = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true); }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            bm.compress(Bitmap.CompressFormat.JPEG, 82, out);
            return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
        }

        /** The report as a PDF file in files/<dir>/ (no print dialog). onSaved(ok, "<dir>/<name>") when done. */
        @JavascriptInterface
        public void savePdf(String dir, String name, String html) {
            if (!dirOk(dir) || !name.matches("[A-Za-z0-9._-]+")) { js("onSaved(false, \"\")"); return; }
            runOnUiThread(() -> {
                WebView p = new WebView(Main.this); // no JavaScript: the report is plain HTML + SVG
                printing = p; // keep it alive until the PDF is written
                p.setWebViewClient(new WebViewClient() {
                    boolean done;
                    @Override public void onPageFinished(WebView v, String url) {
                        if (done) return;
                        done = true;
                        File out = file(dir + "/" + name), tmp = file(dir + "/" + name + ".part"); // a broken PDF never carries the real name
                        out.getParentFile().mkdirs();
                        ParcelFileDescriptor fd;
                        try { fd = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_WRITE | ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_TRUNCATE); }
                        catch (IOException e) { Log.w("subfloor", "pdf not opened", e); js("onSaved(false, \"\")"); return; }
                        PrintAttributes at = new PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                            .setResolution(new PrintAttributes.Resolution("pdf", "pdf", 300, 300)).setMinMargins(PrintAttributes.Margins.NO_MARGINS).build();
                        PdfOut.write(v.createPrintDocumentAdapter(name), at, fd, done -> {
                            try { fd.close(); } catch (IOException e) { /* some WebViews close it themselves */ }
                            boolean ok = done && tmp.length() > 0;
                            if (ok) try (FileOutputStream s = new FileOutputStream(tmp, true)) { s.getFD().sync(); } // a fresh fd: the WebView's one may be gone
                            catch (IOException e) { ok = false; Log.w("subfloor", "pdf not synced", e); }
                            ok = ok && tmp.renameTo(out);
                            if (!ok) tmp.delete();
                            printing = null;
                            js("onSaved(" + ok + ", \"" + dir + "/" + name + "\")");
                        });
                    }
                });
                p.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
            });
        }

        /** The ZIP as a file in files/<dir>/ (no picker). onSaved(ok, "<dir>/<name>") when done. */
        @JavascriptInterface
        public void saveZip(String dir, String name, String html, String csv, String json) {
            if (!dirOk(dir) || !name.matches("[A-Za-z0-9._-]+")) { js("onSaved(false, \"\")"); return; }
            new Thread(() -> { // the ZIP holds every recording: tens of MB, keep it off the UI thread
                boolean ok = false;
                File out = file(dir + "/" + name), tmp = file(dir + "/" + name + ".part"); // a half-written ZIP never carries the real name
                try (FileOutputStream o = new FileOutputStream(tmp)) {
                    zip(o, html, csv, json, dir);
                    o.getFD().sync(); // on disk before we say "Saved."
                    ok = true;
                } catch (IOException | RuntimeException e) { Log.w("subfloor", "save failed", e); }
                if (ok) ok = tmp.renameTo(out);
                if (!ok) tmp.delete();
                js("onSaved(" + ok + ", \"" + dir + "/" + name + "\")");
            }).start();
        }
    }

    static double[][] rows(String json) throws JSONException {
        JSONArray a = new JSONArray(json);
        double[][] out = new double[a.length()][4];
        for (int i = 0; i < a.length(); i++)
            for (int f = 0; f < 4; f++) out[i][f] = a.getJSONArray(i).getDouble(f);
        return out;
    }
}
