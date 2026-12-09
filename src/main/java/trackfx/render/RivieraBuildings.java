package trackfx.render;

import java.util.List;

import javafx.scene.paint.Color;
import trackfx.data.SceneData;
import trackfx.render.MeshBuilder.V;
import trackfx.sim.Track;

/**
 * Immeubles de Monaco modélisés, et non plus extrudés : rez-de-chaussée en pierre à arcades, bandeau, étages
 * (fenêtres encadrées à volets, fenêtres jumelées ou immeuble des années 70), corniche en saillie, toit de tuiles en
 * croupe ou toit-terrasse avec édicules, et balcons en relief sur les façades tournées vers la piste.
 * Les tours (plus de 30 m) gardent leurs balcons filants, avec un hall vitré et un couronnement.
 */
final class RivieraBuildings {
    static final double GROUND = 4.4, FLOOR = 3.2, BAY = 3.6;
    private static final Color STONE = Color.web("#ece5d6"), STONE_SHADE = Color.web("#b7ae9e"),
            UNDER = Color.web("#9f978a"), TERRACE = Color.web("#c9c1b2"), TOWER_SLAB = Color.web("#f1f0ec"),
            TERRACOTTA = Color.web("#b8634a"), HOUSING = Color.web("#e4e0d8");

    private final Layers L;
    private final double[] trx, trz;
    /** Dessus du toit du tunnel, échantillon par échantillon (x, hauteur, z). */
    private final double[] tunX, tunY, tunZ;
    /** Ombres entre bâtiments (null : pas de soleil) ; direction horizontale vers le soleil et montée par mètre. */
    private final Occluders occ;
    private final double sunX, sunZ, sunK;
    /** Maillage de palette de l'immeuble en cours (selon sa tranche de brume). */
    private MeshBuilder P;

    RivieraBuildings(Layers layers, Track track) { this(layers, track, null, null); }

    RivieraBuildings(Layers layers, Track track, Occluders occ, V toSun) {
        this.L = layers;
        this.P = layers.pal;
        double hl = toSun == null ? 0 : Math.hypot(toSun.x(), toSun.z());
        this.occ = toSun != null && toSun.y() > 0.05 && hl > 1e-6 ? occ : null;
        sunX = hl > 1e-6 ? toSun.x() / hl : 0;
        sunZ = hl > 1e-6 ? toSun.z() / hl : 0;
        sunK = hl > 1e-6 ? toSun.y() / hl : 1;
        if (track == null) {
            trx = trz = new double[0];
            tunX = tunY = tunZ = new double[0];
        } else {
            int k = (track.n + 2) / 3;
            trx = new double[k];
            trz = new double[k];
            for (int i = 0; i < k; i++) { trx[i] = track.px[i * 3]; trz[i] = track.pz[i * 3]; }
            java.util.List<double[]> tun = new java.util.ArrayList<>();
            for (int[] t : track.data.tunnels) for (int i = t[0]; ; i = (i + 1) % track.n) {
                tun.add(new double[]{track.px[i], track.py[i] + 8.4, track.pz[i]}); // dessus du toit du tunnel (6,2 m + 2 m)
                if (i == t[1]) break;
            }
            tunX = new double[tun.size()]; tunY = new double[tun.size()]; tunZ = new double[tun.size()];
            for (int q = 0; q < tun.size(); q++) { tunX[q] = tun.get(q)[0]; tunY[q] = tun.get(q)[1]; tunZ[q] = tun.get(q)[2]; }
        }
    }

    void build(SceneData.Building B, String tint, boolean tower) {
        double[] p = clean(B.p);
        int m = p.length / 2;
        if (m < 3) return;
        double area = 0, cx = 0, cz = 0;
        for (int k = 0; k < m; k++) {
            int j = (k + 1) % m;
            area += p[k * 2] * p[j * 2 + 1] - p[j * 2] * p[k * 2 + 1];
            cx += p[k * 2];
            cz += p[k * 2 + 1];
        }
        cx /= m;
        cz /= m;
        double s = area > 0 ? 1 : -1, absArea = Math.abs(area) / 2;
        double base = B.base, top = B.top, h = top - base;
        long seed = Double.doubleToLongBits(cx * 31.7 + cz * 17.3) ^ m;
        double r1 = rnd(seed, 1), r2 = rnd(seed, 2), r3 = rnd(seed, 3), r4 = rnd(seed, 4);

        // Piste la plus proche : niveau de détail et façades qui la regardent.
        double best = Double.POSITIVE_INFINITY, tX = cx, tZ = cz;
        for (int i = 0; i < trx.length; i++) {
            double dx = trx[i] - cx, dz = trz[i] - cz, d = dx * dx + dz * dz;
            if (d < best) { best = d; tX = trx[i]; tZ = trz[i]; }
        }
        double dTrack = Math.sqrt(best);
        boolean near = dTrack < 80, mid = dTrack < 230;

        char upper = tower ? 't' : (h > 16 && h <= 32 && r1 < 0.33) ? 's' : r2 < 0.58 ? 'r' : 'p';
        char groundKind = tower ? 'u' : 'g';
        boolean low = h < 8;
        double g = low ? h : Math.min(GROUND, h * 0.4);
        boolean convex = convex(p, m);
        boolean hip = !tower && upper != 's' && h < 24 && convex && m >= 4 && m <= 8 && absArea < 900 && r4 < 0.7;
        double cornice = hip ? 0 : tower ? 0.5 : low ? 0.35 : 0.75;
        double corOut = tower ? 0.25 : 0.5;
        double wallTop = top - cornice;
        int floors = (int) Math.round((wallTop - (base + g)) / FLOOR);
        double yT = base + g + floors * FLOOR; // haut fictif : lignes d'étage calées sur le bandeau
        double uOff = r3;
        // Au-dessus du tunnel (Fairmont) : les murs s'arrêtent sur le toit du tunnel au lieu de le traverser.
        double wallBottom = base - 3;
        for (int t = 0; t < tunX.length; t++) {
            if (Math.abs(tunX[t] - cx) > 150 || Math.abs(tunZ[t] - cz) > 150) continue;
            if (inside(p, m, tunX[t], tunZ[t]) || nearEdge(p, m, tunX[t], tunZ[t], 6)) wallBottom = Math.max(wallBottom, tunY[t]);
        }

        // ---------------------------------------------------------------- murs
        int band = Haze.band(dTrack), nuance = (int) (rnd(seed, 5) * 3);
        P = L.pal(band);
        double per = 0;
        for (int k = 0; k < m; k++) {
            int j = (k + 1) % m;
            double ax = p[k * 2], az = p[k * 2 + 1], bx = p[j * 2], bz = p[j * 2 + 1];
            double len = Math.hypot(bx - ax, bz - az);
            double onx = s * (bz - az) / len, onz = -s * (bx - ax) / len;
            V out = new V(onx, 0, onz);
            double gTop = low ? wallTop : base + g;
            // Ombre des immeubles voisins : hauteur d'ombre mesurée en trois points de la façade (si elle voit le soleil).
            int parts = occ != null && onx * sunX + onz * sunZ > 0.02 && len > 1.5 ? 3 : 1;
            for (int q = 0; q < parts; q++) {
                double t0 = q / (double) parts, t1 = (q + 1) / (double) parts, tm = (t0 + t1) / 2;
                double hs = Double.NEGATIVE_INFINITY;
                if (parts > 1) {
                    double qx = ax + (bx - ax) * tm + onx * 0.15, qz = az + (bz - az) * tm + onz * 0.15;
                    hs = occ.shadowHeight(qx, qz, sunX, sunZ, sunK, base);
                }
                double xa = ax + (bx - ax) * t0, za = az + (bz - az) * t0, xb = ax + (bx - ax) * t1, zb = az + (bz - az) * t1;
                float u0 = (float) ((per + len * t0) / BAY + uOff), u1 = (float) ((per + len * t1) / BAY + uOff);
                if (wallBottom < gTop) wall(tint, groundKind, band, nuance, xa, za, xb, zb, wallBottom, gTop, u0, u1, gTop, GROUND, out, hs);
                if (!low && wallTop > Math.max(base + g, wallBottom) + 0.3) wall(tint, upper, band, nuance, xa, za, xb, zb, Math.max(base + g, wallBottom), wallTop, u0, u1, yT, FLOOR, out, hs);
            }
            per += len;
        }

        // ---------------------------------------------------------------- bandeau et corniche
        if (!tower && !low && mid) band(p, offset(p, m, s, 0.14), m, base + g, base + g + 0.32, STONE, STONE_SHADE);
        if (cornice > 0) band(p, offset(p, m, s, corOut), m, wallTop, top, tower ? TOWER_SLAB : STONE, UNDER);

        // ---------------------------------------------------------------- toit
        if (hip) {
            double[] eave = offset(p, m, s, 0.45);
            Color tile = TERRACOTTA.deriveColor(r1 * 16 - 8, 0.9 + 0.2 * r2, 0.85 + 0.25 * r3, 1);
            // Débord du toit : sous-face sombre.
            for (int k = 0; k < m; k++) {
                int j = (k + 1) % m;
                P.quad(new V(p[k * 2], top, p[k * 2 + 1]), new V(p[j * 2], top, p[j * 2 + 1]),
                        new V(eave[j * 2], top, eave[j * 2 + 1]), new V(eave[k * 2], top, eave[k * 2 + 1]), UNDER, MeshBuilder.UP.mul(-1));
            }
            // Tuiles photographiées si la photo est là (sinon aplat de terre cuite).
            roofMesh = Textures.roofTiles() != null ? L.roof(band, nuance) : null;
            if (m == 4) hipRoof(eave, top + 0.02, tile);
            else pyramid(eave, m, cx, cz, top + 0.02, Math.min(3.0, Math.sqrt(absArea) * 0.22), tile);
        } else {
            Color terrace = (tower ? TOWER_SLAB : TERRACE).deriveColor(0, 1, 0.9 + 0.12 * r4, 1);
            List<int[]> tris = SceneryView.triangulate(p, m, area > 0);
            double ry = top - 0.04;
            for (int[] t : tris) {
                P.tri(new V(p[t[0] * 2], ry, p[t[0] * 2 + 1]), new V(p[t[1] * 2], ry, p[t[1] * 2 + 1]),
                        new V(p[t[2] * 2], ry, p[t[2] * 2 + 1]), terrace, MeshBuilder.UP);
            }
            rooftop(p, m, cx, cz, top, absArea, tower, r2, r3);
        }

        // ---------------------------------------------------------------- balcons en relief
        if (near && !tower && upper != 'p' && !low && floors >= 1) {
            per = 0;
            Color slab = upper == 's' ? TOWER_SLAB : STONE;
            for (int k = 0; k < m; k++) {
                int j = (k + 1) % m;
                double ax = p[k * 2], az = p[k * 2 + 1], bx = p[j * 2], bz = p[j * 2 + 1];
                double len = Math.hypot(bx - ax, bz - az);
                double ux = (bx - ax) / len, uz = (bz - az) / len, nx = s * uz, nz = -s * ux;
                double mx = (ax + bx) / 2, mz = (az + bz) / 2, tdx = tX - mx, tdz = tZ - mz, tl = Math.hypot(tdx, tdz);
                boolean facing = tl < 1e-6 || (nx * tdx + nz * tdz) / tl > 0.15;
                if (facing && len > 4.5) {
                    for (int f = 0; f < floors && f < 9; f++) {
                        double yf = base + g + f * FLOOR;
                        if (yf + 1.3 > wallTop) break;
                        if (upper == 's') {
                            balcony(ax, az, ux, uz, nx, nz, 0.4, len - 0.4, 1.0, yf, slab);
                        } else {
                            // Un balcon devant chaque fenêtre (centre de travée de la texture).
                            for (int w = (int) Math.ceil(per / BAY + uOff - 0.5) - 1; ; w++) {
                                double sw = (w + 0.5 - uOff) * BAY - per;
                                if (sw > len - 1.15) break;
                                if (sw < 1.15) continue;
                                balcony(ax, az, ux, uz, nx, nz, sw - 1.0, sw + 1.0, 0.75, yf, slab);
                            }
                        }
                    }
                }
                per += len;
            }
        }
    }

    /**
     * Pan de mur de y0 à y1, coupé à la hauteur d'ombre hs : en dessous, matériau à l'ombre d'un voisin. La texture
     * est calée par vTop (hauteur où v = 0) et tile (hauteur d'une répétition).
     */
    private void wall(String tint, char kind, int band, int nuance, double ax, double az, double bx, double bz,
                      double y0, double y1, float u0, float u1, double vTop, double tile, V out, double hs) {
        if (hs > y0) {
            double ys = Math.min(hs, y1);
            L.riviera(tint, kind, band, true, nuance).quadUV(new V(ax, y0, az), new V(bx, y0, bz), new V(bx, ys, bz), new V(ax, ys, az),
                    u0, (float) ((vTop - y0) / tile), u1, (float) ((vTop - ys) / tile), out);
        }
        if (hs < y1) {
            double yl = Math.max(hs, y0);
            L.riviera(tint, kind, band, false, nuance).quadUV(new V(ax, yl, az), new V(bx, yl, bz), new V(bx, y1, bz), new V(ax, y1, az),
                    u0, (float) ((vTop - yl) / tile), u1, (float) ((vTop - y1) / tile), out);
        }
    }

    /** Saillie horizontale (bandeau, corniche) : face avant, dessus, dessous ombré. */
    private void band(double[] p, double[] o, int m, double y0, double y1, Color front, Color under) {
        for (int k = 0; k < m; k++) {
            int j = (k + 1) % m;
            V a0 = new V(p[k * 2], y0, p[k * 2 + 1]), b0 = new V(p[j * 2], y0, p[j * 2 + 1]);
            V oa0 = new V(o[k * 2], y0, o[k * 2 + 1]), ob0 = new V(o[j * 2], y0, o[j * 2 + 1]);
            V oa1 = new V(o[k * 2], y1, o[k * 2 + 1]), ob1 = new V(o[j * 2], y1, o[j * 2 + 1]);
            V a1 = new V(p[k * 2], y1, p[k * 2 + 1]), b1 = new V(p[j * 2], y1, p[j * 2 + 1]);
            V out = new V((o[k * 2] + o[j * 2]) / 2 - (p[k * 2] + p[j * 2]) / 2, 0, (o[k * 2 + 1] + o[j * 2 + 1]) / 2 - (p[k * 2 + 1] + p[j * 2 + 1]) / 2);
            P.quad(oa0, ob0, ob1, oa1, front, out);
            P.quad(a1, b1, ob1, oa1, front, MeshBuilder.UP);
            P.quad(a0, b0, ob0, oa0, under, MeshBuilder.UP.mul(-1));
        }
    }

    /** Toit en croupe sur un plan à 4 côtés : faîtage dans le sens de la longueur. */
    private void hipRoof(double[] o, double y, Color tile) {
        V A = new V(o[0], y, o[1]), B = new V(o[2], y, o[3]), C = new V(o[4], y, o[5]), D = new V(o[6], y, o[7]);
        if (dist(A, B) + dist(C, D) < dist(B, C) + dist(D, A)) { V t = A; A = B; B = C; C = D; D = t; }
        double len = (dist(A, B) + dist(C, D)) / 2, wid = (dist(B, C) + dist(D, A)) / 2;
        V M = A.add(B).add(C).add(D).mul(0.25);
        V u = B.sub(A).add(C.sub(D));
        double ul = Math.hypot(u.x(), u.z());
        u = new V(u.x() / ul, 0, u.z() / ul);
        double r = Math.max(0, (len - wid) / 2), H = Math.min(3.4, wid * 0.33);
        V R1 = new V(M.x() - u.x() * r, y + H, M.z() - u.z() * r), R2 = new V(M.x() + u.x() * r, y + H, M.z() + u.z() * r);
        roofTri(A, B, R2, A, B, M, tile);
        roofTri(A, R2, R1, A, B, M, tile);
        roofTri(B, C, R2, B, C, M, tile);
        roofTri(C, D, R1, C, D, M, tile);
        roofTri(C, R1, R2, C, D, M, tile);
        roofTri(D, A, R1, D, A, M, tile);
    }

    private void pyramid(double[] o, int m, double cx, double cz, double y, double H, Color tile) {
        V apex = new V(cx, y + H, cz), M = new V(cx, y, cz);
        for (int k = 0; k < m; k++) {
            int j = (k + 1) % m;
            V a = new V(o[k * 2], y, o[k * 2 + 1]), b = new V(o[j * 2], y, o[j * 2 + 1]);
            roofTri(a, b, apex, a, b, M, tile);
        }
    }

    /** Maillage des tuiles photographiées de l'immeuble en cours (null : aplat de palette). */
    private MeshBuilder roofMesh;

    /**
     * Triangle d'un pan de toit : rangées de tuiles le long de l'égout (e0 -> e1), tuiles dans le sens de la pente
     * (une répétition de la photo tous les 2,5 m).
     */
    private void roofTri(V a, V b, V c, V e0, V e1, V center, Color tile) {
        V hint = slope(e0, e1, center);
        if (roofMesh == null) { P.tri(a, b, c, tile, hint); return; }
        double ex = e1.x() - e0.x(), ez = e1.z() - e0.z(), el = Math.hypot(ex, ez);
        ex /= el; ez /= el;
        double ix = -ez, iz = ex; // vers l'intérieur du toit
        if (ix * (center.x() - e0.x()) + iz * (center.z() - e0.z()) < 0) { ix = -ix; iz = -iz; }
        double T = 2.5;
        float[] u = new float[3], v = new float[3];
        V[] q = {a, b, c};
        for (int k = 0; k < 3; k++) {
            double dx = q[k].x() - e0.x(), dz = q[k].z() - e0.z();
            u[k] = (float) ((dx * ex + dz * ez) / T);
            v[k] = (float) (-(dx * ix + dz * iz) * 1.25 / T); // 1,25 : longueur de pente pour une pente de ~35°
        }
        roofMesh.triUV(a, b, c, u[0], v[0], u[1], v[1], u[2], v[2], hint);
    }

    private static V slope(V a, V b, V center) {
        V mid = a.add(b).mul(0.5);
        return new V(mid.x() - center.x(), 1.2, mid.z() - center.z());
    }

    /** Toit-terrasse : cage d'escalier et machinerie, pergola ou citerne sur les grands toits. */
    private void rooftop(double[] p, int m, double cx, double cz, double top, double area, boolean tower, double r2, double r3) {
        if (area < 70 || !inside(p, m, cx, cz)) return;
        // Axe du plus long côté, pour aligner les édicules sur le bâtiment.
        double bx = 1, bz = 0, bl = 0;
        for (int k = 0; k < m; k++) {
            int j = (k + 1) % m;
            double dx = p[j * 2] - p[k * 2], dz = p[j * 2 + 1] - p[k * 2 + 1], l = Math.hypot(dx, dz);
            if (l > bl) { bl = l; bx = dx / l; bz = dz / l; }
        }
        double size = tower ? Math.min(7, Math.sqrt(area) * 0.25) : 1.4;
        P.box(cx, top, cz, bx * size, bz * size, -bz * size * 0.8, bx * size * 0.8, tower ? 3.2 : 2.5, HOUSING.darker(), HOUSING);
        if (!tower && area > 350) {
            double ox = cx + bx * 5, oz = cz + bz * 5;
            if (!inside(p, m, ox, oz)) return;
            if (r2 < 0.5) {
                // Pergola : quatre poteaux et un toit de lattes.
                Color wood = Color.web("#efece6");
                for (int a = -1; a <= 1; a += 2) for (int b = -1; b <= 1; b += 2)
                    P.box(ox + bx * a * 1.6 - bz * b * 1.2, top, oz + bz * a * 1.6 + bx * b * 1.2, bx * 0.06, bz * 0.06, -bz * 0.06, bx * 0.06, 2.4, wood, wood);
                P.box(ox, top + 2.4, oz, bx * 1.8, bz * 1.8, -bz * 1.4, bx * 1.4, 0.12, Color.web("#d8d2c6"), wood);
            } else {
                P.box(ox, top, oz, bx * 0.9, bz * 0.9, -bz * 0.9, bx * 0.9, 1.8 + r3, Color.web("#b9bcbf"), Color.web("#cfd1d3"));
            }
        }
    }

    /** Balcon : dalle en pierre en saillie et garde-corps en fer forgé (transparent). */
    private void balcony(double ax, double az, double ux, double uz, double nx, double nz, double s0, double s1, double depth, double y, Color slab) {
        double th = 0.16;
        V e0 = new V(ax + ux * s0, y, az + uz * s0), e1 = new V(ax + ux * s1, y, az + uz * s1);
        V f0 = new V(e0.x() + nx * depth, y, e0.z() + nz * depth), f1 = new V(e1.x() + nx * depth, y, e1.z() + nz * depth);
        V down = new V(0, -th, 0), n = new V(nx, 0, nz), u = new V(ux, 0, uz);
        P.quad(e0, e1, f1, f0, slab, MeshBuilder.UP);
        P.quad(e0.add(down), e1.add(down), f1.add(down), f0.add(down), UNDER, MeshBuilder.UP.mul(-1));
        P.quad(f0.add(down), f1.add(down), f1, f0, slab, n);
        P.quad(e0.add(down), f0.add(down), f0, e0, slab, u.mul(-1));
        P.quad(e1.add(down), f1.add(down), f1, e1, slab, u);
        V up = new V(0, 1.0, 0);
        float w = (float) ((s1 - s0) / 0.6), d = (float) (depth / 0.6);
        L.railing.quadUV(f0, f1, f1.add(up), f0.add(up), 0, 1, w, 0, n);
        L.railing.quadUV(e0, f0, f0.add(up), e0.add(up), 0, 1, d, 0, u.mul(-1));
        L.railing.quadUV(e1, f1, f1.add(up), e1.add(up), 0, 1, d, 0, u);
    }

    // ------------------------------------------------------------------ géométrie du plan

    /** Contour sans point de fermeture répété ni sommets confondus. */
    private static double[] clean(double[] p) {
        int m = p.length / 2;
        if (m > 2 && p[0] == p[(m - 1) * 2] && p[1] == p[(m - 1) * 2 + 1]) m--;
        double[] q = new double[m * 2];
        int n = 0;
        for (int k = 0; k < m; k++) {
            double x = p[k * 2], z = p[k * 2 + 1];
            if (n > 0 && Math.hypot(x - q[(n - 1) * 2], z - q[(n - 1) * 2 + 1]) < 0.25) continue;
            q[n * 2] = x;
            q[n * 2 + 1] = z;
            n++;
        }
        if (n > 2 && Math.hypot(q[0] - q[(n - 1) * 2], q[1] - q[(n - 1) * 2 + 1]) < 0.25) n--;
        return java.util.Arrays.copyOf(q, Math.max(0, n) * 2);
    }

    /** Contour décalé vers l'extérieur de d (onglets bornés aux angles aigus). */
    private static double[] offset(double[] p, int m, double s, double d) {
        double[] o = new double[m * 2];
        for (int k = 0; k < m; k++) {
            int a = (k - 1 + m) % m, b = (k + 1) % m;
            double d1x = p[k * 2] - p[a * 2], d1z = p[k * 2 + 1] - p[a * 2 + 1], l1 = Math.hypot(d1x, d1z);
            double d2x = p[b * 2] - p[k * 2], d2z = p[b * 2 + 1] - p[k * 2 + 1], l2 = Math.hypot(d2x, d2z);
            double n1x = s * d1z / l1, n1z = -s * d1x / l1, n2x = s * d2z / l2, n2z = -s * d2x / l2;
            double bx = n1x + n2x, bz = n1z + n2z, bl = Math.hypot(bx, bz);
            if (bl < 1e-6) { bx = n1x; bz = n1z; bl = 1; }
            bx /= bl;
            bz /= bl;
            double cos = bx * n1x + bz * n1z, k2 = d / Math.max(0.45, cos);
            o[k * 2] = p[k * 2] + bx * k2;
            o[k * 2 + 1] = p[k * 2 + 1] + bz * k2;
        }
        return o;
    }

    private static boolean convex(double[] p, int m) {
        int sign = 0;
        for (int k = 0; k < m; k++) {
            int a = k, b = (k + 1) % m, c = (k + 2) % m;
            double cr = (p[b * 2] - p[a * 2]) * (p[c * 2 + 1] - p[b * 2 + 1]) - (p[b * 2 + 1] - p[a * 2 + 1]) * (p[c * 2] - p[b * 2]);
            if (Math.abs(cr) < 1e-6) continue;
            int sg = cr > 0 ? 1 : -1;
            if (sign == 0) sign = sg;
            else if (sg != sign) return false;
        }
        return true;
    }

    /** Le point est-il à moins de d du contour ? */
    private static boolean nearEdge(double[] p, int m, double x, double z, double d) {
        for (int k = 0; k < m; k++) {
            int j = (k + 1) % m;
            double ax = p[k * 2], az = p[k * 2 + 1], ex = p[j * 2] - ax, ez = p[j * 2 + 1] - az, l2 = ex * ex + ez * ez;
            double t = l2 < 1e-9 ? 0 : Math.max(0, Math.min(1, ((x - ax) * ex + (z - az) * ez) / l2));
            if (Math.hypot(ax + ex * t - x, az + ez * t - z) < d) return true;
        }
        return false;
    }

    private static boolean inside(double[] p, int m, double x, double z) {
        boolean in = false;
        for (int k = 0, j = m - 1; k < m; j = k++) {
            double xi = p[k * 2], zi = p[k * 2 + 1], xj = p[j * 2], zj = p[j * 2 + 1];
            if ((zi > z) != (zj > z) && x < (xj - xi) * (z - zi) / (zj - zi) + xi) in = !in;
        }
        return in;
    }

    private static double dist(V a, V b) { return Math.hypot(a.x() - b.x(), a.z() - b.z()); }

    private static double rnd(long seed, int k) {
        long h = seed * 0x9E3779B97F4A7C15L + k * 0xBF58476D1CE4E5B9L;
        h ^= h >>> 31;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 29;
        return (h >>> 11) / (double) (1L << 53);
    }
}
