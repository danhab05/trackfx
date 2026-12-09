package trackfx.data;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import trackfx.util.Json;

/** Décor d'un circuit (format "scene.json" du jeu web) : relief, bâtiments, arbres, bateaux, tribunes... Visuel seulement. */
public final class SceneData {
    public static final class HeightGrid {
        public double originX, originZ, cell;
        public int nx, nz;
        /** nx * nz hauteurs, ligne par ligne (z extérieur). La mer est sous 0. */
        public double[] heights;
        /** Nature du sol par sommet : 0 pavé, 1 herbe/parc, 2 fond marin, 3 roche, 4 colline boisée, 5 sol désertique. */
        public int[] kinds;

        public double h(int i, int j) { return heights[j * nx + i]; }

        /** Hauteur interpolée (mêmes triangles que le maillage du relief). */
        public double heightAt(double x, double z) {
            double fx = Math.max(0, Math.min(nx - 1.001, (x - originX) / cell));
            double fz = Math.max(0, Math.min(nz - 1.001, (z - originZ) / cell));
            int a = (int) Math.floor(fx), b = (int) Math.floor(fz);
            double u = fx - a, w = fz - b;
            double A = h(a, b), B = h(a + 1, b), C = h(a + 1, b + 1), D = h(a, b + 1);
            return u < w ? A + u * (C - D) + w * (D - A) : A + u * (B - A) + w * (C - B);
        }

        public boolean contains(double x, double z) {
            return x >= originX && z >= originZ && x <= originX + (nx - 1) * cell && z <= originZ + (nz - 1) * cell;
        }
    }

    public static final class Building {
        public double[] p; // x, z, ...
        public double base, top;
        public int color, style;
        public String facadeColor;
    }

    public static final class Poly {
        public double[] p;
        public double y;
        public int kind;
    }

    public static final class Road {
        public double[] p; // x, y, z, ...
        public double width;
        public int kind;
    }

    public static final class Range {
        public int from, to, side;
        public double a, b;
        public String brand;
    }

    public static final class Retaining {
        public double[] p; // x, z, footY, topY, ...
        public int side;
    }

    public HeightGrid terrain, far;
    public final List<Building> buildings = new ArrayList<>();
    public final List<Poly> piers = new ArrayList<>(), pools = new ArrayList<>();
    public final List<Road> roads = new ArrayList<>();
    /** [x, z, cap (rad), longueur] à la suite. */
    public double[] yachts = new double[0];
    /** [x, y, z, échelle] à la suite. */
    public double[] trees = new double[0];
    /** Grillages : plages d'échantillons et côté. */
    public final List<Range> fences = new ArrayList<>();
    /** Tribunes : [début, fin, côté, rangées (a), écart au rail (b), marque]. */
    public final List<Range> grandstands = new ArrayList<>();
    /** Rails : [début, fin, côté, style (a) : 0 mur, 1 glissière, 2 îlot, 3 pneus + grillage, 4 blocs bas, marque]. */
    public final List<Range> barriers = new ArrayList<>();
    /** Passerelles : échantillon. */
    public final List<Range> bridges = new ArrayList<>();
    public final List<Retaining> retaining = new ArrayList<>();
    public double[] pitLane;
    public int pitGarageSide;
    public String flora = "mediterranean", arch = "riviera", sky = "day";

    public static SceneData fromJson(Map<String, Object> m) {
        SceneData s = new SceneData();
        s.terrain = grid(m.get("terrain"));
        s.far = grid(m.get("far"));
        for (Object o : Json.list(m.get("buildings"))) {
            Map<String, Object> b = Json.obj(o);
            Building B = new Building();
            B.p = Json.doubles(b.get("p"));
            B.base = Json.num(b, "b", 0);
            B.top = Json.num(b, "t", 10);
            B.color = (int) Json.num(b, "c", 0);
            B.style = (int) Json.num(b, "s", 0);
            B.facadeColor = Json.str(b, "fc", null);
            s.buildings.add(B);
        }
        for (Object o : Json.list(m.get("piers"))) s.piers.add(poly(o));
        for (Object o : Json.list(m.get("pools"))) s.pools.add(poly(o));
        for (Object o : Json.list(m.get("roads"))) {
            Map<String, Object> r = Json.obj(o);
            Road R = new Road();
            R.p = Json.doubles(r.get("p"));
            R.width = Json.num(r, "w", 6);
            R.kind = (int) Json.num(r, "k", 0);
            s.roads.add(R);
        }
        if (m.get("yachts") != null) s.yachts = Json.doubles(m.get("yachts"));
        if (m.get("trees") != null) s.trees = Json.doubles(m.get("trees"));
        for (Object o : Json.list(m.get("fences"))) s.fences.add(range(o, -1, -1, 3));
        for (Object o : Json.list(m.get("grandstands"))) s.grandstands.add(range(o, 3, 4, 5));
        for (Object o : Json.list(m.get("barriers"))) s.barriers.add(range(o, 3, -1, 4));
        for (Object o : Json.list(m.get("bridges"))) {
            List<Object> a = Json.list(o);
            Range r = new Range();
            r.from = r.to = ((Number) a.get(0)).intValue();
            r.brand = a.size() > 1 && a.get(1) instanceof String str ? str : null;
            s.bridges.add(r);
        }
        for (Object o : Json.list(m.get("retaining"))) {
            Map<String, Object> r = Json.obj(o);
            Retaining R = new Retaining();
            R.p = Json.doubles(r.get("p"));
            R.side = (int) Json.num(r, "side", 1);
            s.retaining.add(R);
        }
        Object pit = m.get("pitLane");
        if (pit != null) {
            Map<String, Object> p = Json.obj(pit);
            s.pitLane = Json.doubles(p.get("points"));
            s.pitGarageSide = (int) Json.num(p, "garageSide", 1);
        }
        s.flora = Json.str(m, "flora", "mediterranean");
        s.arch = Json.str(m, "arch", "riviera");
        s.sky = Json.str(m, "sky", "day");
        return s;
    }

    private static HeightGrid grid(Object o) {
        if (o == null) return null;
        Map<String, Object> g = Json.obj(o);
        HeightGrid h = new HeightGrid();
        h.originX = Json.num(g, "originX", 0);
        h.originZ = Json.num(g, "originZ", 0);
        h.cell = Json.num(g, "cell", 10);
        h.nx = (int) Json.num(g, "nx", 0);
        h.nz = (int) Json.num(g, "nz", 0);
        h.heights = Json.doubles(g.get("heights"));
        if (g.get("kinds") != null) h.kinds = Json.ints(g.get("kinds"));
        return h;
    }

    private static Poly poly(Object o) {
        Map<String, Object> p = Json.obj(o);
        Poly P = new Poly();
        P.p = Json.doubles(p.get("p"));
        P.y = Json.num(p, "y", 0);
        P.kind = (int) Json.num(p, "k", 0);
        return P;
    }

    private static Range range(Object o, int ia, int ib, int ibrand) {
        List<Object> a = Json.list(o);
        Range r = new Range();
        r.from = ((Number) a.get(0)).intValue();
        r.to = ((Number) a.get(1)).intValue();
        r.side = ((Number) a.get(2)).intValue();
        if (ia >= 0 && a.size() > ia && a.get(ia) instanceof Number x) r.a = x.doubleValue();
        if (ib >= 0 && a.size() > ib && a.get(ib) instanceof Number x) r.b = x.doubleValue();
        if (ibrand >= 0 && a.size() > ibrand && a.get(ibrand) instanceof String str) r.brand = str;
        return r;
    }
}
