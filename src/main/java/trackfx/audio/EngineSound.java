package trackfx.audio;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

import trackfx.util.Json;

/**
 * Son moteur à partir d'échantillons : douze boucles à régime quasi constant (pleine charge et lever de pied) tirées
 * d'un tour embarqué en V6 turbo hybride, mélangées selon le régime et la charge avec un léger décalage de hauteur,
 * plus un crissement de pneus. Un fil audio dédié écrit dans une ligne javax.sound (32 kHz, mono).
 */
public final class EngineSound implements Runnable {
    private static final int RATE = 32000, BLOCK = 512;

    private record Loop(boolean on, double rpm, int start, int length) {}

    private final short[] pcm;
    private final List<Loop> on = new ArrayList<>(), off = new ArrayList<>();
    private final double[] phase = new double[12];
    private SourceDataLine line;
    private Thread thread;
    private volatile boolean running;

    // Paramètres écrits par le jeu.
    private volatile double targetRpm = 4000, targetLoad, targetSlip, targetVolume = 0.7;
    private volatile boolean muted, idle = true;

    // État lissé (fil audio).
    private double rpm = 4000, load, slip, vol, noiseState;
    private long seed = 12345;

    private EngineSound(short[] pcm, Map<String, Object> bank) {
        this.pcm = pcm;
        for (Object o : Json.list(bank.get("loops"))) {
            Map<String, Object> m = Json.obj(o);
            Loop l = new Loop("on".equals(m.get("load")), Json.num(m, "rpm", 8000), (int) Json.num(m, "start", 0), (int) Json.num(m, "length", 1000));
            (l.on ? on : off).add(l);
        }
    }

    /** Charge la banque de sons ; null si l'audio n'est pas disponible (le jeu reste muet). */
    public static EngineSound create() {
        try (InputStream wav = EngineSound.class.getResourceAsStream("/trackfx/audio/engine-bank.wav");
             InputStream json = EngineSound.class.getResourceAsStream("/trackfx/audio/engine-bank.json")) {
            if (wav == null || json == null) return null;
            byte[] b = wav.readAllBytes();
            int pos = 12, dataStart = -1, dataLen = 0;
            while (pos + 8 <= b.length) {
                String id = new String(b, pos, 4, StandardCharsets.US_ASCII);
                int len = (b[pos + 4] & 0xff) | (b[pos + 5] & 0xff) << 8 | (b[pos + 6] & 0xff) << 16 | (b[pos + 7] & 0xff) << 24;
                if (id.equals("data")) { dataStart = pos + 8; dataLen = Math.min(len, b.length - pos - 8); break; }
                pos += 8 + len + (len & 1);
            }
            if (dataStart < 0) return null;
            short[] pcm = new short[dataLen / 2];
            for (int k = 0; k < pcm.length; k++) pcm[k] = (short) ((b[dataStart + 2 * k] & 0xff) | (b[dataStart + 2 * k + 1] << 8));
            EngineSound s = new EngineSound(pcm, Json.obj(Json.parse(new String(json.readAllBytes(), StandardCharsets.UTF_8))));
            AudioFormat fmt = new AudioFormat(RATE, 16, 1, true, false);
            s.line = AudioSystem.getSourceDataLine(fmt);
            s.line.open(fmt, BLOCK * 2 * 6);
            return s;
        } catch (Exception e) {
            System.err.println("Son indisponible : " + e.getMessage());
            return null;
        }
    }

    public void start() {
        if (running) return;
        running = true;
        line.start();
        thread = new Thread(this, "trackfx-audio");
        thread.setDaemon(true);
        thread.start();
    }

    public void stop() {
        running = false;
        if (thread != null) {
            try { thread.join(300); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
        line.stop();
        line.flush();
    }

    public void close() {
        stop();
        line.close();
    }

    /** Régime (tr/min), charge (0 lever de pied .. 1 pleine charge), glisse des pneus (m/s), volume. */
    public void set(double rpmValue, double loadValue, double slipValue, double volume, boolean mute, boolean idleNow) {
        targetRpm = rpmValue;
        targetLoad = loadValue;
        targetSlip = slipValue;
        targetVolume = volume;
        muted = mute;
        idle = idleNow;
    }

    @Override
    public void run() {
        byte[] out = new byte[BLOCK * 2];
        while (running) {
            for (int k = 0; k < BLOCK; k++) {
                // Lissage par échantillon (constantes de temps courtes).
                rpm += (targetRpm - rpm) * 0.0016;
                load += (targetLoad - load) * 0.0009;
                slip += (targetSlip - slip) * 0.002;
                double tv = muted ? 0 : targetVolume;
                vol += (tv - vol) * 0.001;
                double engine = mixSet(on, 0, load) + mixSet(off, 6, 1 - load);
                double idleGain = idle ? 0.55 : 1;
                // Crissement : bruit filtré, modulé par la glisse latérale.
                seed = seed * 6364136223846793005L + 1442695040888963407L;
                double white = ((seed >>> 33) / (double) (1L << 31)) - 0.5;
                noiseState += (white - noiseState) * 0.35;
                double squeal = Math.max(0, Math.min(1, (slip - 1.5) / 5)) * (0.5 * noiseState + 0.12 * Math.sin(phase[0] * 0.031));
                double v = (engine * idleGain * 0.9 + squeal * 0.5) * vol;
                int s = (int) Math.max(-32767, Math.min(32767, v * 32767));
                out[2 * k] = (byte) s;
                out[2 * k + 1] = (byte) (s >> 8);
            }
            line.write(out, 0, out.length);
        }
    }

    /** Mélange les deux boucles qui encadrent le régime, chacune décalée en hauteur pour coller au régime. */
    private double mixSet(List<Loop> set, int phaseBase, double gain) {
        if (gain < 0.002 || set.isEmpty()) {
            // Les boucles inaudibles avancent quand même (pas de clic quand elles reviennent).
            for (int k = 0; k < set.size(); k++) advance(set.get(k), phaseBase + k);
            return 0;
        }
        int hi = 0;
        while (hi < set.size() && set.get(hi).rpm < rpm) hi++;
        int lo = Math.max(0, hi - 1);
        hi = Math.min(set.size() - 1, hi);
        double w = lo == hi ? 1 : (rpm - set.get(lo).rpm) / (set.get(hi).rpm - set.get(lo).rpm);
        w = Math.max(0, Math.min(1, w));
        double acc = 0;
        for (int k = 0; k < set.size(); k++) {
            Loop l = set.get(k);
            double s = sample(l, phaseBase + k);
            if (k == lo) acc += s * (lo == hi ? 1 : 1 - w);
            if (k == hi && hi != lo) acc += s * w;
        }
        return acc * gain;
    }

    private double sample(Loop l, int slot) {
        double p = phase[slot];
        int i = (int) p;
        double f = p - i;
        int a = l.start + i, b = l.start + (i + 1 < l.length ? i + 1 : 0);
        double s = (pcm[a] * (1 - f) + pcm[b] * f) / 32768.0;
        advance(l, slot);
        return s;
    }

    private void advance(Loop l, int slot) {
        double rate = Math.max(0.45, Math.min(1.6, rpm / l.rpm));
        double p = phase[slot] + rate;
        if (p >= l.length) p -= l.length;
        phase[slot] = p;
    }
}
