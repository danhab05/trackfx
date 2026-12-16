package trackfx.render;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javafx.scene.paint.Color;
import javafx.scene.paint.Material;
import javafx.scene.shape.CullFace;
import javafx.scene.shape.MeshView;
import javafx.scene.shape.TriangleMesh;
import javafx.scene.shape.VertexFormat;

/**
 * Accumule des triangles (en coordonnées du circuit : x est, y haut, z sud) et produit des MeshView JavaFX
 * (X = x, Y = -y, Z = -z : JavaFX a l'axe Y vers le bas). Ombrage plat par défaut ; les couleurs passent par la
 * {@link Palette}, ou des coordonnées de texture explicites pour les matériaux texturés.
 */
public final class MeshBuilder {
    /** Vecteur du repère circuit. */
    public record V(double x, double y, double z) {
        public V add(V o) { return new V(x + o.x, y + o.y, z + o.z); }
        public V sub(V o) { return new V(x - o.x, y - o.y, z - o.z); }
        public V mul(double k) { return new V(x * k, y * k, z * k); }
        public V lerp(V o, double t) { return new V(x + (o.x - x) * t, y + (o.y - y) * t, z + (o.z - z) * t); }
    }

    public static final V UP = new V(0, 1, 0);
    /** Triangles par MeshView (index 16 bits sûrs sur tous les pilotes). */
    private static final int CHUNK = 20000;

    private final Palette palette;
    private float[] pts = new float[3 * 3 * 1024], nrm = new float[3 * 3 * 1024], tex = new float[2 * 3 * 1024];
    private int verts;

    public MeshBuilder(Palette palette) { this.palette = palette; }

    public int triangles() { return verts / 3; }

    private void ensure() {
        if ((verts + 3) * 3 > pts.length) {
            int cap = pts.length * 2;
            pts = Arrays.copyOf(pts, cap);
            nrm = Arrays.copyOf(nrm, cap);
            tex = Arrays.copyOf(tex, cap / 3 * 2);
        }
    }

    private void vertex(V p, double nx, double ny, double nz, float u, float v) {
        int k = verts * 3;
        pts[k] = (float) p.x;
        pts[k + 1] = (float) -p.y;
        pts[k + 2] = (float) -p.z;
        nrm[k] = (float) nx;
        nrm[k + 1] = (float) -ny;
        nrm[k + 2] = (float) -nz;
        tex[verts * 2] = u;
        tex[verts * 2 + 1] = v;
        verts++;
    }

    /** Normale de (a, b, c) orientée du côté de hint (si hint n'est pas null). */
    private static double[] normal(V a, V b, V c, V hint) {
        double ux = b.x - a.x, uy = b.y - a.y, uz = b.z - a.z, vx = c.x - a.x, vy = c.y - a.y, vz = c.z - a.z;
        double nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
        double l = Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (l < 1e-12) return new double[]{0, 1, 0};
        nx /= l; ny /= l; nz /= l;
        if (hint != null && nx * hint.x + ny * hint.y + nz * hint.z < 0) { nx = -nx; ny = -ny; nz = -nz; }
        return new double[]{nx, ny, nz};
    }

    // ------------------------------------------------------------------ couleurs de palette

    public void tri(V a, V b, V c, Color col, V hint) { tri(a, b, c, palette.indexOf(col), hint); }

    public void tri(V a, V b, V c, int colorIndex, V hint) {
        ensure();
        double[] n = normal(a, b, c, hint);
        float u = Palette.u(colorIndex), v = Palette.v(colorIndex);
        vertex(a, n[0], n[1], n[2], u, v);
        vertex(b, n[0], n[1], n[2], u, v);
        vertex(c, n[0], n[1], n[2], u, v);
    }

    /** Triangle avec une normale par sommet (relief lissé). */
    public void triSmooth(V a, V b, V c, V na, V nb, V nc, int colorIndex) {
        ensure();
        float u = Palette.u(colorIndex), v = Palette.v(colorIndex);
        vertex(a, na.x, na.y, na.z, u, v);
        vertex(b, nb.x, nb.y, nb.z, u, v);
        vertex(c, nc.x, nc.y, nc.z, u, v);
    }

    /** Quadrilatère a b c d (dans l'ordre du contour). */
    public void quad(V a, V b, V c, V d, Color col, V hint) {
        int k = palette.indexOf(col);
        tri(a, b, c, k, hint);
        tri(a, c, d, k, hint);
    }

    public void quad(V a, V b, V c, V d, int colorIndex, V hint) {
        tri(a, b, c, colorIndex, hint);
        tri(a, c, d, colorIndex, hint);
    }

    /** Pavé orienté : centre du bas, demi-axes horizontaux (fx, fz) avant / (rx, rz) droite, hauteur h. */
    public void box(double cx, double cy, double cz, double fx, double fz, double rx, double rz, double h, Color top, Color side) {
        V[] b = new V[4], t = new V[4];
        double[][] corners = {{1, 1}, {1, -1}, {-1, -1}, {-1, 1}};
        for (int k = 0; k < 4; k++) {
            double x = cx + fx * corners[k][0] + rx * corners[k][1], z = cz + fz * corners[k][0] + rz * corners[k][1];
            b[k] = new V(x, cy, z);
            t[k] = new V(x, cy + h, z);
        }
        quad(t[0], t[1], t[2], t[3], top, UP);
        for (int k = 0; k < 4; k++) {
            int j = (k + 1) % 4;
            V mid = b[k].add(b[j]).mul(0.5);
            V out = new V(mid.x - cx, 0, mid.z - cz);
            quad(b[k], b[j], t[j], t[k], side, out);
        }
    }

    // ------------------------------------------------------------------ coordonnées de texture explicites

    public void triUV(V a, V b, V c, float ua, float va, float ub, float vb, float uc, float vc, V hint) {
        ensure();
        double[] n = normal(a, b, c, hint);
        vertex(a, n[0], n[1], n[2], ua, va);
        vertex(b, n[0], n[1], n[2], ub, vb);
        vertex(c, n[0], n[1], n[2], uc, vc);
    }

    /** Triangle texturé avec une normale par sommet (relief lissé et texturé). */
    public void triSmoothUV(V a, V b, V c, V na, V nb, V nc, float ua, float va, float ub, float vb, float uc, float vc) {
        ensure();
        vertex(a, na.x, na.y, na.z, ua, va);
        vertex(b, nb.x, nb.y, nb.z, ub, vb);
        vertex(c, nc.x, nc.y, nc.z, uc, vc);
    }

    /** Quadrilatère texturé : (u0, v0) en a, (u1, v0) en b, (u1, v1) en c, (u0, v1) en d. */
    public void quadUV(V a, V b, V c, V d, float u0, float v0, float u1, float v1, V hint) {
        triUV(a, b, c, u0, v0, u1, v0, u1, v1, hint);
        triUV(a, c, d, u0, v0, u1, v1, u0, v1, hint);
    }

    // ------------------------------------------------------------------ construction

    /** Côté des cases du découpage spatial (m) : chaque MeshView reste groupée pour être écartée hors champ. */
    private static final double CELL = 300;
    /** En dessous, une seule MeshView : pas la peine de multiplier les appels de dessin. */
    private static final int MIN_SPLIT = 4000;

    /**
     * MeshViews (découpées en morceaux) avec ce matériau, ou le matériau de la palette si null. Les triangles sont
     * regroupés par case de {@link #CELL} m, pour que {@link WorldView#cull} puisse masquer ce qui est hors champ.
     */
    public List<MeshView> build(Material material) {
        int total = verts / 3;
        int[] order = new int[total];
        for (int t = 0; t < total; t++) order[t] = t;
        if (total >= MIN_SPLIT) {
            long[] key = new long[total];
            for (int t = 0; t < total; t++) {
                int k = t * 9;
                double cx = (pts[k] + pts[k + 3] + pts[k + 6]) / 3, cz = (pts[k + 2] + pts[k + 5] + pts[k + 8]) / 3;
                key[t] = ((long) Math.floor(cx / CELL) << 32) + (long) Math.floor(cz / CELL);
            }
            // Tri stable par case : l'ordre de dessin d'origine est conservé à l'intérieur d'une case.
            Integer[] boxed = new Integer[total];
            for (int t = 0; t < total; t++) boxed[t] = t;
            Arrays.sort(boxed, (a, b) -> Long.compare(key[a], key[b]));
            for (int t = 0; t < total; t++) order[t] = boxed[t];
            List<MeshView> out = new ArrayList<>();
            int start = 0;
            while (start < total) {
                int end = start;
                long cell = key[order[start]];
                while (end < total && key[order[end]] == cell && end - start < CHUNK) end++;
                out.add(view(order, start, end, material));
                start = end;
            }
            return out;
        }
        List<MeshView> out = new ArrayList<>();
        for (int start = 0; start < total; start += CHUNK) out.add(view(order, start, Math.min(total, start + CHUNK), material));
        return out;
    }

    private MeshView view(int[] order, int from, int to, Material material) {
        int nv = (to - from) * 3;
        float[] p = new float[nv * 3], n = new float[nv * 3], t = new float[nv * 2];
        for (int q = from; q < to; q++) {
            int src = order[q] * 3, dst = (q - from) * 3;
            System.arraycopy(pts, src * 3, p, dst * 3, 9);
            System.arraycopy(nrm, src * 3, n, dst * 3, 9);
            System.arraycopy(tex, src * 2, t, dst * 2, 6);
        }
        TriangleMesh mesh = new TriangleMesh(VertexFormat.POINT_NORMAL_TEXCOORD);
        mesh.getPoints().setAll(p);
        mesh.getNormals().setAll(n);
        mesh.getTexCoords().setAll(t);
        int[] faces = new int[nv * 3];
        for (int i = 0; i < nv; i++) {
            faces[i * 3] = i;
            faces[i * 3 + 1] = i;
            faces[i * 3 + 2] = i;
        }
        mesh.getFaces().setAll(faces);
        MeshView view = new MeshView(mesh);
        view.setCullFace(CullFace.NONE);
        view.setMaterial(material != null ? material : palette.material());
        return view;
    }
}
