package trackfx.game;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;

import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import trackfx.sim.Car;

/**
 * Manette Xbox (et toute manette XInput) sous Windows, lue par appel natif à {@code XInputGetState}
 * (java.lang.foreign, sans bibliothèque externe). Ailleurs, ou sans manette, {@link #poll()} renvoie simplement faux.
 */
public final class Gamepad {
    // Boutons XInput (wButtons).
    public static final int DPAD_UP = 0x0001, DPAD_DOWN = 0x0002, DPAD_LEFT = 0x0004, DPAD_RIGHT = 0x0008,
            START = 0x0010, BACK = 0x0020, LEFT_THUMB = 0x0040, RIGHT_THUMB = 0x0080,
            LB = 0x0100, RB = 0x0200, A = 0x1000, B = 0x2000, X = 0x4000, Y = 0x8000;

    private static final double STICK_DEADZONE = 0.14, TRIGGER_DEADZONE = 0.08;
    private static final int NOT_CONNECTED = 1167;

    private final MethodHandle getState;
    private final MemorySegment state;
    private int slot = -1;
    private long nextScan;

    /** État de la dernière lecture. */
    public boolean connected;
    public int buttons, previous;
    /** Stick gauche (-1..1, haut positif) et gâchettes (0..1), zones mortes appliquées. */
    public double lx, ly, lt, rt;

    @SuppressWarnings("restricted")
    public Gamepad() {
        MethodHandle h = null;
        MemorySegment s = null;
        if (System.getProperty("os.name", "").toLowerCase().contains("win")) {
            try {
                Arena arena = Arena.global();
                SymbolLookup lib;
                try {
                    lib = SymbolLookup.libraryLookup("xinput1_4", arena);
                } catch (IllegalArgumentException e) {
                    lib = SymbolLookup.libraryLookup("xinput9_1_0", arena);
                }
                h = Linker.nativeLinker().downcallHandle(lib.find("XInputGetState").orElseThrow(),
                        FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
                s = arena.allocate(16, 4); // XINPUT_STATE : paquet (4 octets) + XINPUT_GAMEPAD (12 octets)
            } catch (Throwable t) {
                System.err.println("Manette indisponible : " + t);
                h = null;
            }
        }
        getState = h;
        state = s;
    }

    public boolean available() { return getState != null; }

    /**
     * Lit la manette. Interroger un emplacement vide coûte cher sous XInput : sans manette, on ne cherche
     * qu'une fois par seconde.
     */
    public boolean poll() {
        previous = buttons;
        if (getState == null) return connected = false;
        long now = System.nanoTime();
        if (slot < 0) {
            if (now < nextScan) return connected = false;
            nextScan = now + 1_000_000_000L;
            for (int k = 0; k < 4 && slot < 0; k++) if (read(k)) slot = k;
            if (slot < 0) { buttons = 0; lx = ly = lt = rt = 0; return connected = false; }
            return connected = true;
        }
        if (!read(slot)) {
            slot = -1;
            buttons = 0;
            lx = ly = lt = rt = 0;
            nextScan = now + 1_000_000_000L;
            return connected = false;
        }
        return connected = true;
    }

    private boolean read(int k) {
        try {
            int r = (int) getState.invokeExact(k, state);
            if (r != 0) return false;
        } catch (Throwable t) {
            return false;
        }
        buttons = Short.toUnsignedInt(state.get(ValueLayout.JAVA_SHORT_UNALIGNED, 4));
        lt = trigger(Byte.toUnsignedInt(state.get(ValueLayout.JAVA_BYTE, 6)));
        rt = trigger(Byte.toUnsignedInt(state.get(ValueLayout.JAVA_BYTE, 7)));
        double x = state.get(ValueLayout.JAVA_SHORT_UNALIGNED, 8) / 32767.0;
        double y = state.get(ValueLayout.JAVA_SHORT_UNALIGNED, 10) / 32767.0;
        // Zone morte radiale, puis remise à l'échelle pour garder toute la course.
        double m = Math.min(1, Math.hypot(x, y));
        if (m < STICK_DEADZONE) { lx = ly = 0; } else {
            double k2 = (m - STICK_DEADZONE) / (1 - STICK_DEADZONE) / m;
            lx = Math.max(-1, Math.min(1, x * k2));
            ly = Math.max(-1, Math.min(1, y * k2));
        }
        return true;
    }

    private static double trigger(int v) {
        double t = v / 255.0;
        return t < TRIGGER_DEADZONE ? 0 : (t - TRIGGER_DEADZONE) / (1 - TRIGGER_DEADZONE);
    }

    // ------------------------------------------------------------------ menus

    private KeyCode navDir;
    private long navNext;

    /** Envoie une touche (appui puis relâché) à l'élément qui a le focus, comme le clavier. */
    public static void fireKey(Scene scene, KeyCode code) {
        Node target = scene.getFocusOwner() != null ? scene.getFocusOwner() : scene.getRoot();
        Event.fireEvent(target, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
        Event.fireEvent(target, new KeyEvent(KeyEvent.KEY_RELEASED, "", "", code, false, false, false, false));
    }

    /** A : active le bouton qui a le focus (ou envoie Espace à l'élément, ex. une carte de circuit). */
    public static void activate(Scene scene) {
        ensureFocus(scene);
        if (scene.getFocusOwner() instanceof ButtonBase b) b.fire();
        else fireKey(scene, KeyCode.SPACE);
    }

    /**
     * Croix ou stick : déplace le focus d'un élément à l'autre (flèches du clavier), avec répétition si on
     * maintient la direction.
     */
    public static void navigate(Gamepad p, Scene scene) {
        KeyCode dir = p.down(DPAD_UP) || p.ly > 0.6 ? KeyCode.UP : p.down(DPAD_DOWN) || p.ly < -0.6 ? KeyCode.DOWN
                : p.down(DPAD_LEFT) || p.lx < -0.6 ? KeyCode.LEFT : p.down(DPAD_RIGHT) || p.lx > 0.6 ? KeyCode.RIGHT : null;
        long now = System.nanoTime();
        if (dir == null) { p.navDir = null; return; }
        if (dir == p.navDir && now < p.navNext) return;
        p.navNext = now + (dir == p.navDir ? 140_000_000L : 380_000_000L);
        p.navDir = dir;
        if (ensureFocus(scene)) return; // premier appui : on montre d'abord l'élément sélectionné
        fireKey(scene, dir);
    }

    /** Donne le focus au premier élément sélectionnable si rien ne l'a. Renvoie vrai si le focus a été posé. */
    private static boolean ensureFocus(Scene scene) {
        Node f = scene.getFocusOwner();
        if (f != null && f.isFocusTraversable() && f.isVisible()) return false;
        Node first = firstFocusable(scene.getRoot());
        if (first == null) return false;
        first.requestFocus();
        return true;
    }

    private static Node firstFocusable(Node n) {
        if (!n.isVisible() || n.isDisabled()) return null;
        if (n.isFocusTraversable()) return n;
        if (n instanceof Parent p) {
            for (Node c : p.getChildrenUnmodifiable()) {
                Node f = firstFocusable(c);
                if (f != null) return f;
            }
        }
        return null;
    }

    public boolean down(int button) { return (buttons & button) != 0; }

    /** Bouton enfoncé à cette lecture (front montant). */
    public boolean pressed(int button) { return (buttons & button) != 0 && (previous & button) == 0; }

    /**
     * Commande de conduite : stick gauche (ou croix) pour le volant, RT accélérateur, LT frein / marche arrière,
     * A pour replacer la voiture. Le volant suit une courbe douce pour plus de précision au centre.
     */
    public int driveInput() {
        if (!connected) return 0;
        double s = lx;
        if (down(DPAD_LEFT)) s = -1;
        else if (down(DPAD_RIGHT)) s = 1;
        double curved = Math.signum(s) * Math.pow(Math.abs(s), 1.5);
        int in = Car.analogInput((int) Math.round(curved * 127), (int) Math.round(rt * 15), (int) Math.round(lt * 15));
        if (down(A)) in |= Car.INPUT_RESPAWN;
        return in;
    }
}
