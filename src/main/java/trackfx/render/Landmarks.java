package trackfx.render;

import java.util.ArrayList;
import java.util.List;

import javafx.scene.Group;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.shape.CullFace;
import javafx.scene.shape.MeshView;
import trackfx.data.SceneData;
import trackfx.sim.Track;

/**
 * Monuments de Monaco modélisés dans Blender (blender/build_monaco.py -> resources/trackfx/models/monaco) et posés à
 * la place des bâtiments OpenStreetMap correspondants (repérés par leur style) : Casino, palaces Belle Époque
 * (Hôtel de Paris, Café de Paris), chapelle Sainte-Dévote, Palais princier.
 *
 * <p>Chaque modèle est ajusté au plus petit rectangle qui contient l'emprise réelle, façade (+X du modèle) tournée
 * vers la piste, posé au niveau du terrain devant la façade (les soubassements descendent sous le sol), puis reçoit
 * les textures photographiques selon le nom de ses matériaux et la brume de sa distance.
 */
final class Landmarks {
    private Landmarks() {}

    private static final String DIR = "/trackfx/models/monaco/";
    /** Centre de la place du Casino (repère circuit de Monaco), entre le Casino, l'Hôtel de Paris et le Café de Paris. */
    private static final double SQUARE_X = 537, SQUARE_Z = -480;

    /** Modèle qui remplace ce bâtiment, ou null. */
    static String modelFor(SceneData scene, SceneData.Building b) {
        if (!"mediterranean".equals(scene.flora)) return null;
        double area = Math.abs(area(b.p));
        String m = switch (b.style) {
            case 1 -> "casino";
            case 2 -> "belle_epoque";
            case 12 -> "chapel";
            case 3 -> b.top - b.base < 30 ? "palace" : null; // le Musée océanographique (falaise de 60 m) reste généré
            default -> null;
        };
        if (m == null || area < (b.style == 12 ? 150 : 400)) return null;
        return Landmarks.class.getResource(DIR + m + ".obj") != null ? m : null;
    }

    /**
     * Groupe des monuments placés.
     *
     * @param haze couleur de brume ; hazeGain 0 la nuit
     */
    static Group build(SceneData scene, Track track, Color haze, double hazeGain) {
        Group g = new Group();
        int k = (track.n + 3) / 4;
        double[] trx = new double[k], trz = new double[k];
        for (int i = 0; i < k; i++) { trx[i] = track.px[i * 4]; trz[i] = track.pz[i * 4]; }
        for (SceneData.Building b : scene.buildings) {
            String name = modelFor(scene, b);
            if (name == null) continue;
            ObjModel model = ObjModel.load(DIR + name + ".obj");
            place(g, model, b, scene, track, trx, trz, haze, hazeGain);
        }
        return g;
    }

    private static void place(Group g, ObjModel model, SceneData.Building b, SceneData scene, Track track, double[] trx, double[] trz, Color haze, double hazeGain) {
        double[] p = b.p;
        int m = p.length / 2;
        // Plus petit rectangle englobant (direction de chaque côté essayée).
        double bestArea = Double.POSITIVE_INFINITY, ax = 1, az = 0, a0 = 0, a1 = 0, b0 = 0, b1 = 0;
        for (int e = 0; e < m; e++) {
            int f = (e + 1) % m;
            double dx = p[f * 2] - p[e * 2], dz = p[f * 2 + 1] - p[e * 2 + 1], l = Math.hypot(dx, dz);
            if (l < 1e-6) continue;
            dx /= l; dz /= l;
            double mina = 1e18, maxa = -1e18, minb = 1e18, maxb = -1e18;
            for (int q = 0; q < m; q++) {
                double u = p[q * 2] * dx + p[q * 2 + 1] * dz, v = -p[q * 2] * dz + p[q * 2 + 1] * dx;
                mina = Math.min(mina, u); maxa = Math.max(maxa, u); minb = Math.min(minb, v); maxb = Math.max(maxb, v);
            }
            double ar = (maxa - mina) * (maxb - minb);
            if (ar < bestArea) { bestArea = ar; ax = dx; az = dz; a0 = mina; a1 = maxa; b0 = minb; b1 = maxb; }
        }
        double bx = -az, bz = ax; // second axe du rectangle
        double ca = (a0 + a1) / 2, cb = (b0 + b1) / 2;
        double cx = ax * ca + bx * cb, cz = az * ca + bz * cb;
        // Piste la plus proche : la façade la regarde.
        double best = Double.POSITIVE_INFINITY, tx = cx + 1, tz = cz;
        for (int i = 0; i < trx.length; i++) {
            double d = (trx[i] - cx) * (trx[i] - cx) + (trz[i] - cz) * (trz[i] - cz);
            if (d < best) { best = d; tx = trx[i]; tz = trz[i]; }
        }
        double dirx = tx - cx, dirz = tz - cz;
        // Place du Casino : le Casino, l'Hôtel de Paris et le Café de Paris ont leur façade sur la place, pas sur la
        // route la plus proche (la descente vers Mirabeau passe derrière le Casino).
        if ((b.style == 1 || b.style == 2) && Math.hypot(cx - SQUARE_X, cz - SQUARE_Z) < 200) { dirx = SQUARE_X - cx; dirz = SQUARE_Z - cz; }
        double[][] axes = {{ax, az, a1 - a0, b1 - b0}, {-ax, -az, a1 - a0, b1 - b0}, {bx, bz, b1 - b0, a1 - a0}, {-bx, -bz, b1 - b0, a1 - a0}};
        double[] fwd = axes[0];
        for (double[] a : axes) if (a[0] * dirx + a[1] * dirz > fwd[0] * dirx + fwd[1] * dirz) fwd = a;
        double fx = fwd[0], fz = fwd[1], depth = fwd[2], width = fwd[3];
        double lx = fz, lz = -fx; // gauche (repère circuit : haut x avant)

        // Étendue du modèle (repère local JavaFX : x avant, y bas, z gauche).
        double minX = 1e18, maxX = -1e18, minZ = 1e18, maxZ = -1e18;
        for (ObjModel.Part part : model.parts) {
            var pts = part.mesh().getPoints();
            for (int i = 0; i < pts.size(); i += 3) {
                minX = Math.min(minX, pts.get(i)); maxX = Math.max(maxX, pts.get(i));
                minZ = Math.min(minZ, pts.get(i + 2)); maxZ = Math.max(maxZ, pts.get(i + 2));
            }
        }
        double sd = clamp(depth / (maxX - minX), 0.6, 2.2), sw = clamp(width / (maxZ - minZ), 0.6, 1.7), sv = clamp(sw, 0.85, 1.25);
        // Emprise du modèle (repère : u vers l'avant, v vers la gauche, depuis le centre du rectangle) : façade sur le
        // bord avant, centrée en largeur.
        double u1 = depth / 2, u0 = u1 - (maxX - minX) * sd, v1 = (maxZ - minZ) * sw / 2, v0 = -v1;
        // Jamais sur la piste : le rectangle englobant (et l'échelle minimale) peut déborder de l'emprise réelle.
        // On recule le côté fautif jusqu'à 2 m derrière les rails, du côté qui retire le moins de surface.
        for (int i = 0; i < track.n; i += 2) {
            double qx = track.px[i] - cx, qz = track.pz[i] - cz, pu = qx * fx + qz * fz, pv = qx * lx + qz * lz;
            double r = Math.max(track.ll[i], track.lr[i]) + 2;
            double du = Math.max(Math.max(u0 - pu, pu - u1), 0), dv = Math.max(Math.max(v0 - pv, pv - v1), 0);
            if (du * du + dv * dv >= r * r) continue;
            double[] loss = {pu - r > u0 ? (u1 - (pu - r)) * (v1 - v0) : Double.POSITIVE_INFINITY, // avant reculé
                    pu + r < u1 ? ((pu + r) - u0) * (v1 - v0) : Double.POSITIVE_INFINITY,      // arrière avancé
                    pv - r > v0 ? (v1 - (pv - r)) * (u1 - u0) : Double.POSITIVE_INFINITY,      // gauche rentrée
                    pv + r < v1 ? ((pv + r) - v0) * (u1 - u0) : Double.POSITIVE_INFINITY};     // droite rentrée
            int k = 0;
            for (int q = 1; q < 4; q++) if (loss[q] < loss[k]) k = q;
            if (loss[k] == Double.POSITIVE_INFINITY) continue;
            switch (k) {
                case 0 -> u1 = pu - r;
                case 1 -> u0 = pu + r;
                case 2 -> v1 = pv - r;
                default -> v0 = pv + r;
            }
        }
        sd = (u1 - u0) / (maxX - minX);
        sw = (v1 - v0) / (maxZ - minZ);
        double frontX = cx + fx * u1 + lx * (v0 + v1) / 2, frontZ = cz + fz * u1 + lz * (v0 + v1) / 2;
        double ox = frontX - fx * maxX * sd - lx * (minZ + maxZ) / 2 * sw;
        double oz = frontZ - fz * maxX * sd - lz * (minZ + maxZ) / 2 * sw;
        double ground = Math.max(b.base, terrainAt(scene.terrain, frontX - fx * 2, frontZ - fz * 2)) - 0.1;
        int band = Haze.band(Math.sqrt(best));
        for (ObjModel.Part part : model.parts) {
            // Géométrie placée calculée ici (et non par une transformation JavaFX) : avec un étirement différent
            // selon les axes, JavaFX fausse la longueur des normales et assombrit les façades étirées.
            MeshView v = new MeshView(placed(part.mesh(), fx, fz, lx, lz, sd, sv, sw, ox, ground, oz));
            v.setCullFace(CullFace.NONE);
            double f = Haze.fraction(band) * hazeGain;
            PhongMaterial mat = WorldView.hazed(material(part), f, haze, 1);
            if (mat.getDiffuseMap() == null) {
                // Sans texture, la couleur vient du matériau : brume appliquée à sa couleur (pas un blanc grisé).
                Color c = part.color();
                mat.setDiffuseColor(Color.color(c.getRed() * (1 - f), c.getGreen() * (1 - f), c.getBlue() * (1 - f)));
            }
            v.setMaterial(mat);
            g.getChildren().add(v);
        }
    }

    /**
     * Copie du maillage (repère local JavaFX du modèle : x avant, y bas, z gauche) posée dans le monde : avant f,
     * gauche l (repère circuit), échelles sd / sv / sw, origine (ox, ground, oz). Normales : transposée inverse,
     * renormalisées.
     */
    private static javafx.scene.shape.TriangleMesh placed(javafx.scene.shape.TriangleMesh src, double fx, double fz, double lx, double lz,
                                                          double sd, double sv, double sw, double ox, double ground, double oz) {
        javafx.scene.shape.TriangleMesh out = new javafx.scene.shape.TriangleMesh(javafx.scene.shape.VertexFormat.POINT_NORMAL_TEXCOORD);
        var sp = src.getPoints();
        float[] pts = new float[sp.size()];
        for (int i = 0; i < pts.length; i += 3) {
            double x = sp.get(i) * sd, y = sp.get(i + 1) * sv, z = sp.get(i + 2) * sw;
            // Circuit : P = O + f x + l z ; hauteur = sol - y. JavaFX : (Px, -hauteur, -Pz).
            pts[i] = (float) (ox + fx * x + lx * z);
            pts[i + 1] = (float) (y - ground);
            pts[i + 2] = (float) -(oz + fz * x + lz * z);
        }
        var sn = src.getNormals();
        float[] nrm = new float[sn.size()];
        for (int i = 0; i < nrm.length; i += 3) {
            double x = sn.get(i) / sd, y = sn.get(i + 1) / sv, z = sn.get(i + 2) / sw;
            double wx = fx * x + lx * z, wy = y, wz = -(fz * x + lz * z), l = Math.sqrt(wx * wx + wy * wy + wz * wz);
            if (l < 1e-9) l = 1;
            nrm[i] = (float) (wx / l);
            nrm[i + 1] = (float) (wy / l);
            nrm[i + 2] = (float) (wz / l);
        }
        out.getPoints().setAll(pts);
        out.getNormals().setAll(nrm);
        out.getTexCoords().setAll(src.getTexCoords());
        out.getFaces().setAll(src.getFaces());
        return out;
    }

    /** Matériau d'après le nom Blender : textures photographiques pour l'enduit, la pierre et les toits. */
    private static PhongMaterial material(ObjModel.Part p) {
        String n = p.material();
        Color c = p.color();
        PhongMaterial m = new PhongMaterial(Color.WHITE);
        Image img = null, bump = null;
        if (n.startsWith("plaster")) img = PhotoTextures.tinted("plastered_wall", c, 0.45, 512); // enduit lisse : grain doux, sans relief
        else if (n.startsWith("stone")) img = PhotoTextures.tinted("old_sandstone_02", c, 0.5, 512); // sans relief : il assombrissait la pierre
        else if (n.equals("roof_tiles")) { img = PhotoTextures.raw("clay_roof_tiles_02", "diff"); bump = PhotoTextures.normal("clay_roof_tiles_02"); }
        else if (n.equals("roof_slate")) { img = PhotoTextures.tinted("clay_roof_tiles_02", c, 0.7, 512); bump = PhotoTextures.normal("clay_roof_tiles_02"); }
        if (img != null) {
            m.setDiffuseMap(img);
            m.setBumpMap(bump);
            m.setSpecularColor(Color.rgb(22, 22, 22));
        } else {
            m.setDiffuseColor(c);
            switch (n) {
                case "gold" -> { m.setSpecularColor(Color.gray(0.85)); m.setSpecularPower(60); }
                case "glass" -> { m.setSpecularColor(Color.gray(0.75)); m.setSpecularPower(90); }
                case "roof_copper" -> { m.setSpecularColor(Color.gray(0.35)); m.setSpecularPower(30); }
                default -> m.setSpecularColor(Color.rgb(25, 25, 25));
            }
        }
        return m;
    }

    /** Hauteur du terrain détaillé (interpolée), ou -infini hors de la grille. */
    private static double terrainAt(SceneData.HeightGrid g, double x, double z) {
        if (g == null) return Double.NEGATIVE_INFINITY;
        double fx = (x - g.originX) / g.cell, fz = (z - g.originZ) / g.cell;
        int i = (int) Math.floor(fx), j = (int) Math.floor(fz);
        if (i < 0 || j < 0 || i + 1 >= g.nx || j + 1 >= g.nz) return Double.NEGATIVE_INFINITY;
        double u = fx - i, w = fz - j;
        return (g.h(i, j) * (1 - u) + g.h(i + 1, j) * u) * (1 - w) + (g.h(i, j + 1) * (1 - u) + g.h(i + 1, j + 1) * u) * w;
    }

    private static double area(double[] p) {
        int m = p.length / 2;
        double a = 0;
        for (int k = 0; k < m; k++) {
            int j = (k + 1) % m;
            a += p[k * 2] * p[j * 2 + 1] - p[j * 2] * p[k * 2 + 1];
        }
        return a / 2;
    }

    private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }
}
