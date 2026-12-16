package trackfx.render;

import java.util.List;

import javafx.geometry.Point3D;
import javafx.scene.AmbientLight;
import javafx.scene.DirectionalLight;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Paint;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.paint.Stop;
import javafx.scene.shape.MeshView;
import trackfx.data.SceneData;
import trackfx.render.MeshBuilder.V;
import trackfx.sim.Track;

/** Le monde 3D d'un circuit : piste + décor + lumières + ciel. Construit hors du fil JavaFX (écran de chargement). */
public final class WorldView {
    /** Racine : décor opaque, trajectoire, voitures, grillages (transparents en dernier). */
    public final Group root = new Group();
    public final Group cars = new Group();
    public final Group lineGroup = new Group();
    public final Paint sky;
    public final String skyKind;
    public final int triangles;

    /** Hauteur du terrain (et des toits) sous (x, z), pour ne pas poser de caméra dans le décor. */
    private final SceneData sceneRef;
    private java.util.Map<Long, java.util.List<SceneData.Building>> bgrid;

    /**
     * Plus haut obstacle à la verticale de (x, z) : terrain détaillé ou toit d'un bâtiment (repère circuit),
     * -infini hors du décor.
     */
    public double groundAt(double x, double z) {
        double h = Double.NEGATIVE_INFINITY;
        Double stand = standHeights.get(cell2(x, z));
        if (stand != null) h = stand;
        SceneData.HeightGrid g = sceneRef.terrain;
        if (g != null) {
            double fx = (x - g.originX) / g.cell, fz = (z - g.originZ) / g.cell;
            int i = (int) Math.floor(fx), j = (int) Math.floor(fz);
            if (i >= 0 && j >= 0 && i + 1 < g.nx && j + 1 < g.nz) {
                double u = fx - i, w = fz - j;
                h = Math.max(h, (g.h(i, j) * (1 - u) + g.h(i + 1, j) * u) * (1 - w) + (g.h(i, j + 1) * (1 - u) + g.h(i + 1, j + 1) * u) * w);
            }
        }
        if (bgrid == null) {
            java.util.Map<Long, java.util.List<SceneData.Building>> gmap = new java.util.HashMap<>();
            for (SceneData.Building b : sceneRef.buildings) {
                double x0 = 1e18, z0 = 1e18, x1 = -1e18, z1 = -1e18;
                for (int k = 0; k + 1 < b.p.length; k += 2) {
                    x0 = Math.min(x0, b.p[k]); x1 = Math.max(x1, b.p[k]); z0 = Math.min(z0, b.p[k + 1]); z1 = Math.max(z1, b.p[k + 1]);
                }
                for (long gx = (long) Math.floor(x0 / 40); gx <= (long) Math.floor(x1 / 40); gx++)
                    for (long gz = (long) Math.floor(z0 / 40); gz <= (long) Math.floor(z1 / 40); gz++)
                        gmap.computeIfAbsent(gx * 1_000_003L + gz, q -> new java.util.ArrayList<>()).add(b);
            }
            bgrid = gmap;
        }
        java.util.List<SceneData.Building> near = bgrid.getOrDefault((long) Math.floor(x / 40) * 1_000_003L + (long) Math.floor(z / 40), java.util.List.of());
        for (SceneData.Building b : near) {
            if (b.top + 5 <= h) continue; // +5 m : faîtage des toits en croupe, dômes des monuments
            double[] p = b.p;
            int m = p.length / 2;
            boolean in = false;
            for (int k = 0, q = m - 1; k < m; q = k++) {
                double xi = p[k * 2], zi = p[k * 2 + 1], xj = p[q * 2], zj = p[q * 2 + 1];
                if ((zi > z) != (zj > z) && x < (xj - xi) * (z - zi) / (zj - zi) + xi) in = !in;
            }
            if (in) h = Math.max(h, b.top + 5);
        }
        return h;
    }

    /** Y a-t-il une tribune (ou un tunnel) de ce côté de la piste près de l'échantillon i (côté +1 droite, -1 gauche) ? */
    public boolean standAt(Track track, int i, int side) {
        int n = track.n;
        for (SceneData.Range r : sceneRef.grandstands) {
            if ((r.side >= 0 ? 1 : -1) != side) continue;
            int len = Math.floorMod(r.to - r.from, n);
            if (Math.floorMod(i - r.from + 12, n) <= len + 24) return true;
        }
        for (int[] t : track.data.tunnels) {
            int len = Math.floorMod(t[1] - t[0], n);
            if (Math.floorMod(i - t[0] + 6, n) <= len + 12) return true;
        }
        return false;
    }

    /** La ligne de vue (x0, y0, z0) -> (x1, y1, z1) traverse-t-elle un mur de soutènement sous son sommet ? */
    public boolean wallBetween(double x0, double y0, double z0, double x1, double y1, double z1) {
        double minX = Math.min(x0, x1), maxX = Math.max(x0, x1), minZ = Math.min(z0, z1), maxZ = Math.max(z0, z1);
        double dx = x1 - x0, dz = z1 - z0;
        for (SceneData.Retaining r : sceneRef.retaining) {
            double[] p = r.p;
            for (int k = 0; k + 7 < p.length; k += 4) {
                double ax = p[k], az = p[k + 1], bx = p[k + 4], bz = p[k + 5];
                if (Math.max(ax, bx) < minX || Math.min(ax, bx) > maxX || Math.max(az, bz) < minZ || Math.min(az, bz) > maxZ) continue;
                double ex = bx - ax, ez = bz - az, den = dx * ez - dz * ex;
                if (Math.abs(den) < 1e-9) continue;
                double wx = ax - x0, wz = az - z0;
                double t = (wx * ez - wz * ex) / den, u = (wx * dz - wz * dx) / den;
                if (t <= 0.02 || t >= 0.98 || u < 0 || u > 1) continue;
                double wallTop = p[k + 3] + (p[k + 7] - p[k + 3]) * u;
                if (y0 + (y1 - y0) * t < wallTop - 0.2) return true;
            }
        }
        return false;
    }

    /** Hauteur des tribunes (toit compris), par case de 2 m, pour les lignes de vue des caméras TV. */
    private final java.util.Map<Long, Double> standHeights = new java.util.HashMap<>();

    private static long cell2(double x, double z) { return (long) Math.floor(x / 2) * 1_000_003L + (long) Math.floor(z / 2); }

    public WorldView(Track track, SceneData scene) {
        this.sceneRef = scene;
        // Volumes des tribunes (mêmes dimensions que TrackView.grandstands).
        for (SceneData.Range r : scene.grandstands) {
            int s = r.side >= 0 ? 1 : -1, rows = (int) Math.max(4, Math.min(30, r.a));
            double gap = r.b > 0 ? r.b : 1.5, back = 0.4 + rows * 0.85, top = 1.2 + rows * 0.5 + 4.4;
            int len = Math.floorMod(r.to - r.from, track.n);
            for (int k = 0; k <= len; k++) {
                int i = (r.from + k) % track.n;
                double lim = (s > 0 ? track.lr[i] : track.ll[i]) + gap;
                for (double lat = lim; lat <= lim + back; lat += 1.0) {
                    double x = track.px[i] - track.tz[i] * s * lat, z = track.pz[i] + track.tx[i] * s * lat;
                    standHeights.merge(cell2(x, z), track.py[i] + top, Math::max);
                }
            }
        }
        Layers L = new Layers();
        skyKind = scene.sky == null ? "day" : scene.sky;
        boolean night = skyKind.equals("night"), dusk = skyKind.equals("dusk");
        // Direction du soleil (repère circuit : vient du sud-ouest, haut) -> repère JavaFX (x, -y, -z).
        V d = night ? new V(0.1, -1, 0.15) : dusk ? new V(0.8, -0.35, -0.3) : new V(0.55, -0.68, -0.48);
        TrackView tv = new TrackView(track, scene, L);
        tv.build();
        SceneryView sv = new SceneryView(scene, L, track, night ? null : d.mul(-1));
        sv.skip = b -> Landmarks.modelFor(scene, b) != null; // remplacés par les monuments modélisés
        sv.build();
        // Mer (ou sol à perte de vue si la scène n'a pas de relief lointain).
        double R = 30000;
        if (sv.hasSea) {
            L.water.quad(new V(-R, 0, -R), new V(R, 0, -R), new V(R, 0, R), new V(-R, 0, R),
                    night ? Color.web("#0b1a26") : dusk ? Color.web("#1a4560") : Color.web("#1b5c78"), MeshBuilder.UP);
        } else if (scene.far == null) {
            double y = -0.4;
            L.pal.quad(new V(-R, y, -R), new V(R, y, -R), new V(R, y, R), new V(-R, y, R), Color.web("#5f8a45"), MeshBuilder.UP);
        }
        int tris = 0;
        PhongMaterial palMat = L.palette.material();
        tris += add(root, L.pal.build(palMat), L.pal);
        // Brume : couleur du ciel près de l'horizon, mêlée selon la distance (pas la nuit).
        Color haze = dusk ? Color.web("#d9b39a") : Color.web("#cddcea");
        double hazeGain = night ? 0 : dusk ? 0.8 : 1;
        for (int b = 1; b < Haze.BANDS; b++) {
            MeshBuilder mb = L.palHaze(b);
            if (mb == null) continue;
            PhongMaterial m = hazed(new PhongMaterial(Color.WHITE), Haze.fraction(b) * hazeGain, haze, 1);
            m.setDiffuseMap(palMat.getDiffuseMap());
            m.setSpecularColor(palMat.getSpecularColor());
            m.setSpecularPower(palMat.getSpecularPower());
            tris += add(root, mb.build(m), mb);
        }
        PhongMaterial road = Textures.material(Textures.asphalt(), Color.WHITE);
        // Pas de relief sur la route : la carte de normales en mosaïque créait un moiré en bandes.
        // Léger reflet du soleil à jour frisant (asphalte sec, comme face au soleil en vraie course).
        road.setSpecularColor(Color.rgb(52, 52, 52));
        road.setSpecularPower(9);
        tris += add(root, L.asphalt.build(road), L.asphalt);
        for (var e : L.facades.entrySet()) {
            String key = e.getKey();
            char kind = key.length() > 7 ? key.charAt(7) : ' ';
            String hex = key.substring(0, 7);
            PhongMaterial mat;
            if ("rpsgtu".indexOf(kind) >= 0) {
                mat = Textures.material(Textures.riviera(hex, kind), Color.WHITE);
                if (key.length() >= 11) {
                    // Tranche de brume, ombre d'un voisin (lumière du soleil retirée), nuance propre à l'immeuble.
                    int band = key.charAt(8) - '0';
                    boolean shadowed = key.charAt(9) == 'd';
                    double gain = (0.93 + 0.06 * (key.charAt(10) - '0')) * (shadowed ? 0.6 : 1);
                    mat = hazed(mat, Haze.fraction(band) * hazeGain, haze, gain);
                }
            } else {
                mat = Textures.material(Textures.facade(kind == 'm'), Color.web(hex));
            }
            tris += add(root, e.getValue().build(mat), e.getValue());
        }
        for (var e : L.grounds.entrySet()) {
            String key = e.getKey(); // nature, tranche de brume, nuance
            PhongMaterial m = Textures.material(Textures.ground(key.charAt(0)), Color.WHITE);
            m.setSpecularColor(Color.rgb(12, 12, 12));
            m.setBumpMap(Textures.groundBump(key.charAt(0))); // relief photographié (pavés, cailloux, herbe)
            tris += add(root, e.getValue().build(hazed(m, Haze.fraction(key.charAt(1) - '0') * hazeGain, haze, 0.92 + 0.06 * (key.charAt(2) - '0'))), e.getValue());
        }
        for (var e : L.roofs.entrySet()) {
            String key = e.getKey(); // tranche de brume, nuance
            PhongMaterial m = Textures.material(Textures.roofTiles(), Color.WHITE);
            m.setBumpMap(Textures.roofBump());
            m.setSpecularColor(Color.rgb(30, 26, 22));
            tris += add(root, e.getValue().build(hazed(m, Haze.fraction(key.charAt(0) - '0') * hazeGain, haze, 0.88 + 0.08 * (key.charAt(1) - '0'))), e.getValue());
        }
        for (int k = 0; k < L.banners.length; k++) tris += add(root, L.banners[k].build(Textures.material(Textures.banner(k), Color.WHITE)), L.banners[k]);
        tris += add(root, L.crowd.build(Textures.material(Textures.crowd(), Color.WHITE)), L.crowd);
        PhongMaterial glow = new PhongMaterial(Color.BLACK);
        glow.setDiffuseMap(palMat.getDiffuseMap());
        glow.setSelfIlluminationMap(palMat.getDiffuseMap());
        tris += add(root, L.glow.build(glow), L.glow);
        PhongMaterial water = new PhongMaterial(Color.WHITE);
        water.setDiffuseMap(palMat.getDiffuseMap());
        water.setSpecularColor(night ? Color.rgb(60, 70, 90) : Color.rgb(170, 170, 160));
        water.setSpecularPower(60);
        tris += add(root, L.water.build(water), L.water);
        tris += add(lineGroup, L.line.build(palMat), L.line);
        lineGroup.setVisible(false);
        Group fences = new Group();
        // Couches translucides posées sur la chaussée, de la plus basse à la plus haute (ordre de dessin = hauteur) :
        // marques (0,024 m), poussière (0,027), peinture (0,032), gomme (0,05).
        PhongMaterial stainMat = new PhongMaterial(Color.BLACK);
        stainMat.setDiffuseMap(Textures.stains());
        stainMat.setSpecularColor(Color.BLACK);
        PhongMaterial toneMat = new PhongMaterial(Color.color(0, 0, 0, 0.45));
        toneMat.setDiffuseMap(Textures.stains());
        toneMat.setSpecularColor(Color.BLACK);
        tris += add(fences, L.tones.build(toneMat), L.tones); // reprises de chaussée (0,022 m)
        tris += add(fences, L.stains.build(stainMat), L.stains);
        PhongMaterial dustMat = new PhongMaterial(Color.color(0.72, 0.69, 0.63));
        dustMat.setDiffuseMap(Textures.dust());
        dustMat.setSpecularColor(Color.BLACK);
        tris += add(fences, L.dust.build(dustMat), L.dust);
        PhongMaterial paintMat = new PhongMaterial(Color.WHITE);
        paintMat.setDiffuseMap(Textures.paint());
        paintMat.setSpecularColor(Color.rgb(30, 30, 30));
        tris += add(fences, L.paint.build(paintMat), L.paint);
        PhongMaterial rubberMat = new PhongMaterial(Color.BLACK);
        rubberMat.setDiffuseMap(Textures.rubber());
        rubberMat.setSpecularColor(Color.BLACK);
        tris += add(fences, L.rubber.build(rubberMat), L.rubber); // gomme sur la trajectoire
        tris += add(fences, L.fence.build(Textures.material(Textures.fence(), Color.WHITE)), L.fence);
        tris += add(fences, L.railing.build(Textures.material(Textures.railing(), Color.WHITE)), L.railing);
        root.getChildren().add(Landmarks.build(scene, track, haze, hazeGain)); // monuments (Blender)
        root.getChildren().addAll(lineGroup, cars, fences);
        triangles = tris;

        // Lumières.
        AmbientLight amb = new AmbientLight(night ? Color.color(0.42, 0.44, 0.55) : dusk ? Color.color(0.5, 0.45, 0.48) : Color.color(0.47, 0.49, 0.54)); // jour : soleil franc, faces à l'ombre éclairées par le ciel
        DirectionalLight sun = new DirectionalLight(night ? Color.color(0.55, 0.55, 0.6) : dusk ? Color.color(0.95, 0.62, 0.38) : Color.color(0.92, 0.86, 0.74));
        sun.setDirection(new Point3D(d.x(), -d.y(), -d.z()));
        DirectionalLight fill = new DirectionalLight(night || dusk ? Color.color(0.16, 0.17, 0.2) : Color.color(0.3, 0.33, 0.4));
        fill.setDirection(new Point3D(-d.x(), 0.3, d.z()));
        root.getChildren().addAll(amb, sun, fill);
        root.setMouseTransparent(true);

        sky = switch (skyKind) {
            case "night" -> new LinearGradient(0, 0, 0, 1, true, CycleMethod.NO_CYCLE, new Stop(0, Color.web("#03050c")), new Stop(0.55, Color.web("#0c1230")), new Stop(1, Color.web("#2a2140")));
            case "dusk" -> new LinearGradient(0, 0, 0, 1, true, CycleMethod.NO_CYCLE, new Stop(0, Color.web("#1d2a57")), new Stop(0.5, Color.web("#7a5a8a")), new Stop(1, Color.web("#f2a65e")));
            default -> new LinearGradient(0, 0, 0, 1, true, CycleMethod.NO_CYCLE, new Stop(0, Color.web("#3f86c9")), new Stop(0.6, Color.web("#9cc8ea")), new Stop(1, Color.web("#dcebf4")));
        };
    }

    // ------------------------------------------------------------------ écartement hors champ

    /** MeshViews du décor (fixes) et leur sphère englobante dans le repère de la scène. */
    private MeshView[] cullViews;
    private double[] cullSphere;
    private boolean[] cullShown;

    /**
     * Masque les morceaux du décor entièrement hors du cône de vue de la caméra : JavaFX envoie sinon au GPU les
     * 760 000 triangles de Monaco à chaque image, même ceux situés derrière la voiture.
     */
    public void cull(javafx.scene.PerspectiveCamera cam, double aspect) {
        if (cullViews == null) {
            List<MeshView> views = new java.util.ArrayList<>();
            collect(root, views);
            cullViews = views.toArray(new MeshView[0]);
            cullSphere = new double[cullViews.length * 4];
            cullShown = new boolean[cullViews.length];
            java.util.Arrays.fill(cullShown, true);
            if (System.getProperty("trackfx.perf") != null) System.out.println("PERF morceaux de décor : " + cullViews.length);
            for (int k = 0; k < cullViews.length; k++) {
                javafx.geometry.Bounds b = cullViews[k].localToScene(cullViews[k].getBoundsInLocal());
                cullSphere[k * 4] = (b.getMinX() + b.getMaxX()) / 2;
                cullSphere[k * 4 + 1] = (b.getMinY() + b.getMaxY()) / 2;
                cullSphere[k * 4 + 2] = (b.getMinZ() + b.getMaxZ()) / 2;
                cullSphere[k * 4 + 3] = 0.5 * Math.sqrt(b.getWidth() * b.getWidth() + b.getHeight() * b.getHeight() + b.getDepth() * b.getDepth());
            }
        }
        javafx.scene.transform.Transform tr = cam.getLocalToSceneTransform();
        Point3D pos = tr.transform(0, 0, 0), f = tr.deltaTransform(0, 0, 1).normalize();
        double half = Math.atan(Math.tan(Math.toRadians(cam.getFieldOfView()) / 2) * Math.sqrt(1 + aspect * aspect))
                + Math.toRadians(4); // marge : la caméra bouge entre deux images
        double sinH = Math.sin(Math.min(half, Math.PI / 2)), cosH = Math.cos(Math.min(half, Math.PI / 2));
        double px = pos.getX(), py = pos.getY(), pz = pos.getZ(), fx = f.getX(), fy = f.getY(), fz = f.getZ();
        for (int k = 0; k < cullViews.length; k++) {
            int o = k * 4;
            double vx = cullSphere[o] - px, vy = cullSphere[o + 1] - py, vz = cullSphere[o + 2] - pz, r = cullSphere[o + 3];
            // Sphère contre cône : distance le long de l'axe (a) et à l'axe (b).
            double a = vx * fx + vy * fy + vz * fz;
            double b = Math.sqrt(Math.max(0, vx * vx + vy * vy + vz * vz - a * a));
            boolean in = b * cosH - a * sinH <= r;
            if (cullShown[k] != in) {
                cullShown[k] = in;
                cullViews[k].setVisible(in);
            }
        }
    }

    private void collect(javafx.scene.Parent p, List<MeshView> out) {
        for (Node n : p.getChildrenUnmodifiable()) {
            if (n == cars) continue;
            if (n instanceof MeshView m) out.add(m);
            else if (n instanceof javafx.scene.Parent q) collect(q, out);
        }
    }

    private static final java.util.Map<Integer, javafx.scene.image.Image> SOLID = new java.util.HashMap<>();

    /**
     * Brume et luminosité appliquées à un matériau : couleur diffuse x gain x (1 - f), plus la brume x f en
     * auto-éclairage (image d'un pixel uni).
     */
    static PhongMaterial hazed(PhongMaterial m, double f, Color haze, double gain) {
        m.setDiffuseColor(Color.gray(Math.max(0, Math.min(1, gain * (1 - f)))));
        if (f > 0.001) {
            Color add = Color.color(haze.getRed() * f, haze.getGreen() * f, haze.getBlue() * f);
            int key = (int) Math.round(add.getRed() * 255) << 16 | (int) Math.round(add.getGreen() * 255) << 8 | (int) Math.round(add.getBlue() * 255);
            javafx.scene.image.Image img;
            synchronized (SOLID) {
                img = SOLID.computeIfAbsent(key, k -> {
                    javafx.scene.image.WritableImage w = new javafx.scene.image.WritableImage(2, 2);
                    for (int y = 0; y < 2; y++) for (int x = 0; x < 2; x++) w.getPixelWriter().setColor(x, y, add);
                    return w;
                });
            }
            m.setSelfIlluminationMap(img);
        }
        return m;
    }

    private static int add(Group g, List<MeshView> views, MeshBuilder b) {
        for (Node v : views) g.getChildren().add(v);
        return b.triangles();
    }
}
