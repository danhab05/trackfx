package trackfx.game;

import java.util.ArrayList;
import java.util.List;

import javafx.animation.AnimationTimer;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.SceneAntialiasing;
import javafx.scene.SubScene;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import trackfx.TrackFxApp;
import trackfx.audio.EngineSound;
import trackfx.data.Circuit;
import trackfx.data.Records;
import trackfx.data.Settings;
import trackfx.render.CameraRig;
import trackfx.render.CarModel;
import trackfx.render.WorldView;
import trackfx.sim.Car;
import trackfx.sim.Gearbox;
import trackfx.sim.Race;
import trackfx.sim.Replay;
import trackfx.sim.Track;
import trackfx.timing.LapTrace;
import trackfx.timing.Timing;

/**
 * Écran de jeu : boucle de simulation à 1000 Hz, voiture du joueur, fantôme du meilleur tour, chronométrage
 * (secteurs, points de passage, écart en direct), HUD, pause, résultats et mode replay.
 */
public final class GameView {
    public enum State { DRIVING, PAUSED, FINISHED, REPLAY }

    final TrackFxApp app;
    final Circuit circuit;
    final Track track;
    final WorldView world;
    final Settings settings;
    final Records records;
    final Race.StartMode startMode;
    public final StackPane root = new StackPane();
    private final SubScene sub;
    private final Canvas hud = new Canvas();
    private final Hud hudPainter;
    public final CameraRig rig = new CameraRig();
    private final CarModel carModel, ghostModel;
    private final Input input = new Input();
    private final EngineSound sound;
    private final AnimationTimer timer;

    State state = State.DRIVING;
    Race race;
    private Replay.Recorder recorder;
    LapTrace trace;

    // Fantôme et référence (meilleur tour enregistré).
    Records.Entry best;
    LapTrace refTrace;
    Race ghostRace;
    private Replay.Player ghostPlayer;
    /** Touches du meilleur tour, et instantané de sa course sur la ligne au début du tour (tour lancé). */
    private List<Replay.Event> ghostEvents;
    private Race ghostStart;
    /** Le fantôme roule à race.tick + ghostOffset : recalé sur la ligne à chaque début de tour. */
    private int ghostOffset;
    /** Instantané de la course au début du tour en cours (devient le départ du fantôme si le tour est un record). */
    private Race curLapStart;

    // Replay.
    Race replayRace;
    private Replay.Player replayPlayer;
    /** Point de départ du replay (rejoué depuis ici à chaque boucle). */
    private Race replayStart;
    Records.Entry replayEntry;
    String replayTitle = "";
    double replaySpeed = 1;
    boolean replayPaused;
    private double replayEndTimer;

    // Dernier tour bouclé.
    private List<Replay.Event> lastLapEvents;
    private int lastLapSkip;
    private int[] lastLapSplits = new int[0];
    int lastLapTime = -1;
    /** Écart du dernier tour bouclé avec le meilleur tour d'avant (NaN s'il n'y en avait pas). */
    double finishDelta = Double.NaN;
    boolean lastLapInvalid;
    double lastLapShow;

    // Chronométrage affiché.
    final int[] sectors = {-1, -1, -1};
    final Timing.Color[] sectorColors = new Timing.Color[3];
    final Integer[] sessionSectors = new Integer[3];
    Integer sessionBest;
    String popupTitle, popupTime, popupDelta;
    Color popupColor = Color.WHITE;
    double popupUntil;
    String message = "";
    Color messageColor = Color.WHITE;
    double messageUntil;
    double clock;
    boolean hudVisible = true;
    int lastRank;

    // Trajectoire suivie (minimap).
    float[] trailX = new float[20000], trailZ = new float[20000];
    int trailN;
    private int trailTick;

    private double acc;
    private long lastNanos;
    private int fpsFrames;
    private double fpsStart, fps;
    /** Pilote automatique (démo et tests) : remplace le clavier quand il est actif. */
    private trackfx.sim.Autopilot autopilot;

    public void setAutopilot(boolean on) {
        autopilot = on ? new trackfx.sim.Autopilot(track) : null;
    }
    private final Pane overlay = new Pane();
    private VBox pauseMenu, resultPanel;
    private final Runnable onExit;

    public GameView(TrackFxApp app, Circuit circuit, Race.StartMode mode, WorldView world, EngineSound sound, Runnable onExit) {
        this.app = app;
        this.circuit = circuit;
        this.track = circuit.track();
        this.world = world;
        rig.ground = world::groundAt; // caméras TV hors des collines et des immeubles, avec la voiture en vue
        rig.walls = world::wallBetween;
        rig.stands = (i, side) -> world.standAt(track, i, side);
        rig.prepareTv(track);
        this.sound = sound;
        this.onExit = onExit;
        this.settings = app.settings();
        this.records = app.records();
        this.startMode = mode;

        carModel = new CarModel(Color.web(settings.carColor), false);
        ghostModel = new CarModel(Color.web("#3aa0ff"), true);
        world.cars.getChildren().setAll(carModel.node, ghostModel.node);
        world.lineGroup.setVisible(settings.racingLine);

        sub = new SubScene(world.root, 1280, 720, true, settings.antialiasing ? SceneAntialiasing.BALANCED : SceneAntialiasing.DISABLED);
        // Le remplissage dégradé d'une SubScene 3D est mal rendu par JavaFX : le ciel est un fond 2D derrière une
        // SubScene transparente.
        sub.setFill(Color.TRANSPARENT);
        javafx.scene.layout.Region skyBg = new javafx.scene.layout.Region();
        skyBg.setBackground(new javafx.scene.layout.Background(new javafx.scene.layout.BackgroundFill(world.sky, null, null)));
        sub.setCamera(rig.camera);
        sub.widthProperty().bind(root.widthProperty());
        sub.heightProperty().bind(root.heightProperty());
        hud.widthProperty().bind(root.widthProperty());
        hud.heightProperty().bind(root.heightProperty());
        hud.setMouseTransparent(true);
        overlay.setPickOnBounds(false);
        root.getChildren().addAll(skyBg, sub, hud, overlay);
        StackPane.setAlignment(sub, Pos.TOP_LEFT);
        rig.setBaseFov(settings.fov);
        try { rig.mode = CameraRig.Mode.valueOf(settings.camera); } catch (IllegalArgumentException e) { rig.mode = CameraRig.Mode.CHASE; }
        hudPainter = new Hud(this);

        loadBest();
        restart();

        timer = new AnimationTimer() {
            @Override public void handle(long now) { frame(now); }
        };
    }

    public void start() {
        lastNanos = 0;
        timer.start();
        if (sound != null) sound.start();
        root.requestFocus();
    }

    public void dispose() {
        timer.stop();
        if (sound != null) sound.stop();
        world.cars.getChildren().clear();
        sub.setRoot(new Group());
    }

    // ------------------------------------------------------------------ tours et fantôme

    /** Charge le meilleur tour du classement : fantôme + trace de référence (en le re-simulant). */
    private void loadBest() {
        best = null;
        refTrace = null;
        ghostEvents = null;
        ghostStart = null;
        Records.Entry e = records.table(circuit.id, startMode).best();
        if (e == null || e.replay == null) return;
        try {
            List<Replay.Event> ev = Replay.decode(e.replay);
            Race r = new Race(track, startMode, e.lap);
            Replay.Player p = new Replay.Player(ev);
            LapTrace t = new LapTrace(track.n);
            Race start = null;
            int guard = 0;
            while (r.phase != Race.Phase.FINISHED && guard++ < 1_000_000 * (e.lap + 1)) {
                if (!r.step(p.inputAt(r.tick)) && r.phase != Race.Phase.FINISHED) break;
                if (r.phase == Race.Phase.RUNNING && r.lap == e.lap) {
                    if (start == null) start = r.copy();
                    t.record(r.car.pos.seg, r.elapsed());
                }
            }
            if (r.phase != Race.Phase.FINISHED || r.finishTime != e.time) {
                System.err.println("Record " + circuit.id + " non reproductible (circuit modifié ?) : fantôme ignoré");
                return;
            }
            t.finish(r.finishTime);
            best = e;
            refTrace = t;
            ghostEvents = ev;
            ghostStart = start;
        } catch (IllegalArgumentException ex) {
            System.err.println("Replay illisible : " + ex.getMessage());
        }
    }

    private void restart() {
        race = new Race(track, startMode);
        // Tour lancé : la ligne franchie, le tour suivant part aussitôt (on enchaîne les tours sans s'arrêter).
        race.chain = startMode == Race.StartMode.FLYING;
        curLapStart = null;
        race.listener = new Race.Listener() {
            @Override public void onLapStart() { lapStarted(); }
            @Override public void onCheckpoint(int index, int time) { checkpoint(index, time); }
            @Override public void onInvalid(int code) { invalid(code); }
            @Override public void onFinish(int time) { finishLap(time); }
        };
        recorder = new Replay.Recorder();
        trace = new LapTrace(track.n);
        for (int k = 0; k < 3; k++) { sectors[k] = -1; sectorColors[k] = null; }
        popupUntil = 0;
        trailN = 0;
        trailTick = 0;
        lastLapShow = 0;
        ghostOffset = 0;
        // Un record enchaîné ne se montre qu'une fois recalé sur la ligne (son élan est celui d'un autre tour).
        if (best != null && ghostEvents != null && best.lap == 0) {
            ghostRace = new Race(track, startMode);
            ghostPlayer = new Replay.Player(ghostEvents);
        } else {
            ghostRace = null;
        }
        rig.reset();
        state = State.DRIVING;
        hidePanels();
        input.clear();
        message = startMode == Race.StartMode.FLYING ? "Appuie sur ↑ ou Z : élan puis tour lancé" : "Appuie sur ↑ ou Z pour lancer ton tour";
        messageColor = Color.WHITE;
        messageUntil = Double.POSITIVE_INFINITY;
    }

    /** Début d'un tour lancé (sur la ligne) : le fantôme y est recalé, l'affichage du tour précédent remis à zéro. */
    private void lapStarted() {
        if (race.lap == 0) flash("TOUR LANCÉ", Color.WHITE, 1.5);
        else {
            for (int k = 0; k < 3; k++) { sectors[k] = -1; sectorColors[k] = null; }
            trailN = 0;
        }
        curLapStart = race.copy();
        curLapStart.chain = false;
        if (ghostStart != null) {
            ghostRace = ghostStart.copy();
            ghostRace.chain = false;
            ghostPlayer = new Replay.Player(ghostEvents);
            ghostOffset = ghostRace.tick - race.tick;
        }
    }

    private void checkpoint(int index, int time) {
        int[] se = track.data.sectorEnds;
        String title = "INTERMÉDIAIRE " + (index + 1);
        if (index == se[0]) { setSector(0, time); title = "SECTEUR 1"; }
        else if (index == se[1]) { setSector(1, time - race.splits.get(se[0])); title = "SECTEUR 2"; }
        popupTitle = title;
        popupTime = Timing.format(time);
        if (best != null && index < best.splits.length) {
            int d = time - best.splits[index];
            popupDelta = Timing.formatDelta(d);
            popupColor = race.invalid ? Color.GRAY : d <= 0 ? Color.web("#2fb35f") : Color.web("#ff4b4b");
        } else {
            popupDelta = "";
            popupColor = Color.WHITE;
        }
        popupUntil = clock + 2.6;
    }

    private void setSector(int k, int t) {
        sectors[k] = t;
        Records.Table tb = records.table(circuit.id, startMode);
        sectorColors[k] = Timing.color(t, tb.bestSector(k), sessionSectors[k], race.invalid);
        if (!race.invalid && (sessionSectors[k] == null || t < sessionSectors[k])) sessionSectors[k] = t;
    }

    private void invalid(int code) {
        String why;
        if (code == Race.INVALID_TRACK_LIMITS) why = "LIMITES DE PISTE";
        else if (code >= 0 && track.escapes.get(code).pit) why = "ENTRÉE DES STANDS";
        else why = "CHICANE COUPÉE";
        flash("TOUR ANNULÉ · " + why, Color.web("#ff4b4b"), 4);
    }

    void flash(String text, Color color, double seconds) {
        message = text;
        messageColor = color;
        messageUntil = clock + seconds;
    }

    private void finishLap(int time) {
        trace.finish(time);
        lastLapEvents = new ArrayList<>(recorder.events);
        lastLapSkip = race.lap;
        lastLapSplits = race.splits.stream().mapToInt(Integer::intValue).toArray();
        lastLapTime = time;
        lastLapInvalid = race.invalid;
        lastLapShow = clock + 4;
        finishDelta = best != null ? time - best.time : Double.NaN;
        int[] se = track.data.sectorEnds;
        setSector(2, time - race.splits.get(se[1]));
        lastRank = -1;
        if (!race.invalid) {
            if (sessionBest == null || time < sessionBest) sessionBest = time;
            Records.Entry e = new Records.Entry();
            e.name = settings.pilotName;
            e.code = settings.pilotCode;
            e.time = time;
            e.splits = lastLapSplits;
            e.sectors = Timing.sectorTimes(race.splits, se, time);
            e.replay = Replay.encode(lastLapEvents);
            e.lap = lastLapSkip;
            Records.Entry previous = best;
            lastRank = records.submit(circuit.id, startMode, e);
            Records.Entry nb = records.table(circuit.id, startMode).best();
            if (nb != previous) {
                best = nb;
                if (nb == e) {
                    refTrace = trace;
                    ghostEvents = lastLapEvents;
                    ghostStart = curLapStart;
                } else {
                    loadBest();
                }
            }
            if (lastRank == 1) flash("NOUVEAU RECORD · " + Timing.format(time), Color.web("#b36bff"), 5);
            else flash("TOUR BOUCLÉ · " + Timing.format(time), Color.WHITE, 4);
        } else {
            flash("TOUR ANNULÉ · " + Timing.format(time), Color.web("#ff4b4b"), 4);
        }
        if (race.chain) {
            // On continue : bilan du tour en incrustation, le tour suivant est déjà lancé.
            popupTitle = "TOUR " + (lastLapSkip + 1) + (race.invalid ? " · ANNULÉ" : lastRank == 1 ? " · RECORD" : "");
            popupTime = Timing.format(time);
            popupDelta = Double.isNaN(finishDelta) ? "" : Timing.formatDelta((int) finishDelta);
            popupColor = race.invalid || Double.isNaN(finishDelta) ? Color.WHITE : finishDelta <= 0 ? Color.web("#2fb35f") : Color.web("#ff4b4b");
            popupUntil = clock + 4;
            trace = new LapTrace(track.n);
            return;
        }
        state = State.FINISHED;
        showResults(time, race.invalid, lastRank);
    }

    // ------------------------------------------------------------------ boucle

    private static final boolean PERF = System.getProperty("trackfx.perf") != null;
    private long perfCull, perfSim, perfUpd, perfHud, perfMaxGap, perfT0;

    private void frame(long now) {
        long pa = System.nanoTime();
        if (PERF && lastNanos != 0) perfMaxGap = Math.max(perfMaxGap, now - lastNanos);
        double dt = lastNanos == 0 ? 1 / 60.0 : Math.min(0.1, (now - lastNanos) / 1e9);
        lastNanos = now;
        clock += dt;
        fpsFrames++;
        if (clock - fpsStart >= 1) {
            fps = fpsFrames / (clock - fpsStart);
            fpsFrames = 0;
            fpsStart = clock;
            if (PERF) {
                System.out.printf("PERF fps=%.0f maxGap=%.1fms sim=%.1fms upd=%.1fms hud=%.1fms cull=%.1fms (par seconde)%n", fps, perfMaxGap / 1e6, perfSim / 1e6, perfUpd / 1e6, perfHud / 1e6, perfCull / 1e6);
                perfCull = 0;
                perfSim = perfUpd = perfHud = perfMaxGap = 0;
            }
        }
        Car shown;
        if (state == State.REPLAY) {
            stepReplay(dt);
            shown = replayRace.car;
        } else {
            if (state == State.DRIVING || state == State.FINISHED) stepDriving(dt);
            shown = race.car;
        }
        long pb = System.nanoTime();
        carModel.update(shown, track, state == State.PAUSED ? 0 : dt);
        boolean ghostOn = ghostModelVisible();
        ghostModel.setVisible(ghostOn);
        if (ghostOn) ghostModel.update(ghostRace.car, track, dt);
        rig.update(shown, track, dt);
        long pk = System.nanoTime();
        if (sub.getHeight() > 0) world.cull(rig.camera, sub.getWidth() / sub.getHeight());
        if (PERF) perfCull += System.nanoTime() - pk;
        if (sound != null) {
            boolean paused = state == State.PAUSED || (state == State.REPLAY && replayPaused);
            sound.set(Gearbox.rpm(shown.forwardSpeed), shown.throttle ? 1 : 0, shown.slip, settings.volume,
                    !settings.sound || paused, shown.speed < 0.5);
        }
        long pc = System.nanoTime();
        if (hudVisible) hudPainter.draw(hud.getGraphicsContext2D(), hud.getWidth(), hud.getHeight());
        else hud.getGraphicsContext2D().clearRect(0, 0, hud.getWidth(), hud.getHeight());
        if (PERF) {
            long pd = System.nanoTime();
            perfSim += pb - pa; perfUpd += pc - pb; perfHud += pd - pc;
        }
    }

    private void stepDriving(double dt) {
        acc += dt * 1000;
        int steps = (int) acc;
        acc -= steps;
        steps = Math.min(steps, 120);
        for (int s = 0; s < steps; s++) {
            int in = state != State.DRIVING ? 0 : autopilot != null ? autopilot.input(race.car) | Car.INPUT_UP * (race.phase == Race.Phase.READY ? 1 : 0) : driverInput();
            boolean used = race.step(in);
            if (used) {
                recorder.push(race.tick - 1, in);
                if (race.phase == Race.Phase.RUNNING) trace.record(race.car.pos.seg, race.elapsed());
                if (messageUntil == Double.POSITIVE_INFINITY) messageUntil = clock;
            }
            stepGhost();
            if (race.phase != Race.Phase.READY && ++trailTick % 25 == 0 && trailN < trailX.length) {
                trailX[trailN] = (float) race.car.x;
                trailZ[trailN] = (float) race.car.z;
                trailN++;
            }
        }
    }

    boolean ghostVisible() {
        return settings.ghost && ghostRace != null && state != State.REPLAY && race.phase != Race.Phase.READY;
    }

    /** Le fantôme 3D s'efface quand il se confond avec la voiture (même trajectoire au départ). */
    private boolean ghostModelVisible() {
        if (!ghostVisible()) return false;
        double dx = ghostRace.car.x - race.car.x, dz = ghostRace.car.z - race.car.z;
        return dx * dx + dz * dz > 4.5 * 4.5;
    }

    private void stepGhost() {
        if (ghostRace == null || race.tick == 0) return;
        int target = race.tick + ghostOffset;
        if (ghostRace.phase == Race.Phase.FINISHED) {
            if (ghostRace.tick < target) ghostRace.step(0);
            return;
        }
        while (ghostRace.tick < target && ghostRace.phase != Race.Phase.FINISHED) {
            if (!ghostRace.step(ghostPlayer.inputAt(ghostRace.tick)) && ghostRace.phase != Race.Phase.FINISHED) break;
        }
    }

    // ------------------------------------------------------------------ replay

    /** Revoit un tour (le dernier bouclé, sinon le record). */
    public void startReplay(Records.Entry entry, List<Replay.Event> events, String title) {
        if (events == null) return;
        replayEntry = entry;
        replayTitle = title;
        replayStart = replayStartFor(events, entry != null ? entry.lap : 0);
        replayRace = replayStart.copy();
        replayPlayer = new Replay.Player(events);
        replaySpeed = 1;
        replayPaused = false;
        replayEndTimer = 0;
        // Les replays se regardent en caméras TV, comme à la télé (C pour changer).
        if (state != State.REPLAY) cameraBeforeReplay = rig.mode;
        rig.mode = CameraRig.Mode.TV;
        state = State.REPLAY;
        hidePanels();
        rig.reset();
        message = "";
        messageUntil = 0;
    }

    /** Avant-goût d'un tour enchaîné : le replay commence quelques secondes avant la ligne. */
    private static final int REPLAY_LEAD = 3000;

    /** Course au point de départ du replay : le début, ou peu avant la ligne pour un tour enchaîné. */
    private Race replayStartFor(List<Replay.Event> events, int skip) {
        if (skip == 0) return new Race(track, startMode);
        Race r = new Race(track, startMode, skip);
        Replay.Player p = new Replay.Player(events);
        while (!(r.lap == skip && r.phase == Race.Phase.RUNNING) && r.phase != Race.Phase.FINISHED && r.tick < 50_000_000) advance(r, p);
        int from = Math.max(0, r.lapStart - REPLAY_LEAD);
        r = new Race(track, startMode, skip);
        p = new Replay.Player(events);
        while (r.tick < from) advance(r, p);
        return r;
    }

    private static void advance(Race r, Replay.Player p) {
        if (!r.step(p.inputAt(r.tick)) && r.phase != Race.Phase.FINISHED) r.step(Car.INPUT_UP);
    }

    private void startReplayDefault() {
        if (lastLapEvents != null && (state == State.FINISHED || race.chain)) {
            Records.Entry e = new Records.Entry();
            e.time = lastLapTime;
            e.name = settings.pilotName;
            e.code = settings.pilotCode;
            e.splits = lastLapSplits;
            e.lap = lastLapSkip;
            java.util.List<Integer> sp = java.util.Arrays.stream(lastLapSplits).boxed().toList();
            e.sectors = lastLapInvalid ? new int[0] : Timing.sectorTimes(sp, track.data.sectorEnds, lastLapTime);
            startReplay(e, lastLapEvents, lastLapInvalid ? "DERNIER TOUR (ANNULÉ)" : "DERNIER TOUR");
        } else if (best != null) {
            startReplay(best, Replay.decode(best.replay), "RECORD · " + best.name);
        } else {
            flash("Aucun tour à revoir pour l'instant", Color.web("#f2c14e"), 2.5);
        }
    }

    private void stepReplay(double dt) {
        if (replayPaused) return;
        acc += dt * 1000 * replaySpeed;
        int steps = (int) acc;
        acc -= steps;
        steps = Math.min(steps, 500);
        for (int s = 0; s < steps; s++) {
            if (replayRace.phase == Race.Phase.FINISHED) {
                replayRace.step(0);
                continue;
            }
            if (!replayRace.step(replayPlayer.inputAt(replayRace.tick)) && replayRace.phase != Race.Phase.FINISHED) {
                replayRace.step(Car.INPUT_UP);
            }
        }
        if (replayRace.phase == Race.Phase.FINISHED) {
            replayEndTimer += dt;
            if (replayEndTimer > 3.5) {
                // On reboucle le replay.
                replayRace = replayStart.copy();
                replayPlayer = new Replay.Player(currentReplayEvents());
                replayEndTimer = 0;
                rig.reset();
            }
        }
    }

    private List<Replay.Event> currentReplayEvents() {
        if (replayEntry != null && replayEntry.replay != null) return Replay.decode(replayEntry.replay);
        return lastLapEvents;
    }

    private CameraRig.Mode cameraBeforeReplay;

    private void exitReplay() {
        if (cameraBeforeReplay != null) rig.mode = cameraBeforeReplay;
        if (onExitReplay != null) { Runnable r = onExitReplay; onExitReplay = null; r.run(); return; }
        restart();
    }

    /** Action quand on quitte un replay lancé depuis le menu (retour au menu). */
    public Runnable onExitReplay;

    // ------------------------------------------------------------------ clavier

    public void keyPressed(KeyEvent e) {
        KeyCode k = e.getCode();
        if (state == State.REPLAY) {
            switch (k) {
                case ESCAPE, BACK_SPACE -> exitReplay();
                case SPACE -> replayPaused = !replayPaused;
                case RIGHT, D -> replaySpeed = Math.min(8, replaySpeed * 2);
                case LEFT, Q, A -> replaySpeed = Math.max(0.125, replaySpeed / 2);
                case C -> cycleCamera();
                case R -> { replayRace = replayStart.copy(); replayPlayer = new Replay.Player(currentReplayEvents()); rig.reset(); }
                case H -> hudVisible = !hudVisible;
                case M -> toggleSound();
                default -> { }
            }
            e.consume();
            return;
        }
        if (state == State.PAUSED) {
            if (k == KeyCode.ESCAPE || k == KeyCode.P) resume();
            return;
        }
        switch (k) {
            case ESCAPE, P -> pause();
            case R -> restart();
            case C -> cycleCamera();
            case G -> { settings.ghost = !settings.ghost; settings.save(); flash(settings.ghost ? "Fantôme affiché" : "Fantôme masqué", Color.WHITE, 1.5); }
            case L -> { settings.racingLine = !settings.racingLine; settings.save(); world.lineGroup.setVisible(settings.racingLine); flash(settings.racingLine ? "Trajectoire idéale affichée" : "Trajectoire idéale masquée", Color.WHITE, 1.5); }
            case V -> startReplayDefault();
            case M -> toggleSound();
            case H -> hudVisible = !hudVisible;
            case N -> { settings.minimap = !settings.minimap; settings.save(); }
            default -> {
                if (state == State.FINISHED && (k == KeyCode.ENTER || k == KeyCode.SPACE)) { restart(); e.consume(); return; }
                input.press(k);
            }
        }
        e.consume();
    }

    public void keyReleased(KeyEvent e) {
        input.release(e.getCode());
        e.consume();
    }

    /** Vue de contrôle (mode script) : caméra figée en (x, z) à dy au-dessus de la piste la plus proche, visant (tx, tz). */
    public void debugLook(double x, double dy, double z, double tx, double tdy, double tz) {
        rig.frozen = true;
        rig.lookAt(x, trackY(x, z) + dy, z, tx, trackY(tx, tz) + tdy, tz);
    }

    private double trackY(double x, double z) {
        double best = Double.POSITIVE_INFINITY, y = 0;
        for (int i = 0; i < track.n; i++) {
            double d = (track.px[i] - x) * (track.px[i] - x) + (track.pz[i] - z) * (track.pz[i] - z);
            if (d < best) { best = d; y = track.py[i]; }
        }
        return y;
    }

    // ------------------------------------------------------------------ manette

    private int padInput;

    /** Commande manette du moment (voir {@link Gamepad#driveInput()}). */
    public void setPadInput(int in) { padInput = in; }

    /** Clavier et manette : les flèches du clavier priment, sinon la manette (volant et pédales dosés). */
    private int driverInput() {
        int kb = input.bits();
        if ((kb & (Car.INPUT_UP | Car.INPUT_DOWN | Car.INPUT_LEFT | Car.INPUT_RIGHT)) != 0) return kb;
        return kb | padInput;
    }

    /**
     * Boutons de la manette -> touches du jeu. En course : Start pause, View recommencer, Y caméra, X replay,
     * B fantôme. Pause et résultats : croix pour choisir, A valider, B ou Start revenir. Replay : A pause,
     * LB / RB vitesse, Y caméra, View depuis le début, B quitter.
     */
    public void padButtons(Gamepad p, javafx.scene.Scene scene) {
        switch (state) {
            case DRIVING -> {
                if (p.pressed(Gamepad.START)) Gamepad.fireKey(scene, KeyCode.ESCAPE);
                if (p.pressed(Gamepad.BACK)) Gamepad.fireKey(scene, KeyCode.R);
                if (p.pressed(Gamepad.Y)) Gamepad.fireKey(scene, KeyCode.C);
                if (p.pressed(Gamepad.X)) Gamepad.fireKey(scene, KeyCode.V);
                if (p.pressed(Gamepad.B)) Gamepad.fireKey(scene, KeyCode.G);
            }
            case PAUSED, FINISHED -> {
                Gamepad.navigate(p, scene);
                if (p.pressed(Gamepad.A)) Gamepad.activate(scene);
                if (p.pressed(Gamepad.B) || p.pressed(Gamepad.START)) Gamepad.fireKey(scene, KeyCode.ESCAPE);
                if (p.pressed(Gamepad.BACK)) Gamepad.fireKey(scene, KeyCode.R);
                if (p.pressed(Gamepad.X)) Gamepad.fireKey(scene, KeyCode.V);
            }
            case REPLAY -> {
                if (p.pressed(Gamepad.A)) Gamepad.fireKey(scene, KeyCode.SPACE);
                if (p.pressed(Gamepad.B) || p.pressed(Gamepad.START)) Gamepad.fireKey(scene, KeyCode.ESCAPE);
                if (p.pressed(Gamepad.LB) || p.pressed(Gamepad.DPAD_LEFT)) Gamepad.fireKey(scene, KeyCode.LEFT);
                if (p.pressed(Gamepad.RB) || p.pressed(Gamepad.DPAD_RIGHT)) Gamepad.fireKey(scene, KeyCode.RIGHT);
                if (p.pressed(Gamepad.Y)) Gamepad.fireKey(scene, KeyCode.C);
                if (p.pressed(Gamepad.BACK)) Gamepad.fireKey(scene, KeyCode.R);
            }
        }
    }

    public void focusLost() {
        input.clear();
        if (state == State.DRIVING && race.phase != Race.Phase.READY) pause();
    }

    private void cycleCamera() {
        rig.mode = rig.mode.next();
        rig.reset();
        settings.camera = rig.mode.name();
        settings.save();
        flash("Caméra : " + rig.mode.label, Color.WHITE, 1.2);
    }

    private void toggleSound() {
        settings.sound = !settings.sound;
        settings.save();
        flash(settings.sound ? "Son activé" : "Son coupé", Color.WHITE, 1.2);
    }

    // ------------------------------------------------------------------ pause et résultats

    private State beforePause;

    private void pause() {
        if (state == State.PAUSED) return;
        beforePause = state;
        state = State.PAUSED;
        input.clear();
        showPause();
    }

    private void resume() {
        state = beforePause == null ? State.DRIVING : beforePause;
        hidePanels();
        if (state == State.FINISHED && lastLapTime >= 0) showResults(lastLapTime, lastLapInvalid, lastRank);
        root.requestFocus();
    }

    private void hidePanels() {
        overlay.getChildren().clear();
        pauseMenu = null;
        resultPanel = null;
    }

    private VBox panel(String title, String subtitle) {
        VBox box = new VBox(10);
        box.getStyleClass().add("panel");
        box.setAlignment(Pos.CENTER_LEFT);
        Label t = new Label(title);
        t.getStyleClass().add("panel-title");
        box.getChildren().add(t);
        if (subtitle != null) {
            Label s = new Label(subtitle);
            s.getStyleClass().add("panel-sub");
            box.getChildren().add(s);
        }
        return box;
    }

    private Button action(String text, String key, Runnable r) {
        Button b = new Button(text);
        b.getStyleClass().add("menu-button");
        b.setMaxWidth(Double.MAX_VALUE);
        b.setOnAction(ev -> r.run());
        if (key != null) {
            Label k = new Label(key);
            k.getStyleClass().add("key");
            b.setGraphic(k);
            b.setContentDisplay(javafx.scene.control.ContentDisplay.RIGHT);
            b.setGraphicTextGap(14);
        }
        return b;
    }

    private void center(VBox box) {
        overlay.getChildren().setAll(box);
        box.layoutXProperty().bind(overlay.widthProperty().subtract(box.widthProperty()).divide(2));
        box.layoutYProperty().bind(overlay.heightProperty().subtract(box.heightProperty()).divide(2));
    }

    private void showPause() {
        VBox box = panel("PAUSE", circuit.gp.toUpperCase() + " · " + (startMode == Race.StartMode.FLYING ? "TOUR LANCÉ" : "DÉPART ARRÊTÉ"));
        box.setPrefWidth(420);
        Button resume = action("Reprendre", "Échap", this::resume);
        box.getChildren().addAll(
                resume,
                action("Recommencer le tour", "R", this::restart),
                action("Revoir le meilleur tour", "V", () -> { hidePanels(); if (best != null) startReplay(best, Replay.decode(best.replay), "RECORD · " + best.name); else { state = beforePause; flash("Pas encore de record sur ce circuit", Color.web("#f2c14e"), 2.5); } }),
                toggle("Fantôme", () -> settings.ghost, v -> settings.ghost = v),
                toggle("Trajectoire idéale", () -> settings.racingLine, v -> { settings.racingLine = v; world.lineGroup.setVisible(v); }),
                toggle("Mini-carte", () -> settings.minimap, v -> settings.minimap = v),
                toggle("Son", () -> settings.sound, v -> settings.sound = v),
                action("Caméra : " + rig.mode.label, "C", () -> { cycleCamera(); showPause(); }),
                action("Quitter vers le menu", null, onExit));
        center(box);
        pauseMenu = box;
        resume.requestFocus();
    }

    private Button toggle(String label, java.util.function.BooleanSupplier get, java.util.function.Consumer<Boolean> set) {
        Button b = action(label + " : " + (get.getAsBoolean() ? "oui" : "non"), null, null);
        b.setOnAction(ev -> {
            set.accept(!get.getAsBoolean());
            settings.save();
            b.setText(label + " : " + (get.getAsBoolean() ? "oui" : "non"));
        });
        return b;
    }

    private void showResults(int time, boolean invalid, int rank) {
        String title = invalid ? "TOUR ANNULÉ" : rank == 1 ? "NOUVEAU RECORD !" : "TOUR BOUCLÉ";
        VBox box = panel(title, circuit.circuitName.toUpperCase() + " · " + (startMode == Race.StartMode.FLYING ? "TOUR LANCÉ" : "DÉPART ARRÊTÉ"));
        box.setPrefWidth(460);
        if (rank == 1) box.getStyleClass().add("panel-record");
        Label big = new Label(Timing.formatLong(time));
        big.getStyleClass().add("result-time");
        box.getChildren().add(big);
        HBox secs = new HBox(10);
        for (int k = 0; k < 3; k++) {
            Label l = new Label("S" + (k + 1) + "  " + (sectors[k] >= 0 ? Timing.format(sectors[k]) : "--"));
            l.getStyleClass().addAll("sector", "sector-" + (sectorColors[k] == null ? "grey" : sectorColors[k].name().toLowerCase()));
            secs.getChildren().add(l);
        }
        box.getChildren().add(secs);
        String info;
        Records.Table tb = records.table(circuit.id, startMode);
        if (invalid) info = "Tour non retenu au classement.";
        else if (rank > 0) info = "Classement local : " + rank + (rank == 1 ? "er" : "e") + " sur " + tb.entries.size() + ".";
        else info = "Pas d'amélioration de ton meilleur temps.";
        int pole = circuit.poleTime();
        if (!invalid && pole > 0) info += "\nÉcart à la référence (" + circuit.reference.get(0).code() + ") : " + Timing.formatDelta(time - pole)
                + String.format(" (%+.2f %%)", (time - pole) * 100.0 / pole);
        Label l = new Label(info);
        l.getStyleClass().add("panel-text");
        box.getChildren().add(l);
        Button again = action("Recommencer", "Entrée", this::restart);
        box.getChildren().addAll(again, action("Revoir le tour", "V", this::startReplayDefault), action("Menu principal", null, onExit));
        // Laisse la voiture finir sa course une seconde avant d'afficher le panneau.
        javafx.animation.PauseTransition pt = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(1.2));
        pt.setOnFinished(ev -> {
            if (state == State.FINISHED) {
                center(box);
                resultPanel = box;
                root.requestFocus();
            }
        });
        pt.play();
    }

    public Node node() { return root; }

    public void setCamera(CameraRig.Mode m) {
        rig.mode = m;
        rig.reset();
    }

    /** Pour le script de test : le tour (ou le replay) est-il terminé ? */
    public boolean lapFinished() {
        return state == State.FINISHED || (race.chain && state == State.DRIVING && lastLapTime >= 0) || (state == State.REPLAY && replayRace.phase == Race.Phase.FINISHED);
    }

    public String debugState() {
        Race r = state == State.REPLAY ? replayRace : race;
        return String.format("etat=%s phase=%s chrono=%s v=%.0f km/h seg=%d/%d invalide=%s fps=%.0f", state, r.phase,
                Timing.format(r.phase == Race.Phase.FINISHED ? r.finishTime : r.elapsed()), r.car.speed * 3.6, r.car.pos.seg, track.n, r.invalid, fps);
    }
}
