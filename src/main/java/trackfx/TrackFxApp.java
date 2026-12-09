package trackfx;

import javafx.animation.AnimationTimer;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.scene.Scene;
import javafx.scene.control.ProgressBar;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import trackfx.audio.EngineSound;
import trackfx.data.Circuit;
import trackfx.data.Records;
import trackfx.data.SceneData;
import trackfx.data.Settings;
import trackfx.game.Gamepad;
import trackfx.game.GameView;
import trackfx.render.Textures;
import trackfx.render.WorldView;
import trackfx.sim.RacingLine;
import trackfx.sim.Race;
import trackfx.sim.Replay;
import trackfx.sim.Track;
import trackfx.ui.MenuView;

/** Application JavaFX : réglages, records, son, et bascule entre les menus et l'écran de jeu. */
public final class TrackFxApp extends Application {
    private Stage stage;
    private final StackPane rootPane = new StackPane();
    private Settings settings;
    private Records records;
    private EngineSound sound;
    private MenuView menu;
    private GameView game;
    /** Dernier monde 3D construit (le recharger prend quelques secondes). */
    private String cachedId;
    private WorldView cachedWorld;
    private boolean loading;

    public Settings settings() { return settings; }

    public Records records() { return records; }

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        Textures.init();
        settings = Settings.load();
        records = Records.load();
        sound = EngineSound.create();
        Scene scene = new Scene(rootPane, 1440, 860, Color.web("#0b0b14"));
        scene.getStylesheets().add(TrackFxApp.class.getResource("/trackfx/style.css").toExternalForm());
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.F11) {
                stage.setFullScreen(!stage.isFullScreen());
                e.consume();
                return;
            }
            if (game != null) game.keyPressed(e);
            else if (menu != null && !loading) menu.keyPressed(e);
        });
        scene.addEventFilter(KeyEvent.KEY_RELEASED, e -> {
            if (game != null) game.keyReleased(e);
        });
        stage.focusedProperty().addListener((o, was, now) -> {
            if (!now && game != null && System.getProperty("trackfx.script") == null) game.focusLost();
        });
        stage.setTitle("TrackFX — contre-la-montre");
        stage.setFullScreenExitHint("");
        stage.setMinWidth(1024);
        stage.setMinHeight(640);
        stage.setScene(scene);
        menu = new MenuView(this);
        showMenu(MenuView.Screen.HOME);
        stage.show();
        startGamepad(scene);
        String script = System.getProperty("trackfx.script");
        if (script != null) runScript(script.split(","), 0);
    }

    // ------------------------------------------------------------------ script de test (captures automatiques)

    /**
     * Petit script de test, ex. -Dtrackfx.script=circuits,wait:1,shot:menu,play:monaco,load,auto,wait:8,shot:jeu,quit
     * (les captures vont dans -Dtrackfx.shots, par défaut ./shots).
     */
    private void runScript(String[] cmds, int i) {
        if (i >= cmds.length) return;
        String c = cmds[i].trim();
        String arg = c.contains(":") ? c.substring(c.indexOf(':') + 1) : "";
        String op = c.contains(":") ? c.substring(0, c.indexOf(':')) : c;
        double delay = 0.05;
        switch (op) {
            case "home" -> showMenu(MenuView.Screen.HOME);
            case "circuits" -> showMenu(MenuView.Screen.CIRCUITS);
            case "board" -> showMenu(MenuView.Screen.LEADERBOARD);
            case "options" -> showMenu(MenuView.Screen.OPTIONS);
            case "flying" -> settings.startMode = "FLYING";
            case "standing" -> settings.startMode = "STANDING";
            case "play" -> play(Circuit.byId(arg), "STANDING".equals(settings.startMode) ? Race.StartMode.STANDING : Race.StartMode.FLYING);
            case "load" -> {
                if (loading || game == null) { delay = 0.2; i--; }
            }
            case "replay" -> { // replay du record, comme le bouton REVOIR du classement
                Race.StartMode m = "STANDING".equals(settings.startMode) ? Race.StartMode.STANDING : Race.StartMode.FLYING;
                Records.Entry best = records.table(arg, m).best();
                if (best != null) replay(Circuit.byId(arg), m, best);
            }
            case "auto" -> { if (game != null) game.setAutopilot(true); }
            case "cam" -> { if (game != null) game.setCamera(trackfx.render.CameraRig.Mode.valueOf(arg)); }
            case "fov" -> { if (game != null) game.rig.setBaseFov(Double.parseDouble(arg)); }
            case "manual" -> { if (game != null) game.setAutopilot(false); }
            case "key" -> {
                if (game != null) {
                    KeyCode k = KeyCode.valueOf(arg);
                    game.keyPressed(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", k, false, false, false, false));
                    if (game != null) game.keyReleased(new KeyEvent(KeyEvent.KEY_RELEASED, "", "", k, false, false, false, false));
                }
            }
            // Manette simulée : padkey:DOWN envoie une touche comme la croix, pada valide comme le bouton A.
            // Vue de contrôle : lookat:x;dy;z;tx;tdy;tz (hauteurs relatives à la piste la plus proche), caméra figée.
            case "lookat" -> { if (game != null) { String[] v = arg.split(";"); double[] d = new double[6]; for (int q = 0; q < 6; q++) d[q] = Double.parseDouble(v[q]); game.debugLook(d[0], d[1], d[2], d[3], d[4], d[5]); } }
            case "padkey" -> Gamepad.fireKey(stage.getScene(), KeyCode.valueOf(arg));
            case "pada" -> Gamepad.activate(stage.getScene());
            case "size" -> {
                String[] wh = arg.split("x");
                stage.setWidth(Double.parseDouble(wh[0]));
                stage.setHeight(Double.parseDouble(wh[1]));
            }
            case "wait" -> delay = Double.parseDouble(arg);
            case "until" -> { // attend la fin du tour (ou d'un replay) : until:finished
                if (game != null && !game.lapFinished()) { delay = 0.25; i--; }
            }
            case "shot" -> {
                try {
                    java.nio.file.Path dir = java.nio.file.Path.of(System.getProperty("trackfx.shots", "shots"));
                    trackfx.util.Png.write(stage.getScene().snapshot(null), dir.resolve(arg + ".png"));
                    System.out.println("capture " + arg + (game != null ? "  " + game.debugState() : ""));
                } catch (java.io.IOException ex) {
                    ex.printStackTrace();
                }
            }
            case "quit" -> { Platform.exit(); return; }
            default -> System.err.println("commande inconnue : " + c);
        }
        int next = i + 1;
        javafx.animation.PauseTransition pt = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(delay));
        pt.setOnFinished(e -> runScript(cmds, next));
        pt.play();
    }

    public void showMenu(MenuView.Screen s) {
        closeGame();
        menu.show(s);
        rootPane.getChildren().setAll(menu.root);
    }

    public void quit() {
        Platform.exit();
    }

    public void play(Circuit c, Race.StartMode mode) {
        settings.lastCircuit = c.id;
        settings.save();
        load(c, mode, null);
    }

    public void replay(Circuit c, Race.StartMode mode, Records.Entry entry) {
        load(c, mode, entry);
    }

    private void closeGame() {
        if (game != null) {
            game.dispose();
            game = null;
        }
    }

    private void load(Circuit c, Race.StartMode mode, Records.Entry replay) {
        if (loading) return;
        closeGame();
        loading = true;
        ProgressBar bar = new ProgressBar(-1);
        String what = c.id.equals(cachedId) ? "Préparation…" : "Construction du circuit 3D (piste, décor, trajectoire idéale)…";
        rootPane.getChildren().setAll(MenuView.loading(c, mode, what, bar));
        Task<WorldView> task = new Task<>() {
            @Override
            protected WorldView call() {
                Track t = c.track();
                RacingLine.of(t);
                if (c.id.equals(cachedId) && cachedWorld != null) return cachedWorld;
                SceneData sd = c.scene();
                return new WorldView(t, sd);
            }
        };
        task.setOnSucceeded(e -> {
            loading = false;
            WorldView w = task.getValue();
            cachedId = c.id;
            cachedWorld = w;
            game = new GameView(this, c, mode, w, sound, () -> showMenu(replay != null ? MenuView.Screen.LEADERBOARD : MenuView.Screen.CIRCUITS));
            rootPane.getChildren().setAll(game.root);
            if (replay != null) {
                game.startReplay(replay, Replay.decode(replay.replay), "CLASSEMENT · " + replay.name + " · " + replay.code);
                game.onExitReplay = () -> showMenu(MenuView.Screen.LEADERBOARD);
            }
            game.start();
            System.out.println("Circuit " + c.id + " : " + w.triangles + " triangles");
        });
        task.setOnFailed(e -> {
            loading = false;
            Throwable ex = task.getException();
            ex.printStackTrace();
            showMenu(MenuView.Screen.CIRCUITS);
        });
        Thread th = new Thread(task, "trackfx-load");
        th.setDaemon(true);
        th.start();
    }

    // ------------------------------------------------------------------ manette

    /**
     * Manette Xbox (XInput) : lue à chaque image. En course, le volant et les pédales vont à la simulation et les
     * boutons deviennent des touches (voir GameView#padButtons) ; dans les menus, la croix ou le stick déplace la
     * sélection, A valide, B revient.
     */
    private void startGamepad(Scene scene) {
        Gamepad pad = new Gamepad();
        if (!pad.available()) return;
        new AnimationTimer() {
            private boolean announced;

            @Override
            public void handle(long now) {
                pad.poll();
                if (pad.connected && !announced) System.out.println("Manette détectée");
                announced = pad.connected;
                if (game != null) {
                    game.setPadInput(pad.connected ? pad.driveInput() : 0);
                    if (pad.connected) game.padButtons(pad, scene);
                } else if (menu != null && !loading && pad.connected) {
                    Gamepad.navigate(pad, scene);
                    if (pad.pressed(Gamepad.A) || pad.pressed(Gamepad.START)) Gamepad.activate(scene);
                    if (pad.pressed(Gamepad.B)) Gamepad.fireKey(scene, KeyCode.ESCAPE);
                }
            }
        }.start();
    }

    @Override
    public void stop() {
        closeGame();
        if (sound != null) sound.close();
    }
}
