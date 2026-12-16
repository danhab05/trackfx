package trackfx.data;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Réglages du joueur, sauvegardés dans ~/.trackfx/settings.properties. */
public final class Settings {
    public static final Path DIR = Path.of(System.getProperty("user.home"), ".trackfx");
    private static final Path FILE = DIR.resolve("settings.properties");

    public String pilotName = "PILOTE";
    public String pilotCode = "PIL";
    public boolean ghost = true;
    public boolean racingLine = false;
    public boolean minimap = true;
    public boolean sound = true;
    public double volume = 0.7;
    public String camera = "CHASE";
    public String startMode = "FLYING";
    public String carColor = "#1b2b57"; // bleu nuit mat de la RB22
    public double fov = 62;
    /** Anticrénelage 3D : plus joli mais coûteux sur les puces graphiques intégrées (saccades). */
    public boolean antialiasing = false;
    public String lastCircuit = "monaco";

    public static final String[][] CAR_COLORS = {
            {"Bleu RB22", "#1b2b57"}, {"Rouge", "#e10600"}, {"Papaye", "#ff8000"}, {"Bleu nuit", "#1e41ff"}, {"Turquoise", "#27f4d2"},
            {"Vert", "#229971"}, {"Rose", "#ff87bc"}, {"Blanc", "#f2f2f2"}, {"Noir", "#202024"},
    };

    public static Settings load() {
        Settings s = new Settings();
        if (!Files.exists(FILE)) return s;
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
            p.load(r);
        } catch (IOException e) {
            return s;
        }
        s.pilotName = p.getProperty("pilotName", s.pilotName);
        s.pilotCode = p.getProperty("pilotCode", s.pilotCode);
        s.ghost = Boolean.parseBoolean(p.getProperty("ghost", "" + s.ghost));
        s.racingLine = Boolean.parseBoolean(p.getProperty("racingLine", "" + s.racingLine));
        s.minimap = Boolean.parseBoolean(p.getProperty("minimap", "" + s.minimap));
        s.sound = Boolean.parseBoolean(p.getProperty("sound", "" + s.sound));
        s.volume = parse(p.getProperty("volume"), s.volume);
        s.camera = p.getProperty("camera", s.camera);
        s.startMode = p.getProperty("startMode", s.startMode);
        s.carColor = p.getProperty("carColor", s.carColor);
        s.fov = parse(p.getProperty("fov"), s.fov);
        s.antialiasing = Boolean.parseBoolean(p.getProperty("antialiasing", "" + s.antialiasing));
        s.lastCircuit = p.getProperty("lastCircuit", s.lastCircuit);
        return s;
    }

    public void save() {
        Properties p = new Properties();
        p.setProperty("pilotName", pilotName);
        p.setProperty("pilotCode", pilotCode);
        p.setProperty("ghost", "" + ghost);
        p.setProperty("racingLine", "" + racingLine);
        p.setProperty("minimap", "" + minimap);
        p.setProperty("sound", "" + sound);
        p.setProperty("volume", "" + volume);
        p.setProperty("camera", camera);
        p.setProperty("startMode", startMode);
        p.setProperty("carColor", carColor);
        p.setProperty("fov", "" + fov);
        p.setProperty("antialiasing", "" + antialiasing);
        p.setProperty("lastCircuit", lastCircuit);
        try {
            Files.createDirectories(DIR);
            try (Writer w = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8)) {
                p.store(w, "TrackFX");
            }
        } catch (IOException e) {
            System.err.println("Réglages non sauvegardés : " + e.getMessage());
        }
    }

    /** Code pilote à trois lettres tiré du nom. */
    public static String codeOf(String name) {
        String letters = name.toUpperCase().replaceAll("[^A-Z]", "");
        if (letters.isEmpty()) return "PIL";
        return (letters + "XXX").substring(0, 3);
    }

    private static double parse(String v, double def) {
        try { return v == null ? def : Double.parseDouble(v); } catch (NumberFormatException e) { return def; }
    }
}
