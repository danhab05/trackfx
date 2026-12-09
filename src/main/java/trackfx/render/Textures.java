package trackfx.render;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import javafx.geometry.VPos;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.text.Font;
import javafx.scene.text.FontPosture;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

/** Textures procédurales (aucun fichier image) : asphalte, façades, public, bannières. */
public final class Textures {
    private Textures() {}

    private static Image asphalt, facade, facadeModern, crowd, fence;
    private static final Map<Integer, Image> BANNERS = new HashMap<>();
    /** Bannières : texte, fond, couleur du texte. Sans marques réelles. */
    public static final String[][] BANNER_STYLES = {
            {"TRACKFX", "#e10600", "#ffffff"},
            {"TSP_LOGO", "#000000", "#ffffff"}, // sponsor : Télécom SudParis, l'école de l'équipe (vrai logo)
            {"CONTRE-LA-MONTRE", "#0b3d2e", "#e8d9a8"},
            {"TSP_LOGO", "#ffffff", "#000000"},
            {"MONTE-CARLO", "#1e2a4a", "#f2c14e"},
            {"TSP_LOGO", "#000000", "#ffffff"},
            {"POLE POSITION", "#6b0f1a", "#ffffff"},
            {"TSP_LOGO", "#ffffff", "#000000"},
    };

    /** À appeler une fois sur le fil JavaFX (les bannières passent par un Canvas). */
    public static void init() {
        asphalt();
        facade(false);
        facade(true);
        crowd();
        fence();
        for (int k = 0; k < BANNER_STYLES.length; k++) banner(k);
    }

    public static synchronized Image asphalt() {
        if (asphalt != null) return asphalt;
        // Asphalte des rues de Monaco sur 16 m : grain de l'asphalte photographié (Poly Haven) en 16 morceaux tournés ou
        // retournés au hasard (pas de motif qui se répète), teinte qui varie à grande échelle, rapiéçages aux joints
        // de bitume et fissures colmatées.
        float[] lum = PhotoTextures.luminance("asphalt_track", 512);
        if (lum != null) {
            int S = 2048, T = 512;
            float[] v = new float[S * S];
            Random r = new Random(7);
            for (int by = 0; by < 4; by++) for (int bx = 0; bx < 4; bx++) {
                int o = r.nextInt(8);
                for (int y = 0; y < T; y++) for (int x = 0; x < T; x++) {
                    int sx = x, sy = y;
                    if ((o & 4) != 0) sx = T - 1 - sx;
                    for (int q = 0; q < (o & 3); q++) { int t = sx; sx = T - 1 - sy; sy = t; }
                    v[(by * T + y) * S + bx * T + x] = 1 + (lum[sy * T + sx] - 1) * 1.05f;
                }
            }
            // Variations lentes (bruit lisse qui se raccorde d'une tuile à l'autre).
            double[] g = new double[36];
            for (int k = 0; k < g.length; k++) g[k] = r.nextDouble() - 0.5;
            for (int y = 0; y < S; y++) for (int x = 0; x < S; x++) {
                double fx = x * 6.0 / S, fy = y * 6.0 / S;
                int ax = (int) fx, ay = (int) fy;
                double u = fx - ax, w = fy - ay;
                u = u * u * (3 - 2 * u); w = w * w * (3 - 2 * w);
                double n = (g[(ay % 6) * 6 + ax % 6] * (1 - u) + g[(ay % 6) * 6 + (ax + 1) % 6] * u) * (1 - w)
                        + (g[((ay + 1) % 6) * 6 + ax % 6] * (1 - u) + g[((ay + 1) % 6) * 6 + (ax + 1) % 6] * u) * w;
                v[y * S + x] *= (float) (1 + 0.08 * n);
            }
            // Gravillons : quelques grains clairs et des creux sombres (les taches, rapiéçages et fissures sont posés
            // sur la piste à des endroits uniques, voir TrackView.stains : rien ne se répète tous les 16 m).
            for (int k = 0; k < S * S / 90; k++) {
                int i = r.nextInt(S * S);
                v[i] *= r.nextBoolean() ? 1.22f : 0.8f;
            }
            WritableImage img = new WritableImage(S, S);
            PixelWriter pw = img.getPixelWriter();
            for (int y = 0; y < S; y++) for (int x = 0; x < S; x++) {
                double l = v[y * S + x];
                int R = (int) Math.round(clamp(0.345 * l) * 255), G = (int) Math.round(clamp(0.355 * l) * 255), B = (int) Math.round(clamp(0.375 * l) * 255);
                pw.setArgb(x, y, 0xff000000 | R << 16 | G << 8 | B);
            }
            return asphalt = img;
        }
        int S = 256;
        WritableImage img = new WritableImage(S, S);
        PixelWriter w = img.getPixelWriter();
        Random r = new Random(1);
        // Bruit tuilable : grain fin + taches plus larges.
        double[] coarse = new double[16 * 16];
        for (int k = 0; k < coarse.length; k++) coarse[k] = r.nextDouble();
        for (int y = 0; y < S; y++) {
            for (int x = 0; x < S; x++) {
                double fx = x / 16.0, fy = y / 16.0;
                int ax = (int) fx, ay = (int) fy;
                double u = fx - ax, v = fy - ay;
                u = u * u * (3 - 2 * u);
                v = v * v * (3 - 2 * v);
                double c00 = coarse[(ay % 16) * 16 + ax % 16], c10 = coarse[(ay % 16) * 16 + (ax + 1) % 16];
                double c01 = coarse[((ay + 1) % 16) * 16 + ax % 16], c11 = coarse[((ay + 1) % 16) * 16 + (ax + 1) % 16];
                double big = (c00 * (1 - u) + c10 * u) * (1 - v) + (c01 * (1 - u) + c11 * u) * v;
                double g = 0.38 + 0.05 * (big - 0.5) + 0.07 * (r.nextDouble() - 0.5);
                if (r.nextDouble() < 0.015) g += 0.12;
                w.setColor(x, y, Color.color(clamp(g * 0.97), clamp(g), clamp(g * 1.06)));
            }
        }
        return asphalt = img;
    }

    /** Façade : une fenêtre par tuile (mur blanc, teinté par la couleur du matériau). */
    public static synchronized Image facade(boolean modern) {
        if (modern ? facadeModern != null : facade != null) return modern ? facadeModern : facade;
        int S = 64;
        WritableImage img = new WritableImage(S, S);
        PixelWriter w = img.getPixelWriter();
        for (int y = 0; y < S; y++) {
            for (int x = 0; x < S; x++) {
                Color c;
                if (modern) {
                    boolean glass = y > 8 && y < 58 && x > 3 && x < 61;
                    c = glass ? Color.color(0.42 + 0.2 * (1 - y / 64.0), 0.5 + 0.2 * (1 - y / 64.0), 0.58 + 0.2 * (1 - y / 64.0)) : Color.WHITE.deriveColor(0, 1, 0.92, 1);
                } else {
                    boolean window = x > 18 && x < 46 && y > 14 && y < 52;
                    boolean shutter = (x > 10 && x <= 18 || x >= 46 && x < 54) && y > 14 && y < 52;
                    boolean sill = y >= 52 && y < 55 && x > 14 && x < 50;
                    c = window ? Color.color(0.2, 0.24, 0.28) : shutter ? Color.color(0.47, 0.56, 0.49) : sill ? Color.color(0.85, 0.83, 0.8) : Color.WHITE;
                }
                w.setColor(x, y, c);
            }
        }
        if (modern) facadeModern = img; else facade = img;
        return img;
    }

    private static final Map<String, Image> BAKED = new HashMap<>();

    /** Petit peintre de pixels (hors fil JavaFX) : rectangles, assombrissements, bruit d'enduit. */
    private static final class Px {
        final int W, H;
        final double[] r, g, b;
        /** Matériau de chaque pixel pour le grain photo : 0 aucun (verre, fer, volets), 1 enduit, 2 pierre. */
        final byte[] mat;
        Px(int w, int h) { W = w; H = h; r = new double[w * h]; g = new double[w * h]; b = new double[w * h]; mat = new byte[w * h]; }
        void mark(int x0, int y0, int x1, int y1, int m) {
            for (int y = Math.max(0, y0); y < Math.min(H, y1); y++) for (int x = Math.max(0, x0); x < Math.min(W, x1); x++) mat[y * W + x] = (byte) m;
        }
        /** Grain des photos (luminance normalisée, même taille que l'image) appliqué selon le matériau. */
        void grain(float[] plaster, float[] stone, double cPlaster, double cStone) {
            for (int i = 0; i < r.length; i++) {
                float[] l = mat[i] == 1 ? plaster : mat[i] == 2 ? stone : null;
                if (l == null) continue;
                double k = 1 + (l[i] - 1) * (mat[i] == 1 ? cPlaster : cStone);
                r[i] *= k; g[i] *= k; b[i] *= k;
            }
        }
        void set(int x, int y, Color c) {
            if (x < 0 || y < 0 || x >= W || y >= H) return;
            int i = y * W + x; r[i] = c.getRed(); g[i] = c.getGreen(); b[i] = c.getBlue();
        }
        void rect(int x0, int y0, int x1, int y1, Color c) {
            for (int y = Math.max(0, y0); y < Math.min(H, y1); y++) for (int x = Math.max(0, x0); x < Math.min(W, x1); x++) set(x, y, c);
        }
        void shade(int x0, int y0, int x1, int y1, double k) {
            for (int y = Math.max(0, y0); y < Math.min(H, y1); y++) for (int x = Math.max(0, x0); x < Math.min(W, x1); x++) {
                int i = y * W + x; r[i] *= k; g[i] *= k; b[i] *= k;
            }
        }
        /** Dégradé vertical d'assombrissement (k0 en y0 vers 1 en y1) : ombre portée sous une saillie. */
        void shadeDown(int x0, int y0, int x1, int y1, double k0) {
            for (int y = Math.max(0, y0); y < Math.min(H, y1); y++) shade(x0, y, x1, y + 1, k0 + (1 - k0) * (y - y0) / (double) Math.max(1, y1 - y0));
        }
        /** Taches d'enduit à grande échelle (bruit lisse qui se raccorde d'une tuile à l'autre). */
        void blotch(long seed, int cells, double amp) {
            Random rnd = new Random(seed);
            double[] v = new double[cells * cells];
            for (int k = 0; k < v.length; k++) v[k] = rnd.nextDouble() - 0.5;
            for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
                double fx = x * cells / (double) W, fy = y * cells / (double) H;
                int ax = (int) fx, ay = (int) fy;
                double u = fx - ax, w = fy - ay;
                u = u * u * (3 - 2 * u);
                w = w * w * (3 - 2 * w);
                double a = v[(ay % cells) * cells + ax % cells], b = v[(ay % cells) * cells + (ax + 1) % cells];
                double c = v[((ay + 1) % cells) * cells + ax % cells], d = v[((ay + 1) % cells) * cells + (ax + 1) % cells];
                double n = (a * (1 - u) + b * u) * (1 - w) + (c * (1 - u) + d * u) * w;
                int i = y * W + x;
                double k = 1 + amp * n * 2;
                r[i] *= k; g[i] *= k; b2(i, k);
            }
        }
        private void b2(int i, double k) { b[i] *= k; }
        void noise(long seed, double amp) {
            Random rnd = new Random(seed);
            for (int i = 0; i < r.length; i++) { double k = 1 + amp * (rnd.nextDouble() - 0.5); r[i] *= k; g[i] *= k; b[i] *= k; }
        }
        Image image() {
            WritableImage img = new WritableImage(W, H);
            PixelWriter w = img.getPixelWriter();
            for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
                int i = y * W + x;
                w.setColor(x, y, Color.color(clamp(r[i]), clamp(g[i]), clamp(b[i])));
            }
            return img;
        }
    }

    /** Vitre : reflet du ciel en haut, intérieur sombre en bas, rideaux clairs sur les bords. */
    private static void glass(Px p, int x0, int y0, int x1, int y1) {
        for (int y = y0; y < y1; y++) {
            double t = (y - y0) / (double) Math.max(1, y1 - y0);
            double sky = Math.max(0, 1 - t * 1.8);
            Color c = Color.color(0.21 + 0.30 * sky, 0.24 + 0.36 * sky, 0.29 + 0.4 * sky);
            for (int x = x0; x < x1; x++) p.set(x, y, c);
        }
        int cw = Math.max(2, (x1 - x0) / 7);
        p.rect(x0, y0, x0 + cw, y1, Color.web("#cdbfa6"));
        p.rect(x1 - cw, y0, x1, y1, Color.web("#cdbfa6"));
        p.shade(x0, y0, x0 + cw, y1, 0.75);
        p.shade(x1 - cw, y0, x1, y1, 0.75);
        p.mark(x0, y0, x1, y1, 0);
    }

    /**
     * Façades de Monaco en haute définition (256 px par travée), ombres et relief peints dedans, couleurs cuites
     * (le matériau reste blanc). Variantes : 'r' fenêtre encadrée à volets et balconnet, 'p' fenêtres jumelées,
     * 's' immeuble des années 70 (bandeau vitré et allège de balcon), 'g' rez-de-chaussée en pierre à arcade,
     * 't' tour (baie, garde-corps vitré, nez de dalle), 'u' hall vitré des tours.
     */
    public static synchronized Image riviera(String wallHex, char kind) {
        if (kind == 't') return riviera(wallHex, true);
        String key = wallHex + kind;
        Image cached = BAKED.get(key);
        if (cached != null) return cached;
        Color wall = Color.web(wallHex);
        Color stone = Color.web("#efe8da"), stoneDark = Color.web("#d9d0bf"), iron = Color.web("#24221f");
        // Volets de la Riviera : vert amande, vert de gris, gris perle, bleu-gris (clairs, comme sur place).
        String[] shutters = {"#7f9c86", "#9db3a2", "#c9c4b6", "#8fa4ae", "#6f8f78"};
        Color shutter = Color.web(shutters[Math.floorMod(wallHex.hashCode(), shutters.length)]);
        Px p = new Px(256, 256);
        p.rect(0, 0, 256, 256, wall);
        p.mark(0, 0, 256, 256, 1);
        switch (kind) {
            case 'r' -> {
                p.shadeDown(0, 0, 256, 14, 0.78); // sous la dalle du balcon de l'étage du dessus
                p.rect(78, 36, 178, 246, stone); // encadrement
                p.rect(72, 26, 184, 38, stone); // linteau en saillie
                p.mark(72, 26, 184, 246, 2);
                p.shadeDown(72, 38, 184, 44, 0.72);
                p.rect(120, 22, 136, 44, stoneDark); // clé
                p.rect(40, 50, 78, 246, shutter); // volets ouverts
                p.rect(178, 50, 216, 246, shutter);
                p.mark(40, 50, 78, 246, 0);
                p.mark(178, 50, 216, 246, 0);
                for (int y = 52; y < 244; y += 6) { p.shade(42, y, 76, y + 2, 0.7); p.shade(180, y, 214, y + 2, 0.7); }
                p.shade(40, 50, 42, 246, 0.6); p.shade(214, 50, 216, 246, 0.6);
                glass(p, 92, 50, 164, 244);
                p.shade(90, 48, 166, 52, 0.55); p.shade(90, 48, 92, 244, 0.6); // ébrasement
                p.rect(126, 50, 130, 244, Color.web("#e6e2da")); // montant
                p.rect(92, 118, 164, 121, Color.web("#e6e2da")); // traverse
                p.rect(82, 192, 174, 196, iron); // balconnet
                for (int x = 84; x < 172; x += 7) p.rect(x, 196, x + 2, 240, iron);
                p.rect(82, 238, 174, 241, iron);
                p.rect(66, 244, 190, 251, stone); // appui en saillie
                p.mark(66, 244, 190, 251, 2);
                p.shadeDown(66, 251, 190, 256, 0.7);
            }
            case 'p' -> {
                p.shadeDown(0, 0, 256, 10, 0.82);
                p.rect(0, 16, 256, 22, stoneDark); // cordon d'étage
                p.mark(0, 16, 256, 22, 2);
                p.shadeDown(0, 22, 256, 26, 0.85);
                for (int c : new int[]{70, 186}) {
                    p.rect(c - 36, 44, c + 36, 232, stone);
                    p.rect(c - 40, 38, c + 40, 46, stone);
                    p.mark(c - 44, 38, c + 44, 232, 2);
                    p.shadeDown(c - 40, 46, c + 40, 50, 0.75);
                    glass(p, c - 27, 52, c + 27, 222);
                    p.shade(c - 29, 50, c + 29, 54, 0.55);
                    p.rect(c - 1, 52, c + 2, 222, Color.web("#e6e2da"));
                    p.rect(c - 44, 222, c + 44, 230, stone); // appui
                    p.mark(c - 44, 222, c + 44, 230, 2);
                    p.shadeDown(c - 44, 230, c + 44, 236, 0.72);
                }
            }
            case 's' -> {
                p.rect(0, 0, 256, 12, Color.web("#f1f0ec")); // nez de dalle
                p.shadeDown(0, 12, 256, 34, 0.55);
                glass(p, 6, 30, 250, 168);
                p.rect(6, 30, 250, 74, Color.web("#d6d0c4")); // stores à demi baissés
                p.mark(6, 30, 250, 74, 0);
                for (int y = 32; y < 74; y += 4) p.shade(6, y, 250, y + 1, 0.85);
                for (int x = 6; x < 256; x += 61) p.rect(x - 2, 30, x + 2, 168, Color.web("#cfd2d4"));
                String[] fronts = {"#4f7fa8", "#f1f0ec", "#8fb0c4", "#c98f62"};
                Color front = Color.web(fronts[Math.floorMod(wallHex.hashCode() / 7, fronts.length)]);
                p.rect(0, 168, 256, 256, front); // allège du balcon
                p.rect(0, 168, 256, 174, Color.web("#f4f4f2"));
                p.shadeDown(0, 174, 256, 186, 0.8);
                p.shade(0, 236, 256, 256, 0.88);
            }
            case 'g' -> {
                Color base = wall.interpolate(Color.WHITE, 0.45);
                p.rect(0, 0, 256, 256, base);
                p.mark(0, 0, 256, 256, 2); // pierre de taille : les joints viennent de la photo de grès
                p.shadeDown(0, 0, 256, 12, 0.7); // sous le bandeau
                if (PhotoTextures.luminance("old_sandstone_02", 256) == null) {
                    for (int y = 24; y < 236; y += 22) { // bossages dessinés (sans la photo)
                        p.shade(0, y, 256, y + 2, 0.78);
                        int off = (y / 22) % 2 == 0 ? 0 : 64;
                        for (int x = off; x < 256; x += 128) p.shade(x, y, x + 2, y + 22, 0.82);
                    }
                }
                // Arcade : baie en plein cintre, vitrine éclairée.
                int cx = 128, top = 96, rad = 64;
                for (int y = 30; y < 238; y++) for (int x = cx - rad - 10; x < cx + rad + 10; x++) {
                    double dx = x - cx, dy = y - top;
                    boolean inArch = y >= top ? Math.abs(dx) < rad : dx * dx + dy * dy < rad * rad;
                    boolean inRing = y >= top ? Math.abs(dx) < rad + 9 : dx * dx + dy * dy < (rad + 9) * (rad + 9);
                    if (inArch) {
                        double t = (y - 30) / 208.0;
                        Color c = Color.color(0.16 + 0.1 * (1 - t), 0.15 + 0.1 * (1 - t), 0.15 + 0.12 * (1 - t));
                        if (y > 150) c = c.interpolate(Color.web("#d2a86a"), 0.35); // vitrine
                        p.set(x, y, c);
                        p.mat[y * 256 + x] = 0;
                    } else if (inRing) p.set(x, y, stone);
                }
                p.rect(cx - 3, top, cx + 3, 238, Color.web("#3a3530"));
                p.rect(cx - rad, 146, cx + rad, 150, Color.web("#3a3530"));
                p.rect(0, 236, 256, 256, stoneDark); // soubassement
                p.shade(0, 236, 256, 238, 0.7);
                p.shade(0, 246, 256, 256, 0.85);
            }
            case 'u' -> {
                p.rect(0, 0, 256, 256, Color.web("#e8e6e0"));
                p.mark(0, 0, 256, 256, 0);
                glass(p, 10, 24, 246, 240);
                for (int x = 10; x < 256; x += 59) p.rect(x - 3, 24, x + 3, 240, Color.web("#b9bcbf"));
                p.rect(0, 240, 256, 256, Color.web("#cfcac0"));
            }
            default -> { }
        }
        // Grain réel : enduit et grès photographiés (Poly Haven), selon le matériau de chaque pixel.
        float[] plaster = PhotoTextures.luminance("plastered_wall", 256), sand = PhotoTextures.luminance("old_sandstone_02", 256);
        if (plaster != null && sand != null) p.grain(plaster, sand, 0.9, kind == 'g' ? 1.0 : 0.55);
        if (kind == 'r') { // coulures sous les angles de l'appui de l'étage du dessus
            p.shadeDown(70, 0, 78, 40, 0.84);
            p.shadeDown(178, 0, 186, 40, 0.84);
        }
        if (kind == 'p') for (int c : new int[]{26, 112, 142, 228}) p.shadeDown(c, 236, c + 6, 256, 0.86);
        if (kind != 'u') {
            p.blotch(wallHex.hashCode() * 7L + kind, 4, 0.07); // patine : enduit plus ou moins lavé
            p.noise(wallHex.hashCode() * 31L + kind, 0.05);
        }
        Image img = p.image();
        BAKED.put(key, img);
        return img;
    }

    private static final Map<Character, Image> GROUNDS = new HashMap<>();

    /**
     * Sols de la Riviera (une tuile = 16 m, raccordable) : 'u' ville (dallage, béton, taches), 'g' pelouse, 'm' garrigue
     * (maquis et cailloux), 'f' forêt (houppiers), 'k' roche calcaire (fissures, strates), 's' sable, 'e' terre.
     */
    public static synchronized Image ground(char kind) {
        Image cached = GROUNDS.get(kind);
        if (cached != null) return cached;
        // Photos Poly Haven ramenées aux teintes du site (la forêt vue d'en haut reste dessinée : pas de photo aérienne).
        Image photo = switch (kind) {
            case 'u' -> PhotoTextures.tinted("concrete_pavement", Color.web("#c6bfb1"), 1.0, 512);
            case 'g' -> PhotoTextures.leveled("rocky_terrain_02", 0.36, 512);
            case 'm' -> PhotoTextures.leveled("sparse_grass", 0.34, 512);
            case 'k' -> PhotoTextures.tinted("rock_face", Color.web("#b3a994"), 1.15, 512);
            case 's' -> PhotoTextures.tinted("coast_sand_04", Color.web("#d3c19b"), 0.9, 512);
            case 'e' -> PhotoTextures.tinted("rock_face", Color.web("#9f927a"), 1.0, 512);
            default -> null;
        };
        if (photo != null) {
            GROUNDS.put(kind, photo);
            return photo;
        }
        int S = 256;
        Px p = new Px(S, S);
        Random r = new Random(kind * 977L);
        switch (kind) {
            case 'u' -> {
                p.rect(0, 0, S, S, Color.web("#cbc3b4"));
                for (int ty = 0; ty < S; ty += 32) for (int tx = 0; tx < S; tx += 32) p.shade(tx, ty, tx + 32, ty + 32, 0.94 + 0.1 * r.nextDouble());
                for (int k = 0; k < S; k += 32) { p.shade(0, k, S, k + 1, 0.8); p.shade(k, 0, k + 1, S, 0.82); }
                p.blotch(11, 4, 0.1);
                p.blotch(12, 16, 0.05);
                for (int k = 0; k < 40; k++) spot(p, r.nextInt(S), r.nextInt(S), 2 + r.nextInt(6), Color.web("#9a9386"), 0.35);
            }
            case 'g' -> {
                p.rect(0, 0, S, S, Color.web("#6c9448"));
                p.blotch(21, 4, 0.16);
                p.blotch(22, 16, 0.1);
                for (int k = 0; k < 900; k++) spot(p, r.nextInt(S), r.nextInt(S), 1 + r.nextInt(2), r.nextBoolean() ? Color.web("#88ab5c") : Color.web("#4f7536"), 0.5);
            }
            case 'm' -> {
                p.rect(0, 0, S, S, Color.web("#8a8a64"));
                p.blotch(31, 4, 0.14);
                for (int k = 0; k < 160; k++) spot(p, r.nextInt(S), r.nextInt(S), 3 + r.nextInt(7), Color.web(r.nextDouble() < 0.7 ? "#4d5c37" : "#66744a"), 0.85);
                for (int k = 0; k < 60; k++) spot(p, r.nextInt(S), r.nextInt(S), 1 + r.nextInt(3), Color.web("#b9ae98"), 0.8);
            }
            case 'f' -> {
                p.rect(0, 0, S, S, Color.web("#2f4228"));
                for (int k = 0; k < 220; k++) {
                    int x = r.nextInt(S), y = r.nextInt(S), rad = 5 + r.nextInt(9);
                    Color c = Color.web(r.nextDouble() < 0.6 ? "#4a6638" : "#5b7843").deriveColor(0, 1, 0.85 + 0.3 * r.nextDouble(), 1);
                    spot(p, x, y, rad, c, 0.95);
                    spot(p, x - rad / 3, y - rad / 3, rad / 2, c.brighter(), 0.5); // côté soleil du houppier
                }
                p.blotch(41, 4, 0.12);
            }
            case 'k' -> {
                p.rect(0, 0, S, S, Color.web("#b6ac99"));
                p.blotch(51, 4, 0.14);
                p.blotch(52, 8, 0.08);
                for (int y = 0; y < S; y += 9 + r.nextInt(14)) p.shade(0, y, S, y + 1, 0.86); // strates
                for (int k = 0; k < 26; k++) { // fissures
                    double x = r.nextInt(S), y = r.nextInt(S), a = r.nextDouble() * Math.PI;
                    for (int s = 0; s < 40; s++) {
                        int xi = Math.floorMod((int) x, S), yi = Math.floorMod((int) y, S);
                        p.shade(xi, yi, xi + 1, yi + 1, 0.62);
                        a += (r.nextDouble() - 0.5) * 0.6;
                        x += Math.cos(a);
                        y += Math.sin(a);
                    }
                }
                for (int k = 0; k < 50; k++) spot(p, r.nextInt(S), r.nextInt(S), 2 + r.nextInt(5), Color.web("#5f6b42"), 0.7); // touffes
            }
            case 's' -> {
                p.rect(0, 0, S, S, Color.web("#d6c39c"));
                p.blotch(61, 4, 0.08);
            }
            default -> {
                p.rect(0, 0, S, S, Color.web("#a69a82"));
                p.blotch(71, 4, 0.12);
                for (int k = 0; k < 80; k++) spot(p, r.nextInt(S), r.nextInt(S), 2 + r.nextInt(4), Color.web("#6e7550"), 0.6);
            }
        }
        p.noise(kind * 131L, 0.08);
        Image img = p.image();
        GROUNDS.put(kind, img);
        return img;
    }

    /** Photo de relief (bump map) d'un sol, ou null. */
    public static Image groundBump(char kind) {
        String id = switch (kind) {
            case 'u' -> "concrete_pavement";
            case 'g' -> "rocky_terrain_02";
            case 'm' -> "sparse_grass";
            case 'k', 'e' -> "rock_face";
            case 's' -> "coast_sand_04";
            default -> null;
        };
        return id == null ? null : PhotoTextures.normal(id);
    }

    /** Taille réelle d'une répétition de texture de sol (m). */
    public static double groundTile(char kind) {
        return switch (kind) {
            case 'u' -> 4;
            case 'g' -> 7;
            case 'm', 's' -> 6;
            case 'k' -> 10;
            case 'e' -> 8;
            default -> 16;
        };
    }

    /** Carte de relief de l'asphalte photographié, ou null. */
    public static Image asphaltBump() { return PhotoTextures.normal("asphalt_track"); }

    /** Tuiles de terre cuite photographiées (toits), et leur relief ; null sans la photo. */
    public static Image roofTiles() { return PhotoTextures.raw("clay_roof_tiles_02", "diff"); }

    public static Image roofBump() { return PhotoTextures.normal("clay_roof_tiles_02"); }

    /** Tache ronde aux bords doux, qui se raccorde d'un bord de tuile à l'autre. */
    private static void spot(Px p, int cx, int cy, int rad, Color c, double opacity) {
        for (int dy = -rad; dy <= rad; dy++) for (int dx = -rad; dx <= rad; dx++) {
            double d = Math.sqrt(dx * dx + dy * dy) / Math.max(1, rad);
            if (d > 1) continue;
            double a = opacity * (1 - d * d);
            int x = Math.floorMod(cx + dx, p.W), y = Math.floorMod(cy + dy, p.H), i = y * p.W + x;
            p.r[i] = p.r[i] * (1 - a) + c.getRed() * a;
            p.g[i] = p.g[i] * (1 - a) + c.getGreen() * a;
            p.b[i] = p.b[i] * (1 - a) + c.getBlue() * a;
        }
    }

    private static Image rubber;

    /**
     * Gomme déposée sur la trajectoire : bande sombre transparente aux bords doux ; chaque ligne de l'image a une
     * opacité différente (ligne 0 : à peine visible, ligne 7 : freinage appuyé).
     */
    public static synchronized Image rubber() {
        if (rubber != null) return rubber;
        // En travers de la trajectoire (2,6 m) : bande gommée aux bords fondus, deux passages de roues plus marqués,
        // stries longitudinales ; une ligne par intensité (freinages et virages plus gommés).
        int W = 256;
        WritableImage img = new WritableImage(W, 8);
        PixelWriter w = img.getPixelWriter();
        Random r = new Random(11);
        double[] streak = new double[W];
        double acc = 0;
        for (int x = 0; x < W; x++) { acc = acc * 0.7 + (r.nextDouble() - 0.5); streak[x] = acc; }
        for (int y = 0; y < 8; y++) for (int x = 0; x < W; x++) {
            double u = (x + 0.5) / W - 0.5;
            double band = Math.exp(-Math.pow(Math.abs(u) / 0.36, 3)); // fond plat, bords doux
            double wheels = Math.exp(-Math.pow((Math.abs(u) - 0.31) / 0.07, 2)); // passages de roues (±0,8 m)
            double a = (0.07 + 0.04 * y) * (band * (0.75 + 0.35 * streak[x]) + 0.9 * wheels * band);
            w.setColor(x, y, Color.color(0.025, 0.025, 0.03, clamp(a)));
        }
        return rubber = img;
    }

    private static Image stains, dust, paint;

    /**
     * Atlas 2 x 2 des marques posées sur la chaussée (noir translucide) : tache d'huile et de poussière, rapiéçage
     * d'enrobé neuf bordé de son joint, fissures colmatées au bitume, traces de freinage.
     */
    public static synchronized Image stains() {
        if (stains != null) return stains;
        int C = 256, S = 2 * C;
        double[] a = new double[S * S];
        Random r = new Random(23);
        double[] noise = smoothNoise(S, 16, r), fine = smoothNoise(S, 64, r);
        // 0 : tache (bord irrégulier, cœur plus sombre).
        for (int y = 0; y < C; y++) for (int x = 0; x < C; x++) {
            double dx = (x + 0.5) / C - 0.5, dy = (y + 0.5) / C - 0.5, d = Math.sqrt(dx * dx + dy * dy) * 2;
            double edge = d + 0.35 * noise[y * S + x];
            a[y * S + x] = 0.42 * smoothstep(1.0, 0.55, edge) * (0.75 + 0.25 * fine[y * S + x]);
        }
        // 1 : rapiéçage (enrobé plus sombre, joint de bitume).
        for (int y = 0; y < C; y++) for (int x = 0; x < C; x++) {
            int i = y * S + C + x;
            double ex = Math.min(x, C - 1 - x) + 6 * noise[i], ey = Math.min(y, C - 1 - y) + 6 * fine[i];
            double e = Math.min(ex, ey) - 10;
            a[i] = e < 0 ? 0 : e < 4 ? 0.62 : 0.24 + 0.06 * fine[i];
        }
        // 2 : fissures colmatées (traits de bitume qui serpentent).
        for (int k = 0; k < 3; k++) {
            double x = 40 + r.nextInt(C - 80), y = 8, ang = Math.PI / 2 + (r.nextDouble() - 0.5) * 0.6;
            for (int s = 0; s < 420; s++) {
                for (int t = -1; t <= 1; t++) {
                    int px = (int) x + t, py = (int) y;
                    if (px >= 6 && px < C - 6 && py >= 6 && py < C - 6) a[(C + py) * S + px] = Math.max(a[(C + py) * S + px], t == 0 ? 0.42 : 0.2);
                }
                ang += (r.nextDouble() - 0.5) * 0.1;
                x += Math.cos(ang) * 0.8;
                y += Math.sin(ang) * 0.8;
            }
        }
        // 3 : traces de freinage (deux pneus, de plus en plus marquées vers la fin du freinage).
        for (int y = 0; y < C; y++) for (int x = 0; x < C; x++) {
            double u = (x + 0.5) / C, v = (y + 0.5) / C;
            double tyre = Math.max(Math.exp(-Math.pow((u - 0.2) / 0.07, 2)), Math.exp(-Math.pow((u - 0.8) / 0.07, 2)));
            double fade = smoothstep(0.0, 0.25, v) * smoothstep(1.0, 0.85, v);
            a[(C + y) * S + C + x] = 0.55 * tyre * fade * (0.7 + 0.3 * fine[(C + y) * S + C + x]);
        }
        WritableImage img = new WritableImage(S, S);
        PixelWriter w = img.getPixelWriter();
        for (int y = 0; y < S; y++) for (int x = 0; x < S; x++) w.setColor(x, y, Color.color(0.02, 0.02, 0.025, clamp(a[y * S + x])));
        return stains = img;
    }

    /** Poussière le long des rails (u : 0 côté piste, 1 contre le rail), éclaircit l'asphalte hors trajectoire. */
    public static synchronized Image dust() {
        if (dust != null) return dust;
        int W = 64, H = 256;
        WritableImage img = new WritableImage(W, H);
        PixelWriter w = img.getPixelWriter();
        double[] n = smoothNoise(Math.max(W, H), 16, new Random(31));
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            double u = (x + 0.5) / W;
            double a = 0.46 * Math.pow(u, 1.4) * (0.7 + 0.45 * n[y * Math.max(W, H) + x * 4]);
            w.setColor(x, y, Color.color(1, 1, 1, clamp(a)));
        }
        return dust = img;
    }

    /** Peinture blanche des lignes, usée : manques et grain (u en travers, v le long sur 8 m). */
    public static synchronized Image paint() {
        if (paint != null) return paint;
        int W = 32, H = 512;
        WritableImage img = new WritableImage(W, H);
        PixelWriter w = img.getPixelWriter();
        Random r = new Random(41);
        double[] n = smoothNoise(H, 24, r);
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            double edge = Math.min(x, W - 1 - x) + 1.5 * n[y * H + x * 16];
            double wear = 0.55 + 0.45 * smoothstep(-0.6, 0.4, n[((y * 3) % H) * H + x * 8]);
            double a = edge < 0.5 ? 0 : wear * (r.nextDouble() < 0.06 ? 0.45 : 1);
            w.setColor(x, y, Color.color(0.93, 0.93, 0.9, clamp(a)));
        }
        return paint = img;
    }

    /** Bruit lisse tuilable dans [-1, 1] (size x size, period cellules). */
    private static double[] smoothNoise(int size, int period, Random r) {
        double[] g = new double[period * period];
        for (int k = 0; k < g.length; k++) g[k] = r.nextDouble() * 2 - 1;
        double[] out = new double[size * size];
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            double fx = x * (double) period / size, fy = y * (double) period / size;
            int ax = (int) fx, ay = (int) fy;
            double u = fx - ax, v = fy - ay;
            u = u * u * (3 - 2 * u); v = v * v * (3 - 2 * v);
            int x0 = ax % period, x1 = (ax + 1) % period, y0 = ay % period, y1 = (ay + 1) % period;
            out[y * size + x] = (g[y0 * period + x0] * (1 - u) + g[y0 * period + x1] * u) * (1 - v)
                    + (g[y1 * period + x0] * (1 - u) + g[y1 * period + x1] * u) * v;
        }
        return out;
    }

    private static double smoothstep(double e0, double e1, double x) {
        double t = clamp((x - e0) / (e1 - e0));
        return t * t * (3 - 2 * t);
    }

    private static Image railing;

    /** Garde-corps de balcon en fer forgé (transparent entre les barreaux). */
    public static synchronized Image railing() {
        if (railing != null) return railing;
        WritableImage img = new WritableImage(64, 64);
        PixelWriter w = img.getPixelWriter();
        Color iron = Color.color(0.13, 0.12, 0.11, 1);
        for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) {
            boolean rail = y < 5 || y >= 58;
            boolean bar = x % 8 < 2;
            boolean curl = y > 40 && y < 46 && (x % 16 < 10);
            w.setColor(x, y, rail || bar || curl ? iron : Color.TRANSPARENT);
        }
        return railing = img;
    }

    /**
     * Façades de la Riviera, couleurs cuites dans la texture (le matériau reste blanc) pour que volets, verre et
     * ferronnerie gardent leur propre couleur sur un mur rose ou ocre. Une tuile = une travée (3,6 m) sur un étage
     * (3,2 m), le haut de l'image au plafond de l'étage.
     * <ul>
     *   <li>{@code tower} faux : immeuble ancien, porte-fenêtre entre deux volets à lames, balcon en fer forgé ;</li>
     *   <li>{@code tower} vrai : tour d'habitation, baie vitrée, garde-corps en verre et nez de dalle blanc.</li>
     * </ul>
     */
    public static synchronized Image riviera(String wallHex, boolean tower) {
        String key = wallHex + (tower ? "t" : "");
        Image cached = BAKED.get(key);
        if (cached != null) return cached;
        Color wall = Color.web(wallHex);
        int S = 128;
        WritableImage img = new WritableImage(S, S);
        PixelWriter w = img.getPixelWriter();
        // Volets : vert, vert de gris ou brun selon la façade (stable par teinte).
        String[] shutters = {"#56775d", "#6d8a78", "#7a5c40", "#4d6b5a"};
        Color shutter = Color.web(shutters[Math.floorMod(wallHex.hashCode(), shutters.length)]);
        Random r = new Random(wallHex.hashCode());
        for (int y = 0; y < S; y++) {
            for (int x = 0; x < S; x++) {
                Color c;
                if (tower) {
                    if (y < 64) { // baie vitrée (reflet du ciel), meneaux tous les quarts de travée
                        double g = 0.4 + 0.24 * (1 - y / 64.0);
                        c = x % 32 < 2 ? Color.web("#d9dcdf") : Color.color(g * 0.76, g * 0.93, g * 1.18); // reflet de ciel bleuté
                    } else if (y < 70) {
                        c = Color.web("#d4d2cc"); // ombre sous la dalle du dessus
                    } else if (y < 96) { // garde-corps vitré, main courante en haut
                        c = y < 73 ? Color.web("#f2f2f0") : Color.color(0.6, 0.68, 0.72);
                    } else { // nez de dalle
                        c = wall.deriveColor(0, 1, y > 124 ? 0.86 : 1.0, 1);
                    }
                } else {
                    boolean glass = x >= 46 && x < 82 && y >= 20 && y < 114;
                    boolean frame = x >= 44 && x < 84 && y >= 18 && y < 114 && !glass;
                    boolean shut = (x >= 28 && x < 44 || x >= 84 && x < 100) && y >= 18 && y < 114;
                    boolean lintel = x >= 24 && x < 104 && y >= 12 && y < 18;
                    boolean slab = x >= 20 && x < 108 && y >= 114 && y < 119;
                    boolean rail = x >= 22 && x < 106 && (y >= 86 && y < 89 || y >= 89 && y < 114 && x % 5 == 0);
                    if (rail) c = Color.web("#2a2826");
                    else if (slab) c = Color.web("#e9e5dc").deriveColor(0, 1, y == 118 ? 0.75 : 1, 1);
                    else if (glass) {
                        double g = 0.3 + 0.16 * Math.max(0, 1 - (y - 20) / 50.0);
                        c = x == 63 || x == 64 ? Color.web("#e8e6e0") : Color.color(g * 0.95, g * 1.02, g * 1.12);
                    } else if (frame) c = Color.web("#efede8");
                    else if (shut) c = shutter.deriveColor(0, 1, (y - 18) % 4 == 0 ? 0.72 : 1.0, 1);
                    else if (lintel) c = wall.interpolate(Color.WHITE, 0.45);
                    else c = wall.deriveColor(0, 1, 0.97 + 0.06 * r.nextDouble(), 1); // enduit légèrement grené
                }
                w.setColor(x, y, c);
            }
        }
        BAKED.put(key, img);
        return img;
    }

    /** Spectateurs : points de couleur sur fond sombre. */
    public static synchronized Image crowd() {
        if (crowd != null) return crowd;
        int W = 128, H = 32;
        WritableImage img = new WritableImage(W, H);
        PixelWriter w = img.getPixelWriter();
        Random r = new Random(5);
        Color[] shirts = {Color.web("#e10600"), Color.web("#ffffff"), Color.web("#f2c14e"), Color.web("#1d3b6b"), Color.web("#ff8000"),
                Color.web("#27f4d2"), Color.web("#2b2b2b"), Color.web("#c9c9c9"), Color.web("#3671c6"), Color.web("#52e252")};
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) w.setColor(x, y, Color.color(0.16, 0.16, 0.18));
        for (int row = 0; row < 4; row++) {
            for (int x = 1; x < W - 2; x += 3) {
                if (r.nextDouble() < 0.12) continue;
                Color c = shirts[r.nextInt(shirts.length)];
                int y0 = row * 8 + 2;
                for (int dy = 0; dy < 5; dy++) for (int dx = 0; dx < 2; dx++) w.setColor(x + dx, y0 + dy, dy < 2 ? Color.color(0.85, 0.7, 0.58) : c);
            }
        }
        return crowd = img;
    }

    /** Grillage de sécurité (transparent entre les mailles). */
    public static synchronized Image fence() {
        if (fence != null) return fence;
        int S = 32;
        WritableImage img = new WritableImage(S, S);
        PixelWriter w = img.getPixelWriter();
        for (int y = 0; y < S; y++) {
            for (int x = 0; x < S; x++) {
                boolean wire = (x + y) % 8 == 0 || (x - y + 64) % 8 == 0;
                w.setColor(x, y, wire ? Color.color(0.55, 0.57, 0.6, 0.75) : Color.TRANSPARENT);
            }
        }
        return fence = img;
    }

    public static synchronized Image banner(int style) {
        int k = Math.floorMod(style, BANNER_STYLES.length);
        Image img = BANNERS.get(k);
        if (img != null) return img;
        String[] s = BANNER_STYLES[k];
        Canvas c = new Canvas(512, 64);
        GraphicsContext g = c.getGraphicsContext2D();
        g.setFill(Color.web(s[1]));
        g.fillRect(0, 0, 512, 64);
        if (s[0].equals("TSP_LOGO")) {
            // Vrai logo de Télécom SudParis (Wikipédia, marque de l'école) : bloc « TELECOM SudParis » et bande bleue IMT
            // en alternance, comme sur les panneaux de sponsor.
            Image logo = sponsorLogo();
            if (logo != null) {
                for (int rep = 0; rep < 2; rep++) {
                    double x0 = 10 + rep * 251;
                    g.drawImage(logo, 12, 15, 616, 425, x0, 4, 81, 56);
                    g.drawImage(logo, 12, 467, 616, 164, x0 + 91, 12, 150, 40);
                }
                g.setFill(Color.web(s[2]));
                g.fillRect(0, 0, 512, 2);
                g.fillRect(0, 62, 512, 2);
                SnapshotParameters lp = new SnapshotParameters();
                lp.setFill(Color.TRANSPARENT);
                img = c.snapshot(lp, null);
                BANNERS.put(k, img);
                return img;
            }
            s = new String[]{"TELECOM SUDPARIS", s[1], s[2]}; // sans le fichier du logo : le nom en toutes lettres
        }
        g.setFill(Color.web(s[2]));
        Font font = Font.font("Arial", FontWeight.EXTRA_BOLD, FontPosture.ITALIC, 40);
        javafx.scene.text.Text probe = new javafx.scene.text.Text(s[0]);
        probe.setFont(font);
        double tw = probe.getLayoutBounds().getWidth();
        if (tw > 470) font = Font.font("Arial", FontWeight.EXTRA_BOLD, FontPosture.ITALIC, 40 * 470 / tw); // texte long : on réduit
        g.setFont(font);
        g.setTextAlign(TextAlignment.CENTER);
        g.setTextBaseline(VPos.CENTER);
        g.fillText(s[0], 256, 33);
        g.fillRect(0, 0, 512, 3);
        g.fillRect(0, 61, 512, 3);
        SnapshotParameters p = new SnapshotParameters();
        p.setFill(Color.TRANSPARENT);
        img = c.snapshot(p, null);
        BANNERS.put(k, img);
        return img;
    }

    private static Image sponsor;
    private static boolean sponsorTried;

    /** Logo de Télécom SudParis (resources/trackfx/textures/logos), ou null. */
    private static Image sponsorLogo() {
        if (!sponsorTried) {
            sponsorTried = true;
            try (var in = Textures.class.getResourceAsStream("/trackfx/textures/logos/telecom_sudparis.png")) {
                if (in != null) sponsor = new Image(in);
            } catch (Exception e) {
                sponsor = null;
            }
        }
        return sponsor;
    }

    /** Index de style de bannière pour un identifiant de marque du jeu web (stable). */
    public static int bannerFor(String brand) {
        if (brand == null || brand.isEmpty()) return 0;
        return Math.floorMod(brand.hashCode(), BANNER_STYLES.length);
    }

    public static PhongMaterial material(Image diffuse, Color tint) {
        PhongMaterial m = new PhongMaterial(tint);
        m.setDiffuseMap(diffuse);
        m.setSpecularColor(Color.rgb(25, 25, 25));
        m.setSpecularPower(10);
        return m;
    }

    private static double clamp(double v) { return Math.max(0, Math.min(1, v)); }
}
