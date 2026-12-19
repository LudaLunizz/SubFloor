package tech.subfloor;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;

/** Listens to the mic and hands every tap (50 ms pre-roll + 450 ms) to the sink, analysed. */
final class Recorder implements Runnable {
    interface Sink { void tap(Dsp.Tap t, float[] x); void level(double noiseDb); void ready(); void fail(); }

    static final int RATE = 48000;
    static final double TRIGGER = 31.6; // block power 15 dB over the noise floor starts a capture
    final Sink sink;
    final boolean unprocessed;
    volatile boolean run;
    int rate = RATE;

    Recorder(AudioManager am, Sink sink) {
        this.sink = sink;
        // UNPROCESSED = raw mic, no noise suppression/AGC; the phone says if it has it
        unprocessed = "true".equals(am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED));
    }

    String source() { return unprocessed ? "UNPROCESSED" : "VOICE_RECOGNITION"; }

    @Override
    public void run() {
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT);
        AudioRecord rec;
        try {
            rec = new AudioRecord(unprocessed ? MediaRecorder.AudioSource.UNPROCESSED : MediaRecorder.AudioSource.VOICE_RECOGNITION,
                RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, Math.max(min, RATE * 4 / 5));
        } catch (SecurityException e) { sink.fail(); return; } // no mic permission
        if (rec.getState() != AudioRecord.STATE_INITIALIZED) { rec.release(); sink.fail(); return; }
        rate = rec.getSampleRate();
        int blk = rate / 200, pre = rate / 20, len = rate / 2;
        float[] b = new float[blk], ring = new float[pre], cap = null;
        int rp = 0, cp = 0, blocks = 0;
        long quietUntil = 0, seen = 0;
        boolean told = false;
        double noise = 0;
        rec.startRecording();
        if (rec.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) { rec.release(); sink.fail(); return; } // mic held by another app
        try {
            while (run) {
                int got = rec.read(b, 0, blk, AudioRecord.READ_BLOCKING);
                if (got <= 0) { sink.fail(); break; }
                double p = 0;
                for (int i = 0; i < got; i++) p += b[i] * b[i];
                p /= got;
                if (cap != null) {
                    int k = Math.min(got, len - cp);
                    System.arraycopy(b, 0, cap, cp, k);
                    if ((cp += k) >= len) {
                        sink.tap(Dsp.analyze(cap, rate), cap);
                        cap = null;
                        quietUntil = seen + rate / 4; // ring-down and bounce of the same tap
                    }
                } else if (seen > quietUntil && seen > rate / 2 && noise > 0 && p > noise * TRIGGER && p > 1e-9) { // first 0.5 s: mic start-up pop, floor still learning
                    cap = new float[len];
                    for (int i = 0; i < pre; i++) cap[i] = ring[(rp + i) % pre]; // oldest first
                    System.arraycopy(b, 0, cap, pre, got);
                    cp = pre + got;
                } else if (seen > quietUntil) {
                    // slow floor: follows quiet blocks, creeps up if the room gets louder for good
                    noise = noise == 0 ? p : p < 4 * noise ? 0.95 * noise + 0.05 * p : noise * 1.01;
                }
                for (int i = 0; i < got; i++) { ring[rp] = b[i]; rp = (rp + 1) % pre; }
                seen += got;
                if (!told && seen > rate / 2 && noise > 0) { told = true; sink.ready(); } // the same moment a tap starts to count
                if (++blocks % 100 == 0) sink.level(10 * Math.log10(noise + 1e-12));
            }
        } finally {
            rec.stop();
            rec.release();
        }
    }
}
