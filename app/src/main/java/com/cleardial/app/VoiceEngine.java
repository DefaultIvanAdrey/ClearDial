package com.cleardial.app;

import android.media.*;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;

/**
 * Noise-cancelling + voice-enhancement engine ("ClearCast"-style chain):
 *   platform AEC/NS/AGC  →  80 Hz high-pass  →  adaptive spectral-floor noise gate
 *   →  presence EQ (+3 dB @ 3 kHz)  →  compressor  →  limiter.
 * Runs on mic capture with the selected (e.g. USB) device. Used for the Voice Lab
 * live preview and for any app-owned audio path.
 */
public class VoiceEngine {
    public interface Meter { void onLevels(float inDb, float outDb, float noiseDb); }

    static final int SR = 48000;
    private volatile boolean running;
    private Thread thread;
    public volatile float strength = 0.8f;   // 0..1 noise reduction amount
    public volatile boolean enhance = true;  // EQ + compression

    // ---- Biquad filter ----
    static final class Biquad {
        double b0, b1, b2, a1, a2, z1, z2;
        static Biquad highPass(double f, double q) {
            double w = 2 * Math.PI * f / SR, c = Math.cos(w), al = Math.sin(w) / (2 * q), a0 = 1 + al;
            Biquad b = new Biquad();
            b.b0 = (1 + c) / 2 / a0; b.b1 = -(1 + c) / a0; b.b2 = (1 + c) / 2 / a0;
            b.a1 = -2 * c / a0; b.a2 = (1 - al) / a0; return b;
        }
        static Biquad peak(double f, double q, double gainDb) {
            double A = Math.pow(10, gainDb / 40), w = 2 * Math.PI * f / SR, c = Math.cos(w), al = Math.sin(w) / (2 * q);
            double a0 = 1 + al / A; Biquad b = new Biquad();
            b.b0 = (1 + al * A) / a0; b.b1 = -2 * c / a0; b.b2 = (1 - al * A) / a0;
            b.a1 = -2 * c / a0; b.a2 = (1 - al / A) / a0; return b;
        }
        double p(double x) { double y = b0 * x + z1; z1 = b1 * x - a1 * y + z2; z2 = b2 * x - a2 * y; return y; }
    }

    // ---- Multi-band adaptive noise gate (cheap spectral subtraction via 4 bands) ----
    static final class BandGate {
        final Biquad[] lp, hp; final double[] floor = new double[4], env = new double[4], gain = {1, 1, 1, 1};
        BandGate() {
            double[] edges = {300, 1200, 4000};
            lp = new Biquad[3]; hp = new Biquad[3];
            for (int i = 0; i < 3; i++) { lp[i] = lowPass(edges[i]); hp[i] = Biquad.highPass(edges[i], 0.707); }
            java.util.Arrays.fill(floor, 1e-4);
        }
        static Biquad lowPass(double f) {
            double w = 2 * Math.PI * f / SR, c = Math.cos(w), al = Math.sin(w) / (2 * 0.707), a0 = 1 + al;
            Biquad b = new Biquad(); b.b0 = (1 - c) / 2 / a0; b.b1 = (1 - c) / a0; b.b2 = b.b0;
            b.a1 = -2 * c / a0; b.a2 = (1 - al) / a0; return b;
        }
        double process(double x, double strength) {
            double[] band = new double[4]; double rest = x;
            for (int i = 0; i < 3; i++) { band[i] = lp[i].p(rest); rest = hp[i].p(rest); }
            band[3] = rest;
            double out = 0;
            for (int i = 0; i < 4; i++) {
                double a = Math.abs(band[i]);
                env[i] = a > env[i] ? 0.01 * a + 0.99 * env[i] : 0.0005 * a + 0.9995 * env[i];
                // noise floor tracks minima slowly upward, quickly downward
                floor[i] = env[i] < floor[i] ? env[i] : floor[i] * 1.00002 + 1e-9;
                double snr = env[i] / (floor[i] + 1e-9);
                double target = snr > 3.0 ? 1.0 : Math.max(1 - strength, (snr - 1) / 2.0);
                target = Math.max(0.03, Math.min(1, target));
                gain[i] += (target - gain[i]) * (target > gain[i] ? 0.02 : 0.0015);
                out += band[i] * gain[i];
            }
            return out;
        }
        double noiseLevel() { double s = 0; for (double f : floor) s += f; return s; }
    }

    public boolean isRunning() { return running; }

    /** Start capture → process → monitor playback. Use headphones to avoid feedback. */
    public void start(AudioDeviceInfo inputDevice, Meter meter) {
        if (running) return;
        running = true;
        thread = new Thread(() -> loop(inputDevice, meter), "VoiceEngine");
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
    }

    public void stop() {
        running = false;
        if (thread != null) try { thread.join(500); } catch (InterruptedException ignored) {}
    }

    @SuppressWarnings("MissingPermission")
    private void loop(AudioDeviceInfo dev, Meter meter) {
        int minIn = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord rec = new AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(SR)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(minIn * 2).build();
        if (dev != null) rec.setPreferredDevice(dev);
        int sid = rec.getAudioSessionId();
        NoiseSuppressor ns = NoiseSuppressor.isAvailable() ? NoiseSuppressor.create(sid) : null;
        AcousticEchoCanceler aec = AcousticEchoCanceler.isAvailable() ? AcousticEchoCanceler.create(sid) : null;
        AutomaticGainControl agc = AutomaticGainControl.isAvailable() ? AutomaticGainControl.create(sid) : null;
        if (ns != null) ns.setEnabled(true);
        if (aec != null) aec.setEnabled(true);
        if (agc != null) agc.setEnabled(true);

        AudioTrack out = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(SR)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .setTransferMode(AudioTrack.MODE_STREAM).build();

        Biquad hpf = Biquad.highPass(80, 0.707), presence = Biquad.peak(3000, 1.0, 3.0), warmth = Biquad.peak(200, 0.8, -2.0);
        BandGate gate = new BandGate();
        double comp = 1.0;
        short[] buf = new short[480]; // 10 ms
        try {
            rec.startRecording(); out.play();
            long lastMeter = 0;
            while (running) {
                int n = rec.read(buf, 0, buf.length);
                if (n <= 0) continue;
                double inSum = 0, outSum = 0; float s = strength; boolean e = enhance;
                for (int i = 0; i < n; i++) {
                    double x = buf[i] / 32768.0; inSum += x * x;
                    double y = hpf.p(x);
                    y = gate.process(y, s);
                    if (e) {
                        y = presence.p(warmth.p(y));
                        double lvl = Math.abs(y);                     // simple compressor, 3:1 above -24 dBFS
                        double thr = 0.063, tgt = lvl > thr ? (thr + (lvl - thr) / 3) / lvl : 1.0;
                        comp += (tgt - comp) * (tgt < comp ? 0.05 : 0.0005);
                        y *= comp * 1.8;                               // make-up gain
                    }
                    y = Math.tanh(y * 1.1) / 1.1;                      // soft limiter
                    outSum += y * y;
                    buf[i] = (short) Math.max(-32768, Math.min(32767, y * 32767));
                }
                out.write(buf, 0, n);
                long now = System.currentTimeMillis();
                if (meter != null && now - lastMeter > 80) {
                    lastMeter = now;
                    meter.onLevels(db(inSum / n), db(outSum / n), (float) (20 * Math.log10(gate.noiseLevel() + 1e-9)));
                }
            }
        } finally {
            try { rec.stop(); } catch (Exception ignored) {}
            try { out.stop(); } catch (Exception ignored) {}
            rec.release(); out.release();
            if (ns != null) ns.release(); if (aec != null) aec.release(); if (agc != null) agc.release();
        }
    }

    private static float db(double ms) { return (float) (10 * Math.log10(ms + 1e-12)); }
}
