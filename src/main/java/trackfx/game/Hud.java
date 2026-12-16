package trackfx.game;

import java.util.ArrayList;
import java.util.List;

import javafx.geometry.VPos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontPosture;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;
import trackfx.data.Circuit;
import trackfx.data.Records;
import trackfx.sim.Car;
import trackfx.sim.Gearbox;
import trackfx.sim.Race;
import trackfx.sim.Track;
import trackfx.timing.Timing;

/**
 * HUD façon retransmission TV, dessiné sur un Canvas par-dessus la vue 3D : tour de chronométrage, direction de
 * course, mini-carte avec la trajectoire suivie, boîtier pilote (chrono, écart, secteurs), vitesse/rapport/régime.
 */
final class Hud {
    static final Color PANEL = Color.rgb(14, 14, 26, 0.86), PANEL_DARK = Color.rgb(8, 8, 16, 0.92),
            RED = Color.web("#e10600"), TEXT_DIM = Color.web("#9a9ab0"),
            PURPLE = Color.web("#a34dff"), GREEN = Color.web("#2fd06a"), YELLOW = Color.web("#f2c14e"), GREY = Color.web("#55556a"),
            DELTA_UP = Color.web("#ff4b4b");

    private final GameView g;
    private final Track track;
    private final double[] mapX, mapY;
    private final double mapMinX, mapMinZ, mapScale, mapW, mapH;
    private final Text meas = new Text();

    Hud(GameView g) {
        this.g = g;
        this.track = g.track;
        int n = track.n, step = Math.max(1, n / 600);
        int m = (n + step - 1) / step;
        mapX = new double[m + 1];
        mapY = new double[m + 1];
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            minX = Math.min(minX, track.px[i]); maxX = Math.max(maxX, track.px[i]);
            minZ = Math.min(minZ, track.pz[i]); maxZ = Math.max(maxZ, track.pz[i]);
        }
        mapMinX = minX;
        mapMinZ = minZ;
        double box = 210;
        mapScale = box / Math.max(maxX - minX, maxZ - minZ);
        mapW = (maxX - minX) * mapScale;
        mapH = (maxZ - minZ) * mapScale;
        for (int k = 0; k < m; k++) {
            int i = Math.min(n - 1, k * step);
            mapX[k] = (track.px[i] - minX) * mapScale;
            mapY[k] = (track.pz[i] - minZ) * mapScale;
        }
        mapX[m] = mapX[0];
        mapY[m] = mapY[0];
    }

    static Font font(double size, boolean bold, boolean italic) {
        return Font.font("Segoe UI", bold ? FontWeight.BOLD : FontWeight.NORMAL, italic ? FontPosture.ITALIC : FontPosture.REGULAR, size);
    }

    private static final Font F_TOWER = font(14, true, false), F_TOWER_HEAD = font(13, true, true), F_SMALL = font(12, true, false),
            F_MSG = font(17, true, true), F_LAP = font(40, true, false), F_LAP_LABEL = font(13, true, true), F_DELTA = font(20, true, false),
            F_SPEED = font(52, true, true), F_GEAR = font(36, true, false), F_POP_T = font(13, true, true), F_POP = font(28, true, false),
            F_HINT = font(12, false, false), F_REPLAY = font(18, true, true);

    private double textWidth(String s, Font f) {
        meas.setFont(f);
        meas.setText(s);
        return meas.getLayoutBounds().getWidth();
    }

    static Color sectorColor(Timing.Color c) {
        if (c == null) return GREY;
        return switch (c) {
            case PURPLE -> PURPLE;
            case GREEN -> GREEN;
            case YELLOW -> YELLOW;
            case GREY -> GREY;
        };
    }

    void draw(GraphicsContext c, double w, double h) {
        c.clearRect(0, 0, w, h);
        double s = Math.max(0.62, Math.min(1.5, Math.min(h / 860, w / 1400)));
        double W = w / s, H = h / s;
        c.save();
        c.scale(s, s);
        c.setTextBaseline(VPos.CENTER);
        boolean replay = g.state == GameView.State.REPLAY;
        Race race = replay ? g.replayRace : g.race;
        Car car = race.car;

        drawTower(c, 22, 22, race);
        if (g.settings.minimap) drawMap(c, W - 22 - 250, 22, race);
        drawMessage(c, W / 2, 26);
        if (!replay) drawPopup(c, W / 2, 96);
        drawDriverBox(c, 22, H - 22, race);
        drawSpeed(c, W - 22, H - 22, car);
        if (replay) drawReplayBar(c, W / 2, H - 30);
        else drawHints(c, W / 2, H - 16);
        c.restore();
    }

    // ------------------------------------------------------------------ tour de chronométrage

    private record Row(String code, Color color, int time, boolean player, boolean live) {}

    private void drawTower(GraphicsContext c, double x, double y, Race race) {
        Circuit ci = g.circuit;
        List<Row> rows = new ArrayList<>();
        for (Circuit.RefDriver d : ci.reference) rows.add(new Row(d.code(), Color.web(d.color()), d.time(), false, false));
        Records.Table tb = g.records.table(ci.id, g.startMode);
        Color mine = Color.web(g.settings.carColor);
        int localShown = 0;
        for (Records.Entry e : tb.entries) {
            boolean me = e.name.equalsIgnoreCase(g.settings.pilotName);
            if (!me && localShown >= 3) continue;
            if (!me) localShown++;
            rows.add(new Row(e.code, me ? mine : Color.web("#8888a0"), e.time, me, false));
        }
        rows.sort((a, b) -> Integer.compare(a.time, b.time));
        int maxRows = 12;
        if (rows.size() > maxRows) {
            int pi = -1;
            for (int k = 0; k < rows.size(); k++) if (rows.get(k).player) pi = k;
            List<Row> cut = new ArrayList<>(rows.subList(0, maxRows));
            if (pi >= maxRows) cut.set(maxRows - 1, rows.get(pi));
            rows = cut;
        }
        double wdt = 214, rh = 25;
        // En-tête
        c.setFill(RED);
        c.fillRect(x, y, wdt, 30);
        c.setFill(Color.WHITE);
        c.setFont(F_TOWER_HEAD);
        c.setTextAlign(TextAlignment.LEFT);
        c.fillText(ci.session, x + 10, y + 15);
        double yy = y + 30;
        c.setFill(PANEL_DARK);
        c.fillRect(x, yy, wdt, rows.size() * rh + 6);
        int lead = rows.isEmpty() ? 0 : rows.get(0).time;
        for (int k = 0; k < rows.size(); k++) {
            Row r = rows.get(k);
            double ry = yy + 3 + k * rh;
            if (r.player) {
                c.setFill(Color.rgb(255, 255, 255, 0.92));
                c.fillRect(x, ry, wdt, rh);
            }
            Color fg = r.player ? Color.web("#111118") : Color.WHITE;
            c.setFont(F_TOWER);
            c.setTextAlign(TextAlignment.RIGHT);
            c.setFill(fg);
            c.fillText(Integer.toString(k + 1), x + 26, ry + rh / 2);
            c.setFill(r.color);
            c.fillRect(x + 34, ry + 5, 4, rh - 10);
            c.setFill(fg);
            c.setTextAlign(TextAlignment.LEFT);
            c.fillText(r.code, x + 46, ry + rh / 2);
            c.setTextAlign(TextAlignment.RIGHT);
            c.setFill(r.player ? fg : k == 0 ? Color.WHITE : Color.web("#d6d6e0"));
            c.fillText(k == 0 ? Timing.format(r.time) : Timing.formatDelta(r.time - lead), x + wdt - 10, ry + rh / 2);
        }
        // Statut du tour en cours sous la tour.
        double by = yy + rows.size() * rh + 12;
        String status;
        if (g.state == GameView.State.REPLAY) status = "REPLAY";
        else if (race.phase == Race.Phase.READY) status = "EN ATTENTE";
        else if (race.phase == Race.Phase.OUTLAP) status = "TOUR DE LANCEMENT";
        else if (race.phase == Race.Phase.RUNNING) status = race.invalid ? "TOUR ANNULÉ" : "TOUR CHRONO";
        else status = "TOUR TERMINÉ";
        c.setFill(PANEL);
        c.fillRect(x, by, wdt, 24);
        c.setFill(race.invalid && g.state != GameView.State.REPLAY ? DELTA_UP : TEXT_DIM);
        c.setFont(F_SMALL);
        c.setTextAlign(TextAlignment.LEFT);
        c.fillText(status, x + 10, by + 12);
        if (g.settings.ghost && g.best != null && g.state != GameView.State.REPLAY) {
            c.setFill(PANEL);
            c.fillRect(x, by + 26, wdt, 24);
            c.setFill(Color.web("#3aa0ff"));
            c.fillRect(x, by + 26, 4, 24);
            c.setTextAlign(TextAlignment.LEFT);
            c.fillText("FANTÔME  " + g.best.code + "  " + Timing.formatLong(g.best.time), x + 10, by + 38);
        }
    }

    // ------------------------------------------------------------------ mini-carte

    private void drawMap(GraphicsContext c, double x, double y, Race race) {
        double box = 250;
        c.setFill(PANEL);
        c.fillRect(x, y, box, box + 26);
        c.setFill(TEXT_DIM);
        c.setFont(F_SMALL);
        c.setTextAlign(TextAlignment.LEFT);
        c.fillText(g.circuit.circuitName.toUpperCase(), x + 10, y + 14);
        double ox = x + (box - mapW) / 2, oy = y + 26 + (box - mapH) / 2;
        c.save();
        c.translate(ox, oy);
        c.setLineJoin(javafx.scene.shape.StrokeLineJoin.ROUND);
        c.setStroke(Color.rgb(255, 255, 255, 0.18));
        c.setLineWidth(7);
        c.strokePolyline(mapX, mapY, mapX.length);
        c.setStroke(Color.rgb(230, 230, 240, 0.85));
        c.setLineWidth(2.6);
        c.strokePolyline(mapX, mapY, mapX.length);
        // Secteurs (traits sur la piste).
        int[] cps = track.data.checkpoints, se = track.data.sectorEnds;
        markAt(c, 0, RED, 6);
        for (int k = 0; k < se.length; k++) markAt(c, cps[se[k]], YELLOW, 5);
        // Trajectoire suivie.
        if (g.trailN > 1 && g.state != GameView.State.REPLAY) {
            c.setStroke(Color.web("#ff5a36"));
            c.setLineWidth(1.6);
            c.beginPath();
            int stepT = Math.max(1, g.trailN / 1500);
            c.moveTo((g.trailX[0] - mapMinX) * mapScale, (g.trailZ[0] - mapMinZ) * mapScale);
            for (int k = stepT; k < g.trailN; k += stepT) c.lineTo((g.trailX[k] - mapMinX) * mapScale, (g.trailZ[k] - mapMinZ) * mapScale);
            c.lineTo((race.car.x - mapMinX) * mapScale, (race.car.z - mapMinZ) * mapScale);
            c.stroke();
        }
        if (g.ghostVisible()) dot(c, g.ghostRace.car, Color.web("#3aa0ff"), 4.5);
        dot(c, race.car, Color.web(g.settings.carColor), 6);
        c.restore();
    }

    private void markAt(GraphicsContext c, int i, Color col, double len) {
        double px = (track.px[i] - mapMinX) * mapScale, py = (track.pz[i] - mapMinZ) * mapScale;
        double nx = -track.tz[i], nz = track.tx[i];
        c.setStroke(col);
        c.setLineWidth(2.4);
        c.strokeLine(px - nx * len, py - nz * len, px + nx * len, py + nz * len);
    }

    private void dot(GraphicsContext c, Car car, Color col, double r) {
        double px = (car.x - mapMinX) * mapScale, py = (car.z - mapMinZ) * mapScale;
        c.setFill(Color.WHITE);
        c.fillOval(px - r - 1.5, py - r - 1.5, 2 * r + 3, 2 * r + 3);
        c.setFill(col);
        c.fillOval(px - r, py - r, 2 * r, 2 * r);
    }

    // ------------------------------------------------------------------ messages

    private void drawMessage(GraphicsContext c, double cx, double y) {
        if (g.message == null || g.message.isEmpty() || g.clock > g.messageUntil) return;
        double tw = textWidth(g.message, F_MSG);
        double wdt = tw + 60, x = cx - wdt / 2;
        double fade = Math.min(1, (g.messageUntil - g.clock) * 3);
        c.setGlobalAlpha(Math.max(0, fade));
        c.setFill(PANEL_DARK);
        c.fillRect(x, y, wdt, 40);
        c.setFill(g.messageColor.equals(Color.WHITE) ? RED : g.messageColor);
        c.fillRect(x, y, 6, 40);
        c.setFill(Color.WHITE);
        c.setFont(F_MSG);
        c.setTextAlign(TextAlignment.CENTER);
        c.fillText(g.message, cx + 3, y + 20);
        c.setGlobalAlpha(1);
    }

    private void drawPopup(GraphicsContext c, double cx, double y) {
        if (g.popupTitle == null || g.clock > g.popupUntil) return;
        double fade = Math.min(1, (g.popupUntil - g.clock) * 3);
        c.setGlobalAlpha(Math.max(0, fade));
        double tw = Math.max(textWidth(g.popupTime, F_POP), textWidth(g.popupTitle, F_POP_T));
        double dw = g.popupDelta.isEmpty() ? 0 : textWidth(g.popupDelta, F_DELTA) + 28;
        double wdt = tw + 40 + dw, x = cx - wdt / 2;
        c.setFill(PANEL_DARK);
        c.fillRect(x, y, wdt, 62);
        c.setFill(TEXT_DIM);
        c.setFont(F_POP_T);
        c.setTextAlign(TextAlignment.LEFT);
        c.fillText(g.popupTitle, x + 18, y + 16);
        c.setFill(Color.WHITE);
        c.setFont(F_POP);
        c.fillText(g.popupTime, x + 18, y + 40);
        if (dw > 0) {
            c.setFill(g.popupColor);
            c.fillRect(x + wdt - dw, y, dw, 62);
            c.setFill(Color.WHITE);
            c.setFont(F_DELTA);
            c.setTextAlign(TextAlignment.CENTER);
            c.fillText(g.popupDelta, x + wdt - dw / 2, y + 31);
        }
        c.setGlobalAlpha(1);
    }

    // ------------------------------------------------------------------ boîtier pilote

    private void drawDriverBox(GraphicsContext c, double x, double bottom, Race race) {
        double wdt = 330, hgt = 150, y = bottom - hgt;
        boolean replay = g.state == GameView.State.REPLAY;
        c.setFill(PANEL);
        c.fillRect(x, y, wdt, hgt);
        // Bandeau pilote.
        String code = replay && g.replayEntry != null ? g.replayEntry.code : g.settings.pilotCode;
        String name = replay && g.replayEntry != null ? g.replayEntry.name : g.settings.pilotName;
        c.setFill(Color.web(g.settings.carColor));
        c.fillRect(x, y, 6, 34);
        c.setFill(Color.WHITE);
        c.setFont(F_TOWER);
        c.setTextAlign(TextAlignment.LEFT);
        c.fillText(code, x + 16, y + 17);
        c.setFill(TEXT_DIM);
        c.setFont(F_SMALL);
        c.fillText(name.toUpperCase(), x + 16 + textWidth(code, F_TOWER) + 10, y + 17);
        c.setTextAlign(TextAlignment.RIGHT);
        c.fillText(g.startMode == Race.StartMode.FLYING ? "TOUR LANCÉ" : "DÉPART ARRÊTÉ", x + wdt - 12, y + 17);

        // Chrono du tour.
        int elapsed = race.phase == Race.Phase.FINISHED ? race.finishTime : race.elapsed();
        c.setTextAlign(TextAlignment.LEFT);
        if (race.phase == Race.Phase.OUTLAP || race.lap < race.skip) { // élan, ou fin du tour d'avant (replay enchaîné)
            double toLine = Math.max(0, track.length - track.s[race.car.pos.seg]);
            c.setFill(Color.WHITE);
            c.setFont(F_LAP_LABEL);
            c.fillText("TOUR DE LANCEMENT", x + 16, y + 52);
            c.setFont(F_LAP);
            c.fillText(String.format("%d m", Math.round(toLine)), x + 16, y + 84);
        } else {
            c.setFill(race.invalid && !replay ? DELTA_UP : Color.WHITE);
            c.setFont(F_LAP);
            c.fillText(Timing.formatLong(elapsed), x + 16, y + 74);
        }
        // Écart en direct avec le meilleur tour.
        double delta = Double.NaN;
        if (!replay && g.refTrace != null) {
            if (race.phase == Race.Phase.RUNNING) delta = g.refTrace.liveDelta(race.car.pos.seg, race.car.pos.u, race.elapsed());
            else if (race.phase == Race.Phase.FINISHED) delta = g.finishDelta;
        }
        if (!Double.isNaN(delta)) {
            String d = Timing.formatDelta(delta);
            double dw = 110;
            c.setFill(delta <= 0 ? GREEN : DELTA_UP);
            c.fillRect(x + wdt - dw - 12, y + 54, dw, 34);
            c.setFill(Color.WHITE);
            c.setFont(F_DELTA);
            c.setTextAlign(TextAlignment.CENTER);
            c.fillText(d, x + wdt - 12 - dw / 2, y + 71);
        }
        // Secteurs.
        int[] cps = track.data.checkpoints, se = track.data.sectorEnds;
        int cur;
        if (race.phase != Race.Phase.RUNNING || race.lap < race.skip) cur = -1;
        else if (race.nextCheckpoint <= se[0]) cur = 0;
        else if (race.nextCheckpoint <= se[1]) cur = 1;
        else cur = 2;
        double sw = (wdt - 32 - 2 * 6) / 3;
        for (int k = 0; k < 3; k++) {
            double sx = x + 16 + k * (sw + 6), sy = y + 104;
            boolean done = !replay && g.sectors[k] >= 0 && (race.phase == Race.Phase.FINISHED || k < cur);
            c.setFill(done ? sectorColor(g.sectorColors[k]) : k == cur ? Color.rgb(255, 255, 255, 0.18) : Color.rgb(255, 255, 255, 0.07));
            c.fillRect(sx, sy, sw, 30);
            Color fg = done && g.sectorColors[k] == Timing.Color.YELLOW ? Color.web("#111") : Color.WHITE;
            c.setFill(fg);
            c.setFont(F_SMALL);
            c.setTextAlign(TextAlignment.LEFT);
            c.fillText("S" + (k + 1), sx + 8, sy + 15);
            if (done) {
                c.setTextAlign(TextAlignment.RIGHT);
                c.fillText(Timing.format(g.sectors[k]), sx + sw - 8, sy + 15);
            }
        }
    }

    // ------------------------------------------------------------------ vitesse, rapport, régime

    private void drawSpeed(GraphicsContext c, double right, double bottom, Car car) {
        double wdt = 250, hgt = 118, x = right - wdt, y = bottom - hgt;
        c.setFill(PANEL);
        c.fillRect(x, y, wdt, hgt);
        // LED de régime.
        double rpm = Gearbox.rpm(car.forwardSpeed);
        int leds = 15;
        double frac = (rpm - Gearbox.MIN_RPM) / (Gearbox.SHIFT_RPM - Gearbox.MIN_RPM);
        int lit = (int) Math.round(Math.max(0, Math.min(1, frac)) * leds);
        double lw = (wdt - 24 - (leds - 1) * 3) / leds;
        for (int k = 0; k < leds; k++) {
            Color col = k < 5 ? Color.web("#2fd06a") : k < 10 ? Color.web("#ff3b30") : Color.web("#4d7cff");
            c.setFill(k < lit ? col : Color.rgb(255, 255, 255, 0.08));
            c.fillRect(x + 12 + k * (lw + 3), y + 10, lw, 8);
        }
        int gear = Gearbox.gear(car.forwardSpeed);
        String gs = gear < 0 ? "R" : gear == 0 ? "N" : Integer.toString(gear);
        c.setFill(Color.rgb(255, 255, 255, 0.1));
        c.fillRect(x + 12, y + 30, 62, 76);
        c.setFill(Color.WHITE);
        c.setFont(F_GEAR);
        c.setTextAlign(TextAlignment.CENTER);
        c.fillText(gs, x + 43, y + 66);
        c.setFont(F_SPEED);
        c.setTextAlign(TextAlignment.RIGHT);
        c.fillText(Integer.toString((int) Math.round(Math.abs(car.speed) * 3.6)), x + wdt - 66, y + 66);
        c.setFill(TEXT_DIM);
        c.setFont(F_SMALL);
        c.setTextAlign(TextAlignment.LEFT);
        c.fillText("KM/H", x + wdt - 58, y + 78);
        // Pédales.
        c.setFill(Color.rgb(255, 255, 255, 0.08));
        c.fillRect(x + 90, y + 96, 70, 6);
        c.fillRect(x + 166, y + 96, 70, 6);
        if (car.throttle) { c.setFill(GREEN); c.fillRect(x + 90, y + 96, 70, 6); }
        if (car.braking) { c.setFill(DELTA_UP); c.fillRect(x + 166, y + 96, 70, 6); }
    }

    // ------------------------------------------------------------------ aides

    private void drawHints(GraphicsContext c, double cx, double y) {
        String s = "↑↓←→ / ZQSD conduire   ·   Entrée replacer   ·   R recommencer   ·   C caméra (" + g.rig.mode.label
                + ")   ·   G fantôme   ·   L trajectoire   ·   V replay   ·   H HUD   ·   Échap pause";
        c.setFont(F_HINT);
        double tw = textWidth(s, F_HINT);
        c.setFill(Color.rgb(8, 8, 16, 0.55));
        c.fillRect(cx - tw / 2 - 12, y - 11, tw + 24, 22);
        c.setFill(Color.rgb(230, 230, 240, 0.85));
        c.setTextAlign(TextAlignment.CENTER);
        c.fillText(s, cx, y);
    }

    private void drawReplayBar(GraphicsContext c, double cx, double y) {
        String title = "REPLAY  ·  " + g.replayTitle + "  ·  x" + fmtSpeed(g.replaySpeed) + (g.replayPaused ? "  ·  PAUSE" : "");
        String keys = "Espace pause   ·   ←/→ vitesse   ·   C caméra   ·   R revoir depuis le début   ·   Échap quitter";
        double tw = Math.max(textWidth(title, F_REPLAY), textWidth(keys, F_HINT)) + 40;
        c.setFill(PANEL_DARK);
        c.fillRect(cx - tw / 2, y - 44, tw, 56);
        c.setFill(RED);
        c.fillRect(cx - tw / 2, y - 44, tw, 3);
        c.setFill(Color.WHITE);
        c.setFont(F_REPLAY);
        c.setTextAlign(TextAlignment.CENTER);
        c.fillText(title, cx, y - 24);
        c.setFill(TEXT_DIM);
        c.setFont(F_HINT);
        c.fillText(keys, cx, y - 2);
    }

    private static String fmtSpeed(double v) {
        return v == Math.rint(v) ? Integer.toString((int) v) : v >= 0.25 ? String.format("%.2f", v).replaceAll("0+$", "") : String.format("%.3f", v);
    }
}
