import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;

/** Emulator feed: 000-011 solid reference taps, 012-021 solid cell taps, 022-031 hollow cell taps (32-bit float WAV).
 *  Run: java test/MakeWavs.java <out dir> */
public class MakeWavs {
    public static void main(String[] a) throws Exception {
        Random r = new Random(7);
        int sr = 48000, n = sr / 2, pre = sr / 20;
        for (int k = 0; k < 32; k++) {
            double f = k < 22 ? 3000 : 700, tau = k < 22 ? 0.004 : 0.03, j = 1 + 0.03 * r.nextGaussian(), amp = 0.2 + 0.4 * r.nextDouble();
            ByteBuffer b = ByteBuffer.allocate(44 + 4 * n).order(ByteOrder.LITTLE_ENDIAN);
            b.put("RIFF".getBytes()).putInt(36 + 4 * n).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 3).putShort((short) 1)
                .putInt(sr).putInt(sr * 4).putShort((short) 4).putShort((short) 32).put("data".getBytes()).putInt(4 * n);
            for (int i = 0; i < n; i++) {
                double v = 1e-4 * r.nextGaussian();
                if (i >= pre) {
                    double t = (double) (i - pre) / sr;
                    v += amp * Math.exp(-t / (tau * j)) * Math.sin(2 * Math.PI * f * j * t) + 0.05 * Math.exp(-t / 0.002) * Math.sin(2 * Math.PI * 400 * t);
                }
                b.putFloat((float) v);
            }
            try (FileOutputStream o = new FileOutputStream(String.format("%s/%03d.wav", a[0], k))) { o.write(b.array()); }
        }
    }
}
