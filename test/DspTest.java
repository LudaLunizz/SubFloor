import tech.subfloor.Dsp;
import tech.subfloor.Score;
import java.util.Random;

/** Synthetic checks for the tap analysis and scoring (brief milestone M2). Run: java -ea. */
public class DspTest {
    static final int SR = 48000, LEN = SR / 2, PRE = SR / 20;
    static final Random R = new Random(42);

    /** pre-roll of noise, then decaying sines {freq, tau, amp}... */
    static float[] tap(double noise, double[]... modes) {
        float[] x = new float[LEN];
        for (int i = 0; i < LEN; i++) {
            double v = noise * R.nextGaussian();
            if (i >= PRE) {
                double t = (double) (i - PRE) / SR;
                for (double[] m : modes) v += m[2] * Math.exp(-t / m[1]) * Math.sin(2 * Math.PI * m[0] * t);
            }
            x[i] = (float) v;
        }
        return x;
    }

    static void check(boolean ok, String what) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) throw new AssertionError(what);
    }

    static double[] row(Dsp.Tap t) { return new double[]{t.rLf, t.fPeak, t.centroid, t.t20}; }

    static double[][] taps(int n, double f, double tau) {
        double[][] out = new double[n][];
        for (int i = 0; i < n; i++) {
            double j = 1 + 0.03 * R.nextGaussian(); // tap-to-tap jitter
            Dsp.Tap t = Dsp.analyze(tap(1e-4, new double[]{f * j, tau * j, 0.2 + 0.4 * R.nextDouble()},
                new double[]{400, 0.002, 0.05}), SR);
            if (!t.ok) throw new AssertionError("synthetic tap rejected: " + t.why);
            out[i] = row(t);
        }
        return out;
    }

    public static void main(String[] a) {
        // decaying sine: f within 1 %, T20 within 5 % (20 dB of energy decay = tau * ln(100) / 2)
        double tau = 0.03;
        Dsp.Tap t = Dsp.analyze(tap(1e-4, new double[]{1000, tau, 0.5}), SR);
        check(t.ok, "clean tap accepted (" + t.why + ")");
        check(Math.abs(t.fPeak - 1000) < 10, String.format("fPeak %.1f Hz ~ 1000", t.fPeak));
        double want = tau * Math.log(100) / 2;
        check(Math.abs(t.t20 - want) / want < 0.05, String.format("t20 %.4f s ~ %.4f", t.t20, want));
        check(t.snr > 60, String.format("snr %.0f dB", t.snr));

        // report curves: decay starts at 0 dB, never rises, -10 dB at 1.151 tau (energy falls 8.686 dB per tau)
        double[][] dec = t.decay;
        boolean down = dec[0][0] == 0 && dec[0][1] == 0;
        double t10 = Double.NaN;
        for (int i = 1; i < dec.length; i++) {
            down &= dec[i][1] <= dec[i - 1][1] + 1e-9 && dec[i][0] > dec[i - 1][0];
            if (Double.isNaN(t10) && dec[i][1] <= -10) t10 = dec[i][0];
        }
        check(down, "decay curve starts at 0 dB and falls");
        check(Math.abs(t10 / (1.151 * tau * 1000) - 1) < 0.1, String.format("decay -10 dB at %.1f ms ~ %.1f", t10, 1.151 * tau * 1000));
        double[][] wv = Dsp.wave(tap(1e-4, new double[]{1000, tau, 0.5}), t.on, SR, 50, 200);
        double top = 0, lead = 0;
        for (double[] p : wv) top = Math.max(top, Math.max(-p[0], p[1]));
        for (int i = 0; i < 3; i++) lead = Math.max(lead, wv[i][1]); // first 0.75 ms = before the tap
        check(wv.length == 200 && Math.abs(top - 1) < 1e-9 && lead < 0.01, String.format("waveform scaled to 1 (%.3f), quiet before the tap (%.4f)", top, lead));

        // patent US 4,918,988 scale: sound tile decays in 0.181 ms, defective 0.593 ms (3.3x); T20 must still resolve that
        Dsp.Tap ts = Dsp.analyze(tap(1e-4, new double[]{3000, 0.000181, 0.5}), SR);
        Dsp.Tap td = Dsp.analyze(tap(1e-4, new double[]{3000, 0.000593, 0.5}), SR);
        check(ts.ok && td.ok, "sub-ms taps accepted (" + ts.why + td.why + ")");
        check(Math.abs(td.t20 / ts.t20 / 3.28 - 1) < 0.15,
            String.format("sub-ms decay ratio %.2f ~ 3.28 (t20 %.3f vs %.3f ms)", td.t20 / ts.t20, ts.t20 * 1e3, td.t20 * 1e3));

        // T20 skips the high-pass, so room rumble (30 Hz hum, -40 dB) must not stretch it
        float[] hum = tap(1e-4, new double[]{1000, tau, 0.5});
        for (int i = 0; i < LEN; i++) hum[i] += (float) (0.005 * Math.sin(2 * Math.PI * 30 * i / SR));
        Dsp.Tap th = Dsp.analyze(hum, SR);
        check(th.ok && Math.abs(th.t20 - want) / want < 0.1, String.format("t20 with 30 Hz hum %.4f s ~ %.4f (%s)", th.t20, want, th.why));

        // hum (30 + 50 Hz, -40 dB, 8 phases each) under the sub-ms taps: the 3.3x ratio must survive within ~25 %
        double qLo = 9, qHi = 0;
        for (double hf : new double[]{30, 50}) for (int k = 0; k < 8; k++) {
            float[] hs = tap(1e-4, new double[]{3000, 0.000181, 0.5}), hd = tap(1e-4, new double[]{3000, 0.000593, 0.5});
            for (int i = 0; i < LEN; i++) {
                float h = (float) (0.005 * Math.sin(2 * Math.PI * hf * i / SR + k * Math.PI / 4));
                hs[i] += h; hd[i] += h;
            }
            Dsp.Tap ths = Dsp.analyze(hs, SR), thd = Dsp.analyze(hd, SR);
            check(ths.ok && thd.ok, "sub-ms taps with hum accepted (" + ths.why + thd.why + ")");
            qLo = Math.min(qLo, thd.t20 / ths.t20); qHi = Math.max(qHi, thd.t20 / ths.t20);
        }
        check(qLo > 2.4 && qHi < 4.2, String.format("sub-ms ratio with hum %.2f..%.2f ~ 3.28 (16 phase/freq cases)", qLo, qHi));

        // white noise: energy per Hz equal in a low and a high band (flat spectrum)
        float[] w = new float[LEN];
        for (int i = 0; i < LEN; i++) w[i] = (float) (0.1 * R.nextGaussian());
        Dsp.Tap tw = Dsp.analyze(w, SR);
        double perHzLow = tw.rLf / 720, perHzAll = 1.0 / 6920;
        check(Math.abs(perHzLow / perHzAll - 1) < 0.15, String.format("noise flat: low band %.3f of mean", perHzLow / perHzAll));

        // gate
        float[] clip = tap(1e-4, new double[]{1000, tau, 1.5});
        for (int i = 0; i < LEN; i++) clip[i] = Math.max(-1, Math.min(1, clip[i]));
        check(!Dsp.analyze(clip, SR).ok, "clipped tap rejected");
        Dsp.Tap blip = Dsp.analyze(tap(0, new double[]{1000, tau, 0.0003}), SR); // emulator: blip after digital silence
        check(!blip.ok && blip.why.startsWith("too quiet"), "blip in digital silence rejected: " + blip.why);
        Dsp.Tap weak = Dsp.analyze(tap(0.01, new double[]{1000, tau, 0.1}), SR);
        check(!weak.ok && weak.why.startsWith("too weak"), "noisy tap rejected: " + weak.why);

        // scoring: solid = high, short ring; hollow = low, long ring
        Score.Ref ref = Score.ref(taps(12, 3000, 0.004));
        Score.Result s = Score.cell(ref, taps(10, 3000, 0.004));
        check(s.label.equals("solid"), String.format("solid cell -> %s (score %.1f)", s.label, s.score));
        Score.Result h = Score.cell(ref, taps(10, 700, 0.03));
        check(h.label.equals("likely"), String.format("hollow cell -> %s (score %.1f)", h.label, h.score));
        double[][] mix = new double[10][];
        double[][] so = taps(5, 3000, 0.004), ho = taps(5, 700, 0.03);
        for (int i = 0; i < 5; i++) { mix[2 * i] = so[i]; mix[2 * i + 1] = ho[i]; }
        Score.Result m = Score.cell(ref, mix);
        check(m.label.equals("hold"), "half/half cell -> " + m.label + " (" + m.why + ")");
        Score.Result few = Score.cell(ref, taps(3, 700, 0.03));
        check(few.label.equals("hold") && few.med[1] > 600 && few.score > Score.LIKELY, "3 taps -> hold, medians + score still shown");
        Score.Result noRef = Score.cell(null, taps(10, 700, 0.03));
        check(noRef.label.equals("hold") && Double.isNaN(noRef.score) && noRef.med[1] > 600, "no reference -> hold, medians shown");

        // wall: stones differ more than tiles, so the reference mixes two kinds of solid stone; both must stay solid, a hollow spot likely
        double[][] stones = new double[18][], sa = taps(9, 2400, 0.003), sb = taps(9, 3300, 0.0045);
        System.arraycopy(sa, 0, stones, 0, 9); System.arraycopy(sb, 0, stones, 9, 9);
        Score.Ref wall = Score.ref(stones);
        for (double[] k : new double[][]{{2400, 0.003}, {3300, 0.0045}}) {
            Score.Result st = Score.cell(wall, taps(9, k[0], k[1]));
            check(st.label.equals("solid"), String.format("wall: solid stone %.0f Hz -> %s (score %.1f)", k[0], st.label, st.score));
        }
        Score.Result hw = Score.cell(wall, taps(9, 700, 0.03));
        check(hw.label.equals("likely"), String.format("wall: hollow spot -> %s (score %.1f)", hw.label, hw.score));
        System.out.println("all DSP tests passed");
    }
}
