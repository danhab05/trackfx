package trackfx.render;

import java.util.Random;

import javafx.scene.paint.Color;
import trackfx.data.SceneData;
import trackfx.render.MeshBuilder.V;
import trackfx.sim.RacingLine;
import trackfx.sim.Track;

/**
 * Géométrie du circuit : chaussée, lignes, vibreurs, dégagements, rails (murs, glissières, pneus), grillages, tunnel,
 * tribunes, passerelles, portique de départ, stands, échappatoires et trajectoire idéale.
 */
public final class TrackView {
    private final Track track;
    private final SceneData scene;
    private final Layers L;
    private final int n;
    private final double[] px, py, pz, hw;
    /** Repère lissé par échantillon : tangente et normale droite. */
    final double[] tx, tz, rx, rz, curvature;
    final boolean[] covered;
    final double[] drawnL, drawnR;
    private final Random rnd = new Random(3);

    static final Color ASPHALT_RUNOFF = Color.web("#5b6068"), LINE = Color.web("#eef0f2"), KERB_RED = Color.web("#d42a2a"),
            KERB_WHITE = Color.web("#f2f2f2"), CONCRETE = Color.web("#d9d6cf"), CONCRETE_TOP = Color.web("#a9a69f"),
            METAL = Color.web("#a8adb3"), POST = Color.web("#4b5058"), TYRE = Color.web("#1d1f22");
    private static final double LO = 0.45, LI = 0.7;
    /** Une répétition de la texture d'asphalte tous les 16 m (voir Textures.asphalt). */
    static final double ASPHALT_TILE = 16;

    public TrackView(Track track, SceneData scene, Layers layers) {
        this.track = track;
        this.scene = scene;
        this.L = layers;
        n = track.n;
        px = track.px; py = track.py; pz = track.pz; hw = track.hw;
        tx = new double[n]; tz = new double[n]; rx = new double[n]; rz = new double[n]; curvature = new double[n];
        covered = new boolean[n];
        for (int i = 0; i < n; i++) {
            int a = (i - 1 + n) % n, b = (i + 1) % n;
            double dx = px[b] - px[a], dz = pz[b] - pz[a], l = Math.hypot(dx, dz);
            dx /= l; dz /= l;
            tx[i] = dx; tz[i] = dz; rx[i] = -dz; rz[i] = dx;
        }
        for (int i = 0; i < n; i++) {
            int a = (i - 6 + n) % n, b = (i + 6) % n;
            curvature[i] = (tx[a] * tz[b] - tz[a] * tx[b]) / 12;
        }
        for (int[] t : track.data.tunnels) for (int i = t[0]; i != (t[1] + 1) % n; i = (i + 1) % n) covered[i] = true;
        drawnL = new double[n];
        drawnR = new double[n];
        Track.Pos tl = new Track.Pos();
        for (int i = 0; i < n; i++) {
            int h = (i + n - 1) % n;
            drawnL[i] = ownLimit(i, -1, Math.max(hw[i], Math.min(track.ll[i], Math.min(foldAt(h, -1), foldAt(i, -1)))), tl);
            drawnR[i] = ownLimit(i, 1, Math.max(hw[i], Math.min(track.lr[i], Math.min(foldAt(h, 1), foldAt(i, 1)))), tl);
        }
    }

    V at(int i, double lateral, double dy) { return new V(px[i] + rx[i] * lateral, py[i] + dy, pz[i] + rz[i] * lateral); }

    double limit(int i, int s) { return s < 0 ? drawnL[i] : drawnR[i]; }

    /** À l'intérieur d'un virage serré, coupe le dégagement avant qu'il ne se replie sur lui-même. */
    private double foldAt(int i, int s) {
        int j = (i + 1) % n;
        double ttx = px[j] - px[i], ttz = pz[j] - pz[i];
        double dn = s * ((rx[j] - rx[i]) * ttx + (rz[j] - rz[i]) * ttz);
        return dn < 0 ? (0.8 * (ttx * ttx + ttz * ttz)) / -dn : Double.POSITIVE_INFINITY;
    }

    private boolean own(int i, double lat, Track.Pos tl) {
        V p = at(i, lat, 0);
        track.locateGlobal(p.x(), p.z(), tl);
        int d = Math.abs(tl.seg - i);
        return Math.min(d, n - d) <= 3;
    }

    private double ownLimit(int i, int s, double lim, Track.Pos tl) {
        if (lim <= hw[i] || own(i, s * lim, tl)) return lim;
        double a = hw[i], b = lim;
        for (int it = 0; it < 12; it++) {
            double m = (a + b) / 2;
            if (own(i, s * m, tl)) a = m; else b = m;
        }
        return a;
    }

    private int delta(int a, int b) { return Math.floorMod(b - a, n); }

    private boolean inRange(int i, int a, int b) { return delta(a, i) <= delta(a, b); }

    public void build() {
        road();
        kerbs();
        barriers();
        tunnels();
        startLine();
        grandstands();
        bridges();
        escapes();
        pitGarages();
        retaining();
        racingLine();
        rubber();
        tones();
        stains();
    }

    // ------------------------------------------------------------------ chaussée et dégagements
    private void road() {
        MeshBuilder road = L.asphalt, pal = L.pal;
        byte[] look = null, lookR = null;
        if (track.permanent && track.data.runoffLeft != null) {
            look = Track.decodeRunoff(track.data.runoffLeft, n, true);
            lookR = Track.decodeRunoff(track.data.runoffRight, n, true);
        }
        Color paved = Color.web("#868b92"), gravel = Color.web("#a3998a"), grassA = Color.web("#557d3a"), grassB = Color.web("#527a38"),
                paintRed = Color.web("#c4222b"), paintWhite = Color.web("#e9eaec"), paintBlue = Color.web("#23427e"), paintBlue2 = Color.web("#2f5aa0");
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float s0 = (float) (track.s[i] / ASPHALT_TILE), s1 = (float) ((track.s[i] + track.segLen[i]) / ASPHALT_TILE);
            // Asphalte de bord à bord, texturé dans le repère du circuit.
            road.quadUV(at(i, -hw[i], 0.02), at(i, hw[i], 0.02), at(j, hw[j], 0.02), at(j, -hw[j], 0.02),
                    (float) (-hw[i] / ASPHALT_TILE), s0, (float) (hw[i] / ASPHALT_TILE), s1, MeshBuilder.UP);
            // Lignes blanches de bord : peinture usée (texture Textures.paint, 8 m le long).
            float p0 = (float) (track.s[i] / 8), p1 = (float) ((track.s[i] + track.segLen[i]) / 8);
            for (int s = -1; s <= 1; s += 2) {
                L.paint.quadUV(at(i, s * (hw[i] - LI), 0.032), at(i, s * (hw[i] - LO), 0.032), at(j, s * (hw[j] - LO), 0.032), at(j, s * (hw[j] - LI), 0.032),
                        0, p0, 1, p1, MeshBuilder.UP);
            }
            // Ligne médiane pointillée (route ouverte en ville).
            if (!track.permanent && !covered[i] && Math.floor(track.s[i] / 4) % 3 == 0) {
                L.paint.quadUV(at(i, -0.08, 0.032), at(i, 0.08, 0.032), at(j, 0.08, 0.032), at(j, -0.08, 0.032), 0, p0, 1, p1, MeshBuilder.UP);
            }
            // Dégagements.
            for (int s = -1; s <= 1; s += 2) {
                double Li = limit(i, s), Lj = limit(j, s);
                if (look == null) {
                    // En ville : le même asphalte jusqu'au rail, plus poussiéreux hors trajectoire.
                    if (Li > hw[i] + 0.05) road.quadUV(at(i, s * hw[i], 0.02), at(i, s * Li, 0.02), at(j, s * Lj, 0.02), at(j, s * hw[j], 0.02),
                            (float) (s * hw[i] / ASPHALT_TILE), s0, (float) (s * Li / ASPHALT_TILE), s1, MeshBuilder.UP);
                    if (!covered[i]) {
                        double di = Math.max(Li, hw[i]), dj = Math.max(Lj, hw[j]);
                        float d0 = (float) (track.s[i] / 16), d1 = (float) ((track.s[i] + track.segLen[i]) / 16);
                        L.dust.quadUV(at(i, s * (hw[i] - 1.3), 0.027), at(i, s * di, 0.027), at(j, s * dj, 0.027), at(j, s * (hw[j] - 1.3), 0.027),
                                0, d0, 1, d1, MeshBuilder.UP);
                    }
                    continue;
                }
                byte[] cells = s < 0 ? look : lookR;
                int o = 0;
                while (hw[i] + o < Li) {
                    int kind = cells[i * Track.RUNOFF_CELLS + Math.min(Track.RUNOFF_CELLS - 1, o)];
                    int e = o + 1;
                    while (hw[i] + e < Li && cells[i * Track.RUNOFF_CELLS + Math.min(Track.RUNOFF_CELLS - 1, e)] == kind) e++;
                    double a0 = hw[i] + o, a1 = Math.min(Li, hw[i] + e), b0 = Math.min(Lj, hw[j] + o), b1 = Math.min(Lj, hw[j] + e);
                    Color col = switch (kind) {
                        case 1 -> Math.floor(track.s[i] / 6) % 2 == 0 ? grassA : grassB;
                        case 2 -> gravel.deriveColor(0, 1, 0.9 + 0.15 * (((i * 7919 + o * 104729) % 97) / 97.0), 1);
                        case 3 -> paintRed;
                        case 4 -> paintWhite;
                        case 5 -> Math.floor(track.s[i] / 4) % 3 == 0 ? paintBlue2 : paintBlue;
                        default -> paved;
                    };
                    double y = kind == 1 || kind == 2 ? 0.012 : 0.015;
                    pal.quad(at(i, s * a0, y), at(i, s * a1, y), at(j, s * b1, y), at(j, s * b0, y), col, MeshBuilder.UP);
                    o = e;
                }
            }
        }
    }

    // ------------------------------------------------------------------ vibreurs (intérieur des virages)
    private void kerbs() {
        byte[] side = new byte[n], ext = new byte[n];
        for (int i = 0; i < n; i++) if (Math.abs(curvature[i]) > 1 / 70.0) side[i] = (byte) (curvature[i] > 0 ? 1 : -1);
        for (int i = 0; i < n; i++) if (side[i] != 0) for (int k = -10; k <= 10; k++) {
            int m = (i + k + n) % n;
            if (ext[m] == 0) ext[m] = side[i];
        }
        for (int i = 0; i < n; i++) {
            if (ext[i] == 0 || covered[i]) continue;
            int j = (i + 1) % n;
            Color col = Math.floor(track.s[i] / 2.5) % 2 == 0 ? KERB_WHITE : KERB_RED;
            Color dirty = col.deriveColor(0, 1, 0.86, 1);
            int[] sides = Math.abs(curvature[i]) > 1 / 28.0 ? new int[]{ext[i], -ext[i]} : new int[]{ext[i]};
            for (int s : sides) {
                double kin = track.permanent ? LO : 1.2, kout = track.permanent ? 1.1 : 0;
                double a0 = s * (hw[i] + kout), a1 = s * (hw[i] - kin), b0 = s * (hw[j] + kout), b1 = s * (hw[j] - kin);
                double am = (a0 + a1) / 2, bm = (b0 + b1) / 2;
                V[] p = {at(i, a0, 0.06), at(i, am, 0.1), at(i, a1, 0.035), at(j, b1, 0.035), at(j, bm, 0.1), at(j, b0, 0.06)};
                L.pal.quad(p[1], p[0], p[5], p[4], col, MeshBuilder.UP);
                L.pal.quad(p[2], p[1], p[4], p[3], dirty, MeshBuilder.UP);
            }
        }
    }

    // ------------------------------------------------------------------ rails
    private void barriers() {
        int[] styleL = new int[n], styleR = new int[n];
        String[] brandL = new String[n], brandR = new String[n];
        boolean[] fenceL = new boolean[n], fenceR = new boolean[n];
        int def = track.permanent ? 1 : 0;
        java.util.Arrays.fill(styleL, def);
        java.util.Arrays.fill(styleR, def);
        for (SceneData.Range r : scene.barriers) {
            for (int i = r.from; ; i = (i + 1) % n) {
                if (r.side <= 0) { styleL[i] = (int) r.a; brandL[i] = r.brand; }
                if (r.side >= 0) { styleR[i] = (int) r.a; brandR[i] = r.brand; }
                if (i == r.to % n) break;
            }
        }
        for (SceneData.Range r : scene.fences) {
            for (int i = r.from; ; i = (i + 1) % n) {
                if (r.side <= 0) fenceL[i] = true;
                if (r.side >= 0) fenceR[i] = true;
                if (i == r.to % n) break;
            }
        }
        for (int s = -1; s <= 1; s += 2) {
            int[] style = s < 0 ? styleL : styleR;
            String[] brand = s < 0 ? brandL : brandR;
            boolean[] fence = s < 0 ? fenceL : fenceR;
            boolean[] open = new boolean[n];
            for (int i = 0; i < n; i++) {
                V p = at(i, s * limit(i, s), 0);
                open[i] = track.onEscape(p.x(), p.z(), false);
            }
            for (int i = 0; i < n; i++) {
                int j = (i + 1) % n;
                if (covered[i] || open[i] || open[j]) continue;
                double Li = limit(i, s), Lj = limit(j, s);
                V inward = new V(-s * rx[i], 0, -s * rz[i]);
                int st = style[i];
                double top = switch (st) { case 1 -> 0.8; case 2 -> 0.35; case 4 -> 0.8; default -> 1.0; };
                V a0 = at(i, s * Li, -0.6), b0 = at(j, s * Lj, -0.6), aT = at(i, s * Li, top), bT = at(j, s * Lj, top);
                V a1 = at(i, s * (Li + 0.45), top), b1 = at(j, s * (Lj + 0.45), top);
                V a2 = at(i, s * (Li + 0.45), -0.6), b2 = at(j, s * (Lj + 0.45), -0.6);
                V outward = inward.mul(-1);
                switch (st) {
                    case 1 -> { // glissière : poteaux et deux lisses
                        if (i % 4 == 0) L.pal.box(aT.x() + s * rx[i] * 0.2, py[i] - 0.6, aT.z() + s * rz[i] * 0.2, tx[i] * 0.08, tz[i] * 0.08, rx[i] * 0.08, rz[i] * 0.08, top + 0.55, POST, POST);
                        for (double[] rail : new double[][]{{0.4, 0.55}, {0.62, 0.78}}) {
                            L.pal.quad(at(i, s * Li, rail[0]), at(j, s * Lj, rail[0]), at(j, s * Lj, rail[1]), at(i, s * Li, rail[1]), METAL, inward);
                        }
                    }
                    case 2 -> { // îlot planté
                        Color green = Color.web("#4f7a3a");
                        L.pal.quad(a0, b0, bT, aT, KERB_WHITE, inward);
                        L.pal.quad(aT, bT, b1, a1, green, MeshBuilder.UP);
                    }
                    case 3 -> { // mur de pneus
                        L.pal.quad(a0, b0, bT, aT, Math.floor(track.s[i] / 1.2) % 2 == 0 ? TYRE : Color.web("#2a2d31"), inward);
                        L.pal.quad(at(i, s * Li, top - 0.18), at(j, s * Lj, top - 0.18), bT, aT, Math.floor(track.s[i] / 3) % 2 == 0 ? Color.web("#1d4fa8") : KERB_WHITE, inward);
                        L.pal.quad(aT, bT, b1, a1, TYRE, MeshBuilder.UP);
                    }
                    case 4 -> { // blocs plastiques rouges et blancs
                        Color c = Math.floor(track.s[i] / 2) % 2 == 0 ? KERB_RED : KERB_WHITE;
                        L.pal.quad(a0, b0, bT, aT, c, inward);
                        L.pal.quad(aT, bT, b1, a1, c.deriveColor(0, 1, 0.85, 1), MeshBuilder.UP);
                    }
                    default -> { // mur de béton, bannière côté piste
                        String br = brand[i];
                        if (br != null && !br.isEmpty()) {
                            MeshBuilder b = L.banners[Textures.bannerFor(br)];
                            // Le texte se lit de gauche à droite vu depuis la piste, des deux côtés.
                            float u0 = (float) (-s * track.s[i] / 8), u1 = (float) (-s * (track.s[i] + track.segLen[i]) / 8);
                            b.quadUV(at(i, s * (Li - 0.01), 0.05), at(j, s * (Lj - 0.01), 0.05), at(j, s * (Lj - 0.01), top), at(i, s * (Li - 0.01), top), u0, 1, u1, 0, inward);
                            L.pal.quad(a0, b0, at(j, s * Lj, 0.05), at(i, s * Li, 0.05), CONCRETE, inward);
                        } else {
                            L.pal.quad(a0, b0, bT, aT, CONCRETE, inward);
                        }
                        L.pal.quad(aT, bT, b1, a1, CONCRETE_TOP, MeshBuilder.UP);
                    }
                }
                if (st != 1) L.pal.quad(a2, b2, b1, a1, CONCRETE_TOP, outward);
                if (fence[i] || st == 3) {
                    double f0 = top, f1 = top + 3.2;
                    float u0 = (float) (track.s[i] / 2), u1 = (float) ((track.s[i] + track.segLen[i]) / 2);
                    L.fence.quadUV(at(i, s * (Li + 0.2), f0), at(j, s * (Lj + 0.2), f0), at(j, s * (Lj + 0.2), f1), at(i, s * (Li + 0.2), f1), u0, 1.6f, u1, 0, inward);
                    if (i % 5 == 0) {
                        V p = at(i, s * (Li + 0.25), 0);
                        L.pal.box(p.x(), py[i] + f0 - 0.2, p.z(), tx[i] * 0.06, tz[i] * 0.06, rx[i] * 0.06, rz[i] * 0.06, f1 - f0 + 0.3, POST, POST);
                    }
                    L.pal.quad(at(i, s * (Li + 0.2), f1), at(j, s * (Lj + 0.2), f1), at(j, s * (Lj + 0.2), f1 + 0.08), at(i, s * (Li + 0.2), f1 + 0.08), POST, inward);
                }
            }
        }
    }

    // ------------------------------------------------------------------ tunnel
    private void tunnels() {
        // Tunnel de Monaco : murs crème sous l'éclairage chaud des rampes, plafond clair (pas une voûte noire).
        Color wall = Color.web("#ddd2bc"), ceiling = Color.web("#8c877d"), outside = Color.web("#b9b3a6");
        for (int i = 0; i < n; i++) {
            if (!covered[i]) continue;
            int j = (i + 1) % n;
            double H = 6.2;
            for (int s = -1; s <= 1; s += 2) {
                double Li = Math.max(track.hw[i] + 1, limit(i, s)), Lj = Math.max(track.hw[j] + 1, limit(j, s));
                V inward = new V(-s * rx[i], 0, -s * rz[i]);
                L.pal.quad(at(i, s * Li, -0.5), at(j, s * Lj, -0.5), at(j, s * Lj, H), at(i, s * Li, H), wall.deriveColor(0, 1, (i / 6) % 2 == 0 ? 1 : 0.94, 1), inward);
                L.pal.quad(at(i, s * (Li + 1), -0.5), at(j, s * (Lj + 1), -0.5), at(j, s * (Lj + 1), H + 2), at(i, s * (Li + 1), H + 2), outside, inward.mul(-1));
                // Rampe de lumières au plafond.
                if ((i / 3) % 2 == 0) {
                    double l = Li - 1.2;
                    L.glow.quad(at(i, s * l, H - 0.05), at(i, s * (l - 0.35), H - 0.05), at(j, s * (l - 0.35), H - 0.05), at(j, s * l, H - 0.05), Color.WHITE, MeshBuilder.UP.mul(-1));
                }
            }
            double Li = Math.max(track.hw[i] + 2, limit(i, -1) + 1), Ri = Math.max(track.hw[i] + 2, limit(i, 1) + 1);
            double Lj = Math.max(track.hw[j] + 2, limit(j, -1) + 1), Rj = Math.max(track.hw[j] + 2, limit(j, 1) + 1);
            L.pal.quad(at(i, -Li, H), at(i, Ri, H), at(j, Rj, H), at(j, -Lj, H), ceiling, MeshBuilder.UP.mul(-1));
            L.pal.quad(at(i, -Li, H + 2), at(i, Ri, H + 2), at(j, Rj, H + 2), at(j, -Lj, H + 2), outside, MeshBuilder.UP);
        }
    }

    // ------------------------------------------------------------------ ligne de départ et portique
    private void startLine() {
        int i = 0, j = 1;
        double w = hw[0];
        int cells = (int) Math.round(2 * w / 0.5);
        for (int c = 0; c < cells; c++) {
            double l0 = -w + c * (2 * w / cells), l1 = -w + (c + 1) * (2 * w / cells);
            for (int r = 0; r < 2; r++) {
                double f0 = r * 0.5, f1 = (r + 1) * 0.5;
                V a = at(i, l0, 0.035).add(new V(tx[0] * f0, 0, tz[0] * f0)), b = at(i, l1, 0.035).add(new V(tx[0] * f0, 0, tz[0] * f0));
                V c2 = at(i, l1, 0.035).add(new V(tx[0] * f1, 0, tz[0] * f1)), d = at(i, l0, 0.035).add(new V(tx[0] * f1, 0, tz[0] * f1));
                L.pal.quad(a, b, c2, d, (c + r) % 2 == 0 ? Color.WHITE : Color.web("#141414"), MeshBuilder.UP);
            }
        }
        // Case de départ (pole) : la voiture part 8 m derrière la ligne.
        int g = Math.floorMod(n - (int) Math.round(track.data.gridOffset / (track.length / n)), n);
        int g2 = (g + 2) % n;
        L.pal.quad(at(g2, -1.3, 0.03), at(g2, 1.3, 0.03), at((g2 + 1) % n, 1.3, 0.03), at((g2 + 1) % n, -1.3, 0.03), LINE, MeshBuilder.UP);
        // Portique : deux poteaux, une poutre, cinq paires de feux.
        double Ll = Math.max(limit(0, -1), w + 1) + 0.6, Lr = Math.max(limit(0, 1), w + 1) + 0.6;
        Color gantry = Color.web("#2a2d33");
        for (double lat : new double[]{-Ll, Lr}) {
            V p = at(0, lat, 0);
            L.pal.box(p.x(), py[0] - 0.5, p.z(), tx[0] * 0.3, tz[0] * 0.3, rx[0] * 0.3, rz[0] * 0.3, 8, gantry, gantry);
        }
        V mid = at(0, (Lr - Ll) / 2, 0);
        L.pal.box(mid.x(), py[0] + 6.6, mid.z(), tx[0] * 0.5, tz[0] * 0.5, rx[0] * (Ll + Lr) / 2, rz[0] * (Ll + Lr) / 2, 1.2, gantry, gantry);
        for (int k = 0; k < 5; k++) {
            double lat = (k - 2) * 0.9;
            V c = at(0, lat, 7.2).add(new V(-tx[0] * 0.52, 0, -tz[0] * 0.52));
            for (int r = 0; r < 2; r++) {
                double yy = 6.85 + r * 0.42;
                V a = new V(c.x() - rx[0] * 0.15, py[0] + yy, c.z() - rz[0] * 0.15), b = new V(c.x() + rx[0] * 0.15, py[0] + yy, c.z() + rz[0] * 0.15);
                L.glow.quad(a, b, b.add(new V(0, 0.3, 0)), a.add(new V(0, 0.3, 0)), Color.web("#ff1a1a"), new V(-tx[0], 0, -tz[0]));
            }
        }
    }

    // ------------------------------------------------------------------ tribunes
    private void grandstands() {
        Color seats = Color.web("#3d4250"), wallC = Color.web("#c9c6bf"), roof = Color.web("#eceae4");
        for (SceneData.Range r : scene.grandstands) {
            int s = r.side >= 0 ? 1 : -1;
            int rows = (int) Math.max(4, Math.min(30, r.a));
            double gap = r.b > 0 ? r.b : 1.5;
            int len = delta(r.from, r.to);
            for (int k = 0; k < len; k += 2) {
                int i = (r.from + k) % n, j = (i + 2) % n;
                if (covered[i]) continue;
                double Li = limit(i, s) + gap, Lj = limit(j, s) + gap;
                V out = new V(s * rx[i], 0, s * rz[i]), in = out.mul(-1);
                L.pal.quad(at(i, s * Li, -0.5), at(j, s * Lj, -0.5), at(j, s * Lj, 1.2), at(i, s * Li, 1.2), wallC, in);
                float u0 = (float) (track.s[i] / 6), u1 = (float) ((track.s[i] + 2) / 6);
                for (int row = 0; row < rows; row++) {
                    double a0 = Li + 0.4 + row * 0.85, b0 = Lj + 0.4 + row * 0.85, y0 = 1.2 + row * 0.5, y1 = y0 + 0.5;
                    float v0 = (row % 4) * 0.25f, v1 = v0 + 0.25f;
                    L.crowd.quadUV(at(i, s * a0, y0), at(j, s * b0, y0), at(j, s * b0, y1), at(i, s * a0, y1), u0, v1, u1, v0, in);
                    L.pal.quad(at(i, s * a0, y1), at(j, s * b0, y1), at(j, s * (b0 + 0.85), y1), at(i, s * (a0 + 0.85), y1), seats, MeshBuilder.UP);
                }
                double back = 0.4 + rows * 0.85, yTop = 1.2 + rows * 0.5;
                L.pal.quad(at(i, s * (Li + back), -0.5), at(j, s * (Lj + back), -0.5), at(j, s * (Lj + back), yTop + 4), at(i, s * (Li + back), yTop + 4), wallC, out);
                L.pal.quad(at(i, s * (Li + 0.2), yTop + 4), at(j, s * (Lj + 0.2), yTop + 4), at(j, s * (Lj + back + 0.3), yTop + 4.4), at(i, s * (Li + back + 0.3), yTop + 4.4), roof, MeshBuilder.UP.mul(-1));
                if (k % 16 == 0) {
                    V p = at(i, s * (Li + 0.3), 0);
                    L.pal.box(p.x(), py[i] + 1, p.z(), tx[i] * 0.12, tz[i] * 0.12, rx[i] * 0.12, rz[i] * 0.12, yTop + 3.2, Color.web("#8e9196"), Color.web("#8e9196"));
                }
            }
        }
    }

    // ------------------------------------------------------------------ passerelles
    private void bridges() {
        Color deck = Color.web("#e4e1da"), pillar = Color.web("#b5b1a8");
        for (SceneData.Range r : scene.bridges) {
            int i = Math.floorMod(r.from, n);
            double Ll = Math.max(limit(i, -1), hw[i]) + 3, Lr = Math.max(limit(i, 1), hw[i]) + 3;
            V mid = at(i, (Lr - Ll) / 2, 0);
            double half = (Ll + Lr) / 2, y0 = py[i] + 6.4;
            L.pal.box(mid.x(), y0, mid.z(), tx[i] * 1.3, tz[i] * 1.3, rx[i] * half, rz[i] * half, 1.2, deck, deck);
            MeshBuilder b = L.banners[Textures.bannerFor(r.brand)];
            for (int f = -1; f <= 1; f += 2) {
                V o = new V(tx[i] * 1.32 * f, 0, tz[i] * 1.32 * f);
                V a = at(i, -Ll, 6.45).add(o), c = at(i, Lr, 6.45).add(o);
                float u1 = (float) ((Ll + Lr) / 8);
                if (f < 0) b.quadUV(a, c, c.add(new V(0, 1.1, 0)), a.add(new V(0, 1.1, 0)), 0, 1, u1, 0, o);
                else b.quadUV(c, a, a.add(new V(0, 1.1, 0)), c.add(new V(0, 1.1, 0)), 0, 1, u1, 0, o);
            }
            for (double lat : new double[]{-Ll + 0.6, Lr - 0.6}) {
                V p = at(i, lat, 0);
                L.pal.box(p.x(), py[i] - 1, p.z(), tx[i] * 0.5, tz[i] * 0.5, rx[i] * 0.5, rz[i] * 0.5, 7.5, pillar, pillar);
            }
        }
    }

    // ------------------------------------------------------------------ échappatoires et voie des stands
    private void escapes() {
        Track.EscapeHit hit = new Track.EscapeHit();
        Track.Pos tp = new Track.Pos();
        for (int k = 0; k < track.escapes.size(); k++) {
            Track.Escape e = track.escapes.get(k);
            String surface = track.data.escapes.get(k).surface;
            boolean flat = "kerb".equals(surface);
            double w = e.halfWidth, acc = 0;
            for (int p = 0; p + 1 < e.x.length; p++) {
                double ax = e.x[p], az = e.z[p], bx = e.x[p + 1], bz = e.z[p + 1];
                double len = Math.hypot(bx - ax, bz - az);
                if (len < 1e-6) continue;
                double dx = (bx - ax) / len, dz = (bz - az) / len, nx = -dz, nz = dx;
                int pieces = Math.max(1, (int) Math.ceil(len / 2));
                for (int q = 0; q < pieces; q++) {
                    double t0 = (double) q / pieces, t1 = (double) (q + 1) / pieces;
                    double ext = q == pieces - 1 && p + 2 < e.x.length ? 0.6 : 0;
                    double x0 = ax + (bx - ax) * t0, z0 = az + (bz - az) * t0, y0 = e.y[p] + (e.y[p + 1] - e.y[p]) * t0;
                    double x1 = ax + (bx - ax) * t1 + dx * ext, z1 = az + (bz - az) * t1 + dz * ext, y1 = e.y[p] + (e.y[p + 1] - e.y[p]) * t1;
                    V a = new V(x0 - nx * w, y0 + 0.005, z0 - nz * w), b = new V(x0 + nx * w, y0 + 0.005, z0 + nz * w);
                    V c = new V(x1 + nx * w, y1 + 0.005, z1 + nz * w), d = new V(x1 - nx * w, y1 + 0.005, z1 - nz * w);
                    double s0 = acc + len * t0, s1 = acc + len * t1;
                    if (flat) L.pal.quad(a, b, c, d, Math.floor(s0 / 2.5) % 2 == 0 ? KERB_RED : KERB_WHITE, MeshBuilder.UP);
                    else L.asphalt.quadUV(a, b, c, d, (float) (-w / ASPHALT_TILE), (float) (s0 / ASPHALT_TILE), (float) (w / ASPHALT_TILE), (float) (s1 / ASPHALT_TILE), MeshBuilder.UP);
                    if (flat) continue;
                    // Murs le long de l'échappatoire, là où elle sort du couloir du circuit.
                    for (int side = -1; side <= 1; side += 2) {
                        double mx = (x0 + x1) / 2 + side * nx * w, mz = (z0 + z1) / 2 + side * nz * w;
                        track.locateGlobal(mx, mz, tp);
                        double lim = tp.lateral > 0 ? tp.right : tp.left;
                        if (Math.abs(tp.lateral) < lim + 0.4) continue;
                        boolean other = false;
                        for (int o = 0; o < track.escapes.size() && !other; o++) {
                            if (o == k) continue;
                            Track.Escape eo = track.escapes.get(o);
                            other = track.escapeDistance(eo, mx, mz, hit).d < eo.halfWidth + 0.3;
                        }
                        if (other) continue;
                        V wa = new V(x0 + side * nx * w, y0 - 0.5, z0 + side * nz * w), wb = new V(x1 + side * nx * w, y1 - 0.5, z1 + side * nz * w);
                        V inward = new V(-side * nx, 0, -side * nz);
                        L.pal.quad(wa, wb, wb.add(new V(0, 1.5, 0)), wa.add(new V(0, 1.5, 0)), CONCRETE, inward);
                        L.pal.quad(wa.add(new V(0, 1.5, 0)), wb.add(new V(0, 1.5, 0)), wb.add(new V(side * nx * 0.4, 1.5, side * nz * 0.4)), wa.add(new V(side * nx * 0.4, 1.5, side * nz * 0.4)), CONCRETE_TOP, MeshBuilder.UP);
                    }
                }
                acc += len;
            }
            // Fond d'une échappatoire en impasse : mur de protection.
            if (track.data.escapes.get(k).end && e.x.length >= 2) {
                int m = e.x.length - 1;
                double dx = e.x[m] - e.x[m - 1], dz = e.z[m] - e.z[m - 1], l = Math.hypot(dx, dz);
                dx /= l; dz /= l;
                double nx = -dz, nz = dx;
                V a = new V(e.x[m] - nx * w, e.y[m] - 0.5, e.z[m] - nz * w), b = new V(e.x[m] + nx * w, e.y[m] - 0.5, e.z[m] + nz * w);
                L.pal.quad(a, b, b.add(new V(0, 1.4, 0)), a.add(new V(0, 1.4, 0)), Color.web("#1d4fa8"), new V(-dx, 0, -dz));
            }
        }
    }

    private void pitGarages() {
        if (scene.pitLane == null || scene.pitLane.length < 6) return;
        double hwPit = 6;
        for (Track.Escape e : track.escapes) if (e.pit) hwPit = e.halfWidth;
        double[] p = scene.pitLane;
        int m = p.length / 3;
        double acc = 0, nextAt = 3;
        Color wall = Color.web("#e8e6e1"), roof = Color.web("#9aa0a8"), door = Color.web("#2b2f36");
        for (int k = 0; k + 1 < m; k++) {
            double ax = p[k * 3], ay = p[k * 3 + 1], az = p[k * 3 + 2], bx = p[k * 3 + 3], bz = p[k * 3 + 5];
            double len = Math.hypot(bx - ax, bz - az);
            if (len < 1e-6) continue;
            double dx = (bx - ax) / len, dz = (bz - az) / len, nx = -dz * scene.pitGarageSide, nz = dx * scene.pitGarageSide;
            while (nextAt <= acc + len) {
                double t = (nextAt - acc) / len;
                double cx = ax + (bx - ax) * t + nx * (hwPit + 5), cz = az + (bz - az) * t + nz * (hwPit + 5);
                L.pal.box(cx, ay - 0.3, cz, dx * 2.9, dz * 2.9, nx * 4, nz * 4, 4.8, roof, wall);
                V f0 = new V(cx - nx * 4.02 - dx * 2.4, ay, cz - nz * 4.02 - dz * 2.4), f1 = new V(cx - nx * 4.02 + dx * 2.4, ay, cz - nz * 4.02 + dz * 2.4);
                L.pal.quad(f0, f1, f1.add(new V(0, 3.6, 0)), f0.add(new V(0, 3.6, 0)), door, new V(-nx, 0, -nz));
                nextAt += 6;
            }
            acc += len;
        }
    }

    private void retaining() {
        Color stone = Color.web("#cbbfa8");
        Track.Pos tp = new Track.Pos();
        for (SceneData.Retaining r : scene.retaining) {
            double[] p = r.p;
            int m = p.length / 4;
            for (int k = 0; k + 1 < m; k++) {
                double ax = p[k * 4], az = p[k * 4 + 1], bx = p[k * 4 + 4], bz = p[k * 4 + 5];
                track.locateGlobal((ax + bx) / 2, (az + bz) / 2, tp);
                int i = tp.seg;
                V hint = new V(px[i] - (ax + bx) / 2, 0, pz[i] - (az + bz) / 2);
                V a = new V(ax, p[k * 4 + 2] - 0.3, az), b = new V(bx, p[k * 4 + 6] - 0.3, bz);
                L.pal.quad(a, b, new V(bx, p[k * 4 + 7], bz), new V(ax, p[k * 4 + 3], az), stone.deriveColor(0, 1, k % 2 == 0 ? 1 : 0.95, 1), hint);
            }
        }
    }

    // ------------------------------------------------------------------ trajectoire idéale (touche L)
    /**
     * Gomme sur la trajectoire : deux traces de pneus (écart 1,6 m) le long de la trajectoire idéale, plus marquées
     * aux freinages et dans les virages (lignes plus opaques de la texture Textures.rubber).
     */
    private void rubber() {
        RacingLine line = RacingLine.of(track);
        for (int i = 0; i < n; i++) {
            if (covered[i]) continue;
            int j = (i + 1) % n;
            double ax = line.x[i], az = line.z[i], bx = line.x[j], bz = line.z[j];
            double dx = bx - ax, dz = bz - az, l = Math.hypot(dx, dz);
            if (l < 1e-6) continue;
            double nx = -dz / l, nz = dx / l;
            double braking = Math.max(0, line.speed[i] - line.speed[(i + 8) % n]); // m/s perdus sur 8 m
            double turn = Math.abs(curvature[i]) * 60;
            int row = (int) Math.min(7, 1 + braking * 1.6 + turn * 4);
            float v = (row + 0.5f) / 8;
            // Une bande gommée de 2,6 m (passages de roues et stries dans la texture), pas deux traits.
            double w = 1.3;
            V a = new V(ax - nx * w, py[i] + 0.05, az - nz * w), b = new V(ax + nx * w, py[i] + 0.05, az + nz * w);
            V c = new V(bx + nx * w, py[j] + 0.05, bz + nz * w), d = new V(bx - nx * w, py[j] + 0.05, bz - nz * w);
            L.rubber.quadUV(a, b, c, d, 0, v, 1, v, MeshBuilder.UP);
        }
    }

    /**
     * Marques uniques posées sur la chaussée (atlas Textures.stains) : taches, rapiéçages d'enrobé, fissures
     * colmatées, et traces de freinage sur la trajectoire avant les gros freinages. Tirage fixe : mêmes marques à
     * chaque partie, aucune répétition le long du tour.
     */
    private void stains() {
        RacingLine line = RacingLine.of(track);
        java.util.Random r = new java.util.Random(track.n * 31L + 7);
        double s = 3;
        while (s < track.length - 10) {
            int i = sampleAt(s);
            if (covered[i]) { s += 5; continue; }
            int j8 = (i + 8) % n;
            boolean braking = line.speed[i] - line.speed[j8] > 1.5;
            double pick = r.nextDouble();
            int cell;
            double len, wid, lat;
            if (braking && pick < 0.45) { // traces de freinage, centrées sur la trajectoire
                cell = 3; len = 6 + r.nextDouble() * 10; wid = 1.7;
                lat = (line.x[i] - px[i]) * rx[i] + (line.z[i] - pz[i]) * rz[i];
            } else if (pick < 0.5) { // tache
                cell = 0; len = 1.2 + r.nextDouble() * 3; wid = len * (0.6 + 0.6 * r.nextDouble());
                lat = (r.nextDouble() * 2 - 1) * Math.max(0, hw[i] - wid / 2);
            } else if (pick < 0.75) { // fissure colmatée
                cell = 2; len = 3 + r.nextDouble() * 6; wid = 1 + r.nextDouble() * 1.5;
                lat = (r.nextDouble() * 2 - 1) * Math.max(0, hw[i] - wid / 2);
            } else if (pick < 0.88) { // rapiéçage
                cell = 1; len = 2.5 + r.nextDouble() * 5; wid = 1.5 + r.nextDouble() * Math.max(0.5, hw[i] - 1.5);
                lat = (r.nextDouble() * 2 - 1) * Math.max(0, hw[i] - wid / 2);
            } else {
                s += 4 + r.nextDouble() * 8;
                continue;
            }
            int k = sampleAt(s + len);
            float u0 = (cell % 2) * 0.5f, v0 = (cell / 2) * 0.5f;
            boolean flip = r.nextBoolean();
            float ua = flip ? u0 + 0.5f : u0, ub = flip ? u0 : u0 + 0.5f;
            L.stains.quadUV(at(i, lat - wid / 2, 0.024), at(i, lat + wid / 2, 0.024), at(k, lat + wid / 2, 0.024), at(k, lat - wid / 2, 0.024),
                    ua, v0, ub, v0 + 0.5f, MeshBuilder.UP);
            s += len + 3 + r.nextDouble() * 14;
        }
    }

    /** Reprises de chaussée : grandes zones plus sombres sur toute la largeur, bords très fondus (tache de l'atlas). */
    private void tones() {
        java.util.Random r = new java.util.Random(track.n * 17L + 3);
        double s = 10 + r.nextDouble() * 30;
        while (s < track.length - 30) {
            double len = 12 + r.nextDouble() * 30;
            int i = sampleAt(s), k = sampleAt(s + len), m = sampleAt(s + len / 2);
            double wid = 2 * hw[m] + 3, lat = (r.nextDouble() - 0.5) * hw[m];
            if (!covered[i] && !covered[k]) {
                boolean flip = r.nextBoolean();
                L.tones.quadUV(at(i, lat - wid / 2, 0.022), at(i, lat + wid / 2, 0.022), at(k, lat + wid / 2, 0.022), at(k, lat - wid / 2, 0.022),
                        flip ? 0.5f : 0, 0, flip ? 0 : 0.5f, 0.5f, MeshBuilder.UP);
            }
            s += len * (0.6 + r.nextDouble() * 1.6);
        }
    }

    /** Échantillon de la piste à l'abscisse s (m). */
    private int sampleAt(double s) {
        s = ((s % track.length) + track.length) % track.length;
        int lo = 0, hi = n - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (track.s[mid] <= s) lo = mid; else hi = mid - 1;
        }
        return lo;
    }

    private void racingLine() {
        RacingLine line = RacingLine.of(track);
        Color green = Color.web("#29c95b"), yellow = Color.web("#f2c14e"), red = Color.web("#e23b3b");
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double dv = line.speed[(i + 6) % n] - line.speed[i];
            Color c = dv < -0.6 ? red : dv < 0.05 ? yellow : green;
            double ax = line.x[i], az = line.z[i], bx = line.x[j], bz = line.z[j];
            double dx = bx - ax, dz = bz - az, l = Math.hypot(dx, dz);
            if (l < 1e-6) continue;
            double nx = -dz / l * 0.3, nz = dx / l * 0.3;
            V a = new V(ax - nx, py[i] + 0.045, az - nz), b = new V(ax + nx, py[i] + 0.045, az + nz);
            V cc = new V(bx + nx, py[j] + 0.045, bz + nz), d = new V(bx - nx, py[j] + 0.045, bz - nz);
            L.line.quad(a, b, cc, d, c, MeshBuilder.UP);
        }
    }
}
