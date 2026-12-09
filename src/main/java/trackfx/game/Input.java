package trackfx.game;

import java.util.EnumSet;
import java.util.Set;

import javafx.scene.input.KeyCode;
import trackfx.sim.Car;

/** Touches enfoncées -> bits de commande (flèches, ZQSD, WASD ; Entrée = retour au dernier point de passage). */
public final class Input {
    private final Set<KeyCode> down = EnumSet.noneOf(KeyCode.class);

    public void press(KeyCode k) { down.add(k); }

    public void release(KeyCode k) { down.remove(k); }

    public void clear() { down.clear(); }

    public boolean isDown(KeyCode k) { return down.contains(k); }

    public int bits() {
        int b = 0;
        if (down.contains(KeyCode.UP) || down.contains(KeyCode.Z) || down.contains(KeyCode.W)) b |= Car.INPUT_UP;
        if (down.contains(KeyCode.DOWN) || down.contains(KeyCode.S)) b |= Car.INPUT_DOWN;
        if (down.contains(KeyCode.LEFT) || down.contains(KeyCode.Q) || down.contains(KeyCode.A)) b |= Car.INPUT_LEFT;
        if (down.contains(KeyCode.RIGHT) || down.contains(KeyCode.D)) b |= Car.INPUT_RIGHT;
        if (down.contains(KeyCode.ENTER)) b |= Car.INPUT_RESPAWN;
        return b;
    }
}
