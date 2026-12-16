package trackfx.ui;

import java.util.List;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import trackfx.TrackFxApp;
import trackfx.data.Circuit;
import trackfx.data.Records;
import trackfx.data.Settings;
import trackfx.render.CameraRig;
import trackfx.sim.Race;
import trackfx.sim.Track;
import trackfx.timing.Timing;

/** Menus : accueil, choix du circuit, classement local (avec replays), options, écran de chargement. */
public final class MenuView {
    public enum Screen { HOME, CIRCUITS, LEADERBOARD, OPTIONS }

    private final TrackFxApp app;
    private final Settings settings;
    private final Records records;
    public final StackPane root = new StackPane();
    private Screen screen = Screen.HOME;
    private Circuit boardCircuit;
    private Race.StartMode boardMode;

    public MenuView(TrackFxApp app) {
        this.app = app;
        this.settings = app.settings();
        this.records = app.records();
        root.getStyleClass().add("menu-bg");
        boardCircuit = Circuit.byId(settings.lastCircuit);
        boardMode = mode();
        root.addEventFilter(KeyEvent.KEY_PRESSED, this::spatialNavigation);
    }

    // ------------------------------------------------------------------ navigation au clavier / à la manette

    /**
     * Flèches (ou croix de la manette) : sélectionne l'élément le plus proche dans la direction, y compris dans les
     * listes qui défilent (qui sinon gardent les flèches pour elles), et fait défiler pour le garder visible.
     * Gauche / droite restent aux curseurs et aux champs de texte.
     */
    private void spatialNavigation(KeyEvent e) {
        KeyCode k = e.getCode();
        if (k != KeyCode.UP && k != KeyCode.DOWN && k != KeyCode.LEFT && k != KeyCode.RIGHT) return;
        if (root.getScene() == null) return;
        Node from = root.getScene().getFocusOwner();
        if (from == null || !isInside(from, root)) return;
        boolean horizontal = k == KeyCode.LEFT || k == KeyCode.RIGHT;
        if (horizontal && (from instanceof Slider || from instanceof TextField)) return;
        if (from instanceof ChoiceBox<?> cb && cb.isShowing()) return;
        javafx.geometry.Bounds b0 = from.localToScene(from.getBoundsInLocal());
        double x0 = b0.getCenterX(), y0 = b0.getCenterY();
        double dx = k == KeyCode.RIGHT ? 1 : k == KeyCode.LEFT ? -1 : 0, dy = k == KeyCode.DOWN ? 1 : k == KeyCode.UP ? -1 : 0;
        List<Node> all = new java.util.ArrayList<>();
        collectFocusable(root, all);
        Node best = null;
        double bestScore = Double.POSITIVE_INFINITY;
        for (Node n : all) {
            if (n == from) continue;
            javafx.geometry.Bounds b = n.localToScene(n.getBoundsInLocal());
            double ex = b.getCenterX() - x0, ey = b.getCenterY() - y0;
            double along = ex * dx + ey * dy, across = Math.abs(ex * dy - ey * dx);
            if (along < 4) continue;
            double score = along + 2.5 * across;
            if (score < bestScore) { bestScore = score; best = n; }
        }
        if (best != null) {
            best.requestFocus();
            scrollIntoView(best);
        }
        e.consume();
    }

    private static void collectFocusable(Node n, List<Node> out) {
        if (!n.isVisible() || n.isDisabled()) return;
        if (n.isFocusTraversable() && !(n instanceof ScrollPane)) out.add(n);
        if (n instanceof javafx.scene.Parent p) for (Node c : p.getChildrenUnmodifiable()) collectFocusable(c, out);
    }

    private static boolean isInside(Node n, Node ancestor) {
        for (Node p = n; p != null; p = p.getParent()) if (p == ancestor) return true;
        return false;
    }

    /** Fait défiler la liste qui contient {@code n} pour qu'il soit entièrement visible. */
    private static void scrollIntoView(Node n) {
        for (Node p = n.getParent(); p != null; p = p.getParent()) {
            if (!(p instanceof ScrollPane sp) || sp.getContent() == null) continue;
            Node content = sp.getContent();
            double contentH = content.getBoundsInLocal().getHeight(), viewH = sp.getViewportBounds().getHeight();
            if (contentH <= viewH) return;
            javafx.geometry.Bounds nb = content.sceneToLocal(n.localToScene(n.getBoundsInLocal()));
            double top = sp.getVvalue() * (contentH - viewH);
            if (nb.getMinY() < top) top = nb.getMinY() - 12;
            else if (nb.getMaxY() > top + viewH) top = nb.getMaxY() - viewH + 12;
            sp.setVvalue(Math.max(0, Math.min(1, top / (contentH - viewH))));
            return;
        }
    }

    private Race.StartMode mode() {
        return "STANDING".equals(settings.startMode) ? Race.StartMode.STANDING : Race.StartMode.FLYING;
    }

    public void show(Screen s) {
        if (s == Screen.LEADERBOARD && screen != Screen.LEADERBOARD) {
            // En arrivant sur le classement : le dernier circuit joué.
            boardCircuit = Circuit.byId(settings.lastCircuit);
            boardMode = mode();
        }
        screen = s;
        Node content = switch (s) {
            case HOME -> home();
            case CIRCUITS -> circuits();
            case LEADERBOARD -> leaderboard();
            case OPTIONS -> options();
        };
        root.getChildren().setAll(content);
        // Manette / clavier : un élément sélectionné d'office (le dernier circuit joué, sinon le premier bouton).
        Node focus = defaultFocus;
        defaultFocus = null;
        if (focus != null) javafx.application.Platform.runLater(focus::requestFocus);
    }

    /** Élément à sélectionner en arrivant sur l'écran (posé par l'écran pendant sa construction). */
    private Node defaultFocus;

    public void keyPressed(KeyEvent e) {
        if (e.getCode() == KeyCode.ESCAPE && screen != Screen.HOME) {
            show(Screen.HOME);
            e.consume();
        }
    }

    // ------------------------------------------------------------------ éléments communs

    private static Label label(String text, String... classes) {
        Label l = new Label(text);
        l.getStyleClass().addAll(classes);
        return l;
    }

    private static Button button(String text, Runnable r, String... classes) {
        Button b = new Button(text);
        b.getStyleClass().addAll(classes.length == 0 ? new String[]{"menu-button"} : classes);
        b.setOnAction(e -> r.run());
        return b;
    }

    private BorderPane page(String title, String subtitle, Node body) {
        BorderPane p = new BorderPane();
        p.setPadding(new Insets(36, 48, 28, 48));
        HBox head = new HBox(18);
        head.setAlignment(Pos.CENTER_LEFT);
        Button back = button("‹  RETOUR", () -> show(Screen.HOME), "back-button");
        VBox titles = new VBox(2, label(title, "page-title"), label(subtitle, "page-sub"));
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        head.getChildren().addAll(titles, spacer, back);
        head.setPadding(new Insets(0, 0, 22, 0));
        p.setTop(head);
        p.setCenter(body);
        return p;
    }

    /** Tracé d'un circuit dans un Canvas (ligne d'arrivée en blanc). */
    public static Canvas outline(Track t, double w, double h, Color col, double lineW) {
        Canvas cv = new Canvas(w, h);
        GraphicsContext g = cv.getGraphicsContext2D();
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (int i = 0; i < t.n; i++) {
            minX = Math.min(minX, t.px[i]); maxX = Math.max(maxX, t.px[i]);
            minZ = Math.min(minZ, t.pz[i]); maxZ = Math.max(maxZ, t.pz[i]);
        }
        double pad = lineW * 2 + 8;
        double sc = Math.min((w - 2 * pad) / (maxX - minX), (h - 2 * pad) / (maxZ - minZ));
        double ox = (w - (maxX - minX) * sc) / 2 - minX * sc, oy = (h - (maxZ - minZ) * sc) / 2 - minZ * sc;
        int step = Math.max(1, t.n / 900);
        g.setLineJoin(StrokeLineJoin.ROUND);
        g.setLineCap(StrokeLineCap.ROUND);
        g.beginPath();
        g.moveTo(ox + t.px[0] * sc, oy + t.pz[0] * sc);
        for (int i = step; i < t.n; i += step) g.lineTo(ox + t.px[i] * sc, oy + t.pz[i] * sc);
        g.closePath();
        g.setStroke(col.deriveColor(0, 1, 1, 0.25));
        g.setLineWidth(lineW * 3);
        g.stroke();
        g.setStroke(col);
        g.setLineWidth(lineW);
        g.stroke();
        double x0 = ox + t.px[0] * sc, y0 = oy + t.pz[0] * sc, nx = -t.tz[0], nz = t.tx[0];
        g.setStroke(Color.WHITE);
        g.setLineWidth(Math.max(2, lineW * 0.8));
        double L = lineW * 2.2 + 4;
        g.strokeLine(x0 - nx * L, y0 - nz * L, x0 + nx * L, y0 + nz * L);
        return cv;
    }

    private static String modeLabel(Race.StartMode m) {
        return m == Race.StartMode.FLYING ? "Tour lancé" : "Départ arrêté";
    }

    private HBox modeToggle(Race.StartMode current, java.util.function.Consumer<Race.StartMode> onChange) {
        ToggleGroup tg = new ToggleGroup();
        HBox box = new HBox(0);
        box.getStyleClass().add("segmented");
        for (Race.StartMode m : Race.StartMode.values()) {
            ToggleButton b = new ToggleButton(modeLabel(m).toUpperCase());
            b.getStyleClass().add("seg-button");
            b.setToggleGroup(tg);
            b.setSelected(m == current);
            b.setOnAction(e -> {
                if (!b.isSelected()) { b.setSelected(true); return; }
                onChange.accept(m);
            });
            box.getChildren().add(b);
        }
        return box;
    }

    // ------------------------------------------------------------------ accueil

    private Node home() {
        BorderPane p = new BorderPane();
        p.setPadding(new Insets(56, 64, 28, 72));
        VBox left = new VBox(10);
        left.setAlignment(Pos.TOP_LEFT);
        HBox logo = new HBox(0, label("TRACK", "logo"), label("FX", "logo", "logo-accent"));
        Label tag = label("CONTRE-LA-MONTRE  ·  MONACO", "tagline");
        Region stripe = new Region();
        stripe.getStyleClass().add("logo-stripe");
        stripe.setMaxWidth(320);
        stripe.setPrefHeight(6);
        VBox buttons = new VBox(8,
                button("JOUER", () -> show(Screen.CIRCUITS)),
                button("CLASSEMENT & REPLAYS", () -> show(Screen.LEADERBOARD)),
                button("OPTIONS", () -> show(Screen.OPTIONS)),
                button("QUITTER", app::quit));
        buttons.setPadding(new Insets(36, 0, 0, 0));
        buttons.setMaxWidth(380);
        for (Node n : buttons.getChildren()) ((Button) n).setMaxWidth(Double.MAX_VALUE);
        Circuit last = Circuit.byId(settings.lastCircuit);
        Records.Table tb = records.table(last.id, mode());
        Records.Entry mine = null;
        for (Records.Entry e : tb.entries) if (e.name.equalsIgnoreCase(settings.pilotName)) { mine = e; break; }
        VBox info = new VBox(4,
                label("PILOTE", "info-head"),
                label(settings.pilotName + "  ·  " + settings.pilotCode, "info-value"),
                label("RECORD PERSO  ·  " + last.label + " (" + modeLabel(mode()).toLowerCase() + ")", "info-head"),
                label(mine == null ? "pas encore de temps" : Timing.formatLong(mine.time), "info-value"));
        info.setPadding(new Insets(30, 0, 0, 0));
        left.getChildren().addAll(logo, stripe, tag, buttons, info);
        p.setLeft(left);

        // Tracé de Monaco en fond, et la monoplace (modèle Blender) qui tourne au premier plan.
        Circuit monaco = Circuit.byId("monaco");
        Canvas track = outline(monaco.track(), 620, 520, Color.web("#e10600"), 5);
        track.setOpacity(0.28);
        CarShowcase car = new CarShowcase(Color.web(settings.carColor), 820, 470);
        StackPane art = new StackPane(track, car.view);
        art.setAlignment(Pos.CENTER);
        p.setCenter(art);

        Label credits = label("Projet Java / JavaFX  —  Tobie ETTINGER · Dan HABIB · Dilane JENNAH · Ouziel OHNONA"
                + "      ·      F11 plein écran", "credits");
        BorderPane.setMargin(credits, new Insets(16, 0, 0, 0));
        p.setBottom(credits);
        return p;
    }

    // ------------------------------------------------------------------ choix du circuit

    private Node circuits() {
        FlowPane grid = new FlowPane(18, 18);
        grid.setPadding(new Insets(4));
        for (Circuit c : Circuit.ALL) {
            Node card = card(c);
            if (c.id.equals(settings.lastCircuit) || defaultFocus == null) defaultFocus = card;
            grid.getChildren().add(card);
        }
        HBox bar = new HBox(16, label("DÉPART", "info-head"), modeToggle(mode(), m -> {
            settings.startMode = m.name();
            settings.save();
            show(Screen.CIRCUITS);
        }), label(mode() == Race.StartMode.FLYING
                ? "Élan depuis le dernier virage, chrono déclenché sur la ligne."
                : "Départ arrêté sur la grille, chrono déclenché à la première touche.", "hint"));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(0, 0, 18, 0));
        ScrollPane sp = new ScrollPane(grid);
        sp.setFitToWidth(true);
        sp.getStyleClass().add("clear-scroll");
        VBox body = new VBox(bar, sp);
        VBox.setVgrow(sp, Priority.ALWAYS);
        return page("CHOIX DU CIRCUIT", "Commence par l'ovale pour prendre la voiture en main, puis attaque Monaco.", body);
    }

    private Node card(Circuit c) {
        VBox card = new VBox(6);
        card.getStyleClass().add("card");
        card.setPrefWidth(300);
        HBox flag = new HBox();
        flag.setPrefHeight(6);
        for (String col : c.flag) {
            Region r = new Region();
            r.setStyle("-fx-background-color: " + col + ";");
            r.setPrefHeight(6);
            HBox.setHgrow(r, Priority.ALWAYS);
            r.setMaxWidth(Double.MAX_VALUE);
            flag.getChildren().add(r);
        }
        StackPane art = new StackPane(outline(c.track(), 276, 150, Color.web("#f0f0f5"), 3));
        art.getStyleClass().add("card-art");
        Records.Table tb = records.table(c.id, mode());
        Records.Entry best = tb.best();
        Circuit.RefDriver ref = c.reference.isEmpty() ? null : c.reference.get(0);
        card.getChildren().addAll(flag, art,
                label(c.label, "card-title"),
                label(c.circuitName + " · " + c.city, "card-sub"),
                label(String.format("%.3f km  ·  %d virages", c.lengthKm, c.turns), "card-sub"),
                label(ref == null ? "" : "Référence  " + ref.code() + "  " + Timing.formatLong(ref.time()), "card-line"),
                label(best == null ? "Record local  —" : "Record local  " + best.code + "  " + Timing.formatLong(best.time), best == null ? "card-line" : "card-record"));
        Runnable go = () -> {
            settings.lastCircuit = c.id;
            settings.save();
            app.play(c, mode());
        };
        card.setOnMouseClicked(e -> go.run());
        // Sélectionnable au clavier et à la manette (flèches / croix, puis Espace, Entrée ou A).
        card.setFocusTraversable(true);
        card.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.SPACE || e.getCode() == KeyCode.ENTER) {
                go.run();
                e.consume();
            }
        });
        return card;
    }

    // ------------------------------------------------------------------ classement

    private Node leaderboard() {
        HBox tabs = new HBox(0);
        tabs.getStyleClass().add("segmented");
        ToggleGroup tg = new ToggleGroup();
        for (Circuit c : Circuit.ALL) {
            ToggleButton b = new ToggleButton(c.label);
            b.getStyleClass().add("seg-button");
            b.setToggleGroup(tg);
            b.setSelected(c == boardCircuit);
            b.setOnAction(e -> { boardCircuit = c; show(Screen.LEADERBOARD); });
            tabs.getChildren().add(b);
        }
        HBox bar = new HBox(24, tabs, modeToggle(boardMode, m -> { boardMode = m; show(Screen.LEADERBOARD); }));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(0, 0, 18, 0));

        Records.Table tb = records.table(boardCircuit.id, boardMode);
        GridPane g = new GridPane();
        g.getStyleClass().add("board");
        String[] heads = {"POS", "PILOTE", "TEMPS", "ÉCART", "S1", "S2", "S3", "DATE", ""};
        double[] widths = {56, 220, 120, 100, 90, 90, 90, 150, 120};
        for (int k = 0; k < heads.length; k++) {
            ColumnConstraints cc = new ColumnConstraints(widths[k]);
            g.getColumnConstraints().add(cc);
            g.add(label(heads[k], "board-head"), k, 0);
        }
        List<Records.Entry> list = tb.entries;
        int lead = list.isEmpty() ? 0 : list.get(0).time;
        for (int r = 0; r < list.size(); r++) {
            Records.Entry e = list.get(r);
            boolean me = e.name.equalsIgnoreCase(settings.pilotName);
            String cls = me ? "board-me" : "board-cell";
            int row = r + 1;
            g.add(label(Integer.toString(row), cls, "board-pos"), 0, row);
            g.add(label(e.code + "   " + e.name, cls), 1, row);
            g.add(label(Timing.formatLong(e.time), cls, "board-time"), 2, row);
            g.add(label(r == 0 ? "" : Timing.formatDelta(e.time - lead), cls), 3, row);
            for (int k = 0; k < 3; k++) {
                String sc = "board-cell";
                String txt = "--";
                if (e.sectors != null && e.sectors.length == 3) {
                    txt = Timing.format(e.sectors[k]);
                    Integer bs = tb.bestSector(k);
                    if (bs != null && e.sectors[k] <= bs) sc = "board-purple";
                }
                g.add(label(txt, me ? "board-me" : sc), 4 + k, row);
            }
            g.add(label(e.date == null ? "" : e.date, cls, "board-date"), 7, row);
            Button watch = button("▶  REVOIR", () -> app.replay(boardCircuit, boardMode, e), "small-button");
            watch.setDisable(e.replay == null);
            g.add(watch, 8, row);
        }
        VBox body = new VBox(14);
        body.getChildren().add(bar);
        if (list.isEmpty()) {
            body.getChildren().add(label("Aucun tour valide enregistré sur ce circuit en " + modeLabel(boardMode).toLowerCase()
                    + ". À toi de poser le premier temps !", "hint"));
        } else {
            body.getChildren().add(g);
        }
        // Meilleurs secteurs et tour idéal.
        if (tb.bestSectors.length == 3 && tb.bestSectors[0] > 0) {
            int ideal = tb.bestSectors[0] + tb.bestSectors[1] + tb.bestSectors[2];
            body.getChildren().add(label(String.format("Meilleurs secteurs  S1 %s  ·  S2 %s  ·  S3 %s      Tour idéal  %s      Tours valides  %d",
                    Timing.format(tb.bestSectors[0]), Timing.format(tb.bestSectors[1]), Timing.format(tb.bestSectors[2]),
                    Timing.formatLong(ideal), tb.laps), "info-line"));
        }
        StringBuilder refs = new StringBuilder("Référence " + boardCircuit.session + " :  ");
        for (int k = 0; k < Math.min(5, boardCircuit.reference.size()); k++) {
            Circuit.RefDriver d = boardCircuit.reference.get(k);
            if (k > 0) refs.append("   ·   ");
            refs.append(d.code()).append(" ").append(Timing.formatLong(d.time()));
        }
        body.getChildren().add(label(refs.toString(), "hint"));
        Button play = button("JOUER SUR CE CIRCUIT", () -> app.play(boardCircuit, boardMode));
        body.getChildren().add(play);
        ScrollPane sp = new ScrollPane(body);
        sp.setFitToWidth(true);
        sp.getStyleClass().add("clear-scroll");
        return page("CLASSEMENT LOCAL", "Top 10 par circuit et par type de départ  ·  chaque temps se revoit en replay", sp);
    }

    // ------------------------------------------------------------------ options

    private Node options() {
        GridPane g = new GridPane();
        g.setHgap(24);
        g.setVgap(14);
        g.getColumnConstraints().addAll(new ColumnConstraints(220), new ColumnConstraints(460));
        int row = 0;

        TextField name = new TextField(settings.pilotName);
        name.setPrefColumnCount(16);
        Label code = label(settings.pilotCode, "info-value");
        name.textProperty().addListener((o, a, b) -> {
            String v = b.trim().isEmpty() ? "PILOTE" : b.trim();
            if (v.length() > 20) v = v.substring(0, 20);
            settings.pilotName = v;
            settings.pilotCode = Settings.codeOf(v);
            code.setText(settings.pilotCode);
            settings.save();
        });
        g.addRow(row++, label("Nom du pilote", "opt-label"), new HBox(14, name, code));

        HBox colors = new HBox(8);
        ToggleGroup ctg = new ToggleGroup();
        for (String[] cc : Settings.CAR_COLORS) {
            ToggleButton b = new ToggleButton();
            Rectangle sw = new Rectangle(26, 18, Color.web(cc[1]));
            sw.setStroke(Color.rgb(255, 255, 255, 0.3));
            b.setGraphic(sw);
            b.getStyleClass().add("swatch");
            b.setToggleGroup(ctg);
            b.setSelected(cc[1].equalsIgnoreCase(settings.carColor));
            b.setTooltip(new javafx.scene.control.Tooltip(cc[0]));
            b.setOnAction(e -> { settings.carColor = cc[1]; settings.save(); b.setSelected(true); });
            colors.getChildren().add(b);
        }
        g.addRow(row++, label("Couleur de la voiture", "opt-label"), colors);

        g.addRow(row++, label("Départ", "opt-label"), modeToggle(mode(), m -> { settings.startMode = m.name(); settings.save(); }));

        ChoiceBox<CameraRig.Mode> cam = new ChoiceBox<>();
        cam.getItems().addAll(CameraRig.Mode.values());
        cam.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(CameraRig.Mode m) { return m == null ? "" : m.label; }
            @Override public CameraRig.Mode fromString(String s) { return null; }
        });
        try { cam.setValue(CameraRig.Mode.valueOf(settings.camera)); } catch (IllegalArgumentException e) { cam.setValue(CameraRig.Mode.CHASE); }
        cam.valueProperty().addListener((o, a, b) -> { settings.camera = b.name(); settings.save(); });
        g.addRow(row++, label("Caméra", "opt-label"), cam);

        Slider fov = new Slider(50, 85, settings.fov);
        fov.setPrefWidth(300);
        Label fovL = label(Math.round(settings.fov) + "°", "info-value");
        fov.valueProperty().addListener((o, a, b) -> { settings.fov = Math.round(b.doubleValue()); fovL.setText(Math.round(settings.fov) + "°"); settings.save(); });
        g.addRow(row++, label("Champ de vision", "opt-label"), new HBox(14, fov, fovL));

        g.addRow(row++, label("Fantôme du meilleur tour", "opt-label"), check(settings.ghost, v -> settings.ghost = v));
        g.addRow(row++, label("Trajectoire idéale", "opt-label"), check(settings.racingLine, v -> settings.racingLine = v));
        g.addRow(row++, label("Anticrénelage (plus lent)", "opt-label"), check(settings.antialiasing, v -> settings.antialiasing = v));
        g.addRow(row++, label("Mini-carte", "opt-label"), check(settings.minimap, v -> settings.minimap = v));
        g.addRow(row++, label("Son moteur", "opt-label"), check(settings.sound, v -> settings.sound = v));
        Slider vol = new Slider(0, 1, settings.volume);
        vol.setPrefWidth(300);
        Label volL = label(Math.round(settings.volume * 100) + " %", "info-value");
        vol.valueProperty().addListener((o, a, b) -> { settings.volume = Math.round(b.doubleValue() * 100) / 100.0; volL.setText(Math.round(settings.volume * 100) + " %"); settings.save(); });
        g.addRow(row++, label("Volume", "opt-label"), new HBox(14, vol, volL));

        VBox keys = new VBox(6, label("COMMANDES", "info-head"),
                label("↑ / Z   accélérer          ↓ / S   freiner, marche arrière          ← → / Q D   tourner", "keys"),
                label("Entrée   replacer la voiture au dernier point de passage          R   recommencer le tour", "keys"),
                label("C   caméra          G   fantôme          L   trajectoire idéale          N   mini-carte          M   son", "keys"),
                label("V   revoir le tour          H   masquer le HUD          Échap / P   pause          F11   plein écran", "keys"),
                label("MANETTE XBOX", "info-head"),
                label("RT   accélérer (dosé)          LT   freiner, marche arrière (dosé)          stick gauche / croix   tourner", "keys"),
                label("A   replacer la voiture          View   recommencer          Y   caméra          X   revoir          B   fantôme", "keys"),
                label("Start   pause          menus : croix pour choisir, A valider, B retour          replay : LB / RB vitesse", "keys"));
        keys.setPadding(new Insets(26, 0, 0, 0));
        VBox body = new VBox(g, keys);
        ScrollPane sp = new ScrollPane(body);
        sp.setFitToWidth(true);
        sp.getStyleClass().add("clear-scroll");
        return page("OPTIONS", "Réglages enregistrés automatiquement", sp);
    }

    private CheckBox check(boolean value, java.util.function.Consumer<Boolean> set) {
        CheckBox cb = new CheckBox(value ? "activé" : "désactivé");
        cb.setSelected(value);
        cb.selectedProperty().addListener((o, a, b) -> {
            set.accept(b);
            cb.setText(b ? "activé" : "désactivé");
            settings.save();
        });
        return cb;
    }

    // ------------------------------------------------------------------ chargement

    /** Écran de chargement pendant la construction du circuit 3D. */
    public static Node loading(Circuit c, Race.StartMode mode, String what, ProgressBar bar) {
        VBox box = new VBox(10);
        box.setAlignment(Pos.CENTER);
        box.setMaxWidth(560);
        Label t = label(c.gp.toUpperCase(), "page-title");
        Label s = label(c.circuitName + " · " + c.city + " · " + modeLabel(mode).toLowerCase(), "page-sub");
        StackPane art = new StackPane(outline(c.track(), 520, 300, Color.web("#e10600"), 4));
        bar.setPrefWidth(520);
        bar.getStyleClass().add("load-bar");
        Label w = label(what, "hint");
        box.getChildren().addAll(t, s, art, bar, w);
        StackPane p = new StackPane(box);
        p.getStyleClass().add("menu-bg");
        return p;
    }
}
