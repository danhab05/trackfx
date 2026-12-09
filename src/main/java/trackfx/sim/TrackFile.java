package trackfx.sim;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import trackfx.util.Json;

/**
 * Description d'un circuit pour la simulation (format "track.json" du jeu web FwanTrack, généré depuis
 * OpenStreetMap). Repère local en mètres autour de la ligne de départ : x vers l'est, y vers le haut, z vers le sud.
 */
public final class TrackFile {
    /** Échappatoire (ou voie des stands) : un couloir roulable en plus du circuit. */
    public static final class EscapeData {
        public double[] points; // x, y, z, ...
        public double halfWidth;
        public String surface;
        public boolean pit, cut, end;
        public String brand;
    }

    public static final class Corner {
        public final String name;
        public final int index;
        public Corner(String name, int index) { this.name = name; this.index = index; }
    }

    public String id, name, country;
    /** Boucle fermée de l'axe, [x, y, z] par échantillon (1 m d'écart). L'échantillon 0 est sur la ligne. */
    public double[] points;
    /** Demi-largeur de la chaussée peinte. */
    public double[] halfWidth;
    /** Distance de l'axe aux rails gauche / droit (>= halfWidth, plus grande aux dégagements). */
    public double[] limitLeft, limitRight;
    public List<EscapeData> escapes = new ArrayList<>();
    /** Plages d'échantillons couvertes (tunnels), visuel seulement. */
    public int[][] tunnels = new int[0][];
    /** Points de passage intermédiaires (indices d'échantillons) dans l'ordre. */
    public int[] checkpoints;
    /** Indices (dans checkpoints) qui terminent le secteur 1 et le secteur 2. */
    public int[] sectorEnds;
    public List<Corner> corners = new ArrayList<>();
    /** Distance (m) derrière la ligne où la voiture est placée au départ arrêté. */
    public double gridOffset = 8;
    public String attribution = "";
    public String hudTower, hudMap, hudTitle;
    public boolean permanent, trackLimits;
    /** Réglage aéro du circuit (null : valeurs par défaut de la voiture). */
    public Double setupDrag, setupGripAero, setupGrip;
    public double pitLimitKmh = 60;
    /** Dégagements par échantillon, en longueurs codées ("a3g12" = 3 m d'asphalte puis 12 m de gravier). */
    public String[] runoffLeft, runoffRight;

    public int sampleCount() { return points.length / 3; }

    public static TrackFile fromJson(Map<String, Object> m) {
        TrackFile t = new TrackFile();
        t.id = Json.str(m, "id", "?");
        t.name = Json.str(m, "name", t.id);
        t.country = Json.str(m, "country", "");
        t.points = Json.doubles(m.get("points"));
        t.halfWidth = Json.doubles(m.get("halfWidth"));
        t.limitLeft = Json.doubles(m.get("limitLeft"));
        t.limitRight = Json.doubles(m.get("limitRight"));
        for (Object o : Json.list(m.get("escapes"))) {
            Map<String, Object> e = Json.obj(o);
            EscapeData d = new EscapeData();
            d.points = Json.doubles(e.get("points"));
            d.halfWidth = Json.num(e, "halfWidth", 4);
            d.surface = Json.str(e, "surface", null);
            d.pit = Json.bool(e, "pit");
            d.cut = Json.bool(e, "cut");
            d.end = Json.bool(e, "end");
            d.brand = Json.str(e, "brand", null);
            t.escapes.add(d);
        }
        List<Object> tun = Json.list(m.get("tunnels"));
        t.tunnels = new int[tun.size()][];
        for (int k = 0; k < tun.size(); k++) t.tunnels[k] = Json.ints(tun.get(k));
        t.checkpoints = Json.ints(m.get("checkpoints"));
        t.sectorEnds = Json.ints(m.get("sectorEnds"));
        for (Object o : Json.list(m.get("corners"))) {
            Map<String, Object> c = Json.obj(o);
            t.corners.add(new Corner(Json.str(c, "name", ""), (int) Json.num(c, "index", 0)));
        }
        t.gridOffset = Json.num(m, "gridOffset", 8);
        t.attribution = Json.str(m, "attribution", "");
        Object hud = m.get("hud");
        if (hud != null) {
            Map<String, Object> h = Json.obj(hud);
            t.hudTower = Json.str(h, "tower", null);
            t.hudMap = Json.str(h, "map", null);
            t.hudTitle = Json.str(h, "title", null);
        }
        t.permanent = Json.bool(m, "permanent");
        t.trackLimits = Json.bool(m, "trackLimits");
        Object setup = m.get("setup");
        if (setup != null) {
            Map<String, Object> s = Json.obj(setup);
            if (s.get("drag") instanceof Number n) t.setupDrag = n.doubleValue();
            if (s.get("gripAero") instanceof Number n) t.setupGripAero = n.doubleValue();
            if (s.get("grip") instanceof Number n) t.setupGrip = n.doubleValue();
        }
        t.pitLimitKmh = Json.num(m, "pitLimit", 60);
        Object runoff = m.get("runoff");
        if (runoff != null) {
            Map<String, Object> r = Json.obj(runoff);
            t.runoffLeft = Json.list(r.get("left")).toArray(new String[0]);
            t.runoffRight = Json.list(r.get("right")).toArray(new String[0]);
        }
        return t;
    }
}
