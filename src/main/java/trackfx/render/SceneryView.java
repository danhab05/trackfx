package trackfx.render;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import javafx.scene.paint.Color;
import trackfx.data.SceneData;
import trackfx.render.MeshBuilder.V;

/** Décor : relief détaillé et lointain, mer, rues, bâtiments, arbres, yachts, quais et piscines. */
public final class SceneryView {
    private final SceneData scene;
    private final Layers L;
    private final Random rnd = new Random(11);
    private final boolean alpine, desert, modern;
    /** La scène a de la mer (relief sous 0). */
    public boolean hasSea;

    static final String[] PALETTE = {"#f1e6cc", "#ebc996", "#e8b49a", "#f6f3ec", "#f2dfa4", "#eed0c2", "#d5dbe2"};
    static final String[] GULF = {"#d6c3a0", "#c8b08a", "#e1d4bb", "#b89c74", "#9a9282", "#cbbd9f", "#8e8a7e"};
    /** Monaco : enduits pastel (saumon, vieux rose, ocre, crème, blanc cassé). */
    static final String[] RIVIERA = {"#efc3a4", "#e9b1a1", "#f1d39a", "#f4e4c6", "#e8a98d", "#f6efe2", "#e6c98e", "#dca99b"};
    /** Tours de Monaco : blanc et crème. */
    static final String[] TOWER = {"#f4f3ef", "#ece8df", "#e2ddd2"};
    static final String[] GLASS = {"#dfe6ec", "#9fb8c4", "#b59a74", "#cdb57e", "#8ea0b4", "#c9cfd4", "#7f948e"};

    private final RivieraBuildings rivieraBuildings;
    /** Bâtiments à ne pas générer (remplacés par un modèle, ex. monuments de Monaco). */
    java.util.function.Predicate<SceneData.Building> skip;
    /** Maillage des arbres en cours (selon sa tranche de brume). */
    private MeshBuilder tp;
    /** Piste échantillonnée (un point sur 4) : distance pour la brume. */
    private final double[] trx, trz;

    public SceneryView(SceneData scene, Layers layers) { this(scene, layers, null); }

    public SceneryView(SceneData scene, Layers layers, trackfx.sim.Track track) { this(scene, layers, track, null); }

    /** @param toSun direction vers le soleil (ombres entre bâtiments), null la nuit */
    public SceneryView(SceneData scene, Layers layers, trackfx.sim.Track track, V toSun) {
        this.scene = scene;
        this.L = layers;
        this.rivieraBuildings = new RivieraBuildings(layers, track, toSun == null ? null : new Occluders(scene.buildings), toSun);
        int kk = track == null ? 0 : (track.n + 3) / 4;
        trx = new double[kk];
        trz = new double[kk];
        for (int i = 0; i < kk; i++) { trx[i] = track.px[i * 4]; trz[i] = track.pz[i * 4]; }
        tp = layers.pal;
        alpine = "alpine".equals(scene.flora);
        desert = "desert".equals(scene.flora);
        modern = "modern".equals(scene.arch);
    }

    public void build() {
        terrain();
        far();
        roads();
        buildings();
        trees();
        yachts();
        piers();
        pools();
    }

    private Color kindColor(int kind) {
        String[] c = alpine ? new String[]{"#a7a98c", "#71864a", "#2d5f7c", "#86956a", "#2f4630", "#86956a"}
                : desert ? new String[]{modern ? "#8f8a82" : "#d9c6a0", "#6c9246", "#2d5f7c", "#c7ad84", "#617f40", "#b89c74"}
                : new String[]{"#d6cebe", "#6f9a4e", "#2d5f7c", "#aaa395", "#516d3c", "#c7ad84"};
        return Color.web(c[Math.max(0, Math.min(c.length - 1, kind))]);
    }

    // ------------------------------------------------------------------ relief
    private void terrain() {
        SceneData.HeightGrid g = scene.terrain;
        if (g == null) return;
        int nx = g.nx, nz = g.nz;
        V[] normals = new V[nx * nz];
        for (int j = 0; j < nz; j++) {
            for (int i = 0; i < nx; i++) {
                double hl = g.h(Math.max(0, i - 1), j), hr = g.h(Math.min(nx - 1, i + 1), j);
                double hd = g.h(i, Math.max(0, j - 1)), hu = g.h(i, Math.min(nz - 1, j + 1));
                double ddx = (hr - hl) / (2 * g.cell), ddz = (hu - hd) / (2 * g.cell);
                double l = Math.sqrt(ddx * ddx + 1 + ddz * ddz);
                normals[j * nx + i] = new V(-ddx / l, 1 / l, -ddz / l);
            }
        }
        for (int j = 0; j + 1 < nz; j++) {
            for (int i = 0; i + 1 < nx; i++) {
                double A = g.h(i, j), B = g.h(i + 1, j), C = g.h(i + 1, j + 1), D = g.h(i, j + 1);
                if (A < -0.6 && B < -0.6 && C < -0.6 && D < -0.6) { hasSea = true; continue; }
                if (A < 0 || B < 0 || C < 0 || D < 0) hasSea = true;
                double x0 = g.originX + i * g.cell, z0 = g.originZ + j * g.cell, x1 = x0 + g.cell, z1 = z0 + g.cell;
                int kind = g.kinds != null ? g.kinds[j * nx + i] : 1;
                if (kind == 2 && Math.max(Math.max(A, B), Math.max(C, D)) < 0) continue;
                double noise = 0.9 + 0.14 * hash(i, j);
                Color col = kindColor(kind);
                if (!alpine && !desert && kind == 1) col = col.interpolate(Color.web("#8d8a5a"), 0.3 + 0.3 * hash(j, i));
                if (!alpine && !desert && kind != 2) {
                    // Riviera : falaises calcaires (Tête de Chien, Mont Agel) sur les pentes raides au-dessus de la ville.
                    double up = (normals[j * nx + i].y() + normals[(j + 1) * nx + i + 1].y()) / 2;
                    double hAvg = (A + B + C + D) / 4;
                    // Pentes raides : végétation dense dans la ville, calcaire nu seulement en altitude.
                    double steep = smooth((0.82 - up) / 0.2);
                    if (steep > 0) {
                        Color slopeCol = Color.web("#5f6f45").interpolate(LIMESTONE, smooth((hAvg - 110) / 90));
                        col = col.interpolate(slopeCol, Math.min(0.8, steep));
                    }
                }
                col = col.deriveColor(0, 1, noise, 1);
                int ci = L.palette.indexOf(col);
                V a = new V(x0, A, z0), b = new V(x1, B, z0), c = new V(x1, C, z1), d = new V(x0, D, z1);
                V na = normals[j * nx + i], nb = normals[j * nx + i + 1], nc = normals[(j + 1) * nx + i + 1], nd = normals[(j + 1) * nx + i];
                if (!alpine && !desert && kind != 2) {
                    // Riviera : sol texturé (dallage, pelouse, garrigue, forêt, roche) au lieu d'aplats unis.
                    double up = (na.y() + nc.y()) / 2, hAvg = (A + B + C + D) / 4;
                    char g2 = kind == 0 ? 'u' : kind == 4 ? 'f' : kind == 5 ? 's' : kind == 3 ? 'e' : hash(i * 7, j * 3) < 0.35 ? 'm' : 'g';
                    if (up < 0.78) g2 = hAvg > 120 ? 'k' : kind == 0 ? 'm' : 'f';
                    MeshBuilder gm = L.ground(g2, Haze.band(trackDist((x0 + x1) / 2, (z0 + z1) / 2)), (int) (hash(j + 13, i + 5) * 3));
                    double tile = Textures.groundTile(g2);
                    float u0 = (float) (x0 / tile), u1 = (float) (x1 / tile), v0 = (float) (z0 / tile), v1 = (float) (z1 / tile);
                    gm.triSmoothUV(a, b, c, na, nb, nc, u0, v0, u1, v0, u1, v1);
                    gm.triSmoothUV(a, c, d, na, nc, nd, u0, v0, u1, v1, u0, v1);
                    continue;
                }
                MeshBuilder mb = L.pal(Haze.band(trackDist((x0 + x1) / 2, (z0 + z1) / 2)));
                mb.triSmooth(a, b, c, na, nb, nc, ci);
                mb.triSmooth(a, c, d, na, nc, nd, ci);
            }
        }
    }

    private void far() {
        SceneData.HeightGrid g = scene.far, t = scene.terrain;
        if (g == null) return;
        // Normales lissées : les montagnes prennent un vrai modelé au soleil (et non des facettes de carton).
        V[] nrm = new V[g.nx * g.nz];
        for (int j = 0; j < g.nz; j++) {
            for (int i = 0; i < g.nx; i++) {
                double hl = g.h(Math.max(0, i - 1), j), hr = g.h(Math.min(g.nx - 1, i + 1), j);
                double hd = g.h(i, Math.max(0, j - 1)), hu = g.h(i, Math.min(g.nz - 1, j + 1));
                double ddx = (hr - hl) / (2 * g.cell), ddz = (hu - hd) / (2 * g.cell), l = Math.sqrt(ddx * ddx + 1 + ddz * ddz);
                nrm[j * g.nx + i] = new V(-ddx / l, 1 / l, -ddz / l);
            }
        }
        for (int j = 0; j + 1 < g.nz; j++) {
            for (int i = 0; i + 1 < g.nx; i++) {
                double x0 = g.originX + i * g.cell, z0 = g.originZ + j * g.cell, x1 = x0 + g.cell, z1 = z0 + g.cell;
                if (t != null && x0 >= t.originX && x1 <= t.originX + (t.nx - 1) * t.cell && z0 >= t.originZ && z1 <= t.originZ + (t.nz - 1) * t.cell) continue;
                double A = g.h(i, j), B = g.h(i + 1, j), C = g.h(i + 1, j + 1), D = g.h(i, j + 1);
                if (A < 0 && B < 0 && C < 0 && D < 0) { hasSea = true; continue; }
                if (A < 0 || B < 0 || C < 0 || D < 0) hasSea = true;
                double h = (A + B + C + D) / 4;
                Color col = desert ? Color.web("#c9b28c") : h > 900 ? Color.web("#9a9a90") : h > 350 ? (alpine ? Color.web("#3e5a36") : Color.web("#7d7f5c")) : (alpine ? Color.web("#4b6b3c") : Color.web("#6f7d55"));
                if (!alpine && !desert) {
                    // Riviera : garrigue en bas, calcaire nu sur les crêtes et les pentes raides.
                    double slope = Math.max(Math.abs(B - A), Math.max(Math.abs(D - A), Math.abs(C - B))) / g.cell;
                    double rock = Math.max(smooth((h - 250) / 300), smooth((slope - 0.45) / 0.4)) * (0.75 + 0.25 * hash(i, j + 77));
                    col = Color.web("#76805a").interpolate(LIMESTONE, Math.min(0.92, rock));
                }
                col = col.deriveColor(0, 1, 0.88 + 0.16 * hash(i + 300, j), 1);
                // Un peu sous le relief détaillé pour ne pas le traverser à la jonction.
                V a = new V(x0, A - 1.5, z0), b = new V(x1, B - 1.5, z0), c = new V(x1, C - 1.5, z1), d = new V(x0, D - 1.5, z1);
                MeshBuilder mb = L.pal(Haze.band(trackDist((x0 + x1) / 2, (z0 + z1) / 2)));
                int ci = L.palette.indexOf(col);
                V na = nrm[j * g.nx + i], nb = nrm[j * g.nx + i + 1], nc = nrm[(j + 1) * g.nx + i + 1], nd = nrm[(j + 1) * g.nx + i];
                mb.triSmooth(a, b, c, na, nb, nc, ci);
                mb.triSmooth(a, c, d, na, nc, nd, ci);
            }
        }
    }

    // ------------------------------------------------------------------ rues de la ville
    private void roads() {
        Color[] col = {Color.web("#6d7178"), Color.web("#e2dacb")};
        for (SceneData.Road r : scene.roads) {
            double[] p = r.p;
            int m = p.length / 3;
            double w = r.width / 2;
            for (int k = 0; k + 1 < m; k++) {
                double ax = p[k * 3], ay = p[k * 3 + 1], az = p[k * 3 + 2], bx = p[k * 3 + 3], by = p[k * 3 + 4], bz = p[k * 3 + 5];
                double l = Math.hypot(bx - ax, bz - az);
                if (l < 1e-6) continue;
                double nx = -(bz - az) / l * w, nz = (bx - ax) / l * w, ex = (bx - ax) / l * 0.4, ez = (bz - az) / l * 0.4;
                L.pal.quad(new V(ax - nx - ex, ay + 0.06, az - nz - ez), new V(ax + nx - ex, ay + 0.06, az + nz - ez),
                        new V(bx + nx + ex, by + 0.06, bz + nz + ez), new V(bx - nx + ex, by + 0.06, bz - nz + ez),
                        col[Math.min(1, Math.max(0, r.kind))], MeshBuilder.UP);
            }
        }
    }

    // ------------------------------------------------------------------ bâtiments
    private void buildings() {
        Color flatRoof = Color.web("#d2cdc3"), terracotta = Color.web("#c9705a");
        String[] styleWall = new String[13];
        styleWall[1] = "#ecdcb8"; styleWall[2] = "#f3e9d2"; styleWall[3] = "#e9d2a3"; styleWall[4] = "#e9edf1"; styleWall[5] = "#b8bcc2";
        styleWall[6] = "#202536"; styleWall[7] = "#dfe3e8"; styleWall[8] = "#e8e0d0"; styleWall[12] = "#e3c48f";
        for (SceneData.Building B : scene.buildings) {
            if (skip != null && skip.test(B)) continue;
            double[] p = B.p;
            int m = p.length / 2;
            if (m > 2 && p[0] == p[(m - 1) * 2] && p[1] == p[(m - 1) * 2 + 1]) m--;
            if (m < 3) continue;
            double area = 0, cx = 0, cz = 0;
            for (int k = 0; k < m; k++) {
                int j = (k + 1) % m;
                area += p[k * 2] * p[j * 2 + 1] - p[j * 2] * p[k * 2 + 1];
                cx += p[k * 2];
                cz += p[k * 2 + 1];
            }
            cx /= m;
            cz /= m;
            double height = B.top - B.base;
            boolean glass = modern && B.style == 0 && height > 22;
            // Riviera (Monaco) : immeubles anciens pastel à volets et balcons, tours blanches à balcons filants.
            boolean riviera = !modern && !desert && !alpine && B.style == 0;
            boolean tower = riviera && B.facadeColor == null && height > 30;
            String tint = B.facadeColor != null ? B.facadeColor
                    : B.style > 0 && B.style < styleWall.length && styleWall[B.style] != null ? styleWall[B.style]
                    : glass ? GLASS[Math.floorMod(B.color, GLASS.length)]
                    : tower ? TOWER[Math.floorMod(B.color, TOWER.length)]
                    : riviera ? RIVIERA[Math.floorMod(B.color, RIVIERA.length)]
                    : desert && modern ? GULF[Math.floorMod(B.color, GULF.length)] : PALETTE[Math.floorMod(B.color, PALETTE.length)];
            if (riviera) { // Monaco : immeubles modélisés (socle, corniche, toit, balcons)
                rivieraBuildings.build(B, tint, tower);
                continue;
            }
            MeshBuilder walls = L.facade(tint, glass || modern);
            double floor = glass ? 3.6 : tower ? 3.1 : 3.2, bay = glass ? 3.0 : 3.6;
            double per = 0;
            for (int k = 0; k < m; k++) {
                int j = (k + 1) % m;
                double ax = p[k * 2], az = p[k * 2 + 1], bx = p[j * 2], bz = p[j * 2 + 1];
                double len = Math.hypot(bx - ax, bz - az);
                if (len < 0.05) continue;
                V a = new V(ax, B.base - 3, az), b = new V(bx, B.base - 3, bz), c = new V(bx, B.top, bz), d = new V(ax, B.top, az);
                V out = new V((ax + bx) / 2 - cx, 0, (az + bz) / 2 - cz);
                // Normale sortante : la perpendiculaire du côté opposé au centre (polygones concaves compris).
                double nx = (bz - az), nz = -(bx - ax);
                if (area > 0) { nx = -nx; nz = -nz; }
                out = new V(-nx, 0, -nz);
                float u0 = (float) (per / bay), u1 = (float) ((per + len) / bay);
                float v0 = (float) ((B.top - B.base + 3) / floor), v1 = 0;
                walls.quadUV(a, b, c, d, u0, v0, u1, v1, out);
                per += len;
            }
            // Toit.
            boolean tiles = riviera ? !tower && hash(B.color, m) < 0.6 : !modern && !desert && B.color % 3 == 0 && height < 30;
            Color roof = B.style == 6 ? Color.web("#171a24") : tiles ? terracotta : flatRoof;
            roof = roof.deriveColor(0, 1, 0.92 + 0.1 * hash(m, (int) B.top), 1);
            int ri = L.palette.indexOf(roof);
            List<int[]> tris = triangulate(p, m, area > 0);
            for (int[] t : tris) {
                L.pal.tri(new V(p[t[0] * 2], B.top, p[t[0] * 2 + 1]), new V(p[t[1] * 2], B.top, p[t[1] * 2 + 1]), new V(p[t[2] * 2], B.top, p[t[2] * 2 + 1]), ri, MeshBuilder.UP);
            }
            // Petit édicule sur les toits plats des immeubles.
            if (height > 15 && Math.abs(area) > 300 && roof != null && hash((int) cx, (int) cz) < 0.5) {
                L.pal.box(cx, B.top, cz, 2.2, 0, 0, 2.2, 2.4, flatRoof.darker(), Color.web(tint).deriveColor(0, 1, 0.85, 1));
            }
        }
    }

    /** Triangulation par oreilles (polygone simple, ccw = aire positive dans le repère x, z). */
    static List<int[]> triangulate(double[] p, int m, boolean ccw) {
        List<int[]> out = new ArrayList<>();
        List<Integer> idx = new ArrayList<>();
        for (int k = 0; k < m; k++) idx.add(ccw ? k : m - 1 - k);
        int guard = 0;
        while (idx.size() > 3 && guard++ < m * m) {
            boolean clipped = false;
            for (int k = 0; k < idx.size(); k++) {
                int a = idx.get((k + idx.size() - 1) % idx.size()), b = idx.get(k), c = idx.get((k + 1) % idx.size());
                double ax = p[a * 2], az = p[a * 2 + 1], bx = p[b * 2], bz = p[b * 2 + 1], cx = p[c * 2], cz = p[c * 2 + 1];
                double cross = (bx - ax) * (cz - az) - (bz - az) * (cx - ax);
                if (cross <= 1e-9) continue;
                boolean inside = false;
                for (int q : idx) {
                    if (q == a || q == b || q == c) continue;
                    if (inTri(p[q * 2], p[q * 2 + 1], ax, az, bx, bz, cx, cz)) { inside = true; break; }
                }
                if (inside) continue;
                out.add(new int[]{a, b, c});
                idx.remove(k);
                clipped = true;
                break;
            }
            if (!clipped) break;
        }
        if (idx.size() == 3) out.add(new int[]{idx.get(0), idx.get(1), idx.get(2)});
        else if (idx.size() > 3) for (int k = 1; k + 1 < idx.size(); k++) out.add(new int[]{idx.get(0), idx.get(k), idx.get(k + 1)});
        return out;
    }

    private static boolean inTri(double px, double pz, double ax, double az, double bx, double bz, double cx, double cz) {
        double d1 = (px - bx) * (az - bz) - (ax - bx) * (pz - bz);
        double d2 = (px - cx) * (bz - cz) - (bx - cx) * (pz - cz);
        double d3 = (px - ax) * (cz - az) - (cx - ax) * (pz - az);
        boolean neg = d1 < 0 || d2 < 0 || d3 < 0, pos = d1 > 0 || d2 > 0 || d3 > 0;
        return !(neg && pos);
    }

    // ------------------------------------------------------------------ végétation
    private void trees() {
        double[] t = scene.trees;
        Color trunk = Color.web("#6b5440"), palmTrunk = Color.web("#8a7358");
        for (int k = 0; k + 3 < t.length; k += 4) {
            double x = t[k], y = t[k + 1], z = t[k + 2], s = t[k + 3];
            tp = L.pal(Haze.band(trackDist(x, z)));
            double r = rnd.nextDouble();
            if (alpine) {
                // Épicéa : tronc et deux cônes.
                Color c = Color.web(r < 0.7 ? "#2f4a2c" : "#3f5f37").deriveColor(0, 1, 0.85 + 0.3 * rnd.nextDouble(), 1);
                if (r < 0.75) {
                    cone(x, y + 1.5 * s, z, 2.6 * s, 7 * s, c, 6);
                    cone(x, y + 5.5 * s, z, 1.8 * s, 6 * s, c.brighter(), 6);
                    prism(x, y, z, 0.25 * s, 2 * s, trunk, 4);
                } else {
                    prism(x, y, z, 0.25 * s, 3 * s, trunk, 4);
                    blob(x, y + 5 * s, z, 3 * s, 2.6 * s, Color.web("#5f7f3f").deriveColor(0, 1, 0.85 + 0.3 * rnd.nextDouble(), 1));
                }
            } else if (desert || r < 0.45) {
                // Palmier : tronc fin et couronne de palmes.
                double h = (desert ? 9 : 8) * s * (0.85 + 0.35 * rnd.nextDouble());
                prism(x, y, z, 0.22 * s, h, palmTrunk, 5);
                Color leaf = Color.web(desert ? "#5d7a35" : "#4f7a3a").deriveColor(0, 1, 0.85 + 0.3 * rnd.nextDouble(), 1);
                double a0 = rnd.nextDouble() * Math.PI;
                // Couronne : 9 palmes arquées (montée, puis retombée), plus étroites à la pointe, et un cœur sombre.
                int fronds = desert ? 7 : 9;
                for (int f = 0; f < fronds; f++) {
                    double a = a0 + f * Math.PI * 2 / fronds + 0.2 * rnd.nextDouble(), len = (3.2 + 0.8 * rnd.nextDouble()) * s;
                    double dx = Math.cos(a), dz = Math.sin(a), wx = -dz * s, wz = dx * s;
                    V top = new V(x, y + h, z);
                    V m1 = new V(x + dx * len * 0.35, y + h + 0.7 * s, z + dz * len * 0.35);
                    V m2 = new V(x + dx * len * 0.7, y + h + 0.3 * s, z + dz * len * 0.7);
                    V tip = new V(x + dx * len, y + h - 1.3 * s, z + dz * len);
                    Color c1 = f % 2 == 0 ? leaf : leaf.deriveColor(0, 1, 1.12, 1);
                    tp.tri(top, new V(m1.x() + wx * 0.5, m1.y(), m1.z() + wz * 0.5), new V(m1.x() - wx * 0.5, m1.y(), m1.z() - wz * 0.5), c1, MeshBuilder.UP);
                    tp.quad(new V(m1.x() + wx * 0.5, m1.y(), m1.z() + wz * 0.5), new V(m2.x() + wx * 0.4, m2.y(), m2.z() + wz * 0.4),
                            new V(m2.x() - wx * 0.4, m2.y(), m2.z() - wz * 0.4), new V(m1.x() - wx * 0.5, m1.y(), m1.z() - wz * 0.5), c1, MeshBuilder.UP);
                    tp.tri(new V(m2.x() + wx * 0.4, m2.y(), m2.z() + wz * 0.4), tip, new V(m2.x() - wx * 0.4, m2.y(), m2.z() - wz * 0.4), c1.darker(), MeshBuilder.UP);
                }
                blob(x, y + h, z, 0.6 * s, 0.9 * s, Color.web("#6b5a3a"));
            } else {
                // Pin parasol / platane : tronc et feuillage en deux ou trois masses, pas une seule boule.
                prism(x, y, z, 0.3 * s, 4 * s, trunk, 4);
                Color c = Color.web(r < 0.75 ? "#3e5c33" : "#5a7a3f").deriveColor(0, 1, 0.85 + 0.3 * rnd.nextDouble(), 1);
                blob(x, y + 5 * s, z, 3.0 * s, 2.2 * s, c);
                double a = rnd.nextDouble() * Math.PI * 2;
                blob(x + Math.cos(a) * 1.8 * s, y + 5.8 * s, z + Math.sin(a) * 1.8 * s, 2.1 * s, 1.8 * s, c.deriveColor(0, 1, 1.12, 1));
                if (rnd.nextDouble() < 0.5) blob(x - Math.cos(a) * 1.6 * s, y + 4.6 * s, z - Math.sin(a) * 1.6 * s, 1.9 * s, 1.5 * s, c.deriveColor(0, 1, 0.9, 1));
            }
        }
    }

    private void prism(double x, double y, double z, double r, double h, Color c, int sides) {
        int ci = L.palette.indexOf(c);
        for (int k = 0; k < sides; k++) {
            double a0 = k * Math.PI * 2 / sides, a1 = (k + 1) * Math.PI * 2 / sides;
            V a = new V(x + Math.cos(a0) * r, y - 0.5, z + Math.sin(a0) * r), b = new V(x + Math.cos(a1) * r, y - 0.5, z + Math.sin(a1) * r);
            V hint = new V(Math.cos((a0 + a1) / 2), 0, Math.sin((a0 + a1) / 2));
            tp.tri(a, b, new V(b.x(), y + h, b.z()), ci, hint);
            tp.tri(a, new V(b.x(), y + h, b.z()), new V(a.x(), y + h, a.z()), ci, hint);
        }
    }

    private void cone(double x, double y, double z, double r, double h, Color c, int sides) {
        V apex = new V(x, y + h, z);
        for (int k = 0; k < sides; k++) {
            double a0 = k * Math.PI * 2 / sides, a1 = (k + 1) * Math.PI * 2 / sides;
            V a = new V(x + Math.cos(a0) * r, y, z + Math.sin(a0) * r), b = new V(x + Math.cos(a1) * r, y, z + Math.sin(a1) * r);
            Color shade = c.deriveColor(0, 1, 0.85 + 0.25 * (0.5 + 0.5 * Math.cos((a0 + a1) / 2 - 0.8)), 1);
            tp.tri(a, b, apex, shade, new V(Math.cos((a0 + a1) / 2), 0.5, Math.sin((a0 + a1) / 2)));
        }
    }

    /** Couronne aplatie (octaèdre déformé à 6 côtés). */
    private void blob(double x, double y, double z, double r, double h, Color c) {
        V top = new V(x, y + h * 0.6, z), bottom = new V(x, y - h * 0.4, z);
        int sides = 6;
        for (int k = 0; k < sides; k++) {
            double a0 = k * Math.PI * 2 / sides, a1 = (k + 1) * Math.PI * 2 / sides;
            V a = new V(x + Math.cos(a0) * r, y, z + Math.sin(a0) * r), b = new V(x + Math.cos(a1) * r, y, z + Math.sin(a1) * r);
            V side = new V(Math.cos((a0 + a1) / 2), 0.6, Math.sin((a0 + a1) / 2));
            tp.tri(a, b, top, c.deriveColor(0, 1, 0.9 + 0.2 * (0.5 + 0.5 * Math.cos((a0 + a1) / 2 - 0.8)), 1), side);
            tp.tri(a, b, bottom, c.darker(), new V(side.x(), -0.6, side.z()));
        }
    }

    // ------------------------------------------------------------------ port
    private void yachts() {
        double[] y = scene.yachts;
        Color hull = Color.web("#f4f4f2"), deck = Color.web("#c9a77c"), cabin = Color.web("#e9ecef"), glass = Color.web("#2c3e50");
        for (int k = 0; k + 3 < y.length; k += 4) {
            double x = y[k], z = y[k + 1], a = y[k + 2], len = Math.max(6, y[k + 3]);
            double fx = Math.sin(a), fz = Math.cos(a), rx = fz, rz = -fx;
            double hl = len / 2, hwd = Math.max(1.3, len * 0.12);
            V[] ring = {
                    new V(x + fx * hl, 1.6, z + fz * hl),
                    new V(x + fx * hl * 0.55 + rx * hwd, 1.6, z + fz * hl * 0.55 + rz * hwd),
                    new V(x - fx * hl + rx * hwd * 0.9, 1.6, z - fz * hl + rz * hwd * 0.9),
                    new V(x - fx * hl - rx * hwd * 0.9, 1.6, z - fz * hl - rz * hwd * 0.9),
                    new V(x + fx * hl * 0.55 - rx * hwd, 1.6, z + fz * hl * 0.55 - rz * hwd),
            };
            for (int q = 0; q < ring.length; q++) {
                V p0 = ring[q], p1 = ring[(q + 1) % ring.length];
                V hint = new V((p0.x() + p1.x()) / 2 - x, 0, (p0.z() + p1.z()) / 2 - z);
                L.pal.quad(new V(p0.x(), -0.4, p0.z()), new V(p1.x(), -0.4, p1.z()), p1, p0, hull, hint);
            }
            L.pal.tri(ring[0], ring[1], ring[4], deck, MeshBuilder.UP);
            L.pal.quad(ring[1], ring[2], ring[3], ring[4], deck, MeshBuilder.UP);
            if (len > 10) {
                L.pal.box(x - fx * len * 0.08, 1.6, z - fz * len * 0.08, fx * len * 0.22, fz * len * 0.22, rx * hwd * 0.7, rz * hwd * 0.7, 1.6, cabin, glass);
                if (len > 25) L.pal.box(x - fx * len * 0.12, 3.2, z - fz * len * 0.12, fx * len * 0.13, fz * len * 0.13, rx * hwd * 0.55, rz * hwd * 0.55, 1.3, cabin, glass);
            }
        }
    }

    private void piers() {
        Color top = Color.web("#ddd7ca"), side = Color.web("#a8a295");
        for (SceneData.Poly P : scene.piers) extrude(P.p, P.y, -1.5, top, side);
    }

    private void pools() {
        for (SceneData.Poly P : scene.pools) {
            double[] p = P.p;
            int m = p.length / 2;
            if (m < 3) continue;
            double area = 0;
            for (int k = 0; k < m; k++) { int j = (k + 1) % m; area += p[k * 2] * p[j * 2 + 1] - p[j * 2] * p[k * 2 + 1]; }
            Color c = P.kind == 1 ? Color.web("#2f6f7d") : Color.web("#3cc0ee");
            for (int[] t : triangulate(p, m, area > 0)) {
                L.water.tri(new V(p[t[0] * 2], P.y + 0.05, p[t[0] * 2 + 1]), new V(p[t[1] * 2], P.y + 0.05, p[t[1] * 2 + 1]), new V(p[t[2] * 2], P.y + 0.05, p[t[2] * 2 + 1]), c, MeshBuilder.UP);
            }
        }
    }

    private void extrude(double[] p, double y, double bottom, Color top, Color side) {
        int m = p.length / 2;
        if (m < 3) return;
        double area = 0, cx = 0, cz = 0;
        for (int k = 0; k < m; k++) { int j = (k + 1) % m; area += p[k * 2] * p[j * 2 + 1] - p[j * 2] * p[k * 2 + 1]; cx += p[k * 2]; cz += p[k * 2 + 1]; }
        for (int[] t : triangulate(p, m, area > 0)) {
            L.pal.tri(new V(p[t[0] * 2], y, p[t[0] * 2 + 1]), new V(p[t[1] * 2], y, p[t[1] * 2 + 1]), new V(p[t[2] * 2], y, p[t[2] * 2 + 1]), top, MeshBuilder.UP);
        }
        for (int k = 0; k < m; k++) {
            int j = (k + 1) % m;
            double nx = p[j * 2 + 1] - p[k * 2 + 1], nz = -(p[j * 2] - p[k * 2]);
            if (area > 0) { nx = -nx; nz = -nz; }
            L.pal.quad(new V(p[k * 2], bottom, p[k * 2 + 1]), new V(p[j * 2], bottom, p[j * 2 + 1]), new V(p[j * 2], y, p[j * 2 + 1]), new V(p[k * 2], y, p[k * 2 + 1]), side, new V(-nx, 0, -nz));
        }
    }

    /** Distance horizontale à la piste (0 sans piste). */
    double trackDist(double x, double z) {
        double best = Double.POSITIVE_INFINITY;
        for (int i = 0; i < trx.length; i++) {
            double dx = trx[i] - x, dz = trz[i] - z, d = dx * dx + dz * dz;
            if (d < best) best = d;
        }
        return trx.length == 0 ? 0 : Math.sqrt(best);
    }

    private static final Color LIMESTONE = Color.web("#b5ab98");

    private static double smooth(double t) {
        double x = Math.max(0, Math.min(1, t));
        return x * x * (3 - 2 * x);
    }

    private static double hash(int a, int b) {
        long h = a * 374761393L + b * 668265263L;
        h = (h ^ (h >>> 13)) * 1274126177L;
        return ((h ^ (h >>> 16)) & 0xffff) / 65535.0;
    }
}
