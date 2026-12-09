package trackfx.sim;

import java.util.Map;
import java.util.WeakHashMap;

import trackfx.util.DMath;

/**
 * Trajectoire idéale d'un circuit (courbure minimale dans la chaussée) et profil de vitesse tiré du modèle de la
 * voiture. Sert à l'affichage de la trajectoire et au départ lancé. Déterministe (+ - * / sqrt seulement).
 */
public final class RacingLine {
    /** Position de la trajectoire à chaque échantillon. */
    public final double[] x, z;
    /** Décalage latéral par rapport à l'axe (positif à droite). */
    public final double[] offset;
    /** Courbure signée (1/m, positive quand elle tourne à droite). */
    public final double[] curvature;
    /** Longueur de i à i + 1. */
    public final double[] ds;
    /** Vitesse cible (m/s) du tour idéal. */
    public double[] speed;
    /** Temps du tour idéal (s). */
    public double lapTime;

    private RacingLine(double[] x, double[] z, double[] offset, double[] curvature, double[] ds) {
        this.x = x; this.z = z; this.offset = offset; this.curvature = curvature; this.ds = ds;
    }

    private static final Map<Track, RacingLine> CACHE = new WeakHashMap<>();
    /** Rayon le plus serré gardé sur la trajectoire (m). */
    private static final double MIN_RADIUS = 11.5;

    public static synchronized RacingLine of(Track track) {
        return CACHE.computeIfAbsent(track, RacingLine::compute);
    }

    private static RacingLine compute(Track track) {
        final int n = track.n;
        final double[] off = new double[n];
        final double[] limL = new double[n], limR = new double[n];
        for (int i = 0; i < n; i++) limL[i] = limR[i] = Math.max(0, track.hw[i] - Car.HALF_WIDTH - 0.35);
        final double[] Dx = new double[n], Dz = new double[n];

        Descender d = new Descender(track, off, limL, limR, Dx, Dz);
        d.descend(16, 900, 0.02, null);
        d.descend(8, 900, 0.04, null);
        d.descend(4, 900, 0.06, null);
        d.descend(2, 600, 0.06, null);

        // Épingles : là où la trajectoire est plus serrée que MIN_RADIUS, on l'éloigne du bord intérieur.
        byte[] mask = new byte[n];
        for (int round = 0; round < 10; round++) {
            boolean any = false;
            java.util.Arrays.fill(mask, (byte) 0);
            for (int i = 0; i < n; i++) {
                int a = (i - 6 + n) % n, b = (i + 6) % n;
                if (circleCurvature(d.X(a), d.Z(a), d.X(i), d.Z(i), d.X(b), d.Z(b)) <= 1 / MIN_RADIUS) continue;
                any = true;
                boolean right = (d.X(a) - 2 * d.X(i) + d.X(b)) * d.nx(i) + (d.Z(a) - 2 * d.Z(i) + d.Z(b)) * d.nz(i) > 0;
                for (int dd = -12; dd <= 12; dd++) {
                    int k = (i + dd + n) % n;
                    double w = 0.6 * (1 - (dd < 0 ? -dd : dd) / 13.0);
                    double full = Math.max(0, track.hw[k] - Car.HALF_WIDTH - 0.35);
                    if (right) limR[k] = Math.max(-0.5 * full, Math.min(limR[k], full - w * (round + 1)));
                    else limL[k] = Math.max(-0.5 * full, Math.min(limL[k], full - w * (round + 1)));
                }
                for (int dd = -60; dd <= 60; dd++) mask[(i + dd + n) % n] = 1;
            }
            if (!any) break;
            for (int i = 0; i < n; i++) if (mask[i] != 0) off[i] = off[i] < -limL[i] ? -limL[i] : off[i] > limR[i] ? limR[i] : off[i];
            d.descend(4, 300, 0.06, mask);
            d.descend(2, 300, 0.06, mask);
        }
        double[] x = new double[n], z = new double[n];
        for (int i = 0; i < n; i++) { x[i] = d.X(i); z[i] = d.Z(i); }
        double[] curvature = new double[n], ds = new double[n];
        for (int i = 0; i < n; i++) {
            int a = (i - 6 + n) % n, c = (i + 6) % n;
            double k = circleCurvature(x[a], z[a], x[i], z[i], x[c], z[c]);
            double turn = (x[a] - 2 * x[i] + x[c]) * d.nx(i) + (z[a] - 2 * z[i] + z[c]) * d.nz(i);
            curvature[i] = turn >= 0 ? k : -k;
            int j = (i + 1) % n;
            double dx = x[j] - x[i], dz = z[j] - z[i];
            ds[i] = Math.max(0.2, Math.sqrt(dx * dx + dz * dz));
        }
        RacingLine line = new RacingLine(x, z, off, curvature, ds);
        line.speed = speedProfile(track, line, 1, 1, false);
        line.lapTime = lapTimeOf(line, line.speed);
        return line;
    }

    /** Descente de gradient multi-échelle sur l'énergie de flexion, bornée à la chaussée. */
    private static final class Descender {
        final Track t;
        final double[] off, limL, limR, Dx, Dz;
        final int n;

        Descender(Track t, double[] off, double[] limL, double[] limR, double[] Dx, double[] Dz) {
            this.t = t; this.off = off; this.limL = limL; this.limR = limR; this.Dx = Dx; this.Dz = Dz; this.n = t.n;
        }

        double nx(int i) { return -t.tz[i]; }
        double nz(int i) { return t.tx[i]; }
        double X(int i) { return t.px[i] + nx(i) * off[i]; }
        double Z(int i) { return t.pz[i] + nz(i) * off[i]; }

        void descend(int K, int iters, double step, byte[] mask) {
            for (int it = 0; it < iters; it++) {
                for (int i = 0; i < n; i++) {
                    if (mask != null && mask[i] == 0) continue;
                    int a = i - K < 0 ? i - K + n : i - K, b = i + K >= n ? i + K - n : i + K;
                    Dx[i] = X(a) - 2 * X(i) + X(b);
                    Dz[i] = Z(a) - 2 * Z(i) + Z(b);
                }
                for (int i = 0; i < n; i++) {
                    if (mask != null && mask[i] == 0) continue;
                    int a = i - K < 0 ? i - K + n : i - K, b = i + K >= n ? i + K - n : i + K;
                    double gx = Dx[a] - 2 * Dx[i] + Dx[b], gz = Dz[a] - 2 * Dz[i] + Dz[b];
                    double o = off[i] - step * (gx * nx(i) + gz * nz(i));
                    off[i] = o < -limL[i] ? -limL[i] : o > limR[i] ? limR[i] : o;
                }
            }
        }
    }

    /** Courbure (1/m) du cercle passant par trois points. */
    public static double circleCurvature(double ax, double az, double bx, double bz, double cx, double cz) {
        double ab = Math.sqrt((bx - ax) * (bx - ax) + (bz - az) * (bz - az));
        double bc = Math.sqrt((cx - bx) * (cx - bx) + (cz - bz) * (cz - bz));
        double ca = Math.sqrt((ax - cx) * (ax - cx) + (az - cz) * (az - cz));
        double cross = (bx - ax) * (cz - az) - (bz - az) * (cx - ax);
        double p = ab * bc * ca;
        return p > 1e-9 ? (2 * (cross < 0 ? -cross : cross)) / p : 0;
    }

    public static double lapTimeOf(RacingLine line, double[] v) {
        int n = v.length;
        double t = 0;
        for (int i = 0; i < n; i++) t += line.ds[i] / ((v[i] + v[(i + 1) % n]) / 2);
        return t;
    }

    /** Profil de vitesse le long de la trajectoire pour un pilote utilisant la fraction donnée des limites. */
    public static double[] speedProfile(Track track, RacingLine line, double limGrip, double limBrake, boolean steering) {
        int n = track.n;
        double sg = track.surfaceGrip;
        double grip = Car.GRIP * limGrip * sg;
        double gripAero = (track.setupGripAero != null ? track.setupGripAero : Car.GRIP_AERO) * limGrip * sg;
        double drag = track.setupDrag != null ? track.setupDrag : Car.DRAG;
        double[] v = new double[n];
        double[] ds = line.ds;
        for (int i = 0; i < n; i++) {
            double k = line.curvature[i] < 0 ? -line.curvature[i] : line.curvature[i];
            double r = k > 1e-9 ? 1 / k : 1e9, d = 1 - gripAero * r;
            double s = d <= 0.02 ? 120 : Math.min(120, Math.sqrt((grip * r) / d));
            if (steering && k > 1e-9) {
                double need = DMath.atanSmall(k * Car.WHEELBASE);
                double vs = need > 1e-9 ? Car.STEER_SPEED_FALLOFF * ((0.97 * Car.MAX_STEER) / need - 1) : 120;
                if (vs < s) s = vs < 4 ? 4 : vs;
            }
            v[i] = s;
        }
        for (int pass = 0; pass < 3; pass++) {
            for (int k = 0; k < 2 * n; k++) { // accélération
                int i = k % n, j = (i + 1) % n;
                double s = Math.max(1, v[i]);
                double acc = Math.min(Car.TRACTION * sg, Car.POWER / s) - drag * s * s - Car.ROLLING - Car.GRAVITY * track.slope(i);
                v[j] = Math.min(v[j], Math.sqrt(Math.max(0, v[i] * v[i] + 2 * acc * ds[i])));
            }
            for (int k = 2 * n; k > 0; k--) { // freinage
                int j = k % n, i = (j - 1 + n) % n;
                double s = v[j];
                double dec = (Car.BRAKE + Car.BRAKE_AERO * s * s) * limBrake * sg + drag * s * s + Car.ROLLING + Car.GRAVITY * track.slope(i);
                v[i] = Math.min(v[i], Math.sqrt(v[j] * v[j] + 2 * Math.max(1, dec) * ds[i]));
            }
        }
        return v;
    }
}
