package trackfx.data;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import trackfx.sim.Race;
import trackfx.util.Json;

/**
 * Meilleurs temps et classement local, par circuit et par type de départ, dans ~/.trackfx/records.json.
 * Chaque entrée garde le replay du tour (ses touches) : le meilleur sert de fantôme et se revoit en replay.
 */
public final class Records {
    public static final int TOP = 10;
    private static final Path FILE = Settings.DIR.resolve("records.json");

    public static final class Entry {
        public String name, code, date, replay;
        public int time;
        /** Chrono à chaque point de passage. */
        public int[] splits;
        public int[] sectors;
        /**
         * Tour enchaîné : nombre de tours bouclés avant lui dans la même séance. Le replay contient alors toute la
         * séance depuis le départ (voir Race#skip).
         */
        public int lap;

        Map<String, Object> toJson() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", name);
            m.put("code", code);
            m.put("time", time);
            m.put("date", date);
            m.put("splits", splits);
            m.put("sectors", sectors);
            if (lap > 0) m.put("lap", lap);
            m.put("replay", replay);
            return m;
        }

        static Entry fromJson(Object o) {
            Map<String, Object> m = Json.obj(o);
            Entry e = new Entry();
            e.name = Json.str(m, "name", "?");
            e.code = Json.str(m, "code", "???");
            e.time = (int) Json.num(m, "time", 0);
            e.date = Json.str(m, "date", "");
            e.splits = m.get("splits") != null ? Json.ints(m.get("splits")) : new int[0];
            e.sectors = m.get("sectors") != null ? Json.ints(m.get("sectors")) : new int[0];
            e.replay = Json.str(m, "replay", null);
            e.lap = (int) Json.num(m, "lap", 0);
            return e;
        }
    }

    /** Une table : classement (trié) et meilleurs secteurs jamais réalisés. */
    public static final class Table {
        public final List<Entry> entries = new ArrayList<>();
        public int[] bestSectors = new int[0];
        /** Nombre de tours valides bouclés. */
        public int laps;

        public Entry best() { return entries.isEmpty() ? null : entries.get(0); }

        public Integer bestSector(int k) { return k < bestSectors.length && bestSectors[k] > 0 ? bestSectors[k] : null; }
    }

    private final Map<String, Table> tables = new LinkedHashMap<>();

    private static String key(String circuit, Race.StartMode mode) { return circuit + "/" + mode.name().toLowerCase(); }

    public Table table(String circuit, Race.StartMode mode) {
        return tables.computeIfAbsent(key(circuit, mode), k -> new Table());
    }

    /**
     * Ajoute un tour valide. Renvoie son rang (1 = nouveau record) ou -1 s'il ne rentre pas dans le top.
     * Un même pilote n'a qu'une ligne dans le classement (son meilleur tour).
     */
    public int submit(String circuit, Race.StartMode mode, Entry e) {
        Table t = table(circuit, mode);
        t.laps++;
        if (e.sectors != null && e.sectors.length == 3) {
            if (t.bestSectors.length != 3) t.bestSectors = new int[]{0, 0, 0};
            for (int k = 0; k < 3; k++) if (t.bestSectors[k] <= 0 || e.sectors[k] < t.bestSectors[k]) t.bestSectors[k] = e.sectors[k];
        }
        e.date = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"));
        for (int k = 0; k < t.entries.size(); k++) {
            Entry o = t.entries.get(k);
            if (o.name.equalsIgnoreCase(e.name)) {
                if (o.time <= e.time) { save(); return -1; }
                t.entries.remove(k);
                break;
            }
        }
        int rank = 0;
        while (rank < t.entries.size() && t.entries.get(rank).time <= e.time) rank++;
        if (rank >= TOP) { save(); return -1; }
        t.entries.add(rank, e);
        while (t.entries.size() > TOP) t.entries.remove(t.entries.size() - 1);
        save();
        return rank + 1;
    }

    public static Records load() {
        Records r = new Records();
        try {
            if (!Files.exists(FILE)) return r;
            Map<String, Object> m = Json.obj(Json.parse(Files.readString(FILE, StandardCharsets.UTF_8)));
            for (Map.Entry<String, Object> e : m.entrySet()) {
                Map<String, Object> tm = Json.obj(e.getValue());
                Table t = new Table();
                for (Object o : Json.list(tm.get("entries"))) t.entries.add(Entry.fromJson(o));
                if (tm.get("bestSectors") != null) t.bestSectors = Json.ints(tm.get("bestSectors"));
                t.laps = (int) Json.num(tm, "laps", 0);
                r.tables.put(e.getKey(), t);
            }
        } catch (Exception ex) {
            System.err.println("Records illisibles, on repart de zéro : " + ex.getMessage());
        }
        return r;
    }

    public void save() {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Table> e : tables.entrySet()) {
            Map<String, Object> tm = new LinkedHashMap<>();
            List<Object> list = new ArrayList<>();
            for (Entry x : e.getValue().entries) list.add(x.toJson());
            tm.put("entries", list);
            tm.put("bestSectors", e.getValue().bestSectors);
            tm.put("laps", e.getValue().laps);
            out.put(e.getKey(), tm);
        }
        try {
            Files.createDirectories(Settings.DIR);
            Files.writeString(FILE, Json.write(out), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            System.err.println("Records non sauvegardés : " + ex.getMessage());
        }
    }
}
