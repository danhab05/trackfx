package trackfx.render;

import java.util.HashMap;
import java.util.Map;

import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.paint.PhongMaterial;

/**
 * Palette de couleurs partagée : JavaFX n'a pas de couleurs par sommet, alors chaque triangle pointe (coordonnées de
 * texture constantes) vers une case de couleur d'une texture commune. Tout le décor d'un circuit se dessine ainsi avec
 * un seul matériau.
 */
public final class Palette {
    private static final int SIZE = 1024, CELL = 4, PER_ROW = SIZE / CELL, MAX = PER_ROW * PER_ROW;
    private final Map<Integer, Integer> index = new HashMap<>();
    private final int[] colors = new int[MAX];
    private int count;
    private PhongMaterial material;

    /** Index de la couleur (quantifiée sur 5 bits par canal). */
    public synchronized int indexOf(double r, double g, double b) {
        int R = q(r), G = q(g), B = q(b);
        int key = (R << 16) | (G << 8) | B;
        Integer k = index.get(key);
        if (k != null) return k;
        if (count >= MAX) return 0;
        colors[count] = key;
        index.put(key, count);
        return count++;
    }

    public int indexOf(Color c) { return indexOf(c.getRed(), c.getGreen(), c.getBlue()); }

    private static int q(double v) {
        int x = (int) Math.round(Math.max(0, Math.min(1, v)) * 255);
        return (x & 0xf8) | (x >> 5);
    }

    /** Coordonnée u du centre de la case k. */
    public static float u(int k) { return ((k % PER_ROW) * CELL + CELL / 2f) / SIZE; }

    public static float v(int k) { return ((k / PER_ROW) * CELL + CELL / 2f) / SIZE; }

    /** Matériau (créé une fois que toutes les couleurs sont connues). */
    public synchronized PhongMaterial material() {
        if (material == null) {
            WritableImage img = new WritableImage(SIZE, SIZE);
            PixelWriter w = img.getPixelWriter();
            for (int k = 0; k < count; k++) {
                int argb = 0xff000000 | colors[k];
                int x0 = (k % PER_ROW) * CELL, y0 = (k / PER_ROW) * CELL;
                for (int y = 0; y < CELL; y++) for (int x = 0; x < CELL; x++) w.setArgb(x0 + x, y0 + y, argb);
            }
            material = new PhongMaterial(Color.WHITE);
            material.setDiffuseMap(img);
            material.setSpecularColor(Color.rgb(20, 20, 20));
            material.setSpecularPower(8);
        }
        return material;
    }
}
