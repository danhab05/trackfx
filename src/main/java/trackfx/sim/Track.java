package trackfx.sim;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Modèle du circuit pendant la simulation : une boucle fermée avec hauteur, largeur et rails par échantillon. */
public final class Track {
    public static final int SURFACE_ROAD = 0, SURFACE_GRASS = 1, SURFACE_GRAVEL = 2;
    public static final int RUNOFF_CELLS = 96;
    /** Un rail du circuit est ouvert à moins de cette distance (m) du bord d'une échappatoire. */
    public static final double ESCAPE_OPEN_MARGIN = 0.3;

    /** Position projetée sur l'axe. */
    public static final class Pos {
        /** Segment (de l'échantillon seg à seg + 1). */
        public int seg;
        /** Position le long du segment, 0..1. */
        public double u;
        /** Distance signée à l'axe, positive à droite du sens de course. */
        public double lateral;
        /** Hauteur de la chaussée. */
        public double y;
        /** Distance de l'axe aux rails gauche / droit à cet endroit. */
        public double left, right;

        public void copyFrom(Pos o) { seg = o.seg; u = o.u; lateral = o.lateral; y = o.y; left = o.left; right = o.right; }
    }

    /** Échappatoire (ou voie des stands) : une polyligne roulable. */
    public static final class Escape {
        public final double[] x, y, z;
        public final double halfWidth;
        public final boolean pit;
        /** Contourne une partie du circuit (chicane) : l'emprunter annule le tour. */
        public final boolean cut;

        Escape(double[] x, double[] y, double[] z, double halfWidth, boolean pit, boolean cut) {
            this.x = x; this.y = y; this.z = z; this.halfWidth = halfWidth; this.pit = pit; this.cut = cut;
        }
    }

    /** Résultat d'une requête sur une échappatoire : distance à l'axe, direction unitaire qui s'en éloigne, hauteur. */
    public static final class EscapeHit { public double d, nx, nz, y; }

    public final TrackFile data;
    public final int n;
    public final double[] px, py, pz, hw, ll, lr;
    /** Direction unitaire du segment i (vers i + 1). */
    public final double[] tx, tz, segLen;
    /** Abscisse curviligne à chaque échantillon. */
    public final double[] s;
    public final double length;
    public final List<Escape> escapes = new ArrayList<>();
    public final boolean permanent, trackLimits;
    public final Double setupDrag, setupGripAero;
    public final double surfaceGrip, pitLimit;
    private final byte[] runoffL, runoffR;
    private final EscapeHit openHit = new EscapeHit();

    public Track(TrackFile data) {
        this.data = data;
        n = data.sampleCount();
        px = new double[n]; py = new double[n]; pz = new double[n];
        hw = data.halfWidth.clone();
        ll = data.limitLeft.clone();
        lr = data.limitRight.clone();
        for (int i = 0; i < n; i++) {
            px[i] = data.points[i * 3];
            py[i] = data.points[i * 3 + 1];
            pz[i] = data.points[i * 3 + 2];
        }
        tx = new double[n]; tz = new double[n]; segLen = new double[n]; s = new double[n];
        double acc = 0;
        for (int i = 0; i < n; i++) {
            int j = i + 1 == n ? 0 : i + 1;
            double dx = px[j] - px[i], dz = pz[j] - pz[i];
            double len = Math.sqrt(dx * dx + dz * dz);
            segLen[i] = len;
            tx[i] = dx / len;
            tz[i] = dz / len;
            s[i] = acc;
            acc += len;
        }
        length = acc;
        permanent = data.permanent;
        trackLimits = permanent || data.trackLimits;
        setupDrag = data.setupDrag;
        setupGripAero = data.setupGripAero;
        surfaceGrip = data.setupGrip != null ? data.setupGrip : 1;
        pitLimit = data.pitLimitKmh / 3.6;
        if (data.runoffLeft != null) {
            runoffL = decodeRunoff(data.runoffLeft, n, false);
            runoffR = decodeRunoff(data.runoffRight, n, false);
        } else {
            runoffL = runoffR = null;
        }
        for (TrackFile.EscapeData e : data.escapes) {
            int m = e.points.length / 3;
            double[] x = new double[m], y = new double[m], z = new double[m];
            for (int k = 0; k < m; k++) { x[k] = e.points[k * 3]; y[k] = e.points[k * 3 + 1]; z[k] = e.points[k * 3 + 2]; }
            escapes.add(new Escape(x, y, z, e.halfWidth, e.pit, e.cut));
        }
    }

    private static final Pattern RUN = Pattern.compile("([argpwb])(\\d+)");

    /**
     * Développe les dégagements codés ("a3g12") en RUNOFF_CELLS cases de 1 m par échantillon. Avec {@code look},
     * les codes visuels (0 asphalte, 1 herbe, 2 gravier, 3 peinture rouge, 4 blanche, 5 bleue) ; sinon les surfaces
     * physiques (SURFACE_*).
     */
    public static byte[] decodeRunoff(String[] rle, int n, boolean look) {
        byte[] out = new byte[n * RUNOFF_CELLS];
        for (int i = 0; i < n; i++) {
            int c = 0;
            byte last = SURFACE_ROAD;
            String str = i < rle.length && rle[i] != null ? rle[i] : "";
            Matcher m = RUN.matcher(str);
            while (m.find()) {
                last = code(m.group(1).charAt(0), look);
                int cnt = Integer.parseInt(m.group(2));
                for (int k = 0; k < cnt && c < RUNOFF_CELLS; k++) out[i * RUNOFF_CELLS + c++] = last;
            }
            while (c < RUNOFF_CELLS) out[i * RUNOFF_CELLS + c++] = last;
        }
        return out;
    }

    private static byte code(char ch, boolean look) {
        if (look) {
            return switch (ch) { case 'r' -> 1; case 'g' -> 2; case 'p' -> 3; case 'w' -> 4; case 'b' -> 5; default -> 0; };
        }
        return switch (ch) { case 'r' -> SURFACE_GRASS; case 'g' -> SURFACE_GRAVEL; default -> SURFACE_ROAD; };
    }

    /** Distance de (x, z) à l'axe d'une échappatoire, avec le vecteur unitaire qui s'en éloigne. */
    public EscapeHit escapeDistance(Escape e, double x, double z, EscapeHit out) {
        double best = Double.POSITIVE_INFINITY, bx = 0, bz = 0, by = 0;
        for (int k = 0; k + 1 < e.x.length; k++) {
            double ax = e.x[k], az = e.z[k], vx = e.x[k + 1] - ax, vz = e.z[k + 1] - az;
            double l2 = vx * vx + vz * vz;
            double t = ((x - ax) * vx + (z - az) * vz) / l2;
            if (t < 0) t = 0; else if (t > 1) t = 1;
            double qx = ax + vx * t, qz = az + vz * t;
            double d2 = (x - qx) * (x - qx) + (z - qz) * (z - qz);
            if (d2 < best) { best = d2; bx = qx; bz = qz; by = e.y[k] + (e.y[k + 1] - e.y[k]) * t; }
        }
        double d = Math.sqrt(best);
        out.d = d;
        out.nx = d > 1e-9 ? (x - bx) / d : 0;
        out.nz = d > 1e-9 ? (z - bz) / d : 0;
        out.y = by;
        return out;
    }

    /** Sur une échappatoire (ou, avec pit, la voie des stands) en (x, z), ou à moins de ESCAPE_OPEN_MARGIN de son bord. */
    public boolean onEscape(double x, double z, boolean pit) {
        for (Escape e : escapes) {
            if (!pit && e.pit) continue;
            if (escapeDistance(e, x, z, openHit).d < e.halfWidth + ESCAPE_OPEN_MARGIN) return true;
        }
        return false;
    }

    /** Surface sous un point au-delà du bord de la chaussée (SURFACE_ROAD sur la chaussée). */
    public int surfaceAt(int seg, double lateral) {
        double edge = (lateral < 0 ? -lateral : lateral) - hw[seg];
        byte[] cells = lateral < 0 ? runoffL : runoffR;
        if (edge <= 0 || cells == null) return SURFACE_ROAD;
        int c = (int) Math.floor(edge);
        if (c >= RUNOFF_CELLS) c = RUNOFF_CELLS - 1;
        return cells[seg * RUNOFF_CELLS + c];
    }

    public int next(int i) { return i + 1 == n ? 0 : i + 1; }

    /** Distance en échantillons de a vers b en avançant sur la boucle. */
    public int delta(int a, int b) { int d = b - a; return d < 0 ? d + n : d; }

    public Pos locate(double x, double z, int hint, Pos out) { return locate(x, z, hint, out, 6); }

    /** Projette (x, z) sur l'axe en cherchant autour du segment indice. */
    public Pos locate(double x, double z, int hint, Pos out, int window) {
        int best = hint;
        double bestD = Double.POSITIVE_INFINITY, bestU = 0;
        for (int k = -window; k <= window; k++) {
            int i = hint + k;
            if (i < 0) i += n; else if (i >= n) i -= n;
            double len = segLen[i];
            double rx = x - px[i], rz = z - pz[i];
            double t = (rx * tx[i] + rz * tz[i]) / len;
            if (t < 0) t = 0; else if (t > 1) t = 1;
            double ex = rx - tx[i] * len * t, ez = rz - tz[i] * len * t;
            double d = ex * ex + ez * ez;
            if (d < bestD) { bestD = d; best = i; bestU = t; }
        }
        return fill(x, z, best, bestU, out);
    }

    /** Projection sur toute la boucle (initialisation, téléportation). */
    public Pos locateGlobal(double x, double z, Pos out) {
        int best = 0;
        double bestD = Double.POSITIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            double dx = x - px[i], dz = z - pz[i];
            double d = dx * dx + dz * dz;
            if (d < bestD) { bestD = d; best = i; }
        }
        return locate(x, z, best, out, 3);
    }

    private Pos fill(double x, double z, int i, double u, Pos out) {
        int j = next(i);
        out.seg = i;
        out.u = u;
        // Normale à droite du sens de course (x est, z sud, y haut) : (-tz, tx).
        out.lateral = (x - px[i]) * -tz[i] + (z - pz[i]) * tx[i];
        out.y = py[i] + (py[j] - py[i]) * u;
        out.left = ll[i] + (ll[j] - ll[i]) * u;
        out.right = lr[i] + (lr[j] - lr[i]) * u;
        return out;
    }

    /** Pente de la route (dy/ds) du segment i. */
    public double slope(int i) { return (py[next(i)] - py[i]) / segLen[i]; }
}
