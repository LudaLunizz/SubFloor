package tech.subfloor;

/** Analysis of one tap recording. Pure Java (no Android imports) so test/DspTest runs on the PC. */
public final class Dsp {
    public static final int N = 16384; // FFT size: 2.9 Hz bins at 48 kHz
    public static final int LOG_BINS = 96; // live-plot spectrum, log-spaced 80..8000 Hz
    public static final double MIN_SNR = 20; // dB, brief section 6.3
    public static final double MIN_PEAK = 0.01; // -40 dBFS: a real tap is far louder; stops blips in digital silence (SNR = infinite) from counting

    public static final class Tap {
        public boolean ok;
        public String why = "";
        public double fPeak, rLf, centroid, t20, snr, peak;
        public int on; // onset sample
        public float[] spec; // dB relative to the strongest bin, for the plot
        public double[][] decay; // Schroeder decay curve {ms, dB} for the report, same time grid for every tap at one rate
    }

    /** raw = mono samples with some pre-roll before the tap (the Recorder keeps 50 ms). */
    public static Tap analyze(float[] raw, int sr) {
        Tap t = new Tap();
        int n = raw.length;
        double[] x = new double[n];
        double mean = 0;
        for (float v : raw) { mean += v; t.peak = Math.max(t.peak, Math.abs(v)); }
        mean /= n;
        for (int i = 0; i < n; i++) x[i] = raw[i] - mean;
        double[] dc = x.clone(); // decay is timed before the high-pass: its own ~2 ms tail would hide sub-ms ring-downs
        highpass(x, sr, 80);

        // onset = first 1 ms block with 10 % of the loudest block's energy (single samples are fooled by noise spikes)
        int ms = sr / 1000, on = 0;
        double m = 0;
        for (int i = 0; i + ms <= n; i += ms) m = Math.max(m, energy(x, i, i + ms));
        while (on + ms <= n && energy(x, on, on + ms) < 0.1 * m) on += ms;
        int pre = on - sr / 500; // noise = everything up to 2 ms before the onset
        double noise = pre > sr / 200 ? energy(x, 0, pre) / pre : Double.NaN;
        int s20 = Math.min(n, on + sr / 50);
        t.snr = 10 * Math.log10(energy(x, on, s20) / Math.max(1, s20 - on) / noise);

        // spectrum of the ring-down: no window at the onset (it is the signal), taper only the last 10 %
        double[] re = new double[N], im = new double[N];
        int st = Math.max(0, on - sr / 1000), len = Math.min(N, n - st);
        for (int i = 0; i < len; i++) {
            double w = i > 0.9 * len ? 0.5 * (1 + Math.cos(Math.PI * (i - 0.9 * len) / (0.1 * len))) : 1;
            re[i] = x[st + i] * w;
        }
        fft(re, im);
        double df = (double) sr / N;
        double[] p = new double[N / 2];
        for (int k = 0; k < N / 2; k++) p[k] = re[k] * re[k] + im[k] * im[k];
        int k80 = (int) Math.ceil(80 / df), k800 = (int) (800 / df), k7k = Math.min(N / 2 - 2, (int) (7000 / df));
        double eAll = 0, eLow = 0, fw = 0;
        int kp = k80;
        for (int k = k80; k <= k7k; k++) {
            eAll += p[k];
            if (k <= k800) eLow += p[k];
            fw += k * df * p[k];
            if (p[k] > p[kp]) kp = k;
        }
        t.rLf = eLow / eAll;
        t.centroid = fw / eAll;
        double a = Math.log(p[kp - 1] + 1e-30), b = Math.log(p[kp] + 1e-30), c = Math.log(p[kp + 1] + 1e-30);
        double den = a - 2 * b + c;
        t.fPeak = (kp + (den == 0 ? 0 : 0.5 * (a - c) / den)) * df;
        t.spec = logSpectrum(p, df);
        double[] edc = schroeder(dc, on, sr, pre > sr / 200 ? energy(dc, 0, pre) / pre : Double.NaN);
        t.t20 = t20(edc, sr);
        t.decay = decay(edc, sr);
        t.on = on;

        if (t.peak > 0.98) t.why = "clipped: tap softer or hold the phone further away";
        else if (t.peak < MIN_PEAK) t.why = "too quiet: tap firmer or hold the phone closer";
        else if (Double.isNaN(noise)) t.why = "no quiet moment before the tap";
        else if (on > n - N / 2) t.why = "tap came too late in the recording";
        else if (!(t.snr >= MIN_SNR)) t.why = String.format("too weak or noisy (SNR %.0f dB, need %.0f)", t.snr, MIN_SNR);
        else if (!(t.t20 > 0)) t.why = "no clean decay";
        else t.ok = true;
        return t;
    }

    /** Schroeder backward-integrated energy from the onset. Stops where the ring-down sinks into the noise (6 dB above it). */
    static double[] schroeder(double[] x, int on, int sr, double noise) {
        int n = x.length, blk = sr / 1000, end = n;
        if (!Double.isNaN(noise))
            for (int i = on + blk; i + blk <= n; i += blk)
                if (energy(x, i, i + blk) / blk < 4 * noise) { end = i; break; }
        double[] edc = new double[end - on + 1];
        // subtract the noise power still inside the window, else hum/noise stretches very short decays
        double nz = Double.isNaN(noise) ? 0 : noise;
        for (int i = end - 1; i >= on; i--) edc[i - on] = edc[i - on + 1] + x[i] * x[i] - nz;
        for (int i = 0; i < edc.length; i++) edc[i] = Math.max(edc[i], 1e-30);
        return edc;
    }

    /** Seconds for the Schroeder decay curve to fall 20 dB (-5 to -25 dB). Not extrapolated to 60 dB. */
    static double t20(double[] edc, int sr) {
        int i5 = -1, i15 = -1, i25 = -1;
        for (int i = 0; i < edc.length - 1; i++) {
            double db = 10 * Math.log10(edc[i] / edc[0]);
            if (i5 < 0 && db <= -5) i5 = i;
            if (i15 < 0 && db <= -15) i15 = i;
            if (i25 < 0 && db <= -25) { i25 = i; break; }
        }
        if (i5 < 0 || i15 < 0) return Double.NaN;
        return i25 > 0 ? (double) (i25 - i5) / sr : 2.0 * (i15 - i5) / sr; // short range: T10 doubled
    }

    /** Decay curve points {ms, dB} on a grid that is fine near the onset (sub-ms decays) and coarse later, down to -45 dB or 250 ms. */
    static double[][] decay(double[] edc, int sr) {
        java.util.List<double[]> out = new java.util.ArrayList<>();
        for (int i = 0; i < edc.length - 1 && i < sr / 4; i = Math.max(i + 1, (int) (i * 1.05))) {
            double db = 10 * Math.log10(edc[i] / edc[0]);
            out.add(new double[]{1000.0 * i / sr, db});
            if (db < -45) break;
        }
        return out.toArray(new double[0][]);
    }

    /** Waveform for the report: {min, max} per bin over ms milliseconds from 1 ms before the onset, scaled to the loudest sample = 1. */
    public static double[][] wave(float[] raw, int on, int sr, double ms, int bins) {
        double mean = 0;
        for (float v : raw) mean += v;
        mean /= raw.length;
        int st = Math.max(0, on - sr / 1000), len = Math.min(raw.length - st, (int) (ms * sr / 1000));
        double[][] w = new double[bins][2];
        double top = 1e-12;
        for (int b = 0; b < bins; b++) {
            int a = st + len * b / bins, e = Math.max(a + 1, st + len * (b + 1) / bins);
            w[b][0] = w[b][1] = raw[a] - mean;
            for (int i = a; i < e; i++) { w[b][0] = Math.min(w[b][0], raw[i] - mean); w[b][1] = Math.max(w[b][1], raw[i] - mean); }
            top = Math.max(top, Math.max(-w[b][0], w[b][1]));
        }
        for (double[] p : w) { p[0] /= top; p[1] /= top; }
        return w;
    }

    static float[] logSpectrum(double[] p, double df) {
        float[] s = new float[LOG_BINS];
        double lo = Math.log(80), hi = Math.log(8000), max = 1e-30;
        double[] v = new double[LOG_BINS];
        for (int j = 0; j < LOG_BINS; j++) {
            int k0 = (int) (Math.exp(lo + (hi - lo) * j / LOG_BINS) / df);
            int k1 = Math.max(k0 + 1, (int) (Math.exp(lo + (hi - lo) * (j + 1) / LOG_BINS) / df));
            for (int k = k0; k < k1 && k < p.length; k++) v[j] = Math.max(v[j], p[k]);
            max = Math.max(max, v[j]);
        }
        for (int j = 0; j < LOG_BINS; j++) s[j] = (float) Math.max(-80, 10 * Math.log10(v[j] / max + 1e-30));
        return s;
    }

    static double energy(double[] x, int a, int b) {
        double e = 0;
        for (int i = a; i < b; i++) e += x[i] * x[i];
        return e;
    }

    /** 2nd-order Butterworth high-pass (RBJ biquad), in place. */
    static void highpass(double[] x, int sr, double fc) {
        double w = 2 * Math.PI * fc / sr, al = Math.sin(w) / Math.sqrt(2), cw = Math.cos(w), a0 = 1 + al;
        double b0 = (1 + cw) / 2 / a0, b1 = -(1 + cw) / a0, b2 = b0, a1 = -2 * cw / a0, a2 = (1 - al) / a0;
        double x1 = 0, x2 = 0, y1 = 0, y2 = 0;
        for (int i = 0; i < x.length; i++) {
            double y = b0 * x[i] + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1; x1 = x[i]; y2 = y1; y1 = y; x[i] = y;
        }
    }

    /** In-place iterative radix-2 FFT; length must be a power of two. */
    static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) { double t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len, wr = Math.cos(ang), wi = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double cr = 1, ci = 0;
                for (int k = 0; k < len / 2; k++) {
                    int u = i + k, v = u + len / 2;
                    double tr = re[v] * cr - im[v] * ci, ti = re[v] * ci + im[v] * cr;
                    re[v] = re[u] - tr; im[v] = im[u] - ti; re[u] += tr; im[u] += ti;
                    double nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr;
                }
            }
        }
    }
}
