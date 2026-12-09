package trackfx.data;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import trackfx.sim.Track;
import trackfx.sim.TrackFile;
import trackfx.util.Json;

/** Les circuits du jeu : l'ovale (généré) puis les circuits réels reconstitués d'après OpenStreetMap. */
public final class Circuit {
    /** Temps de référence réel (Q3) affiché dans la tour de chronométrage. */
    public record RefDriver(String code, String team, String color, int time) {}

    public final String id, label, gp, circuitName, city, session;
    public final double lengthKm;
    public final int turns;
    public final List<RefDriver> reference;
    /** Couleurs du drapeau (bandes). */
    public final String[] flag;
    public final boolean verticalFlag;

    private Track track;
    private SceneData scene;

    private Circuit(String id, String label, String gp, String circuitName, String city, double lengthKm, int turns,
                    String session, String[] flag, boolean verticalFlag, List<RefDriver> reference) {
        this.id = id; this.label = label; this.gp = gp; this.circuitName = circuitName; this.city = city;
        this.lengthKm = lengthKm; this.turns = turns; this.session = session; this.flag = flag;
        this.verticalFlag = verticalFlag; this.reference = reference;
    }

    private static int t(int m, int s, int ms) { return m * 60000 + s * 1000 + ms; }

    private static final String MCL = "#ff8000", FER = "#e8002d", RBR = "#3671c6", RB = "#6692ff", AMR = "#229971",
            HAA = "#b6babd", WIL = "#64c4ff", MER = "#27f4d2", SAU = "#52e252", ALP = "#ff87bc";

    public static final List<Circuit> ALL = List.of(
            new Circuit("oval", "OVALE", "Ovale d'essai", "Ovale TrackFX", "Circuit d'entraînement", 1.74, 2,
                    "OVALE · TEMPS CIBLES", new String[]{"#e10600", "#ffffff", "#15151e"}, false, List.of(
                    new RefDriver("PRO", "TrackFX", "#e10600", t(0, 22, 900)),
                    new RefDriver("EXP", "TrackFX", "#ff8000", t(0, 23, 600)),
                    new RefDriver("INT", "TrackFX", "#3671c6", t(0, 24, 800)),
                    new RefDriver("DEB", "TrackFX", "#52e252", t(0, 27, 0)))),
            new Circuit("monaco", "MONACO", "Grand Prix de Monaco", "Circuit de Monaco", "Monte-Carlo", 3.337, 19,
                    "MONACO 2025 · Q3", new String[]{"#ce1126", "#ffffff"}, false, List.of(
                    new RefDriver("NOR", "McLaren", MCL, t(1, 9, 954)),
                    new RefDriver("LEC", "Ferrari", FER, t(1, 10, 63)),
                    new RefDriver("PIA", "McLaren", MCL, t(1, 10, 129)),
                    new RefDriver("HAM", "Ferrari", FER, t(1, 10, 382)),
                    new RefDriver("VER", "Red Bull", RBR, t(1, 10, 669)),
                    new RefDriver("HAD", "Racing Bulls", RB, t(1, 10, 923)),
                    new RefDriver("ALO", "Aston Martin", AMR, t(1, 10, 924)),
                    new RefDriver("OCO", "Haas", HAA, t(1, 10, 942)),
                    new RefDriver("LAW", "Racing Bulls", RB, t(1, 11, 129)),
                    new RefDriver("ALB", "Williams", WIL, t(1, 11, 213)))),
            new Circuit("austria", "AUTRICHE", "Grand Prix d'Autriche", "Red Bull Ring", "Spielberg", 4.318, 10,
                    "AUTRICHE 2025 · Q3", new String[]{"#ed2939", "#ffffff", "#ed2939"}, false, List.of(
                    new RefDriver("NOR", "McLaren", MCL, t(1, 3, 971)),
                    new RefDriver("LEC", "Ferrari", FER, t(1, 4, 492)),
                    new RefDriver("PIA", "McLaren", MCL, t(1, 4, 554)),
                    new RefDriver("HAM", "Ferrari", FER, t(1, 4, 582)),
                    new RefDriver("RUS", "Mercedes", MER, t(1, 4, 763)),
                    new RefDriver("LAW", "Racing Bulls", RB, t(1, 4, 926)),
                    new RefDriver("VER", "Red Bull", RBR, t(1, 4, 926)),
                    new RefDriver("BOR", "Sauber", SAU, t(1, 5, 132)),
                    new RefDriver("ANT", "Mercedes", MER, t(1, 5, 276)),
                    new RefDriver("GAS", "Alpine", ALP, t(1, 5, 649)))),
            new Circuit("lasvegas", "LAS VEGAS", "Grand Prix de Las Vegas", "Las Vegas Strip Circuit", "Las Vegas", 6.201, 17,
                    "LAS VEGAS 2024 · Q3", new String[]{"#b22234", "#ffffff", "#3c3b6e"}, false, List.of(
                    new RefDriver("RUS", "Mercedes", MER, t(1, 32, 312)),
                    new RefDriver("SAI", "Ferrari", FER, t(1, 32, 410)),
                    new RefDriver("GAS", "Alpine", ALP, t(1, 32, 664)),
                    new RefDriver("LEC", "Ferrari", FER, t(1, 32, 783)),
                    new RefDriver("VER", "Red Bull", RBR, t(1, 32, 797)),
                    new RefDriver("NOR", "McLaren", MCL, t(1, 33, 8)),
                    new RefDriver("TSU", "Racing Bulls", RB, t(1, 33, 29)),
                    new RefDriver("PIA", "McLaren", MCL, t(1, 33, 33)),
                    new RefDriver("HUL", "Haas", HAA, t(1, 33, 62)),
                    new RefDriver("HAM", "Mercedes", MER, t(1, 48, 106)))),
            new Circuit("yasmarina", "ABOU DABI", "Grand Prix d'Abou Dabi", "Yas Marina", "Yas Island", 5.281, 16,
                    "ABOU DABI 2025 · Q3", new String[]{"#00732f", "#ffffff", "#000000"}, false, List.of(
                    new RefDriver("VER", "Red Bull", RBR, t(1, 22, 207)),
                    new RefDriver("NOR", "McLaren", MCL, t(1, 22, 408)),
                    new RefDriver("PIA", "McLaren", MCL, t(1, 22, 437)),
                    new RefDriver("RUS", "Mercedes", MER, t(1, 22, 645)),
                    new RefDriver("LEC", "Ferrari", FER, t(1, 22, 730)),
                    new RefDriver("ALO", "Aston Martin", AMR, t(1, 22, 902)),
                    new RefDriver("BOR", "Sauber", SAU, t(1, 22, 904)),
                    new RefDriver("OCO", "Haas", HAA, t(1, 22, 913)),
                    new RefDriver("HAD", "Racing Bulls", RB, t(1, 23, 72))))
    );

    public static Circuit byId(String id) {
        for (Circuit c : ALL) if (c.id.equals(id)) return c;
        return ALL.get(0);
    }

    /** Circuit de simulation (chargé une fois). */
    public synchronized Track track() {
        if (track == null) {
            TrackFile f = id.equals("oval") ? OvalTrack.track() : TrackFile.fromJson(Json.obj(Json.parse(resource(id + ".track.json"))));
            track = new Track(f);
        }
        return track;
    }

    /** Décor (chargé une fois). */
    public synchronized SceneData scene() {
        if (scene == null) {
            scene = id.equals("oval") ? OvalTrack.scene() : SceneData.fromJson(Json.obj(Json.parse(resource(id + ".scene.json"))));
        }
        return scene;
    }

    public boolean isLoaded() { return track != null && scene != null; }

    /** Pole / meilleur temps de référence. */
    public int poleTime() { return reference.isEmpty() ? -1 : reference.get(0).time(); }

    private static String resource(String name) {
        try (InputStream in = Circuit.class.getResourceAsStream("/trackfx/tracks/" + name)) {
            if (in == null) throw new IllegalStateException("ressource introuvable : " + name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
