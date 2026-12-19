package tech.subfloor;

import java.util.Arrays;

/** Compares a cell's taps with the solid reference. Pure Java (tested on the PC).
 *  A tap row is {rLf, fPeak, centroid, t20}. */
public final class Score {
    // +1: larger means more hollow. Hollow tiles ring lower (fPeak, centroid down, rLf up) and longer (t20 up).
    static final int[] SIGN = {+1, -1, -1, +1};
    static final boolean[] LOG = {false, true, true, true}; // compare ratios, not Hz/seconds
    static final double[] MIN_MAD = {0.01, 0.03, 0.03, 0.05}; // floor so a very steady reference can't blow up z
    public static final double POSSIBLE = 2, LIKELY = 4; // robust z; shortcut: equal weights + fixed cut-offs, tune on the rig data
    public static final int MIN_TAPS = 5;
    public static final double MIN_AGREE = 0.7; // below this share of taps agreeing with the label: hold

    public static final class Ref { public double[] med = new double[4], mad = new double[4]; }

    public static final class Result {
        public String label; // solid | possible | likely | hold
        public String why = "";
        public double score, agree;
        public int n;
        public double[] med = new double[4];
    }

    public static Ref ref(double[][] taps) {
        Ref r = new Ref();
        for (int f = 0; f < 4; f++) {
            double[] v = col(taps, f);
            r.med[f] = median(v);
            for (int i = 0; i < v.length; i++) v[i] = Math.abs(v[i] - r.med[f]);
            r.mad[f] = Math.max(MIN_MAD[f], 1.4826 * median(v));
        }
        return r;
    }

    static double z(Ref r, int f, double v) {
        return SIGN[f] * ((LOG[f] ? Math.log(v) : v) - r.med[f]) / r.mad[f];
    }

    static double score(Ref r, double[] row) {
        double s = 0;
        for (int f = 0; f < 4; f++) s += z(r, f, row[f]);
        return s / 4;
    }

    /** r null = no reference taps yet: medians only, label hold. */
    public static Result cell(Ref r, double[][] taps) {
        Result res = new Result();
        res.n = taps.length;
        res.score = res.agree = Double.NaN;
        if (res.n == 0) { res.label = "hold"; res.why = "no taps"; return res; }
        for (int f = 0; f < 4; f++) res.med[f] = median(rawCol(taps, f));
        if (r == null) { res.label = "hold"; res.why = "no reference taps"; return res; }
        res.score = score(r, res.med);
        if (res.n < MIN_TAPS) { res.label = "hold"; res.why = "need " + MIN_TAPS + " good taps"; return res; }
        boolean hollow = res.score >= POSSIBLE;
        int same = 0;
        for (double[] t : taps) if ((score(r, t) >= POSSIBLE) == hollow) same++;
        res.agree = (double) same / res.n;
        if (res.agree < MIN_AGREE) { res.label = "hold"; res.why = String.format("taps disagree (%.0f%% agree)", 100 * res.agree); }
        else res.label = res.score >= LIKELY ? "likely" : hollow ? "possible" : "solid";
        return res;
    }

    static double[] rawCol(double[][] t, int f) {
        double[] v = new double[t.length];
        for (int i = 0; i < t.length; i++) v[i] = t[i][f];
        return v;
    }

    static double[] col(double[][] t, int f) {
        double[] v = rawCol(t, f);
        if (LOG[f]) for (int i = 0; i < v.length; i++) v[i] = Math.log(v[i]);
        return v;
    }

    static double median(double[] v) {
        double[] s = v.clone();
        Arrays.sort(s);
        int n = s.length;
        return n % 2 == 1 ? s[n / 2] : (s[n / 2 - 1] + s[n / 2]) / 2;
    }
}
