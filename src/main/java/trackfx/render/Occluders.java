package trackfx.render;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import trackfx.data.SceneData;

/**
 * Bâtiments rangés dans une grille (cases de 40 m) pour lancer vite des rayons vers le soleil : ombres portées sur la
 * piste et sur les façades voisines (JavaFX ne calcule pas d'ombres).
 */
final class Occluders {
    static final double CELL = 40;
    private final List<double[]> polys = new ArrayList<>();
    private final List<double[]> boxes = new ArrayList<>(); // minX, minZ, maxX, maxZ, top
    private final Map<Long, List<Integer>> grid = new HashMap<>();
    private final int[] stamp;
    private int tick;
    private double maxTop = -1e9;

    Occluders(List<SceneData.Building> buildings) {
        for (SceneData.Building B : buildings) {
            double[] p = B.p;
            int m = p.length / 2;
            if (m < 3) continue;
            double x0 = 1e18, z0 = 1e18, x1 = -1e18, z1 = -1e18;
            for (int k = 0; k < m; k++) {
                x0 = Math.min(x0, p[k * 2]); x1 = Math.max(x1, p[k * 2]);
                z0 = Math.min(z0, p[k * 2 + 1]); z1 = Math.max(z1, p[k * 2 + 1]);
            }
            int id = polys.size();
            polys.add(p);
            boxes.add(new double[]{x0, z0, x1, z1, B.top});
            maxTop = Math.max(maxTop, B.top);
            for (long gx = (long) Math.floor(x0 / CELL); gx <= (long) Math.floor(x1 / CELL); gx++)
                for (long gz = (long) Math.floor(z0 / CELL); gz <= (long) Math.floor(z1 / CELL); gz++)
                    grid.computeIfAbsent(gx * 1_000_003L + gz, q -> new ArrayList<>()).add(id);
        }
        stamp = new int[polys.size()];
    }

    /** Le rayon parti de (x, y, z) vers le soleil (direction horizontale sx, sz ; montée k par mètre) est-il caché ? */
    boolean shadowed(double x, double y, double z, double sx, double sz, double k) {
        return shadowHeight(x, z, sx, sz, k, y) > y;
    }

    /**
     * Hauteur jusqu'à laquelle un point de la verticale (x, z) est à l'ombre des bâtiments situés vers le soleil
     * (-infini si aucun). {@code yFrom} : bas de la verticale, pour borner la recherche.
     */
    double shadowHeight(double x, double z, double sx, double sz, double k, double yFrom) {
        double rMax = Math.min(320, (maxTop - yFrom) / k);
        double best = Double.NEGATIVE_INFINITY;
        if (rMax <= 0) return best;
        tick++;
        for (double r = 0; r <= rMax + CELL; r += CELL * 0.5) {
            double qx = x + sx * r, qz = z + sz * r;
            long gx = (long) Math.floor(qx / CELL), gz = (long) Math.floor(qz / CELL);
            for (long dx = -1; dx <= 1; dx++) for (long dz = -1; dz <= 1; dz++) {
                List<Integer> ids = grid.get((gx + dx) * 1_000_003L + gz + dz);
                if (ids == null) continue;
                for (int id : ids) {
                    if (stamp[id] == tick) continue;
                    stamp[id] = tick;
                    double top = boxes.get(id)[4];
                    if (top <= yFrom + 0.3) continue;
                    double rIn = entry(polys.get(id), x, z, sx, sz);
                    if (rIn >= 0 && rIn <= rMax) best = Math.max(best, top - rIn * k);
                }
            }
        }
        return best;
    }

    /** Distance horizontale à laquelle le rayon entre dans le polygone (0 si dedans, -1 s'il le manque). */
    static double entry(double[] p, double x, double z, double sx, double sz) {
        int m = p.length / 2;
        boolean in = false;
        double best = Double.POSITIVE_INFINITY;
        for (int a = 0, b = m - 1; a < m; b = a++) {
            double ax = p[a * 2], az = p[a * 2 + 1], bx = p[b * 2], bz = p[b * 2 + 1];
            if ((az > z) != (bz > z) && x < (bx - ax) * (z - az) / (bz - az) + ax) in = !in;
            double ex = bx - ax, ez = bz - az, den = sx * ez - sz * ex;
            if (Math.abs(den) < 1e-12) continue;
            double wx = ax - x, wz = az - z;
            double t = (wx * ez - wz * ex) / den, u = (wx * sz - wz * sx) / den;
            if (t >= 0 && u >= 0 && u <= 1) best = Math.min(best, t);
        }
        return in ? 0 : best == Double.POSITIVE_INFINITY ? -1 : best;
    }
}
