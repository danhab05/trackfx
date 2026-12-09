package trackfx.data;

import java.util.Random;

import trackfx.sim.TrackFile;

/**
 * Circuit ovale généré (étape 1 du projet) : deux lignes droites de 650 m et deux virages de 70 m de rayon, tournés
 * à gauche. Herbe à l'intérieur, dégagement en asphalte puis mur à l'extérieur, limites de piste contrôlées.
 */
public final class OvalTrack {
    private OvalTrack() {}

    public static final double STRAIGHT = 650, RADIUS = 70, HALF_WIDTH = 8;
    /** Hauteur de la piste au-dessus du terrain. */
    static final double TRACK_Y = 0.2;

    public static TrackFile track() {
        double total = 2 * STRAIGHT + 2 * Math.PI * RADIUS;
        int n = (int) Math.round(total);
        double step = total / n;
        TrackFile t = new TrackFile();
        t.id = "oval";
        t.name = "Ovale TrackFX";
        t.country = "FR";
        t.points = new double[n * 3];
        t.halfWidth = new double[n];
        t.limitLeft = new double[n];
        t.limitRight = new double[n];
        t.runoffLeft = new String[n];
        t.runoffRight = new String[n];
        for (int i = 0; i < n; i++) {
            double[] p = at(i * step);
            t.points[i * 3] = p[0];
            t.points[i * 3 + 1] = TRACK_Y;
            t.points[i * 3 + 2] = p[1];
            t.halfWidth[i] = HALF_WIDTH;
            t.limitLeft[i] = HALF_WIDTH + 24; // herbe de l'intérieur
            t.limitRight[i] = HALF_WIDTH + 6; // dégagement puis mur
            t.runoffLeft[i] = "a2r94";
            t.runoffRight[i] = "a3p1a2";
        }
        double q = STRAIGHT / 2;
        int turn1 = (int) Math.round((q + Math.PI * RADIUS / 2) / step);
        int turn2 = (int) Math.round((q + Math.PI * RADIUS + STRAIGHT + Math.PI * RADIUS / 2) / step);
        t.checkpoints = new int[]{n / 6, n / 3, n / 2, 2 * n / 3, 5 * n / 6};
        t.sectorEnds = new int[]{1, 3};
        t.corners.add(new TrackFile.Corner("Virage 1", turn1));
        t.corners.add(new TrackFile.Corner("Virage 2", turn2));
        t.gridOffset = 8;
        t.attribution = "Circuit ovale généré par TrackFX";
        t.hudTower = "OVALE";
        t.hudMap = "OVALE TRACKFX";
        t.hudTitle = "Ovale";
        t.permanent = true;
        t.setupDrag = 0.0011;
        t.setupGripAero = 0.0062;
        return t;
    }

    /** Point de l'axe à l'abscisse s : départ au milieu de la ligne droite principale, cap vers l'est (+x). */
    static double[] at(double s) {
        double q = STRAIGHT / 2, arc = Math.PI * RADIUS;
        if (s < q) return new double[]{s, 0};
        s -= q;
        if (s < arc) { // virage 1, centre (q, -R), on tourne à gauche (vers le nord, -z)
            double a = s / RADIUS;
            return new double[]{q + RADIUS * Math.sin(a), -RADIUS + RADIUS * Math.cos(a)};
        }
        s -= arc;
        if (s < STRAIGHT) return new double[]{q - s, -2 * RADIUS};
        s -= STRAIGHT;
        if (s < arc) { // virage 2, centre (-q, -R)
            double a = s / RADIUS;
            return new double[]{-q - RADIUS * Math.sin(a), -RADIUS - RADIUS * Math.cos(a)};
        }
        s -= arc;
        return new double[]{-q + s, 0};
    }

    public static SceneData scene() {
        SceneData s = new SceneData();
        double minX = -STRAIGHT / 2 - RADIUS - 320, maxX = STRAIGHT / 2 + RADIUS + 320;
        double minZ = -2 * RADIUS - 320, maxZ = 320;
        SceneData.HeightGrid g = new SceneData.HeightGrid();
        g.cell = 20;
        g.originX = minX;
        g.originZ = minZ;
        g.nx = (int) Math.ceil((maxX - minX) / g.cell) + 1;
        g.nz = (int) Math.ceil((maxZ - minZ) / g.cell) + 1;
        g.heights = new double[g.nx * g.nz];
        g.kinds = new int[g.nx * g.nz];
        Random rnd = new Random(7);
        for (int j = 0; j < g.nz; j++) {
            for (int i = 0; i < g.nx; i++) {
                double x = minX + i * g.cell, z = minZ + j * g.cell;
                // Distance à l'ovale : plat près de la piste, petites collines au loin.
                double dx = Math.max(0, Math.abs(x) - STRAIGHT / 2), dz = z + RADIUS;
                double r = Math.sqrt(dx * dx + dz * dz) - RADIUS;
                double far = Math.max(0, r - 90);
                // Le sol reste au-dessus de 0 (pas de mer) ; la piste est surélevée de 20 cm (voir track()).
                g.heights[j * g.nx + i] = far * far * 0.0009 + (far > 0 ? rnd.nextDouble() * Math.min(4, far * 0.05) : 0);
                g.kinds[j * g.nx + i] = far > 120 ? 4 : 1;
            }
        }
        s.terrain = g;
        // Mur extérieur sur tout le tour, avec bannières ; glissière basse à l'intérieur.
        int n = (int) Math.round(2 * STRAIGHT + 2 * Math.PI * RADIUS);
        s.barriers.add(range(0, n - 1, 1, 0, "trackfx"));
        s.barriers.add(range(0, n - 1, -1, 1, null));
        s.fences.add(range(0, n - 1, 1, 0, null));
        // Tribunes le long des deux lignes droites (extérieur).
        int q = (int) Math.round(STRAIGHT / 2);
        s.grandstands.add(range(n - q + 40, q - 40, 1, 18, null, 8));
        int back = (int) Math.round(STRAIGHT / 2 + Math.PI * RADIUS);
        s.grandstands.add(range(back + 120, back + STRAIGHT_INT - 120, 1, 12, null, 8));
        s.bridges.add(range(170, 170, 0, 0, "trackfx"));
        // Arbres autour du circuit.
        Random t = new Random(42);
        double[] trees = new double[4 * 700];
        int k = 0;
        while (k < trees.length) {
            double x = minX + 40 + t.nextDouble() * (maxX - minX - 80), z = minZ + 40 + t.nextDouble() * (maxZ - minZ - 80);
            double dx = Math.max(0, Math.abs(x) - STRAIGHT / 2), dz = z + RADIUS;
            double r = Math.sqrt(dx * dx + dz * dz) - RADIUS;
            if (r > -60 && r < 70) continue; // ni sur la piste, ni sur les tribunes
            if (Math.abs(x) < 200 && z > 20 && z < 120) continue; // paddock
            trees[k++] = x;
            trees[k++] = g.heightAt(x, z);
            trees[k++] = z;
            trees[k++] = 0.8 + t.nextDouble() * 0.6;
        }
        s.trees = trees;
        // Paddock et tour de contrôle derrière la ligne droite principale.
        s.buildings.add(box(-150, 60, 300, 24, 0, 9, 3));
        s.buildings.add(box(-20, 42, 16, 14, 0, 26, 6));
        s.buildings.add(box(160, 70, 70, 30, 0, 12, 1));
        s.sky = "day";
        s.flora = "mediterranean";
        s.arch = "modern";
        return s;
    }

    private static final int STRAIGHT_INT = (int) STRAIGHT;

    private static SceneData.Range range(int from, int to, int side, double a, String brand) { return range(from, to, side, a, brand, 0); }

    private static SceneData.Range range(int from, int to, int side, double a, String brand, double b) {
        SceneData.Range r = new SceneData.Range();
        r.from = from; r.to = to; r.side = side; r.a = a; r.b = b; r.brand = brand;
        return r;
    }

    private static SceneData.Building box(double x, double z, double w, double d, double base, double top, int color) {
        SceneData.Building b = new SceneData.Building();
        b.p = new double[]{x, z, x + w, z, x + w, z + d, x, z + d};
        b.base = base;
        b.top = top;
        b.color = color;
        return b;
    }
}
