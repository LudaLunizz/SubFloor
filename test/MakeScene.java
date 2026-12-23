import java.io.FileOutputStream; import java.nio.*; import java.util.Random;
/** Emulator scene for a 3x3 grid, 9 taps per cell (one tile): <out>/ref = 12 solid taps; <out>/cells in measure order A1..C3:
 *  solid, solid, hollow (one clipped tap first), solid, hollow, half-way, solid, mixed (hold), solid.
 *  With "wall" as the 2nd argument, a stone wall instead: ref = 18 taps on two kinds of solid stone (9 each); cells A1..C3:
 *  stone A, stone B, render come away (hollow), loose stone (one clipped tap first), stone A, stone B, mixed (hold), stone A, stone B.
 *  Run: java test/MakeScene.java <out dir> [wall], then feed ref on Calibrate and cells on Measure (README, Tests). */
public class MakeScene {
  static Random r = new Random(11); static String out; static int sr = 48000, n = sr / 2, pre = sr / 20, k = 0;
  static void tap(String dir, double f, double tau, double amp, boolean clip) throws Exception {
    double j = 1 + 0.04 * r.nextGaussian(), a = amp * (0.7 + 0.5 * r.nextDouble());
    ByteBuffer b = ByteBuffer.allocate(44 + 4 * n).order(ByteOrder.LITTLE_ENDIAN);
    b.put("RIFF".getBytes()).putInt(36 + 4 * n).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 3).putShort((short) 1)
      .putInt(sr).putInt(sr * 4).putShort((short) 4).putShort((short) 32).put("data".getBytes()).putInt(4 * n);
    for (int i = 0; i < n; i++) {
      double v = 2e-4 * r.nextGaussian() + 3e-4 * Math.sin(2 * Math.PI * 50 * i / sr);
      if (i >= pre) { double t = (double) (i - pre) / sr;
        v += a * Math.exp(-t / (tau * j)) * Math.sin(2 * Math.PI * f * j * t) + 0.3 * a * Math.exp(-t / 0.0015) * Math.sin(2 * Math.PI * 4200 * t)
           + 0.15 * a * Math.exp(-t / (tau * j * 0.6)) * Math.sin(2 * Math.PI * f * 2.7 * j * t); }
      if (clip) v = Math.max(-1, Math.min(1, v * 4));
      b.putFloat((float) v); }
    try (FileOutputStream o = new FileOutputStream(String.format("%s/%s/%03d.wav", out, dir, k++))) { o.write(b.array()); }
  }
  public static void main(String[] x) throws Exception {
    out = x[0]; new java.io.File(out, "ref").mkdirs(); new java.io.File(out, "cells").mkdirs();
    if (x.length > 1 && x[1].equals("wall")) { wall(); return; }
    for (int i = 0; i < 12; i++) tap("ref", 2600 + 80 * (i % 5), 0.0035, 0.3, false);
    k = 0;
    String[] plan = {"S", "S", "H", "S", "H", "P", "S", "M", "S"};
    for (String c : plan) {
      if (c.equals("H") && k == 18) tap("cells", 700, 0.03, 0.4, true); // C1: one clipped tap first
      for (int i = 0; i < 9; i++) switch (c.equals("M") ? (i % 2 == 0 ? "H" : "S") : c) {
        case "S": tap("cells", 2600 + 80 * (i % 5), 0.0035, 0.3, false); break;
        case "H": tap("cells", 650 + 40 * i, 0.028, 0.4, false); break;
        default: tap("cells", 1500, 0.010, 0.35, false); }
    }
  }
  static void wall() throws Exception {
    for (int i = 0; i < 18; i++) tap("ref", i < 9 ? 2300 + 60 * (i % 3) : 3200 + 60 * (i % 3), i < 9 ? 0.003 : 0.0045, 0.3, false);
    k = 0;
    for (String c : new String[]{"A", "B", "H", "L", "A", "B", "M", "A", "B"}) {
      if (c.equals("L")) tap("cells", 1100, 0.016, 0.4, true); // A2: one clipped tap first
      for (int i = 0; i < 9; i++) switch (c.equals("M") ? (i % 2 == 0 ? "H" : "A") : c) {
        case "A": tap("cells", 2300 + 60 * (i % 3), 0.003, 0.3, false); break;
        case "B": tap("cells", 3200 + 60 * (i % 3), 0.0045, 0.3, false); break;
        case "H": tap("cells", 650 + 40 * i, 0.028, 0.4, false); break; // render come away from the stone: low, long ring
        default: tap("cells", 1100 + 30 * i, 0.016, 0.35, false); } // loose stone
    }
  }
}
