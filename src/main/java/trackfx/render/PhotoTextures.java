package trackfx.render;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

import javafx.scene.image.Image;
import javafx.scene.image.PixelReader;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;

/**
 * Textures photographiques de Poly Haven (CC0, polyhaven.com), dans resources/trackfx/textures/polyhaven : couleur
 * ({@code _diff_1k}) et relief ({@code _nor_gl_1k}, carte de normales utilisée comme bump map JavaFX).
 * Le grain réel est gardé, mais ramené à la teinte voulue (luminance normalisée x teinte) : asphalte gris clair de
 * Monaco, calcaire gris-beige, enduits de toutes les couleurs à partir d'un seul enduit photographié.
 */
final class PhotoTextures {
    private PhotoTextures() {}

    private static final String DIR = "/trackfx/textures/polyhaven/";
    private static final Map<String, Image> RAW = new HashMap<>();
    private static final Map<String, float[]> LUM = new HashMap<>();
    private static final Map<String, Image> TINTED = new HashMap<>();

    /** Image brute ({@code map} = "diff" ou "nor_gl"), ou null si la ressource manque. */
    static synchronized Image raw(String id, String map) {
        String key = id + "_" + map;
        if (RAW.containsKey(key)) return RAW.get(key);
        Image img = null;
        try (InputStream in = PhotoTextures.class.getResourceAsStream(DIR + key + "_1k.jpg")) {
            if (in != null) img = new Image(in);
            if (img != null && img.isError()) img = null;
        } catch (Exception e) {
            img = null;
        }
        RAW.put(key, img);
        return img;
    }

    /** Carte de relief (normales) pour PhongMaterial.setBumpMap. */
    static Image normal(String id) { return raw(id, "nor_gl"); }

    /**
     * Luminance de la photo, rééchantillonnée en {@code size} x {@code size} (moyenne par bloc : pas de scintillement),
     * normalisée à une moyenne de 1. Null si la photo manque.
     */
    static synchronized float[] luminance(String id, int size) {
        String key = id + "@" + size;
        if (LUM.containsKey(key)) return LUM.get(key);
        Image img = raw(id, "diff");
        float[] out = null;
        if (img != null) {
            PixelReader pr = img.getPixelReader();
            int W = (int) img.getWidth(), H = (int) img.getHeight();
            out = new float[size * size];
            double sum = 0;
            for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
                int x0 = x * W / size, x1 = Math.max(x0 + 1, (x + 1) * W / size), y0 = y * H / size, y1 = Math.max(y0 + 1, (y + 1) * H / size);
                double l = 0;
                int n = 0;
                for (int yy = y0; yy < y1; yy += Math.max(1, (y1 - y0) / 3)) for (int xx = x0; xx < x1; xx += Math.max(1, (x1 - x0) / 3)) {
                    int argb = pr.getArgb(xx, yy);
                    l += 0.2126 * ((argb >> 16) & 255) + 0.7152 * ((argb >> 8) & 255) + 0.0722 * (argb & 255);
                    n++;
                }
                out[y * size + x] = (float) (l / n);
                sum += out[y * size + x];
            }
            float mean = (float) (sum / out.length);
            for (int k = 0; k < out.length; k++) out[k] /= Math.max(1e-3f, mean);
        }
        LUM.put(key, out);
        return out;
    }

    /** Photo ramenée à la teinte {@code tint} (grain gardé, contraste {@code contrast}), ou null si elle manque. */
    static synchronized Image tinted(String id, Color tint, double contrast, int size) {
        String key = id + tint + contrast + size;
        if (TINTED.containsKey(key)) return TINTED.get(key);
        float[] l = luminance(id, size);
        Image out = null;
        if (l != null) {
            WritableImage img = new WritableImage(size, size);
            PixelWriter w = img.getPixelWriter();
            for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
                double k = 1 + (l[y * size + x] - 1) * contrast;
                w.setColor(x, y, Color.color(clamp(tint.getRed() * k), clamp(tint.getGreen() * k), clamp(tint.getBlue() * k)));
            }
            out = img;
        }
        TINTED.put(key, out);
        return out;
    }

    /** Photo telle quelle mais éclaircie ou assombrie vers une luminance moyenne {@code target} (0..1). */
    static synchronized Image leveled(String id, double target, int size) {
        String key = id + "#" + target + size;
        if (TINTED.containsKey(key)) return TINTED.get(key);
        Image img = raw(id, "diff");
        Image out = null;
        if (img != null) {
            PixelReader pr = img.getPixelReader();
            int W = (int) img.getWidth(), H = (int) img.getHeight();
            double sum = 0;
            for (int y = 0; y < H; y += 4) for (int x = 0; x < W; x += 4) {
                int c = pr.getArgb(x, y);
                sum += 0.2126 * ((c >> 16) & 255) + 0.7152 * ((c >> 8) & 255) + 0.0722 * (c & 255);
            }
            double mean = sum / ((H / 4.0) * (W / 4.0)) / 255.0, gain = target / Math.max(1e-3, mean);
            WritableImage wi = new WritableImage(size, size);
            PixelWriter w = wi.getPixelWriter();
            for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
                Color c = pr.getColor(x * W / size, y * H / size);
                w.setColor(x, y, Color.color(clamp(c.getRed() * gain), clamp(c.getGreen() * gain), clamp(c.getBlue() * gain)));
            }
            out = wi;
        }
        TINTED.put(key, out);
        return out;
    }

    private static double clamp(double v) { return Math.max(0, Math.min(1, v)); }
}
