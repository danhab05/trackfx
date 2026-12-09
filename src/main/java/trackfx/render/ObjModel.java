package trackfx.render;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javafx.scene.paint.Color;
import javafx.scene.shape.TriangleMesh;
import javafx.scene.shape.VertexFormat;

/**
 * Modèle 3D exporté de Blender au format OBJ + MTL (triangulé, avec normales). Un maillage JavaFX par matériau ;
 * les maillages sont partagés entre toutes les MeshView qui affichent le modèle (voiture et fantôme).
 *
 * <p>Repère Blender (X avant, Y gauche, Z haut) converti en repère local JavaFX de la voiture (x avant, y vers le
 * bas, z vers la gauche) : (X, Y, Z) -> (X, -Z, Y).
 */
public final class ObjModel {
    /** Une partie du modèle : son matériau Blender (nom et couleur) et son maillage. */
    public record Part(String material, Color color, double shininess, TriangleMesh mesh) {}

    public final List<Part> parts;
    public final int triangles;

    private static final Map<String, ObjModel> CACHE = new HashMap<>();

    private ObjModel(List<Part> parts, int triangles) {
        this.parts = parts;
        this.triangles = triangles;
    }

    /** Charge (une seule fois) un modèle des ressources, ex. "/trackfx/models/car_body.obj". */
    public static synchronized ObjModel load(String resource) {
        return CACHE.computeIfAbsent(resource, ObjModel::parse);
    }

    private static List<String> lines(String resource) {
        try (InputStream in = ObjModel.class.getResourceAsStream(resource)) {
            if (in == null) throw new IllegalStateException("modèle introuvable : " + resource);
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            return r.lines().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static final class Builder {
        final List<int[]> corners = new ArrayList<>(); // {v, vn, vt}
    }

    private static ObjModel parse(String resource) {
        List<float[]> v = new ArrayList<>(), vn = new ArrayList<>(), vt = new ArrayList<>();
        Map<String, Builder> byMat = new LinkedHashMap<>();
        Map<String, Color> colors = new HashMap<>();
        Map<String, Double> shine = new HashMap<>();
        String dir = resource.substring(0, resource.lastIndexOf('/') + 1);
        Builder cur = byMat.computeIfAbsent("default", k -> new Builder());
        int tris = 0;
        for (String line : lines(resource)) {
            String[] t = line.trim().split("\\s+");
            switch (t[0]) {
                case "v" -> v.add(new float[]{Float.parseFloat(t[1]), Float.parseFloat(t[2]), Float.parseFloat(t[3])});
                case "vn" -> vn.add(new float[]{Float.parseFloat(t[1]), Float.parseFloat(t[2]), Float.parseFloat(t[3])});
                case "vt" -> vt.add(new float[]{Float.parseFloat(t[1]), Float.parseFloat(t[2])});
                case "usemtl" -> cur = byMat.computeIfAbsent(t[1], k -> new Builder());
                case "mtllib" -> readMtl(dir + t[1], colors, shine);
                case "f" -> {
                    // Triangle (export triangulé) ; un polygone éventuel est découpé en éventail.
                    int[][] c = new int[t.length - 1][];
                    for (int k = 1; k < t.length; k++) {
                        String[] s = t[k].split("/");
                        int vi = Integer.parseInt(s[0]) - 1;
                        int ti = s.length >= 2 && !s[1].isEmpty() ? Integer.parseInt(s[1]) - 1 : -1;
                        int ni = s.length >= 3 && !s[2].isEmpty() ? Integer.parseInt(s[2]) - 1 : -1;
                        c[k - 1] = new int[]{vi, ni, ti};
                    }
                    for (int k = 1; k + 1 < c.length; k++) {
                        cur.corners.add(c[0]);
                        cur.corners.add(c[k]);
                        cur.corners.add(c[k + 1]);
                        tris++;
                    }
                }
                default -> { }
            }
        }
        List<Part> parts = new ArrayList<>();
        for (Map.Entry<String, Builder> e : byMat.entrySet()) {
            Builder b = e.getValue();
            if (b.corners.isEmpty()) continue;
            TriangleMesh mesh = new TriangleMesh(VertexFormat.POINT_NORMAL_TEXCOORD);
            Map<Integer, Integer> pMap = new HashMap<>(), nMap = new HashMap<>(), tMap = new HashMap<>();
            mesh.getTexCoords().addAll(0, 0); // coordonnée 0 : modèles sans UV (voiture)
            int[] faces = new int[b.corners.size() * 3];
            int fi = 0;
            for (int[] c : b.corners) {
                int pi = pMap.computeIfAbsent(c[0], k -> {
                    float[] p = v.get(k);
                    mesh.getPoints().addAll(p[0], -p[2], p[1]);
                    return mesh.getPoints().size() / 3 - 1;
                });
                int ni;
                if (c[1] >= 0) {
                    ni = nMap.computeIfAbsent(c[1], k -> {
                        float[] n = vn.get(k);
                        mesh.getNormals().addAll(n[0], -n[2], n[1]);
                        return mesh.getNormals().size() / 3 - 1;
                    });
                } else {
                    ni = nMap.computeIfAbsent(-1, k -> {
                        mesh.getNormals().addAll(0, -1, 0);
                        return mesh.getNormals().size() / 3 - 1;
                    });
                }
                int ti = 0;
                if (c[2] >= 0) {
                    ti = tMap.computeIfAbsent(c[2], k -> {
                        float[] t2 = vt.get(k);
                        mesh.getTexCoords().addAll(t2[0], 1 - t2[1]); // OBJ : v vers le haut ; JavaFX : vers le bas
                        return mesh.getTexCoords().size() / 2 - 1;
                    });
                }
                faces[fi++] = pi;
                faces[fi++] = ni;
                faces[fi++] = ti;
            }
            mesh.getFaces().addAll(faces);
            String name = e.getKey();
            parts.add(new Part(name, colors.getOrDefault(name, Color.GRAY), shine.getOrDefault(name, 20.0), mesh));
        }
        return new ObjModel(parts, tris);
    }

    /** Couleurs des matériaux (Kd, en linéaire dans le fichier de Blender -> sRGB) et brillance (Ns). */
    private static void readMtl(String resource, Map<String, Color> colors, Map<String, Double> shine) {
        String name = null;
        for (String line : lines(resource)) {
            String[] t = line.trim().split("\\s+");
            switch (t[0]) {
                case "newmtl" -> name = t[1];
                case "Kd" -> colors.put(name, Color.color(srgb(t[1]), srgb(t[2]), srgb(t[3])));
                case "Ns" -> shine.put(name, Double.parseDouble(t[1]));
                default -> { }
            }
        }
    }

    private static double srgb(String linear) {
        double c = Math.max(0, Math.min(1, Double.parseDouble(linear)));
        return c <= 0.0031308 ? c * 12.92 : 1.055 * Math.pow(c, 1 / 2.4) - 0.055;
    }
}
